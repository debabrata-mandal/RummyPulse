package com.example.rummypulse.data.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;

import android.content.Context;

import androidx.room.Room;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.example.rummypulse.data.GameData;
import com.example.rummypulse.data.Player;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.gson.Gson;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Drives the real {@link GameOperationRepository} against an in-memory Room database.
 *
 * <p>The production singleton is bound to the app's on-disk queue, so each test builds a private
 * repository instance through reflection and swaps its database for an in-memory one. Paths that
 * cancel or schedule WorkManager jobs, or clear the app's SharedPreferences, are not exercised so
 * the signed-in user's real queue and preferences are never touched. Every {@code enqueue} test
 * seeds an IN_FLIGHT operation first, which keeps the repository from scheduling a sync worker.
 */
@RunWith(AndroidJUnit4.class)
public class GameOperationRepositoryTest {
    private static final long TIMEOUT_SECONDS = 10;
    private static final long GENERATION = 7;
    private static final Gson GSON = new Gson();

    private Context context;
    private GameOperationDatabase database;
    private GameOperationDao dao;
    private GameOperationRepository repository;
    private ExecutorService repositoryExecutor;
    private String gameId;

    @Before
    public void createRepository() throws Exception {
        context = ApplicationProvider.getApplicationContext();
        database = Room.inMemoryDatabaseBuilder(context, GameOperationDatabase.class)
                .allowMainThreadQueries()
                .build();
        dao = database.operations();

        Constructor<GameOperationRepository> constructor =
                GameOperationRepository.class.getDeclaredConstructor(Context.class);
        constructor.setAccessible(true);
        repository = constructor.newInstance(context);
        Field databaseField = GameOperationRepository.class.getDeclaredField("database");
        databaseField.setAccessible(true);
        databaseField.set(repository, database);
        Field executorField = GameOperationRepository.class.getDeclaredField("executor");
        executorField.setAccessible(true);
        repositoryExecutor = (ExecutorService) executorField.get(repository);

        gameId = "repo-test-" + UUID.randomUUID();
    }

    @After
    public void closeRepository() throws Exception {
        repositoryExecutor.shutdown();
        repositoryExecutor.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        database.close();
    }

    // ---- helpers ----

    private static Player player(String playerId, String name, String userId) {
        Player player = new Player(name, new ArrayList<>(), null);
        player.setPlayerId(playerId);
        player.setUserId(userId);
        return player;
    }

    private static GameData game(Player... players) {
        GameData data = new GameData();
        data.setGamePointFactor(1.0);
        data.setPlayers(new ArrayList<>(Arrays.asList(players)));
        data.setNumPlayers(players.length);
        return data;
    }

    private static GameData mappedPair() {
        return game(player("p1", "Alice", "u1"), player("p2", "Bob", "u2"));
    }

    private static List<String> playerIds(GameData data) {
        List<String> ids = new ArrayList<>();
        for (Player player : data.getPlayers()) ids.add(player.getPlayerId());
        return ids;
    }

    private static Player playerById(GameData data, String playerId) {
        for (Player player : data.getPlayers()) {
            if (playerId.equals(player.getPlayerId())) return player;
        }
        return null;
    }

