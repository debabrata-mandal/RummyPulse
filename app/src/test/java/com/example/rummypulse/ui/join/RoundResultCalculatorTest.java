package com.example.rummypulse.ui.join;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.example.rummypulse.data.GameData;
import com.example.rummypulse.data.GamePointsCalculator;
import com.example.rummypulse.data.Player;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class RoundResultCalculatorTest {
    private static final double DELTA = 0.0001;

    @Test
    public void calculate_returnsRoundScoreRankAndGamePointsForLinkedPlayer() {
        GameData game = game(
                player("a", 10, 30),
                player("me", 20, 5),
                player("c", 15, 50));

        RoundResultCalculator.RoundResult result = RoundResultCalculator.calculate(game, 2, "me");

        assertNotNull(result);
        assertEquals("me", result.getPlayer().getUserId());
        assertEquals(2, result.getRound1Based());
        assertEquals(5, result.getRoundScore());
        assertEquals(PlayerRoundStatisticsCalculator.RoundOutcome.REGULAR, result.getOutcome());
        assertEquals(1, result.getRank());
        assertEquals(3, result.getPreviousRank());
        assertEquals(3, result.getPlayerCount());
        double expectedNow = gamePoints(game, Arrays.asList(40, 25, 65), 1);
        double expectedBefore = gamePoints(game, Arrays.asList(10, 20, 15), 1);
        assertEquals(expectedNow, result.getGamePoints(), DELTA);
        assertEquals(expectedNow - expectedBefore, result.getGamePointsChange(), DELTA);
    }

    @Test
    public void calculate_tiedTotalsKeepGameOrder() {
        GameData game = game(player("a", 20), player("me", 20), player("c", 20));

        RoundResultCalculator.RoundResult result = RoundResultCalculator.calculate(game, 1, "me");

        assertNotNull(result);
        assertEquals(2, result.getRank());
    }

    @Test
    public void calculate_firstRoundHasNoMovementAndFullGamePointsChange() {
        GameData game = game(player("me", 10), player("b", 30));

        RoundResultCalculator.RoundResult result = RoundResultCalculator.calculate(game, 1, "me");

        assertNotNull(result);
        assertEquals(result.getRank(), result.getPreviousRank());
        assertEquals(result.getGamePoints(), result.getGamePointsChange(), DELTA);
    }

    @Test
    public void calculate_ignoresLaterRoundsAlreadyPresent() {
        GameData game = game(player("me", 10, 80), player("b", 30, 0));

        RoundResultCalculator.RoundResult result = RoundResultCalculator.calculate(game, 1, "me");

        assertNotNull(result);
        assertEquals(10, result.getRoundScore());
        assertEquals(1, result.getRank());
    }

    @Test
    public void calculate_returnsNullWhenUserIsNotPlayingOrScoreMissing() {
        GameData game = game(player("a", 10, -1), player("me", 20, -1));

        assertNull(RoundResultCalculator.calculate(game, 1, "stranger"));
        assertNull(RoundResultCalculator.calculate(game, 1, null));
        assertNull(RoundResultCalculator.calculate(game, 2, "me"));
        assertNull(RoundResultCalculator.calculate(game, 3, "me"));
        assertNull(RoundResultCalculator.calculate(game, 0, "me"));
        assertNull(RoundResultCalculator.calculate(null, 1, "me"));
    }

    @Test
    public void calculate_skipsNullPlayersAndNullScores() {
        Player withNullScore = new Player("b", new ArrayList<>(Arrays.asList((Integer) null)), 2);
        withNullScore.setUserId("b");
        List<Player> players = new ArrayList<>(Arrays.asList(null, withNullScore, player("me", 7)));
        GameData game = new GameData(3, 1, 0, players, null, null);

        RoundResultCalculator.RoundResult result = RoundResultCalculator.calculate(game, 1, "me");

        assertNotNull(result);
        assertEquals(7, result.getRoundScore());
        assertEquals(3, result.getRank());
    }

    private static double gamePoints(GameData game, List<Integer> totals, int index) {
        return GamePointsCalculator.calculate(totals, game.getGamePointFactor(),
                game.getBoardAdjustmentPercent(), game.getNumPlayers())
                .getPlayerResults().get(index).getFinalGamePoints();
    }

    private static GameData game(Player... players) {
        return new GameData(players.length, 2.5, 10, new ArrayList<>(Arrays.asList(players)),
                null, null);
    }

    private static Player player(String userId, Integer... scores) {
        Player player = new Player(userId, new ArrayList<>(Arrays.asList(scores)), 1);
        player.setUserId(userId);
        return player;
    }
}
