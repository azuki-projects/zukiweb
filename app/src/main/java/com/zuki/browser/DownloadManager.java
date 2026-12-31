package com.zuki.browser;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.webkit.URLUtil;
import android.webkit.WebView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Self-contained download manager saving files into app-scoped Download storage
 * (no broad storage permissions required) with SQLite persistence and offline page saving.
 */
public class DownloadManager {
    private final Context context;
    private final StorageManager storage;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private DownloadListener listener;

    public interface DownloadListener {
        void onDownloadsChanged();
    }

    public static class DownloadItem {
        public final long id;
        public final String filename;
        public final String url;
        public final String mimeType;
        public final String localPath;
        public final long fileSize;
        public final long downloadedBytes;
        public final String status;
        public final long createdAt;

        public DownloadItem(long id, String filename, String url, String mimeType, String localPath,
                            long fileSize, long downloadedBytes, String status, long createdAt) {
            this.id = id;
            this.filename = filename;
            this.url = url;
            this.mimeType = mimeType;
            this.localPath = localPath;
            this.fileSize = fileSize;
            this.downloadedBytes = downloadedBytes;
            this.status = status;
            this.createdAt = createdAt;
        }
    }

    public DownloadManager(Context context) {
        this.context = context.getApplicationContext();
        this.storage = StorageManager.getInstance(this.context);
    }

    public void setListener(DownloadListener listener) {
        this.listener = listener;
    }

