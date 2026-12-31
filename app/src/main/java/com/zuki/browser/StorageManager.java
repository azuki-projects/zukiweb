package com.zuki.browser;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Parameterized SQLite local database manager for Zuki Browser.
 * Stores bookmarks, browsing history, downloads, per-site settings,
 * Script Lab scripts, isolated plugin storage, and plugin metadata.
 */
public class StorageManager extends SQLiteOpenHelper {
    private static final String DB_NAME = "zuki_browser.db";
    private static final int DB_VERSION = 1;

    private static StorageManager instance;

    public static synchronized StorageManager getInstance(Context context) {
        if (instance == null) {
            instance = new StorageManager(context.getApplicationContext());
        }
        return instance;
    }

    private StorageManager(Context context) {
        super(context, DB_NAME, null, DB_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE bookmarks (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "title TEXT NOT NULL, " +
                "url TEXT NOT NULL UNIQUE, " +
                "folder TEXT DEFAULT 'General', " +
                "created_at INTEGER NOT NULL)");

        db.execSQL("CREATE TABLE history (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "title TEXT, " +
                "url TEXT NOT NULL, " +
                "visited_at INTEGER NOT NULL)");

        db.execSQL("CREATE TABLE downloads (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "filename TEXT NOT NULL, " +
                "url TEXT NOT NULL, " +
                "mime_type TEXT, " +
                "local_path TEXT, " +
                "file_size INTEGER DEFAULT 0, " +
                "downloaded_bytes INTEGER DEFAULT 0, " +
                "status TEXT NOT NULL, " +
                "created_at INTEGER NOT NULL)");

        db.execSQL("CREATE TABLE site_settings (" +
                "host TEXT PRIMARY KEY, " +
                "js_enabled INTEGER DEFAULT 1, " +
                "popups_allowed INTEGER DEFAULT 0, " +
                "permissions_json TEXT DEFAULT '{}')");

        db.execSQL("CREATE TABLE scripts (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "name TEXT NOT NULL, " +
                "language TEXT NOT NULL, " +
                "code TEXT NOT NULL, " +
                "updated_at INTEGER NOT NULL)");

        db.execSQL("CREATE TABLE plugin_storage (" +
                "plugin_id TEXT NOT NULL, " +
                "key_name TEXT NOT NULL, " +
                "value_text TEXT, " +
                "PRIMARY KEY (plugin_id, key_name))");

        db.execSQL("CREATE TABLE plugins_state (" +
                "plugin_id TEXT PRIMARY KEY, " +
                "enabled INTEGER DEFAULT 1, " +
                "installed INTEGER DEFAULT 1, " +
                "granted_permissions_json TEXT DEFAULT '[]', " +
                "settings_json TEXT DEFAULT '{}', " +
                "version TEXT DEFAULT '1.0.0', " +
                "is_builtin INTEGER DEFAULT 0, " +
                "installed_at INTEGER NOT NULL)");

        seedDefaultBookmarks(db);
    }

    private void seedDefaultBookmarks(SQLiteDatabase db) {
        long now = System.currentTimeMillis();
        insertSeedBookmark(db, "MDN Web Docs", "https://developer.mozilla.org", "Developer", now);
        insertSeedBookmark(db, "GitHub", "https://github.com", "Developer", now - 1);
        insertSeedBookmark(db, "Can I Use", "https://caniuse.com", "Developer", now - 2);
        insertSeedBookmark(db, "Google", "https://www.google.com", "General", now - 3);
        insertSeedBookmark(db, "Wikipedia", "https://en.wikipedia.org", "General", now - 4);
    }

    private void insertSeedBookmark(SQLiteDatabase db, String title, String url, String folder, long ts) {
        ContentValues cv = new ContentValues();
        cv.put("title", title);
        cv.put("url", url);
        cv.put("folder", folder);
        cv.put("created_at", ts);
        db.insertWithOnConflict("bookmarks", null, cv, SQLiteDatabase.CONFLICT_IGNORE);
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // Future migrations go here
    }

    // --- Isolated Plugin Storage (key/value scoped strictly to pluginId) ---

    public void setPluginValue(String pluginId, String key, String value) {
        if (pluginId == null || key == null) return;
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("plugin_id", pluginId);
        cv.put("key_name", key);
        cv.put("value_text", value == null ? "" : value);
        db.insertWithOnConflict("plugin_storage", null, cv, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public String getPluginValue(String pluginId, String key) {
        if (pluginId == null || key == null) return null;
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query("plugin_storage",
                new String[]{"value_text"},
                "plugin_id=? AND key_name=?",
                new String[]{pluginId, key}, null, null, null)) {
            if (c.moveToFirst()) return c.getString(0);
        }
        return null;
    }

    public void removePluginValue(String pluginId, String key) {
        if (pluginId == null || key == null) return;
        SQLiteDatabase db = getWritableDatabase();
        db.delete("plugin_storage", "plugin_id=? AND key_name=?", new String[]{pluginId, key});
    }

    public void clearPluginStorage(String pluginId) {
        if (pluginId == null) return;
        SQLiteDatabase db = getWritableDatabase();
        db.delete("plugin_storage", "plugin_id=?", new String[]{pluginId});
    }

    public Map<String, String> getAllPluginValues(String pluginId) {
        Map<String, String> out = new HashMap<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query("plugin_storage",
                new String[]{"key_name", "value_text"},
                "plugin_id=?",
                new String[]{pluginId}, null, null, null)) {
            while (c.moveToNext()) {
                out.put(c.getString(0), c.getString(1));
            }
        }
        return out;
    }

    // --- Per-Site Settings ---

    public boolean isJsEnabledForHost(String host, boolean defaultValue) {
        if (host == null || host.isEmpty()) return defaultValue;
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query("site_settings",
                new String[]{"js_enabled"},
                "host=?", new String[]{host.toLowerCase()}, null, null, null)) {
            if (c.moveToFirst()) return c.getInt(0) == 1;
        }
        return defaultValue;
    }

