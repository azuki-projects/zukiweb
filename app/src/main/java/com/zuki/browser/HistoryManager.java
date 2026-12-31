package com.zuki.browser;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SQLite-backed browsing history manager with autocomplete suggestions.
 */
public class HistoryManager {
    private final StorageManager storage;
    private final BookmarkManager bookmarkManager;

    public static class HistoryItem {
        public final long id;
        public final String title;
        public final String url;
        public final long visitedAt;

        public HistoryItem(long id, String title, String url, long visitedAt) {
            this.id = id;
            this.title = title;
            this.url = url;
            this.visitedAt = visitedAt;
        }
    }

    public HistoryManager(Context context) {
        this.storage = StorageManager.getInstance(context);
        this.bookmarkManager = new BookmarkManager(context);
    }

    public void recordVisit(String title, String url, boolean isIncognito) {
        if (isIncognito || url == null || url.isEmpty() || url.startsWith("zuki://")
                || url.startsWith("about:") || url.startsWith("data:") || url.startsWith("file:///android_asset")) {
            return;
        }
        ContentValues cv = new ContentValues();
        cv.put("title", (title == null || title.trim().isEmpty()) ? url : title.trim());
        cv.put("url", url);
        cv.put("visited_at", System.currentTimeMillis());
        storage.getWritableDatabase().insert("history", null, cv);
    }

    public List<HistoryItem> getAll(String query) {
        List<HistoryItem> list = new ArrayList<>();
        String selection = null;
        String[] args = null;
        if (query != null && !query.trim().isEmpty()) {
            String like = "%" + query.trim() + "%";
            selection = "title LIKE ? OR url LIKE ?";
            args = new String[]{like, like};
        }
        try (Cursor c = storage.getReadableDatabase().query("history",
                new String[]{"id", "title", "url", "visited_at"},
                selection, args, null, null, "visited_at DESC", "250")) {
            while (c.moveToNext()) {
                list.add(new HistoryItem(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)));
            }
        }
        return list;
    }

    public void deleteItem(long id) {
        storage.getWritableDatabase().delete("history", "id=?", new String[]{String.valueOf(id)});
    }

    public void clearAll() {
        storage.getWritableDatabase().delete("history", null, null);
    }

    /**
     * Combines matching bookmarks and recent history URLs for address bar autocomplete.
     */
    public List<String[]> getAutocompleteSuggestions(String query) {
        Map<String, String> dedup = new LinkedHashMap<>();
        if (query == null || query.trim().isEmpty()) {
            return new ArrayList<>();
        }
        for (BookmarkManager.BookmarkItem bm : bookmarkManager.getAll(query)) {
            if (!dedup.containsKey(bm.url)) dedup.put(bm.url, bm.title);
            if (dedup.size() >= 5) break;
        }
        for (HistoryItem hi : getAll(query)) {
            if (!dedup.containsKey(hi.url)) dedup.put(hi.url, hi.title);
            if (dedup.size() >= 8) break;
        }
        List<String[]> results = new ArrayList<>();
        for (Map.Entry<String, String> e : dedup.entrySet()) {
            results.add(new String[]{e.getValue(), e.getKey()});
        }
        return results;
    }
}
