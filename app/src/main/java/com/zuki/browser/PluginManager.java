package com.zuki.browser;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Registry, marketplace catalog, lifecycle manager (install, update, enable, disable,
 * uninstall, import/export, permission management) for Zuki Plugins.
 */
public class PluginManager {
    private final Context context;
    private final StorageManager storage;
    private final PluginLoader loader;
    private final PluginPermissionManager permissionManager;

    public static class PluginRecord {
        public final PluginManifest manifest;
        public final boolean installed;
        public final boolean enabled;
        public final boolean isBuiltin;

        public PluginRecord(PluginManifest manifest, boolean installed, boolean enabled, boolean isBuiltin) {
            this.manifest = manifest;
            this.installed = installed;
            this.enabled = enabled;
            this.isBuiltin = isBuiltin;
        }
    }

    public PluginManager(Context context) {
        this.context = context.getApplicationContext();
        this.storage = StorageManager.getInstance(this.context);
        this.loader = new PluginLoader(this.context);
        this.permissionManager = new PluginPermissionManager(this.context);
        ensureDefaultPluginSeeded();
    }

    public PluginLoader getLoader() {
        return loader;
    }

    public PluginPermissionManager getPermissionManager() {
        return permissionManager;
    }

    private void ensureDefaultPluginSeeded() {
        try {
            String defaultId = "com.zuki.pagetools";
            PluginManifest assetManifest = loader.readAssetManifest(defaultId);
            PluginManifest installedManifest = loader.loadInstalledManifest(defaultId);
            boolean needsInstall = !isInstalledInDb(defaultId) || installedManifest == null;
            boolean needsUpgrade = assetManifest != null && installedManifest != null
                    && !assetManifest.version.equals(installedManifest.version);
            if (needsInstall || needsUpgrade) {
                if (loader.installFromAssets(defaultId)) {
                    PluginManifest m = loader.loadInstalledManifest(defaultId);
                    if (m != null) {
                        savePluginState(m.id, true, true, m.version, true);
                        if (needsInstall) {
                            permissionManager.setGrantedPermissions(m.id, m.permissions);
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public boolean isInstalledInDb(String pluginId) {
        try (Cursor c = storage.getReadableDatabase().query("plugins_state",
                new String[]{"installed"}, "plugin_id=?", new String[]{pluginId}, null, null, null)) {
            return c.moveToFirst() && c.getInt(0) == 1;
        }
    }

    public boolean isEnabled(String pluginId) {
        try (Cursor c = storage.getReadableDatabase().query("plugins_state",
                new String[]{"enabled"}, "plugin_id=?", new String[]{pluginId}, null, null, null)) {
            return c.moveToFirst() && c.getInt(0) == 1;
        }
    }

    public void setEnabled(String pluginId, boolean enabled) {
        ContentValues cv = new ContentValues();
        cv.put("enabled", enabled ? 1 : 0);
        storage.getWritableDatabase().update("plugins_state", cv, "plugin_id=?", new String[]{pluginId});
    }

    public boolean installCatalogPlugin(String pluginId) {
        if (!loader.installFromAssets(pluginId)) return false;
        PluginManifest m = loader.loadInstalledManifest(pluginId);
        if (m == null) return false;
        savePluginState(m.id, true, true, m.version, true);
        permissionManager.setGrantedPermissions(m.id, m.permissions);
        return true;
    }

    public boolean installOrUpdateCustom(PluginManifest manifest, String mainJs, String html, String css) {
        if (!loader.saveCustomPlugin(manifest, mainJs, html, css)) return false;
        savePluginState(manifest.id, true, true, manifest.version, false);
        permissionManager.setGrantedPermissions(manifest.id, manifest.permissions);
        return true;
    }

    public PluginManifest importFromZipUri(Uri uri) throws Exception {
        PluginManifest manifest = loader.importFromZipUri(uri);
        savePluginState(manifest.id, true, true, manifest.version, false);
        permissionManager.setGrantedPermissions(manifest.id, manifest.permissions);
        return manifest;
    }

    public File exportPluginZip(String pluginId, File exportsDir) throws Exception {
        return loader.exportPluginAsZip(pluginId, exportsDir);
    }

    public boolean uninstallPlugin(String pluginId) {
        loader.deletePluginFiles(pluginId);
        storage.clearPluginStorage(pluginId);
        storage.getWritableDatabase().delete("plugins_state", "plugin_id=?", new String[]{pluginId});
        return true;
    }

    public List<PluginRecord> getInstalledPlugins() {
        List<PluginRecord> out = new ArrayList<>();
        for (PluginManifest m : loader.scanInstalledPlugins()) {
            boolean enabled = isEnabled(m.id);
            boolean builtin = isBuiltin(m.id);
            out.add(new PluginRecord(m, true, enabled, builtin));
        }
        return out;
    }

    public List<PluginRecord> getMarketplacePlugins(String query, String category) {
        List<PluginRecord> out = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        String cat = category == null ? "All" : category;
        for (String id : loader.listAssetCatalogIds()) {
            PluginManifest m = loader.readAssetManifest(id);
            if (m == null) continue;
            if (!"All".equalsIgnoreCase(cat) && !cat.equalsIgnoreCase(m.category)) continue;
            if (!q.isEmpty() && !m.name.toLowerCase(Locale.US).contains(q)
                    && !m.description.toLowerCase(Locale.US).contains(q)
                    && !m.id.toLowerCase(Locale.US).contains(q)) continue;
            boolean inst = loader.loadInstalledManifest(m.id) != null;
            boolean en = inst && isEnabled(m.id);
            out.add(new PluginRecord(m, inst, en, true));
        }
        return out;
    }

    public String buildExecutableHtml(PluginManifest manifest) {
        String html = loader.readPluginFile(manifest, manifest.interfaceHtml);
        String css = loader.readPluginFile(manifest, manifest.cssFile);
        String js = loader.readPluginFile(manifest, manifest.mainJs);

        if (html == null || html.trim().isEmpty()) {
            html = "<!DOCTYPE html><html><head><meta name='viewport' content='width=device-width,initial-scale=1'></head>" +
                    "<body style='background:#0D0D12;color:#fff;font-family:sans-serif;padding:18px'>" +
                    "<h2 style='color:#00E5A0'>" + manifest.icon + " " + escapeHtml(manifest.name) + "</h2>" +
                    "<p style='color:#9C9CAE'>" + escapeHtml(manifest.description) + "</p></body></html>";
        }

        // Inline style.css and inject main.js safely inside the sandboxed plugin document
        String styleTag = css.isEmpty() ? "" : "<style>" + css + "</style>";
        String scriptTag = js.isEmpty() ? "" : "<script>\n" + js + "\n</script>";

        if (html.contains("</head>")) {
            html = html.replace("</head>", styleTag + "\n</head>");
        } else {
            html = styleTag + html;
        }
        // Remove broken relative stylesheet link since CSS is inlined
        html = html.replaceAll("<link[^>]+href=['\"]style\\.css['\"][^>]*>", "");

        if (html.contains("</body>")) {
            html = html.replace("</body>", scriptTag + "\n</body>");
        } else {
            html = html + scriptTag;
        }
        return html;
    }

    private boolean isBuiltin(String pluginId) {
        try (Cursor c = storage.getReadableDatabase().query("plugins_state",
                new String[]{"is_builtin"}, "plugin_id=?", new String[]{pluginId}, null, null, null)) {
            return c.moveToFirst() && c.getInt(0) == 1;
        }
    }

    private void savePluginState(String pluginId, boolean enabled, boolean installed, String version, boolean builtin) {
        ContentValues cv = new ContentValues();
        cv.put("plugin_id", pluginId);
        cv.put("enabled", enabled ? 1 : 0);
        cv.put("installed", installed ? 1 : 0);
        cv.put("version", version);
        cv.put("is_builtin", builtin ? 1 : 0);
        cv.put("installed_at", System.currentTimeMillis());
        int updated = storage.getWritableDatabase().update("plugins_state", cv,
                "plugin_id=?", new String[]{pluginId});
        if (updated == 0) {
            cv.put("granted_permissions_json", "[]");
            cv.put("settings_json", "{}");
            storage.getWritableDatabase().insert("plugins_state", null, cv);
        }
    }

    public static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }
}
