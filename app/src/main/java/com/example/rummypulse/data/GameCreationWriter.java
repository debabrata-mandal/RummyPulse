package com.example.rummypulse.data;

import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/**
 * Writes a brand-new game: the {@code games_v2} auth document, its {@code gameData_v2} document
 * and the creator's view approval. Shared by "Create game" and "Copy game".
 */
public final class GameCreationWriter {

    private static final String GAME_ID_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
    private static final int GAME_ID_LENGTH = 9;

    private GameCreationWriter() {
    }

    public interface Callback {
        void onSuccess(String gameId);

        void onFailure(Exception error);
    }

    public static final class Request {
        final String requestId;
        final String gameId;
        final String pin;
        final String creatorUserId;
        final String displayName;
        final double gamePointFactor;
        final double boardAdjustmentPercent;
        final Map<String, Map<String, Object>> playersById;
        final List<String> playerOrder;
        final List<String> memberUserIds;

        public Request(
                String requestId,
                String gameId,
                String pin,
                String creatorUserId,
                String displayName,
                double gamePointFactor,
                double boardAdjustmentPercent,
                Map<String, Map<String, Object>> playersById,
                List<String> playerOrder,
                List<String> memberUserIds) {
            this.requestId = requestId;
            this.gameId = gameId;
            this.pin = pin;
            this.creatorUserId = creatorUserId;
            this.displayName = displayName != null ? displayName.trim() : "";
            this.gamePointFactor = gamePointFactor;
            this.boardAdjustmentPercent = boardAdjustmentPercent;
            this.playersById = playersById;
            this.playerOrder = playerOrder;
            this.memberUserIds = memberUserIds;
        }

        public String getGameId() {
            return gameId;
        }
    }

    public static String generateGameId() {
        StringBuilder result = new StringBuilder(GAME_ID_LENGTH);
        Random random = new Random();
        for (int i = 0; i < GAME_ID_LENGTH; i++) {
            result.append(GAME_ID_CHARS.charAt(random.nextInt(GAME_ID_CHARS.length())));
        }
        return result.toString();
    }

    public static void write(Request request, Callback callback) {
        Map<String, Object> initialGameData = new HashMap<>();
        initialGameData.put("numPlayers", request.playersById.size());
        initialGameData.put("gamePointFactor", request.gamePointFactor);
        initialGameData.put("boardAdjustmentPercent", request.boardAdjustmentPercent);
        initialGameData.put("schemaVersion", GameDataSchema.CURRENT_VERSION);
        initialGameData.put("playersById", request.playersById);
        initialGameData.put("playerOrder", request.playerOrder);
        initialGameData.put("createdAt", FieldValue.serverTimestamp());

        Map<String, Object> authData = new HashMap<>();
        authData.put("gameId", request.gameId);
        authData.put("pin", request.pin);
        authData.put("createdAt", FieldValue.serverTimestamp());
        authData.put("creatorUserId", request.creatorUserId);
        authData.put("version", "1.0");
        authData.put("displayName", request.displayName);
        authData.put("pinGeneration", 1L);
        authData.put("activeEditorUserId", request.creatorUserId);
        authData.put("lastEditorUserId", request.creatorUserId);
        authData.put("dashboardGamePointFactor", request.gamePointFactor);
        authData.put("dashboardNumPlayers", request.playersById.size());
        authData.put("dashboardBoardAdjustmentPercent", request.boardAdjustmentPercent);
        authData.put("dashboardGameStatus", "R1");
        authData.put(GameMembership.FIELD, new ArrayList<>(request.memberUserIds));
        authData.put("creationRequestId", request.requestId);
        authData.put("initializationStatus", GameCreationPolicy.INITIALIZATION_PENDING);

        Map<String, Object> gameDataDoc = new HashMap<>();
        gameDataDoc.put("data", initialGameData);
        gameDataDoc.put("lastUpdated", FieldValue.serverTimestamp());
        gameDataDoc.put("version", "2.0");
        gameDataDoc.put("editGeneration", 1L);
        gameDataDoc.put("revision", 1L);

        Map<String, Object> creatorApproval = new HashMap<>();
        creatorApproval.put("gameId", request.gameId);
        creatorApproval.put("userId", request.creatorUserId);
        creatorApproval.put("status", "approved");
        creatorApproval.put("requestedAt", FieldValue.serverTimestamp());
        creatorApproval.put("lastUpdatedAt", FieldValue.serverTimestamp());

        FirebaseFirestore db = FirebaseFirestore.getInstance();
        DocumentReference authRef =
                db.collection(FirestoreCollections.GAMES).document(request.gameId);
        DocumentReference dataRef =
                db.collection(FirestoreCollections.GAME_DATA).document(request.gameId);
        DocumentReference approvalRef =
                db.collection(FirestoreCollections.GAME_VIEW_APPROVALS)
                        .document(GameViewApprovalRepository.documentId(
                                request.gameId, request.creatorUserId));

        // The deployed rules authorize gameData/approval creation by reading the
        // already-existing games_v2 document. Bootstrap that authorization document
        // first, but keep it hidden until the atomic finalization transaction commits.
        db.runTransaction(transaction -> {
                    DocumentSnapshot existing = transaction.get(authRef);
                    if (existing.exists()) {
                        String existingRequest = existing.getString("creationRequestId");
                        if (request.requestId.equals(existingRequest)) {
                            return request.gameId;
                        }
                        throw new IllegalStateException(
                                "Generated game id already exists. Please retry.");
                    }
                    transaction.set(authRef, authData);
                    return request.gameId;
                })
                .addOnSuccessListener(ignored -> finalize(
                        db, request, authRef, dataRef, approvalRef,
                        gameDataDoc, creatorApproval, callback))
                .addOnFailureListener(callback::onFailure);
    }

    private static void finalize(
            FirebaseFirestore db,
            Request request,
            DocumentReference authRef,
            DocumentReference dataRef,
            DocumentReference approvalRef,
            Map<String, Object> gameDataDoc,
            Map<String, Object> creatorApproval,
            Callback callback) {
        db.runTransaction(transaction -> {
                    DocumentSnapshot auth = transaction.get(authRef);
                    if (!auth.exists()
                            || !request.requestId.equals(auth.getString("creationRequestId"))
                            || !request.creatorUserId.equals(auth.getString("creatorUserId"))) {
                        throw new IllegalStateException(
                                "Game initialization ownership changed. Please retry.");
                    }
                    transaction.set(dataRef, gameDataDoc);
                    transaction.set(approvalRef, creatorApproval);
                    transaction.update(authRef, "initializationStatus",
                            GameCreationPolicy.INITIALIZATION_READY);
                    return request.gameId;
                })
                .addOnSuccessListener(callback::onSuccess)
                .addOnFailureListener(callback::onFailure);
    }
}
