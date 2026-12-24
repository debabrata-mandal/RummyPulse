package com.example.rummypulse.ui.dashboard;

import static org.junit.Assert.assertEquals;

import com.example.rummypulse.data.PlayerStats;

import org.junit.Test;

public class RankingSortTest {

    private static PlayerStats.Bucket bucket(long games, long wins, double net) {
        return new PlayerStats.Bucket(games, wins, net, 0, 0);
    }

    @Test
    public void netPerGame_dividesNetByGamesKeepingSign() {
        assertEquals(-37.5, RankingSort.NET_PER_GAME.keyOf(bucket(4, 1, -150)), 1e-9);
    }

    @Test
    public void winRate_isAFractionOfGamesNotAPercentage() {
        assertEquals(0.75, RankingSort.WIN_RATE.keyOf(bucket(8, 6, 10)), 1e-9);
    }

    @Test
    public void perGameOrderings_returnZeroInsteadOfDividingByZero() {
        PlayerStats.Bucket noGames = bucket(0, 0, 250);

        assertEquals(0, RankingSort.NET_PER_GAME.keyOf(noGames), 0);
        assertEquals(0, RankingSort.WIN_RATE.keyOf(noGames), 0);
        assertEquals(0, RankingSort.NET_PER_GAME.keyOf(bucket(-1, 0, 250)), 0);
    }
}
