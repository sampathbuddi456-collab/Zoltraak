package com.zoltraak.ai;

import android.content.Context;

import com.google.mediapipe.tasks.genai.llminference.LlmInference;

import java.io.File;

/**
 * Shared on-device LLM wrapper powered by MediaPipe LlmInference.
 * Uses the single downloaded model in Documents/Zoltraak_Save/models/
 * and applies distinct personality prompts for Fern (AI 1) and Frieren (AI 2).
 */
public class LocalLlmEngine {

    private static volatile LocalLlmEngine instance;

    private final Context appContext;
    private final ModelDownloadManager downloadManager;
    private LlmInference llmInference;
    private String loadedModelPath = "";

    private LocalLlmEngine(Context context) {
        this.appContext = context.getApplicationContext();
        this.downloadManager = new ModelDownloadManager(this.appContext);
    }

    public static LocalLlmEngine getInstance(Context context) {
        if (instance == null) {
            synchronized (LocalLlmEngine.class) {
                if (instance == null) {
                    instance = new LocalLlmEngine(context);
                }
            }
        }
        return instance;
    }

    public boolean isModelDownloaded() {
        return downloadManager.isModelReady();
    }

    public synchronized boolean ensureLoaded() {
        if (!downloadManager.isModelReady()) {
            close();
            return false;
        }

        File modelFile = downloadManager.getActiveModelFile();
        String path = modelFile.getAbsolutePath();

        if (llmInference != null && path.equals(loadedModelPath)) {
            return true;
        }

        close();
        try {
            LlmInference.LlmInferenceOptions options =
                    LlmInference.LlmInferenceOptions.builder()
                            .setModelPath(path)
                            .setMaxTokens(512)
                            .setPreferredBackend(LlmInference.Backend.CPU)
                            .build();

            llmInference = LlmInference.createFromOptions(appContext, options);
            loadedModelPath = path;
            return true;
        } catch (Throwable t) {
            CrashActivity.writeCrashToDisk("LocalLlmEngine load error: " + t);
            llmInference = null;
            loadedModelPath = "";
            return false;
        }
    }

    /**
     * Generates a single in-character reply for Fern (isAiOne = true) or Frieren (isAiOne = false).
     * Call this from a background thread, never on the UI main thread.
     */
    public synchronized String generateReply(
            boolean isAiOne,
            String characterName,
            String partnerName,
            String recentContext,
            String userOrPartnerMessage
    ) {
        if (!ensureLoaded()) {
            return null; // Caller can fall back to BrainEngine until a model is downloaded
        }

        String persona = isAiOne
                ? "You are " + characterName + ". You are calm, observant, practical, politely direct, and slightly serious. You keep replies concise (1-3 sentences)."
                : "You are " + characterName + ". You are a relaxed, thoughtful, centuries-old mage who loves quiet curiosities and grimories. You speak softly and concisely (1-3 sentences).";

        String prompt = persona
                + "\nPartner AI: " + partnerName
                + (recentContext != null && !recentContext.isEmpty() ? "\nRecent memory:\n" + recentContext : "")
                + "\nMessage: " + userOrPartnerMessage
                + "\n" + characterName + ":";

        try {
            String output = llmInference.generateResponse(prompt);
            return output != null ? output.trim() : "";
        } catch (Throwable t) {
            CrashActivity.writeCrashToDisk("LocalLlmEngine inference error: " + t);
            return null;
        }
    }

    public synchronized void close() {
        if (llmInference != null) {
            try {
                llmInference.close();
            } catch (Throwable ignored) {}
            llmInference = null;
            loadedModelPath = "";
        }
    }
}
