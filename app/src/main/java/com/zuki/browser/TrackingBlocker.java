package com.zuki.browser;

import android.net.Uri;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * Built-in tracking protection filter blocking common ad/analytics domains.
 */
public class TrackingBlocker {
    private static final Set<String> BLOCKED_DOMAINS = new HashSet<>(Arrays.asList(
            "doubleclick.net",
            "googlesyndication.com",
            "googleadservices.com",
            "google-analytics.com",
            "googletagmanager.com",
            "adservice.google.com",
            "pagead2.googlesyndication.com",
            "analytics.tiktok.com",
            "connect.facebook.net",
            "pixel.facebook.com",
            "ads.twitter.com",
            "analytics.twitter.com",
            "bat.bing.com",
            "scorecardresearch.com",
            "quantserve.com",
            "taboola.com",
            "outbrain.com",
            "criteo.com",
            "criteo.net",
            "hotjar.com",
            "mixpanel.com",
            "segment.io",
            "segment.com",
            "amplitude.com",
            "adsrvr.org",
            "pubmatic.com",
            "rubiconproject.com",
            "adnxs.com",
            "openx.net",
            "casalemedia.com",
            "moatads.com",
            "amazon-adsystem.com",
            "advertising.com",
            "tracking.epicgames.com",
            "telemetry.microsoft.com",
            "mc.yandex.ru",
            "fullstory.com",
            "clarity.ms",
            "branch.io",
            "appsflyer.com",
            "adjust.com"
    ));

    public static boolean isTracker(String url) {
        if (url == null || url.isEmpty()) return false;
        try {
            Uri uri = Uri.parse(url);
            String host = uri.getHost();
            if (host == null) return false;
            host = host.toLowerCase();
            if (BLOCKED_DOMAINS.contains(host)) return true;
            for (String blocked : BLOCKED_DOMAINS) {
                if (host.endsWith("." + blocked)) {
                    return true;
                }
            }
            String path = uri.getPath();
            if (path != null) {
                String p = path.toLowerCase();
                if (p.contains("/pagead/") || p.contains("/ads/pixel") || p.contains("/tr?id=")) {
                    return true;
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }
}
