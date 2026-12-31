package com.zuki.browser;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Manages multiple tabs, incognito tabs, thumbnail previews, and recently closed tabs.
 */
public class TabManager {
    private static final int MAX_RECENTLY_CLOSED = 15;

    private final List<BrowserTab> tabs = new ArrayList<>();
    private final Deque<ClosedTab> recentlyClosed = new ArrayDeque<>();
    private int currentIndex = -1;

    public static class ClosedTab {
        public final String title;
        public final String url;
        public final long closedAt;

        public ClosedTab(String title, String url, long closedAt) {
            this.title = title;
            this.url = url;
            this.closedAt = closedAt;
        }
    }

    public List<BrowserTab> getTabs() {
        return new ArrayList<>(tabs);
    }

    public List<ClosedTab> getRecentlyClosed() {
        return new ArrayList<>(recentlyClosed);
    }

    public int getTabCount() {
        return tabs.size();
    }

    public BrowserTab getCurrentTab() {
        if (currentIndex >= 0 && currentIndex < tabs.size()) {
            return tabs.get(currentIndex);
        }
        return null;
    }

    public int getCurrentIndex() {
        return currentIndex;
    }

    public BrowserTab addTab(BrowserTab tab, boolean makeCurrent) {
        tabs.add(tab);
        if (makeCurrent || currentIndex < 0) {
            currentIndex = tabs.size() - 1;
        }
        return tab;
    }

    public BrowserTab findById(String id) {
        if (id == null) return null;
        for (BrowserTab tab : tabs) {
            if (tab.id.equals(id)) return tab;
        }
        return null;
    }

    public boolean switchTo(String tabId) {
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).id.equals(tabId)) {
                captureThumbnail(getCurrentTab());
                currentIndex = i;
                return true;
            }
        }
        return false;
    }

    public boolean switchToIndex(int index) {
        if (index < 0 || index >= tabs.size()) return false;
        captureThumbnail(getCurrentTab());
        currentIndex = index;
        return true;
    }

    public void closeTab(String tabId) {
        int idx = -1;
        for (int i = 0; i < tabs.size(); i++) {
            if (tabs.get(i).id.equals(tabId)) {
                idx = i;
                break;
            }
        }
        if (idx == -1) return;
        BrowserTab removed = tabs.remove(idx);
        if (!removed.isIncognito && removed.url != null && !removed.url.startsWith("zuki://")
                && !removed.url.equals("about:blank")) {
            recentlyClosed.addFirst(new ClosedTab(removed.title, removed.url, System.currentTimeMillis()));
            while (recentlyClosed.size() > MAX_RECENTLY_CLOSED) {
                recentlyClosed.removeLast();
            }
        }
        removed.destroyWebView();
        if (tabs.isEmpty()) {
            currentIndex = -1;
        } else if (currentIndex >= tabs.size()) {
            currentIndex = tabs.size() - 1;
        } else if (idx < currentIndex) {
            currentIndex--;
        }
    }

    public ClosedTab popRecentlyClosed() {
        return recentlyClosed.pollFirst();
    }

    public void captureThumbnail(BrowserTab tab) {
        if (tab == null || tab.webView == null) return;
        View v = tab.webView;
        if (v.getWidth() <= 0 || v.getHeight() <= 0) return;
        try {
            int w = Math.min(360, v.getWidth());
            int h = Math.min(480, Math.round(w * ((float) v.getHeight() / v.getWidth())));
            if (h <= 0) return;
            Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(bmp);
            float scale = (float) w / v.getWidth();
            c.scale(scale, scale);
            v.draw(c);
            tab.thumbnail = bmp;
        } catch (Throwable ignored) {
        }
    }

    public String toTabsJson() {
        JSONArray arr = new JSONArray();
        for (BrowserTab t : tabs) {
            if (t.isIncognito) continue; // Keep incognito tabs isolated from plugins
            try {
                JSONObject o = new JSONObject();
                o.put("id", t.id);
                o.put("title", t.title);
                o.put("url", t.url);
                o.put("active", t == getCurrentTab());
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        return arr.toString();
    }

    public void destroyAll() {
        for (BrowserTab t : tabs) {
            t.destroyWebView();
        }
        tabs.clear();
        currentIndex = -1;
    }
}
