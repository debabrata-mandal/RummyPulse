package com.example.rummypulse.data.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.database.sqlite.SQLiteConstraintException;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

@RunWith(AndroidJUnit4.class)
public class GameOperationDaoTest {
    private static final String GAME = "game-a";
    private static final String OTHER_GAME = "game-b";

    private GameOperationDatabase database;
    private GameOperationDao dao;

    @Before
    public void createDatabase() {
        Context context = ApplicationProvider.getApplicationContext();
        database = Room.inMemoryDatabaseBuilder(context, GameOperationDatabase.class)
                .allowMainThreadQueries()
                .build();
        dao = database.operations();
    }

    @After
    public void closeDatabase() {
        database.close();
    }

    private static PendingGameOperation op(
            String operationId, String gameId, long sequence, GameOperationStatus status) {
        return op(operationId, gameId, 1, null, sequence,
                GameOperationType.UPDATE_SCORE, "{}", status, 0);
    }

    private static PendingGameOperation op(
            String operationId,
            String gameId,
            long editGeneration,
            String playerId,
            long sequence,
            GameOperationType type,
            String payloadJson,
            GameOperationStatus status,
            int attemptCount) {
        return new PendingGameOperation(
                operationId, gameId, editGeneration, playerId, sequence, type.name(),
                payloadJson, status.name(), attemptCount, null, 1000L + sequence);
    }

    private static List<String> ids(List<PendingGameOperation> operations) {
        List<String> ids = new ArrayList<>();
        for (PendingGameOperation operation : operations) {
            ids.add(operation.operationId);
        }
        return ids;
    }

    private PendingGameOperation find(String gameId, String operationId) {
        for (PendingGameOperation operation : dao.getActiveOperations(gameId)) {
            if (operation.operationId.equals(operationId)) return operation;
        }
        return null;
    }

    // ---- sequence allocation ----

    @Test
    public void nextSequenceStartsAtOneAndIsAllocatedPerGame() {
        assertEquals(1, dao.nextSequence(GAME));
        dao.insertOperation(op("a1", GAME, dao.nextSequence(GAME), GameOperationStatus.PENDING));
        dao.insertOperation(op("a2", GAME, dao.nextSequence(GAME), GameOperationStatus.PENDING));

        assertEquals(3, dao.nextSequence(GAME));
        assertEquals(1, dao.nextSequence(OTHER_GAME));
    }

    @Test
    public void nextSequenceFollowsHighestRemainingSequenceAfterDeletes() {
        dao.insertOperation(op("a1", GAME, 1, GameOperationStatus.PENDING));
        dao.insertOperation(op("a2", GAME, 2, GameOperationStatus.PENDING));
        dao.insertOperation(op("a5", GAME, 5, GameOperationStatus.BLOCKED));

        assertEquals(6, dao.nextSequence(GAME));
        dao.deleteOperation("a1");
        assertEquals("Deleting an earlier op must not rewind the sequence",
                6, dao.nextSequence(GAME));
        dao.deleteOperation("a5");
        assertEquals(3, dao.nextSequence(GAME));
    }

    @Test
    public void insertRejectsDuplicateOperationId() {
        dao.insertOperation(op("dup", GAME, 1, GameOperationStatus.PENDING));
        try {
            dao.insertOperation(op("dup", GAME, 2, GameOperationStatus.PENDING));
            fail("ABORT conflict strategy should reject a duplicate operationId");
        } catch (SQLiteConstraintException expected) {
            // expected
        }
        assertEquals(1, dao.activeOperationCount(GAME));
        assertEquals(1, dao.getActiveOperations(GAME).get(0).sequence);
    }

    @Test
    public void insertRejectsDuplicateSequenceWithinGameButAllowsItAcrossGames() {
        dao.insertOperation(op("a1", GAME, 1, GameOperationStatus.PENDING));
        dao.insertOperation(op("b1", OTHER_GAME, 1, GameOperationStatus.PENDING));
        try {
            dao.insertOperation(op("a1-again", GAME, 1, GameOperationStatus.PENDING));
            fail("Unique (gameId, sequence) index should reject a reused sequence");
        } catch (SQLiteConstraintException expected) {
            // expected
        }
        assertEquals(Arrays.asList("a1"), ids(dao.getActiveOperations(GAME)));
        assertEquals(Arrays.asList("b1"), ids(dao.getActiveOperations(OTHER_GAME)));
    }

    // ---- ordering / filtering ----

