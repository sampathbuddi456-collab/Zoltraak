package com.zoltraak.ai;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/**
 * 8,192-bit Sparse Hyperdimensional Computing (HDC) math engine.
 * Represented as 128 x 64-bit longs (1,024 bytes per vector) for hardware POPCNT.
 */
public final class HdcMath {

    public static final int VEC_BITS = 8192;
    public static final int VEC_LONGS = 128;
    public static final int VEC_BYTES = 1024;
    public static final int ACTIVE_BITS = 1024;

    private HdcMath() {}

    /**
     * Deterministic 8,192-bit sparse FlyHash projection using character 3-grams.
     */
    public static long[] flyHash(String text) {
        long[] vec = new long[VEC_LONGS];
        if (text == null || text.trim().isEmpty()) {
            return vec;
        }
        String clean = " " + text.toLowerCase(Locale.US)
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim() + " ";

        int[] scores = new int[VEC_BITS];
        int maxGram = Math.max(1, clean.length() - 2);
        for (int i = 0; i < maxGram; i++) {
            String gram = clean.substring(i, Math.min(clean.length(), i + 3));
            long h1 = mix64(fnv1a64(gram));
            long h2 = mix64(h1 ^ 0x9E3779B97F4A7C15L);
            for (int k = 0; k < 8; k++) {
                long stream = (k < 4) ? (h1 >>> (k * 16)) : (h2 >>> ((k - 4) * 16));
                int idx = (int) (stream & (VEC_BITS - 1));
                scores[idx]++;
            }
        }

        // Select top ACTIVE_BITS via partial selection threshold
        int[] copy = Arrays.copyOf(scores, VEC_BITS);
        Arrays.sort(copy);
        int threshold = Math.max(1, copy[VEC_BITS - ACTIVE_BITS]);

        int setCount = 0;
        for (int i = 0; i < VEC_BITS && setCount < ACTIVE_BITS; i++) {
            if (scores[i] > threshold) {
                vec[i >>> 6] |= (1L << (i & 63));
                setCount++;
            }
        }
        for (int i = 0; i < VEC_BITS && setCount < ACTIVE_BITS; i++) {
            if (scores[i] == threshold) {
                vec[i >>> 6] |= (1L << (i & 63));
                setCount++;
            }
        }
        return vec;
    }

    /** Bitwise XOR binding (associative, self-inverse relational operator). */
    public static long[] bindXor(long[] a, long[] b) {
        long[] out = new long[VEC_LONGS];
        for (int i = 0; i < VEC_LONGS; i++) {
            out[i] = a[i] ^ b[i];
        }
        return out;
    }

    /** Majority-vote bundling of multiple vectors into a single prototype vector. */
    public static long[] bundle(long[][] vectors) {
        long[] out = new long[VEC_LONGS];
        if (vectors == null || vectors.length == 0) return out;
        int half = vectors.length / 2;
        for (int bit = 0; bit < VEC_BITS; bit++) {
            int w = bit >>> 6;
            long mask = 1L << (bit & 63);
            int count = 0;
            for (long[] v : vectors) {
                if ((v[w] & mask) != 0L) count++;
            }
            if (count > half) {
                out[w] |= mask;
            }
        }
        return out;
    }

    /**
     * Normalized similarity in [0.0, 1.0] using hardware POPCNT (Long.bitCount).
     * 1.0 = identical vectors, ~0.50 = orthogonal random vectors.
     */
    public static float similarity(long[] a, long[] b) {
        int hamming = 0;
        for (int i = 0; i < VEC_LONGS; i++) {
            hamming += Long.bitCount(a[i] ^ b[i]);
        }
        return 1.0f - ((float) hamming / (float) VEC_BITS);
    }

    public static byte[] toBytes(long[] vec) {
        ByteBuffer buf = ByteBuffer.allocate(VEC_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (long l : vec) {
            buf.putLong(l);
        }
        return buf.array();
    }

    public static long[] fromBytes(byte[] bytes) {
        long[] vec = new long[VEC_LONGS];
        if (bytes == null || bytes.length < VEC_BYTES) return vec;
        ByteBuffer buf = ByteBuffer.wrap(bytes, 0, VEC_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < VEC_LONGS; i++) {
            vec[i] = buf.getLong();
        }
        return vec;
    }

    private static long fnv1a64(String s) {
        long hash = 0xcbf29ce484222325L;
        byte[] data = s.getBytes(StandardCharsets.UTF_8);
        for (byte b : data) {
            hash ^= (b & 0xffL);
            hash *= 0x100000001b3L;
        }
        return hash;
    }

    private static long mix64(long z) {
        z = (z ^ (z >>> 30)) * 0xbf58476d1ce4e5b9L;
        z = (z ^ (z >>> 27)) * 0x94d049bb133111ebL;
        return z ^ (z >>> 31);
    }
}
