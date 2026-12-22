package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

public class GameCopyPolicyTest {

    private static Player player(String id, String name, String userId, Boolean isCreator,
            Integer randomNumber, List<Integer> scores) {
        Player player = new Player();
        player.setPlayerId(id);
        player.setName(name);
        player.setUserId(userId);
        player.setIsCreator(isCreator);
        player.setRandomNumber(randomNumber);
        player.setScores(scores);
        return player;
    }

    private static Supplier<String> ids() {
        AtomicInteger next = new AtomicInteger();
        return () -> "new-" + next.incrementAndGet();
    }

    private final List<Player> source = Arrays.asList(
            player("p1", "Deb M", "creator", true, null, Arrays.asList(12, 0, 40, -1)),
            player("p2", "Guest", null, false, 42, Arrays.asList(5, 80, 0, -1)),
            player("p3", "Ann K", "ann", false, 17, Arrays.asList(0, 3, 9, -1)));

    @Test
    public void copiedPlayersKeepIdentityButLoseRoundData() {
        source.get(2).setMidGameJoinActiveRound(3);

        GameCopyPolicy.Roster roster =
                GameCopyPolicy.copyRoster(source, "creator", true, ids());

        assertEquals(Arrays.asList("new-1", "new-2", "new-3"), roster.playerOrder);
        Map<String, Object> ann = roster.playersById.get("new-3");
        assertEquals("Ann K", ann.get("name"));
        assertEquals("ann", ann.get("userId"));
        assertEquals(17, ann.get("randomNumber"));
        assertEquals(Collections.nCopies(GameCopyPolicy.ROUND_COUNT, -1), ann.get("scores"));
        assertFalse(ann.containsKey("midGameJoinActiveRound"));
        assertNotEquals("p3", ann.get("playerId"));
        assertNull(roster.playersById.get("new-2").get("userId"));
    }

    @Test
    public void creatorCopyKeepsCreatorSlot() {
        GameCopyPolicy.Roster roster =
                GameCopyPolicy.copyRoster(source, "creator", true, ids());

        assertEquals(true, roster.playersById.get("new-1").get("isCreator"));
        assertEquals(false, roster.playersById.get("new-3").get("isCreator"));
        assertEquals(Arrays.asList("creator", "ann"), roster.memberUserIds);
    }

    @Test
    public void otherCopierTakesCreatorSlotOnTheirOwnRow() {
        GameCopyPolicy.Roster roster =
                GameCopyPolicy.copyRoster(source, "ann", false, ids());

        assertEquals(false, roster.playersById.get("new-1").get("isCreator"));
        assertEquals(true, roster.playersById.get("new-3").get("isCreator"));
        assertEquals(Arrays.asList("ann", "creator"), roster.memberUserIds);
    }

    @Test
    public void copierWithoutPlayerRowIsStillAMember() {
        GameCopyPolicy.Roster roster =
                GameCopyPolicy.copyRoster(source, "admin", false, ids());

        for (Map<String, Object> copied : roster.playersById.values()) {
            assertEquals(false, copied.get("isCreator"));
        }
        assertEquals(Arrays.asList("admin", "creator", "ann"), roster.memberUserIds);
    }

    @Test
    public void onlyCreatorEditorOrAdminMayCopy() {
        assertTrue(GameCopyPolicy.canCopy("u", "u", null, false, false));
        assertTrue(GameCopyPolicy.canCopy("u", "c", "u", false, false));
        assertTrue(GameCopyPolicy.canCopy("u", "c", "e", true, false));
        assertTrue(GameCopyPolicy.canCopy("u", "c", "e", false, true));
        assertFalse(GameCopyPolicy.canCopy("u", "c", "e", false, false));
        assertFalse(GameCopyPolicy.canCopy(null, null, null, true, true));
    }
}
