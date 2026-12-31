package com.zuki.browser;

import android.graphics.Bitmap;
import android.net.http.SslCertificate;
import android.webkit.WebView;

import java.util.UUID;

/**
 * Represents a single live browser tab (standard or incognito).
 */
public class BrowserTab {
    public final String id;
    public final boolean isIncognito;
    public String url;
    public String title;
    public boolean isDesktopMode;
    public int zoomPercent;
    public int progress;
    public boolean isLoading;
    public int blockedTrackers;
    public Bitmap thumbnail;
    public SslCertificate sslCertificate;
    public boolean sslHasError;
    public WebView webView;

    public BrowserTab(String url, boolean isIncognito, boolean isDesktopMode, int zoomPercent) {
        this.id = UUID.randomUUID().toString().substring(0, 8);
        this.url = (url == null || url.isEmpty()) ? SettingsManager.BUILTIN_HOME : url;
        this.title = isIncognito ? "Private Tab" : "New Tab";
        this.isIncognito = isIncognito;
        this.isDesktopMode = isDesktopMode;
        this.zoomPercent = zoomPercent;
    }

    public void destroyWebView() {
        if (webView != null) {
            webView.stopLoading();
            webView.loadUrl("about:blank");
            webView.clearHistory();
            if (isIncognito) {
                webView.clearCache(true);
                webView.clearFormData();
            }
            webView.removeAllViews();
            webView.destroy();
            webView = null;
        }
    }
}