    private static Map<String, Integer> scores(Object... pairs) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) map.put((String) pairs[i], (Integer) pairs[i + 1]);
        return map;
    }

    private PendingGameOperation insertOp(
            long editGeneration,
            String playerId,
            GameOperationType type,
            GameOperationPayload payload,
            GameOperationStatus status) {
        PendingGameOperation operation = new PendingGameOperation(
                UUID.randomUUID().toString(), gameId, editGeneration, playerId,
                dao.nextSequence(gameId), type.name(), GSON.toJson(payload), status.name(),
                0, null, System.currentTimeMillis());
        dao.insertOperation(operation);
        return operation;
    }

    /** An in-flight no-op reorder keeps syncableOperationCount above zero, so enqueue never schedules. */
    private void seedInFlightOperation() {
        insertOp(GENERATION, null, GameOperationType.SET_PLAYER_ORDER,
                GameOperationPayload.order(Arrays.asList("p1", "p2")),
                GameOperationStatus.IN_FLIGHT);
    }

    private String signedInOwner() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        assumeTrue("Requires a signed-in Firebase user on the device", user != null);
        dao.upsertQueueOwner(new QueueOwnerEntity(user.getUid()));
        return user.getUid();
    }

    private void assumeNoLegacyDrafts() {
        assumeTrue("Legacy draft preferences hold recoverable games",
                context.getSharedPreferences("round_score_drafts", Context.MODE_PRIVATE)
                        .getAll().isEmpty()
                && context.getSharedPreferences("pending_round_scores", Context.MODE_PRIVATE)
                        .getAll().isEmpty());
    }

    /** Waits for every task already queued on the repository's single-thread executor. */
    private void drainExecutor() throws Exception {
        repositoryExecutor.submit(() -> { }).get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    private static final class Outcome {
        GameData data;
        String error;
    }

    private interface CallbackCall {
        void run(GameOperationRepository.Callback callback);
    }

    private Outcome await(CallbackCall call) throws InterruptedException {
        Outcome outcome = new Outcome();
        CountDownLatch latch = new CountDownLatch(1);
        call.run(new GameOperationRepository.Callback() {
            @Override
            public void onStored(GameData projected) {
                outcome.data = projected;
                latch.countDown();
            }

            @Override
            public void onError(String message) {
                outcome.error = message;
                latch.countDown();
            }
        });
        assertTrue("Repository callback timed out", latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        return outcome;
    }

    private Outcome enqueue(long generation, GameData state, GameOperationType type,
            String playerId, GameOperationPayload payload) throws InterruptedException {
        return await(callback -> repository.enqueue(
                gameId, generation, state, type, playerId, payload, callback));
    }

    private GameData stored(Outcome outcome) {
        assertNull("Unexpected error: " + outcome.error, outcome.error);
        assertNotNull(outcome.data);
        return outcome.data;
    }

    private String loadDraft(long generation) throws InterruptedException {
        AtomicReference<String> result = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        repository.loadRoundDraft(gameId, generation, draft -> {
            result.set(draft);
            latch.countDown();
        });
        assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        return result.get();
    }

    private boolean hasDraft(long generation) throws InterruptedException {
        AtomicReference<Boolean> result = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        repository.hasRoundDraft(gameId, generation, exists -> {
            result.set(exists);
            latch.countDown();
        });
        assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        return result.get();
    }

    private boolean hasPendingWork() throws InterruptedException {
        AtomicReference<Boolean> result = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        repository.hasPendingWork(pending -> {
            result.set(pending);
            latch.countDown();
        });
        assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        return result.get();
    }

    private String[] awaitIdle(long timeoutMs) throws InterruptedException {
        String[] result = new String[2];
        CountDownLatch latch = new CountDownLatch(1);
        repository.awaitIdle(gameId, timeoutMs, (ready, reason) -> {
            result[0] = String.valueOf(ready);
            result[1] = reason;
            latch.countDown();
        });
        assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        return result;
    }

    // ---- queue ownership (no Firebase required) ----

    @Test
    public void blankUidNeverOwnsTheQueue() {
        dao.upsertSnapshot(new GameSnapshotEntity(gameId, "{}", 1, GENERATION, 1));

        assertFalse(repository.ownsQueueBlocking(null));
        assertFalse(repository.ownsQueueBlocking("   "));

        assertNull(dao.getQueueOwner());
        assertNotNull("A rejected claim must not wipe snapshots", dao.getSnapshot(gameId));
    }

    @Test
    public void matchingOwnerKeepsSnapshotsAndQueuedWork() {
        dao.upsertQueueOwner(new QueueOwnerEntity("owner"));
        dao.upsertSnapshot(new GameSnapshotEntity(gameId, "{}", 3, GENERATION, 1));
        insertOp(GENERATION, null, GameOperationType.UPDATE_SCORE,
                new GameOperationPayload(), GameOperationStatus.PENDING);

        assertTrue(repository.ownsQueueBlocking("owner"));

        assertEquals(3, dao.getSnapshot(gameId).revision);
        assertEquals(1, repository.activeOperationCountBlocking(gameId));
    }

    @Test
    public void foreignOwnerWithQueuedOperationsIsRejectedWithoutSideEffects() {
        dao.upsertQueueOwner(new QueueOwnerEntity("original"));
        dao.upsertSnapshot(new GameSnapshotEntity(gameId, "{}", 3, GENERATION, 1));
        insertOp(GENERATION, null, GameOperationType.UPDATE_SCORE,
                new GameOperationPayload(), GameOperationStatus.BLOCKED);

        assertFalse(repository.ownsQueueBlocking("intruder"));

        assertEquals("original", dao.getQueueOwner().uid);
        assertNotNull(dao.getSnapshot(gameId));
        assertEquals(1, dao.blockedOperationCount(gameId));
    }

    @Test
    public void foreignOwnerWithOnlyARoundDraftIsRejected() {
        dao.upsertQueueOwner(new QueueOwnerEntity("original"));
        dao.upsertRoundDraft(new RoundScoreDraftEntity(gameId, GENERATION, "draft", 1));

        assertFalse(repository.ownsQueueBlocking("intruder"));

        assertEquals("original", dao.getQueueOwner().uid);
        assertEquals("draft", dao.getRoundDraft(gameId, GENERATION).serializedDraft);
    }

    @Test
    public void unownedQueueWithRecoverableWorkRequiresMatchingSavedEditor() {
        dao.upsertRoundDraft(new RoundScoreDraftEntity(gameId, GENERATION, "draft", 1));

        // No editorUid_<gameId> entry exists for this freshly generated game ID.
        assertFalse(repository.ownsQueueBlocking("someone"));

        assertNull(dao.getQueueOwner());
        assertEquals("draft", dao.getRoundDraft(gameId, GENERATION).serializedDraft);
    }

    @Test
    public void unownedQueueIsClaimedWhenSavedEditorMatchesEveryRecoverableGame() {
        assumeNoLegacyDrafts();
        android.content.SharedPreferences editAccess =
                context.getSharedPreferences("RummyPulse_EditAccess", Context.MODE_PRIVATE);
        String key = "editorUid_" + gameId;
        insertOp(GENERATION, null, GameOperationType.UPDATE_SCORE,
                new GameOperationPayload(), GameOperationStatus.PENDING);
        dao.upsertSnapshot(new GameSnapshotEntity(gameId, "{}", 3, GENERATION, 1));
        try {
            editAccess.edit().putString(key, "editor").commit();

            assertFalse(repository.ownsQueueBlocking("someone-else"));
            assertNull(dao.getQueueOwner());

            assertTrue(repository.ownsQueueBlocking("editor"));
            assertEquals("editor", dao.getQueueOwner().uid);
            assertEquals("Queued work survives the claim", 1, dao.activeOperationCount(gameId));
            assertNull("Claiming drops cached snapshots", dao.getSnapshot(gameId));
        } finally {
            editAccess.edit().remove(key).commit();
        }
    }

    @Test
    public void unownedEmptyQueueIsClaimedAndStaleSnapshotsAreDropped() {
        assumeNoLegacyDrafts();
        dao.upsertSnapshot(new GameSnapshotEntity(gameId, "{}", 3, GENERATION, 1));

        assertTrue(repository.ownsQueueBlocking("new-user"));

        assertEquals("new-user", dao.getQueueOwner().uid);
        assertNull(dao.getSnapshot(gameId));
    }

    @Test
    public void foreignOwnerWithoutRecoverableWorkIsReplaced() {
        assumeNoLegacyDrafts();
        dao.upsertQueueOwner(new QueueOwnerEntity("previous"));
        dao.upsertSnapshot(new GameSnapshotEntity(gameId, "{}", 3, GENERATION, 1));

        assertTrue(repository.ownsQueueBlocking("next"));

        assertEquals("next", dao.getQueueOwner().uid);
        assertNull("Previous account's cached game must not leak", dao.getSnapshot(gameId));
    }

    @Test
    public void hasPendingWorkReflectsDraftsAndOperationsButNotSnapshots() throws Exception {
        assumeNoLegacyDrafts();
        dao.upsertSnapshot(new GameSnapshotEntity(gameId, "{}", 3, GENERATION, 1));
        assertFalse(hasPendingWork());

        dao.upsertRoundDraft(new RoundScoreDraftEntity(gameId, GENERATION, "draft", 1));
        assertTrue(hasPendingWork());

        dao.deleteAllRoundDrafts();
        insertOp(GENERATION, null, GameOperationType.UPDATE_SCORE,
                new GameOperationPayload(), GameOperationStatus.BLOCKED);
        assertTrue(hasPendingWork());
    }

    // ---- round drafts (signed-in owner) ----

    @Test
    public void roundDraftsRoundTripPerEditGeneration() throws Exception {
        signedInOwner();
        repository.saveRoundDraft(gameId, 1, "first");
        repository.saveRoundDraft(gameId, 2, "second");
        repository.saveRoundDraft(gameId, 1, "first-updated");

        assertEquals("first-updated", loadDraft(1));
        assertEquals("second", loadDraft(2));
        assertNull(loadDraft(3));
        assertTrue(hasDraft(1));
        assertFalse(hasDraft(3));

        repository.deleteRoundDraft(gameId, 1);

        assertNull(loadDraft(1));
        assertFalse(hasDraft(1));
        assertEquals("second", loadDraft(2));
    }

    @Test
    public void foreignOwnedQueueHidesAndProtectsDrafts() throws Exception {
        signedInOwner();
        dao.upsertQueueOwner(new QueueOwnerEntity("someone-else-" + UUID.randomUUID()));
        dao.upsertRoundDraft(new RoundScoreDraftEntity(gameId, 1, "theirs", 1));

        assertNull(loadDraft(1));
        assertTrue("Unknown draft state must be treated as present", hasDraft(99));

        repository.saveRoundDraft(gameId, 2, "mine");
        repository.deleteRoundDraft(gameId, 1);
        drainExecutor();

        assertNull(dao.getRoundDraft(gameId, 2));
        assertEquals("theirs", dao.getRoundDraft(gameId, 1).serializedDraft);
    }

    // ---- acknowledged snapshots ----

    @Test
    public void acknowledgedSnapshotNeverMovesToAnOlderRevision() throws Exception {
        signedInOwner();
        repository.saveAcknowledgedSnapshot(gameId, mappedPair(), 5, GENERATION);
        drainExecutor();
        assertEquals(5, dao.getSnapshot(gameId).revision);

        repository.saveAcknowledgedSnapshot(
                gameId, game(player("stale", "Old", "u9")), 3, GENERATION);
        drainExecutor();
        GameData afterStale = GSON.fromJson(dao.getSnapshot(gameId).snapshotJson, GameData.class);
        assertEquals(5, dao.getSnapshot(gameId).revision);
        assertEquals(Arrays.asList("p1", "p2"), playerIds(afterStale));

        repository.saveAcknowledgedSnapshot(
                gameId, game(player("p2", "Bob", "u2")), 5, GENERATION + 1);
        drainExecutor();
        GameSnapshotEntity sameRevision = dao.getSnapshot(gameId);
        assertEquals(GENERATION + 1, sameRevision.editGeneration);
        assertEquals(Arrays.asList("p2"),
                playerIds(GSON.fromJson(sameRevision.snapshotJson, GameData.class)));
    }

    // ---- projection ----

    @Test
    public void offlineSnapshotLoadRejectsMissingOrMismatchedState() throws Exception {
        signedInOwner();
        assertEquals("No offline game snapshot is available on this device.",
                await(cb -> repository.loadOfflineProjectedSnapshot(gameId, GENERATION, cb)).error);

        dao.upsertSnapshot(new GameSnapshotEntity(
                gameId, GSON.toJson(mappedPair()), 2, GENERATION, 1));
        assertEquals("The offline game belongs to a different edit session.",
                await(cb -> repository.loadOfflineProjectedSnapshot(
                        gameId, GENERATION + 1, cb)).error);

        insertOp(GENERATION - 1, null, GameOperationType.SET_PLAYER_ORDER,
                GameOperationPayload.order(Arrays.asList("p2", "p1")),
                GameOperationStatus.PENDING);
        assertEquals("Pending edits belong to a different edit session.",
                await(cb -> repository.loadOfflineProjectedSnapshot(gameId, GENERATION, cb)).error);
    }

    @Test
    public void offlineSnapshotReplaysActiveOperationsInSequenceOrder() throws Exception {
        signedInOwner();
        dao.upsertSnapshot(new GameSnapshotEntity(
                gameId, GSON.toJson(mappedPair()), 2, GENERATION, 1));
        insertOp(GENERATION, null, GameOperationType.SET_PLAYER_ORDER,
                GameOperationPayload.order(Arrays.asList("p2", "p1")),
                GameOperationStatus.IN_FLIGHT);
        insertOp(GENERATION, null, GameOperationType.UPDATE_SCORE,
                GameOperationPayload.scores(1, scores("p1", 10, "p2", 0)),
                GameOperationStatus.PENDING);
        insertOp(GENERATION, null, GameOperationType.UPDATE_SCORE,
                GameOperationPayload.scores(1, scores("p1", 40)),
                GameOperationStatus.BLOCKED);

        GameData projected = stored(await(
                cb -> repository.loadOfflineProjectedSnapshot(gameId, GENERATION, cb)));

        assertEquals(Arrays.asList("p2", "p1"), playerIds(projected));
        assertEquals("Later sequence wins, including blocked work",
                Integer.valueOf(40), playerById(projected, "p1").getScores().get(0));
        assertEquals(Integer.valueOf(0), playerById(projected, "p2").getScores().get(0));
    }

    @Test
    public void projectPendingStartsFromServerDataOnlyWhenNoSnapshotExists() throws Exception {
        signedInOwner();
        insertOp(GENERATION, "p2", GameOperationType.UNMAP_USER,
                new GameOperationPayload(), GameOperationStatus.PENDING);

        GameData fromServer = stored(await(
                cb -> repository.projectPending(gameId, mappedPair(), cb)));
        assertEquals("Alice", playerById(fromServer, "p1").getName());
        assertEquals("Unknown", playerById(fromServer, "p2").getName());
        assertNull(playerById(fromServer, "p2").getUserId());

        GameData snapshot = game(player("p1", "Snapshot Alice", "u1"),
                player("p2", "Bob", "u2"));
        dao.upsertSnapshot(new GameSnapshotEntity(gameId, GSON.toJson(snapshot), 4, GENERATION, 1));
        GameData fromSnapshot = stored(await(
                cb -> repository.projectPending(gameId, mappedPair(), cb)));
        assertEquals("Snapshot Alice", playerById(fromSnapshot, "p1").getName());
        assertEquals("Unknown", playerById(fromSnapshot, "p2").getName());
    }

    @Test
    public void projectPendingRefusesQueueOwnedByAnotherAccount() throws Exception {
        signedInOwner();
        dao.upsertQueueOwner(new QueueOwnerEntity("someone-else-" + UUID.randomUUID()));
        insertOp(GENERATION, null, GameOperationType.UPDATE_SCORE,
                new GameOperationPayload(), GameOperationStatus.PENDING);

        Outcome outcome = await(cb -> repository.projectPending(gameId, mappedPair(), cb));

        assertNull(outcome.data);
        assertEquals("Pending edits belong to another account.", outcome.error);
    }

    @Test
    public void pendingPlayerIdsCollectEveryPlayerReferencedByActiveOperations() throws Exception {
        signedInOwner();
        insertOp(GENERATION, "p3", GameOperationType.DELETE_PLAYER,
                new GameOperationPayload(), GameOperationStatus.BLOCKED);
        insertOp(GENERATION, null, GameOperationType.SET_PLAYER_ORDER,
                GameOperationPayload.order(Arrays.asList("p1", "p2")),
                GameOperationStatus.PENDING);
        insertOp(GENERATION, null, GameOperationType.UPDATE_SCORE,
                GameOperationPayload.scores(1, scores("p4", 3)), GameOperationStatus.IN_FLIGHT);
        insertOp(GENERATION, "p6", GameOperationType.TRANSFER_MAPPING,
                GameOperationPayload.transfer("p5", "u5", "Eve"), GameOperationStatus.PENDING);
        dao.insertOperation(new PendingGameOperation("other-game-op", "other-" + gameId,
                GENERATION, "p9", 1, GameOperationType.DELETE_PLAYER.name(), "{}",
                GameOperationStatus.PENDING.name(), 0, null, 1));

        AtomicReference<Set<String>> result = new AtomicReference<>();
        CountDownLatch latch = new CountDownLatch(1);
        repository.loadPendingPlayerIds(gameId, ids -> {
            result.set(ids);
            latch.countDown();
        });
        assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));

        assertEquals(new HashSet<>(Arrays.asList("p1", "p2", "p3", "p4", "p5", "p6")),
                result.get());
    }

    // ---- enqueue ----

    @Test
    public void enqueueSeedsSnapshotFromFallbackAndAppendsNextSequence() throws Exception {
        signedInOwner();
        seedInFlightOperation();

        GameData projected = stored(enqueue(GENERATION, mappedPair(),
                GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(1, scores("p1", 10, "p2", 20))));

        assertEquals(Integer.valueOf(20), playerById(projected, "p2").getScores().get(0));
        GameSnapshotEntity snapshot = dao.getSnapshot(gameId);
        assertEquals(0, snapshot.revision);
        assertEquals(GENERATION, snapshot.editGeneration);
        assertTrue("Snapshot keeps the unprojected fallback",
                GSON.fromJson(snapshot.snapshotJson, GameData.class)
                        .getPlayers().get(1).getScores().isEmpty());
        List<PendingGameOperation> active = dao.getActiveOperations(gameId);
        assertEquals(2, active.size());
        PendingGameOperation added = active.get(1);
        assertEquals(2, added.sequence);
        assertEquals(GameOperationType.UPDATE_SCORE, added.operationType());
        assertEquals(GameOperationStatus.PENDING, added.operationStatus());
        assertEquals(GENERATION, added.editGeneration);
        assertNull(added.playerId);
    }

    @Test
    public void enqueueMergesScoresForTheSameRoundAndQueuesNewRoundsSeparately()
            throws Exception {
        signedInOwner();
        seedInFlightOperation();

        stored(enqueue(GENERATION, mappedPair(), GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(1, scores("p1", 10, "p2", 20))));
        GameData merged = stored(enqueue(GENERATION, mappedPair(),
                GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(1, scores("p2", 25))));

        assertEquals(2, dao.activeOperationCount(gameId));
        GameOperationPayload payload = GSON.fromJson(
                dao.getActiveOperations(gameId).get(1).payloadJson, GameOperationPayload.class);
        assertEquals(scores("p1", 10, "p2", 25), payload.scoresByPlayerId);
        assertEquals(Integer.valueOf(10), playerById(merged, "p1").getScores().get(0));
        assertEquals(Integer.valueOf(25), playerById(merged, "p2").getScores().get(0));

        GameData nextRound = stored(enqueue(GENERATION, mappedPair(),
                GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(2, scores("p1", 5, "p2", 0))));

        List<PendingGameOperation> active = dao.getActiveOperations(gameId);
        assertEquals(3, active.size());
        assertEquals(3, active.get(2).sequence);
        assertEquals(Integer.valueOf(5), playerById(nextRound, "p1").getScores().get(1));
        assertEquals(Integer.valueOf(25), playerById(nextRound, "p2").getScores().get(0));
    }

    @Test
    public void enqueueReplacesThePendingPlayerOrderInsteadOfAppending() throws Exception {
        signedInOwner();
        seedInFlightOperation();

        GameData first = stored(enqueue(GENERATION, mappedPair(),
                GameOperationType.SET_PLAYER_ORDER, null,
                GameOperationPayload.order(Arrays.asList("p2", "p1"))));
        assertEquals(Arrays.asList("p2", "p1"), playerIds(first));
        String firstOperationId = dao.getActiveOperations(gameId).get(1).operationId;

        GameData second = stored(enqueue(GENERATION, mappedPair(),
                GameOperationType.SET_PLAYER_ORDER, null,
                GameOperationPayload.order(Arrays.asList("p1", "p2"))));

        List<PendingGameOperation> active = dao.getActiveOperations(gameId);
        assertEquals(2, active.size());
        assertEquals(firstOperationId, active.get(1).operationId);
        assertEquals(Arrays.asList("p1", "p2"),
                GSON.fromJson(active.get(1).payloadJson, GameOperationPayload.class).playerOrder);
        assertEquals(Arrays.asList("p1", "p2"), playerIds(second));
    }

    @Test
    public void reorderAfterAQueuedAddIsAppendedSoItRunsAfterThePlayerExists()
            throws Exception {
        signedInOwner();
        seedInFlightOperation();

        stored(enqueue(GENERATION, mappedPair(), GameOperationType.SET_PLAYER_ORDER, null,
                GameOperationPayload.order(Arrays.asList("p2", "p1"))));
        stored(enqueue(GENERATION, mappedPair(), GameOperationType.ADD_PLAYER, "p3",
                GameOperationPayload.player(player("p3", "Cara", "u3"))));

        GameData reordered = stored(enqueue(GENERATION, mappedPair(),
                GameOperationType.SET_PLAYER_ORDER, null,
                GameOperationPayload.order(Arrays.asList("p3", "p2", "p1"))));

        assertEquals(Arrays.asList("p3", "p2", "p1"), playerIds(reordered));
        List<PendingGameOperation> active = dao.getActiveOperations(gameId);
        assertEquals(4, active.size());
        assertEquals(Arrays.asList("p2", "p1"),
                GSON.fromJson(active.get(1).payloadJson, GameOperationPayload.class).playerOrder);
        assertEquals(GameOperationType.ADD_PLAYER, active.get(2).operationType());
        assertEquals(GameOperationType.SET_PLAYER_ORDER, active.get(3).operationType());
    }

    @Test
    public void scoreForAPlayerAddedAfterQueuedScoresIsAppendedAfterTheAdd()
            throws Exception {
        signedInOwner();
        seedInFlightOperation();

        stored(enqueue(GENERATION, mappedPair(), GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(1, scores("p1", 10, "p2", 20))));
        stored(enqueue(GENERATION, mappedPair(), GameOperationType.ADD_PLAYER, "p3",
                GameOperationPayload.player(player("p3", "Cara", "u3"))));

        GameData projected = stored(enqueue(GENERATION, mappedPair(),
                GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(1, scores("p3", 30))));

        assertEquals(Integer.valueOf(10), playerById(projected, "p1").getScores().get(0));
        assertEquals(Integer.valueOf(30), playerById(projected, "p3").getScores().get(0));
        List<PendingGameOperation> active = dao.getActiveOperations(gameId);
        assertEquals(4, active.size());
        assertEquals(scores("p1", 10, "p2", 20), GSON.fromJson(
                active.get(1).payloadJson, GameOperationPayload.class).scoresByPlayerId);
        assertEquals(GameOperationType.ADD_PLAYER, active.get(2).operationType());
        assertEquals(scores("p3", 30), GSON.fromJson(
                active.get(3).payloadJson, GameOperationPayload.class).scoresByPlayerId);
    }

    @Test
    public void deletingAPlayerWhoseAddIsStillPendingCancelsBothOperations() throws Exception {
        signedInOwner();
        seedInFlightOperation();

        GameData withNewPlayer = stored(enqueue(GENERATION, mappedPair(),
                GameOperationType.ADD_PLAYER, "p3",
                GameOperationPayload.player(player("p3", "Cara", "u3"))));
        assertEquals(Arrays.asList("p1", "p2", "p3"), playerIds(withNewPlayer));
        assertEquals(2, dao.activeOperationCount(gameId));

        GameData withoutNewPlayer = stored(enqueue(GENERATION, mappedPair(),
                GameOperationType.DELETE_PLAYER, "p3", new GameOperationPayload()));

        assertEquals(Arrays.asList("p1", "p2"), playerIds(withoutNewPlayer));
        List<PendingGameOperation> active = dao.getActiveOperations(gameId);
        assertEquals(1, active.size());
        assertEquals(GameOperationStatus.IN_FLIGHT, active.get(0).operationStatus());
    }

    @Test
    public void deletingAnAcknowledgedPlayerIsQueued() throws Exception {
        signedInOwner();
        seedInFlightOperation();

        GameData projected = stored(enqueue(GENERATION, mappedPair(),
                GameOperationType.DELETE_PLAYER, "p2", new GameOperationPayload()));

        assertEquals(Arrays.asList("p1"), playerIds(projected));
        assertEquals(1, projected.getNumPlayers());
        PendingGameOperation queued = dao.getActiveOperations(gameId).get(1);
        assertEquals(GameOperationType.DELETE_PLAYER, queued.operationType());
        assertEquals("p2", queued.playerId);
    }

    @Test
    public void enqueueFromAnotherEditGenerationIsRejectedAndRolledBack() throws Exception {
        signedInOwner();
        seedInFlightOperation();

        Outcome outcome = enqueue(GENERATION + 1, mappedPair(),
                GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(1, scores("p1", 10, "p2", 20)));

        assertEquals("Pending edits belong to an earlier edit session"
                + " and must be recovered first.", outcome.error);
        assertEquals(1, dao.activeOperationCount(gameId));
        assertNull("Snapshot creation must roll back with the rejected operation",
                dao.getSnapshot(gameId));
    }

    @Test
    public void enqueueThatCannotBeProjectedIsRolledBack() throws Exception {
        signedInOwner();
        seedInFlightOperation();
        GameData unmapped = game(player("p1", "Alice", "u1"), player("p2", "Unknown", null));

        Outcome outcome = enqueue(GENERATION, unmapped, GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(1, scores("p1", 10, "p2", 20)));

        assertEquals("Every player must have a unique app profile before entering scores.",
                outcome.error);
        assertEquals(1, dao.activeOperationCount(gameId));
        assertNull(dao.getSnapshot(gameId));
    }

    @Test
    public void enqueueRefusesQueueOwnedByAnotherAccount() throws Exception {
        signedInOwner();
        dao.upsertQueueOwner(new QueueOwnerEntity("someone-else-" + UUID.randomUUID()));
        seedInFlightOperation();

        Outcome outcome = enqueue(GENERATION, mappedPair(), GameOperationType.UPDATE_SCORE,
                null, GameOperationPayload.scores(1, scores("p1", 10, "p2", 20)));

        assertEquals("Sign in with the original editor account to recover pending edits.",
                outcome.error);
        assertEquals(1, dao.activeOperationCount(gameId));
    }

    // ---- idle checks ----

    @Test
    public void awaitIdleIsReadyWhenNothingIsQueued() throws Exception {
        signedInOwner();

        String[] result = awaitIdle(1000);

        assertEquals("true", result[0]);
        assertNull(result[1]);
    }

    @Test
    public void awaitIdleTimesOutWhileAnOperationIsInFlight() throws Exception {
        signedInOwner();
        seedInFlightOperation();

        String[] result = awaitIdle(300);

        assertEquals("false", result[0]);
        assertEquals("Changes are still syncing. Keep this game open and retry transfer.",
                result[1]);
        assertEquals("Waiting must not drop queued work", 1, dao.activeOperationCount(gameId));
    }

    @Test
    public void awaitIdleRefusesQueueOwnedByAnotherAccount() throws Exception {
        signedInOwner();
        dao.upsertQueueOwner(new QueueOwnerEntity("someone-else-" + UUID.randomUUID()));
        dao.upsertRoundDraft(new RoundScoreDraftEntity(gameId, GENERATION, "draft", 1));

        String[] result = awaitIdle(1000);

        assertEquals("false", result[0]);
        assertEquals("Sign in with the original editor account to recover pending edits.",
                result[1]);
    }
}
