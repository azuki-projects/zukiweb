package com.zuki.browser;

import android.os.Handler;
import android.os.Looper;
import android.webkit.WebResourceRequest;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Monitors webpage HTTP/HTTPS requests via WebViewClient.shouldInterceptRequest
 * and enriched XHR/Fetch telemetry injected into the page.
 */
public class NetworkInspector {
    private static final int MAX_REQUESTS = 400;

    private final List<NetworkEntry> entries = new ArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private NetworkListener listener;

    public interface NetworkListener {
        void onNetworkUpdated();
    }

    public static class NetworkEntry {
        public final String url;
        public final String method;
        public final int statusCode;
        public final String type;
        public final long durationMs;
        public final boolean blocked;
        public final long timestamp;
        public final Map<String, String> requestHeaders;
        public final Map<String, String> responseHeaders;

        public NetworkEntry(String url, String method, int statusCode, String type,
                            long durationMs, boolean blocked,
                            Map<String, String> requestHeaders,
                            Map<String, String> responseHeaders) {
            this.url = url == null ? "" : url;
            this.method = method == null ? "GET" : method;
            this.statusCode = statusCode;
            this.type = type == null ? "other" : type;
            this.durationMs = durationMs;
            this.blocked = blocked;
            this.timestamp = System.currentTimeMillis();
            this.requestHeaders = requestHeaders == null ? new HashMap<>() : requestHeaders;
            this.responseHeaders = responseHeaders == null ? new HashMap<>() : responseHeaders;
        }

        public String formattedTime() {
            return new SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(new Date(timestamp));
        }

        public String toFormattedDetails() {
            StringBuilder sb = new StringBuilder();
            sb.append("URL: ").append(url).append("\n");
            sb.append("Method: ").append(method).append("\n");
            sb.append("Status: ").append(blocked ? "BLOCKED (Tracker)" : (statusCode > 0 ? statusCode : "Pending/Native")).append("\n");
            sb.append("Type: ").append(type).append("\n");
            sb.append("Duration: ").append(durationMs >= 0 ? durationMs + " ms" : "N/A").append("\n");
            sb.append("Time: ").append(formattedTime()).append("\n");
            sb.append("\n--- Request Headers ---\n");
            if (requestHeaders.isEmpty()) sb.append("(none captured)\n");
            for (Map.Entry<String, String> e : requestHeaders.entrySet()) {
                sb.append(e.getKey()).append(": ").append(e.getValue()).append("\n");
            }
            sb.append("\n--- Response Headers ---\n");
            if (responseHeaders.isEmpty()) sb.append("(none captured)\n");
            for (Map.Entry<String, String> e : responseHeaders.entrySet()) {
                sb.append(e.getKey()).append(": ").append(e.getValue()).append("\n");
            }
            return sb.toString();
        }
    }

    public void setListener(NetworkListener listener) {
        this.listener = listener;
    }

    public void recordNativeRequest(WebResourceRequest request, boolean blocked) {
        if (request == null || request.getUrl() == null) return;
        String url = request.getUrl().toString();
        if (url.startsWith("data:") || url.startsWith("about:") || url.startsWith("zuki://")) return;
        String method = request.getMethod() == null ? "GET" : request.getMethod();
        Map<String, String> reqHeaders = new HashMap<>();
        if (request.getRequestHeaders() != null) {
            reqHeaders.putAll(request.getRequestHeaders());
        }
        String type = request.isForMainFrame() ? "document" : guessResourceType(url);
        addEntry(new NetworkEntry(url, method, blocked ? 0 : 200, type, blocked ? 0 : -1, blocked, reqHeaders, new HashMap<>()));
    }

    public void recordTelemetryJson(String json) {
        if (json == null || json.isEmpty()) return;
        try {
            JSONObject o = new JSONObject(json);
            String url = o.optString("url", "");
            String method = o.optString("method", "GET");
            int status = o.optInt("status", 0);
            String type = o.optString("type", "fetch");
            long duration = o.optLong("duration", -1);
            Map<String, String> reqH = jsonToMap(o.optJSONObject("reqHeaders"));
            Map<String, String> resH = jsonToMap(o.optJSONObject("resHeaders"));
            addEntry(new NetworkEntry(url, method, status, type, duration, false, reqH, resH));
        } catch (Exception ignored) {
        }
    }

    private Map<String, String> jsonToMap(JSONObject obj) {
        Map<String, String> map = new HashMap<>();
        if (obj == null) return map;
        JSONArray names = obj.names();
        if (names == null) return map;
        for (int i = 0; i < names.length(); i++) {
            String key = names.optString(i);
            map.put(key, obj.optString(key, ""));
        }
        return map;
    }

    private void addEntry(NetworkEntry entry) {
        synchronized (entries) {
            entries.add(0, entry);
            while (entries.size() > MAX_REQUESTS) {
                entries.remove(entries.size() - 1);
            }
        }
        mainHandler.post(() -> {
            if (listener != null) listener.onNetworkUpdated();
        });
    }

    public List<NetworkEntry> getEntries(String query, String typeFilter) {
        List<NetworkEntry> out = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        synchronized (entries) {
            for (NetworkEntry e : entries) {
                if (typeFilter != null && !typeFilter.equals("ALL")) {
                    if (typeFilter.equals("BLOCKED") && !e.blocked) continue;
                    if (!typeFilter.equals("BLOCKED") && !e.type.equalsIgnoreCase(typeFilter)) continue;
                }
                if (!q.isEmpty() && !e.url.toLowerCase(Locale.US).contains(q)
                        && !e.method.toLowerCase(Locale.US).contains(q)) {
                    continue;
                }
                out.add(e);
            }
        }
        return out;
    }

