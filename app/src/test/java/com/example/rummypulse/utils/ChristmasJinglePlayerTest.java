package com.example.rummypulse.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Calendar;

public class ChristmasJinglePlayerTest {

    @Test
    public void seasonCoversDecemberThroughEpiphany() {
        assertFalse(ChristmasJinglePlayer.isChristmasSeason(Calendar.NOVEMBER, 30));
        assertTrue(ChristmasJinglePlayer.isChristmasSeason(Calendar.DECEMBER, 1));
        assertTrue(ChristmasJinglePlayer.isChristmasSeason(Calendar.DECEMBER, 25));
        assertTrue(ChristmasJinglePlayer.isChristmasSeason(Calendar.JANUARY, 6));
        assertFalse(ChristmasJinglePlayer.isChristmasSeason(Calendar.JANUARY, 7));
    }

    @Test
    public void synthRendersAudibleChorusClip() {
        short[] pcm = BellMelodySynth.jingleBells();

        int peak = 0;
        for (short sample : pcm) {
            peak = Math.max(peak, Math.abs(sample));
        }
        double seconds = (double) pcm.length / BellMelodySynth.SAMPLE_RATE;
        assertTrue("chorus should be a short clip, was " + seconds + "s", seconds > 10 && seconds < 20);
        assertEquals("output should leave headroom below full scale", 0.8, (double) peak / Short.MAX_VALUE, 0.01);
    }
}
