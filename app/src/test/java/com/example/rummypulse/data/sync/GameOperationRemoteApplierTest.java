package com.example.rummypulse.data.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import android.text.TextUtils;

import com.example.rummypulse.data.FirestoreCollections;
import com.example.rummypulse.data.GameAuth;
import com.example.rummypulse.data.GameData;
import com.example.rummypulse.data.GameDataSchema;
import com.example.rummypulse.data.GameDataWrapper;
import com.example.rummypulse.data.GameMembership;
import com.example.rummypulse.data.Player;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Transaction;
import com.google.gson.Gson;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Drives the Firestore transaction body against mocked documents so the editor checks, revision
 * bookkeeping, score history and approval side effects can be verified on the JVM.
 */
public class GameOperationRemoteApplierTest {

    private static final String GAME_ID = "G1";
    private static final String EDITOR = "editor-uid";
    private static final String CREATOR = "creator-uid";
    private static final long GENERATION = 3L;
    private static final long STORED_REVISION = 7L;
    private static final Gson GSON = new Gson();

    private MockedStatic<TextUtils> textUtils;
    private FirebaseFirestore db;
    private Transaction transaction;
    private DocumentReference gameRef;
    private DocumentReference dataRef;
    private DocumentSnapshot authSnapshot;
    private DocumentSnapshot dataSnapshot;
    private GameAuth auth;

    @Before
    public void setUp() throws Exception {
        textUtils = mockStatic(TextUtils.class);
        textUtils.when(() -> TextUtils.isEmpty(any())).thenAnswer(invocation -> {
            CharSequence value = invocation.getArgument(0);
            return value == null || value.length() == 0;
        });

        db = mock(FirebaseFirestore.class, RETURNS_DEEP_STUBS);
        transaction = mock(Transaction.class, RETURNS_DEEP_STUBS);
        gameRef = mock(DocumentReference.class);
        dataRef = mock(DocumentReference.class);
        when(db.collection(FirestoreCollections.GAMES).document(GAME_ID)).thenReturn(gameRef);
        when(db.collection(FirestoreCollections.GAME_DATA).document(GAME_ID)).thenReturn(dataRef);

        auth = new GameAuth();
        auth.setCreatorUserId(CREATOR);
        auth.setActiveEditorUserId(EDITOR);
        auth.setPinGeneration(GENERATION);
        authSnapshot = mock(DocumentSnapshot.class);
        when(authSnapshot.exists()).thenReturn(true);
        when(authSnapshot.toObject(GameAuth.class)).thenReturn(auth);
        when(transaction.get(gameRef)).thenReturn(authSnapshot);

        dataSnapshot = mock(DocumentSnapshot.class);
        when(dataSnapshot.exists()).thenReturn(true);
        when(dataSnapshot.toObject(GameDataWrapper.class))
                .thenReturn(new GameDataWrapper(game(), null, "2.0"));
        when(dataSnapshot.getLong("editGeneration")).thenReturn(GENERATION);
        when(dataSnapshot.getLong("revision")).thenReturn(STORED_REVISION);
        when(dataSnapshot.getString("lastOperationId")).thenReturn("previous-op");
        when(transaction.get(dataRef)).thenReturn(dataSnapshot);
    }

    @After
    public void tearDown() {
        textUtils.close();
    }

    private static GameData game() {
        GameData game = new GameData();
        game.setPlayers(new ArrayList<>(Arrays.asList(
                player("p1", "user-a", "Asha", emptyRounds()),
                player("p2", "user-b", "Bala", emptyRounds()))));
        return game;
    }

    private static Player player(String id, String userId, String name, List<Integer> scores) {
        Player player = new Player();
        player.setPlayerId(id);
        player.setUserId(userId);
        player.setName(name);
        player.setScores(scores);
        return player;
    }

    private static List<Integer> emptyRounds() {
        List<Integer> scores = new ArrayList<>();
        for (int round = 0; round < 10; round++) {
            scores.add(-1);
        }
        return scores;
    }

    private static PendingGameOperation operation(
            String operationId, GameOperationType type, String playerId,
            GameOperationPayload payload) {
        return new PendingGameOperation(operationId, GAME_ID, GENERATION, playerId, 1L,
                type.name(), GSON.toJson(payload), GameOperationStatus.PENDING.name(), 0, null,
                0L);
    }

