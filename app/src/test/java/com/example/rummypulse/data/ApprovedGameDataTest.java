package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Arrays;

public class ApprovedGameDataTest {

    @Test
    public void totalGameScoreSumsOnlyPositivePlayerScores() {
        ApprovedGameData game = new ApprovedGameData();
        game.setPlayers(Arrays.asList(
                new ApprovedPlayer("A", "u1", 40),
                null,
                new ApprovedPlayer("B", null, 0),
                new ApprovedPlayer("C", "u3", -5),
                new ApprovedPlayer("D", "u4", 12)));

        assertEquals(52, game.getTotalGameScore());
    }

    @Test
    public void totalGameScoreIsZeroWithoutPlayers() {
        assertEquals(0, new ApprovedGameData().getTotalGameScore());
    }
}