    public void setJsEnabledForHost(String host, boolean enabled) {
        if (host == null || host.isEmpty()) return;
        String lower = host.toLowerCase();
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("host", lower);
        cv.put("js_enabled", enabled ? 1 : 0);
        int updated = db.update("site_settings", cv, "host=?", new String[]{lower});
        if (updated == 0) {
            cv.put("popups_allowed", 0);
            cv.put("permissions_json", "{}");
            db.insert("site_settings", null, cv);
        }
    }

    public boolean arePopupsAllowedForHost(String host) {
        if (host == null || host.isEmpty()) return false;
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query("site_settings",
                new String[]{"popups_allowed"},
                "host=?", new String[]{host.toLowerCase()}, null, null, null)) {
            if (c.moveToFirst()) return c.getInt(0) == 1;
        }
        return false;
    }

    public void setPopupsAllowedForHost(String host, boolean allowed) {
        if (host == null || host.isEmpty()) return;
        String lower = host.toLowerCase();
        SQLiteDatabase db = getWritableDatabase();
        ContentValues cv = new ContentValues();
        cv.put("host", lower);
        cv.put("popups_allowed", allowed ? 1 : 0);
        int updated = db.update("site_settings", cv, "host=?", new String[]{lower});
        if (updated == 0) {
            cv.put("js_enabled", 1);
            cv.put("permissions_json", "{}");
            db.insert("site_settings", null, cv);
        }
    }

    public static class SiteSettingItem {
        public final String host;
        public final boolean jsEnabled;
        public final boolean popupsAllowed;
        public final String permissionsJson;

        public SiteSettingItem(String host, boolean jsEnabled, boolean popupsAllowed, String permissionsJson) {
            this.host = host;
            this.jsEnabled = jsEnabled;
            this.popupsAllowed = popupsAllowed;
            this.permissionsJson = permissionsJson;
        }
    }

    public List<SiteSettingItem> getAllSiteSettings() {
        List<SiteSettingItem> list = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        try (Cursor c = db.query("site_settings",
                new String[]{"host", "js_enabled", "popups_allowed", "permissions_json"},
                null, null, null, null, "host ASC")) {
            while (c.moveToNext()) {
                list.add(new SiteSettingItem(
                        c.getString(0),
                        c.getInt(1) == 1,
                        c.getInt(2) == 1,
                        c.getString(3)
                ));
            }
        }
        return list;
    }

    public void deleteSiteSetting(String host) {
        if (host == null) return;
        getWritableDatabase().delete("site_settings", "host=?", new String[]{host.toLowerCase()});
    }
}
