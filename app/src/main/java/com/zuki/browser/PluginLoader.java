package com.zuki.browser;

import android.content.Context;
import android.content.res.AssetManager;
import android.net.Uri;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Loads, seeds, imports (ZIP with Zip-Slip path traversal protection), and exports
 * plugins inside app-internal ZukiBrowser/plugins/<plugin-id>/ directories.
 */
public class PluginLoader {
    private static final String ASSETS_PLUGINS_DIR = "plugins";
    private final Context context;
    private final File pluginsRoot;

    public PluginLoader(Context context) {
        this.context = context.getApplicationContext();
        this.pluginsRoot = new File(this.context.getFilesDir(), "ZukiBrowser/plugins");
        if (!pluginsRoot.exists()) pluginsRoot.mkdirs();
    }

    public File getPluginsRoot() {
        return pluginsRoot;
    }

    public File getPluginDir(String pluginId) throws IOException {
        if (pluginId == null || !pluginId.matches("[a-zA-Z0-9._-]+")) {
            throw new IOException("Invalid plugin ID");
        }
        File dir = new File(pluginsRoot, pluginId);
        ensureInside(pluginsRoot, dir);
        return dir;
    }

    public List<String> listAssetCatalogIds() {
        List<String> ids = new ArrayList<>();
        try {
            String[] list = context.getAssets().list(ASSETS_PLUGINS_DIR);
            if (list != null) {
                for (String name : list) {
                    if (name.contains(".") || name.length() > 0) ids.add(name);
                }
            }
        } catch (Exception ignored) {
        }
        return ids;
    }

    public PluginManifest readAssetManifest(String assetPluginId) {
        try {
            String json = readAssetText(ASSETS_PLUGINS_DIR + "/" + assetPluginId + "/manifest.json");
            return PluginManifest.fromJson(json);
        } catch (Exception e) {
            return null;
        }
    }

