package com.zuki.browser;

import android.os.Handler;
import android.os.Looper;
import android.webkit.ConsoleMessage;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Captures browser console output (log/warn/error/info), maintains command history,
 * executes live JavaScript on the active WebView, and exports logs.
 */
public class ConsoleManager {
    private static final int MAX_ENTRIES = 500;
    private static final int MAX_HISTORY = 100;

    private final List<LogEntry> entries = new ArrayList<>();
    private final List<String> commandHistory = new ArrayList<>();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private int historyCursor = -1;
    private ConsoleListener listener;

    public interface ConsoleListener {
        void onConsoleUpdated();
    }

    public static class LogEntry {
        public final String level; // LOG, WARN, ERROR, INFO, CMD, RESULT
        public final String message;
        public final String source;
        public final int line;
        public final long timestamp;

        public LogEntry(String level, String message, String source, int line) {
            this.level = level;
            this.message = message == null ? "" : message;
            this.source = source == null ? "" : source;
            this.line = line;
            this.timestamp = System.currentTimeMillis();
        }

        public String formattedTime() {
            return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(timestamp));
        }
    }

    public void setListener(ConsoleListener listener) {
        this.listener = listener;
    }

    public void recordConsoleMessage(ConsoleMessage cm) {
        if (cm == null) return;
        String lvl;
        switch (cm.messageLevel()) {
            case ERROR: lvl = "ERROR"; break;
            case WARNING: lvl = "WARN"; break;
            case DEBUG:
            case LOG: lvl = "LOG"; break;
            case TIP:
            default: lvl = "INFO"; break;
        }
        String src = cm.sourceId() == null ? "" : cm.sourceId();
        int slash = src.lastIndexOf('/');
        if (slash >= 0 && slash < src.length() - 1) src = src.substring(slash + 1);
        addEntry(new LogEntry(lvl, cm.message(), src, cm.lineNumber()));
    }

    public void log(String level, String message, String source) {
        addEntry(new LogEntry(level, message, source, 0));
    }

    private void addEntry(LogEntry entry) {
        synchronized (entries) {
            entries.add(entry);
            while (entries.size() > MAX_ENTRIES) {
                entries.remove(0);
            }
        }
        mainHandler.post(() -> {
            if (listener != null) listener.onConsoleUpdated();
        });
    }

    public List<LogEntry> getEntries(String levelFilter) {
        synchronized (entries) {
            if (levelFilter == null || levelFilter.equals("ALL")) {
                return new ArrayList<>(entries);
            }
            List<LogEntry> filtered = new ArrayList<>();
            for (LogEntry e : entries) {
                if (levelFilter.equals(e.level) ||
                        (levelFilter.equals("ERROR") && e.level.equals("ERROR"))) {
                    filtered.add(e);
                }
            }
            return filtered;
        }
    }

    public int getErrorCount() {
        int count = 0;
        synchronized (entries) {
            for (LogEntry e : entries) {
                if ("ERROR".equals(e.level)) count++;
            }
        }
        return count;
    }

    public void clear() {
        synchronized (entries) {
            entries.clear();
        }
        mainHandler.post(() -> {
            if (listener != null) listener.onConsoleUpdated();
        });
    }

    public void executeScript(WebView webView, String code) {
        if (code == null || code.trim().isEmpty()) return;
        String trimmed = code.trim();
        addToHistory(trimmed);
        log("CMD", "> " + trimmed, "console");

        if (webView == null) {
            log("ERROR", "No active webpage to evaluate script.", "console");
            return;
        }

        String wrapped = "(function(){ try { var __r = (0, eval)(" + quoteJs(trimmed) + "); " +
                "if (typeof __r === 'object' && __r !== null) { try { return JSON.stringify(__r, null, 2); } catch(e) { return String(__r); } } " +
                "return String(__r); } catch(e) { return '__ZUKI_ERR__:' + (e.stack || e.message || String(e)); } })();";

        webView.evaluateJavascript(wrapped, value -> {
            if (value == null || "null".equals(value)) {
                log("RESULT", "undefined", "eval");
                return;
            }
            String decoded = unquoteJs(value);
            if (decoded.startsWith("__ZUKI_ERR__:")) {
                log("ERROR", decoded.substring("__ZUKI_ERR__:".length()), "eval");
            } else {
                log("RESULT", "← " + decoded, "eval");
            }
        });
    }

    private void addToHistory(String cmd) {
        if (commandHistory.isEmpty() || !commandHistory.get(commandHistory.size() - 1).equals(cmd)) {
            commandHistory.add(cmd);
            while (commandHistory.size() > MAX_HISTORY) commandHistory.remove(0);
        }
        historyCursor = commandHistory.size();
    }

    public String getPrevCommand() {
        if (commandHistory.isEmpty()) return "";
        if (historyCursor > 0) historyCursor--;
        return commandHistory.get(historyCursor);
    }

    public String getNextCommand() {
        if (commandHistory.isEmpty()) return "";
        if (historyCursor < commandHistory.size() - 1) {
            historyCursor++;
            return commandHistory.get(historyCursor);
        }
        historyCursor = commandHistory.size();
        return "";
    }

    public List<String> getCommandHistory() {
        return new ArrayList<>(commandHistory);
    }

    public String exportAsJson() {
        JSONArray arr = new JSONArray();
        synchronized (entries) {
            for (LogEntry e : entries) {
                try {
                    JSONObject o = new JSONObject();
                    o.put("time", e.formattedTime());
                    o.put("level", e.level);
                    o.put("message", e.message);
                    o.put("source", e.source);
                    o.put("line", e.line);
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

    public static String quoteJs(String s) {
        return JSONObject.quote(s);
    }

    public static String unquoteJs(String s) {
        if (s == null) return "";
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            try {
                return new JSONArray("[" + s + "]").getString(0);
            } catch (Exception ignored) {
            }
        }
        return s;
    }
}