    @Test
    public void activeOperationsAreScopedToGameAndOrderedBySequence() {
        dao.insertOperation(op("a3", GAME, 3, GameOperationStatus.BLOCKED));
        dao.insertOperation(op("b1", OTHER_GAME, 1, GameOperationStatus.PENDING));
        dao.insertOperation(op("a1", GAME, 1, GameOperationStatus.IN_FLIGHT));
        dao.insertOperation(op("a2", GAME, 2, GameOperationStatus.PENDING));

        assertEquals(Arrays.asList("a1", "a2", "a3"), ids(dao.getActiveOperations(GAME)));
        assertTrue(dao.getActiveOperations("missing").isEmpty());
    }

    @Test
    public void nextPendingSkipsInFlightAndBlockedOperations() {
        dao.insertOperation(op("a1", GAME, 1, GameOperationStatus.IN_FLIGHT));
        dao.insertOperation(op("a2", GAME, 2, GameOperationStatus.BLOCKED));
        dao.insertOperation(op("a4", GAME, 4, GameOperationStatus.PENDING));
        dao.insertOperation(op("a3", GAME, 3, GameOperationStatus.PENDING));
        dao.insertOperation(op("b0", OTHER_GAME, 0, GameOperationStatus.PENDING));

        assertEquals("a3", dao.getNextPending(GAME).operationId);
        dao.deleteOperation("a3");
        assertEquals("a4", dao.getNextPending(GAME).operationId);
        dao.deleteOperation("a4");
        assertNull(dao.getNextPending(GAME));
    }

    @Test
    public void latestPendingMatchesTypeAndPlayerAndPicksHighestSequence() {
        dao.insertOperation(op("rename-p1-old", GAME, 1, "p1", 1,
                GameOperationType.RENAME_PLAYER, "{\"name\":\"A\"}",
                GameOperationStatus.PENDING, 0));
        dao.insertOperation(op("rename-p2", GAME, 1, "p2", 2,
                GameOperationType.RENAME_PLAYER, "{}", GameOperationStatus.PENDING, 0));
        dao.insertOperation(op("rename-p1-new", GAME, 1, "p1", 3,
                GameOperationType.RENAME_PLAYER, "{\"name\":\"B\"}",
                GameOperationStatus.PENDING, 0));
        dao.insertOperation(op("rename-p1-inflight", GAME, 1, "p1", 4,
                GameOperationType.RENAME_PLAYER, "{}", GameOperationStatus.IN_FLIGHT, 0));
        dao.insertOperation(op("map-p1", GAME, 1, "p1", 5,
                GameOperationType.MAP_USER, "{}", GameOperationStatus.PENDING, 0));
        dao.insertOperation(op("other-game", OTHER_GAME, 1, "p1", 6,
                GameOperationType.RENAME_PLAYER, "{}", GameOperationStatus.PENDING, 0));

        assertEquals("rename-p1-new", dao.getLatestPending(
                GAME, GameOperationType.RENAME_PLAYER.name(), "p1").operationId);
        assertEquals("rename-p2", dao.getLatestPending(
                GAME, GameOperationType.RENAME_PLAYER.name(), "p2").operationId);
        assertNull(dao.getLatestPending(GAME, GameOperationType.RENAME_PLAYER.name(), "p3"));
        assertNull(dao.getLatestPending(GAME, GameOperationType.UNMAP_USER.name(), "p1"));
    }

    @Test
    public void latestPendingWithNullPlayerOnlyMatchesNullPlayerRows() {
        dao.insertOperation(op("score-1", GAME, 1, null, 1,
                GameOperationType.UPDATE_SCORE, "{}", GameOperationStatus.PENDING, 0));
        dao.insertOperation(op("score-player", GAME, 1, "p1", 2,
                GameOperationType.UPDATE_SCORE, "{}", GameOperationStatus.PENDING, 0));

        assertEquals("score-1", dao.getLatestPending(
                GAME, GameOperationType.UPDATE_SCORE.name(), null).operationId);
        assertEquals("score-player", dao.getLatestPending(
                GAME, GameOperationType.UPDATE_SCORE.name(), "p1").operationId);
    }

    // ---- payload / status transitions ----

