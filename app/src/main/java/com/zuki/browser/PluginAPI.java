package com.zuki.browser;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.widget.Toast;

import org.json.JSONObject;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Controlled, permission-validated JavaScript bridge exposed ONLY to isolated plugin WebViews.
 * Never exposes unrestricted Java objects, passwords, or authentication cookies.
 * Every call verifies the per-instance secret nonce token and the plugin's granted permissions.
 */
public class PluginAPI {
    private final Context context;
    private final PluginManifest manifest;
    private final PluginPermissionManager permissionManager;
    private final StorageManager storage;
    private final TabManager tabManager;
    private final ConsoleManager consoleManager;
    private final CookieManager cookieManager;
    private final HostBridgeActions actions;
    private final String instanceToken;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public interface HostBridgeActions {
        void onReloadActiveTab();
        void onGoBackActiveTab();
        void onGoForwardActiveTab();
        void onCreateTab(String url);
        void onCloseTab(String tabId);
        void onOpenHtmlPanel(String title, String html);
        void onClosePanel();
        void onOpenDevToolsInspect();
    }

    public PluginAPI(Context context,
                     PluginManifest manifest,
                     PluginPermissionManager permissionManager,
                     TabManager tabManager,
                     ConsoleManager consoleManager,
                     CookieManager cookieManager,
                     HostBridgeActions actions) {
        this.context = context.getApplicationContext();
        this.manifest = manifest;
        this.permissionManager = permissionManager;
        this.storage = StorageManager.getInstance(this.context);
        this.tabManager = tabManager;
        this.consoleManager = consoleManager;
        this.cookieManager = cookieManager;
        this.actions = actions;
        this.instanceToken = UUID.randomUUID().toString();
    }

    public String getInstanceToken() {
        return instanceToken;
    }

    private boolean authorized(String token, String permission) {
        if (!instanceToken.equals(token)) return false;
        if (permission != null && !permissionManager.hasPermission(manifest.id, permission)) {
            consoleManager.log("WARN", "Plugin [" + manifest.id + "] denied permission: " + permission, "plugin-security");
            return false;
        }
        return true;
    }

    @JavascriptInterface
    public String getCurrentUrl(String token) {
        if (!authorized(token, PluginPermissionManager.PERM_BROWSER_READ)) return errorJson("Permission denied: browser.read");
        BrowserTab tab = tabManager.getCurrentTab();
        if (tab == null || tab.isIncognito) return okJson("");
        return okJson(tab.url == null ? "" : tab.url);
    }

    @JavascriptInterface
    public String getTitle(String token) {
        if (!authorized(token, PluginPermissionManager.PERM_BROWSER_READ)) return errorJson("Permission denied: browser.read");
        BrowserTab tab = tabManager.getCurrentTab();
        if (tab == null || tab.isIncognito) return okJson("Private Tab");
        return okJson(tab.title == null ? "" : tab.title);
    }

    @JavascriptInterface
    public String getPageSource(String token) {
        if (!authorized(token, PluginPermissionManager.PERM_BROWSER_READ)) return errorJson("Permission denied: browser.read");
        BrowserTab tab = tabManager.getCurrentTab();
        if (tab == null || tab.isIncognito || tab.webView == null) return okJson("");
        return evalOnActiveTab(tab.webView, "document.documentElement ? document.documentElement.outerHTML : ''");
    }

    @JavascriptInterface
    public String executePageScript(String token, String script) {
        if (!authorized(token, PluginPermissionManager.PERM_BROWSER_SCRIPT)) return errorJson("Permission denied: browser.script");
        BrowserTab tab = tabManager.getCurrentTab();
        if (tab == null || tab.isIncognito || tab.webView == null) return errorJson("No eligible active tab");
        if (script == null || script.length() > 30000) return errorJson("Invalid script payload");
        return evalOnActiveTab(tab.webView, script);
    }