    private static Map<String, Integer> roundScores(int first, int second) {
        Map<String, Integer> scores = new LinkedHashMap<>();
        scores.put("p1", first);
        scores.put("p2", second);
        return scores;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private GameOperationRemoteApplier.Result run(PendingGameOperation operation)
            throws Exception {
        GameOperationRemoteApplier.apply(db, EDITOR, operation);
        ArgumentCaptor<Transaction.Function> body =
                ArgumentCaptor.forClass(Transaction.Function.class);
        verify(db).runTransaction(body.capture());
        return (GameOperationRemoteApplier.Result) body.getValue().apply(transaction);
    }

    private DocumentReference historyRef(int round, String operationId) {
        return db.collection(FirestoreCollections.GAME_SCORE_HISTORY)
                .document(GAME_ID)
                .collection("rounds")
                .document(String.valueOf(round))
                .collection("events")
                .document(operationId);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> capturedSet(DocumentReference ref) {
        ArgumentCaptor<Object> value = ArgumentCaptor.forClass(Object.class);
        verify(transaction).set(eq(ref), value.capture());
        return (Map<String, Object>) value.getValue();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map<String, Object> capturedDashboardUpdate() {
        ArgumentCaptor<Map> value = ArgumentCaptor.forClass(Map.class);
        verify(transaction).update(eq(gameRef), value.capture());
        return (Map<String, Object>) value.getValue();
    }

    private void profile(String userId, String profileName, Boolean hidden, String profileType)
            throws Exception {
        DocumentReference ref = mock(DocumentReference.class);
        when(db.collection(FirestoreCollections.APP_USER).document(userId)).thenReturn(ref);
        DocumentSnapshot snapshot = mock(DocumentSnapshot.class);
        when(snapshot.exists()).thenReturn(true);
        when(snapshot.getString("profileName")).thenReturn(profileName);
        when(snapshot.getBoolean("hidden")).thenReturn(hidden);
        when(snapshot.getString("profileType")).thenReturn(profileType);
        when(snapshot.getString("provider")).thenReturn("google");
        when(transaction.get(ref)).thenReturn(snapshot);
    }

    private DocumentReference approval(String userId, boolean exists) throws Exception {
        DocumentReference ref = mock(DocumentReference.class);
        when(db.collection(FirestoreCollections.GAME_VIEW_APPROVALS)
                .document(GAME_ID + "_" + userId)).thenReturn(ref);
        DocumentSnapshot snapshot = mock(DocumentSnapshot.class);
        when(snapshot.exists()).thenReturn(exists);
        when(transaction.get(ref)).thenReturn(snapshot);
        return ref;
    }

    @Test
    public void roundSaveCommitsNextRevisionWithHistoryAndDashboardSummary() throws Exception {
        GameOperationRemoteApplier.Result result = run(operation("op-1",
                GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(1, roundScores(5, 0))));

        assertEquals(STORED_REVISION + 1, result.revision);
        assertEquals(Integer.valueOf(5),
                GameDataSchema.findPlayer(result.gameData, "p1").getScores().get(0));

        Map<String, Object> document = capturedSet(dataRef);
        assertEquals(STORED_REVISION + 1, document.get("revision"));
        assertEquals("op-1", document.get("lastOperationId"));
        assertEquals(GENERATION, document.get("editGeneration"));

        Map<String, Object> event = capturedSet(historyRef(1, "op-1"));
        assertEquals("ROUND_SAVE", event.get("operationType"));
        assertEquals(roundScores(5, 0), event.get("scoresByPlayerId"));
        assertEquals(Boolean.TRUE, event.get("recoveryComplete"));
        assertEquals(STORED_REVISION, event.get("previousRevision"));
        assertEquals(STORED_REVISION + 1, event.get("committedRevision"));

        Map<String, Object> summary = capturedDashboardUpdate();
        assertEquals("R2", summary.get("dashboardGameStatus"));
        assertEquals(2, summary.get("dashboardNumPlayers"));
        assertEquals(Arrays.asList(CREATOR, EDITOR, "user-a", "user-b"),
                summary.get(GameMembership.FIELD));
    }

    @Test
    public void correctionIsRecordedAsRoundCorrection() throws Exception {
        run(operation("op-2", GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(1, roundScores(3, 9), true)));

        assertEquals("ROUND_CORRECTION", capturedSet(historyRef(1, "op-2")).get("operationType"));
    }

    @Test
    public void alreadyAppliedOperationIsAcknowledgedWithoutWriting() throws Exception {
        when(dataSnapshot.getString("lastOperationId")).thenReturn("op-1");

        GameOperationRemoteApplier.Result result = run(operation("op-1",
                GameOperationType.UPDATE_SCORE, null,
                GameOperationPayload.scores(1, roundScores(5, 0))));

        assertEquals(STORED_REVISION, result.revision);
        verify(transaction, never()).set(any(DocumentReference.class), any());
        verify(transaction, never()).update(any(DocumentReference.class), anyMap());
    }

    @Test
    public void operationFromReplacedEditorIsRejected() throws Exception {
        auth.setActiveEditorUserId("someone-else");

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> run(
                operation("op-1", GameOperationType.UPDATE_SCORE, null,
                        GameOperationPayload.scores(1, roundScores(5, 0)))));

        assertEquals("Edit access changed.", error.getMessage());
        verify(transaction, never()).set(any(DocumentReference.class), any());
    }

    @Test
    public void operationFromOlderEditGenerationIsRejected() throws Exception {
        when(dataSnapshot.getLong("editGeneration")).thenReturn(GENERATION + 1);

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> run(
                operation("op-1", GameOperationType.UPDATE_SCORE, null,
                        GameOperationPayload.scores(1, roundScores(5, 0)))));

        assertEquals("Edit access changed.", error.getMessage());
        verify(transaction, never()).set(any(DocumentReference.class), any());
    }

    @Test
    public void deletedGameIsRejected() throws Exception {
        when(authSnapshot.exists()).thenReturn(false);

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> run(
                operation("op-1", GameOperationType.SET_PLAYER_ORDER, null,
                        GameOperationPayload.order(Arrays.asList("p2", "p1")))));

        assertEquals("Game data is no longer available.", error.getMessage());
    }