    public File getDownloadDir() {
        File dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = new File(context.getFilesDir(), "Download");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public File getExportsDir() {
        File dir = context.getExternalFilesDir("Exports");
        if (dir == null) dir = new File(context.getFilesDir(), "Exports");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public void enqueueDownload(String url, String contentDisposition, String mimeType, String userAgent) {
        if (url == null || (!url.startsWith("http://") && !url.startsWith("https://"))) {
            mainHandler.post(() -> Toast.makeText(context, "Unsupported download URL", Toast.LENGTH_SHORT).show());
            return;
        }
        String guessName = sanitizeFileName(URLUtil.guessFileName(url, contentDisposition, mimeType));
        File targetFile = uniqueFile(getDownloadDir(), guessName);

        ContentValues cv = new ContentValues();
        cv.put("filename", targetFile.getName());
        cv.put("url", url);
        cv.put("mime_type", mimeType == null ? "application/octet-stream" : mimeType);
        cv.put("local_path", targetFile.getAbsolutePath());
        cv.put("file_size", 0);
        cv.put("downloaded_bytes", 0);
        cv.put("status", "Downloading");
        cv.put("created_at", System.currentTimeMillis());
        long id = storage.getWritableDatabase().insert("downloads", null, cv);

        notifyChanged();
        mainHandler.post(() -> Toast.makeText(context, "Downloading " + targetFile.getName(), Toast.LENGTH_SHORT).show());

        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL u = new URL(url);
                conn = (HttpURLConnection) u.openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                if (userAgent != null) conn.setRequestProperty("User-Agent", userAgent);
                String cookies = null;
                try {
                    cookies = android.webkit.CookieManager.getInstance().getCookie(url);
                } catch (Throwable ignored) {
                }
                if (cookies != null) conn.setRequestProperty("Cookie", cookies);

                int code = conn.getResponseCode();
                if (code >= 400) throw new Exception("HTTP " + code);

                long total = conn.getContentLengthLong();
                long downloaded = 0;
                byte[] buf = new byte[8192];
                try (InputStream in = new BufferedInputStream(conn.getInputStream());
                     FileOutputStream out = new FileOutputStream(targetFile)) {
                    int n;
                    long lastUpdate = 0;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                        downloaded += n;
                        long now = System.currentTimeMillis();
                        if (now - lastUpdate > 400) {
                            updateProgress(id, total, downloaded, "Downloading");
                            lastUpdate = now;
                        }
                    }
                }
                updateProgress(id, Math.max(total, downloaded), downloaded, "Completed");
                mainHandler.post(() -> Toast.makeText(context, "Saved: " + targetFile.getName(), Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                updateProgress(id, 0, 0, "Failed");
                mainHandler.post(() -> Toast.makeText(context, "Download failed: " + e.getMessage(), Toast.LENGTH_SHORT).show());
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    public void saveOfflinePage(WebView webView, String title) {
        if (webView == null) return;
        String safe = sanitizeFileName((title == null || title.isEmpty() ? "page" : title) + ".mht");
        File outFile = uniqueFile(getDownloadDir(), safe);
        webView.saveWebArchive(outFile.getAbsolutePath(), false, savedPath -> {
            if (savedPath != null) {
                File f = new File(savedPath);
                ContentValues cv = new ContentValues();
                cv.put("filename", f.getName());
                cv.put("url", webView.getUrl() == null ? "offline" : webView.getUrl());
                cv.put("mime_type", "multipart/related");
                cv.put("local_path", savedPath);
                cv.put("file_size", f.length());
                cv.put("downloaded_bytes", f.length());
                cv.put("status", "Offline Page");
                cv.put("created_at", System.currentTimeMillis());
                storage.getWritableDatabase().insert("downloads", null, cv);
                notifyChanged();
                Toast.makeText(context, "Saved offline: " + f.getName(), Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(context, "Could not save offline page", Toast.LENGTH_SHORT).show();
            }
        });
    }

    public void recordSavedFile(String filename, String sourceUrl, String mimeType, File file, String status) {
        ContentValues cv = new ContentValues();
        cv.put("filename", filename);
        cv.put("url", sourceUrl == null ? "" : sourceUrl);
        cv.put("mime_type", mimeType == null ? "application/octet-stream" : mimeType);
        cv.put("local_path", file.getAbsolutePath());
        cv.put("file_size", file.length());
        cv.put("downloaded_bytes", file.length());
        cv.put("status", status);
        cv.put("created_at", System.currentTimeMillis());
        storage.getWritableDatabase().insert("downloads", null, cv);
        notifyChanged();
    }

    private void updateProgress(long id, long total, long done, String status) {
        ContentValues cv = new ContentValues();
        cv.put("file_size", total);
        cv.put("downloaded_bytes", done);
        cv.put("status", status);
        storage.getWritableDatabase().update("downloads", cv, "id=?", new String[]{String.valueOf(id)});
        notifyChanged();
    }

    public List<DownloadItem> getAll() {
        List<DownloadItem> list = new ArrayList<>();
        try (Cursor c = storage.getReadableDatabase().query("downloads",
                new String[]{"id", "filename", "url", "mime_type", "local_path", "file_size", "downloaded_bytes", "status", "created_at"},
                null, null, null, null, "created_at DESC")) {
            while (c.moveToNext()) {
                list.add(new DownloadItem(c.getLong(0), c.getString(1), c.getString(2),
                        c.getString(3), c.getString(4), c.getLong(5), c.getLong(6),
                        c.getString(7), c.getLong(8)));
            }
        }
        return list;
    }

    public void deleteDownload(DownloadItem item) {
        if (item == null) return;
        if (item.localPath != null) {
            File f = new File(item.localPath);
            if (f.exists()) f.delete();
        }
        storage.getWritableDatabase().delete("downloads", "id=?", new String[]{String.valueOf(item.id)});
        notifyChanged();
    }

    public void shareFile(Context activityContext, File file, String mimeType) {
        if (file == null || !file.exists()) {
            Toast.makeText(activityContext, "File not found", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(activityContext,
                    activityContext.getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(mimeType == null ? "*/*" : mimeType);
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activityContext.startActivity(Intent.createChooser(intent, "Share " + file.getName()));
        } catch (Exception e) {
            Toast.makeText(activityContext, "Share failed: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void notifyChanged() {
        mainHandler.post(() -> {
            if (listener != null) listener.onDownloadsChanged();
        });
    }

    private File uniqueFile(File dir, String name) {
        File f = new File(dir, name);
        if (!f.exists()) return f;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        int i = 1;
        while (f.exists()) {
            f = new File(dir, base + " (" + i + ")" + ext);
            i++;
        }
        return f;
    }

    public static String sanitizeFileName(String name) {
        if (name == null || name.trim().isEmpty()) return "download_" + System.currentTimeMillis();
        return name.replaceAll("[^a-zA-Z0-9._-]", "_");
    }

    public static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format("%.1f KB", bytes / 1024.0);
        return String.format("%.2f MB", bytes / (1024.0 * 1024.0));
    }
}
