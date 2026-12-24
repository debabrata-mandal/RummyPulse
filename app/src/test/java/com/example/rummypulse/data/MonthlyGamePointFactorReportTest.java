package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Locale;

public class MonthlyGamePointFactorReportTest {

    private static MonthlyGamePointFactorReport month() {
        return new MonthlyGamePointFactorReport("2026-12", Arrays.asList(
                new GamePointFactorReport(0.15, 3, 120.4, 12, null),
                new GamePointFactorReport(0.25, 2, 80.3, 9, null)));
    }

    @Test
    public void monthlyTotalsSumEveryFactorRow() {
        MonthlyGamePointFactorReport report = month();

        assertEquals(5, report.getTotalGamesForMonth());
        assertEquals(200.7, report.getTotalBoardAdjustmentForMonth(), 1e-9);
        assertEquals(21, report.getTotalPlayersForMonth());
    }

    @Test
    public void monthlyTotalsAreZeroWithoutRows() {
        MonthlyGamePointFactorReport report = new MonthlyGamePointFactorReport();

        assertEquals(0, report.getTotalGamesForMonth());
        assertEquals(0.0, report.getTotalBoardAdjustmentForMonth(), 0.0);
        assertEquals(0, report.getTotalPlayersForMonth());
    }

    @Test
    public void formattedMonthlyAdjustmentRoundsTheSum() {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.US);
        try {
            assertEquals("201 GP", month().getFormattedMonthlyBoardAdjustment());
        } finally {
            Locale.setDefault(previous);
        }
    }
}
