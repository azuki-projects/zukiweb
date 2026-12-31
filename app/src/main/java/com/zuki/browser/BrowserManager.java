package com.zuki.browser;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Message;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.GeolocationPermissions;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Core WebView engine manager: configures tabs, handles navigation, security,
 * tracking protection, pop-up blocking, DNT headers, console & network capture,
 * file uploads, fullscreen HTML5 video, screenshots, and built-in dark homepage.
 */
public class BrowserManager {
    public static final String UA_MOBILE =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36";
    public static final String UA_DESKTOP =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36";
    public static final String UA_FIREFOX =
            "Mozilla/5.0 (Android 14; Mobile; rv:128.0) Gecko/128.0 Firefox/128.0";
    public static final String UA_IPHONE =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 17_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.6 Mobile/15E148 Safari/604.1";

    private final Context context;
    private final SettingsManager settings;
    private final StorageManager storage;
    private final HistoryManager historyManager;
    private final DownloadManager downloadManager;
    private final CookieManager cookieManager;
    private final ConsoleManager consoleManager;
    private final NetworkInspector networkInspector;
    private BrowserCallbacks callbacks;

    public interface BrowserCallbacks {
        void onTabUpdated(BrowserTab tab);
        void onPageFinished(BrowserTab tab, String url);
        void onOpenFileChooser(ValueCallback<Uri[]> callback);
        void onShowCustomView(View view, WebChromeClient.CustomViewCallback callback);
        void onHideCustomView();
        void onOpenPopupRequested(String url);
        void onNavigateFromHome(String urlOrQuery);
    }

    public BrowserManager(Context context,
                          SettingsManager settings,
                          HistoryManager historyManager,
                          DownloadManager downloadManager,
                          CookieManager cookieManager,
                          ConsoleManager consoleManager,
                          NetworkInspector networkInspector) {
        this.context = context;
        this.settings = settings;
        this.storage = StorageManager.getInstance(context);
        this.historyManager = historyManager;
        this.downloadManager = downloadManager;
        this.cookieManager = cookieManager;
        this.consoleManager = consoleManager;
        this.networkInspector = networkInspector;
    }

    public void setCallbacks(BrowserCallbacks callbacks) {
        this.callbacks = callbacks;
    }

    @SuppressLint("SetJavaScriptEnabled")
    public WebView createWebViewForTab(BrowserTab tab) {
        WebView webView;
        try {
            webView = new WebView(context);
        } catch (Throwable e) {
            tab.webView = null;
            return null;
        }
        tab.webView = webView;

        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(settings.isJsEnabledDefault());
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(!tab.isIncognito);
        ws.setCacheMode(tab.isIncognito ? WebSettings.LOAD_NO_CACHE : WebSettings.LOAD_DEFAULT);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        ws.setTextZoom(tab.zoomPercent);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(true);
        ws.setJavaScriptCanOpenWindowsAutomatically(false);
        ws.setSupportMultipleWindows(true);
        ws.setMediaPlaybackRequiresUserGesture(true);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ws.setSafeBrowsingEnabled(true);
        }

        cookieManager.configureForWebView(webView, !tab.isIncognito && settings.areThirdPartyCookiesEnabled());
        applyUserAgent(tab);

