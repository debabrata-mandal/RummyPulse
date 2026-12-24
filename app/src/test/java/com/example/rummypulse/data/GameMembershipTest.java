package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mockStatic;

import android.text.TextUtils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

public class GameMembershipTest {

    private MockedStatic<TextUtils> textUtils;

    @Before
    public void setUp() {
        textUtils = mockStatic(TextUtils.class);
        textUtils.when(() -> TextUtils.isEmpty(any())).thenAnswer(invocation -> {
            CharSequence value = invocation.getArgument(0);
            return value == null || value.length() == 0;
        });
    }

    @After
    public void tearDown() {
        textUtils.close();
    }

    private static Player player(String id, String userId) {
        Player player = new Player();
        player.setPlayerId(id);
        player.setUserId(userId);
        return player;
    }

    @Test
    public void resolveListsCreatorEditorThenLinkedPlayersWithoutDuplicates() {
        GameData game = new GameData();
        game.setPlayers(new ArrayList<>(Arrays.asList(
                player("p1", "u-player"),
                player("p2", "creator"),
                player("p3", null),
                player("p4", ""),
                null,
                player("p5", "editor"),
                player("p6", "u-other"))));

        assertEquals(Arrays.asList("creator", "editor", "u-player", "u-other"),
                GameMembership.resolve(game, "creator", "editor"));
    }

    @Test
    public void resolveSkipsMissingCreatorAndEditor() {
        GameData game = new GameData();
        game.setPlayers(Collections.singletonList(player("p1", "u1")));

        assertEquals(Collections.singletonList("u1"), GameMembership.resolve(game, null, ""));
    }

    @Test
    public void resolveWithoutGameDataStillIncludesCreatorAndEditor() {
        assertEquals(Collections.singletonList("same"),
                GameMembership.resolve(null, "same", "same"));
        assertTrue(GameMembership.resolve(new GameData(), null, null).isEmpty());
    }

    @Test
    public void matchesIgnoresOrderAndDuplicates() {
        assertTrue(GameMembership.matches(
                Arrays.asList("b", "a", "a"), Arrays.asList("a", "b")));
        assertFalse(GameMembership.matches(
                Arrays.asList("a", "b"), Arrays.asList("a", "b", "c")));
        assertFalse(GameMembership.matches(
                Collections.singletonList("a"), Collections.emptyList()));
    }

    @Test
    public void absentStoredMembersOnlyMatchEmptyExpectation() {
        assertTrue(GameMembership.matches(null, null));
        assertTrue(GameMembership.matches(null, Collections.emptyList()));
        assertFalse(GameMembership.matches(null, Collections.singletonList("a")));
    }
}