    @Test
    public void replacePendingPayloadOnlyUpdatesPendingRows() {
        dao.insertOperation(op("pending", GAME, 1, GameOperationStatus.PENDING));
        dao.insertOperation(op("inflight", GAME, 2, GameOperationStatus.IN_FLIGHT));
        dao.insertOperation(op("blocked", GAME, 3, GameOperationStatus.BLOCKED));

        assertEquals(1, dao.replacePendingPayload("pending", "{\"v\":2}"));
        assertEquals(0, dao.replacePendingPayload("inflight", "{\"v\":2}"));
        assertEquals(0, dao.replacePendingPayload("blocked", "{\"v\":2}"));
        assertEquals(0, dao.replacePendingPayload("missing", "{\"v\":2}"));

        assertEquals("{\"v\":2}", find(GAME, "pending").payloadJson);
        assertEquals("{}", find(GAME, "inflight").payloadJson);
        assertEquals("{}", find(GAME, "blocked").payloadJson);
    }

    @Test
    public void updateOperationStateAccumulatesAttemptsAndReplacesLastError() {
        dao.insertOperation(op("a1", GAME, 1, GameOperationStatus.PENDING));

        dao.updateOperationState("a1", GameOperationStatus.IN_FLIGHT.name(), 1, null);
        PendingGameOperation inFlight = find(GAME, "a1");
        assertEquals(GameOperationStatus.IN_FLIGHT, inFlight.operationStatus());
        assertEquals(1, inFlight.attemptCount);

        dao.updateOperationState("a1", GameOperationStatus.PENDING.name(), 0, "timeout");
        dao.updateOperationState("a1", GameOperationStatus.IN_FLIGHT.name(), 1, null);
        dao.updateOperationState("a1", GameOperationStatus.PENDING.name(), 0, "offline");
        PendingGameOperation retried = find(GAME, "a1");
        assertEquals(GameOperationStatus.PENDING, retried.operationStatus());
        assertEquals(2, retried.attemptCount);
        assertEquals("offline", retried.lastError);

        dao.updateOperationState("a1", GameOperationStatus.IN_FLIGHT.name(), 1, null);
        assertNull(find(GAME, "a1").lastError);
    }

    @Test
    public void resetInterruptedOperationsOnlyRequeuesInFlightRowsOfThatGame() {
        dao.insertOperation(op("a1", GAME, 1, GameOperationStatus.IN_FLIGHT));
        dao.insertOperation(op("a2", GAME, 2, GameOperationStatus.BLOCKED));
        dao.insertOperation(op("b1", OTHER_GAME, 1, GameOperationStatus.IN_FLIGHT));

        dao.resetInterruptedOperations(GAME);

        assertEquals(GameOperationStatus.PENDING, find(GAME, "a1").operationStatus());
        assertEquals(GameOperationStatus.BLOCKED, find(GAME, "a2").operationStatus());
        assertEquals(GameOperationStatus.IN_FLIGHT,
                find(OTHER_GAME, "b1").operationStatus());
        assertEquals("a1", dao.getNextPending(GAME).operationId);
    }

    @Test
    public void blockActiveOperationsBlocksSyncableRowsAndKeepsExistingBlockReason() {
        PendingGameOperation alreadyBlocked = op("a3", GAME, 3, GameOperationStatus.BLOCKED);
        alreadyBlocked.lastError = "original";
        dao.insertOperation(op("a1", GAME, 1, GameOperationStatus.PENDING));
        dao.insertOperation(op("a2", GAME, 2, GameOperationStatus.IN_FLIGHT));
        dao.insertOperation(alreadyBlocked);
        dao.insertOperation(op("b1", OTHER_GAME, 1, GameOperationStatus.PENDING));

        dao.blockActiveOperations(GAME, "edit access revoked");

        assertEquals(Arrays.asList("a1", "a2", "a3"), ids(dao.getBlockedOperations(GAME)));
        assertEquals("edit access revoked", find(GAME, "a1").lastError);
        assertEquals("edit access revoked", find(GAME, "a2").lastError);
        assertEquals("original", find(GAME, "a3").lastError);
        assertEquals(0, dao.syncableOperationCount(GAME));
        assertEquals(GameOperationStatus.PENDING, find(OTHER_GAME, "b1").operationStatus());
    }

    @Test
    public void blockOperationBlocksOnlyTheTargetedOperation() {
        dao.insertOperation(op("a1", GAME, 1, GameOperationStatus.IN_FLIGHT));
        dao.insertOperation(op("a2", GAME, 2, GameOperationStatus.PENDING));

        dao.blockOperation("a1", "rejected");

        PendingGameOperation blocked = find(GAME, "a1");
        assertEquals(GameOperationStatus.BLOCKED, blocked.operationStatus());
        assertEquals("rejected", blocked.lastError);
        assertEquals(GameOperationStatus.PENDING, find(GAME, "a2").operationStatus());
        assertEquals(1, dao.blockedOperationCount(GAME));
        assertEquals("a2", dao.getNextPending(GAME).operationId);
    }

