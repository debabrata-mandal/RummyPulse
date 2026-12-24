package com.example.rummypulse.ui.playerconsolidation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import com.example.rummypulse.data.Player;
import com.example.rummypulse.ui.home.GameItem;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;

public class PlayerConsolidationEngineTest {

    @Test
    public void buildInitialGroups_combinesSameUserAcrossGames() {
        List<ConsolidatedPlayerGroup> groups =
                PlayerConsolidationEngine.buildInitialGroups(Arrays.asList(
                        game("game-1", player("Bob", "user-1")),
                        game("game-2", player("Deb", "user-1"))));

        assertEquals(1, groups.size());
        assertEquals("Bob", groups.get(0).getDisplayName());
        assertEquals(2, groups.get(0).getMembers().size());
        assertEquals("game-1", groups.get(0).getMembers().get(0).getGameId());
        assertEquals("game-2", groups.get(0).getMembers().get(1).getGameId());
    }

    @Test
    public void buildInitialGroups_keepsDifferentUsersSeparateWhenNamesMatch() {
        List<ConsolidatedPlayerGroup> groups =
                PlayerConsolidationEngine.buildInitialGroups(Arrays.asList(
                        game("game-1", player("Sam", "user-1")),
                        game("game-2", player("Sam", "user-2"))));

        assertEquals(2, groups.size());
        assertNotEquals(
                groups.get(0).getMembers().get(0).getUserId(),
                groups.get(1).getMembers().get(0).getUserId());
    }

    @Test
    public void buildInitialGroups_keepsUnmappedMatchingNamesSeparate() {
        List<ConsolidatedPlayerGroup> groups =
                PlayerConsolidationEngine.buildInitialGroups(Arrays.asList(
                        game("game-1", player("Arjun", null)),
                        game("game-2", player("Arjun", null))));

        assertEquals(2, groups.size());
        assertEquals(1, groups.get(0).getMembers().size());
        assertEquals(1, groups.get(1).getMembers().size());
    }

    @Test
    public void refreshGroups_tracksMappedUserAfterPlayerRename() {
        List<ConsolidatedPlayerGroup> initial =
                PlayerConsolidationEngine.buildInitialGroups(Arrays.asList(
                        game("game-1", player("Bob", "user-1")),
                        game("game-2", player("Deb", "user-1"))));

        PlayerConsolidationEngine.RefreshResult refreshed =
                PlayerConsolidationEngine.refreshGroupsFromGames(
                        initial,
                        Arrays.asList(
                                game("game-1", player("Bob Smith", "user-1")),
                                game("game-2", player("R. Smith", "user-1"))));

        assertEquals(1, refreshed.getGroups().size());
        assertEquals(2, refreshed.getGroups().get(0).getMembers().size());
        assertEquals(
                "Bob Smith",
                refreshed.getGroups().get(0).getMembers().get(0).getPlayerName());
        assertEquals(
                "R. Smith",
                refreshed.getGroups().get(0).getMembers().get(1).getPlayerName());
    }

    @Test
    public void mergeGroups_combinesSelectedEntriesIntoOneLeadingGroup() {
        ConsolidatedPlayerGroup bob = group("bob", 30, entry("g1::uid:b", "g1", "Bob"));
        ConsolidatedPlayerGroup rob = group("rob", -10, entry("g2::uid:r", "g2", "Rob"));
        ConsolidatedPlayerGroup cara = group("cara", 7, entry("g1::uid:c", "g1", "Cara"));

        List<ConsolidatedPlayerGroup> merged = PlayerConsolidationEngine.mergeGroups(
                Arrays.asList(bob, rob, cara),
                new HashSet<>(Arrays.asList("g1::uid:b", "g2::uid:r")),
                "  Robert  ");

        assertEquals(2, merged.size());
        assertEquals("Robert", merged.get(0).getDisplayName());
        assertEquals(Arrays.asList("g1::uid:b", "g2::uid:r"), entryIds(merged.get(0)));
        assertEquals(20, merged.get(0).getNetAdjustment(), 1e-9);
        assertEquals("cara", merged.get(1).getGroupId());
        assertEquals(7, merged.get(1).getNetAdjustment(), 1e-9);
    }

    @Test
    public void mergeGroups_partiallyConsumedGroupKeepsRemainderAndItsAdjustment() {
        ConsolidatedPlayerGroup pair = group("pair", 40,
                entry("g1::uid:a", "g1", "Ann"), entry("g2::uid:a2", "g2", "Annie"));
        ConsolidatedPlayerGroup solo = group("solo", 5, entry("g3::uid:x", "g3", "Xi"));

        List<ConsolidatedPlayerGroup> merged = PlayerConsolidationEngine.mergeGroups(
                Arrays.asList(pair, solo),
                new HashSet<>(Arrays.asList("g2::uid:a2", "g3::uid:x")),
                null);

        assertEquals(2, merged.size());
        assertEquals(Arrays.asList("g2::uid:a2", "g3::uid:x"), entryIds(merged.get(0)));
        assertEquals("Annie", merged.get(0).getDisplayName());
        assertEquals(5, merged.get(0).getNetAdjustment(), 1e-9);
        assertEquals(Collections.singletonList("g1::uid:a"), entryIds(merged.get(1)));
        assertEquals(40, merged.get(1).getNetAdjustment(), 1e-9);
    }

