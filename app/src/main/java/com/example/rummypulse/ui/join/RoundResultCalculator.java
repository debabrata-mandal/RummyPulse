package com.example.rummypulse.ui.join;

import androidx.annotation.Nullable;

import com.example.rummypulse.data.GameData;
import com.example.rummypulse.data.GamePointsCalculator;
import com.example.rummypulse.data.Player;

import java.util.ArrayList;
import java.util.List;

/** Summarises one player's result for a just-completed round: score, game points and rank. */
public final class RoundResultCalculator {
    private RoundResultCalculator() {
    }

    public static final class RoundResult {
        private final Player player;
        private final int round1Based;
        private final int roundScore;
        private final PlayerRoundStatisticsCalculator.RoundOutcome outcome;
        private final int rank;
        private final int previousRank;
        private final int playerCount;
        private final double gamePoints;
        private final double previousGamePoints;

        RoundResult(Player player, int round1Based, int roundScore,
                    PlayerRoundStatisticsCalculator.RoundOutcome outcome, int rank,
                    int previousRank, int playerCount, double gamePoints,
                    double previousGamePoints) {
            this.player = player;
            this.round1Based = round1Based;
            this.roundScore = roundScore;
            this.outcome = outcome;
            this.rank = rank;
            this.previousRank = previousRank;
            this.playerCount = playerCount;
            this.gamePoints = gamePoints;
            this.previousGamePoints = previousGamePoints;
        }

        public Player getPlayer() {
            return player;
        }

        public int getRound1Based() {
            return round1Based;
        }

        public int getRoundScore() {
            return roundScore;
        }

        public PlayerRoundStatisticsCalculator.RoundOutcome getOutcome() {
            return outcome;
        }

        public int getRank() {
            return rank;
        }

        /** Rank after the previous round; equals {@link #getRank()} for round 1. */
        public int getPreviousRank() {
            return previousRank;
        }

        public int getPlayerCount() {
            return playerCount;
        }

        public double getGamePoints() {
            return gamePoints;
        }

        public double getGamePointsChange() {
            return gamePoints - previousGamePoints;
        }
    }

    /**
     * Returns the result of {@code round1Based} for the player linked to {@code userId}, or null
     * when that user is not playing or has no score for the round.
     */
    @Nullable
    public static RoundResult calculate(@Nullable GameData gameData, int round1Based,
                                        @Nullable String userId) {
        if (gameData == null || userId == null || userId.isEmpty() || round1Based < 1) {
            return null;
        }
        List<Player> players = gameData.getPlayers();
        if (players == null || players.isEmpty()) {
            return null;
        }

        int playerIndex = -1;
        for (int index = 0; index < players.size(); index++) {
            Player candidate = players.get(index);
            if (candidate != null && userId.equals(candidate.getUserId())) {
                playerIndex = index;
                break;
            }
        }
        if (playerIndex < 0) {
            return null;
        }
        Player player = players.get(playerIndex);
        Integer roundScore = scoreAt(player, round1Based - 1);
        if (roundScore == null) {
            return null;
        }

        List<Integer> totals = new ArrayList<>(players.size());
        List<Integer> previousTotals = new ArrayList<>(players.size());
        for (Player each : players) {
            totals.add(totalThrough(each, round1Based));
            previousTotals.add(totalThrough(each, round1Based - 1));
        }

        double gamePoints = gamePointsFor(gameData, totals, playerIndex);
        double previousGamePoints = round1Based == 1
                ? 0
                : gamePointsFor(gameData, previousTotals, playerIndex);
        int rank = rankOf(totals, playerIndex);
        int previousRank = round1Based == 1 ? rank : rankOf(previousTotals, playerIndex);

        return new RoundResult(player, round1Based, roundScore, PlayerRoundStatisticsCalculator.classify(roundScore), rank,
                previousRank, players.size(), gamePoints, previousGamePoints);
    }

    /**
     * Lower totals rank higher; ties keep game order, matching the stable sort used by the
     * standings list and the performance header.
     */
    private static int rankOf(List<Integer> totals, int playerIndex) {
        int own = totals.get(playerIndex);
        int rank = 1;
        for (int index = 0; index < totals.size(); index++) {
            int other = totals.get(index);
            if (other < own || (other == own && index < playerIndex)) {
                rank++;
            }
        }
        return rank;
    }

    private static double gamePointsFor(GameData gameData, List<Integer> totals,
                                        int playerIndex) {
        GamePointsCalculator.Result result = GamePointsCalculator.calculate(
                totals,
                gameData.getGamePointFactor(),
                gameData.getBoardAdjustmentPercent(),
                gameData.getNumPlayers());
        List<GamePointsCalculator.PlayerGamePoints> playerResults = result.getPlayerResults();
        return playerIndex < playerResults.size()
                ? playerResults.get(playerIndex).getFinalGamePoints()
                : 0;
    }

    private static int totalThrough(@Nullable Player player, int roundCount) {
        int total = 0;
        for (int index = 0; index < roundCount; index++) {
            Integer score = scoreAt(player, index);
            if (score != null && score > 0) {
                total += score;
            }
        }
        return total;
    }

    @Nullable
    private static Integer scoreAt(@Nullable Player player, int roundIndex) {
        if (player == null || player.getScores() == null || roundIndex < 0
                || roundIndex >= player.getScores().size()) {
            return null;
        }
        Integer score = player.getScores().get(roundIndex);
        return score != null && score >= 0 ? score : null;
    }
}
