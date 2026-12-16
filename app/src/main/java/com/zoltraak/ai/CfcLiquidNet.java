package com.zoltraak.ai;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Random;

/**
 * 256-neuron Closed-form Continuous-time (CfC) Liquid Neural Network.
 * Models continuous mood/arousal/curiosity state and adaptive time constants (tau)
 * without needing backprop or cloud servers.
 */
public class CfcLiquidNet {

    public static final int NEURONS = 256;
    private static final int INPUT_BLOCKS = 64; // 8192 bits / 128 bits per block

    private final float[] state = new float[NEURONS];
    private final float[] tauBase = new float[NEURONS];
    private final float[] bias = new float[NEURONS];
    private final float[][] wInput = new float[NEURONS][INPUT_BLOCKS];
    private final float[] wRecurrent = new float[NEURONS]; // sparse ring-skip weights

    private float arousal = 0.45f;
    private float curiosity = 0.55f;
    private float moodValence = 0.50f;
    private boolean dirty = false;

    public CfcLiquidNet(long seed) {
        Random rng = new Random(seed);
        for (int i = 0; i < NEURONS; i++) {
            tauBase[i] = 0.35f + rng.nextFloat() * 1.65f;
            bias[i] = (rng.nextFloat() - 0.5f) * 0.15f;
            wRecurrent[i] = (rng.nextFloat() - 0.5f) * 0.45f;
            state[i] = (rng.nextFloat() - 0.5f) * 0.1f;
            for (int b = 0; b < INPUT_BLOCKS; b++) {
                wInput[i][b] = (rng.nextFloat() - 0.5f) * 0.18f;
            }
        }
    }

    /**
     * Advances the continuous-time liquid state using an 8,192-bit HDC vector
     * and elapsed time delta dt (in seconds).
     */
    public synchronized float step(long[] hdcVec, float dtSeconds, float noveltyBoost) {
        float dt = Math.max(0.02f, Math.min(dtSeconds, 5.0f));
        float[] inputEnergy = new float[INPUT_BLOCKS];
        for (int b = 0; b < INPUT_BLOCKS; b++) {
            int bits = Long.bitCount(hdcVec[b * 2]) + Long.bitCount(hdcVec[b * 2 + 1]);
            inputEnergy[b] = (bits / 128.0f) - 0.125f;
        }

        float[] nextState = new float[NEURONS];
        float energySum = 0.0f;

        for (int i = 0; i < NEURONS; i++) {
            float drive = bias[i];
            for (int b = 0; b < INPUT_BLOCKS; b++) {
                drive += wInput[i][b] * inputEnergy[b];
            }
            int prevIdx = (i + NEURONS - 1) & (NEURONS - 1);
            int skipIdx = (i + 17) & (NEURONS - 1);
            drive += wRecurrent[i] * (0.6f * state[prevIdx] + 0.4f * state[skipIdx]);

            // Liquid time-constant modulation: high novelty speeds up neuron response
            float liquidTau = tauBase[i] / (1.0f + Math.abs(drive) + noveltyBoost);
            float decay = (float) Math.exp(-dt / Math.max(0.05f, liquidTau));
            float target = (float) Math.tanh(drive);

            nextState[i] = state[i] * decay + target * (1.0f - decay);
            energySum += Math.abs(nextState[i]);
        }

        System.arraycopy(nextState, 0, state, 0, NEURONS);

        float meanActivity = energySum / NEURONS;
        arousal = clamp01(0.85f * arousal + 0.15f * (meanActivity * 1.4f + noveltyBoost * 0.3f));
        curiosity = clamp01(0.90f * curiosity + 0.10f * (0.35f + noveltyBoost * 0.65f));
        moodValence = clamp01(0.92f * moodValence + 0.08f * (0.5f + state[0] * 0.4f));

        // Hebbian-like trace reinforcement when novelty is high
        if (noveltyBoost > 0.25f) {
            float lr = 0.0025f * noveltyBoost;
            for (int i = 0; i < NEURONS; i += 2) {
                int b = i % INPUT_BLOCKS;
                wInput[i][b] = clampWeight(wInput[i][b] + lr * state[i] * inputEnergy[b]);
            }
        }

        dirty = true;
        return meanActivity;
    }

    /** Multi-hop associative perturbation used during reasoning loops. */
    public synchronized long[] modulateVector(long[] baseVec, int hopIndex) {
        long[] out = baseVec.clone();
        int wordIdx = (hopIndex * 7) & (HdcMath.VEC_LONGS - 1);
        int neuronIdx = (hopIndex * 13) & (NEURONS - 1);
        if (Math.abs(state[neuronIdx]) > 0.28f) {
            int bitPos = Math.abs(Float.floatToIntBits(state[neuronIdx])) & 63;
            out[wordIdx] ^= (1L << bitPos);
        }
        return out;
    }

    public synchronized void applyDreamingReset() {
        for (int i = 0; i < NEURONS; i++) {
            state[i] *= 0.25f;
        }
        arousal = 0.20f;
        curiosity = 0.60f;
        dirty = true;
    }

    public synchronized float getArousal() { return arousal; }
    public synchronized float getCuriosity() { return curiosity; }
    public synchronized float getMoodValence() { return moodValence; }
    public synchronized boolean isDirty() { return dirty; }

    public synchronized void saveToFile(File targetFile) throws IOException {
        File tmp = new File(targetFile.getParentFile(), targetFile.getName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new FileOutputStream(tmp))) {
            out.writeInt(0x43464331); // "CFC1"
            out.writeFloat(arousal);
            out.writeFloat(curiosity);
            out.writeFloat(moodValence);
            for (int i = 0; i < NEURONS; i++) {
                out.writeFloat(state[i]);
                out.writeFloat(tauBase[i]);
                out.writeFloat(bias[i]);
                out.writeFloat(wRecurrent[i]);
                for (int b = 0; b < INPUT_BLOCKS; b++) {
                    out.writeFloat(wInput[i][b]);
                }
            }
            out.flush();
        }
        if (targetFile.exists() && !targetFile.delete()) {
            // Fallback overwrite handled by renameTo on POSIX/Android
        }
        if (!tmp.renameTo(targetFile)) {
            throw new IOException("Atomic rename failed for " + targetFile.getName());
        }
        dirty = false;
    }

    public synchronized boolean loadFromFile(File file) {
        if (file == null || !file.exists()) return false;
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            if (in.readInt() != 0x43464331) return false;
            arousal = in.readFloat();
            curiosity = in.readFloat();
            moodValence = in.readFloat();
            for (int i = 0; i < NEURONS; i++) {
                state[i] = in.readFloat();
                tauBase[i] = in.readFloat();
                bias[i] = in.readFloat();
                wRecurrent[i] = in.readFloat();
                for (int b = 0; b < INPUT_BLOCKS; b++) {
                    wInput[i][b] = in.readFloat();
                }
            }
            dirty = false;
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static float clamp01(float v) {
        return Math.max(0.0f, Math.min(1.0f, v));
    }

    private static float clampWeight(float v) {
        return Math.max(-1.5f, Math.min(1.5f, v));
    }
}