        webView.setBackgroundColor(context.getColor(R.color.zuki_bg));
        webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) ->
                downloadManager.enqueueDownload(url, contentDisposition, mimetype, userAgent));

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                try {
                    if (request == null) return false;
                    Uri uri = request.getUrl();
                    if (uri == null) return false;
                    String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
                    if (scheme.equals("http") || scheme.equals("https") || scheme.equals("about")) {
                        // Apply per-site JS toggle before navigating
                        String host = uri.getHost();
                        if (host != null) {
                            view.getSettings().setJavaScriptEnabled(
                                    storage.isJsEnabledForHost(host, settings.isJsEnabledDefault()));
                        }
                        return false;
                    }
                    if (scheme.equals("zuki")) {
                        if ("home".equals(uri.getHost())) {
                            loadUrl(tab, SettingsManager.BUILTIN_HOME);
                        } else if ("search".equals(uri.getHost())) {
                            String q = uri.getQueryParameter("q");
                            if (q != null && callbacks != null) callbacks.onNavigateFromHome(q);
                        }
                        return true;
                    }
                    return true;
                } catch (Throwable ignored) {
                    return false;
                }
            }

            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                try {
                    if (request == null) return null;
                    String url = request.getUrl() != null ? request.getUrl().toString() : "";
                    boolean block = settings.isTrackingProtectionEnabled() && TrackingBlocker.isTracker(url);
                    networkInspector.recordNativeRequest(request, block);
                    if (block) {
                        tab.blockedTrackers++;
                        return new WebResourceResponse("text/plain", "utf-8",
                                new ByteArrayInputStream(new byte[0]));
                    }
                } catch (Throwable ignored) {
                }
                return super.shouldInterceptRequest(view, request);
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                try {
                    tab.url = url == null ? "" : url;
                    tab.isLoading = true;
                    tab.progress = 10;
                    tab.blockedTrackers = 0;
                    tab.sslHasError = false;
                    tab.sslCertificate = view.getCertificate();
                    if (callbacks != null) callbacks.onTabUpdated(tab);
                } catch (Throwable ignored) {
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                try {
                    tab.isLoading = false;
                    tab.progress = 100;
                    if (url != null && !url.startsWith("data:")) {
                        tab.url = url;
                    }
                    String title = view.getTitle();
                    if (title != null && !title.isEmpty()) tab.title = title;
                    tab.sslCertificate = view.getCertificate();
                    try {
                        historyManager.recordVisit(tab.title, tab.url, tab.isIncognito);
                    } catch (Throwable ignored) {
                    }

                    // Inject safe network telemetry hook & optional force-dark CSS
                    if (url != null && (url.startsWith("http://") || url.startsWith("https://"))) {
                        try {
                            view.evaluateJavascript(NetworkInspector.getNetworkHookScript(), null);
                            if (settings.isForceDarkWeb()) {
                                injectDarkCss(view, true);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    if (callbacks != null) {
                        callbacks.onTabUpdated(tab);
                        callbacks.onPageFinished(tab, tab.url);
                    }
                } catch (Throwable ignored) {
                }
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
                tab.sslHasError = true;
                tab.sslCertificate = error != null ? error.getCertificate() : null;
                if (!canShowDialog()) {
                    if (handler != null) handler.cancel();
                    return;
                }
                try {
                    new AlertDialog.Builder(context)
                            .setTitle("SSL Certificate Warning")
                            .setMessage("This site's security certificate has an issue:\n" + (error != null ? error.getUrl() : "") +
                                    "\n\nContinuing may expose your connection.")
                            .setPositiveButton("Go Back (Safe)", (d, w) -> handler.cancel())
                            .setNegativeButton("Proceed Anyway", (d, w) -> handler.proceed())
                            .setCancelable(false)
                            .show();
                } catch (Throwable ignored) {
                    if (handler != null) handler.cancel();
                }
                if (callbacks != null) callbacks.onTabUpdated(tab);
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                tab.progress = newProgress;
                tab.isLoading = newProgress < 100;
                if (callbacks != null) callbacks.onTabUpdated(tab);
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (title != null && !title.isEmpty()) {
                    tab.title = title;
                    if (callbacks != null) callbacks.onTabUpdated(tab);
                }
            }

            @Override
            public boolean onConsoleMessage(ConsoleMessage consoleMessage) {
                if (consoleMessage == null) return false;
                try {
                    String msg = consoleMessage.message();
                    if (msg != null && msg.startsWith("__ZUKI_NET__:")) {
                        networkInspector.recordTelemetryJson(msg.substring("__ZUKI_NET__:".length()));
                        return true;
                    }
                    consoleManager.recordConsoleMessage(consoleMessage);
                } catch (Throwable ignored) {
                }
                return true;
            }

            @Override
            public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                WebView.HitTestResult hit = view.getHitTestResult();
                String extra = hit != null ? hit.getExtra() : null;
                String currentHost = getHost(tab.url);
                if (settings.isPopupBlockerEnabled() && !storage.arePopupsAllowedForHost(currentHost)) {
                    Toast.makeText(context, "Pop-up blocked", Toast.LENGTH_SHORT).show();
                    return false;
                }
                if (extra != null && callbacks != null) {
                    callbacks.onOpenPopupRequested(extra);
                    return true;
                }
                return false;
            }

            @Override
            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                if (callbacks != null) {
                    callbacks.onOpenFileChooser(filePathCallback);
                    return true;
                }
                return false;
            }

            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (callbacks != null) callbacks.onShowCustomView(view, callback);
            }

            @Override
            public void onHideCustomView() {
                if (callbacks != null) callbacks.onHideCustomView();
            }

            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                if (!canShowDialog()) { result.cancel(); return true; }
                new AlertDialog.Builder(context)
                        .setTitle(getHost(url))
                        .setMessage(message)
                        .setPositiveButton("OK", (d, w) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                if (!canShowDialog()) { result.cancel(); return true; }
                new AlertDialog.Builder(context)
                        .setTitle(getHost(url))
                        .setMessage(message)
                        .setPositiveButton("OK", (d, w) -> result.confirm())
                        .setNegativeButton("Cancel", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, JsPromptResult result) {
                if (!canShowDialog()) { result.cancel(); return true; }
                EditText input = new EditText(context);
                input.setText(defaultValue);
                input.setTextColor(context.getColor(R.color.zuki_text_primary));
                input.setPadding(48, 32, 48, 32);
                new AlertDialog.Builder(context)
                        .setTitle(getHost(url))
                        .setMessage(message)
                        .setView(input)
                        .setPositiveButton("OK", (d, w) -> result.confirm(input.getText().toString()))
                        .setNegativeButton("Cancel", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                if (!canShowDialog()) { callback.invoke(origin, false, false); return; }
                new AlertDialog.Builder(context)
                        .setTitle("Location Permission")
                        .setMessage(origin + " wants to access your location.")
                        .setPositiveButton("Allow", (d, w) -> callback.invoke(origin, true, false))
                        .setNegativeButton("Deny", (d, w) -> callback.invoke(origin, false, false))
                        .setCancelable(false)
                        .show();
            }

            @Override
            public void onPermissionRequest(PermissionRequest request) {
                if (!canShowDialog()) { request.deny(); return; }
                new AlertDialog.Builder(context)
                        .setTitle("Website Permission")
                        .setMessage(request.getOrigin() + " is requesting hardware/media access.")
                        .setPositiveButton("Allow", (d, w) -> request.grant(request.getResources()))
                        .setNegativeButton("Deny", (d, w) -> request.deny())
                        .setCancelable(false)
                        .show();
            }
        });

        loadUrl(tab, tab.url);
        return webView;
    }

    private boolean canShowDialog() {
        if (context instanceof Activity) {
            Activity a = (Activity) context;
            return !a.isFinishing() && !a.isDestroyed();
        }
        return false;
    }

    public void applyUserAgent(BrowserTab tab) {
        if (tab == null || tab.webView == null) return;
        String custom = settings.getCustomUserAgent();
        WebSettings ws = tab.webView.getSettings();
        if (tab.isDesktopMode) {
            ws.setUserAgentString(UA_DESKTOP);
        } else if (!custom.isEmpty()) {
            ws.setUserAgentString(custom);
        } else {
            ws.setUserAgentString(UA_MOBILE);
        }
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setTextZoom(tab.zoomPercent);
    }

    public void loadUrl(BrowserTab tab, String rawInput) {
        if (tab == null || tab.webView == null) return;
        String input = rawInput == null ? "" : rawInput.trim();
        if (input.isEmpty() || SettingsManager.BUILTIN_HOME.equalsIgnoreCase(input)) {
            tab.url = SettingsManager.BUILTIN_HOME;
            tab.title = tab.isIncognito ? "Private Tab" : "Zuki New Tab";
            try {
                tab.webView.loadDataWithBaseURL(SettingsManager.BUILTIN_HOME,
                        buildHomepageHtml(tab.isIncognito), "text/html", "UTF-8", null);
            } catch (Throwable ignored) {
            }
            if (callbacks != null) callbacks.onTabUpdated(tab);
            return;
        }
        String resolved = resolveInputToUrl(input);
        String host = getHost(resolved);
        if (!host.isEmpty()) {
            try {
                tab.webView.getSettings().setJavaScriptEnabled(
                        storage.isJsEnabledForHost(host, settings.isJsEnabledDefault()));
            } catch (Throwable ignored) {
            }
        }
        Map<String, String> headers = new HashMap<>();
        if (settings.isDoNotTrackEnabled()) {
            headers.put("DNT", "1");
            headers.put("Sec-GPC", "1");
        }
        tab.url = resolved;
        try {
            tab.webView.loadUrl(resolved, headers);
        } catch (Throwable ignored) {
        }
        if (callbacks != null) callbacks.onTabUpdated(tab);
    }

    public String resolveInputToUrl(String input) {
        String s = input.trim();
        if (s.startsWith("http://") || s.startsWith("https://") || s.startsWith("about:")
                || s.startsWith("data:") || s.startsWith("zuki://")) {
            return s;
        }
        if (s.startsWith("javascript:")) {
            // Allow explicit user javascript: execution in active console instead of raw URL nav
            return SettingsManager.BUILTIN_HOME;
        }
        if (s.contains(".") && !s.contains(" ") && !s.endsWith(".")) {
            return "https://" + s;
        }
        if (s.startsWith("localhost") || s.matches("^\\d+\\.\\d+\\.\\d+\\.\\d+(:\\d+)?(/.*)?$")) {
            return "http://" + s;
        }
        return settings.getSearchUrl(s);
    }

    public void injectDarkCss(WebView webView, boolean enable) {
        if (webView == null) return;
        String js = enable
                ? "(function(){ document.documentElement.style.filter='invert(1) hue-rotate(180deg)';" +
                  "let s=document.getElementById('__zuki_dark__'); if(!s){s=document.createElement('style');s.id='__zuki_dark__';" +
                  "s.textContent='img,video,picture,canvas{filter:invert(1) hue-rotate(180deg)!important}';document.head.appendChild(s);} })();"
                : "(function(){ document.documentElement.style.filter=''; let s=document.getElementById('__zuki_dark__'); if(s) s.remove(); })();";
        webView.evaluateJavascript(js, null);
    }

    public File captureScreenshot(BrowserTab tab) {
        if (tab == null || tab.webView == null) return null;
        WebView wv = tab.webView;
        if (wv.getWidth() <= 0 || wv.getHeight() <= 0) return null;
        try {
            Bitmap bmp = Bitmap.createBitmap(wv.getWidth(), wv.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            wv.draw(c);
            String name = "zuki_shot_" + System.currentTimeMillis() + ".png";
            File file = new File(downloadManager.getExportsDir(), name);
            try (FileOutputStream out = new FileOutputStream(file)) {
                bmp.compress(Bitmap.CompressFormat.PNG, 95, out);
            }
            downloadManager.recordSavedFile(name, tab.url, "image/png", file, "Screenshot");
            return file;
        } catch (Throwable e) {
            return null;
        }
    }

    public Bitmap captureVisibleBitmap(BrowserTab tab) {
        if (tab == null || tab.webView == null) return null;
        WebView wv = tab.webView;
        if (wv.getWidth() <= 0 || wv.getHeight() <= 0) return null;
        try {
            Bitmap bmp = Bitmap.createBitmap(wv.getWidth(), wv.getHeight(), Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            wv.draw(c);
            return bmp;
        } catch (Throwable e) {
            return null;
        }
    }

    public void clearCache(BrowserTab tab) {
        if (tab != null && tab.webView != null) {
            tab.webView.clearCache(true);
            tab.webView.clearFormData();
        }
    }

    public static String getHost(String url) {
        if (url == null || url.isEmpty()) return "";
        try {
            Uri u = Uri.parse(url);
            return u.getHost() == null ? "" : u.getHost();
        } catch (Exception e) {
            return "";
        }
    }

    private String buildHomepageHtml(boolean incognito) {
        String accent = incognito ? "#7777FF" : "#00E5A0";
        String badge = incognito ? "PRIVATE SESSION • NO HISTORY SAVED" : "DEVELOPER BROWSER ENGINE";
        String title = incognito ? "Private Zuki Tab" : "Zuki Browser";
        String sub = incognito
                ? "History and site storage are isolated for this session."
                : "Fast mobile browsing with live DevTools, Plugins & Script Lab.";
        return "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'>" +
                "<style>" +
                "*{box-sizing:border-box;margin:0;padding:0}" +
                "body{background:#0D0D12;color:#fff;font-family:sans-serif;padding:28px 20px;min-height:100vh;}" +
                ".hero{text-align:center;margin:24px 0 28px;}" +
                ".badge{display:inline-block;padding:5px 12px;border-radius:20px;font-size:10px;letter-spacing:1.2px;font-weight:700;color:" + accent + ";background:#17171F;border:1px solid " + accent + "55;margin-bottom:14px;}" +
                "h1{font-size:32px;font-weight:800;letter-spacing:-0.5px;margin-bottom:8px;}" +
                "h1 span{color:" + accent + ";}" +
                ".sub{color:#9C9CAE;font-size:13px;line-height:1.4;max-width:320px;margin:0 auto;}" +
                ".search{display:flex;gap:8px;background:#17171F;border:1px solid #2A2A36;border-radius:16px;padding:6px 6px 6px 14px;margin:0 auto 28px;max-width:460px;}" +
                ".search input{flex:1;background:transparent;border:none;color:#fff;font-size:15px;outline:none;}" +
                ".search button{background:" + accent + ";color:#071A14;border:none;border-radius:12px;padding:11px 18px;font-weight:700;font-size:14px;}" +
                ".grid{display:grid;grid-template-columns:repeat(2,1fr);gap:12px;max-width:460px;margin:0 auto 24px;}" +
                ".card{background:#17171F;border:1px solid #2A2A36;border-radius:14px;padding:14px;text-decoration:none;color:#fff;display:block;}" +
                ".card b{display:block;font-size:14px;margin-bottom:4px;color:#fff;}" +
                ".card small{color:#9C9CAE;font-size:11px;}" +
                ".dot{display:inline-block;width:8px;height:8px;border-radius:4px;background:" + accent + ";margin-right:6px;}" +
                ".tip{background:#17171F;border:1px solid #2A2A36;border-radius:14px;padding:14px;max-width:460px;margin:0 auto;font-size:12px;color:#9C9CAE;line-height:1.5;}" +
                ".tip b{color:" + accent + ";}" +
                "</style></head><body>" +
                "<div class='hero'><div class='badge'>" + badge + "</div>" +
                "<h1><span>Zuki</span> " + (incognito ? "Private" : "Browser") + "</h1>" +
                "<p class='sub'>" + sub + "</p></div>" +
                "<form class='search' onsubmit=\"location.href='zuki://search?q='+encodeURIComponent(document.getElementById('q').value);return false;\">" +
                "<input id='q' placeholder='Search " + settings.getSearchEngine() + " or type URL…'/>" +
                "<button type='submit'>Go</button></form>" +
                "<div class='grid'>" +
                "<a class='card' href='https://developer.mozilla.org'><b><i class='dot'></i>MDN Docs</b><small>developer.mozilla.org</small></a>" +
                "<a class='card' href='https://github.com'><b><i class='dot'></i>GitHub</b><small>github.com</small></a>" +
                "<a class='card' href='https://caniuse.com'><b><i class='dot'></i>Can I Use</b><small>caniuse.com</small></a>" +
                "<a class='card' href='https://en.wikipedia.org'><b><i class='dot'></i>Wikipedia</b><small>en.wikipedia.org</small></a>" +
                "<a class='card' href='https://example.com'><b><i class='dot'></i>Example.com</b><small>Test DevTools here</small></a>" +
                "<a class='card' href='https://httpbin.org/get'><b><i class='dot'></i>HTTPBin</b><small>Inspect JSON & headers</small></a>" +
                "</div>" +
                "<div class='tip'><b>Tip:</b> Tap the <b>&lt;/&gt;</b> button anytime to open Console, DOM Inspector, Network Monitor, Viewport Simulator, or Color Picker.</div>" +
                "</body></html>";
    }
}
