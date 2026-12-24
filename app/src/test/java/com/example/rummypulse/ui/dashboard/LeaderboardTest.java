package com.example.rummypulse.ui.dashboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import com.example.rummypulse.data.PlayerStats;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class LeaderboardTest {

    private static final Map<String, String> DISPLAY_NAMES = new HashMap<>();

    private static PlayerStats player(String userId, String name, long games, double net) {
        PlayerStats stats = new PlayerStats();
        stats.setUserId(userId);
        DISPLAY_NAMES.put(userId, name);
        stats.setAllTime(new PlayerStats.Bucket(games, 0, net, 0, 0));
        return stats;
    }

    private static Leaderboard leaderboard(List<PlayerStats> stats, StatsPeriod period, String currentUserId) {
        return Leaderboard.from(stats, period, currentUserId, DISPLAY_NAMES);
    }

    private static List<LeaderboardEntry> rankAll(List<PlayerStats> stats, StatsPeriod period, String currentUserId) {
        return Leaderboard.rankAll(stats, period, currentUserId, RankingSort.NET_TOTAL, DISPLAY_NAMES);
    }

    private static List<LeaderboardEntry> rankAll(List<PlayerStats> stats, StatsPeriod period, String currentUserId, RankingSort sort) {
        return Leaderboard.rankAll(stats, period, currentUserId, sort, DISPLAY_NAMES);
    }

    private static List<String> namesOf(List<LeaderboardEntry> entries) {
        List<String> names = new ArrayList<>();
        for (LeaderboardEntry entry : entries) {
            names.add(entry.getDisplayName());
        }
        return names;
    }

    @Test
    public void ranksTopAndBottomByFinalGamePoints() {
        List<PlayerStats> stats = Arrays.asList(
                player("a", "Alice", 5, 300),
                player("b", "Bob", 5, -200),
                player("c", "Cara", 5, 900),
                player("d", "Dan", 5, 50),
                player("e", "Eve", 5, -750),
                player("f", "Finn", 5, 120),
                player("g", "Gus", 5, -40));

        Leaderboard board = leaderboard(stats, StatsPeriod.ALL_TIME, "d");

        assertEquals(Arrays.asList("Cara", "Alice"), namesOf(board.getTop()));
        assertEquals(Arrays.asList("Bob", "Eve"), namesOf(board.getBottom()));
        assertEquals(7, board.getRankedPlayers());
    }

    @Test
    public void ranksAreAbsolutePositionsNotSlicePositions() {
        List<PlayerStats> stats = Arrays.asList(
                player("a", "Alice", 1, 500),
                player("b", "Bob", 1, 400),
                player("c", "Cara", 1, 300),
                player("d", "Dan", 1, 200),
                player("e", "Eve", 1, 100),
                player("f", "Finn", 1, 0));

        Leaderboard board = leaderboard(stats, StatsPeriod.ALL_TIME, null);

        assertEquals(1, board.getTop().get(0).getRank());
        assertEquals(2, board.getTop().get(1).getRank());
        assertEquals(5, board.getBottom().get(0).getRank());
        assertEquals(6, board.getBottom().get(1).getRank());
    }

    @Test
    public void excludesPlayersWithNoGamesInPeriod() {
        List<PlayerStats> stats = Arrays.asList(
                player("a", "Alice", 3, 100),
                player("b", "Bob", 0, 0));

        Leaderboard board = leaderboard(stats, StatsPeriod.ALL_TIME, null);

        assertEquals(Collections.singletonList("Alice"), namesOf(board.getTop()));
        assertEquals(1, board.getRankedPlayers());
    }

    @Test
    public void slicesNeverShareAPlayer() {
        // Three qualifiers: the top takes two, so only one remains for the bottom.
        List<PlayerStats> stats = Arrays.asList(
                player("a", "Alice", 1, 500),
                player("b", "Bob", 1, 400),
                player("c", "Cara", 1, 300));

        Leaderboard board = leaderboard(stats, StatsPeriod.ALL_TIME, null);

        assertEquals(2, board.getTop().size());
        assertEquals(1, board.getBottom().size());
        for (LeaderboardEntry top : board.getTop()) {
            for (LeaderboardEntry bottom : board.getBottom()) {
                assertFalse(top.getUserId().equals(bottom.getUserId()));
            }
        }
    }

    @Test
    public void bottomIsEmptyWhenTopCoversEveryone() {
        List<PlayerStats> stats = Arrays.asList(
                player("a", "Alice", 1, 300),
                player("b", "Bob", 1, 200));

        Leaderboard board = leaderboard(stats, StatsPeriod.ALL_TIME, null);

        assertEquals(2, board.getTop().size());
        assertTrue(board.getBottom().isEmpty());
    }

    @Test
    public void flagsTheSignedInUser() {
        List<PlayerStats> stats = Arrays.asList(
                player("a", "Alice", 1, 300),
                player("b", "Bob", 1, 200));

        Leaderboard board = leaderboard(stats, StatsPeriod.ALL_TIME, "b");

        assertFalse(board.getTop().get(0).isCurrentUser());
        assertTrue(board.getTop().get(1).isCurrentUser());
    }

    @Test
    public void tiesBreakByNameSoOrderIsStable() {
        List<PlayerStats> stats = Arrays.asList(
                player("b", "Bob", 1, 100),
                player("a", "Alice", 1, 100));

        Leaderboard board = leaderboard(stats, StatsPeriod.ALL_TIME, null);

        assertEquals(Arrays.asList("Alice", "Bob"), namesOf(board.getTop()));
    }

    @Test
    public void emptyInputsProduceAnEmptyBoard() {
        assertTrue(leaderboard(null, StatsPeriod.ALL_TIME, null).isEmpty());
        assertTrue(leaderboard(new ArrayList<>(), StatsPeriod.ALL_TIME, null).isEmpty());
        assertTrue(leaderboard(
                Collections.singletonList(player("a", "Alice", 1, 10)), null, null).isEmpty());
    }

    @Test
    public void periodWithNoDataRanksNobody() {
        // Stats carry an all-time bucket only, so a weekly view has nothing to rank.
        List<PlayerStats> stats = Collections.singletonList(player("a", "Alice", 4, 250));

        assertTrue(leaderboard(stats, StatsPeriod.THIS_WEEK, null).isEmpty());
    }

    @Test
    public void rankAllKeepsTheMiddleThatTheDonutDiscards() {
        List<PlayerStats> stats = Arrays.asList(
                player("a", "Alice", 5, 300),
                player("b", "Bob", 5, -200),
                player("c", "Cara", 5, 900),
                player("d", "Dan", 5, 50),
                player("e", "Eve", 5, -750));

        List<LeaderboardEntry> ranked = rankAll(stats, StatsPeriod.ALL_TIME, null);

        assertEquals(Arrays.asList("Cara", "Alice", "Dan", "Bob", "Eve"), namesOf(ranked));
        for (int i = 0; i < ranked.size(); i++) {
            assertEquals(i + 1, ranked.get(i).getRank());
        }
    }

    @Test
    public void rankAllExcludesPlayersWithNoGamesInPeriod() {
        List<PlayerStats> stats = Arrays.asList(
                player("a", "Alice", 3, 100),
                player("b", "Bob", 0, 0));

        assertEquals(Collections.singletonList("Alice"),
                namesOf(rankAll(stats, StatsPeriod.ALL_TIME, null)));
    }

    @Test
    public void rankAllTiesBreakByName() {
        List<PlayerStats> stats = Arrays.asList(
                player("b", "Bob", 1, 100),
                player("a", "Alice", 1, 100));

        assertEquals(Arrays.asList("Alice", "Bob"),
                namesOf(rankAll(stats, StatsPeriod.ALL_TIME, null)));
    }

    @Test
    public void rankAllFlagsTheSignedInUser() {
        List<PlayerStats> stats = Arrays.asList(
                player("a", "Alice", 1, 300),
                player("b", "Bob", 1, 200));

        List<LeaderboardEntry> ranked = rankAll(stats, StatsPeriod.ALL_TIME, "b");

        assertFalse(ranked.get(0).isCurrentUser());
        assertTrue(ranked.get(1).isCurrentUser());
    }

    @Test
    public void rankAllReturnsEmptyRatherThanNull() {
        assertTrue(rankAll(null, StatsPeriod.ALL_TIME, null).isEmpty());
        assertTrue(rankAll(new ArrayList<>(), StatsPeriod.ALL_TIME, null).isEmpty());
        assertTrue(rankAll(
                Collections.singletonList(player("a", "Alice", 1, 10)), null, null).isEmpty());
    }

    /**
     * Alice grinds a long profitable run, Bob has a short sharp one, Cara sits between them, so
     * each ordering below has to produce a different table.
     */
    private static List<PlayerStats> mixedRecords() {
        return Arrays.asList(
                scored("a", "Alice", 10, 8, 1000),
                scored("b", "Bob", 2, 1, 400),
                scored("c", "Cara", 5, 2, 600));
    }

    private static PlayerStats scored(
            String userId, String name, long games, long wins, double net) {
        PlayerStats stats = new PlayerStats();
        stats.setUserId(userId);
        DISPLAY_NAMES.put(userId, name);
        stats.setAllTime(new PlayerStats.Bucket(games, wins, net, 0, 0));
        return stats;
    }

    @Test
    public void sortByNetTotalFavoursTheBiggestPile() {
        assertEquals(
                Arrays.asList("Alice", "Cara", "Bob"),
                namesOf(rankAll(
                        mixedRecords(), StatsPeriod.ALL_TIME, null, RankingSort.NET_TOTAL)));
    }

    @Test
    public void sortByNetPerGameFavoursTheShortStrongRun() {
        assertEquals(
                Arrays.asList("Bob", "Cara", "Alice"),
                namesOf(rankAll(
                        mixedRecords(), StatsPeriod.ALL_TIME, null, RankingSort.NET_PER_GAME)));
    }

    @Test
    public void sortByWinRateIsIndependentOfAmounts() {
        assertEquals(
                Arrays.asList("Alice", "Bob", "Cara"),
                namesOf(rankAll(
                        mixedRecords(), StatsPeriod.ALL_TIME, null, RankingSort.WIN_RATE)));
    }

    @Test
    public void sortByGamesFavoursTheMostActive() {
        assertEquals(
                Arrays.asList("Alice", "Cara", "Bob"),
                namesOf(rankAll(
                        mixedRecords(), StatsPeriod.ALL_TIME, null, RankingSort.GAMES)));
    }

    @Test
    public void rankNumbersDescribeTheChosenOrdering() {
        List<LeaderboardEntry> ranked = rankAll(
                mixedRecords(), StatsPeriod.ALL_TIME, null, RankingSort.NET_PER_GAME);

        assertEquals("Bob", ranked.get(0).getDisplayName());
        for (int i = 0; i < ranked.size(); i++) {
            assertEquals(i + 1, ranked.get(i).getRank());
        }
    }

    @Test
    public void defaultAndNullSortBothRankByNetTotal() {
        List<String> expected = Arrays.asList("Alice", "Cara", "Bob");

        assertEquals(expected,
                namesOf(rankAll(mixedRecords(), StatsPeriod.ALL_TIME, null)));
        assertEquals(expected,
                namesOf(rankAll(mixedRecords(), StatsPeriod.ALL_TIME, null, null)));
    }

    @Test
    public void winRateTiesBreakOnGamesPlayed() {
        // Both won half their games; the longer sample is the stronger claim.
        List<PlayerStats> stats = Arrays.asList(
                scored("a", "Alice", 2, 1, 500),
                scored("b", "Bob", 8, 4, 100));

        assertEquals(
                Arrays.asList("Bob", "Alice"),
                namesOf(rankAll(
                        stats, StatsPeriod.ALL_TIME, null, RankingSort.WIN_RATE)));
    }

    @Test
    public void withShortDisplayNames_prefersAccountDirectoryName() {
        Leaderboard board = leaderboard(
                Collections.singletonList(scored("uid-1", "Bob", 3, 2, 500)),
                StatsPeriod.ALL_TIME,
                null);
        Map<String, String> accountNames = new HashMap<>();
        accountNames.put("uid-1", "Bob Smith");

        Leaderboard shortBoard = Leaderboard.withShortDisplayNames(board, accountNames);

        assertEquals("Bob S", shortBoard.getTop().get(0).getDisplayName());
    }

    @Test
    public void withShortDisplayNames_shortensStoredNameAndKeepsRankAndFlags() {
        Leaderboard board = leaderboard(
                Arrays.asList(
                        scored("u1", "Alice Marie Jones", 4, 3, 900),
                        scored("u2", "Bob Smith", 4, 1, 100),
                        scored("u3", "Cara", 4, 0, -50)),
                StatsPeriod.ALL_TIME,
                "u3");

        Leaderboard shortBoard = Leaderboard.withShortDisplayNames(board, null);

        assertEquals(Arrays.asList("Alice J", "Bob S"), namesOf(shortBoard.getTop()));
        LeaderboardEntry cara = shortBoard.getBottom().get(0);
        assertEquals("Cara", cara.getDisplayName());
        assertEquals(3, cara.getRank());
        assertTrue(cara.isCurrentUser());
        assertEquals(-50, cara.getFinalGamePoints(), 0);
        assertEquals(3, shortBoard.getRankedPlayers());
    }

    @Test
    public void withShortDisplayNames_nullOrEmptyBoardsNeverReturnNull() {
        Leaderboard empty = Leaderboard.empty();

        assertTrue(Leaderboard.withShortDisplayNames(null, new HashMap<>()).isEmpty());
        assertSame(empty, Leaderboard.withShortDisplayNames(empty, null));
    }

    @Test
    public void rankAll_unnamedPlayersFallBackToPlayerLabel() {
        PlayerStats stats = new PlayerStats();
        stats.setUserId("no-name-uid");
        stats.setAllTime(new PlayerStats.Bucket(2, 1, 40, 0, 0));

        List<LeaderboardEntry> ranked = rankAll(
                Collections.singletonList(stats), StatsPeriod.ALL_TIME, null);

        assertEquals("Player", ranked.get(0).getDisplayName());
    }

    @Test
    public void rankAll_skipsNullStatsAndStatsWithoutUserId() {
        PlayerStats anonymous = new PlayerStats();
        anonymous.setAllTime(new PlayerStats.Bucket(3, 3, 500, 0, 0));

        List<LeaderboardEntry> ranked = rankAll(
                Arrays.asList(null, anonymous, player("a", "Alice", 1, 10)),
                StatsPeriod.ALL_TIME,
                null);

        assertEquals(Collections.singletonList("Alice"), namesOf(ranked));
    }

    @Test
    public void netTiesBreakOnGamesPlayedBeforeName() {
        List<PlayerStats> stats = Arrays.asList(
                player("a", "Alice", 2, 100),
                player("z", "Zed", 9, 100));

        assertEquals(Arrays.asList("Zed", "Alice"),
                namesOf(rankAll(stats, StatsPeriod.ALL_TIME, null)));
    }

    @Test
    public void amountFormatter_roundsToWholeGamePointsHalfUp() {
        assertEquals("+1 GP", LeaderboardAmountFormatter.formatSigned(0.5));
        assertEquals("0 GP", LeaderboardAmountFormatter.formatSigned(0.49));
        assertEquals("0 GP", LeaderboardAmountFormatter.formatSigned(-0.5));
        assertEquals("-1 GP", LeaderboardAmountFormatter.formatSigned(-0.51));
        assertEquals("-1,000 GP", LeaderboardAmountFormatter.formatSigned(-999.6));
    }

    @Test
    public void amountFormatter_usesNonMonetaryGamePoints() {
        assertEquals("+1,240 GP", LeaderboardAmountFormatter.formatSigned(1240));
        assertEquals("-75 GP", LeaderboardAmountFormatter.formatSigned(-75));
        assertEquals("0 GP", LeaderboardAmountFormatter.formatSigned(0));
    }
}