    @Test
    public void reviveAndDiscardSplitBlockedOperationsAtTheAttemptLimit() {
        int maxAttempts = 5;
        dao.insertOperation(op("fresh", GAME, 1, null, 1, GameOperationType.UPDATE_SCORE,
                "{}", GameOperationStatus.BLOCKED, 0));
        dao.insertOperation(op("almost", GAME, 1, null, 2, GameOperationType.UPDATE_SCORE,
                "{}", GameOperationStatus.BLOCKED, maxAttempts - 1));
        dao.insertOperation(op("exhausted", GAME, 1, null, 3, GameOperationType.UPDATE_SCORE,
                "{}", GameOperationStatus.BLOCKED, maxAttempts));
        dao.insertOperation(op("way-over", GAME, 1, null, 4, GameOperationType.UPDATE_SCORE,
                "{}", GameOperationStatus.BLOCKED, maxAttempts + 3));
        dao.insertOperation(op("pending-high", GAME, 1, null, 5, GameOperationType.UPDATE_SCORE,
                "{}", GameOperationStatus.PENDING, maxAttempts + 3));
        dao.insertOperation(op("other", OTHER_GAME, 1, null, 1, GameOperationType.UPDATE_SCORE,
                "{}", GameOperationStatus.BLOCKED, maxAttempts));

        assertEquals(2, dao.discardExhaustedOperations(GAME, maxAttempts));
        assertEquals(2, dao.reviveBlockedOperations(GAME, maxAttempts));

        assertEquals(Arrays.asList("fresh", "almost", "pending-high"),
                ids(dao.getActiveOperations(GAME)));
        assertEquals(0, dao.blockedOperationCount(GAME));
        assertEquals(3, dao.syncableOperationCount(GAME));
        assertEquals("Other games must be untouched",
                1, dao.blockedOperationCount(OTHER_GAME));
    }

    @Test
    public void reviveDoesNotRequeueExhaustedOperationsWhenRunFirst() {
        dao.insertOperation(op("exhausted", GAME, 1, null, 1, GameOperationType.UPDATE_SCORE,
                "{}", GameOperationStatus.BLOCKED, 5));

        assertEquals(0, dao.reviveBlockedOperations(GAME, 5));
        assertEquals(GameOperationStatus.BLOCKED, find(GAME, "exhausted").operationStatus());
        assertEquals(1, dao.discardExhaustedOperations(GAME, 5));
        assertEquals(0, dao.activeOperationCount(GAME));
    }

    // ---- counts ----

    @Test
    public void countsDistinguishActiveSyncableAndBlockedPerGame() {
        dao.insertOperation(op("a1", GAME, 1, GameOperationStatus.PENDING));
        dao.insertOperation(op("a2", GAME, 2, GameOperationStatus.IN_FLIGHT));
        dao.insertOperation(op("a3", GAME, 3, GameOperationStatus.BLOCKED));
        dao.insertOperation(op("a4", GAME, 4, GameOperationStatus.BLOCKED));
        dao.insertOperation(op("b1", OTHER_GAME, 1, GameOperationStatus.BLOCKED));

        assertEquals(4, dao.activeOperationCount(GAME));
        assertEquals(2, dao.syncableOperationCount(GAME));
        assertEquals(2, dao.blockedOperationCount(GAME));
        assertEquals(1, dao.activeOperationCount(OTHER_GAME));
        assertEquals(0, dao.syncableOperationCount(OTHER_GAME));
        assertEquals(0, dao.activeOperationCount("missing"));
    }

    @Test
    public void recoverableGameIdsUnionOperationsAndDraftsWithoutDuplicatesOrSnapshots() {
        dao.insertOperation(op("a1", "ops-and-draft", 1, GameOperationStatus.PENDING));
        dao.insertOperation(op("a2", "ops-and-draft", 2, GameOperationStatus.BLOCKED));
        dao.upsertRoundDraft(new RoundScoreDraftEntity("ops-and-draft", 1, "d", 1));
        dao.upsertRoundDraft(new RoundScoreDraftEntity("draft-only", 1, "d", 1));
        dao.upsertRoundDraft(new RoundScoreDraftEntity("draft-only", 2, "d", 1));
        dao.insertOperation(op("c1", "in-flight-only", 1, GameOperationStatus.IN_FLIGHT));
        dao.upsertSnapshot(new GameSnapshotEntity("snapshot-only", "{}", 1, 1, 1));

        List<String> recoverable = dao.getRecoverableGameIds();

        assertEquals(3, recoverable.size());
        assertEquals(new HashSet<>(Arrays.asList("ops-and-draft", "draft-only", "in-flight-only")),
                new HashSet<>(recoverable));
    }

