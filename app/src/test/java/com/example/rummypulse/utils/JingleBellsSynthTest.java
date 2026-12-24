package com.example.rummypulse.utils;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class JingleBellsSynthTest {

    @Test
    public void renderIsDeterministicSoEveryPlaybackSoundsTheSame() {
        assertArrayEquals(JingleBellsSynth.render(), JingleBellsSynth.render());
    }

    @Test
    public void clipEndsInSilentRestBeforeTheChorusRepeats() {
        short[] pcm = JingleBellsSynth.render();
        int restSamples = (int) (0.3 * JingleBellsSynth.SAMPLE_RATE);

        int loudestInRest = 0;
        for (int i = pcm.length - restSamples; i < pcm.length; i++) {
            loudestInRest = Math.max(loudestInRest, Math.abs(pcm[i]));
        }
        assertTrue("rest should be near silent, peak was " + loudestInRest,
                loudestInRest < Short.MAX_VALUE / 100);
    }

    @Test
    public void loopSeamHasNoAudibleClick() {
        short[] pcm = JingleBellsSynth.render();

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
