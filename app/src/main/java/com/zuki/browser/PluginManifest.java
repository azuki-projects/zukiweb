package com.zuki.browser;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Parses and validates plugin manifest.json definitions.
 */
public class PluginManifest {
    public String id;
    public String name;
    public String version;
    public String author;
    public String category;
    public String icon;
    public String description;
    public String mainJs;
    public String interfaceHtml;
    public String cssFile;
    public List<String> permissions = new ArrayList<>();

    public static PluginManifest fromJson(String jsonStr) throws Exception {
        JSONObject obj = new JSONObject(jsonStr);
        PluginManifest m = new PluginManifest();
        m.id = obj.optString("id", "").trim();
        m.name = obj.optString("name", m.id).trim();
        m.version = obj.optString("version", "1.0.0").trim();
        m.author = obj.optString("author", "Unknown").trim();
        m.category = obj.optString("category", "Utilities").trim();
        m.icon = obj.optString("icon", "🧩").trim();
        m.description = obj.optString("description", "").trim();
        m.mainJs = sanitizeRelPath(obj.optString("main", "main.js"));
        m.interfaceHtml = sanitizeRelPath(obj.optString("interface", "index.html"));
        m.cssFile = sanitizeRelPath(obj.optString("css", "style.css"));

        if (m.id.isEmpty() || !m.id.matches("[a-zA-Z0-9._-]+")) {
            throw new IllegalArgumentException("Invalid plugin ID: " + m.id);
        }

        JSONArray perms = obj.optJSONArray("permissions");
        if (perms != null) {
            for (int i = 0; i < perms.length(); i++) {
                String p = perms.optString(i, "").trim();
                if (!p.isEmpty()) m.permissions.add(p);
            }
        }
        return m;
    }

    public String toJson() {
        JSONObject obj = new JSONObject();
        try {
            obj.put("id", id);
            obj.put("name", name);
            obj.put("version", version);
            obj.put("author", author);
            obj.put("category", category);
            obj.put("icon", icon);
            obj.put("description", description);
            obj.put("main", mainJs);
            obj.put("interface", interfaceHtml);
            obj.put("css", cssFile);
            JSONArray perms = new JSONArray();
            for (String p : permissions) perms.put(p);
            obj.put("permissions", perms);
            return obj.toString(2);
        } catch (Exception e) {
            return obj.toString();
        }
    }

    private static String sanitizeRelPath(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String clean = raw.trim().replace("\\", "/");
        if (clean.contains("..") || clean.startsWith("/")) {
            throw new IllegalArgumentException("Unsafe plugin file path: " + raw);
        }
        return clean;
    }
}