    @Test
    public void mergeGroups_leavesGroupsUnchangedWhenFewerThanTwoEntriesMatch() {
        ConsolidatedPlayerGroup a = group("a", 3, entry("g1::uid:a", "g1", "A"));
        ConsolidatedPlayerGroup b = group("b", 0, entry("g2::uid:b", "g2", "B"));
        List<ConsolidatedPlayerGroup> groups = Arrays.asList(a, b);

        List<ConsolidatedPlayerGroup> single = PlayerConsolidationEngine.mergeGroups(
                groups, Collections.singleton("g1::uid:a"), "AB");
        List<ConsolidatedPlayerGroup> unknown = PlayerConsolidationEngine.mergeGroups(
                groups, new HashSet<>(Arrays.asList("g1::uid:a", "missing")), "AB");

        for (List<ConsolidatedPlayerGroup> result : Arrays.asList(single, unknown)) {
            assertEquals(Arrays.asList("a", "b"), groupIds(result));
            assertNotSame(a, result.get(0));
            assertEquals(3, result.get(0).getNetAdjustment(), 0);
        }
    }

    @Test
    public void splitGroup_spreadsAdjustmentSoPartsAddBackExactly() {
        ConsolidatedPlayerGroup trio = group("trio", 10,
                entry("g1::uid:a", "g1", "A"),
                entry("g2::uid:a", "g2", "A2"),
                entry("g3::uid:a", "g3", "A3"));
        ConsolidatedPlayerGroup other = group("other", 1, entry("g4::uid:o", "g4", "O"));

        List<ConsolidatedPlayerGroup> split = PlayerConsolidationEngine.splitGroup(
                Arrays.asList(other, trio), "trio");

        assertEquals(4, split.size());
        assertEquals(Collections.singletonList("g1::uid:a"), entryIds(split.get(0)));
        assertEquals(Collections.singletonList("g3::uid:a"), entryIds(split.get(2)));
        assertEquals("A2", split.get(1).getDisplayName());
        assertEquals(10.0 / 3, split.get(0).getNetAdjustment(), 1e-9);
        double total = 0;
        for (int i = 0; i < 3; i++) {
            total += split.get(i).getNetAdjustment();
        }
        assertEquals(10, total, 1e-12);
        assertEquals("other", split.get(3).getGroupId());
        assertEquals(1, split.get(3).getNetAdjustment(), 0);
    }

    @Test
    public void splitGroup_ignoresSingleMemberAndUnknownGroups() {
        ConsolidatedPlayerGroup solo = group("solo", 4, entry("g1::uid:s", "g1", "S"));
        List<ConsolidatedPlayerGroup> groups = Collections.singletonList(solo);

        assertEquals(Collections.singletonList("solo"),
                groupIds(PlayerConsolidationEngine.splitGroup(groups, "solo")));
        assertEquals(Collections.singletonList("solo"),
                groupIds(PlayerConsolidationEngine.splitGroup(groups, "nope")));
        assertEquals(Collections.singletonList("solo"),
                groupIds(PlayerConsolidationEngine.splitGroup(groups, "")));
    }

    @Test
    public void mergeAndSplit_treatMissingGroupListAsEmpty() {
        assertTrue(PlayerConsolidationEngine.mergeGroups(
                null, Collections.singleton("g1::uid:a"), "AB").isEmpty());
        assertTrue(PlayerConsolidationEngine.mergeGroups(
                null, new HashSet<>(Arrays.asList("g1::uid:a", "g2::uid:b")), "AB").isEmpty());
        assertTrue(PlayerConsolidationEngine.splitGroup(null, "solo").isEmpty());
    }

    @Test
    public void buildEntryId_prefersUserIdAndOtherwiseUsesSlotAndNormalizedName() {
        assertEquals("g1::uid:user-1",
                PlayerConsolidationEngine.buildEntryId("g1", player("Bob", "user-1"), 3));
        assertEquals("g1::idx:2::bob smith",
                PlayerConsolidationEngine.buildEntryId("g1", player("  Bob SMITH ", null), 2));
        assertEquals("g1::idx:0::unknown player",
                PlayerConsolidationEngine.buildEntryId("g1", player("", ""), 0));
    }

    @Test
    public void refreshGroups_withoutExistingGroupsBuildsFreshOnes() {
        PlayerConsolidationEngine.RefreshResult result =
                PlayerConsolidationEngine.refreshGroupsFromGames(
                        Collections.emptyList(),
                        Collections.singletonList(game("g1", player("A", "u1"), player("B", "u2"))));

        assertEquals(2, result.getGroups().size());
        assertFalse(result.hadMissingMembers());
    }

