package com.zuki.browser;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;

import org.json.JSONArray;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Manages plugin permissions: defines capabilities, tracks sensitive permissions
 * requiring user consent, persists granted permissions in SQLite, and validates
 * every API bridge call strictly.
 */
public class PluginPermissionManager {
    public static final String PERM_BROWSER_READ = "browser.read";
    public static final String PERM_BROWSER_NAV = "browser.navigation";
    public static final String PERM_BROWSER_SCRIPT = "browser.script";
    public static final String PERM_TABS_READ = "tabs.read";
    public static final String PERM_TABS_MANAGE = "tabs.manage";
    public static final String PERM_CLIPBOARD_WRITE = "clipboard.write";
    public static final String PERM_UI_PANEL = "ui.panel";
    public static final String PERM_UI_NOTIFY = "ui.notification";
    public static final String PERM_STORAGE = "storage.local";
    public static final String PERM_DEVTOOLS = "devtools.read";
    public static final String PERM_COOKIES_SESSION = "cookies.session";

    private static final Set<String> SENSITIVE_PERMS = new HashSet<>(Arrays.asList(
            PERM_BROWSER_SCRIPT,
            PERM_TABS_MANAGE,
            PERM_CLIPBOARD_WRITE,
            PERM_DEVTOOLS,
            PERM_COOKIES_SESSION
    ));

    private static final Map<String, String> PERM_LABELS = new HashMap<>();
    static {
        PERM_LABELS.put(PERM_BROWSER_READ, "Read current page URL, title, and HTML source");
        PERM_LABELS.put(PERM_BROWSER_NAV, "Reload or navigate back/forward");
        PERM_LABELS.put(PERM_BROWSER_SCRIPT, "Run custom JavaScript on the active webpage (Sensitive)");
        PERM_LABELS.put(PERM_TABS_READ, "List open non-private browser tabs");
        PERM_LABELS.put(PERM_TABS_MANAGE, "Open or close browser tabs (Sensitive)");
        PERM_LABELS.put(PERM_CLIPBOARD_WRITE, "Copy text to the device clipboard (Sensitive)");
        PERM_LABELS.put(PERM_UI_PANEL, "Open HTML utility panels inside Zuki Browser");
        PERM_LABELS.put(PERM_UI_NOTIFY, "Display toast notifications");
        PERM_LABELS.put(PERM_STORAGE, "Store isolated key/value data for this plugin");
        PERM_LABELS.put(PERM_DEVTOOLS, "Write logs & trigger DevTools inspection (Sensitive)");
        PERM_LABELS.put(PERM_COOKIES_SESSION, "Export & import site cookies, localStorage & sessionStorage login JSON (Sensitive)");
    }

    private final StorageManager storage;

    public PluginPermissionManager(Context context) {
        this.storage = StorageManager.getInstance(context);
    }

    public static String describePermission(String perm) {
        String d = PERM_LABELS.get(perm);
        return d != null ? d : perm;
    }

    public static boolean isSensitive(String perm) {
        return SENSITIVE_PERMS.contains(perm);
    }

    public Set<String> getGrantedPermissions(String pluginId) {
        Set<String> set = new HashSet<>();
        try (Cursor c = storage.getReadableDatabase().query("plugins_state",
                new String[]{"granted_permissions_json"},
                "plugin_id=?", new String[]{pluginId}, null, null, null)) {
            if (c.moveToFirst()) {
                String json = c.getString(0);
                JSONArray arr = new JSONArray(json == null ? "[]" : json);
                for (int i = 0; i < arr.length(); i++) {
                    set.add(arr.optString(i));
                }
            }
        } catch (Exception ignored) {
        }
        return set;
    }

    public boolean hasPermission(String pluginId, String permission) {
        if (pluginId == null || permission == null) return false;
        return getGrantedPermissions(pluginId).contains(permission);
    }

    public void setGrantedPermissions(String pluginId, List<String> permissions) {
        JSONArray arr = new JSONArray();
        if (permissions != null) {
            for (String p : permissions) arr.put(p);
        }
        ContentValues cv = new ContentValues();
        cv.put("granted_permissions_json", arr.toString());
        int updated = storage.getWritableDatabase().update("plugins_state", cv,
                "plugin_id=?", new String[]{pluginId});
        if (updated == 0) {
            cv.put("plugin_id", pluginId);
            cv.put("enabled", 1);
            cv.put("installed", 1);
            cv.put("installed_at", System.currentTimeMillis());
            storage.getWritableDatabase().insert("plugins_state", null, cv);
        }
    }

    public void revokePermission(String pluginId, String permission) {
        Set<String> current = getGrantedPermissions(pluginId);
        current.remove(permission);
        setGrantedPermissions(pluginId, Arrays.asList(current.toArray(new String[0])));
    }

    public void grantPermission(String pluginId, String permission) {
        Set<String> current = getGrantedPermissions(pluginId);
        current.add(permission);
        setGrantedPermissions(pluginId, Arrays.asList(current.toArray(new String[0])));
    }
}
