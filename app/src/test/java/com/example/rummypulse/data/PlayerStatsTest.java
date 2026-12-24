package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class PlayerStatsTest {

    @Test
    public void winRateIsZeroWithoutGames() {
        assertEquals(0, new PlayerStats.Bucket(0, 0, 0, 0, 0).winRatePercent());
        assertEquals(0, new PlayerStats.Bucket(-1, 3, 0, 0, 0).winRatePercent());
    }

    @Test
    public void winRateRoundsToNearestPercent() {
        assertEquals(33, new PlayerStats.Bucket(3, 1, 0, 0, 0).winRatePercent());
        assertEquals(67, new PlayerStats.Bucket(3, 2, 0, 0, 0).winRatePercent());
        assertEquals(50, new PlayerStats.Bucket(2, 1, 0, 0, 0).winRatePercent());
        assertEquals(100, new PlayerStats.Bucket(7, 7, 0, 0, 0).winRatePercent());
    }

    @Test
    public void missingBucketsReadAsEmpty() {
        PlayerStats stats = new PlayerStats();

        assertEquals(0, stats.allTimeOrEmpty().getGames());
        assertEquals(0, stats.monthOrEmpty("2026-01").getGames());
        assertEquals(0, stats.weekOrEmpty("2026-W01").getGames());
    }

    @Test
    public void periodLookupReturnsStoredBucketOrEmptyForOtherKeys() {
        PlayerStats.Bucket january = new PlayerStats.Bucket(4, 3, 12.5, 10.0, 2.5);
        Map<String, PlayerStats.Bucket> months = new HashMap<>();
        months.put("2026-01", january);
        months.put("2026-02", null);
        PlayerStats stats = new PlayerStats();
        stats.setMonths(months);
        stats.setWeeks(new HashMap<>());

        assertSame(january, stats.monthOrEmpty("2026-01"));
        assertNotNull(stats.monthOrEmpty("2026-02"));
        assertEquals(0, stats.monthOrEmpty("2026-02").getGames());
        assertEquals(0, stats.monthOrEmpty("2025-12").getGames());
        assertEquals(0, stats.monthOrEmpty(null).getGames());
        assertEquals(0, stats.weekOrEmpty("2026-W01").getGames());
    }

    @Test
    public void allTimeReturnsStoredBucket() {
        PlayerStats.Bucket allTime = new PlayerStats.Bucket(10, 6, 1, 2, 3);
        PlayerStats stats = new PlayerStats();
        stats.setAllTime(allTime);

        assertSame(allTime, stats.allTimeOrEmpty());
    }

    @Test
    public void firestoreMapCarriesEveryTotal() {
        Map<String, Object> map = new PlayerStats.Bucket(4, 3, 12.5, 10.0, 2.5).toFirestoreMap();

        assertEquals(5, map.size());
        assertEquals(4L, map.get("games"));
        assertEquals(3L, map.get("wins"));
        assertEquals(12.5, (Double) map.get("finalGamePoints"), 0.0);
        assertEquals(10.0, (Double) map.get("baseGamePoints"), 0.0);
        assertEquals(2.5, (Double) map.get("boardAdjustmentPoints"), 0.0);
    }
}