    public boolean installFromAssets(String assetPluginId) {
        try {
            PluginManifest manifest = readAssetManifest(assetPluginId);
            if (manifest == null) return false;
            File targetDir = getPluginDir(manifest.id);
            if (!targetDir.exists()) targetDir.mkdirs();
            AssetManager am = context.getAssets();
            String[] files = am.list(ASSETS_PLUGINS_DIR + "/" + assetPluginId);
            if (files == null) return false;
            for (String fName : files) {
                File out = new File(targetDir, fName);
                ensureInside(targetDir, out);
                try (InputStream in = am.open(ASSETS_PLUGINS_DIR + "/" + assetPluginId + "/" + fName);
                     FileOutputStream fos = new FileOutputStream(out)) {
                    copyStream(in, fos);
                }
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public PluginManifest loadInstalledManifest(String pluginId) {
        try {
            File dir = getPluginDir(pluginId);
            File mf = new File(dir, "manifest.json");
            if (!mf.exists()) return null;
            return PluginManifest.fromJson(readFileText(mf));
        } catch (Exception e) {
            return null;
        }
    }

    public List<PluginManifest> scanInstalledPlugins() {
        List<PluginManifest> out = new ArrayList<>();
        File[] dirs = pluginsRoot.listFiles();
        if (dirs == null) return out;
        for (File d : dirs) {
            if (!d.isDirectory()) continue;
            File mf = new File(d, "manifest.json");
            if (!mf.exists()) continue;
            try {
                out.add(PluginManifest.fromJson(readFileText(mf)));
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    public String readPluginFile(PluginManifest manifest, String relPath) {
        if (manifest == null || relPath == null || relPath.isEmpty()) return "";
        try {
            File dir = getPluginDir(manifest.id);
            File f = new File(dir, relPath);
            ensureInside(dir, f);
            if (!f.exists()) return "";
            return readFileText(f);
        } catch (Exception e) {
            return "";
        }
    }

    public boolean saveCustomPlugin(PluginManifest manifest, String mainJs, String indexHtml, String styleCss) {
        try {
            File dir = getPluginDir(manifest.id);
            if (!dir.exists()) dir.mkdirs();
            writeText(new File(dir, "manifest.json"), manifest.toJson());
            writeText(new File(dir, manifest.mainJs.isEmpty() ? "main.js" : manifest.mainJs), mainJs == null ? "" : mainJs);
            writeText(new File(dir, manifest.interfaceHtml.isEmpty() ? "index.html" : manifest.interfaceHtml), indexHtml == null ? "" : indexHtml);
            writeText(new File(dir, manifest.cssFile.isEmpty() ? "style.css" : manifest.cssFile), styleCss == null ? "" : styleCss);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public boolean deletePluginFiles(String pluginId) {
        try {
            File dir = getPluginDir(pluginId);
            return deleteRecursive(dir);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Imports a plugin from a ZIP InputStream safely using canonical path containment checks.
     */
    public PluginManifest importFromZip(InputStream zipInput) throws Exception {
        File staging = new File(context.getCacheDir(), "plugin_stage_" + System.currentTimeMillis());
        if (!staging.mkdirs()) throw new IOException("Cannot create staging directory");
        try {
            int entryCount = 0;
            try (ZipInputStream zis = new ZipInputStream(zipInput)) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    entryCount++;
                    if (entryCount > 64) throw new IOException("Too many files in plugin ZIP");
                    String name = entry.getName().replace("\\", "/");
                    // Strip single top-level folder prefix if present? We locate manifest afterwards.
                    File out = new File(staging, name);
                    ensureInside(staging, out);
                    if (entry.isDirectory()) {
                        out.mkdirs();
                    } else {
                        File parent = out.getParentFile();
                        if (parent != null && !parent.exists()) parent.mkdirs();
                        long written = 0;
                        try (FileOutputStream fos = new FileOutputStream(out)) {
                            byte[] buf = new byte[4096];
                            int n;
                            while ((n = zis.read(buf)) != -1) {
                                written += n;
                                if (written > 5 * 1024 * 1024) {
                                    throw new IOException("Plugin file exceeds 5MB limit");
                                }
                                fos.write(buf, 0, n);
                            }
                        }
                    }
                    zis.closeEntry();
                }
            }

            File manifestFile = findManifest(staging);
            if (manifestFile == null) {
                throw new IOException("manifest.json not found in plugin archive");
            }
            PluginManifest manifest = PluginManifest.fromJson(readFileText(manifestFile));
            File sourceRoot = manifestFile.getParentFile();
            File destDir = getPluginDir(manifest.id);
            if (destDir.exists()) deleteRecursive(destDir);
            destDir.mkdirs();
            copyDirContents(sourceRoot, destDir);
            return manifest;
        } finally {
            deleteRecursive(staging);
        }
    }

    public PluginManifest importFromZipUri(Uri uri) throws Exception {
        try (InputStream is = context.getContentResolver().openInputStream(uri)) {
            if (is == null) throw new IOException("Cannot open selected archive");
            return importFromZip(is);
        }
    }

    public File exportPluginAsZip(String pluginId, File exportsDir) throws Exception {
        File dir = getPluginDir(pluginId);
        if (!dir.exists()) throw new IOException("Plugin directory missing");
        File outFile = new File(exportsDir, DownloadManager.sanitizeFileName(pluginId) + ".zip");
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outFile))) {
            zipRecursive(dir, dir, zos);
        }
        return outFile;
    }

    private void zipRecursive(File root, File current, ZipOutputStream zos) throws IOException {
        File[] files = current.listFiles();
        if (files == null) return;
        for (File f : files) {
            if (f.isDirectory()) {
                zipRecursive(root, f, zos);
            } else {
                String rel = root.toURI().relativize(f.toURI()).getPath();
                zos.putNextEntry(new ZipEntry(rel));
                try (FileInputStream fis = new FileInputStream(f)) {
                    copyStream(fis, zos);
                }
                zos.closeEntry();
            }
        }
    }

    private File findManifest(File dir) {
        File direct = new File(dir, "manifest.json");
        if (direct.exists()) return direct;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File c : children) {
                if (c.isDirectory()) {
                    File nested = new File(c, "manifest.json");
                    if (nested.exists()) return nested;
                }
            }
        }
        return null;
    }

    private void copyDirContents(File src, File dst) throws IOException {
        File[] files = src.listFiles();
        if (files == null) return;
        for (File f : files) {
            File target = new File(dst, f.getName());
            ensureInside(dst, target);
            if (f.isDirectory()) {
                target.mkdirs();
                copyDirContents(f, target);
            } else {
                try (FileInputStream in = new FileInputStream(f);
                     FileOutputStream out = new FileOutputStream(target)) {
                    copyStream(in, out);
                }
            }
        }
    }

    private static void ensureInside(File baseDir, File candidate) throws IOException {
        String baseCanonical = baseDir.getCanonicalPath() + File.separator;
        String candCanonical = candidate.getCanonicalPath();
        if (!candCanonical.startsWith(baseCanonical) && !candCanonical.equals(baseDir.getCanonicalPath())) {
            throw new SecurityException("Blocked path traversal attempt: " + candidate.getName());
        }
    }

    private String readAssetText(String path) throws IOException {
        try (InputStream is = context.getAssets().open(path)) {
            return readStreamText(is);
        }
    }

    private String readFileText(File f) throws IOException {
        try (FileInputStream fis = new FileInputStream(f)) {
            return readStreamText(fis);
        }
    }

    private String readStreamText(InputStream is) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        copyStream(is, bos);
        return bos.toString(StandardCharsets.UTF_8.name());
    }

    private void writeText(File f, String content) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void copyStream(InputStream in, java.io.OutputStream out) throws IOException {
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
    }

    private boolean deleteRecursive(File f) {
        if (f == null || !f.exists()) return true;
        if (f.isDirectory()) {
            File[] children = f.listFiles();
            if (children != null) {
                for (File c : children) deleteRecursive(c);
            }
        }
        return f.delete();
    }
}