    public int getTotalCount() {
        synchronized (entries) {
            return entries.size();
        }
    }

    public void clear() {
        synchronized (entries) {
            entries.clear();
        }
        mainHandler.post(() -> {
            if (listener != null) listener.onNetworkUpdated();
        });
    }

    public String exportAsJson() {
        JSONArray arr = new JSONArray();
        synchronized (entries) {
            for (NetworkEntry e : entries) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("url", e.url);
                    o.put("method", e.method);
                    o.put("status", e.statusCode);
                    o.put("type", e.type);
                    o.put("durationMs", e.durationMs);
                    o.put("blocked", e.blocked);
                    o.put("time", e.formattedTime());
                    o.put("requestHeaders", new JSONObject(e.requestHeaders));
                    o.put("responseHeaders", new JSONObject(e.responseHeaders));
                    arr.put(o);
                } catch (Exception ignored) {
                }
            }
        }
        try {
            return arr.toString(2);
        } catch (Exception e) {
            return arr.toString();
        }
    }

    private String guessResourceType(String url) {
        String lower = url.toLowerCase(Locale.US);
        int q = lower.indexOf('?');
        if (q >= 0) lower = lower.substring(0, q);
        if (lower.endsWith(".js") || lower.endsWith(".mjs")) return "script";
        if (lower.endsWith(".css")) return "stylesheet";
        if (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") || lower.endsWith(".svg") || lower.endsWith(".gif") || lower.endsWith(".ico"))
            return "image";
        if (lower.endsWith(".woff") || lower.endsWith(".woff2") || lower.endsWith(".ttf")) return "font";
        if (lower.endsWith(".json")) return "fetch";
        return "other";
    }

    /**
     * JavaScript snippet that monitors fetch() and XMLHttpRequest calls and emits structured
     * telemetry via console prefix "__ZUKI_NET__:" so no extra JavaScriptInterface is exposed
     * to untrusted external web pages.
     */
    public static String getNetworkHookScript() {
        return "(function(){ if (window.__zukiNetHooked) return; window.__zukiNetHooked = true;" +
                "const emit = (d) => { try { console.debug('__ZUKI_NET__:' + JSON.stringify(d)); } catch(e){} };" +
                "const origFetch = window.fetch;" +
                "if (origFetch) { window.fetch = function(input, init) {" +
                "  const t0 = performance.now();" +
                "  const url = (typeof input === 'string') ? input : (input && input.url ? input.url : String(input));" +
                "  const method = (init && init.method) || (input && input.method) || 'GET';" +
                "  const reqH = {};" +
                "  try { if (init && init.headers) new Headers(init.headers).forEach((v,k)=>{ if(k.toLowerCase()!=='authorization'&&k.toLowerCase()!=='cookie') reqH[k]=v; }); } catch(e){}" +
                "  return origFetch.apply(this, arguments).then(res => {" +
                "    const resH = {}; try { res.headers.forEach((v,k)=>{ if(k.toLowerCase()!=='set-cookie') resH[k]=v; }); } catch(e){}" +
                "    emit({url, method: method.toUpperCase(), status: res.status, type: 'fetch', duration: Math.round(performance.now()-t0), reqHeaders: reqH, resHeaders: resH});" +
                "    return res;" +
                "  }).catch(err => {" +
                "    emit({url, method: method.toUpperCase(), status: 0, type: 'fetch', duration: Math.round(performance.now()-t0), reqHeaders: reqH, resHeaders: {error: String(err)}});" +
                "    throw err;" +
                "  });" +
                "}; }" +
                "const OrigXHR = window.XMLHttpRequest;" +
                "if (OrigXHR) { const origOpen = OrigXHR.prototype.open; const origSend = OrigXHR.prototype.send; const origSetH = OrigXHR.prototype.setRequestHeader;" +
                "  OrigXHR.prototype.open = function(m, u) { this.__zm = m; this.__zu = u; this.__zrh = {}; return origOpen.apply(this, arguments); };" +
                "  OrigXHR.prototype.setRequestHeader = function(k, v) { if(this.__zrh && k.toLowerCase()!=='authorization' && k.toLowerCase()!=='cookie') this.__zrh[k]=v; return origSetH.apply(this, arguments); };" +
                "  OrigXHR.prototype.send = function() { const t0 = performance.now(); const self = this;" +
                "    this.addEventListener('loadend', function() {" +
                "      const resH = {}; try { (self.getAllResponseHeaders()||'').trim().split(/\\r?\\n/).forEach(l=>{ const i=l.indexOf(':'); if(i>0){ const k=l.slice(0,i).trim(); if(k.toLowerCase()!=='set-cookie') resH[k]=l.slice(i+1).trim(); } }); } catch(e){}" +
                "      emit({url: String(self.__zu||''), method: String(self.__zm||'GET').toUpperCase(), status: self.status, type: 'xhr', duration: Math.round(performance.now()-t0), reqHeaders: self.__zrh||{}, resHeaders: resH});" +
                "    }); return origSend.apply(this, arguments); };" +
                "} })();";
    }
}
