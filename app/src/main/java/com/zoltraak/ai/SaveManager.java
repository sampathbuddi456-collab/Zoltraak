package com.zoltraak.ai;

import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Manages Documents/Zoltraak_Save/ with Minecraft-style atomic (.tmp -> rename)
 * persistence for chat histories, profile avatars, settings, and lock.hash.
 */
public class SaveManager {

    private final Context appContext;

    public SaveManager(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public File getSaveDir() {
        File dir;
        if (hasAllFilesAccess()) {
            File docs = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
            dir = new File(docs, "Zoltraak_Save");
        } else {
            File ext = appContext.getExternalFilesDir(null);
            dir = new File(ext != null ? ext : appContext.getFilesDir(), "Zoltraak_Save");
        }
        if (!dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public static boolean hasAllFilesAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager();
        }
        return true;
    }

    // --- Setup & Lock Password (lock.hash in Save folder) ---

    public boolean isSetupComplete() {
        return getLockFile().exists() && getConfigFile().exists();
    }

    public void saveGroupPassword(String plainPassword) throws IOException {
        String hash = sha256(plainPassword == null ? "" : plainPassword.trim());
        atomicWriteText(getLockFile(), hash);
    }

    public boolean verifyGroupPassword(String candidate) {
        File lock = getLockFile();
        if (!lock.exists()) return true;
        String stored = readText(lock).trim();
        if (stored.isEmpty()) return true;
        return stored.equalsIgnoreCase(sha256(candidate == null ? "" : candidate.trim()));
    }

    public File getLockFile() {
        return new File(getSaveDir(), "lock.hash");
    }

    // --- App Settings & Names ---

    public JSONObject loadConfig() {
        File cfg = getConfigFile();
        if (cfg.exists()) {
            try {
                return new JSONObject(readText(cfg));
            } catch (Exception ignored) {}
        }
        JSONObject def = new JSONObject();
        try {
            def.put("userName", "Traveler");
            def.put("ai1Name", "Fern");
            def.put("ai2Name", "Frieren");
            def.put("fingerprintEnabled", false);
        } catch (Exception ignored) {}
        return def;
    }

    public void saveConfig(String userName, String ai1Name, String ai2Name, boolean fingerprintEnabled) {
        try {
            JSONObject obj = new JSONObject();
            obj.put("userName", userName.trim().isEmpty() ? "Traveler" : userName.trim());
            obj.put("ai1Name", ai1Name.trim().isEmpty() ? "Fern" : ai1Name.trim());
            obj.put("ai2Name", ai2Name.trim().isEmpty() ? "Frieren" : ai2Name.trim());
            obj.put("fingerprintEnabled", fingerprintEnabled);
            atomicWriteText(getConfigFile(), obj.toString(2));
        } catch (Exception ignored) {}
    }

    private File getConfigFile() {
        return new File(getSaveDir(), "config.json");
    }

    // --- Custom Profile Pictures (AI 1 & AI 2) ---

    public File getAvatarFile(boolean isAiOne) {
        return new File(getSaveDir(), isAiOne ? "ai1_avatar.jpg" : "ai2_avatar.jpg");
    }

    public boolean saveAvatarFromUri(Uri uri, boolean isAiOne) {
        if (uri == null) return false;
        File target = getAvatarFile(isAiOne);
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (InputStream in = appContext.getContentResolver().openInputStream(uri);
             FileOutputStream out = new FileOutputStream(tmp)) {
            if (in == null) return false;
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            out.flush();
        } catch (IOException e) {
            return false;
        }
        if (target.exists()) target.delete();
        return tmp.renameTo(target);
    }

    // --- Chat History Persistence ---

    public synchronized void saveMessages(List<ChatMessage> messages, boolean isBackchannel) {
        File target = new File(getSaveDir(), isBackchannel ? "backchannel_chat.json" : "group_chat.json");
        try {
            JSONArray arr = new JSONArray();
            int start = Math.max(0, messages.size() - 400);
            for (int i = start; i < messages.size(); i++) {
                arr.put(messages.get(i).toJson());
            }
            atomicWriteText(target, arr.toString());
        } catch (Exception ignored) {}
    }

    public synchronized List<ChatMessage> loadMessages(boolean isBackchannel) {
        List<ChatMessage> list = new ArrayList<>();
        File file = new File(getSaveDir(), isBackchannel ? "backchannel_chat.json" : "group_chat.json");
        if (!file.exists()) return list;
        try {
            JSONArray arr = new JSONArray(readText(file));
            for (int i = 0; i < arr.length(); i++) {
                list.add(ChatMessage.fromJson(arr.getJSONObject(i)));
            }
        } catch (Exception ignored) {}
        return list;
    }

    // --- Atomic Helpers ---

    private static void atomicWriteText(File target, String content) throws IOException {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        if (target.exists()) {
            target.delete();
        }
        if (!tmp.renameTo(target)) {
            throw new IOException("Atomic rename failed: " + target.getName());
        }
    }

    private static String readText(File file) {
        try (FileInputStream in = new FileInputStream(file);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[2048];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        } catch (IOException e) {
            return "";
        }
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
