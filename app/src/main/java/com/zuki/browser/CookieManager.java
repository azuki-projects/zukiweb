package com.zuki.browser;

import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Wrapper around Android WebView CookieManager providing safe cookie inspection and management.
 * Exports and imports cookies strictly as a standard JSON array [] including full attributes
 * (domain, expirationDate, hostOnly, httpOnly, name, path, sameSite, secure, session, storeId, value, id).
 */
public class CookieManager {
    private final android.webkit.CookieManager systemCookies;
    private final Map<String, CookieMeta> metadataCache = new ConcurrentHashMap<>();

    public static class CookieEntry {
        public final String name;
        public final String value;
        public final String url;

        public CookieEntry(String name, String value, String url) {
            this.name = name;
            this.value = value;
            this.url = url;
        }
    }

    private static class CookieMeta {
        String domain;
        boolean hostOnly;
        boolean httpOnly;
        String path;
        String sameSite;
        boolean secure;
        boolean session;
        double expirationDate;
        String storeId;
    }

    public CookieManager() {
        android.webkit.CookieManager mgr = null;
        try {
            mgr = android.webkit.CookieManager.getInstance();
            mgr.setAcceptCookie(true);
        } catch (Throwable ignored) {
        }
        this.systemCookies = mgr;
    }

    public void configureForWebView(WebView webView, boolean acceptThirdParty) {
        if (systemCookies == null || webView == null) return;
        try {
            systemCookies.setAcceptThirdPartyCookies(webView, acceptThirdParty);
        } catch (Throwable ignored) {
        }
    }

    public List<CookieEntry> getCookiesForUrl(String url) {
        List<CookieEntry> list = new ArrayList<>();
        if (systemCookies == null || url == null || url.isEmpty() || url.startsWith("zuki://")) return list;
        String raw;
        try {
            raw = systemCookies.getCookie(url);
        } catch (Throwable e) {
            return list;
        }
        if (raw == null || raw.trim().isEmpty()) return list;
        String[] parts = raw.split(";");
        for (String part : parts) {
            String trimmed = part.trim();
            int eq = trimmed.indexOf('=');
            if (eq > 0) {
                list.add(new CookieEntry(
                        trimmed.substring(0, eq).trim(),
                        trimmed.substring(eq + 1).trim(),
                        url));
            }
        }
        return list;
    }

    public String getRawCookieHeader(String url) {
        if (systemCookies == null || url == null || url.isEmpty()) return "";
        try {
            String raw = systemCookies.getCookie(url);
            return raw == null ? "" : raw;
        } catch (Throwable e) {
            return "";
        }
    }

    public void setCookie(String url, String name, String value) {
        if (systemCookies == null || url == null || name == null || name.trim().isEmpty()) return;
        String safeName = sanitizeToken(name.trim());
        String safeValue = sanitizeValue(value == null ? "" : value);
        if (safeName.isEmpty()) return;
        try {
            systemCookies.setCookie(url, safeName + "=" + safeValue + "; Path=/");
            systemCookies.flush();
        } catch (Throwable ignored) {
        }
    }

    public void setCookieWithAttributes(String url, String name, String value,
                                        String domain, boolean hostOnly, boolean httpOnly,
                                        String path, String sameSite, boolean secure,
                                        boolean session, double expirationDate, String storeId) {
        if (url == null || name == null || name.trim().isEmpty()) return;
        String host = BrowserManager.getHost(url).toLowerCase(Locale.ROOT);
        String safeName = sanitizeToken(name.trim());
        if (safeName.isEmpty()) return;
        String safeValue = sanitizeValue(value == null ? "" : value);
        String safePath = sanitizePath(path);
        String safeSameSite = normalizeSameSite(sameSite);
        boolean isHttps = url.toLowerCase(Locale.ROOT).startsWith("https://");
        String safeDomain = sanitizeDomain(domain, host);

        StringBuilder header = new StringBuilder();
        header.append(safeName).append("=").append(safeValue);
        header.append("; Path=").append(safePath);

        if (!hostOnly && !safeDomain.isEmpty()) {
            String bareDomain = safeDomain.startsWith(".") ? safeDomain.substring(1) : safeDomain;
            if (host.equals(bareDomain) || host.endsWith("." + bareDomain)) {
                header.append("; Domain=").append(safeDomain);
            }
        }
        if (secure && isHttps) {
            header.append("; Secure");
        }
        if (httpOnly) {
            header.append("; HttpOnly");
        }
        String sameSiteHeader = toHeaderSameSite(safeSameSite);
        if (!sameSiteHeader.isEmpty() && (!"None".equals(sameSiteHeader) || isHttps)) {
            header.append("; SameSite=").append(sameSiteHeader);
        }
        if (!session && expirationDate > 0) {
            long expMs = Math.round(expirationDate * 1000.0);
            SimpleDateFormat fmt = new SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);
            fmt.setTimeZone(TimeZone.getTimeZone("GMT"));
            header.append("; Expires=").append(fmt.format(new Date(expMs)));
        }

