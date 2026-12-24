package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Collections;

public class ApprovedGamesReportMonthTest {

    @Test
    public void conversionWithoutRowsYieldsEmptyReport() {
        ApprovedGamesReportMonth stored = new ApprovedGamesReportMonth();
        stored.setMonthYear("2026-11");

        MonthlyGamePointFactorReport report = stored.toMonthlyGamePointFactorReport();

        assertEquals("2026-11", report.getMonthYear());
        assertNotNull(report.getGamePointFactorReports());
        assertTrue(report.getGamePointFactorReports().isEmpty());
        assertEquals(0, report.getTotalGamesForMonth());
    }

    @Test
    public void conversionCarriesStoredRows() {
        ApprovedGamesReportMonth stored = new ApprovedGamesReportMonth(
                "2026-12",
                Collections.singletonList(new GamePointFactorReport(0.2, 6, 300.0, 24, null)),
                null);

        MonthlyGamePointFactorReport report = stored.toMonthlyGamePointFactorReport();

        assertEquals("2026-12", report.getMonthYear());
        assertEquals(6, report.getTotalGamesForMonth());
        assertEquals(300.0, report.getTotalBoardAdjustmentForMonth(), 0.0);
    }
}
