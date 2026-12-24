package com.example.rummypulse.ui.dashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;

import com.example.rummypulse.data.PlayerStats;
import com.example.rummypulse.data.PlayerStatsKeys;

import org.junit.Test;

import java.util.HashMap;
import java.util.Map;

public class StatsPeriodTest {

    private final PlayerStats.Bucket allTime = new PlayerStats.Bucket(20, 9, 900, 800, 100);
    private final PlayerStats.Bucket thisMonth = new PlayerStats.Bucket(5, 3, 300, 280, 20);
    private final PlayerStats.Bucket lastMonth = new PlayerStats.Bucket(6, 1, -120, -100, -20);
    private final PlayerStats.Bucket thisWeek = new PlayerStats.Bucket(2, 2, 75, 70, 5);

    private PlayerStats populatedStats() {
        PlayerStats stats = new PlayerStats();
        stats.setUserId("uid-1");
        stats.setAllTime(allTime);

        Map<String, PlayerStats.Bucket> months = new HashMap<>();
        months.put(PlayerStatsKeys.currentMonthKey(), thisMonth);
        months.put(PlayerStatsKeys.previousMonthKey(), lastMonth);
        months.put("1999-01", new PlayerStats.Bucket(99, 99, 9999, 0, 0));
        stats.setMonths(months);

        Map<String, PlayerStats.Bucket> weeks = new HashMap<>();
        weeks.put(PlayerStatsKeys.currentWeekKey(), thisWeek);
        weeks.put("1999-W01", new PlayerStats.Bucket(99, 99, 9999, 0, 0));
        stats.setWeeks(weeks);
        return stats;
    }

    @Test
    public void eachPeriodResolvesItsOwnBucket() {
        PlayerStats stats = populatedStats();

        assertSame(allTime, StatsPeriod.ALL_TIME.bucketOf(stats));
        assertSame(thisMonth, StatsPeriod.THIS_MONTH.bucketOf(stats));
        assertSame(lastMonth, StatsPeriod.LAST_MONTH.bucketOf(stats));
        assertSame(thisWeek, StatsPeriod.THIS_WEEK.bucketOf(stats));
    }

    @Test
    public void nullStats_yieldsEmptyBucketForEveryPeriod() {
        for (StatsPeriod period : StatsPeriod.values()) {
            PlayerStats.Bucket bucket = period.bucketOf(null);
            assertNotNull(period.name(), bucket);
            assertEquals(period.name(), 0, bucket.getGames());
            assertEquals(period.name(), 0, bucket.getFinalGamePoints(), 0);
        }
    }

    @Test
    public void statsWithoutPeriodMaps_yieldEmptyBucketsRatherThanNull() {
        PlayerStats stats = new PlayerStats();
        stats.setUserId("uid-1");

        for (StatsPeriod period : StatsPeriod.values()) {
            PlayerStats.Bucket bucket = period.bucketOf(stats);
            assertNotNull(period.name(), bucket);
            assertEquals(period.name(), 0, bucket.getGames());
        }
    }

    @Test
    public void periodMissingFromMaps_isEmptyEvenWhenOtherPeriodsHaveData() {
        PlayerStats stats = new PlayerStats();
        stats.setAllTime(allTime);
        Map<String, PlayerStats.Bucket> months = new HashMap<>();
        months.put(PlayerStatsKeys.previousMonthKey(), lastMonth);
        stats.setMonths(months);

        assertEquals(0, StatsPeriod.THIS_MONTH.bucketOf(stats).getGames());
        assertEquals(0, StatsPeriod.THIS_WEEK.bucketOf(stats).getGames());
        assertSame(lastMonth, StatsPeriod.LAST_MONTH.bucketOf(stats));
    }
}
