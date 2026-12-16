package com.zoltraak.ai;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Stores 8,192-bit HDC vectors with biological decay, priority anchors,
 * and Minecraft-style atomic (.tmp -> rename) binary persistence.
 */
public class MemoryBucket {

    public static final int FLAG_PERMANENT = 1;
    public static final int FLAG_PRIORITY_ANCHOR = 2;
    private static final long FOUR_DAYS_MS = 4L * 24L * 60L * 60L * 1000L;
    private static final long FIVE_DAYS_MS = 5L * 24L * 60L * 60L * 1000L;

    public static class Entry {
        public final String text;
        public final long[] vector;
        public int flags;
        public float strength;
        public long lastAccessedMs;

        public Entry(String text, long[] vector, int flags, float strength, long lastAccessedMs) {
            this.text = text;
            this.vector = vector;
            this.flags = flags;
            this.strength = strength;
            this.lastAccessedMs = lastAccessedMs;
        }

        public boolean isProtected() {
            return (flags & (FLAG_PERMANENT | FLAG_PRIORITY_ANCHOR)) != 0;
        }
    }

    private final String bucketName;
    private final List<Entry> entries = new ArrayList<>();
    private boolean dirty = false;

    public MemoryBucket(String bucketName) {
        this.bucketName = bucketName;
    }

    public synchronized void addOrReinforce(String text, long[] vec, int flags, float initialStrength) {
        if (text == null || text.trim().isEmpty()) return;
        long now = System.currentTimeMillis();
        for (Entry e : entries) {
            if (e.text.equalsIgnoreCase(text.trim()) || HdcMath.similarity(e.vector, vec) > 0.92f) {
                e.flags |= flags;
                e.strength = Math.min(2.0f, e.strength + 0.35f);
                e.lastAccessedMs = now;
                if (e.strength >= 1.55f) {
                    e.flags |= FLAG_PERMANENT;
                }
                dirty = true;
                return;
            }
        }
        entries.add(new Entry(text.trim(), vec, flags, initialStrength, now));
        dirty = true;
    }

    public synchronized Entry findBestMatch(long[] queryVec, float minSimilarity) {
        Entry best = null;
        float bestScore = minSimilarity;
        for (Entry e : entries) {
            float sim = HdcMath.similarity(queryVec, e.vector);
            if (sim >= bestScore) {
                bestScore = sim;
                best = e;
            }
        }
        if (best != null) {
            best.lastAccessedMs = System.currentTimeMillis();
            best.strength = Math.min(2.0f, best.strength + 0.08f);
            dirty = true;
        }
        return best;
    }

    public synchronized List<Entry> findTopMatches(long[] queryVec, float minSimilarity, int limit) {
        List<Entry> matches = new ArrayList<>();
        List<Float> scores = new ArrayList<>();
        for (Entry e : entries) {
            float sim = HdcMath.similarity(queryVec, e.vector);
            if (sim >= minSimilarity) {
                int pos = 0;
                while (pos < scores.size() && scores.get(pos) >= sim) pos++;
                if (pos < limit) {
                    matches.add(pos, e);
                    scores.add(pos, sim);
                    if (matches.size() > limit) {
                        matches.remove(limit);
                        scores.remove(limit);
                    }
                }
            }
        }
        return matches;
    }

    /**
     * Nightly Dreaming pass (11 PM - 5 AM):
     * Prunes unreinforced chatter older than 4-5 days unless protected by
     * a priority anchor or repeated reinforcement.
     */
    public synchronized List<Entry> runDreamingPruning(long nowMs, float decayRate) {
        List<Entry> pruned = new ArrayList<>();
        Iterator<Entry> it = entries.iterator();
        while (it.hasNext()) {
            Entry e = it.next();
            if (e.isProtected()) continue;
            long ageMs = Math.max(0L, nowMs - e.lastAccessedMs);
            if (ageMs >= FOUR_DAYS_MS) {
                e.strength -= decayRate;
                if (ageMs >= FIVE_DAYS_MS || e.strength <= 0.15f) {
                    pruned.add(e);
                    it.remove();
                    dirty = true;
                }
            }
        }
        return pruned;
    }

    public synchronized int size() { return entries.size(); }
    public synchronized boolean isDirty() { return dirty; }
    public synchronized String getBucketName() { return bucketName; }

    public synchronized void loadSeedAsset(InputStream in) throws IOException {
        if (in == null) return;
        byte[] header = new byte[4];
        if (in.read(header) < 4) return;
        int count = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getInt();
        long now = System.currentTimeMillis();
        for (int i = 0; i < count; i++) {
            byte[] lenBuf = new byte[2];
            if (in.read(lenBuf) < 2) break;
            int textLen = ByteBuffer.wrap(lenBuf).order(ByteOrder.LITTLE_ENDIAN).getShort() & 0xFFFF;
            byte[] textBytes = new byte[textLen];
            readFully(in, textBytes);
            int flags = in.read();
            byte[] vecBytes = new byte[HdcMath.VEC_BYTES];
            readFully(in, vecBytes);
            String label = new String(textBytes, StandardCharsets.UTF_8);
            entries.add(new Entry(label, HdcMath.fromBytes(vecBytes), flags, 1.0f, now));
        }
        dirty = true;
    }

    public synchronized void saveToFile(File targetFile) throws IOException {
        File tmp = new File(targetFile.getParentFile(), targetFile.getName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(tmp))) {
            out.writeInt(0x48444332); // "HDC2"
            out.writeInt(entries.size());
            for (Entry e : entries) {
                byte[] raw = e.text.getBytes(StandardCharsets.UTF_8);
                out.writeShort(raw.length);
                out.write(raw);
                out.writeInt(e.flags);
                out.writeFloat(e.strength);
                out.writeLong(e.lastAccessedMs);
                out.write(HdcMath.toBytes(e.vector));
            }
            out.flush();
        }
        if (targetFile.exists()) {
            targetFile.delete();
        }
        if (!tmp.renameTo(targetFile)) {
            throw new IOException("Atomic rename failed for " + targetFile.getName());
        }
        dirty = false;
    }

    public synchronized boolean loadFromFile(File file) {
        if (file == null || !file.exists()) return false;
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            if (in.readInt() != 0x48444332) return false;
            int count = in.readInt();
            entries.clear();
            for (int i = 0; i < count; i++) {
                int len = in.readUnsignedShort();
                byte[] raw = new byte[len];
                in.readFully(raw);
                int flags = in.readInt();
                float strength = in.readFloat();
                long lastAccess = in.readLong();
                byte[] vecBytes = new byte[HdcMath.VEC_BYTES];
                in.readFully(vecBytes);
                entries.add(new Entry(new String(raw, StandardCharsets.UTF_8),
                        HdcMath.fromBytes(vecBytes), flags, strength, lastAccess));
            }
            dirty = false;
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static void readFully(InputStream in, byte[] buf) throws IOException {
        int off = 0;
        while (off < buf.length) {
            int r = in.read(buf, off, buf.length - off);
            if (r < 0) throw new IOException("Unexpected EOF");
            off += r;
        }
    }
      }
