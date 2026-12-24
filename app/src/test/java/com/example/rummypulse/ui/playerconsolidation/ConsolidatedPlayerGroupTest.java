package com.example.rummypulse.ui.playerconsolidation;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class ConsolidatedPlayerGroupTest {

    private static GamePlayerEntry entry(String id, double base, double board, double fin) {
        return new GamePlayerEntry(id, "g-" + id, "Game", "Player", null, 0, base, board, fin);
    }

    @Test
    public void totalsSumEveryMemberIncludingNegatives() {
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup("grp", "Alice", Arrays.asList(
                entry("1", 100, 10, 110),
                entry("2", -40, -4, -44),
                entry("3", 0, 2.5, 2.5)));

        assertEquals(60, group.getTotalBaseGamePoints(), 1e-9);
        assertEquals(8.5, group.getTotalBoardPoints(), 1e-9);
        assertEquals(68.5, group.getTotalFinalGamePoints(), 1e-9);
    }

    @Test
    public void adjustedFinal_accumulatesSuccessiveDeltas() {
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup(
                "grp", "Alice", Collections.singletonList(entry("1", 50, 0, 50)));

        group.applyNetAdjustmentDelta(-20);
        group.applyNetAdjustmentDelta(5);

        assertEquals(-15, group.getNetAdjustment(), 1e-9);
        assertEquals(35, group.getAdjustedFinalGamePoints(), 1e-9);
    }

    @Test
    public void setNetAdjustment_replacesAccumulatedDeltas() {
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup(
                "grp", "Alice", Collections.singletonList(entry("1", 50, 0, 50)));
        group.applyNetAdjustmentDelta(30);

        group.setNetAdjustment(-10);

        assertEquals(40, group.getAdjustedFinalGamePoints(), 1e-9);
    }

    @Test
    public void membersAreCopiedSoCallerListChangesDoNotAffectTotals() {
        List<GamePlayerEntry> source = new ArrayList<>();
        source.add(entry("1", 10, 0, 10));
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup("grp", "Alice", source);

        source.add(entry("2", 999, 0, 999));

        assertEquals(1, group.getMembers().size());
        assertEquals(10, group.getTotalFinalGamePoints(), 1e-9);
    }

    @Test
    public void emptyGroup_hasZeroTotalsButStillCarriesAdjustment() {
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup(
                "grp", "Nobody", Collections.emptyList());
        group.setNetAdjustment(12);

        assertEquals(0, group.getTotalFinalGamePoints(), 0);
        assertEquals(12, group.getAdjustedFinalGamePoints(), 0);
    }
}
