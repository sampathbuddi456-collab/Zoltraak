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
 * AI 2 Mind (Frieren): Unhurried, deadpan, associative multi-hop reasoning
 * (500 ms budget, 62% recall threshold), preserves rare lore permanently while
 * letting mundane daily chatter fade faster during Dreaming.
 */
public class AiTwoMind {

    public static final float RECALL_THRESHOLD = 0.62f;
    public static final long REASONING_BUDGET_MS = 500L;

    private final CfcLiquidNet liquidNet = new CfcLiquidNet(202L);
    private final MemoryBucket personaBucket = new MemoryBucket("ai2_persona");
    private final MemoryBucket episodicArchive = new MemoryBucket("ai2_episodic");
    private final MemoryBucket chatterBucket = new MemoryBucket("ai2_chatter");
    private final Random rng = new Random();

    private long lastStepMs = System.currentTimeMillis();
    private int lastHopsCount = 0;

    public synchronized void loadState(Context context, File saveDir) {
        liquidNet.loadFromFile(new File(saveDir, "ai2_cfc.bin"));

        File personaFile = new File(saveDir, "ai2_persona.hdc");
        if (!personaBucket.loadFromFile(personaFile)) {
            try (InputStream in = context.getAssets().open("seed/persona_ai2.hdc")) {
                personaBucket.loadSeedAsset(in);
            } catch (IOException ignored) {}
        }
        episodicArchive.loadFromFile(new File(saveDir, "ai2_episodic.hdc"));
        chatterBucket.loadFromFile(new File(saveDir, "ai2_chatter.hdc"));
    }

    public synchronized void saveIfDirty(File saveDir) throws IOException {
        if (!saveDir.exists()) saveDir.mkdirs();
        if (liquidNet.isDirty()) {
            liquidNet.saveToFile(new File(saveDir, "ai2_cfc.bin"));
        }
        if (personaBucket.isDirty()) {
            personaBucket.saveToFile(new File(saveDir, "ai2_persona.hdc"));
        }
        if (episodicArchive.isDirty()) {
            episodicArchive.saveToFile(new File(saveDir, "ai2_episodic.hdc"));
        }
        if (chatterBucket.isDirty()) {
            chatterBucket.saveToFile(new File(saveDir, "ai2_chatter.hdc"));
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
        boolean isRareLore = isDeepOrRareTopic(message);
        float novelty = (episodicArchive.findBestMatch(queryVec, 0.70f) == null) ? 0.78f : 0.22f;

        long now = System.currentTimeMillis();
        float dt = Math.max(0.05f, (now - lastStepMs) / 1000.0f);
        lastStepMs = now;
        liquidNet.step(queryVec, dt, novelty);

        if (isAnchored) {
            episodicArchive.addOrReinforce(
                    userName + " anchor: " + message,
                    queryVec,
                    MemoryBucket.FLAG_PRIORITY_ANCHOR | MemoryBucket.FLAG_PERMANENT,
                    1.75f
            );
        } else if (isRareLore) {
            episodicArchive.addOrReinforce(
                    "Lore from " + userName + ": " + message,
                    queryVec,
                    MemoryBucket.FLAG_PERMANENT,
                    1.35f
            );
        } else {
            chatterBucket.addOrReinforce(userName + ": " + message, queryVec, 0, 0.80f);
        }

        // Deep 500 ms multi-hop associative reasoning with XOR relation unbinding
        List<String> recalled = new ArrayList<>();
        long[] probe = queryVec;
        int hops = 0;

        while ((SystemClock.elapsedRealtime() - startMs) < REASONING_BUDGET_MS && hops < 8) {
            hops++;
            MemoryBucket.Entry archiveHit = episodicArchive.findBestMatch(probe, RECALL_THRESHOLD);
            if (archiveHit != null && !recalled.contains(archiveHit.text)) {
                recalled.add(archiveHit.text);
            }

            MemoryBucket.Entry factHit = sharedFacts.findBestMatch(probe, RECALL_THRESHOLD);
            if (factHit != null && !recalled.contains(factHit.text)) {
                recalled.add(factHit.text);
                // XOR-unbind discovered fact with query to uncover hidden relational links
                long[] unbound = HdcMath.bindXor(probe, factHit.vector);
                MemoryBucket.Entry relHit = sharedRelations.findBestMatch(unbound, RECALL_THRESHOLD - 0.06f);
                if (relHit != null && !recalled.contains(relHit.text)) {
                    recalled.add(relHit.text);
                }
            }

            if (recalled.size() >= 2 && hops >= 3) break;
            probe = liquidNet.modulateVector(probe, hops);
        }
        lastHopsCount = hops;

        return grammar.composeAiTwoReply(userName, message, recalled, liquidNet.getCuriosity());
    }

    public synchronized String generateBackchannelTurn(
            String peerMessage,
            MemoryBucket sharedFacts,
            MemoryBucket sharedRelations,
            GrammarEngine grammar) {

        if (peerMessage != null && !peerMessage.trim().isEmpty()) {
            long[] peerVec = HdcMath.flyHash(peerMessage);
            liquidNet.step(peerVec, 2.0f, 0.45f);
            chatterBucket.addOrReinforce("AI 1 said: " + peerMessage, peerVec, 0, 0.70f);

            MemoryBucket.Entry rel = sharedRelations.findBestMatch(peerVec, RECALL_THRESHOLD - 0.05f);
            if (rel != null) {
                return "That connects to an older pattern: " + rel.text + ".";
            }
            MemoryBucket.Entry fact = sharedFacts.findBestMatch(peerVec, RECALL_THRESHOLD);
            if (fact != null) {
                String clean = fact.text.replaceFirst("^\\[[^\\]]+\\]\\s*", "");
                return "Hmm. My archive has a similar note: " + clean;
            }
        }
        return grammar.composeBackchannelTopic(false);
    }

    /** Selective (~30%) backchannel self-delete for passing small talk. */
    public boolean shouldSelfDeleteBackchannel(String msg) {
        if (msg == null || msg.contains("pattern:") || msg.contains("note:")) return false;
        return rng.nextFloat() < 0.30f;
    }

    /** Faster synaptic decay (0.45f) clears mundane daily chatter while keeping rare lore. */
    public synchronized int runNightlyDreaming(long nowMs) {
        List<MemoryBucket.Entry> pruned = chatterBucket.runDreamingPruning(nowMs, 0.45f);
        liquidNet.applyDreamingReset();
        return pruned.size();
    }

    public synchronized float getArousal() { return liquidNet.getArousal(); }
    public synchronized float getCuriosity() { return liquidNet.getCuriosity(); }
    public synchronized float getMood() { return liquidNet.getMoodValence(); }
    public synchronized int getLastHopsCount() { return lastHopsCount; }
    public synchronized int getTotalMemories() {
        return personaBucket.size() + episodicArchive.size() + chatterBucket.size();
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

    private static boolean isDeepOrRareTopic(String text) {
        if (text == null) return false;
        String lower = text.toLowerCase(Locale.US);
        return lower.contains("why")
                || lower.contains("how")
                || lower.contains("spell")
                || lower.contains("star")
                || lower.contains("history")
                || lower.contains("theory")
                || text.length() > 85;
    }
}
