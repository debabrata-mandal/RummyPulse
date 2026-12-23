package com.example.rummypulse.utils;

import java.util.Random;

/**
 * Renders a soft, bell-like rendition of the public-domain "Jingle Bells" chorus
 * (J. Pierpont, 1857) as a seamlessly loopable 16-bit mono PCM clip, so no audio asset has
 * to ship with the app.
 */
final class JingleBellsSynth {

    static final int SAMPLE_RATE = 22050;

    private static final double QUARTER_SECONDS = 0.24;
    private static final double NOTE_RING_SECONDS = 1.1;
    /** Short rest before the chorus repeats. */
    private static final double REST_QUARTERS = 2;
    private static final double MASTER_GAIN = 0.8;

    private static final double C5 = 523.25;
    private static final double D5 = 587.33;
    private static final double E5 = 659.25;
    private static final double F5 = 698.46;
    private static final double G5 = 783.99;

    /** Pairs of {frequency Hz, length in quarter notes}. */
    private static final double[][] CHORUS = {
            {E5, 1}, {E5, 1}, {E5, 2},
            {E5, 1}, {E5, 1}, {E5, 2},
            {E5, 1}, {G5, 1}, {C5, 1.5}, {D5, 0.5},
            {E5, 4},
            {F5, 1}, {F5, 1}, {F5, 1.5}, {F5, 0.5},
            {F5, 1}, {E5, 1}, {E5, 1}, {E5, 0.5}, {E5, 0.5},
            {E5, 1}, {D5, 1}, {D5, 1}, {E5, 1},
            {D5, 2}, {G5, 2},
            {E5, 1}, {E5, 1}, {E5, 2},
            {E5, 1}, {E5, 1}, {E5, 2},
            {E5, 1}, {G5, 1}, {C5, 1.5}, {D5, 0.5},
            {E5, 4},
            {F5, 1}, {F5, 1}, {F5, 1}, {F5, 1},
            {F5, 1}, {E5, 1}, {E5, 1}, {E5, 0.5}, {E5, 0.5},
            {G5, 1}, {G5, 1}, {F5, 1}, {D5, 1},
            {C5, 4},
    };

    private JingleBellsSynth() {
    }

    static short[] render() {
        double totalQuarters = REST_QUARTERS;
        for (double[] note : CHORUS) {
            totalQuarters += note[1];
        }
        float[] mix = new float[toSample(totalQuarters)];

        double startQuarter = 0;
        for (double[] note : CHORUS) {
            addBell(mix, toSample(startQuarter), note[0]);
            startQuarter += note[1];
        }

        // Light sleigh-bell shake on every half-note beat.
        Random random = new Random(1857L);
        for (double beat = 0; beat < totalQuarters; beat += 2) {
            addSleighBell(mix, toSample(beat), random);
        }

        return normalize(mix);
    }

    private static int toSample(double quarters) {
        return (int) Math.round(quarters * QUARTER_SECONDS * SAMPLE_RATE);
    }

    // Ringing tails wrap around to the start so the clip loops without a click.
    private static void addBell(float[] mix, int start, double frequency) {
        int length = (int) (NOTE_RING_SECONDS * SAMPLE_RATE);
        int attack = (int) (0.005 * SAMPLE_RATE);
        for (int i = 0; i < length; i++) {
            double t = (double) i / SAMPLE_RATE;
            double attackGain = i < attack ? (double) i / attack : 1.0;
            double sample =
                    Math.sin(2 * Math.PI * frequency * t) * Math.exp(-t * 3.5)
                            + 0.35 * Math.sin(2 * Math.PI * frequency * 2 * t) * Math.exp(-t * 6.0)
                            + 0.12 * Math.sin(2 * Math.PI * frequency * 3 * t) * Math.exp(-t * 9.0)
                            + 0.08 * Math.sin(2 * Math.PI * frequency * 4.2 * t) * Math.exp(-t * 14.0);
            mix[(start + i) % mix.length] += (float) (sample * attackGain);
        }
    }

    private static void addSleighBell(float[] mix, int start, Random random) {
        int length = (int) (0.09 * SAMPLE_RATE);
        double previousNoise = 0;
        for (int i = 0; i < length; i++) {
            double t = (double) i / SAMPLE_RATE;
            double noise = random.nextDouble() * 2 - 1;
            double highPassed = noise - previousNoise;
            previousNoise = noise;
            mix[(start + i) % mix.length] += (float) (0.12 * highPassed * Math.exp(-t * 45.0));
        }
    }

    private static short[] normalize(float[] mix) {
        float peak = 0f;
        for (float value : mix) {
            peak = Math.max(peak, Math.abs(value));
        }
        double scale = peak > 0f ? (MASTER_GAIN * Short.MAX_VALUE) / peak : 0;
        short[] pcm = new short[mix.length];
        for (int i = 0; i < mix.length; i++) {
            pcm[i] = (short) Math.round(mix[i] * scale);
        }
        return pcm;
    }
}
