package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class GameDataTest {

    private static Player player(String id, Integer... scores) {
        Player player = new Player();
        player.setPlayerId(id);
        player.setName("Name " + id);
        player.setScores(new ArrayList<>(Arrays.asList(scores)));
        return player;
    }

    private static List<String> ids(List<Player> players) {
        List<String> ids = new ArrayList<>();
        for (Player player : players) {
            ids.add(player.getPlayerId());
        }
        return ids;
    }

    private static Integer[] fullRounds(int score) {
        Integer[] scores = new Integer[10];
        Arrays.fill(scores, score);
        return scores;
    }

    @Test
    public void playersAreRebuiltFromIndexInStoredOrder() {
        Map<String, Player> byId = new LinkedHashMap<>();
        byId.put("p1", player("p1"));
        byId.put("p2", player("p2"));
        byId.put("p3", player("p3"));
        GameData game = new GameData();
        game.setPlayersById(byId);
        game.setPlayerOrder(Arrays.asList("p3", "missing", "p1"));

        // Unknown ids in the order are skipped; players absent from the order are appended.
        assertEquals(Arrays.asList("p3", "p1", "p2"), ids(game.getPlayers()));
    }

    @Test
    public void playersAreRebuiltFromIndexWithoutOrder() {
        Map<String, Player> byId = new LinkedHashMap<>();
        byId.put("p2", player("p2"));
        byId.put("p1", player("p1"));
        GameData game = new GameData();
        game.setPlayersById(byId);

        assertEquals(Arrays.asList("p2", "p1"), ids(game.getPlayers()));
    }

    @Test
    public void settingPlayersIndexesThemByIdInListOrder() {
        GameData game = new GameData();
        game.setPlayers(Arrays.asList(player("b"), player("a")));

        assertEquals(Arrays.asList("b", "a"), game.getPlayerOrder());
        assertEquals(Arrays.asList("b", "a"), new ArrayList<>(game.getPlayersById().keySet()));
    }

    @Test
    public void totalScoreCountsOnlyPositiveEntries() {
        GameData game = new GameData();
        game.setPlayers(Arrays.asList(
                player("p1", 5, -1, null, 0, 10),
                player("p2", 3)));

        assertEquals(18, game.getTotalScore());
    }

    @Test
    public void totalScoreAndBoardPointsAreZeroWithoutPlayers() {
        GameData game = new GameData();
        game.setPlayers(Collections.emptyList());

        assertEquals(0, game.getTotalScore());
        assertEquals(0.0, game.getBoardPoints(), 0.0);
    }

    @Test
    public void administrativeStatusOverridesScoreProgress() {
        GameData approved = new GameData();
        approved.setGameStatus("Approved");
        assertEquals("Approved", approved.getGameStatus());

        GameData rejected = new GameData();
        rejected.setPlayers(Collections.singletonList(player("p1", fullRounds(1))));
        rejected.setGameStatus("Rejected");
        assertEquals("Rejected", rejected.getGameStatus());
    }

    @Test
    public void nonAdministrativeStoredStatusIsIgnored() {
        GameData game = new GameData();
        game.setGameStatus("R7");
        assertEquals("Not Started", game.getGameStatus());

        game.setPlayers(Collections.singletonList(player("p1", 4)));
        assertEquals("R2", game.getGameStatus());
    }

    @Test
    public void currentRoundIsFirstRoundSomePlayerHasNotCompleted() {
        GameData game = new GameData();
        game.setPlayers(Arrays.asList(
                player("p1", 1, 2, 3, 4),
                player("p2", 1, 2, -1, 4),
                player("p3", 1, 2, 3)));
        assertEquals("R3", game.getGameStatus());

        game.setPlayers(Arrays.asList(
                player("p1", 1, 2),
                player("p2", 1, null)));
        assertEquals("R2", game.getGameStatus());

        game.setPlayers(Arrays.asList(player("p1"), player("p2")));
        assertEquals("R1", game.getGameStatus());
    }

    @Test
    public void allTenRoundsCompletedIsCompleted() {
        GameData game = new GameData();
        game.setPlayers(Arrays.asList(player("p1", fullRounds(0)), player("p2", fullRounds(7))));

        assertEquals("Completed", game.getGameStatus());
    }
}
