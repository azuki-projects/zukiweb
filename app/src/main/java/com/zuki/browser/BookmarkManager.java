package com.zuki.browser;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * SQLite-backed bookmark manager with folders, search, and JSON import/export.
 */
public class BookmarkManager {
    private final StorageManager storage;

    public static class BookmarkItem {
        public final long id;
        public final String title;
        public final String url;
        public final String folder;
        public final long createdAt;

        public BookmarkItem(long id, String title, String url, String folder, long createdAt) {
            this.id = id;
            this.title = title;
            this.url = url;
            this.folder = folder;
            this.createdAt = createdAt;
        }
    }

    public BookmarkManager(Context context) {
        this.storage = StorageManager.getInstance(context);
    }

    public boolean addBookmark(String title, String url, String folder) {
        if (url == null || url.trim().isEmpty()) return false;
        String cleanTitle = (title == null || title.trim().isEmpty()) ? url : title.trim();
        String cleanFolder = (folder == null || folder.trim().isEmpty()) ? "General" : folder.trim();
        ContentValues cv = new ContentValues();
        cv.put("title", cleanTitle);
        cv.put("url", url.trim());
        cv.put("folder", cleanFolder);
        cv.put("created_at", System.currentTimeMillis());
        long res = storage.getWritableDatabase().insertWithOnConflict(
                "bookmarks", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
        return res != -1;
    }

    public boolean removeBookmark(long id) {
        return storage.getWritableDatabase().delete("bookmarks", "id=?",
                new String[]{String.valueOf(id)}) > 0;
    }

    public boolean removeByUrl(String url) {
        if (url == null) return false;
        return storage.getWritableDatabase().delete("bookmarks", "url=?",
                new String[]{url.trim()}) > 0;
    }

    public boolean isBookmarked(String url) {
        if (url == null || url.isEmpty()) return false;
        try (Cursor c = storage.getReadableDatabase().query("bookmarks",
                new String[]{"id"}, "url=?", new String[]{url.trim()}, null, null, null)) {
            return c.moveToFirst();
        }
    }

    public List<BookmarkItem> getAll(String query) {
        List<BookmarkItem> list = new ArrayList<>();
        String selection = null;
        String[] args = null;
        if (query != null && !query.trim().isEmpty()) {
            String like = "%" + query.trim() + "%";
            selection = "title LIKE ? OR url LIKE ? OR folder LIKE ?";
            args = new String[]{like, like, like};
        }
        try (Cursor c = storage.getReadableDatabase().query("bookmarks",
                new String[]{"id", "title", "url", "folder", "created_at"},
                selection, args, null, null, "created_at DESC")) {
            while (c.moveToNext()) {
                list.add(new BookmarkItem(c.getLong(0), c.getString(1), c.getString(2),
                        c.getString(3), c.getLong(4)));
            }
        }
        return list;
    }

    public String exportAsJson() {
        JSONArray arr = new JSONArray();
        for (BookmarkItem item : getAll(null)) {
            try {
                JSONObject o = new JSONObject();
                o.put("title", item.title);
                o.put("url", item.url);
                o.put("folder", item.folder);
                o.put("createdAt", item.createdAt);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        try {
            return arr.toString(2);
        } catch (Exception e) {
            return arr.toString();
        }
    }

    public int importFromJson(String json) {
        int count = 0;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String url = o.optString("url", "");
                if (!url.isEmpty() && addBookmark(o.optString("title", url), url, o.optString("folder", "Imported"))) {
                    count++;
                }
            }
        } catch (Exception ignored) {
        }
        return count;
    }
}
