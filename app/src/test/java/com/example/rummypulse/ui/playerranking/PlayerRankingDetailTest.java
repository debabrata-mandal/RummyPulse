package com.example.rummypulse.ui.playerranking;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.example.rummypulse.data.PlayerStats;
import com.example.rummypulse.ui.dashboard.RankingSort;
import com.example.rummypulse.ui.dashboard.StatsPeriod;

import org.junit.Test;

import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;

public class PlayerRankingDetailTest {

    private static Map<RankingSort, Integer> ranks(int netRank, int winRateRank) {
        Map<RankingSort, Integer> ranks = new EnumMap<>(RankingSort.class);
        ranks.put(RankingSort.NET_TOTAL, netRank);
        ranks.put(RankingSort.WIN_RATE, winRateRank);
        return ranks;
    }

    private static PlayerRankingDetail.PeriodBreakdown breakdown(
            int totalPlayers, PlayerStats.Bucket bucket, int netRank) {
        return new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.ALL_TIME, totalPlayers, bucket, 400, 400, 50, ranks(netRank, 1));
    }

    @Test
    public void perGameMetricsDivideBucketTotalsByGames() {
        PlayerRankingDetail.PeriodBreakdown b = breakdown(
                10, new PlayerStats.Bucket(8, 3, 200, 160, 40), 4);

        assertEquals(5, b.getLosses());
        assertEquals(38, b.winRatePercent());
        assertEquals(25, b.netPerGame(), 1e-9);
        assertEquals(20, b.basePerGame(), 1e-9);
        assertEquals(5, b.boardPerGame(), 1e-9);
        assertEquals(25, b.boardShareOfBasePercent());
    }

    @Test
    public void noGames_zeroesAllRatiosInsteadOfDividingByZero() {
        PlayerRankingDetail.PeriodBreakdown b = breakdown(
                10, new PlayerStats.Bucket(0, 0, 0, 0, 0), 0);

        assertFalse(b.hasGames());
        assertEquals(0, b.winRatePercent());
        assertEquals(0, b.netPerGame(), 0);
        assertEquals(0, b.basePerGame(), 0);
        assertEquals(0, b.boardPerGame(), 0);
        assertEquals(0, b.getLosses());
    }

    @Test
    public void lossesNeverGoNegativeWhenWinsExceedGames() {
        PlayerRankingDetail.PeriodBreakdown b = breakdown(
                3, new PlayerStats.Bucket(2, 5, 10, 10, 0), 1);

        assertEquals(0, b.getLosses());
    }

    @Test
    public void boardShare_isZeroWhenBaseRoundsToNothingAndKeepsSignOtherwise() {
        assertEquals(0, breakdown(5, new PlayerStats.Bucket(2, 1, 50, 0.4, 50), 1)
                .boardShareOfBasePercent());
        assertEquals(-50, breakdown(5, new PlayerStats.Bucket(2, 1, 50, 100, -50), 1)
                .boardShareOfBasePercent());
    }

    @Test
    public void rankPositionMetricsDescribeWhereThePlayerSits() {
        PlayerRankingDetail.PeriodBreakdown b = breakdown(
                7, new PlayerStats.Bucket(4, 2, 100, 100, 0), 3);

        assertEquals(3, b.getRank());
        assertEquals(43, b.topPercentile());
        assertEquals(2, b.playersAhead());
        assertEquals(4, b.playersBehind());
    }

    @Test
    public void unrankedPlayer_hasNoPercentileOrNeighbours() {
        PlayerRankingDetail.PeriodBreakdown b = new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.THIS_WEEK, 7, null, 0, 0, 0, null);

        assertEquals(0, b.getRank());
        assertEquals(0, b.topPercentile());
        assertEquals(0, b.playersAhead());
        assertEquals(0, b.playersBehind());
        assertEquals(0, b.getBucket().getGames());
    }

    @Test
    public void topPercentile_isZeroWhenNobodyQualified() {
        assertEquals(0, breakdown(0, new PlayerStats.Bucket(1, 1, 5, 5, 0), 1).topPercentile());
    }

    @Test
    public void rankFor_usesRequestedOrderingAndDefaultsToNetTotal() {
        PlayerRankingDetail.PeriodBreakdown b = new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.ALL_TIME, 5, null, 0, 0, 0, ranks(4, 2));

        assertEquals(2, b.rankFor(RankingSort.WIN_RATE));
        assertEquals(4, b.rankFor(null));
        assertEquals(0, b.rankFor(RankingSort.GAMES));
    }

    @Test
    public void rankMapIsCopiedSoLaterCallerChangesDoNotLeakIn() {
        Map<RankingSort, Integer> source = ranks(2, 2);
        PlayerRankingDetail.PeriodBreakdown b = new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.ALL_TIME, 5, null, 0, 0, 0, source);

        source.put(RankingSort.NET_TOTAL, 5);

        assertEquals(2, b.getRank());
    }

    @Test
    public void leaderAndAverageGapsAreSignedRelativeToThePlayer() {
        PlayerRankingDetail.PeriodBreakdown b = new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.ALL_TIME, 5, new PlayerStats.Bucket(3, 1, -30, -30, 0),
                120, 120, 10, ranks(4, 4));

        assertEquals(150, b.gapToLeader(), 1e-9);
        assertEquals(-40, b.gapToAverage(), 1e-9);
    }

    @Test
    public void shareOfLeader_usesMagnitudeOfNetAgainstLargestMagnitude() {
        PlayerRankingDetail.PeriodBreakdown b = new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.ALL_TIME, 5, new PlayerStats.Bucket(3, 1, -60, -60, 0),
                240, 240, 0, ranks(4, 4));

        assertEquals(25, b.shareOfLeaderPercent());
        assertEquals(0.25f, b.shareOfLeaderFraction(), 1e-6f);
    }

    @Test
    public void shareOfLeaderFraction_hasMinimumVisibleSliver() {
        PlayerRankingDetail.PeriodBreakdown tiny = new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.ALL_TIME, 5, new PlayerStats.Bucket(3, 1, 1, 1, 0),
                1000, 1000, 0, ranks(4, 4));
        PlayerRankingDetail.PeriodBreakdown noSpread = new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.ALL_TIME, 5, new PlayerStats.Bucket(3, 1, 0, 0, 0),
                0.2, 0, 0, ranks(1, 1));

        assertEquals(0, tiny.shareOfLeaderPercent());
        assertEquals(0.04f, tiny.shareOfLeaderFraction(), 1e-6f);
        assertEquals(0, noSpread.shareOfLeaderPercent());
        assertEquals(0.04f, noSpread.shareOfLeaderFraction(), 1e-6f);
    }

    @Test
    public void breakdownFor_findsMatchingPeriodAndNullMeansActivePeriod() {
        PlayerRankingDetail.PeriodBreakdown month = new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.THIS_MONTH, 3, null, 0, 0, 0, null);
        PlayerRankingDetail.PeriodBreakdown allTime = new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.ALL_TIME, 3, null, 0, 0, 0, null);
        PlayerRankingDetail detail = new PlayerRankingDetail(
                null, StatsPeriod.ALL_TIME, Arrays.asList(month, allTime), true);

        assertSame(month, detail.breakdownFor(StatsPeriod.THIS_MONTH));
        assertSame(allTime, detail.breakdownFor(null));
        assertSame(allTime, detail.activeBreakdown());
        assertNull(detail.breakdownFor(StatsPeriod.THIS_WEEK));
    }

    @Test
    public void missingActivePeriodDefaultsToThisMonth() {
        PlayerRankingDetail.PeriodBreakdown month = new PlayerRankingDetail.PeriodBreakdown(
                StatsPeriod.THIS_MONTH, 3, null, 0, 0, 0, null);
        PlayerRankingDetail detail = new PlayerRankingDetail(
                null, null, Arrays.asList(month), false);

        assertSame(month, detail.activeBreakdown());
    }

    @Test
    public void nullPeriodList_meansNoBreakdownsRatherThanCrash() {
        PlayerRankingDetail detail = new PlayerRankingDetail(null, StatsPeriod.ALL_TIME, null, false);

        assertTrue(detail.getPeriods().isEmpty());
        assertNull(detail.activeBreakdown());
    }
}
