package com.zoltraak.ai;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Handles downloading, tracking, and deleting a local pre-trained LLM file
 * inside Documents/Zoltraak_Save/models/ so the APK stays lightweight.
 */
public class ModelDownloadManager {

    public interface DownloadListener {
        void onProgress(int percent, long downloadedBytes, long totalBytes);
        void onCompleted(File modelFile);
        void onError(String message);
        void onCancelled();
    }

    private static final String PREFS_NAME = "zoltraak_model_prefs";
    private static final String KEY_MODEL_FILE = "active_model_filename";
    private static final String KEY_MODEL_URL = "last_model_url";

    private final Context context;
    private final SharedPreferences prefs;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean cancelFlag = new AtomicBoolean(false);
    private volatile boolean isDownloading = false;

    public ModelDownloadManager(Context context) {
        this.context = context.getApplicationContext();
        this.prefs = this.context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public File getModelsDir() {
        File docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
        File dir = new File(docs, "Zoltraak_Save/models");
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public String getActiveModelName() {
        return prefs.getString(KEY_MODEL_FILE, "zoltraak_model.task");
    }

    public String getLastModelUrl() {
        return prefs.getString(KEY_MODEL_URL, "");
    }

    public File getActiveModelFile() {
        return new File(getModelsDir(), getActiveModelName());
    }

    public boolean isModelReady() {
        File f = getActiveModelFile();
        return f.exists() && f.length() > (10 * 1024 * 1024); // > 10 MB sanity check
    }

    public boolean isDownloading() {
        return isDownloading;
    }

    public void setActiveModelName(String fileName) {
        if (fileName != null && !fileName.trim().isEmpty()) {
            prefs.edit().putString(KEY_MODEL_FILE, fileName.trim()).apply();
        }
    }

    public boolean deleteActiveModel() {
        File f = getActiveModelFile();
        return !f.exists() || f.delete();
    }

    public void cancelDownload() {
        cancelFlag.set(true);
    }

    public void startDownload(final String urlString, final String targetFileName, final DownloadListener listener) {
        if (isDownloading) {
            postError(listener, "A download is already in progress.");
            return;
        }
        if (urlString == null || !urlString.trim().startsWith("http")) {
            postError(listener, "Please enter a valid http/https direct download URL.");
            return;
        }

        final String safeName = (targetFileName == null || targetFileName.trim().isEmpty())
                ? "zoltraak_model.task"
                : targetFileName.trim();

        prefs.edit()
                .putString(KEY_MODEL_URL, urlString.trim())
                .putString(KEY_MODEL_FILE, safeName)
                .apply();

        cancelFlag.set(false);
        isDownloading = true;

        new Thread(() -> {
            HttpURLConnection conn = null;
            InputStream in = null;
            FileOutputStream out = null;

            File dir = getModelsDir();
            File partFile = new File(dir, safeName + ".part");
            File finalFile = new File(dir, safeName);

            try {
                conn = openWithRedirects(urlString.trim(), 5);
                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new Exception("Server returned HTTP " + code);
                }

                long totalBytes = conn.getContentLengthLong();
                long downloaded = 0L;
                int lastPercent = -1;

                in = new BufferedInputStream(conn.getInputStream(), 65536);
                out = new FileOutputStream(partFile, false);

                byte[] buffer = new byte[65536];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    if (cancelFlag.get()) {
                        closeQuietly(out);
                        partFile.delete();
                        isDownloading = false;
                        mainHandler.post(listener::onCancelled);
                        return;
                    }
                    out.write(buffer, 0, read);
                    downloaded += read;

                    int percent = (totalBytes > 0)
                            ? (int) Math.min(100, (downloaded * 100L) / totalBytes)
                            : -1;

                    if (percent != lastPercent || (downloaded % (2 * 1024 * 1024) < 65536)) {
                        lastPercent = percent;
                        final long d = downloaded;
                        final long t = totalBytes;
                        final int p = percent;
                        mainHandler.post(() -> listener.onProgress(p, d, t));
                    }
                }

                out.flush();
                closeQuietly(out);
                out = null;

                if (finalFile.exists()) {
                    finalFile.delete();
                }
                if (!partFile.renameTo(finalFile)) {
                    throw new Exception("Could not finalize downloaded model file.");
                }

                isDownloading = false;
                mainHandler.post(() -> listener.onCompleted(finalFile));
            } catch (Exception e) {
                closeQuietly(out);
                if (partFile.exists()) {
                    partFile.delete();
                }
                isDownloading = false;
                postError(listener, e.getMessage() != null ? e.getMessage() : "Download failed.");
            } finally {
                closeQuietly(in);
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private HttpURLConnection openWithRedirects(String urlStr, int maxRedirects) throws Exception {
        String current = urlStr;
        for (int i = 0; i <= maxRedirects; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setRequestProperty("User-Agent", "Zoltraak-Android/0.3");
            int code = conn.getResponseCode();

            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new Exception("Redirect with empty Location header.");
                }
                current = new URL(new URL(current), location).toString();
                continue;
            }
            return conn;
        }
        throw new Exception("Too many redirects while downloading model.");
    }

    private void postError(DownloadListener listener, String msg) {
        mainHandler.post(() -> listener.onError(msg));
    }

    private void closeQuietly(AutoCloseable c) {
        if (c != null) {
            try {
                c.close();
            } catch (Exception ignored) {}
        }
    }

    public static String formatBytes(long bytes) {
        if (bytes < 0) return "Unknown";
        double mb = bytes / (1024.0 * 1024.0);
        if (mb >= 1024.0) {
            return String.format(java.util.Locale.US, "%.2f GB", mb / 1024.0);
        }
        return String.format(java.util.Locale.US, "%.1f MB", mb);
    }
}
