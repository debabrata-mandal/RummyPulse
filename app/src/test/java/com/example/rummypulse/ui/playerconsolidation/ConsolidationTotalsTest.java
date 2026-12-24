package com.example.rummypulse.ui.playerconsolidation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class ConsolidationTotalsTest {

    private static GamePlayerEntry entry(String id, double base, double board, double fin) {
        return new GamePlayerEntry(id, "g-" + id, "Game", "Player", null, 0, base, board, fin);
    }

    private static ConsolidatedPlayerGroup group(String id, GamePlayerEntry... members) {
        return new ConsolidatedPlayerGroup(id, id, Arrays.asList(members));
    }

    @Test
    public void fromGroups_sumsNetAndBoardAcrossGroups() {
        ConsolidationTotals totals = ConsolidationTotals.fromGroups(Arrays.asList(
                group("a", entry("1", 100, 20, 120), entry("2", 30, 3, 33)),
                group("b", entry("3", -130, -23, -153))));

        assertEquals(0, totals.getTotalNet(), 1e-9);
        assertEquals(0, totals.getTotalBoardPoints(), 1e-9);
    }

    @Test
    public void fromGroups_grossWinningsCountsOnlyGroupsWithPositiveBase() {
        ConsolidationTotals totals = ConsolidationTotals.fromGroups(Arrays.asList(
                group("winner", entry("1", 80, 0, 80), entry("2", -20, 0, -20)),
                group("loser", entry("3", -60, 0, -60)),
                group("other", entry("4", 15, 0, 15))));

        assertEquals(75, totals.getTotalGrossWinnings(), 1e-9);
    }

    @Test
    public void fromGroups_balanceWithinRoundingToleranceIsZeroed() {
        ConsolidationTotals totals = ConsolidationTotals.fromGroups(Arrays.asList(
                group("a", entry("1", 10, 0, 10.4)),
                group("b", entry("2", -10, 0, -10), entry("3", 0, 0.5, 0.5))));

        assertEquals(1.4, totals.getTotalNet() + totals.getTotalBoardPoints(), 1e-9);
        assertEquals(0, totals.getNetPlayerBalance(), 0);
    }

    @Test
    public void fromGroups_balanceBeyondToleranceIsReported() {
        ConsolidationTotals totals = ConsolidationTotals.fromGroups(Arrays.asList(
                group("a", entry("1", 10, 0, 11.5)),
                group("b", entry("2", -10, 0, -10))));

        assertEquals(1.5, totals.getNetPlayerBalance(), 1e-9);
    }

    @Test
    public void fromGroups_nullOrEmptyGroupsGiveZeroTotals() {
        for (ConsolidationTotals totals : Arrays.asList(
                ConsolidationTotals.fromGroups(null),
                ConsolidationTotals.fromGroups(Collections.emptyList()))) {
            assertEquals(0, totals.getTotalNet(), 0);
            assertEquals(0, totals.getTotalBoardPoints(), 0);
            assertEquals(0, totals.getTotalGrossWinnings(), 0);
            assertEquals(0, totals.getNetPlayerBalance(), 0);
        }
    }

    @Test
    public void fromGroups_ignoresManualAdjustmentsSoTransfersDoNotChangeTotals() {
        ConsolidatedPlayerGroup a = group("a", entry("1", 50, 0, 50));
        ConsolidatedPlayerGroup b = group("b", entry("2", -50, 0, -50));
        a.applyNetAdjustmentDelta(-25);
        b.applyNetAdjustmentDelta(25);

        ConsolidationTotals totals = ConsolidationTotals.fromGroups(Arrays.asList(a, b));

        assertEquals(0, totals.getTotalNet(), 1e-9);
        assertEquals(50, totals.getTotalGrossWinnings(), 1e-9);
    }

    @Test
    public void twoArgConstructor_derivesBalanceWithoutGrossWinnings() {
        ConsolidationTotals totals = new ConsolidationTotals(12.5, -2.5);

        assertEquals(10, totals.getNetPlayerBalance(), 1e-9);
        assertEquals(0, totals.getTotalGrossWinnings(), 0);
    }
}
