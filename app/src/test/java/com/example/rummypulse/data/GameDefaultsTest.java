package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class GameDefaultsTest {

    private static GameDefaults resolve(GameDefaults raw) {
        return GameDefaults.resolvedFromFirestoreBean(raw);
    }

    @Test
    public void missingDocumentResolvesToFallbacks() {
        GameDefaults resolved = resolve(null);

        assertEquals(GameDefaults.FALLBACK_DEFAULT_GAME_POINT_FACTOR,
                resolved.getDefaultGamePointFactor(), 0.0);
        assertEquals(GameDefaults.FALLBACK_DEFAULT_BOARD_ADJUSTMENT_PERCENT,
                resolved.getDefaultBoardAdjustmentPercent(), 0.0);
        assertEquals(GameDefaults.FALLBACK_MID_GAME_INCREMENT,
                resolved.getDefaultMidGameNewPlayerScoreIncrement());
        assertEquals(Integer.valueOf(GameDataSchema.CURRENT_VERSION), resolved.getSchemaVersion());
    }

    @Test
    public void nonPositiveGamePointFactorFallsBack() {
        GameDefaults raw = new GameDefaults();
        raw.setDefaultGamePointFactor(0.0);
        assertEquals(GameDefaults.FALLBACK_DEFAULT_GAME_POINT_FACTOR,
                resolve(raw).getDefaultGamePointFactor(), 0.0);

        raw.setDefaultGamePointFactor(-0.3);
        assertEquals(GameDefaults.FALLBACK_DEFAULT_GAME_POINT_FACTOR,
                resolve(raw).getDefaultGamePointFactor(), 0.0);

        raw.setDefaultGamePointFactor(0.35);
        assertEquals(0.35, resolve(raw).getDefaultGamePointFactor(), 0.0);
    }

    @Test
    public void boardAdjustmentIsClampedToZeroToHundred() {
        GameDefaults raw = new GameDefaults();
        raw.setDefaultBoardAdjustmentPercent(-5.0);
        assertEquals(0.0, resolve(raw).getDefaultBoardAdjustmentPercent(), 0.0);

        raw.setDefaultBoardAdjustmentPercent(150.0);
        assertEquals(100.0, resolve(raw).getDefaultBoardAdjustmentPercent(), 0.0);

        raw.setDefaultBoardAdjustmentPercent(0.0);
        assertEquals(0.0, resolve(raw).getDefaultBoardAdjustmentPercent(), 0.0);

        raw.setDefaultBoardAdjustmentPercent(40.0);
        assertEquals(40.0, resolve(raw).getDefaultBoardAdjustmentPercent(), 0.0);

        raw.setDefaultBoardAdjustmentPercent(null);
        assertEquals(GameDefaults.FALLBACK_DEFAULT_BOARD_ADJUSTMENT_PERCENT,
                resolve(raw).getDefaultBoardAdjustmentPercent(), 0.0);
    }

    @Test
    public void negativeMidGameIncrementBecomesZero() {
        GameDefaults raw = new GameDefaults();
        raw.setDefaultMidGameNewPlayerScoreIncrement(-3L);
        assertEquals(0L, resolve(raw).getDefaultMidGameNewPlayerScoreIncrement());

        raw.setDefaultMidGameNewPlayerScoreIncrement(5L);
        assertEquals(5L, resolve(raw).getDefaultMidGameNewPlayerScoreIncrement());

        raw.setDefaultMidGameNewPlayerScoreIncrement(null);
        assertEquals(GameDefaults.FALLBACK_MID_GAME_INCREMENT,
                resolve(raw).getDefaultMidGameNewPlayerScoreIncrement());
    }

    @Test
    public void explicitlyDisabledSwitchesStayDisabled() {
        GameDefaults raw = new GameDefaults();
        raw.setShowLiveGamePoints(false);
        raw.setShowDashboardApprovalCounts(false);

        GameDefaults resolved = resolve(raw);

        assertFalse(resolved.isShowLiveGamePoints());
        assertFalse(resolved.isShowDashboardApprovalCounts());
    }

    @Test
    public void dashboardOverviewAndLeaderboardAreHiddenUntilEnabled() {
        assertFalse(resolve(null).isShowDashboardOverview());
        assertFalse(resolve(null).isShowDashboardLeaderboard());
        assertFalse(resolve(new GameDefaults()).isShowDashboardOverview());
        assertFalse(resolve(new GameDefaults()).isShowDashboardLeaderboard());

        GameDefaults raw = new GameDefaults();
        raw.setShowDashboardOverview(true);
        raw.setShowDashboardLeaderboard(true);
        GameDefaults resolved = resolve(raw);

        assertTrue(resolved.isShowDashboardOverview());
        assertTrue(resolved.isShowDashboardLeaderboard());
    }

    @Test
    public void auditFieldsAndStoredSchemaVersionAreKept() {
        GameDefaults raw = new GameDefaults();
        raw.setSchemaVersion(2);
        raw.setUpdatedByUserId("admin-1");
        raw.setUpdatedByUserName("Admin");

        GameDefaults resolved = resolve(raw);

        assertEquals(Integer.valueOf(2), resolved.getSchemaVersion());
        assertEquals("admin-1", resolved.getUpdatedByUserId());
        assertEquals("Admin", resolved.getUpdatedByUserName());
    }
}
