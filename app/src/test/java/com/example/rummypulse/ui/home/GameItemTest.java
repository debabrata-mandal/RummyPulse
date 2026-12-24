package com.example.rummypulse.ui.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public class GameItemTest {

    private static GameItem createdAgo(long millisAgo) {
        String created = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())
                .format(new Date(System.currentTimeMillis() - millisAgo));
        return game(created);
    }

    private static GameItem game(String creationDateTime) {
        return new GameItem("123456", "1111", "40", "0.5",
                creationDateTime, "Active", "4", "10", "25.5");
    }

    @Test
    public void age_showsDaysAndRemainingHoursForOldGames() {
        GameItem item = createdAgo(TimeUnit.DAYS.toMillis(2)
                + TimeUnit.HOURS.toMillis(3) + TimeUnit.MINUTES.toMillis(30));

        assertEquals("2d 3h", item.getAge());
    }

    @Test
    public void age_showsHoursAndRemainingMinutesWithinADay() {
        GameItem item = createdAgo(TimeUnit.HOURS.toMillis(5)
                + TimeUnit.MINUTES.toMillis(7) + TimeUnit.SECONDS.toMillis(20));

        assertEquals("5h 7m", item.getAge());
    }

    @Test
    public void age_showsMinutesOnlyWithinAnHour() {
        assertEquals("42m", createdAgo(TimeUnit.MINUTES.toMillis(42) + 20_000).getAge());
    }

    @Test
    public void age_isJustNowUnderAMinuteOrForFutureTimestamps() {
        assertEquals("Just now", createdAgo(5_000).getAge());
        assertEquals("Just now", createdAgo(-TimeUnit.HOURS.toMillis(2)).getAge());
    }

    @Test
    public void age_isUnknownForMissingOrMalformedTimestamps() {
        assertEquals("Unknown", game(null).getAge());
        assertEquals("Unknown", game("").getAge());
        assertEquals("Unknown", game("17/03/2024 10:00").getAge());
    }

    @Test
    public void numericAccessors_parseStoredStrings() {
        GameItem item = game("2024-01-01 00:00:00");

        assertEquals(40, item.getTotalScoreAsInt());
        assertEquals(0.5, item.getGamePointFactorAsDouble(), 0);
        assertEquals(25.5, item.getBoardPointsAsDouble(), 0);
        assertEquals(4, item.getNumberOfPlayersAsInt());
    }

    @Test
    public void numericAccessors_fallBackToZeroForUnparseableText() {
        GameItem item = new GameItem("1", "1", "forty", "x", null, "Active", "4.5", "0", "");

        assertEquals(0, item.getTotalScoreAsInt());
        assertEquals(0.0, item.getGamePointFactorAsDouble(), 0);
        assertEquals(0.0, item.getBoardPointsAsDouble(), 0);
        assertEquals(0, item.getNumberOfPlayersAsInt());
    }

    @Test
    public void integerAccessors_fallBackToZeroForMissingValues() {
        GameItem item = new GameItem();

        assertEquals(0, item.getTotalScoreAsInt());
        assertEquals(0, item.getNumberOfPlayersAsInt());
    }

    @Test
    public void doubleAccessors_fallBackToZeroForMissingOrBlankValues() {
        GameItem item = new GameItem();

        assertEquals(0.0, item.getGamePointFactorAsDouble(), 0);
        assertEquals(0.0, item.getBoardPointsAsDouble(), 0);

        item.setGamePointFactor("  ");
        item.setBoardPoints("  ");

        assertEquals(0.0, item.getGamePointFactorAsDouble(), 0);
        assertEquals(0.0, item.getBoardPointsAsDouble(), 0);
    }

    @Test
    public void editor_fallsBackToCreatorWhenUnsetOrBlank() {
        GameItem item = new GameItem();
        item.setCreatorName("Creator");
        item.setCreatorUserId("creator-uid");

        assertEquals("Creator", item.getEditorName());
        assertEquals("creator-uid", item.getEditorUserId());

        item.setEditorName("   ");
        item.setEditorUserId(" ");
        assertEquals("Creator", item.getEditorName());
        assertEquals("creator-uid", item.getEditorUserId());

        item.setEditorName("Editor");
        item.setEditorUserId("editor-uid");
        assertEquals("Editor", item.getEditorName());
        assertEquals("editor-uid", item.getEditorUserId());
    }

    @Test
    public void editorPhoto_isCreatorPhotoOnlyWhileCreatorIsTheEditor() {
        GameItem item = new GameItem();
        item.setCreatorUserId("creator-uid");
        item.setCreatorPhotoUrl("https://photo/creator");

        assertEquals("https://photo/creator", item.getEditorPhotoUrl());

        item.setEditorUserId("creator-uid");
        assertEquals("https://photo/creator", item.getEditorPhotoUrl());

        item.setEditorUserId("someone-else");
        assertNull(item.getEditorPhotoUrl());
    }

    @Test
    public void editorPhoto_isNullWhenNoEditorOrCreatorIsKnown() {
        GameItem item = new GameItem();
        item.setCreatorPhotoUrl("https://photo/creator");

        assertNull(item.getEditorPhotoUrl());
    }

    @Test
    public void dashboardLabel_prefersTrimmedDisplayNameOverGameId() {
        GameItem item = game("2024-01-01 00:00:00");

        assertEquals("Game #123456", item.getDashboardPrimaryLabel());

        item.setGameDisplayName("   ");
        assertEquals("Game #123456", item.getDashboardPrimaryLabel());

        item.setGameDisplayName("  Friday Night  ");
        assertEquals("Friday Night", item.getDashboardPrimaryLabel());
    }

    @Test
    public void dashboardLabel_toleratesMissingGameId() {
        assertEquals("Game #", new GameItem().getDashboardPrimaryLabel());
    }

    @Test
    public void viewAccessStatus_matchesCaseInsensitively() {
        GameItem item = new GameItem();

        item.setMyViewAccessStatus("REQUESTED");
        assertTrue(item.isViewAccessPending());
        assertFalse(item.isViewAccessRejected());

        item.setMyViewAccessStatus("Rejected");
        assertFalse(item.isViewAccessPending());
        assertTrue(item.isViewAccessRejected());

        item.setMyViewAccessStatus(null);
        assertFalse(item.isViewAccessPending());
        assertFalse(item.isViewAccessRejected());
    }

    @Test
    public void viewRequestCounts_clampNegativesAndReportAnyNonZero() {
        GameItem item = new GameItem();
        item.setPendingViewRequestCount(-3);
        item.setApprovedViewRequestCount(-1);
        item.setRejectedViewRequestCount(-9);

        assertEquals(0, item.getPendingViewRequestCount());
        assertFalse(item.hasViewRequestCounts());

        item.setRejectedViewRequestCount(1);
        assertTrue(item.hasViewRequestCounts());
    }

    @Test
    public void lastEditedAt_clampsNegativeToNeverEdited() {
        GameItem item = new GameItem();
        item.setLastEditedAtMillis(-500L);

        assertEquals(0L, item.getLastEditedAtMillis());
    }

    @Test
    public void status_matchesExactCaseOnly() {
        GameItem item = new GameItem();

        item.setGameStatus("Completed");
        assertTrue(item.isCompleted());
        assertFalse(item.isActive());

        item.setGameStatus("active");
        assertFalse(item.isActive());
        assertFalse(item.isCompleted());
    }
}
