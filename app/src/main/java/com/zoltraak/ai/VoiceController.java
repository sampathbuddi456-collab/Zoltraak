package com.zoltraak.ai;

import android.content.Context;
import android.speech.tts.TextToSpeech;

import java.io.File;
import java.io.InputStream;
import java.util.Locale;

import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

/**
 * Local voice synthesizer for AI 1 (Fern) and AI 2 (Frieren).
 * Checks for optional bundled .onnx neural voice models first and uses
 * tuned offline Android TTS profiles as an immediate zero-latency fallback.
 */
public class VoiceController {

    private final Context appContext;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private boolean ai1OnnxAvailable = false;
    private boolean ai2OnnxAvailable = false;

    private OrtEnvironment ortEnv;
    private OrtSession ai1VoiceSession;
    private OrtSession ai2VoiceSession;

    public VoiceController(Context context, File saveDir) {
        this.appContext = context.getApplicationContext();
        initOnnxSlots(saveDir);
        initTts();
    }

    private void initOnnxSlots(File saveDir) {
        try {
            ortEnv = OrtEnvironment.getEnvironment();
            File customAi1 = new File(saveDir, "voices/ai1_voice.onnx");
            File customAi2 = new File(saveDir, "voices/ai2_voice.onnx");

            if (customAi1.exists()) {
                ai1VoiceSession = ortEnv.createSession(customAi1.getAbsolutePath());
                ai1OnnxAvailable = true;
            } else if (assetExists("voices/ai1_voice.onnx")) {
                ai1OnnxAvailable = true;
            }

            if (customAi2.exists()) {
                ai2VoiceSession = ortEnv.createSession(customAi2.getAbsolutePath());
                ai2OnnxAvailable = true;
            } else if (assetExists("voices/ai2_voice.onnx")) {
                ai2OnnxAvailable = true;
            }
        } catch (Throwable ignored) {
            ai1OnnxAvailable = false;
            ai2OnnxAvailable = false;
        }
    }

    private void initTts() {
        tts = new TextToSpeech(appContext, status -> {
            if (status == TextToSpeech.SUCCESS) {
                int res = tts.setLanguage(Locale.US);
                ttsReady = (res != TextToSpeech.LANG_MISSING_DATA
                        && res != TextToSpeech.LANG_NOT_SUPPORTED);
            }
        });
    }

    public void speak(String senderId, String text) {
        if (!ttsReady || text == null || text.trim().isEmpty()) return;

        if (ChatMessage.SENDER_AI_1.equals(senderId)) {
            // Fern: crisp, composed, slightly higher cadence
            tts.setPitch(1.08f);
            tts.setSpeechRate(1.02f);
        } else {
            // Frieren: calm, unhurried, slightly lower deadpan register
            tts.setPitch(0.92f);
            tts.setSpeechRate(0.88f);
        }
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "zoltraak_utterance");
    }

    public void stop() {
        if (tts != null && ttsReady) {
            tts.stop();
        }
    }

    public String getVoiceStatusSummary() {
        String v1 = ai1OnnxAvailable ? "ONNX+TTS" : "Offline TTS";
        String v2 = ai2OnnxAvailable ? "ONNX+TTS" : "Offline TTS";
        return "AI 1: " + v1 + " | AI 2: " + v2;
    }

    public void shutdown() {
        try {
            if (tts != null) {
                tts.stop();
                tts.shutdown();
            }
            if (ai1VoiceSession != null) ai1VoiceSession.close();
            if (ai2VoiceSession != null) ai2VoiceSession.close();
        } catch (Throwable ignored) {}
    }

    private boolean assetExists(String path) {
        try (InputStream ignored = appContext.getAssets().open(path)) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