    // ---- snapshots, drafts and owner ----

    @Test
    public void snapshotUpsertReplacesWholeRowPerGame() {
        assertNull(dao.getSnapshot(GAME));
        dao.upsertSnapshot(new GameSnapshotEntity(GAME, "{\"v\":1}", 3, 1, 10));
        dao.upsertSnapshot(new GameSnapshotEntity(OTHER_GAME, "{\"other\":1}", 9, 9, 90));
        dao.upsertSnapshot(new GameSnapshotEntity(GAME, "{\"v\":2}", 2, 4, 20));

        GameSnapshotEntity snapshot = dao.getSnapshot(GAME);
        assertEquals("{\"v\":2}", snapshot.snapshotJson);
        assertEquals("REPLACE does not guard revisions; the repository must", 2, snapshot.revision);
        assertEquals(4, snapshot.editGeneration);
        assertEquals(20, snapshot.updatedAt);
        assertEquals(9, dao.getSnapshot(OTHER_GAME).revision);
    }

    @Test
    public void roundDraftsAreKeyedByGameAndEditGeneration() {
        dao.upsertRoundDraft(new RoundScoreDraftEntity(GAME, 1, "gen1", 10));
        dao.upsertRoundDraft(new RoundScoreDraftEntity(GAME, 2, "gen2", 20));
        dao.upsertRoundDraft(new RoundScoreDraftEntity(OTHER_GAME, 1, "other", 30));
        dao.upsertRoundDraft(new RoundScoreDraftEntity(GAME, 1, "gen1-updated", 40));

        assertEquals("gen1-updated", dao.getRoundDraft(GAME, 1).serializedDraft);
        assertEquals(40, dao.getRoundDraft(GAME, 1).updatedAt);
        assertEquals("gen2", dao.getRoundDraft(GAME, 2).serializedDraft);
        assertNull(dao.getRoundDraft(GAME, 3));

        dao.deleteRoundDraft(GAME, 1);

        assertNull(dao.getRoundDraft(GAME, 1));
        assertEquals("gen2", dao.getRoundDraft(GAME, 2).serializedDraft);
        assertEquals("other", dao.getRoundDraft(OTHER_GAME, 1).serializedDraft);
    }

    @Test
    public void queueOwnerIsASingleReplaceableRow() {
        assertNull(dao.getQueueOwner());
        dao.upsertQueueOwner(new QueueOwnerEntity("uid-1"));
        dao.upsertQueueOwner(new QueueOwnerEntity("uid-2"));

        assertEquals("uid-2", dao.getQueueOwner().uid);
        assertEquals(1, dao.getQueueOwner().id);

        dao.deleteQueueOwner();
        assertNull(dao.getQueueOwner());
    }

    @Test
    public void bulkDeletesOnlyClearTheirOwnTable() {
        dao.upsertSnapshot(new GameSnapshotEntity(GAME, "{}", 1, 1, 1));
        dao.upsertRoundDraft(new RoundScoreDraftEntity(GAME, 1, "d", 1));
        dao.insertOperation(op("a1", GAME, 1, GameOperationStatus.PENDING));
        dao.insertOperation(op("b1", OTHER_GAME, 1, GameOperationStatus.BLOCKED));
        dao.upsertQueueOwner(new QueueOwnerEntity("uid"));

        dao.deleteAllOperations();
        assertEquals(0, dao.activeOperationCount(GAME));
        assertEquals(0, dao.activeOperationCount(OTHER_GAME));
        assertEquals(1, dao.nextSequence(GAME));
        assertEquals("d", dao.getRoundDraft(GAME, 1).serializedDraft);

        dao.deleteAllRoundDrafts();
        assertNull(dao.getRoundDraft(GAME, 1));
        assertEquals(1, dao.getSnapshot(GAME).revision);

        dao.deleteSnapshots();
        assertNull(dao.getSnapshot(GAME));
        assertEquals("uid", dao.getQueueOwner().uid);
        assertTrue(dao.getRecoverableGameIds().isEmpty());
    }
}