    @Test
    public void refreshGroups_keepsGroupIdentityAndAdjustmentAndAddsNewPlayers() {
        List<ConsolidatedPlayerGroup> initial = PlayerConsolidationEngine.buildInitialGroups(
                Collections.singletonList(game("g1", player("A", "u1"))));
        initial.get(0).setDisplayName("Alias");
        initial.get(0).setNetAdjustment(-12);

        PlayerConsolidationEngine.RefreshResult result =
                PlayerConsolidationEngine.refreshGroupsFromGames(
                        initial,
                        Collections.singletonList(game("g1", player("A", "u1"), player("New", "u9"))));

        assertFalse(result.hadMissingMembers());
        assertEquals(2, result.getGroups().size());
        ConsolidatedPlayerGroup kept = result.getGroups().get(0);
        assertEquals(initial.get(0).getGroupId(), kept.getGroupId());
        assertEquals("Alias", kept.getDisplayName());
        assertEquals(-12, kept.getNetAdjustment(), 0);
        assertEquals("New", result.getGroups().get(1).getDisplayName());
    }

    @Test
    public void refreshGroups_dropsGroupsWhosePlayersLeftAndFlagsTheLoss() {
        List<ConsolidatedPlayerGroup> initial = PlayerConsolidationEngine.buildInitialGroups(
                Collections.singletonList(game("g1", player("A", "u1"), player("B", "u2"))));

        PlayerConsolidationEngine.RefreshResult result =
                PlayerConsolidationEngine.refreshGroupsFromGames(
                        initial,
                        Collections.singletonList(game("g1", player("A", "u1"))));

        assertTrue(result.hadMissingMembers());
        assertEquals(1, result.getGroups().size());
        assertEquals("A", result.getGroups().get(0).getDisplayName());
    }

    @Test
    public void refreshGroups_matchesUnmappedPlayerByNameAfterSeatReorder() {
        List<ConsolidatedPlayerGroup> initial = PlayerConsolidationEngine.buildInitialGroups(
                Collections.singletonList(game("g1", player("Ravi", null), player("Arjun", null))));
        String arjunGroupId = initial.get(1).getGroupId();

        PlayerConsolidationEngine.RefreshResult result =
                PlayerConsolidationEngine.refreshGroupsFromGames(
                        initial,
                        Collections.singletonList(game("g1", player("ARJUN ", null), player("Ravi", null))));

        assertFalse(result.hadMissingMembers());
        assertEquals(2, result.getGroups().size());
        ConsolidatedPlayerGroup arjun = result.getGroups().get(1);
        assertEquals(arjunGroupId, arjun.getGroupId());
        assertEquals("g1::idx:0::arjun", arjun.getMembers().get(0).getEntryId());
    }

    @Test
    public void refreshGroups_resolvesLegacyIndexEntryIdsToSameSeat() {
        ConsolidatedPlayerGroup legacy = group("legacy", 0,
                entry("g1::1", "g1", "Old Name"));

        PlayerConsolidationEngine.RefreshResult result =
                PlayerConsolidationEngine.refreshGroupsFromGames(
                        Collections.singletonList(legacy),
                        Collections.singletonList(game("g1", player("A", null), player("B", null))));

        assertFalse(result.hadMissingMembers());
        assertEquals("legacy", result.getGroups().get(0).getGroupId());
        assertEquals("B", result.getGroups().get(0).getMembers().get(0).getPlayerName());
        assertEquals(2, result.getGroups().size());
    }

    private static GamePlayerEntry entry(String entryId, String gameId, String name) {
        return new GamePlayerEntry(entryId, gameId, "Game", name, null, 0, 0, 0, 0);
    }

    private static ConsolidatedPlayerGroup group(
            String groupId, double adjustment, GamePlayerEntry... members) {
        ConsolidatedPlayerGroup group =
                new ConsolidatedPlayerGroup(groupId, members[0].getPlayerName(), Arrays.asList(members));
        group.setNetAdjustment(adjustment);
        return group;
    }

    private static List<String> entryIds(ConsolidatedPlayerGroup group) {
        List<String> ids = new ArrayList<>();
        for (GamePlayerEntry member : group.getMembers()) {
            ids.add(member.getEntryId());
        }
        return ids;
    }

    private static List<String> groupIds(List<ConsolidatedPlayerGroup> groups) {
        List<String> ids = new ArrayList<>();
        for (ConsolidatedPlayerGroup group : groups) {
            ids.add(group.getGroupId());
        }
        return ids;
    }

    private static GameItem game(String gameId, Player... players) {
        GameItem game = new GameItem();
        game.setGameId(gameId);
        game.setGamePointFactor("1");
        game.setBoardAdjustmentPercentage("0");
        game.setBoardPoints("0");
        game.setPlayers(Arrays.asList(players));
        return game;
    }

    private static Player player(String name, String userId) {
        Player player = new Player(name, Collections.singletonList(10), 1);
        player.setUserId(userId);
        return player;
    }
}
