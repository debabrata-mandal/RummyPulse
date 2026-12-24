package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ScoreHistoryEventTest {

    private static Player player(String id, String name, Integer... scores) {
        Player player = new Player();
        player.setPlayerId(id);
        player.setName(name);
        player.setScores(scores == null ? null : new ArrayList<>(Arrays.asList(scores)));
        return player;
    }

    private static GameData game() {
        GameData game = new GameData();
        game.setPlayers(Arrays.asList(
                player("p2", "B", 5, -1),
                player("p1", "A", 0, 7),
                player("p3", "C", (Integer[]) null)));
        return game;
    }

    @Test
    public void snapshotFollowsPlayerOrderAndMarksMissingScores() {
        Map<String, Integer> round1 = ScoreHistoryEvent.snapshot(game(), 1);
        Map<String, Integer> round2 = ScoreHistoryEvent.snapshot(game(), 2);
        Map<String, Integer> round3 = ScoreHistoryEvent.snapshot(game(), 3);

        assertEquals(Arrays.asList("p2", "p1", "p3"), new ArrayList<>(round1.keySet()));
        assertEquals(Arrays.asList(5, 0, -1), new ArrayList<>(round1.values()));
        assertEquals(Arrays.asList(-1, 7, -1), new ArrayList<>(round2.values()));
        assertEquals(Arrays.asList(-1, -1, -1), new ArrayList<>(round3.values()));
    }

    @Test
    public void snapshotRejectsRoundsOutsideOneToTen() {
        assertThrows(IllegalArgumentException.class, () -> ScoreHistoryEvent.snapshot(game(), 0));
        assertThrows(IllegalArgumentException.class, () -> ScoreHistoryEvent.snapshot(game(), 11));
        assertEquals(3, ScoreHistoryEvent.snapshot(game(), 10).size());
    }

    @Test
    public void recoveryIsCompleteOnlyWhenEveryScoreIsPresent() {
        Map<String, Integer> complete = new HashMap<>();
        complete.put("p1", 0);
        complete.put("p2", 12);
        assertTrue(ScoreHistoryEvent.isRecoveryComplete(complete));

        Map<String, Integer> missing = new HashMap<>(complete);
        missing.put("p3", -1);
        assertFalse(ScoreHistoryEvent.isRecoveryComplete(missing));

        Map<String, Integer> nullScore = new HashMap<>(complete);
        nullScore.put("p3", null);
        assertFalse(ScoreHistoryEvent.isRecoveryComplete(nullScore));
    }

    @Test
    public void recoveryIsIncompleteWithoutScores() {
        assertFalse(ScoreHistoryEvent.isRecoveryComplete(null));
        assertFalse(ScoreHistoryEvent.isRecoveryComplete(Collections.emptyMap()));
    }

    @Test
    public void createRequiresGameOperationAndEditorIdentity() {
        assertThrows(IllegalArgumentException.class, () -> ScoreHistoryEvent.create(
                null, 1, game(), "op", "ROUND_SAVE", "editor", 1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> ScoreHistoryEvent.create(
                "game", 1, game(), null, "ROUND_SAVE", "editor", 1, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> ScoreHistoryEvent.create(
                "game", 1, game(), "op", "ROUND_SAVE", null, 1, 0, 1));
    }

    @Test
    public void createRecordsRoundSnapshotAndRevisionMetadata() {
        GameData game = game();
        game.getPlayers().get(2).setScores(new ArrayList<>(Arrays.asList(9)));

        Map<String, Object> event = ScoreHistoryEvent.create(
                "game-1", 1, game, "op-9", "ROUND_CORRECTION", "editor-1", 3L, 11L, 12L);

        Map<String, Integer> expectedScores = new LinkedHashMap<>();
        expectedScores.put("p2", 5);
        expectedScores.put("p1", 0);
        expectedScores.put("p3", 9);
        assertEquals(expectedScores, event.get("scoresByPlayerId"));
        assertEquals(Boolean.TRUE, event.get("recoveryComplete"));
        assertEquals(1, event.get("round"));
        assertEquals("game-1", event.get("gameId"));
        assertEquals("op-9", event.get("operationId"));
        assertEquals("ROUND_CORRECTION", event.get("operationType"));
        assertEquals("editor-1", event.get("editorUserId"));
        assertEquals(3L, event.get("editGeneration"));
        assertEquals(11L, event.get("previousRevision"));
        assertEquals(12L, event.get("committedRevision"));
        assertNotNull(event.get("committedAt"));
    }

    @Test
    public void createNormalizesLegacyPlayersBeforeSnapshotting() {
        Player legacy = new Player();
        legacy.setName("Legacy");
        legacy.setScores(new ArrayList<>(Arrays.asList(4, -1)));
        GameData game = new GameData();
        game.setPlayers(new ArrayList<>(Collections.singletonList(legacy)));

        Map<String, Object> event = ScoreHistoryEvent.create(
                "game-1", 2, game, "op", "ROUND_SAVE", "editor", 1L, 0L, 1L);

        @SuppressWarnings("unchecked")
        Map<String, Integer> scores = (Map<String, Integer>) event.get("scoresByPlayerId");
        List<String> order = game.getPlayerOrder();
        assertEquals(1, order.size());
        assertEquals(Collections.singletonMap(order.get(0), -1), scores);
        assertEquals(Boolean.FALSE, event.get("recoveryComplete"));
    }
}
