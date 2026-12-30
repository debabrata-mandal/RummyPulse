package com.example.rummypulse.utils;

import java.util.Random;

/**
 * Renders public-domain festive melodies as soft, bell-like, seamlessly loopable 16-bit mono
 * PCM clips, so no audio asset has to ship with the app.
 */
final class BellMelodySynth {

    static final int SAMPLE_RATE = 22050;

    private static final double MASTER_GAIN = 0.8;

    private static final double C4 = 261.63;
    private static final double F4 = 349.23;
    private static final double BB3 = 233.08;
    private static final double C5 = 523.25;
    private static final double D5 = 587.33;
    private static final double E5 = 659.25;
    private static final double F5 = 698.46;
    private static final double G5 = 783.99;
    private static final double A5 = 880.00;
    private static final double C6 = 1046.50;
    private static final double D6 = 1174.66;
    private static final double F6 = 1396.91;

    /** "Jingle Bells" chorus (J. Pierpont, 1857). Pairs of {frequency Hz, length in quarter notes}. */
    private static final double[][] JINGLE_BELLS = {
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

    /**
     * "Auld Lang Syne" (traditional Scottish). Starts on the one-beat pickup and ends on a
     * three-beat note, so the loop keeps an even 4/4 pulse.
     */
    private static final double[][] AULD_LANG_SYNE = {
            {C5, 1},
            {F5, 1.5}, {F5, 0.5}, {F5, 1}, {A5, 1},
            {G5, 1.5}, {F5, 0.5}, {G5, 1}, {A5, 1},
            {F5, 1.5}, {F5, 0.5}, {A5, 1}, {C6, 1},
            {D6, 3}, {D6, 1},
            {C6, 1.5}, {A5, 0.5}, {A5, 1}, {F5, 1},
            {G5, 1.5}, {F5, 0.5}, {G5, 1}, {A5, 0.5}, {G5, 0.5},
            {F5, 1.5}, {D5, 0.5}, {D5, 1}, {C5, 1},
            {F5, 3}, {D6, 1},
            {C6, 1.5}, {A5, 0.5}, {A5, 1}, {F5, 1},
            {G5, 1.5}, {F5, 0.5}, {G5, 1}, {D6, 1},
            {C6, 1.5}, {A5, 0.5}, {A5, 1}, {C6, 1},
            {D6, 3}, {F6, 1},
            {C6, 1.5}, {A5, 0.5}, {A5, 1}, {F5, 1},
            {G5, 1.5}, {F5, 0.5}, {G5, 1}, {A5, 0.5}, {G5, 0.5},
            {F5, 1.5}, {D5, 0.5}, {D5, 1}, {C5, 1},
            {F5, 3},
    };

    /** Low bell on the first beat of each Auld Lang Syne bar (after the pickup). */
    private static final double[] AULD_LANG_SYNE_BASS = {
            F4, C4, F4, BB3, F4, C4, BB3, F4,
            F4, C4, F4, BB3, F4, C4, BB3, F4,
    };

    private BellMelodySynth() {
    }

    /** Brisk chorus with sleigh-bell shakes and a short rest before it repeats. */
    static short[] jingleBells() {
        double quarterSeconds = 0.24;
        double restQuarters = 2;
        double totalQuarters = restQuarters + lengthInQuarters(JINGLE_BELLS);
        float[] mix = new float[toSample(totalQuarters, quarterSeconds)];
        addMelody(mix, JINGLE_BELLS, quarterSeconds, 1.1);

        Random random = new Random(1857L);
        for (double beat = 0; beat < totalQuarters; beat += 2) {
            addSleighBell(mix, toSample(beat, quarterSeconds), random);
        }
        return normalize(mix);
    }

    /** Slow, warm rendition with a soft low bell under each bar. */
    static short[] auldLangSyne() {
        double quarterSeconds = 0.42;
        float[] mix = new float[toSample(lengthInQuarters(AULD_LANG_SYNE), quarterSeconds)];
        addMelody(mix, AULD_LANG_SYNE, quarterSeconds, 1.8);
        for (int bar = 0; bar < AULD_LANG_SYNE_BASS.length; bar++) {
            int start = toSample(1 + bar * 4, quarterSeconds);
            addBell(mix, start, AULD_LANG_SYNE_BASS[bar], 2.4, 0.45, 1.6);
        }
        return normalize(mix);
    }

    private static double lengthInQuarters(double[][] melody) {
        double total = 0;
        for (double[] note : melody) {
            total += note[1];
        }
        return total;
    }

    private static void addMelody(float[] mix, double[][] melody, double quarterSeconds, double ringSeconds) {
        double startQuarter = 0;
        for (double[] note : melody) {
            addBell(mix, toSample(startQuarter, quarterSeconds), note[0], ringSeconds, 1.0, 3.5);
            startQuarter += note[1];
        }
    }

    private static int toSample(double quarters, double quarterSeconds) {
        return (int) Math.round(quarters * quarterSeconds * SAMPLE_RATE);
    }

    // Ringing tails wrap around to the start so the clip loops without a click.
    private static void addBell(float[] mix, int start, double frequency, double ringSeconds,
                                double gain, double decay) {
        int length = (int) (ringSeconds * SAMPLE_RATE);
        int attack = (int) (0.005 * SAMPLE_RATE);
        for (int i = 0; i < length; i++) {
            double t = (double) i / SAMPLE_RATE;
            double attackGain = i < attack ? (double) i / attack : 1.0;
            double sample =
                    Math.sin(2 * Math.PI * frequency * t) * Math.exp(-t * decay)
                            + 0.35 * Math.sin(2 * Math.PI * frequency * 2 * t) * Math.exp(-t * 6.0)
                            + 0.12 * Math.sin(2 * Math.PI * frequency * 3 * t) * Math.exp(-t * 9.0)
                            + 0.08 * Math.sin(2 * Math.PI * frequency * 4.2 * t) * Math.exp(-t * 14.0);
            mix[(start + i) % mix.length] += (float) (gain * sample * attackGain);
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
