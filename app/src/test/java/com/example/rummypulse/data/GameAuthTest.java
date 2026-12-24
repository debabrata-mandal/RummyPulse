package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GameAuthTest {

    @Test
    public void pinGenerationDefaultsToOneWhenMissingOrNotPositive() {
        GameAuth auth = new GameAuth();
        assertEquals(1L, auth.getPinGenerationOrDefault());

        auth.setPinGeneration(0L);
        assertEquals(1L, auth.getPinGenerationOrDefault());

        auth.setPinGeneration(-4L);
        assertEquals(1L, auth.getPinGenerationOrDefault());
    }

    @Test
    public void pinGenerationUsesStoredPositiveValue() {
        GameAuth auth = new GameAuth();
        auth.setPinGeneration(7L);

        assertEquals(7L, auth.getPinGenerationOrDefault());
    }

    @Test
    public void dashboardSummaryRequiresFactorPlayerCountAndAdjustment() {
        GameAuth auth = new GameAuth();
        auth.setDashboardGamePointFactor(0.25);
        auth.setDashboardNumPlayers(4);
        assertFalse(auth.hasDashboardSummary());

        auth.setDashboardBoardAdjustmentPercent(25.0);
        assertTrue(auth.hasDashboardSummary());

        auth.setDashboardNumPlayers(null);
        assertFalse(auth.hasDashboardSummary());
    }

    @Test
    public void dashboardSummaryDoesNotNeedStatus() {
        GameAuth auth = new GameAuth();
        auth.setDashboardGamePointFactor(0.0);
        auth.setDashboardNumPlayers(0);
        auth.setDashboardBoardAdjustmentPercent(0.0);

        assertTrue(auth.hasDashboardSummary());
    }

    @Test
    public void blankEditorIdsFallThroughToNextCandidate() {
        GameAuth auth = new GameAuth();
        auth.setCreatorUserId("creator-id");
        auth.setActiveEditorUserId("   ");
        auth.setLastEditorUserId("last-id");
        assertEquals("last-id", auth.getDisplayEditorUserId());

        auth.setLastEditorUserId("");
        assertEquals("creator-id", auth.getDisplayEditorUserId());
    }
}