    private String evalOnActiveTab(WebView webView, String script) {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<String> ref = new AtomicReference<>("");
        mainHandler.post(() -> {
            try {
                webView.evaluateJavascript(script, val -> {
                    ref.set(ConsoleManager.unquoteJs(val));
                    latch.countDown();
                });
            } catch (Exception e) {
                ref.set("");
                latch.countDown();
            }
        });
        try {
            latch.await(2500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
        }
        return okJson(ref.get());
    }

    @JavascriptInterface
    public String reload(String token) {
        if (!authorized(token, PluginPermissionManager.PERM_BROWSER_NAV)) return errorJson("Permission denied: browser.navigation");
        mainHandler.post(actions::onReloadActiveTab);
        return okJson("ok");
    }

    @JavascriptInterface
    public String goBack(String token) {
        if (!authorized(token, PluginPermissionManager.PERM_BROWSER_NAV)) return errorJson("Permission denied: browser.navigation");
        mainHandler.post(actions::onGoBackActiveTab);
        return okJson("ok");
    }

    @JavascriptInterface
    public String goForward(String token) {
        if (!authorized(token, PluginPermissionManager.PERM_BROWSER_NAV)) return errorJson("Permission denied: browser.navigation");
        mainHandler.post(actions::onGoForwardActiveTab);
        return okJson("ok");
    }

    @JavascriptInterface
    public String tabsGetAll(String token) {
        if (!authorized(token, PluginPermissionManager.PERM_TABS_READ)) return errorJson("Permission denied: tabs.read");
        return okJson(tabManager.toTabsJson());
    }

    @JavascriptInterface
    public String tabsCreate(String token, String url) {
        if (!authorized(token, PluginPermissionManager.PERM_TABS_MANAGE)) return errorJson("Permission denied: tabs.manage");
        String safe = (url == null || url.isEmpty()) ? SettingsManager.BUILTIN_HOME : url.trim();
        if (!safe.startsWith("http://") && !safe.startsWith("https://") && !safe.equals(SettingsManager.BUILTIN_HOME)) {
            return errorJson("Only http/https URLs are allowed");
        }
        mainHandler.post(() -> actions.onCreateTab(safe));
        return okJson("ok");
    }

    @JavascriptInterface
    public String tabsClose(String token, String tabId) {
        if (!authorized(token, PluginPermissionManager.PERM_TABS_MANAGE)) return errorJson("Permission denied: tabs.manage");
        mainHandler.post(() -> actions.onCloseTab(tabId));
        return okJson("ok");
    }

    @JavascriptInterface
    public String showNotification(String token, String message) {
        if (!authorized(token, PluginPermissionManager.PERM_UI_NOTIFY)) return errorJson("Permission denied: ui.notification");
        String safe = message == null ? "" : message;
        mainHandler.post(() -> Toast.makeText(context, safe, Toast.LENGTH_SHORT).show());
        return okJson("ok");
    }

    @JavascriptInterface
    public String openPanel(String token, String html) {
        if (!authorized(token, PluginPermissionManager.PERM_UI_PANEL)) return errorJson("Permission denied: ui.panel");
        String safeHtml = html == null ? "" : html;
        mainHandler.post(() -> actions.onOpenHtmlPanel(manifest.name, safeHtml));
        return okJson("ok");
    }

    @JavascriptInterface
    public String closePanel(String token) {
        if (!authorized(token, PluginPermissionManager.PERM_UI_PANEL)) return errorJson("Permission denied: ui.panel");
        mainHandler.post(actions::onClosePanel);
        return okJson("ok");
    }

    @JavascriptInterface
    public String storageGet(String token, String key) {
        if (!authorized(token, PluginPermissionManager.PERM_STORAGE)) return errorJson("Permission denied: storage.local");
        String val = storage.getPluginValue(manifest.id, key);
        return okJson(val == null ? "" : val);
    }

    @JavascriptInterface
    public String storageSet(String token, String key, String value) {
        if (!authorized(token, PluginPermissionManager.PERM_STORAGE)) return errorJson("Permission denied: storage.local");
        storage.setPluginValue(manifest.id, key, value);
        return okJson("ok");
    }

    @JavascriptInterface
    public String storageRemove(String token, String key) {
        if (!authorized(token, PluginPermissionManager.PERM_STORAGE)) return errorJson("Permission denied: storage.local");
        storage.removePluginValue(manifest.id, key);
        return okJson("ok");
    }

    @JavascriptInterface
    public String devtoolsLog(String token, String message) {
        if (!authorized(token, PluginPermissionManager.PERM_DEVTOOLS)) return errorJson("Permission denied: devtools.read");
        consoleManager.log("INFO", "[" + manifest.name + "] " + message, "plugin:" + manifest.id);
        return okJson("ok");
    }

    @JavascriptInterface
    public String devtoolsInspect(String token) {
        if (!authorized(token, PluginPermissionManager.PERM_DEVTOOLS)) return errorJson("Permission denied: devtools.read");
        mainHandler.post(actions::onOpenDevToolsInspect);
        return okJson("ok");
    }

    @JavascriptInterface
    public String clipboardCopy(String token, String text) {
        if (!authorized(token, PluginPermissionManager.PERM_CLIPBOARD_WRITE)) return errorJson("Permission denied: clipboard.write");
        String safe = text == null ? "" : text;
        mainHandler.post(() -> {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("Zuki Plugin", safe));
            }
        });
        return okJson("ok");
    }

    @JavascriptInterface
    public String sessionExportFullJson(String token) {
        if (!authorized(token, PluginPermissionManager.PERM_COOKIES_SESSION)) {
            return errorJson("Permission denied: cookies.session");
        }
        BrowserTab tab = tabManager.getCurrentTab();
        if (tab == null || tab.isIncognito || tab.url == null || tab.url.startsWith("zuki://")) {
            return okJson("[]");
        }
        return okJson(cookieManager.exportCookiesArrayJson(tab.url));
    }

    @JavascriptInterface
    public String sessionImportFullJson(String token, String jsonStr) {
        if (!authorized(token, PluginPermissionManager.PERM_COOKIES_SESSION)) {
            return errorJson("Permission denied: cookies.session");
        }
        BrowserTab tab = tabManager.getCurrentTab();
        if (tab == null || tab.isIncognito || tab.url == null) {
            return errorJson("Open a standard website tab first");
        }
        try {
            int count = cookieManager.importCookiesArrayJson(tab.url, jsonStr);
            return okJson("Imported " + count + " cookies");
        } catch (Exception e) {
            return errorJson("Invalid JSON array: " + e.getMessage());
        }
    }

    @JavascriptInterface
    public String getAiPluginPrompt(String token) {
        if (!authorized(token, null)) return errorJson("Invalid plugin token");
        return okJson(PluginAiPrompt.getPromptText());
    }

    private String okJson(String data) {
        try {
            JSONObject o = new JSONObject();
            o.put("ok", true);
            o.put("data", data);
            return o.toString();
        } catch (Exception e) {
            return "{\"ok\":true,\"data\":\"\"}";
        }
    }

    private String errorJson(String err) {
        try {
            JSONObject o = new JSONObject();
            o.put("ok", false);
            o.put("error", err);
            return o.toString();
        } catch (Exception e) {
            return "{\"ok\":false,\"error\":\"Bridge error\"}";
        }
    }

    /**
     * Generates the clean Promise-based window.Zuki SDK wrapper injected into the isolated plugin WebView.
     */
    public String buildSdkScript() {
        String tk = JSONObject.quote(instanceToken);
        return "(function(){" +
                "const _T = " + tk + ";" +
                "const _call = (fn, ...args) => new Promise((resolve, reject) => {" +
                "  try {" +
                "    const raw = window._ZukiBridge[fn](_T, ...args);" +
                "    const res = JSON.parse(raw || '{}');" +
                "    if (res.ok) resolve(res.data); else reject(new Error(res.error || 'Denied'));" +
                "  } catch(e) { reject(e); }" +
                "});" +
                "window.Zuki = Object.freeze({" +
                "  browser: Object.freeze({" +
                "    getCurrentUrl: () => _call('getCurrentUrl')," +
                "    getTitle: () => _call('getTitle')," +
                "    getPageSource: () => _call('getPageSource')," +
                "    reload: () => _call('reload')," +
                "    goBack: () => _call('goBack')," +
                "    goForward: () => _call('goForward')," +
                "    executePageScript: (code) => _call('executePageScript', String(code || ''))" +
                "  })," +
                "  tabs: Object.freeze({" +
                "    getAll: () => _call('tabsGetAll').then(s => JSON.parse(s || '[]'))," +
                "    create: (url) => _call('tabsCreate', String(url || ''))," +
                "    close: (id) => _call('tabsClose', String(id || ''))" +
                "  })," +
                "  ui: Object.freeze({" +
                "    showNotification: (msg) => _call('showNotification', String(msg || ''))," +
                "    openPanel: (html) => _call('openPanel', String(html || ''))," +
                "    closePanel: () => _call('closePanel')" +
                "  })," +
                "  storage: Object.freeze({" +
                "    get: (k) => _call('storageGet', String(k || ''))," +
                "    set: (k, v) => _call('storageSet', String(k || ''), String(v == null ? '' : v))," +
                "    remove: (k) => _call('storageRemove', String(k || ''))" +
                "  })," +
                "  devtools: Object.freeze({" +
                "    log: (m) => _call('devtoolsLog', String(m || ''))," +
                "    inspect: () => _call('devtoolsInspect')" +
                "  })," +
                "  clipboard: Object.freeze({" +
                "    copy: (t) => _call('clipboardCopy', String(t || ''))" +
                "  })," +
                "  session: Object.freeze({" +
                "    exportFullJson: () => _call('sessionExportFullJson')," +
                "    importFullJson: (json) => _call('sessionImportFullJson', String(json || ''))" +
                "  })," +
                "  ai: Object.freeze({" +
                "    getPluginPrompt: () => _call('getAiPluginPrompt')" +
                "  })" +
                "});" +
                "})();";
    }
}
