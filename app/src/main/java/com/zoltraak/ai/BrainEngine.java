package com.zoltraak.ai;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Central neural coordinator for Zoltraak.
 * Manages AI 1 (Fern) and AI 2 (Frieren), shared 8,192-bit HDC knowledge buckets,
 * circadian awake/dreaming cycles, and Minecraft-style 4-5s atomic auto-save.
 */
public class BrainEngine {

    public interface Listener {
        void onMessagesUpdated();
        void onStateChanged(boolean isDreaming, String statusText);
    }

    private static volatile BrainEngine instance;

    private final Context appContext;
    private final SaveManager saveManager;
    private final GrammarEngine grammarEngine = new GrammarEngine();
    private final AiOneMind aiOne = new AiOneMind();
    private final AiTwoMind aiTwo = new AiTwoMind();
    private final MemoryBucket sharedFacts = new MemoryBucket("shared_facts");
    private final MemoryBucket sharedRelations = new MemoryBucket("shared_relations");
    private final VoiceController voiceController;

    private final List<ChatMessage> groupMessages = new ArrayList<>();
    private final List<ChatMessage> backchannelMessages = new ArrayList<>();
    private final CopyOnWriteArrayList<Listener> listeners = new CopyOnWriteArrayList<>();

    private boolean groupChatDirty = false;
    private boolean backchannelDirty = false;
    private boolean dreamingActive = false;
    private long lastSaveTimestampMs = 0L;
    private long lastDreamingSweepMs = 0L;
    private boolean backchannelTurnAiOne = true;

    private BrainEngine(Context context) {
        this.appContext = context.getApplicationContext();
        this.saveManager = new SaveManager(appContext);
        File saveDir = saveManager.getSaveDir();

        this.grammarEngine.loadFromAssets(appContext);
        this.voiceController = new VoiceController(appContext, saveDir);

        loadSharedBuckets(saveDir);
        this.aiOne.loadState(appContext, saveDir);
        this.aiTwo.loadState(appContext, saveDir);

        synchronized (groupMessages) {
            groupMessages.addAll(saveManager.loadMessages(false));
        }
        synchronized (backchannelMessages) {
            backchannelMessages.addAll(saveManager.loadMessages(true));
        }
        evaluateCircadianState();
    }

    public static BrainEngine getInstance(Context context) {
        if (instance == null) {
            synchronized (BrainEngine.class) {
                if (instance == null) {
                    instance = new BrainEngine(context);
                }
            }
        }
        return instance;
    }

    private void loadSharedBuckets(File saveDir) {
        if (!sharedFacts.loadFromFile(new File(saveDir, "shared_facts.hdc"))) {
            try (InputStream in = appContext.getAssets().open("seed/base_facts.hdc")) {
                sharedFacts.loadSeedAsset(in);
            } catch (IOException ignored) {}
        }
        if (!sharedRelations.loadFromFile(new File(saveDir, "shared_relations.hdc"))) {
            try (InputStream in = appContext.getAssets().open("seed/relations.hdc")) {
                sharedRelations.loadSeedAsset(in);
            } catch (IOException ignored) {}
        }
    }

