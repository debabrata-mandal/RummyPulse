package com.example.rummypulse.utils;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BellMelodySynthTest {

    @Test
    public void renderIsDeterministicSoEveryPlaybackSoundsTheSame() {
        assertArrayEquals(BellMelodySynth.jingleBells(), BellMelodySynth.jingleBells());
        assertArrayEquals(BellMelodySynth.auldLangSyne(), BellMelodySynth.auldLangSyne());
    }

    @Test
    public void jingleBellsEndsInSilentRestBeforeTheChorusRepeats() {
        short[] pcm = BellMelodySynth.jingleBells();
        int restSamples = (int) (0.3 * BellMelodySynth.SAMPLE_RATE);

        int loudestInRest = 0;
        for (int i = pcm.length - restSamples; i < pcm.length; i++) {
            loudestInRest = Math.max(loudestInRest, Math.abs(pcm[i]));
        }
        assertTrue("rest should be near silent, peak was " + loudestInRest,
                loudestInRest < Short.MAX_VALUE / 100);
    }

    @Test
    public void loopSeamHasNoAudibleClick() {
        assertSeamless(BellMelodySynth.jingleBells());
        assertSeamless(BellMelodySynth.auldLangSyne());
    }

    @Test
    public void auldLangSyneIsASlowAudibleLoop() {
        short[] pcm = BellMelodySynth.auldLangSyne();

        int peak = 0;
        for (short sample : pcm) {
            peak = Math.max(peak, Math.abs(sample));
        }
        // 64 quarter notes at 0.42 s each.
        assertEquals(64 * 0.42, (double) pcm.length / BellMelodySynth.SAMPLE_RATE, 0.01);
        assertEquals("output should leave headroom below full scale", 0.8, (double) peak / Short.MAX_VALUE, 0.01);
    }

    private static void assertSeamless(short[] pcm) {
        int largestStepInsideClip = 0;
        for (int i = 1; i < pcm.length; i++) {
            largestStepInsideClip = Math.max(largestStepInsideClip, Math.abs(pcm[i] - pcm[i - 1]));
        }
        int seamStep = Math.abs(pcm[0] - pcm[pcm.length - 1]);

        assertTrue("seam step " + seamStep + " should be small next to " + largestStepInsideClip,
                seamStep * 10 < largestStepInsideClip);
        assertTrue("seam step " + seamStep + " should stay below 2% of full scale",
                seamStep < Short.MAX_VALUE / 50);
    }
}