    @Test
    public void reorderWritesOnlyGameDataWithoutHistoryOrDashboardUpdate() throws Exception {
        GameOperationRemoteApplier.Result result = run(operation("op-3",
                GameOperationType.SET_PLAYER_ORDER, null,
                GameOperationPayload.order(Arrays.asList("p2", "p1"))));

        assertEquals(Arrays.asList("p2", "p1"), result.gameData.getPlayerOrder());
        verify(transaction, times(1)).set(any(DocumentReference.class), any());
        verify(transaction).set(eq(dataRef), any());
        verify(transaction, never()).update(any(DocumentReference.class), anyMap());
    }

    @Test
    public void mappingUsesCanonicalProfileNameAndMovesApproval() throws Exception {
        profile("user-c", "Chandra", false, null);
        DocumentReference previousApproval = approval("user-b", true);
        DocumentReference newApproval = approval("user-c", false);

        GameOperationRemoteApplier.Result result = run(operation("op-4",
                GameOperationType.MAP_USER, "p2",
                GameOperationPayload.mapping("user-c", "typed name")));

        Player mapped = GameDataSchema.findPlayer(result.gameData, "p2");
        assertEquals("user-c", mapped.getUserId());
        assertEquals("Chandra", mapped.getName());
        verify(transaction).delete(previousApproval);
        assertEquals("approved", capturedSet(newApproval).get("status"));
        assertEquals(Arrays.asList(CREATOR, EDITOR, "user-a", "user-c"),
                capturedDashboardUpdate().get(GameMembership.FIELD));
    }

    @Test
    public void mappingManagedProfileNeverApprovesOrDeletesMissingApproval() throws Exception {
        profile("user-m", "Mona", false, "managed");
        DocumentReference previousApproval = approval("user-b", true);
        DocumentReference managedApproval = approval("user-m", false);

        run(operation("op-5", GameOperationType.MAP_USER, "p2",
                GameOperationPayload.mapping("user-m", "Mona")));

        verify(transaction).delete(previousApproval);
        verify(transaction, never()).delete(managedApproval);
        verify(transaction, never()).set(eq(managedApproval), any());
    }

    @Test
    public void mappingHiddenProfileIsRejected() throws Exception {
        profile("user-h", "Hidden", true, null);

        IllegalStateException error = assertThrows(IllegalStateException.class, () -> run(
                operation("op-6", GameOperationType.MAP_USER, "p2",
                        GameOperationPayload.mapping("user-h", "Hidden"))));

        assertEquals("Select an available player profile before saving.", error.getMessage());
        verify(transaction, never()).set(any(DocumentReference.class), any());
    }

    @Test
    public void midGamePlayerRecordsBackfillHistoryOnlyForScoredRounds() throws Exception {
        profile("user-d", "Deepa", false, null);
        DocumentReference newApproval = approval("user-d", false);
        List<Integer> scores = emptyRounds();
        scores.set(0, 4);
        scores.set(1, 6);

        GameOperationRemoteApplier.Result result = run(operation("op-7",
                GameOperationType.ADD_PLAYER, "p3",
                GameOperationPayload.player(player("p3", "user-d", "typed", scores))));

        assertEquals("Deepa", GameDataSchema.findPlayer(result.gameData, "p3").getName());
        assertEquals("MID_GAME_BACKFILL",
                capturedSet(historyRef(1, "op-7")).get("operationType"));
        assertEquals("MID_GAME_BACKFILL",
                capturedSet(historyRef(2, "op-7")).get("operationType"));
        DocumentReference unscoredRound = historyRef(3, "op-7");
        verify(transaction, never()).set(eq(unscoredRound), any());
        assertEquals("approved", capturedSet(newApproval).get("status"));
        assertEquals(3, capturedDashboardUpdate().get("dashboardNumPlayers"));
    }

    @Test
    public void removingPlayerSnapshotsEveryRoundBeforeDeletion() throws Exception {
        DocumentReference neverCreatedApproval = approval("user-b", false);

        GameOperationRemoteApplier.Result result = run(operation("op-8",
                GameOperationType.DELETE_PLAYER, "p2", new GameOperationPayload()));

        assertEquals(1, result.gameData.getPlayers().size());
        for (int round = 1; round <= 10; round++) {
            Map<String, Object> event = capturedSet(historyRef(round, "op-8"));
            assertEquals("PLAYER_REMOVAL_SNAPSHOT", event.get("operationType"));
            assertEquals(Arrays.asList("p1", "p2"), new ArrayList<>(
                    ((Map<?, ?>) event.get("scoresByPlayerId")).keySet()));
        }
        verify(transaction, never()).delete(neverCreatedApproval);
        assertEquals(1, capturedDashboardUpdate().get("dashboardNumPlayers"));
    }
}