        if (systemCookies != null) {
            try {
                systemCookies.setCookie(url, header.toString());
                systemCookies.flush();
            } catch (Throwable ignored) {
            }
        }

        CookieMeta meta = new CookieMeta();
        meta.domain = safeDomain.isEmpty() ? host : safeDomain;
        meta.hostOnly = hostOnly;
        meta.httpOnly = httpOnly;
        meta.path = safePath;
        meta.sameSite = safeSameSite;
        meta.secure = secure;
        meta.session = session;
        meta.expirationDate = expirationDate;
        meta.storeId = (storeId == null || storeId.trim().isEmpty()) ? "0" : storeId.trim();
        metadataCache.put(metaKey(host, safeName), meta);
    }

    public void deleteCookie(String url, String name) {
        if (url == null || name == null) return;
        String host = BrowserManager.getHost(url).toLowerCase(Locale.ROOT);
        String safeName = sanitizeToken(name.trim());
        if (systemCookies != null) {
            try {
                systemCookies.setCookie(url, safeName + "=; Max-Age=0; Path=/");
                systemCookies.flush();
            } catch (Throwable ignored) {
            }
        }
        metadataCache.remove(metaKey(host, safeName));
    }

    public void clearCookiesForUrl(String url) {
        for (CookieEntry entry : getCookiesForUrl(url)) {
            deleteCookie(url, entry.name);
        }
    }

    public void clearAllCookies() {
        metadataCache.clear();
        if (systemCookies != null) {
            try {
                systemCookies.removeAllCookies(null);
                systemCookies.flush();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * Exports cookies for the given URL strictly as a JSON array [] with name & value FIRST
     * followed by full standard attributes (domain, expirationDate, hostOnly, httpOnly,
     * path, sameSite, secure, session, storeId, id) and zero wrapper object or extra text.
     */
    public String exportCookiesArrayJson(String url) {
        if (url == null || url.isEmpty() || url.startsWith("zuki://")) {
            return "[]";
        }
        List<CookieEntry> cookies = getCookiesForUrl(url);
        if (cookies.isEmpty()) {
            return "[]";
        }
        String host = BrowserManager.getHost(url).toLowerCase(Locale.ROOT);
        boolean isHttps = url.toLowerCase(Locale.ROOT).startsWith("https://");
        StringBuilder sb = new StringBuilder();
        sb.append("[\n");
        int id = 1;
        for (int i = 0; i < cookies.size(); i++) {
            CookieEntry c = cookies.get(i);
            CookieMeta meta = metadataCache.get(metaKey(host, c.name));
            String domain = (meta != null && meta.domain != null && !meta.domain.isEmpty()) ? meta.domain : host;
            boolean hostOnly = meta != null ? meta.hostOnly : !domain.startsWith(".");
            boolean httpOnly = meta != null && meta.httpOnly;
            String path = (meta != null && meta.path != null && !meta.path.isEmpty()) ? meta.path : "/";
            String sameSite = (meta != null && meta.sameSite != null) ? meta.sameSite : "unspecified";
            boolean secure = meta != null ? meta.secure : isHttps;
            boolean session = meta == null || meta.session;
            double expirationDate = meta != null ? meta.expirationDate : 0;
            String storeId = (meta != null && meta.storeId != null) ? meta.storeId : "0";

            sb.append("  {\n");
            sb.append("    \"name\": ").append(JSONObject.quote(c.name)).append(",\n");
            sb.append("    \"value\": ").append(JSONObject.quote(c.value)).append(",\n");
            sb.append("    \"domain\": ").append(JSONObject.quote(domain)).append(",\n");
            if (!session && expirationDate > 0) {
                if (expirationDate == Math.rint(expirationDate)) {
                    sb.append("    \"expirationDate\": ").append((long) expirationDate).append(",\n");
                } else {
                    sb.append("    \"expirationDate\": ").append(expirationDate).append(",\n");
                }
            }
            sb.append("    \"hostOnly\": ").append(hostOnly).append(",\n");
            sb.append("    \"httpOnly\": ").append(httpOnly).append(",\n");
            sb.append("    \"path\": ").append(JSONObject.quote(path)).append(",\n");
            sb.append("    \"sameSite\": ").append(JSONObject.quote(sameSite)).append(",\n");
            sb.append("    \"secure\": ").append(secure).append(",\n");
            sb.append("    \"session\": ").append(session).append(",\n");
            sb.append("    \"storeId\": ").append(JSONObject.quote(storeId)).append(",\n");
            sb.append("    \"id\": ").append(id++).append("\n");
            sb.append("  }");
            if (i < cookies.size() - 1) sb.append(",");
            sb.append("\n");
        }
        sb.append("]");
        return sb.toString();
    }

    /**
     * Imports cookies strictly from a JSON array [] into the given http/https URL,
     * applying hostOnly, httpOnly, path, sameSite, secure, session, expirationDate, domain, and storeId.
     */
    public int importCookiesArrayJson(String url, String jsonArrayStr) throws Exception {
        if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            throw new IllegalArgumentException("Open a valid http/https website first");
        }
        String trimmed = jsonArrayStr == null ? "" : jsonArrayStr.trim();
        JSONArray arr = new JSONArray(trimmed.isEmpty() ? "[]" : trimmed);
        String defaultHost = BrowserManager.getHost(url).toLowerCase(Locale.ROOT);
        boolean defaultSecure = url.toLowerCase(Locale.ROOT).startsWith("https://");
        int count = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String name = o.optString("name", "").trim();
            if (name.isEmpty()) continue;
            String value = o.optString("value", "");
            String domain = o.optString("domain", defaultHost);
            boolean hostOnly = o.has("hostOnly") ? o.optBoolean("hostOnly", true) : !domain.startsWith(".");
            boolean httpOnly = o.optBoolean("httpOnly", false);
            String path = o.optString("path", "/");
            String sameSite = o.optString("sameSite", "unspecified");
            boolean secure = o.has("secure") ? o.optBoolean("secure", defaultSecure) : defaultSecure;
            double expirationDate = o.has("expirationDate") ? o.optDouble("expirationDate", 0) : 0;
            boolean session = o.has("session") ? o.optBoolean("session", expirationDate <= 0) : (expirationDate <= 0);
            String storeId = o.optString("storeId", "0");

            setCookieWithAttributes(url, name, value, domain, hostOnly, httpOnly,
                    path, sameSite, secure, session, expirationDate, storeId);
            count++;
        }
        return count;
    }

    private static String metaKey(String host, String name) {
        return host + "|" + name;
    }

    private static String sanitizeToken(String s) {
        return s.replaceAll("[\\r\\n;=]", "").trim();
    }

    private static String sanitizeValue(String s) {
        return s.replaceAll("[\\r\\n;]", "");
    }

    private static String sanitizePath(String path) {
        if (path == null) return "/";
        String p = path.replaceAll("[\\r\\n;]", "").trim();
        if (p.isEmpty() || !p.startsWith("/")) return "/";
        return p;
    }

    private static String sanitizeDomain(String domain, String fallbackHost) {
        if (domain == null) return fallbackHost;
        String d = domain.replaceAll("[\\r\\n; ]", "").toLowerCase(Locale.ROOT);
        return d.isEmpty() ? fallbackHost : d;
    }

    private static String normalizeSameSite(String sameSite) {
        if (sameSite == null) return "unspecified";
        String s = sameSite.trim().toLowerCase(Locale.ROOT);
        switch (s) {
            case "no_restriction":
            case "none":
                return "no_restriction";
            case "lax":
                return "lax";
            case "strict":
                return "strict";
            default:
                return "unspecified";
        }
    }

    private static String toHeaderSameSite(String normalized) {
        switch (normalized) {
            case "no_restriction": return "None";
            case "lax": return "Lax";
            case "strict": return "Strict";
            default: return "";
        }
    }
}