    /** Circadian check: Awake 5:00 AM - 11:00 PM; Dreaming 11:00 PM - 5:00 AM. */
    public synchronized boolean evaluateCircadianState() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        boolean shouldDream = (hour >= 23 || hour < 5);
        if (shouldDream && !dreamingActive) {
            dreamingActive = true;
            runNightlyDreamingCycle();
            notifyStateChanged();
        } else if (!shouldDream && dreamingActive) {
            dreamingActive = false;
            notifyStateChanged();
        }
        return dreamingActive;
    }

    public synchronized void runNightlyDreamingCycle() {
        long now = System.currentTimeMillis();
        if (now - lastDreamingSweepMs < 30 * 60 * 1000L) return;
        lastDreamingSweepMs = now;
        aiOne.runNightlyDreaming(now);
        aiTwo.runNightlyDreaming(now);
        flushDirtyStateNow();
    }

    /** Handles user messages sent in the locked Group Chat (both AI 1 & AI 2 respond). */
    public void handleUserGroupMessage(String text, ChatMessage quoted, boolean speakAloud) {
        if (text == null || text.trim().isEmpty()) return;
        JSONObject cfg = saveManager.loadConfig();
        String userName = cfg.optString("userName", "Traveler");
        String ai1Name = cfg.optString("ai1Name", "Fern");
        String ai2Name = cfg.optString("ai2Name", "Frieren");

        ChatMessage userMsg = (quoted != null)
                ? ChatMessage.createReply(ChatMessage.SENDER_USER, userName, text.trim(), quoted, false)
                : ChatMessage.create(ChatMessage.SENDER_USER, userName, text.trim(), false);
        appendGroupMessage(userMsg);

        String reply1 = aiOne.respondToUser(userName, text.trim(), sharedFacts, sharedRelations, grammarEngine);
        ChatMessage ai1Msg = ChatMessage.createReply(ChatMessage.SENDER_AI_1, ai1Name, reply1, userMsg, false);
        appendGroupMessage(ai1Msg);

        String reply2 = aiTwo.respondToUser(userName, text.trim(), sharedFacts, sharedRelations, grammarEngine);
        ChatMessage ai2Msg = ChatMessage.createReply(ChatMessage.SENDER_AI_2, ai2Name, reply2, userMsg, false);
        appendGroupMessage(ai2Msg);

        if (speakAloud) {
            voiceController.speak(ChatMessage.SENDER_AI_1, reply1);
        }
    }

    /** Autonomous free-will backchannel turn between AI 1 and AI 2 (5 AM - 11 PM). */
    public synchronized void stepAutonomousBackchannel() {
        if (evaluateCircadianState()) return;

        JSONObject cfg = saveManager.loadConfig();
        String ai1Name = cfg.optString("ai1Name", "Fern");
        String ai2Name = cfg.optString("ai2Name", "Frieren");

        ChatMessage lastMsg = null;
        synchronized (backchannelMessages) {
            if (!backchannelMessages.isEmpty()) {
                lastMsg = backchannelMessages.get(backchannelMessages.size() - 1);
            }
        }
        String lastText = (lastMsg != null) ? lastMsg.text : "";

        if (backchannelTurnAiOne) {
            String line = aiOne.generateBackchannelTurn(lastText, sharedFacts, grammarEngine);
            ChatMessage msg = (lastMsg != null && ChatMessage.SENDER_AI_2.equals(lastMsg.senderId))
                    ? ChatMessage.createReply(ChatMessage.SENDER_AI_1, ai1Name, line, lastMsg, true)
                    : ChatMessage.create(ChatMessage.SENDER_AI_1, ai1Name, line, true);
            appendBackchannelMessage(msg);
            if (aiOne.shouldSelfDeleteBackchannel(line)) {
                removeBackchannelMessage(msg.id);
            }
        } else {
            String line = aiTwo.generateBackchannelTurn(lastText, sharedFacts, sharedRelations, grammarEngine);
            ChatMessage msg = (lastMsg != null && ChatMessage.SENDER_AI_1.equals(lastMsg.senderId))
                    ? ChatMessage.createReply(ChatMessage.SENDER_AI_2, ai2Name, line, lastMsg, true)
                    : ChatMessage.create(ChatMessage.SENDER_AI_2, ai2Name, line, true);
            appendBackchannelMessage(msg);
            if (aiTwo.shouldSelfDeleteBackchannel(line)) {
                removeBackchannelMessage(msg.id);
            }
        }
        backchannelTurnAiOne = !backchannelTurnAiOne;
    }

    /** Ingests web knowledge discovered by the autonomous background WebViews. */
    public synchronized void ingestWebDiscovery(boolean fromAiOne, String pageTitle, String snippet) {
        if (snippet == null || snippet.trim().length() < 12) return;
        String clean = "[" + (fromAiOne ? "AI 1 Web" : "AI 2 Web") + "] " + pageTitle + ": " + snippet.trim();
        long[] vec = HdcMath.flyHash(clean);
        sharedFacts.addOrReinforce(clean, vec, 0, 1.0f);
    }

    /** Minecraft-style 4-5 second dirty-check atomic flush to Documents/Zoltraak_Save/. */
    public synchronized void flushDirtyStateNow() {
        File saveDir = saveManager.getSaveDir();
        try {
            if (sharedFacts.isDirty()) {
                sharedFacts.saveToFile(new File(saveDir, "shared_facts.hdc"));
            }
            if (sharedRelations.isDirty()) {
                sharedRelations.saveToFile(new File(saveDir, "shared_relations.hdc"));
            }
            aiOne.saveIfDirty(saveDir);
            aiTwo.saveIfDirty(saveDir);

            if (groupChatDirty) {
                synchronized (groupMessages) {
                    saveManager.saveMessages(groupMessages, false);
                }
                groupChatDirty = false;
            }
            if (backchannelDirty) {
                synchronized (backchannelMessages) {
                    saveManager.saveMessages(backchannelMessages, true);
                }
                backchannelDirty = false;
            }
            lastSaveTimestampMs = System.currentTimeMillis();
        } catch (IOException ignored) {}
    }

    public void appendGroupMessage(ChatMessage msg) {
        synchronized (groupMessages) {
            groupMessages.add(msg);
            groupChatDirty = true;
        }
        notifyMessagesUpdated();
    }

    public void appendBackchannelMessage(ChatMessage msg) {
        synchronized (backchannelMessages) {
            backchannelMessages.add(msg);
            if (backchannelMessages.size() > 250) {
                backchannelMessages.remove(0);
            }
            backchannelDirty = true;
        }
        notifyMessagesUpdated();
    }

    private void removeBackchannelMessage(String id) {
        synchronized (backchannelMessages) {
            for (int i = backchannelMessages.size() - 1; i >= 0; i--) {
                if (backchannelMessages.get(i).id.equals(id)) {
                    backchannelMessages.remove(i);
                    backchannelDirty = true;
                    break;
                }
            }
        }
        notifyMessagesUpdated();
    }

    public List<ChatMessage> getGroupMessages() {
        synchronized (groupMessages) {
            return Collections.unmodifiableList(new ArrayList<>(groupMessages));
        }
    }

    public List<ChatMessage> getBackchannelMessages() {
        synchronized (backchannelMessages) {
            return Collections.unmodifiableList(new ArrayList<>(backchannelMessages));
        }
    }

    public SaveManager getSaveManager() { return saveManager; }
    public AiOneMind getAiOne() { return aiOne; }
    public AiTwoMind getAiTwo() { return aiTwo; }
    public VoiceController getVoiceController() { return voiceController; }
    public boolean isDreamingActive() { return dreamingActive; }
    public long getLastSaveTimestampMs() { return lastSaveTimestampMs; }
    public int getSharedKnowledgeCount() { return sharedFacts.size() + sharedRelations.size(); }

    public void addListener(Listener l) { listeners.addIfAbsent(l); }
    public void removeListener(Listener l) { listeners.remove(l); }

    private void notifyMessagesUpdated() {
        for (Listener l : listeners) l.onMessagesUpdated();
    }

    private void notifyStateChanged() {
        String status = dreamingActive ? "Dreaming (11 PM - 5 AM)" : "Awake & Observing";
        for (Listener l : listeners) l.onStateChanged(dreamingActive, status);
    }
}
