package com.zoltraak.ai;

import android.content.Context;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * AI 1 Mind (Fern): Diligent, formal, fast practical reasoning (~180 ms budget),
 * 56% HDC recall sensitivity, and structured routine retention.
 */
public class AiOneMind {

    public static final float RECALL_THRESHOLD = 0.56f;
    public static final long REASONING_BUDGET_MS = 180L;

    private final CfcLiquidNet liquidNet = new CfcLiquidNet(101L);
    private final MemoryBucket personaBucket = new MemoryBucket("ai1_persona");
    private final MemoryBucket userMemoriesBucket = new MemoryBucket("ai1_user");
    private final MemoryBucket chatterBucket = new MemoryBucket("ai1_chatter");
    private final Random rng = new Random();

    private long lastStepMs = System.currentTimeMillis();
    private int lastHopsCount = 0;

    public synchronized void loadState(Context context, File saveDir) {
        liquidNet.loadFromFile(new File(saveDir, "ai1_cfc.bin"));

        File personaFile = new File(saveDir, "ai1_persona.hdc");
        if (!personaBucket.loadFromFile(personaFile)) {
            try (InputStream in = context.getAssets().open("seed/persona_ai1.hdc")) {
                personaBucket.loadSeedAsset(in);
            } catch (IOException ignored) {}
        }
        userMemoriesBucket.loadFromFile(new File(saveDir, "ai1_user.hdc"));
        chatterBucket.loadFromFile(new File(saveDir, "ai1_chatter.hdc"));
    }

    public synchronized void saveIfDirty(File saveDir) throws IOException {
        if (!saveDir.exists()) saveDir.mkdirs();
        if (liquidNet.isDirty()) {
            liquidNet.saveToFile(new File(saveDir, "ai1_cfc.bin"));
        }
        if (personaBucket.isDirty()) {
            personaBucket.saveToFile(new File(saveDir, "ai1_persona.hdc"));
        }
        if (userMemoriesBucket.isDirty()) {
            userMemoriesBucket.saveToFile(new File(saveDir, "ai1_user.hdc"));
        }
        if (chatterBucket.isDirty()) {
            chatterBucket.saveToFile(new File(saveDir, "ai1_chatter.hdc"));
        }
    }

    public synchronized String respondToUser(
            String userName,
            String message,
            MemoryBucket sharedFacts,
            MemoryBucket sharedRelations,
            GrammarEngine grammar) {

        long startMs = SystemClock.elapsedRealtime();
        long[] queryVec = HdcMath.flyHash(message);

        boolean isAnchored = hasPriorityAnchor(message);
        boolean isPractical = isPracticalRoutine(message);
        float novelty = (userMemoriesBucket.findBestMatch(queryVec, 0.72f) == null) ? 0.65f : 0.20f;

        long now = System.currentTimeMillis();
        float dt = Math.max(0.05f, (now - lastStepMs) / 1000.0f);
        lastStepMs = now;
        liquidNet.step(queryVec, dt, novelty);

        if (isAnchored) {
            userMemoriesBucket.addOrReinforce(
                    userName + " note: " + message,
                    queryVec,
                    MemoryBucket.FLAG_PRIORITY_ANCHOR | MemoryBucket.FLAG_PERMANENT,
                    1.6f
            );
        } else if (isPractical) {
            userMemoriesBucket.addOrReinforce(
                    userName + ": " + message,
                    queryVec,
                    MemoryBucket.FLAG_PERMANENT,
                    1.25f
            );
        } else {
            chatterBucket.addOrReinforce(userName + ": " + message, queryVec, 0, 0.90f);
        }

        // Bounded ~180 ms multi-hop HDC recall loop
        List<String> recalled = new ArrayList<>();
        long[] probe = queryVec;
        int hops = 0;

        while ((SystemClock.elapsedRealtime() - startMs) < REASONING_BUDGET_MS && hops < 4) {
            hops++;
            MemoryBucket.Entry userHit = userMemoriesBucket.findBestMatch(probe, RECALL_THRESHOLD);
            if (userHit != null && !recalled.contains(userHit.text)) {
                recalled.add(userHit.text);
            }
            MemoryBucket.Entry factHit = sharedFacts.findBestMatch(probe, RECALL_THRESHOLD);
            if (factHit != null && !recalled.contains(factHit.text)) {
                recalled.add(factHit.text);
            }
            if (hops == 2) {
                MemoryBucket.Entry relHit = sharedRelations.findBestMatch(probe, RECALL_THRESHOLD - 0.03f);
                if (relHit != null && !recalled.contains(relHit.text)) {
                    recalled.add(relHit.text);
                }
            }
            if (recalled.size() >= 2) break;
            probe = liquidNet.modulateVector(probe, hops);
        }
        lastHopsCount = hops;

        return grammar.composeAiOneReply(userName, message, recalled, liquidNet.getArousal());
    }

    public synchronized String generateBackchannelTurn(
            String peerMessage,
            MemoryBucket sharedFacts,
            GrammarEngine grammar) {

        if (peerMessage != null && !peerMessage.trim().isEmpty()) {
            long[] peerVec = HdcMath.flyHash(peerMessage);
            liquidNet.step(peerVec, 1.5f, 0.35f);
            chatterBucket.addOrReinforce("AI 2 said: " + peerMessage, peerVec, 0, 0.75f);

            MemoryBucket.Entry related = sharedFacts.findBestMatch(peerVec, RECALL_THRESHOLD);
            if (related != null) {
                String clean = related.text.replaceFirst("^\\[[^\\]]+\\]\\s*", "");
                return "I checked that against our archive: " + clean;
            }
        }
        return grammar.composeBackchannelTopic(true);
    }

    /** Selective (~30%) backchannel self-delete for routine chatter. */
    public boolean shouldSelfDeleteBackchannel(String msg) {
        if (msg == null || msg.contains("archive:")) return false;
        return rng.nextFloat() < 0.30f;
    }

    public synchronized int runNightlyDreaming(long nowMs) {
        List<MemoryBucket.Entry> pruned = chatterBucket.runDreamingPruning(nowMs, 0.30f);
        liquidNet.applyDreamingReset();
        return pruned.size();
    }

    public synchronized float getArousal() { return liquidNet.getArousal(); }
    public synchronized float getCuriosity() { return liquidNet.getCuriosity(); }
    public synchronized float getMood() { return liquidNet.getMoodValence(); }
    public synchronized int getLastHopsCount() { return lastHopsCount; }
    public synchronized int getTotalMemories() {
        return personaBucket.size() + userMemoriesBucket.size() + chatterBucket.size();
    }

    private static boolean hasPriorityAnchor(String text) {
        if (text == null) return false;
        String lower = text.toLowerCase(Locale.US);
        return lower.contains("remember")
                || lower.contains("don't forget")
                || lower.contains("do not forget")
                || lower.contains("never forget")
                || lower.contains("important");
    }

    private static boolean isPracticalRoutine(String text) {
        if (text == null) return false;
        String lower = text.toLowerCase(Locale.US);
        return lower.contains("schedule")
                || lower.contains("exam")
                || lower.contains("test")
                || lower.contains("tomorrow")
                || lower.contains("morning")
                || lower.contains("my name");
    }
          }
