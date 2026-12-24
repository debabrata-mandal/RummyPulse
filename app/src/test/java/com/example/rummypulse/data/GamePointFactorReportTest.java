package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Locale;

public class GamePointFactorReportTest {

    @Test
    public void averagesDivideTotalsByGames() {
        GamePointFactorReport report = new GamePointFactorReport(0.25, 4, 250.0, 18, null);

        assertEquals(62.5, report.getAverageBoardPointsPerGame(), 1e-9);
        assertEquals(4.5, report.getAveragePlayersPerGame(), 1e-9);
    }

    @Test
    public void averagesAreZeroWithoutGames() {
        GamePointFactorReport report = new GamePointFactorReport(0.25, 0, 99.0, 5, null);

        assertEquals(0.0, report.getAverageBoardPointsPerGame(), 0.0);
        assertEquals(0.0, report.getAveragePlayersPerGame(), 0.0);
    }

    @Test
    public void formattedValuesRoundForDisplay() {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.US);
        try {
            GamePointFactorReport report =             new GamePointFactorReport(0.2, 2, 1234.6, 8, null);

                        assertEquals("0.20×", report.getFormattedGamePointFactor());
            assertEquals("1235 GP", report.getFormattedBoardPoints());
        } finally {
            Locale.setDefault(previous);
        }
    }
}
