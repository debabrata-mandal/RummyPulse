package com.example.rummypulse.ui.playerconsolidation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;

import androidx.arch.core.executor.testing.InstantTaskExecutorRule;
import androidx.lifecycle.MutableLiveData;

import com.example.rummypulse.data.GameRepository;
import com.example.rummypulse.data.Player;
import com.example.rummypulse.ui.home.GameItem;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class PlayerConsolidationViewModelTest {

    private static final PlayerConsolidationViewModel.AccountDisplayNameLoader NO_OP_DISPLAY_NAME_LOADER =
            callback -> callback.onLoaded(
                    Collections.emptyMap(), Collections.emptyMap(), Collections.emptyMap());

    @Rule
    public InstantTaskExecutorRule instantTaskExecutorRule = new InstantTaskExecutorRule();

    private PlayerConsolidationViewModel viewModel;

    @Before
    public void setUp() {
        GameRepository mockRepo = mock(GameRepository.class);
        viewModel = new PlayerConsolidationViewModel(mockRepo, NO_OP_DISPLAY_NAME_LOADER);
    }

    // ── helpers ──────────────────────────────────────────────────────────────

    private static GameItem gameItem(String id) {
        GameItem item = new GameItem();
        item.setGameId(id);
        return item;
    }

    private static GamePlayerEntry entry(String entryId, String gameId, String playerName) {
        return new GamePlayerEntry(entryId, gameId, "TestGame", playerName,
                null, 0, 0.0, 0.0, 0.0);
    }

    /**
     * Directly injects groups into the ViewModel's private {@code playerGroups} LiveData so that
     * tests for confirmMappings / canUnlinkSelected / getFullySelectedGroups can operate without
     * going through initializeConsolidation (which uses android.text.TextUtils).
     */
    @SuppressWarnings("unchecked")
    private void injectPlayerGroups(List<ConsolidatedPlayerGroup> groups) throws Exception {
        Field field = PlayerConsolidationViewModel.class.getDeclaredField("playerGroups");
        field.setAccessible(true);
        MutableLiveData<List<ConsolidatedPlayerGroup>> liveData =
                (MutableLiveData<List<ConsolidatedPlayerGroup>>) field.get(viewModel);
        liveData.setValue(groups);
    }

    // ── toggleGameSelection ──────────────────────────────────────────────────

    @Test
    public void toggleGameSelection_addsIdWhenNotPreviouslySelected() {
        viewModel.toggleGameSelection("game1");

        Set<String> ids = viewModel.getSelectedGameIds().getValue();
        assertTrue(ids != null && ids.contains("game1"));
    }

    @Test
    public void toggleGameSelection_removesIdWhenAlreadySelected() {
        viewModel.toggleGameSelection("game1");
        viewModel.toggleGameSelection("game1");

        Set<String> ids = viewModel.getSelectedGameIds().getValue();
        assertTrue(ids == null || !ids.contains("game1"));
    }

    @Test
    public void toggleGameSelection_ignoresNullArgument() {
        viewModel.toggleGameSelection(null);
        assertEquals(0, viewModel.getSelectedCount());
    }

    // ── getSelectedCount / canProceed ─────────────────────────────────────────

    @Test
    public void canProceed_falseWhenOnlyOneGameSelected() {
        viewModel.toggleGameSelection("g1");
        assertFalse(viewModel.canProceed());
    }

    @Test
    public void canProceed_trueWhenTwoOrMoreGamesSelected() {
        viewModel.toggleGameSelection("g1");
        viewModel.toggleGameSelection("g2");

        assertEquals(2, viewModel.getSelectedCount());
        assertTrue(viewModel.canProceed());
    }

    // ── getSelectedGames ──────────────────────────────────────────────────────

    @Test
    public void getSelectedGames_returnsOnlyItemsWhoseIdIsSelected() {
        viewModel.toggleGameSelection("g1");
        viewModel.toggleGameSelection("g3");

        List<GameItem> all = Arrays.asList(gameItem("g1"), gameItem("g2"), gameItem("g3"));
        List<GameItem> result = viewModel.getSelectedGames(all);

        assertEquals(2, result.size());
        assertTrue(result.stream().anyMatch(i -> "g1".equals(i.getGameId())));
        assertTrue(result.stream().anyMatch(i -> "g3".equals(i.getGameId())));
        assertFalse(result.stream().anyMatch(i -> "g2".equals(i.getGameId())));
    }

    // ── pruneUnavailableGameSelections ────────────────────────────────────────

    @Test
    public void pruneUnavailableGameSelections_removesIdsAbsentFromAvailableList() {
        viewModel.toggleGameSelection("g1");
        viewModel.toggleGameSelection("g2");

        viewModel.pruneUnavailableGameSelections(Collections.singletonList(gameItem("g1")));

        Set<String> ids = viewModel.getSelectedGameIds().getValue();
        assertTrue(ids != null && ids.contains("g1"));
        assertFalse(ids != null && ids.contains("g2"));
    }

    // ── confirmMappings / editMappings ────────────────────────────────────────

    @Test
    public void confirmMappings_setsMappingsConfirmedTrueWhenGroupsNonEmpty() throws Exception {
        GamePlayerEntry member = entry("e1", "g1", "Alice");
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup(
                "grp1", "Alice", Collections.singletonList(member));
        injectPlayerGroups(Collections.singletonList(group));

        viewModel.confirmMappings();

        assertTrue(Boolean.TRUE.equals(viewModel.getMappingsConfirmed().getValue()));
    }

    @Test
    public void confirmMappings_doesNothingWhenGroupListIsEmpty() {
        // playerGroups starts as empty list — confirmMappings must be a no-op
        viewModel.confirmMappings();
        assertFalse(Boolean.TRUE.equals(viewModel.getMappingsConfirmed().getValue()));
    }

    @Test
    public void editMappings_setsMappingsConfirmedFalseAfterConfirm() throws Exception {
        GamePlayerEntry member = entry("e1", "g1", "Alice");
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup(
                "grp1", "Alice", Collections.singletonList(member));
        injectPlayerGroups(Collections.singletonList(group));
        viewModel.confirmMappings();

        viewModel.editMappings();

        assertFalse(Boolean.TRUE.equals(viewModel.getMappingsConfirmed().getValue()));
    }

    // ── toggleGroupSelection / getSelectedEntryCount ──────────────────────────

    @Test
    public void toggleGroupSelection_selectsEveryMemberOfGroup() {
        GamePlayerEntry e1 = entry("e1", "g1", "Alice");
        GamePlayerEntry e2 = entry("e2", "g1", "Bob");
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup(
                "grp1", "Alice", Arrays.asList(e1, e2));

        viewModel.toggleGroupSelection(group);

        assertEquals(2, viewModel.getSelectedEntryCount());
    }

    @Test
    public void toggleGroupSelection_deselectsGroupWhenAllMembersAlreadySelected() {
        GamePlayerEntry e1 = entry("e1", "g1", "Alice");
        GamePlayerEntry e2 = entry("e2", "g1", "Bob");
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup(
                "grp1", "Alice", Arrays.asList(e1, e2));

        viewModel.toggleGroupSelection(group); // select all
        viewModel.toggleGroupSelection(group); // deselect all

        assertEquals(0, viewModel.getSelectedEntryCount());
    }

    // ── canLinkSelected ───────────────────────────────────────────────────────

    @Test
    public void canLinkSelected_trueWhenTwoEntriesSelectedFromSeparateSingleMemberGroups()
            throws Exception {
        GamePlayerEntry e1 = entry("e1", "g1", "Alice");
        GamePlayerEntry e2 = entry("e2", "g2", "Bob");
        ConsolidatedPlayerGroup grp1 = new ConsolidatedPlayerGroup(
                "grp1", "Alice", Collections.singletonList(e1));
        ConsolidatedPlayerGroup grp2 = new ConsolidatedPlayerGroup(
                "grp2", "Bob", Collections.singletonList(e2));
        injectPlayerGroups(Arrays.asList(grp1, grp2));

        viewModel.toggleGroupSelection(grp1);
        viewModel.toggleGroupSelection(grp2);

        // selectedEntryCount == 2, and canUnlinkSelected is false (two groups selected, not one)
        assertTrue(viewModel.canLinkSelected());
    }

    // ── canUnlinkSelected ─────────────────────────────────────────────────────

    @Test
    public void canUnlinkSelected_trueWhenExactlyOneFullySelectedGroupHasMultipleMembers()
            throws Exception {
        GamePlayerEntry e1 = entry("e1", "g1", "Alice");
        GamePlayerEntry e2 = entry("e2", "g2", "Alice");
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup(
                "grp1", "Alice", Arrays.asList(e1, e2));
        injectPlayerGroups(Collections.singletonList(group));

        viewModel.toggleGroupSelection(group);

        assertTrue(viewModel.canUnlinkSelected());
    }

    @Test
    public void canUnlinkSelected_falseWhenSelectedGroupHasOnlyOneMember() throws Exception {
        GamePlayerEntry e1 = entry("e1", "g1", "Alice");
        ConsolidatedPlayerGroup group = new ConsolidatedPlayerGroup(
                "grp1", "Alice", Collections.singletonList(e1));
        injectPlayerGroups(Collections.singletonList(group));

        viewModel.toggleGroupSelection(group);

        assertFalse(viewModel.canUnlinkSelected());
    }

    // ── getFullySelectedGroups ────────────────────────────────────────────────

    @Test
    public void getFullySelectedGroups_includesOnlyGroupsWhereAllMembersAreSelected()
            throws Exception {
        GamePlayerEntry e1 = entry("e1", "g1", "Alice");
        GamePlayerEntry e2 = entry("e2", "g2", "Bob");
        ConsolidatedPlayerGroup grp1 = new ConsolidatedPlayerGroup(
                "grp1", "Alice", Collections.singletonList(e1));
        ConsolidatedPlayerGroup grp2 = new ConsolidatedPlayerGroup(
                "grp2", "Bob", Collections.singletonList(e2));
        injectPlayerGroups(Arrays.asList(grp1, grp2));

        viewModel.toggleGroupSelection(grp1); // select only grp1

        List<ConsolidatedPlayerGroup> fullySelected = viewModel.getFullySelectedGroups();
        assertEquals(1, fullySelected.size());
        assertEquals("grp1", fullySelected.get(0).getGroupId());
    }

    @Test
    public void gamePointCorrection_appliesEqualDecreaseAndIncrease() throws Exception {
        ConsolidatedPlayerGroup alice = new ConsolidatedPlayerGroup(
                "grp1", "Alice", Collections.singletonList(entry("e1", "g1", "Alice")));
        ConsolidatedPlayerGroup bob = new ConsolidatedPlayerGroup(
                "grp2", "Bob", Collections.singletonList(entry("e2", "g1", "Bob")));
        injectPlayerGroups(Arrays.asList(alice, bob));

        assertTrue(viewModel.applyTransfer("grp1", "grp2", 25, "Score correction"));

        assertEquals(-25, alice.getNetAdjustment(), 0.001);
        assertEquals(25, bob.getNetAdjustment(), 0.001);
        assertEquals(0, alice.getNetAdjustment() + bob.getNetAdjustment(), 0.001);
        assertEquals(1, viewModel.getBalanceAdjustments().getValue().size());
    }

    @Test
    public void deletingGamePointCorrection_restoresBothPlayers() throws Exception {
        ConsolidatedPlayerGroup alice = new ConsolidatedPlayerGroup(
                "grp1", "Alice", Collections.singletonList(entry("e1", "g1", "Alice")));
        ConsolidatedPlayerGroup bob = new ConsolidatedPlayerGroup(
                "grp2", "Bob", Collections.singletonList(entry("e2", "g1", "Bob")));
        injectPlayerGroups(Arrays.asList(alice, bob));
        viewModel.applyTransfer("grp1", "grp2", 25, "");
        String correctionId = viewModel.getBalanceAdjustments().getValue()
                .get(0).getAdjustmentId();

        viewModel.deleteAdjustment(correctionId);

        assertEquals(0, alice.getNetAdjustment(), 0.001);
        assertEquals(0, bob.getNetAdjustment(), 0.001);
        assertTrue(viewModel.getBalanceAdjustments().getValue().isEmpty());
    }

    // ── applyTransfer validation and side effects ─────────────────────────────

    @Test
    public void applyTransfer_rejectsInvalidRequestsWithoutChangingBalances() throws Exception {
        ConsolidatedPlayerGroup alice = group("grp1", "Alice", entry("e1", "g1", "Alice"));
        ConsolidatedPlayerGroup bob = group("grp2", "Bob", entry("e2", "g1", "Bob"));
        injectPlayerGroups(Arrays.asList(alice, bob));

        assertFalse(viewModel.applyTransfer("grp1", "grp2", 0, null));
        assertFalse(viewModel.applyTransfer("grp1", "grp2", -5, null));
        assertFalse(viewModel.applyTransfer("grp1", "grp2", Double.NaN, null));
        assertFalse(viewModel.applyTransfer("grp1", "grp2", Double.POSITIVE_INFINITY, null));
        assertFalse(viewModel.applyTransfer(null, "grp2", 5, null));
        assertFalse(viewModel.applyTransfer("grp1", "", 5, null));
        assertFalse(viewModel.applyTransfer("grp1", "grp1", 5, null));
        assertFalse(viewModel.applyTransfer("grp1", "missing", 5, null));

        assertEquals(0, alice.getNetAdjustment(), 0);
        assertEquals(0, bob.getNetAdjustment(), 0);
        assertTrue(viewModel.getBalanceAdjustments().getValue().isEmpty());
    }

    @Test
    public void applyTransfer_recordsTrimmedReasonAndClearsSelection() throws Exception {
        ConsolidatedPlayerGroup alice = group("grp1", "Alice", entry("e1", "g1", "Alice"));
        ConsolidatedPlayerGroup bob = group("grp2", "Bob", entry("e2", "g1", "Bob"));
        injectPlayerGroups(Arrays.asList(alice, bob));
        viewModel.toggleGroupSelection(alice);
        viewModel.toggleGroupSelection(bob);

        viewModel.applyTransfer("grp2", "grp1", 12.5, "  missed round  ");
        viewModel.applyTransfer("grp1", "grp2", 2.5, null);

        List<BalanceAdjustment> adjustments = viewModel.getBalanceAdjustments().getValue();
        assertEquals(2, adjustments.size());
        assertEquals("missed round", adjustments.get(0).getReason());
        assertEquals("Bob", adjustments.get(0).getFromName());
        assertEquals("Alice", adjustments.get(0).getToName());
        assertEquals("", adjustments.get(1).getReason());
        assertEquals(10, alice.getNetAdjustment(), 1e-9);
        assertEquals(-10, bob.getNetAdjustment(), 1e-9);
        assertEquals(0, viewModel.getSelectedEntryCount());
    }

    @Test
    public void deleteAdjustment_ignoresUnknownIds() throws Exception {
        ConsolidatedPlayerGroup alice = group("grp1", "Alice", entry("e1", "g1", "Alice"));
        ConsolidatedPlayerGroup bob = group("grp2", "Bob", entry("e2", "g1", "Bob"));
        injectPlayerGroups(Arrays.asList(alice, bob));
        viewModel.applyTransfer("grp1", "grp2", 8, "");

        viewModel.deleteAdjustment("not-an-adjustment");
        viewModel.deleteAdjustment(null);

        assertEquals(-8, alice.getNetAdjustment(), 1e-9);
        assertEquals(1, viewModel.getBalanceAdjustments().getValue().size());
    }

    // ── transfer defaults follow selection order ──────────────────────────────

    @Test
    public void defaultTransferDirection_followsOrderGroupsWereSelected() throws Exception {
        ConsolidatedPlayerGroup alice = group("grp1", "Alice", entry("e1", "g1", "Alice"));
        ConsolidatedPlayerGroup bob = group("grp2", "Bob", entry("e2", "g1", "Bob"));
        injectPlayerGroups(Arrays.asList(alice, bob));

        viewModel.toggleGroupSelection(bob);
        viewModel.toggleGroupSelection(alice);

        assertTrue(viewModel.canTransferBetweenSelected());
        assertEquals("grp2", viewModel.getDefaultTransferFromGroup().getGroupId());
        assertEquals("grp1", viewModel.getDefaultTransferToGroup().getGroupId());

        viewModel.toggleGroupSelection(bob);
        viewModel.toggleGroupSelection(bob);

        assertEquals("grp1", viewModel.getDefaultTransferFromGroup().getGroupId());
        assertEquals("grp2", viewModel.getDefaultTransferToGroup().getGroupId());
    }

    @Test
    public void transferNeedsExactlyTwoFullySelectedGroups() throws Exception {
        ConsolidatedPlayerGroup alice = group("grp1", "Alice", entry("e1", "g1", "Alice"));
        ConsolidatedPlayerGroup bob = group("grp2", "Bob", entry("e2", "g1", "Bob"));
        ConsolidatedPlayerGroup cara = group("grp3", "Cara", entry("e3", "g1", "Cara"));
        injectPlayerGroups(Arrays.asList(alice, bob, cara));

        viewModel.toggleGroupSelection(alice);
        assertFalse(viewModel.canTransferBetweenSelected());
        assertNull(viewModel.getDefaultTransferFromGroup());
        assertNull(viewModel.getDefaultTransferToGroup());

        viewModel.toggleGroupSelection(bob);
        viewModel.toggleGroupSelection(cara);
        assertFalse(viewModel.canTransferBetweenSelected());
        assertNull(viewModel.getDefaultTransferFromGroup());
    }

    // ── selected names / merge / unlink ───────────────────────────────────────

    @Test
    public void getSelectedEntryNames_listsSelectedMembersInGroupOrder() throws Exception {
        ConsolidatedPlayerGroup first = group("grp1", "Alice",
                entry("e1", "g1", "Alice"), entry("e2", "g2", "Ali"));
        ConsolidatedPlayerGroup second = group("grp2", "Bob", entry("e3", "g1", "Bob"));
        injectPlayerGroups(Arrays.asList(first, second));

        viewModel.toggleGroupSelection(second);
        viewModel.toggleGroupSelection(first);

        assertEquals(Arrays.asList("Alice", "Ali", "Bob"), viewModel.getSelectedEntryNames());
    }

    @Test
    public void mergeSelectedPlayers_linksSelectionAndRequiresMappingReconfirmation() throws Exception {
        ConsolidatedPlayerGroup zed = group("grp1", "Zed", entry("e1", "g1", "Zed"));
        ConsolidatedPlayerGroup zeddy = group("grp2", "Zeddy", entry("e2", "g2", "Zeddy"));
        ConsolidatedPlayerGroup bob = group("grp3", "Bob", entry("e3", "g1", "Bob"));
        injectPlayerGroups(Arrays.asList(zed, zeddy, bob));
        viewModel.confirmMappings();
        viewModel.toggleGroupSelection(zed);
        viewModel.toggleGroupSelection(zeddy);

        viewModel.mergeSelectedPlayers("Zed Combined");

        List<ConsolidatedPlayerGroup> groups = viewModel.getPlayerGroups().getValue();
        assertEquals(2, groups.size());
        assertEquals("Bob", groups.get(0).getDisplayName());
        assertEquals("Zed Combined", groups.get(1).getDisplayName());
        assertEquals(2, groups.get(1).getMembers().size());
        assertFalse(viewModel.areMappingsConfirmed());
        assertEquals(0, viewModel.getSelectedEntryCount());
    }

    @Test
    public void mergeSelectedPlayers_needsAtLeastTwoSelectedEntries() throws Exception {
        ConsolidatedPlayerGroup zed = group("grp1", "Zed", entry("e1", "g1", "Zed"));
        ConsolidatedPlayerGroup bob = group("grp2", "Bob", entry("e2", "g1", "Bob"));
        injectPlayerGroups(Arrays.asList(zed, bob));
        viewModel.toggleGroupSelection(zed);

        viewModel.mergeSelectedPlayers("Anything");

        assertEquals(2, viewModel.getPlayerGroups().getValue().size());
        assertEquals(1, viewModel.getSelectedEntryCount());
    }

    @Test
    public void unlinkSelectedGroup_splitsMembersAndSharesTheirAdjustment() throws Exception {
        ConsolidatedPlayerGroup linked = group("grp1", "Alice",
                entry("e1", "g1", "Alice"), entry("e2", "g2", "Ali"));
        linked.setNetAdjustment(30);
        injectPlayerGroups(Collections.singletonList(linked));
        viewModel.toggleGroupSelection(linked);

        viewModel.unlinkSelectedGroup();

        List<ConsolidatedPlayerGroup> groups = viewModel.getPlayerGroups().getValue();
        assertEquals(2, groups.size());
        assertEquals("Ali", groups.get(0).getDisplayName());
        assertEquals("Alice", groups.get(1).getDisplayName());
        assertEquals(15, groups.get(0).getNetAdjustment(), 1e-9);
        assertEquals(15, groups.get(1).getNetAdjustment(), 1e-9);
        assertEquals(0, viewModel.getSelectedEntryCount());
    }

    @Test
    public void unlinkSelectedGroup_doesNothingWithoutAMultiMemberSelection() throws Exception {
        ConsolidatedPlayerGroup linked = group("grp1", "Alice",
                entry("e1", "g1", "Alice"), entry("e2", "g2", "Ali"));
        injectPlayerGroups(Collections.singletonList(linked));

        viewModel.unlinkSelectedGroup();

        assertEquals(1, viewModel.getPlayerGroups().getValue().size());
        assertNull(viewModel.getSelectedGroupForUnlink());
    }

    // ── refresh / reset ───────────────────────────────────────────────────────

    @Test
    public void refreshConsolidation_isSkippedBeforeConsolidationStarts() {
        viewModel.toggleGameSelection("g1");

        assertEquals(PlayerConsolidationViewModel.RefreshOutcome.SKIPPED,
                viewModel.refreshConsolidationFromLatestGames(
                        Collections.singletonList(gameItem("g1")), true));
    }

    @Test
    public void resetConsolidation_rebuildsGroupsAndDiscardsCorrections() throws Exception {
        ConsolidatedPlayerGroup alice = group("grp1", "Alice", entry("e1", "g1", "Alice"));
        ConsolidatedPlayerGroup bob = group("grp2", "Bob", entry("e2", "g1", "Bob"));
        injectPlayerGroups(Arrays.asList(alice, bob));
        viewModel.applyTransfer("grp1", "grp2", 4, "");
        viewModel.confirmMappings();

        viewModel.resetConsolidation(Arrays.asList(
                gameWithPlayers("g7", "Zoe", "Yan"), gameItem(null)));

        List<ConsolidatedPlayerGroup> groups = viewModel.getPlayerGroups().getValue();
        assertEquals(2, groups.size());
        assertEquals("Yan", groups.get(0).getDisplayName());
        assertEquals("Zoe", groups.get(1).getDisplayName());
        assertEquals(0, groups.get(0).getNetAdjustment(), 0);
        assertTrue(viewModel.getBalanceAdjustments().getValue().isEmpty());
        assertFalse(viewModel.areMappingsConfirmed());
        assertEquals(Collections.singleton("g7"), viewModel.getSelectedGameIds().getValue());
    }

    @Test
    public void resetConsolidation_skipsNullGames() {
        viewModel.resetConsolidation(Arrays.asList(
                gameWithPlayers("g7", "Zoe"), null, gameWithPlayers("g8", "Yan")));

        List<ConsolidatedPlayerGroup> groups = viewModel.getPlayerGroups().getValue();
        assertEquals(2, groups.size());
        assertEquals("Yan", groups.get(0).getDisplayName());
        assertEquals("Zoe", groups.get(1).getDisplayName());
        assertEquals(new HashSet<>(Arrays.asList("g7", "g8")),
                viewModel.getSelectedGameIds().getValue());
    }

    private static ConsolidatedPlayerGroup group(
            String groupId, String name, GamePlayerEntry... members) {
        return new ConsolidatedPlayerGroup(groupId, name, Arrays.asList(members));
    }

    private static GameItem gameWithPlayers(String id, String... names) {
        GameItem item = gameItem(id);
        item.setGamePointFactor("1");
        item.setBoardAdjustmentPercentage("0");
        item.setBoardPoints("0");
        List<Player> players = new ArrayList<>();
        for (String name : names) {
            players.add(new Player(name, Collections.singletonList(5), 1));
        }
        item.setPlayers(players);
        return item;
    }
}
