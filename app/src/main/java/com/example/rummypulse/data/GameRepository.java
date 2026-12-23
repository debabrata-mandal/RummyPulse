package com.example.rummypulse.data;

import android.content.Context;
import android.util.Pair;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.AggregateField;
import com.google.firebase.firestore.AggregateSource;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.QuerySnapshot;
import com.google.firebase.firestore.Source;
import com.google.firebase.firestore.WriteBatch;
import com.google.firebase.functions.FirebaseFunctions;
import com.example.rummypulse.ui.home.GameItem;
import com.example.rummypulse.utils.PinUtils;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

public class GameRepository {
    private static GameRepository dashboardInstance;

    /** Shared instance used by Dashboard and Join game so in-memory rows stay in sync. */
    public static synchronized GameRepository getDashboardInstance() {
        if (dashboardInstance == null) {
            dashboardInstance = new GameRepository(true);
        }
        return dashboardInstance;
    }

    private FirebaseFirestore db;
    private final GameViewApprovalRepository viewApprovalRepository;
    private MutableLiveData<List<GameItem>> gameItemsLiveData;
    private MutableLiveData<String> errorLiveData;
    private MutableLiveData<Double> totalApprovedBoardAdjustmentLiveData;
    private MutableLiveData<Integer> approvedGamesCountLiveData;
    private MutableLiveData<List<MonthlyGamePointFactorReport>> reportsSummariesLiveData;
    
    // Firestore listeners for real-time updates (used by Dashboard)
    private com.google.firebase.firestore.ListenerRegistration gamesListener;
    private java.util.Map<String, com.google.firebase.firestore.ListenerRegistration> gameDataListeners = new java.util.HashMap<>();
    
    // Store game items and game IDs order for maintaining consistency
    private java.util.Map<String, GameItem> gameItemsMap = new java.util.HashMap<>();
    private List<String> gameIdsOrder = new ArrayList<>();
    private java.util.Map<String, String> myViewApprovalStatusByGame = new java.util.HashMap<>();
    private com.google.firebase.firestore.ListenerRegistration myViewApprovalsListener;
    /** When JoinGame saves locally, remote refresh must not overwrite until Firestore catches up. */
    private final Map<String, Long> localDashboardUpdatedAtMs = new HashMap<>();
    /** Latest server version accepted for each game, used to reject older snapshots. */
    private final Map<String, com.google.firebase.Timestamp> latestDashboardVersions =
            new HashMap<>();
    /** Invalidates slow auth/photo callbacks when newer game data has already arrived. */
    private final Map<String, Long> dashboardUpdateTokens = new HashMap<>();
    /**
     * Latest {@code games_v2} document per dashboard game, kept current by {@link #gamesListener},
     * so {@code gameData_v2} updates do not each pay for a second read of the same document.
     */
    private final Map<String, DocumentSnapshot> latestAuthSnapshots = new HashMap<>();
    /**
     * Creator photo fallback per user. Dashboard cards prefer the live user directory, so this is
     * fetched at most once per creator instead of on every game update.
     */
    private final Map<String, CreatorProfile> creatorProfilesByUserId = new HashMap<>();
    private Map<String, String> accountDisplayNamesByUserId = new HashMap<>();
    
    // Track seen games
    private Set<String> seenGameIds = new HashSet<>();
    private Context appContext;
    /** False (the default) scopes the dashboard listener to games the user participates in. */
    private boolean showAllGames = false;
    /**
     * Builds rows from the {@code games_v2} dashboard summary alone. Every round save rewrites
     * that summary, so a {@code gameData_v2} listener per game would bill each device a second
     * document, plus its security-rule lookups, on every round without changing the card.
     */
    private final boolean summaryOnly;

    public GameRepository() {
        this(false);
    }

    private GameRepository(boolean summaryOnly) {
        this.summaryOnly = summaryOnly;
        db = FirebaseFirestore.getInstance();
        viewApprovalRepository = new GameViewApprovalRepository();
        gameItemsLiveData = new MutableLiveData<>();
        errorLiveData = new MutableLiveData<>();
        totalApprovedBoardAdjustmentLiveData = new MutableLiveData<>();
        approvedGamesCountLiveData = new MutableLiveData<>();
        reportsSummariesLiveData = new MutableLiveData<>();
    }
    
    /**
     * Set application context
     */
    public void setContext(Context context) {
        this.appContext = context.getApplicationContext();
    }

    public LiveData<List<GameItem>> getGameItems() {
        return gameItemsLiveData;
    }

    public LiveData<String> getError() {
        return errorLiveData;
    }

    /** Supplies public profile names used to render creator/editor attribution by UID. */
    public void setAccountDisplayNames(@Nullable Map<String, String> displayNamesByUserId) {
        accountDisplayNamesByUserId = displayNamesByUserId == null
                ? new HashMap<>() : new HashMap<>(displayNamesByUserId);
        for (GameItem item : gameItemsMap.values()) {
            applyAccountIdentity(item);
        }
        updateGameItemsList();
    }

    public LiveData<Double> getTotalApprovedBoardAdjustment() {
        return totalApprovedBoardAdjustmentLiveData;
    }

    public LiveData<Integer> getApprovedGamesCount() {
        return approvedGamesCountLiveData;
    }

    public LiveData<List<MonthlyGamePointFactorReport>> getReportsSummaries() {
        return reportsSummariesLiveData;
    }

    public boolean isShowingAllGames() {
        return showAllGames;
    }

    /**
     * Switches the dashboard between the games the user participates in and every game.
     *
     * <p>Defaulting to the user's own games is the main dashboard read saving: the listener returns
     * only their games, so only those attract a {@code gameData_v2} listener and only their updates
     * are pushed back.
     */
    public void setShowAllGames(boolean showAll) {
        if (showAllGames == showAll && gamesListener != null) {
            return;
        }
        showAllGames = showAll;
        loadAllGamesWithRealtimeListener();
    }

    /**
     * Load games with a real-time listener (for Dashboard).
     * Honours {@link #setShowAllGames(boolean)}: scoped to the current user's games by default.
     */
    public void loadAllGamesWithRealtimeListener() {
        System.out.println("GameRepository: Setting up real-time listener for games collection");
        startMyViewApprovalsListener();

        // Remove existing listener if any
        if (gamesListener != null) {
            gamesListener.remove();
        }

        String currentUserId = currentUserId();
        boolean scopedToMyGames = !showAllGames && currentUserId != null;
        Query query = db.collection(FirestoreCollections.GAMES);
        if (scopedToMyGames) {
            query = query.whereArrayContains(GameMembership.FIELD, currentUserId);
        }
        query = query.orderBy("createdAt", Query.Direction.DESCENDING);

        gamesListener = query.addSnapshotListener((querySnapshot, error) -> {
                    if (error != null) {
                        System.out.println("GameRepository: Error listening to games collection");
                        if (scopedToMyGames) {
                            // Most likely the composite index is still building. Fall back to the
                            // unfiltered listener so the dashboard is never empty.
                            System.out.println("GameRepository: Falling back to all games");
                            showAllGames = true;
                            loadAllGamesWithRealtimeListener();
                            return;
                        }
                        errorLiveData.setValue("Failed to load games: " + error.getMessage());
                        return;
                    }
                    
                    if (querySnapshot != null) {
                        System.out.println("GameRepository: Real-time update received, found " + querySnapshot.size() + " documents");

                        if (querySnapshot.isEmpty()) {
                            System.out.println("GameRepository: No games found in database");
                            clearGameDataListenersAndResetGameListState();
                            return;
                        }

                        System.out.println("GameRepository: Found " + querySnapshot.size() + " games, seeding dashboard rows");
                        loadGameDataForIdsWithListeners(querySnapshot);
                    }
                });
    }

    private static String currentUserId() {
        com.google.firebase.auth.FirebaseUser user =
                FirebaseAuth.getInstance().getCurrentUser();
        return user == null ? null : user.getUid();
    }

    /**
     * Starts the dashboard listener, running the one-off membership backfill first if needed.
     *
     * <p>Games created before {@code memberUserIds} existed cannot be found by the My Games query,
     * and the repair path that populates the field only sees games that are currently loaded. So on
     * the first run after upgrading we deliberately load every game once, which lets
     * {@link #repairDashboardSummaryIfStale} stamp membership onto each game this user can read,
     * then switch to the scoped listener for all subsequent sessions.
     */
    public void startDashboardListener() {
        String userId = currentUserId();
        if (userId == null) {
            loadAllGamesWithRealtimeListener();
            return;
        }
        if (appContext == null || MembershipBackfill.isComplete(appContext, userId)) {
            loadAllGamesWithRealtimeListener();
            return;
        }
        System.out.println("GameRepository: Running one-time membership backfill");
        showAllGames = true;
        loadAllGamesWithRealtimeListener();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            MembershipBackfill.markComplete(appContext, userId);
            setShowAllGames(false);
        }, MembershipBackfill.SETTLE_DELAY_MS);
    }
    
    /**
     * Load all games with one-time fetch (for Review screen - manual refresh only)
     * This method fetches data once and does not set up real-time listeners.
     * Uses {@link Source#SERVER} first so local persistence cannot keep a deleted last game in the list.
     */
    public void loadAllGames() {
        System.out.println("GameRepository: Fetching games collection (manual refresh, prefer server)");
        com.google.firebase.firestore.Query gamesQuery = db.collection(FirestoreCollections.GAMES)
                .orderBy("createdAt", Query.Direction.ASCENDING);
        gamesQuery.get(Source.SERVER)
                .addOnSuccessListener(this::applyGamesQuerySnapshotForReview)
                .addOnFailureListener(error -> {
                    System.out.println("GameRepository: Server games fetch failed; using fallback");
                    gamesQuery.get()
                            .addOnSuccessListener(this::applyGamesQuerySnapshotForReview)
                            .addOnFailureListener(e2 -> {
                                System.out.println("GameRepository: Error fetching games collection");
                                errorLiveData.setValue("Failed to load games: " + e2.getMessage());
                            });
                });
    }

    private void applyGamesQuerySnapshotForReview(QuerySnapshot querySnapshot) {
        if (querySnapshot == null) {
            return;
        }
        System.out.println("GameRepository: Fetched " + querySnapshot.size() + " documents");
        List<String> gameIds = new ArrayList<>();
        for (DocumentSnapshot document : querySnapshot.getDocuments()) {
            if (GameCreationPolicy.isReady(
                    document.getString("initializationStatus"))) {
                gameIds.add(document.getId());
            }
        }
        if (gameIds.isEmpty()) {
            System.out.println("GameRepository: No games found in database");
            resetGameListStateForEmptyQuery();
            return;
        }
        System.out.println("GameRepository: Found " + gameIds.size() + " game IDs, loading game data");
        loadGameDataForIds(gameIds);
    }
    
    /**
     * Remove listeners when repository is no longer needed
     */
    public void removeListeners() {
        if (gamesListener != null) {
            gamesListener.remove();
            gamesListener = null;
        }
        if (myViewApprovalsListener != null) {
            myViewApprovalsListener.remove();
            myViewApprovalsListener = null;
        }
        // Remove all gameData listeners
        for (com.google.firebase.firestore.ListenerRegistration listener : gameDataListeners.values()) {
            listener.remove();
        }
        gameDataListeners.clear();
        latestAuthSnapshots.clear();
    }

    /** Drops listeners and every in-memory dashboard row so the next account starts clean. */
    public void clearSessionState() {
        removeListeners();
        for (String gameId : new ArrayList<>(gameIdsOrder)) {
            invalidateDashboardUpdates(gameId);
        }
        gameItemsMap.clear();
        gameIdsOrder.clear();
        myViewApprovalStatusByGame.clear();
        localDashboardUpdatedAtMs.clear();
        latestDashboardVersions.clear();
        dashboardUpdateTokens.clear();
        creatorProfilesByUserId.clear();
        seenGameIds.clear();
        showAllGames = false;
        gameItemsLiveData.postValue(new ArrayList<>());
        errorLiveData.postValue(null);
        totalApprovedBoardAdjustmentLiveData.postValue(0.0);
        approvedGamesCountLiveData.postValue(0);
        reportsSummariesLiveData.postValue(new ArrayList<>());
    }

    /**
     * Clears in-memory game list state when the games collection has no documents (one-shot query / Review).
     * Prevents stale in-flight {@link #fetchGameData} callbacks from repopulating the UI from old {@link #gameIdsOrder}.
     */
    private void resetGameListStateForEmptyQuery() {
        for (String gameId : new ArrayList<>(gameIdsOrder)) {
            invalidateDashboardUpdates(gameId);
        }
        gameItemsMap.clear();
        gameIdsOrder.clear();
        latestDashboardVersions.clear();
        gameItemsLiveData.setValue(new ArrayList<>());
    }

    /**
     * Removes per-game listeners and clears state when the realtime games snapshot is empty (Dashboard).
     */
    private void clearGameDataListenersAndResetGameListState() {
        for (String gameId : new ArrayList<>(gameIdsOrder)) {
            invalidateDashboardUpdates(gameId);
        }
        for (com.google.firebase.firestore.ListenerRegistration listener : gameDataListeners.values()) {
            listener.remove();
        }
        gameDataListeners.clear();
        latestAuthSnapshots.clear();
        gameItemsMap.clear();
        gameIdsOrder.clear();
        latestDashboardVersions.clear();
        gameItemsLiveData.setValue(new ArrayList<>());
    }

    /**
     * Load game data with real-time listeners (for Dashboard).
     * Pre-approval behavior: attach a {@code gameData_v2} listener per game; placeholders only on read errors.
     */
    private void loadGameDataForIdsWithListeners(QuerySnapshot gamesSnapshot) {
        List<String> gameIds = new ArrayList<>();
        for (DocumentSnapshot document : gamesSnapshot.getDocuments()) {
            if (GameCreationPolicy.isReady(
                    document.getString("initializationStatus"))) {
                gameIds.add(document.getId());
                latestAuthSnapshots.put(document.getId(), document);
            }
        }

        gameIdsOrder = new ArrayList<>(gameIds);

        java.util.Set<String> currentGameIds = new java.util.HashSet<>(gameIds);
        latestAuthSnapshots.keySet().retainAll(currentGameIds);
        if (summaryOnly) {
            for (String staleGameId : new ArrayList<>(gameItemsMap.keySet())) {
                if (!currentGameIds.contains(staleGameId)) {
                    gameItemsMap.remove(staleGameId);
                    invalidateDashboardUpdates(staleGameId);
                }
            }
            for (DocumentSnapshot document : gamesSnapshot.getDocuments()) {
                if (GameCreationPolicy.isReady(
                        document.getString("initializationStatus"))) {
                    applySummarySnapshotToRow(document);
                }
            }
            updateGameItemsList();
            return;
        }
        java.util.Iterator<java.util.Map.Entry<String, com.google.firebase.firestore.ListenerRegistration>> iterator =
            gameDataListeners.entrySet().iterator();
        while (iterator.hasNext()) {
            java.util.Map.Entry<String, com.google.firebase.firestore.ListenerRegistration> entry = iterator.next();
            if (!currentGameIds.contains(entry.getKey())) {
                entry.getValue().remove();
                iterator.remove();
                gameItemsMap.remove(entry.getKey());
                latestDashboardVersions.remove(entry.getKey());
                invalidateDashboardUpdates(entry.getKey());
                System.out.println("Removed listener and cached game data");
            }
        }

        for (String gameId : gameIds) {
            setupGameDataListener(gameId);
        }
        for (DocumentSnapshot document : gamesSnapshot.getDocuments()) {
            if (GameCreationPolicy.isReady(
                    document.getString("initializationStatus"))) {
                applyAuthSnapshotToRow(document);
            }
        }

        updateGameItemsList();
    }

    /**
     * Refreshes the {@code games_v2}-derived fields of an existing row in place (PIN, title, editor,
     * view-request counts). Score fields stay owned by the {@code gameData_v2} listener, except on
     * restricted placeholders, which can only read the summary on the game document.
     */
    private void applyAuthSnapshotToRow(@NonNull DocumentSnapshot authSnapshot) {
        GameItem item = gameItemsMap.get(authSnapshot.getId());
        if (item == null) {
            return;
        }
        GameAuth auth = authSnapshot.toObject(GameAuth.class);
        if (auth != null) {
            if (auth.getPin() != null) {
                item.setGamePin(auth.getPin());
            }
            item.setGameDisplayName(gameDisplayNameFromAuth(auth));
            applyEditorIdentity(item, auth);
            if (item.getPlayers() == null
                    && !authSnapshot.getMetadata().isFromCache()
                    && !wasRecentlyUpdatedLocally(authSnapshot.getId())) {
                applyDashboardSummaryFromAuth(item, auth);
            }
        }
        applyViewApprovalCountsFromGameSnapshot(authSnapshot, item);
    }

    /**
     * Creates or refreshes a row from {@code games_v2} only. The creator photo is left to the
     * adapter, which resolves it from the shared user directory without a per-game read.
     */
    private void applySummarySnapshotToRow(@NonNull DocumentSnapshot authSnapshot) {
        GameAuth auth = authSnapshot.toObject(GameAuth.class);
        if (auth == null) {
            return;
        }
        String gameId = authSnapshot.getId();
        GameItem item = gameItemsMap.get(gameId);
        if (item == null) {
            item = convertToPlaceholderGameItem(gameId, auth, null);
            gameItemsMap.put(gameId, item);
        } else {
            if (auth.getPin() != null) {
                item.setGamePin(auth.getPin());
            }
            item.setGameDisplayName(gameDisplayNameFromAuth(auth));
            if (auth.getCreatorUserId() != null) {
                item.setCreatorUserId(auth.getCreatorUserId());
            }
            if (auth.getCreatedAt() != null) {
                item.setCreationDateTime(formatTimestamp(auth.getCreatedAt()));
            }
            applyEditorIdentity(item, auth);
            if (DashboardFreshnessPolicy.shouldApplyRemoteSummary(
                    item.getGameStatus(),
                    parsePlayerCount(item.getNumberOfPlayers()),
                    dashboardStatusForDisplay(auth.getDashboardGameStatus()),
                    auth.getDashboardNumPlayers(),
                    wasRecentlyUpdatedLocally(gameId))) {
                applyDashboardSummaryFromAuth(item, auth);
            }
        }
        applyViewApprovalCountsFromGameSnapshot(authSnapshot, item);
    }

    private static int parsePlayerCount(@Nullable String numberOfPlayers) {
        if (numberOfPlayers == null) {
            return 0;
        }
        try {
            return Integer.parseInt(numberOfPlayers.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Runs {@code action} with the cached game document, reading it once only if not yet cached. */
    private void withAuthSnapshot(@NonNull String gameId, @NonNull Consumer<DocumentSnapshot> action) {
        DocumentSnapshot cached = latestAuthSnapshots.get(gameId);
        if (cached != null) {
            action.accept(cached);
            return;
        }
        db.collection(FirestoreCollections.GAMES).document(gameId).get()
                .addOnSuccessListener(snapshot -> {
                    if (snapshot.exists() && gameIdsOrder.contains(gameId)) {
                        latestAuthSnapshots.putIfAbsent(gameId, snapshot);
                    }
                    action.accept(snapshot);
                })
                .addOnFailureListener(e ->
                        System.out.println("Could not load game authorization for dashboard row"));
    }

    /** Runs {@code action} with the creator's photo, reading the user document once per creator. */
    private void withCreatorProfile(@Nullable String creatorUserId,
                                    @NonNull Consumer<CreatorProfile> action) {
        if (creatorUserId == null || creatorUserId.isEmpty()) {
            action.accept(CreatorProfile.EMPTY);
            return;
        }
        CreatorProfile cached = creatorProfilesByUserId.get(creatorUserId);
        if (cached != null) {
            action.accept(cached);
            return;
        }
        db.collection(FirestoreCollections.APP_USER).document(creatorUserId).get()
                .addOnSuccessListener(userDoc -> {
                    CreatorProfile profile = new CreatorProfile(
                            userDoc.exists() ? userDoc.getString("photoUrl") : null,
                            readProfileVersion(userDoc));
                    creatorProfilesByUserId.put(creatorUserId, profile);
                    action.accept(profile);
                })
                .addOnFailureListener(e -> action.accept(CreatorProfile.EMPTY));
    }

    private static final class CreatorProfile {
        static final CreatorProfile EMPTY = new CreatorProfile(null, 0L);

        @Nullable final String photoUrl;
        final long profileVersion;

        CreatorProfile(@Nullable String photoUrl, long profileVersion) {
            this.photoUrl = photoUrl;
            this.profileVersion = profileVersion;
        }
    }

    private boolean hasGameDataAccess(@Nullable GameAuth auth, @NonNull String gameId) {
        if (GameViewApprovalRepository.canBypassViewGate(auth)) {
            return true;
        }
        String status = myViewApprovalStatusByGame.get(gameId);
        return "approved".equalsIgnoreCase(status);
    }

    /**
     * Builds a dashboard card from {@code games_v2} when {@code gameData_v2} is not readable.
     */
    private void ensurePlaceholderForRestrictedUser(DocumentSnapshot authDocument) {
        if (authDocument == null || !authDocument.exists()) {
            return;
        }
        String gameId = authDocument.getId();
        if (!gameIdsOrder.contains(gameId)) {
            return;
        }

        GameAuth auth = authDocument.toObject(GameAuth.class);
        if (auth == null) {
            return;
        }

        GameItem existing = gameItemsMap.get(gameId);
        if (existing != null) {
            applyViewApprovalCountsFromGameSnapshot(authDocument, existing);
            if (existing.getPlayers() != null || wasRecentlyUpdatedLocally(gameId)) {
                updateGameItemsList();
                return;
            }
            if (!authDocument.getMetadata().isFromCache()) {
                applyDashboardSummaryFromAuth(existing, auth);
                updateGameItemsList();
            }
            return;
        }

        putDashboardPlaceholder(gameId, auth, null);
        applyViewApprovalCountsFromGameSnapshot(authDocument, gameItemsMap.get(gameId));

        String creatorUserId = auth.getCreatorUserId();
        if (creatorUserId != null && !creatorUserId.isEmpty()) {
            db.collection(FirestoreCollections.APP_USER)
                    .document(creatorUserId)
                    .get()
                    .addOnSuccessListener(userSnapshot -> {
                        if (!gameIdsOrder.contains(gameId)) {
                            return;
                        }
                        GameItem current = gameItemsMap.get(gameId);
                        if (current == null || current.getPlayers() != null) {
                            return;
                        }
                        applyCreatorProfile(current, userSnapshot);
                        if (current.getCreatorPhotoUrl() != null) {
                            applyViewApprovalCountsFromGameSnapshot(authDocument, current);
                            updateGameItemsList();
                        }
                    });
        }
    }

    private void putDashboardPlaceholder(String gameId, GameAuth auth, String creatorPhotoUrl) {
        if (!gameIdsOrder.contains(gameId)) {
            return;
        }
        GameItem item = convertToPlaceholderGameItem(gameId, auth, creatorPhotoUrl);
        gameItemsMap.put(gameId, item);
        updateGameItemsList();
    }

    private GameItem convertToPlaceholderGameItem(String gameId, GameAuth auth, String creatorPhotoUrl) {
        String pin = auth.getPin() != null ? auth.getPin() : "";
        String creatorUserId = auth.getCreatorUserId();
        String creatorName = accountDisplayName(creatorUserId);
        com.google.firebase.Timestamp createdAt = auth.getCreatedAt();
        String gameDisplayName = gameDisplayNameFromAuth(auth);
        String unknown = "—";

        String gamePointFactorStr = auth.getDashboardGamePointFactor() != null
                ? String.format(Locale.getDefault(), "%.2f", auth.getDashboardGamePointFactor()) : unknown;
        String playersStr = auth.getDashboardNumPlayers() != null
                ? String.valueOf(auth.getDashboardNumPlayers()) : unknown;
        String boardAdjustmentStr = auth.getDashboardBoardAdjustmentPercent() != null
                ? String.format(Locale.getDefault(), "%.0f", auth.getDashboardBoardAdjustmentPercent()) : unknown;
        String gameStatus = dashboardStatusForDisplay(auth.getDashboardGameStatus());

        GameItem gameItem = new GameItem(
                gameId,
                pin,
                unknown,
                gamePointFactorStr,
                formatTimestamp(createdAt),
                gameStatus,
                playersStr,
                boardAdjustmentStr,
                unknown,
                creatorName
        );
        gameItem.setCreatorPhotoUrl(creatorPhotoUrl);
        gameItem.setCreatorUserId(creatorUserId);
        applyEditorIdentity(gameItem, auth);
        gameItem.setGameDisplayName(gameDisplayName != null ? gameDisplayName : "");
        return gameItem;
    }

    /**
     * Loads {@code gameData_v2} for dashboard row refresh (creator/editor/admin).
     * Prefers server data so offline cache cannot revert round/player counts.
     */
    private void refreshDashboardRowFromGameData(String gameId) {
        refreshDashboardRowFromGameData(gameId, false);
    }

    private void refreshDashboardRowFromGameData(
            String gameId, boolean serverOnly) {
        if (gameId == null || gameId.isEmpty()) {
            return;
        }
        com.google.firebase.firestore.DocumentReference ref =
                db.collection(FirestoreCollections.GAME_DATA).document(gameId);
        ref.get(Source.SERVER)
                .addOnSuccessListener(snapshot -> applyGameDataRefreshSnapshot(gameId, snapshot))
                .addOnFailureListener(e -> {
                    if (serverOnly) {
                        errorLiveData.setValue(
                                "Could not refresh the latest game status. Check your connection.");
                        return;
                    }
                    ref.get()
                            .addOnSuccessListener(snapshot ->
                                    applyGameDataRefreshSnapshot(gameId, snapshot))
                            .addOnFailureListener(e2 ->
                                    System.out.println("Dashboard row refresh failed"));
                });
    }

    private void applyGameDataRefreshSnapshot(String gameId, DocumentSnapshot snapshot) {
        if (snapshot == null || !snapshot.exists()) {
            return;
        }
        if (!gameIdsOrder.contains(gameId)) {
            gameIdsOrder.add(0, gameId);
        }
        GameDataWrapper wrapper = snapshot.toObject(GameDataWrapper.class);
        if (wrapper == null || wrapper.getData() == null) {
            return;
        }
        long updateToken = beginDashboardRemoteUpdate(
                gameId, wrapper.getData(), wrapper.getLastUpdated(), snapshot);
        if (updateToken < 0) {
            System.out.println("Skipping stale dashboard server refresh");
            return;
        }
        upgradeDashboardItemFromGameData(
                gameId, wrapper.getData(), wrapper.getLastUpdated(), updateToken);
    }

    private void upgradeDashboardItemFromGameData(String gameId, GameData gameData,
                                                  com.google.firebase.Timestamp fallbackCreatedAt,
                                                  long updateToken) {
        db.collection(FirestoreCollections.GAMES)
                .document(gameId)
                .get()
                .addOnSuccessListener(authSnapshot -> {
                    if (!gameIdsOrder.contains(gameId)
                            || !isDashboardUpdateCurrent(gameId, updateToken)) {
                        return;
                    }
                    GameAuth gameAuth = authSnapshot.toObject(GameAuth.class);
                    String pin = gameAuth != null ? gameAuth.getPin() : "0000";
                    String creatorUserId = gameAuth != null ? gameAuth.getCreatorUserId() : null;
                    String creatorName = accountDisplayName(creatorUserId);
                    String gameDisplayName = gameDisplayNameFromAuth(gameAuth);
                    com.google.firebase.Timestamp createdAt = gameAuth != null && gameAuth.getCreatedAt() != null
                            ? gameAuth.getCreatedAt() : fallbackCreatedAt;

                    Runnable publish = () -> {
                        if (!isDashboardUpdateCurrent(gameId, updateToken)) {
                            return;
                        }
                        GameItem gameItem = applyEditorIdentity(
                                convertToGameItem(gameId, pin, gameData, createdAt,
                                        creatorName, null, creatorUserId, gameDisplayName),
                                gameAuth);
                        if (gameItem != null) {
                            applyViewApprovalCountsFromGameSnapshot(authSnapshot, gameItem);
                            gameItemsMap.put(gameId, gameItem);
                            updateGameItemsList();
                        }
                    };

                    if (creatorUserId != null && !creatorUserId.isEmpty()) {
                        db.collection(FirestoreCollections.APP_USER)
                                .document(creatorUserId)
                                .get()
                                .addOnSuccessListener(userSnapshot -> {
                                    if (!isDashboardUpdateCurrent(gameId, updateToken)) {
                                        return;
                                    }
                                    String creatorPhotoUrl = userSnapshot.exists()
                                            ? userSnapshot.getString("photoUrl") : null;
                                    long creatorProfileVersion = readProfileVersion(userSnapshot);
                                    GameItem gameItem = applyEditorIdentity(
                                            convertToGameItem(gameId, pin, gameData, createdAt,
                                                    creatorName, creatorPhotoUrl, creatorUserId,
                                                    gameDisplayName, creatorProfileVersion),
                                            gameAuth);
                                    if (gameItem != null) {
                                        applyViewApprovalCountsFromGameSnapshot(authSnapshot, gameItem);
                                        gameItemsMap.put(gameId, gameItem);
                                        updateGameItemsList();
                                    }
                                })
                                .addOnFailureListener(e -> publish.run());
                    } else {
                        publish.run();
                    }
                });
    }

    private void applyDashboardSummaryFromAuth(@Nullable GameItem item, @Nullable GameAuth auth) {
        if (item == null || auth == null) {
            return;
        }
        if (auth.getDashboardGamePointFactor() != null) {
            item.setGamePointFactor(String.format(Locale.US, "%.2f", auth.getDashboardGamePointFactor()));
        }
        if (auth.getDashboardNumPlayers() != null) {
            item.setNumberOfPlayers(String.valueOf(auth.getDashboardNumPlayers()));
        }
        if (auth.getDashboardBoardAdjustmentPercent() != null) {
            item.setBoardAdjustmentPercentage(String.format(Locale.US, "%.0f", auth.getDashboardBoardAdjustmentPercent()));
        }
        if (auth.getDashboardGameStatus() != null && !auth.getDashboardGameStatus().trim().isEmpty()) {
            item.setGameStatus(dashboardStatusForDisplay(auth.getDashboardGameStatus()));
        }
        String gameDisplayName = gameDisplayNameFromAuth(auth);
        if (gameDisplayName != null && !gameDisplayName.isEmpty()) {
            item.setGameDisplayName(gameDisplayName);
        }
    }

    /**
     * Keeps {@code games_v2} dashboard summary in sync for users who cannot read {@code gameData_v2}.
     */
    /** Pushes the current in-memory dashboard rows to LiveData observers immediately. */
    public void forcePublishDashboard() {
        updateGameItemsList();
    }

    public void syncDashboardSummaryForGame(@NonNull String gameId, @NonNull GameData gameData) {
        syncDashboardSummaryOnGameDoc(gameId, gameData);
    }

    /**
     * Immediately updates the dashboard card in memory (round badge, stats) after a score save.
     */
    public void updateLocalDashboardFromGameData(@NonNull String gameId, @NonNull GameData gameData) {
        if (gameData == null || gameId.isEmpty()) {
            return;
        }
        int playerCount = resolvePlayerCount(gameData);
        String status = gameData.getGameStatus();
        String gamePointFactorStr = String.format(Locale.US, "%.2f", gameData.getGamePointFactor());
        String boardAdjustmentStr = String.format(Locale.US, "%.0f", gameData.getBoardAdjustmentPercent());
        String totalScoreStr = String.valueOf(gameData.getTotalScore());

        GameItem item = gameItemsMap.get(gameId);
        if (item == null) {
            if (!gameIdsOrder.contains(gameId)) {
                gameIdsOrder.add(0, gameId);
            }
            item = new GameItem(
                    gameId,
                    "",
                    totalScoreStr,
                    gamePointFactorStr,
                    "",
                    status != null ? status : "R1",
                    String.valueOf(playerCount),
                    boardAdjustmentStr,
                    "—",
                    gameData.getPlayers()
            );
            item.setLastEditedAtMillis(System.currentTimeMillis());
            gameItemsMap.put(gameId, item);
        } else {
            GameItem updated = new GameItem(
                    gameId,
                    item.getGamePin() != null ? item.getGamePin() : "",
                    totalScoreStr,
                    gamePointFactorStr,
                    item.getCreationDateTime() != null ? item.getCreationDateTime() : "",
                    status != null ? status : item.getGameStatus(),
                    String.valueOf(playerCount),
                    boardAdjustmentStr,
                    item.getBoardPoints() != null ? item.getBoardPoints() : "—",
                    item.getCreatorName(),
                    gameData.getPlayers()
            );
            updated.setCreatorPhotoUrl(item.getCreatorPhotoUrl());
            updated.setCreatorProfileVersion(item.getCreatorProfileVersion());
            updated.setCreatorUserId(item.getCreatorUserId());
            updated.setEditorName(item.getEditorName());
            updated.setEditorUserId(item.getEditorUserId());
            updated.setGameDisplayName(item.getGameDisplayName());
            updated.setMyViewAccessStatus(item.getMyViewAccessStatus());
            copyViewApprovalCounts(item, updated);
            updated.setLastEditedAtMillis(
                    Math.max(item.getLastEditedAtMillis(), System.currentTimeMillis()));
            gameItemsMap.put(gameId, updated);
        }
        markLocalDashboardUpdated(gameId);
        updateGameItemsList();
    }

    /** Refreshes dashboard rows from {@code gameData_v2} when the user can read it (e.g. after Join). */
    public void refreshCreatorDashboardRows() {
        // Restarting the games_v2 listener already brings summary rows up to date.
        if (summaryOnly || FirebaseAuth.getInstance().getCurrentUser() == null) {
            return;
        }
        for (String gameId : new ArrayList<>(gameIdsOrder)) {
            refreshDashboardRowFromGameData(gameId, true);
        }
    }

    private void markLocalDashboardUpdated(@NonNull String gameId) {
        localDashboardUpdatedAtMs.put(gameId, android.os.SystemClock.elapsedRealtime());
        invalidateDashboardUpdates(gameId);
    }

    private void invalidateDashboardUpdates(@NonNull String gameId) {
        dashboardUpdateTokens.put(
                gameId, dashboardUpdateTokens.getOrDefault(gameId, 0L) + 1L);
    }

    private boolean wasRecentlyUpdatedLocally(@NonNull String gameId) {
        Long localAt = localDashboardUpdatedAtMs.get(gameId);
        return localAt != null
                && android.os.SystemClock.elapsedRealtime() - localAt < 60_000;
    }

    private long beginDashboardRemoteUpdate(
            @NonNull String gameId,
            @NonNull GameData remote,
            @Nullable com.google.firebase.Timestamp remoteVersion,
            @Nullable DocumentSnapshot snapshot) {
        if (!shouldApplyRemoteDashboardGameData(gameId, remote, snapshot)) {
            return -1L;
        }
        com.google.firebase.Timestamp latestVersion =
                latestDashboardVersions.get(gameId);
        if (remoteVersion != null && latestVersion != null
                && compareTimestamps(remoteVersion, latestVersion) < 0) {
            return -1L;
        }
        if (remoteVersion != null && (latestVersion == null
                || compareTimestamps(remoteVersion, latestVersion) > 0)) {
            latestDashboardVersions.put(gameId, remoteVersion);
        }
        long token = dashboardUpdateTokens.getOrDefault(gameId, 0L) + 1L;
        dashboardUpdateTokens.put(gameId, token);
        return token;
    }

    private boolean isDashboardUpdateCurrent(
            @NonNull String gameId, long updateToken) {
        return gameIdsOrder.contains(gameId)
                && dashboardUpdateTokens.getOrDefault(gameId, 0L) == updateToken;
    }

    private static int compareTimestamps(
            @NonNull com.google.firebase.Timestamp left,
            @NonNull com.google.firebase.Timestamp right) {
        int seconds = Long.compare(left.getSeconds(), right.getSeconds());
        return seconds != 0
                ? seconds
                : Integer.compare(left.getNanoseconds(), right.getNanoseconds());
    }

    /**
     * Prevents a stale Firestore snapshot (often still R1 / 2 players) from undoing a fresh local save
     * when the user leaves JoinGame before the async write finishes.
     */
    private boolean shouldApplyRemoteDashboardGameData(@NonNull String gameId,
                                                       @NonNull GameData remote,
                                                       @Nullable DocumentSnapshot snapshot) {
        GameItem local = gameItemsMap.get(gameId);
        if (local == null || local.getPlayers() == null || local.getPlayers().isEmpty()) {
            if (wasRecentlyUpdatedLocally(gameId)) {
                return false;
            }
            return true;
        }

        int localPlayers = local.getPlayers().size();
        int remotePlayers = resolvePlayerCount(remote);
        if (remotePlayers < localPlayers) {
            return false;
        }

        String localStatus = local.getGameStatus();
        String remoteStatus = remote.getGameStatus();
        if (DashboardFreshnessPolicy.isProgressRegression(
                localStatus, remoteStatus)) {
            return false;
        }

        Long localAt = localDashboardUpdatedAtMs.get(gameId);
        if (localAt == null) {
            return true;
        }

        long ageMs = android.os.SystemClock.elapsedRealtime() - localAt;
        if (ageMs > 60_000) {
            return true;
        }

        int localProgress =
                DashboardFreshnessPolicy.progressRank(localStatus);
        int remoteProgress =
                DashboardFreshnessPolicy.progressRank(remoteStatus);

        if (snapshot != null && snapshot.getMetadata().isFromCache() && ageMs < 15_000) {
            if (remotePlayers <= localPlayers && localProgress >= 0
                    && remoteProgress >= 0 && remoteProgress <= localProgress) {
                return false;
            }
        }

        return true;
    }

    private void syncDashboardSummaryOnGameDoc(String gameId, GameData gameData) {
        syncDashboardSummaryOnGameDoc(gameId, gameData, null);
    }

    private void syncDashboardSummaryOnGameDoc(
            String gameId, GameData gameData, @Nullable GameAuth auth) {
        if (gameId == null || gameData == null) {
            return;
        }
        Map<String, Object> summary = new HashMap<>();
        summary.put("dashboardGamePointFactor", gameData.getGamePointFactor());
        summary.put("dashboardNumPlayers", resolvePlayerCount(gameData));
        summary.put("dashboardBoardAdjustmentPercent", gameData.getBoardAdjustmentPercent());
        String status = gameData.getGameStatus();
        summary.put("dashboardGameStatus",
                status != null && !status.trim().isEmpty() ? status.trim() : "R1");
        if (auth != null) {
            summary.put(GameMembership.FIELD, GameMembership.resolve(
                    gameData, auth.getCreatorUserId(), auth.getActiveEditorUserId()));
        }
        db.collection(FirestoreCollections.GAMES)
                .document(gameId)
                .update(summary)
                .addOnFailureListener(e ->
                        System.out.println("Failed to sync dashboard summary"));
    }

    /**
     * Repairs summaries produced by older clients without exposing private game data to restricted
     * dashboard viewers. Only a user already entitled to maintain the game performs the write.
     */
    private void repairDashboardSummaryIfStale(
            @NonNull String gameId,
            @Nullable GameAuth auth,
            @NonNull GameData gameData) {
        if (auth == null) {
            return;
        }
        com.google.firebase.auth.FirebaseUser user =
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return;
        }
        String uid = user.getUid();
        boolean canRepair =
                AppUserRoleSession.getInstance().peekRole() == AppUserRoleSession.Role.ADMIN
                        || uid.equals(auth.getCreatorUserId())
                        || uid.equals(auth.getActiveEditorUserId());
        if (!canRepair) {
            return;
        }

        int playerCount = resolvePlayerCount(gameData);
        String status = gameData.getGameStatus();
        String normalizedStatus = status == null || status.trim().isEmpty()
                ? "R1"
                : status.trim();
        // Also repairs memberUserIds on games created before the My Games filter existed, which is
        // how existing games become discoverable without a separate migration pass.
        boolean membershipStale = !GameMembership.matches(
                auth.getMemberUserIds(),
                GameMembership.resolve(
                        gameData, auth.getCreatorUserId(), auth.getActiveEditorUserId()));
        boolean stale = auth.getDashboardNumPlayers() == null
                || auth.getDashboardNumPlayers() != playerCount
                || auth.getDashboardGamePointFactor() == null
                || Double.compare(auth.getDashboardGamePointFactor(), gameData.getGamePointFactor()) != 0
                || auth.getDashboardBoardAdjustmentPercent() == null
                || Double.compare(auth.getDashboardBoardAdjustmentPercent(), gameData.getBoardAdjustmentPercent()) != 0
                || auth.getDashboardGameStatus() == null
                || !normalizedStatus.equals(auth.getDashboardGameStatus().trim())
                || membershipStale;
        if (stale) {
            syncDashboardSummaryOnGameDoc(gameId, gameData, auth);
        }
    }

    /**
     * Load game data with one-time fetch (for Review screen)
     */
    private void loadGameDataForIds(List<String> gameIds) {
        // Update the game IDs order
        gameIdsOrder = new ArrayList<>(gameIds);

        // Clear previous game items
        gameItemsMap.clear();
        // Push empty list immediately so the UI does not keep the previous LiveData value when all fetches resolve to "missing".
        updateGameItemsList();

        // Fetch game data for each game
        for (String gameId : gameIds) {
            fetchGameData(gameId, false);
        }
    }

    /** Drops a row when server no longer has gameData / games for this id (e.g. deleted while cache still listed it). */
    private void removeStaleGameRowForReview(String gameId) {
        if (gameId == null) {
            return;
        }
        gameItemsMap.remove(gameId);
        updateGameItemsList();
    }

    private void fetchGameData(String gameId, boolean fallBackToFullReload) {
        System.out.println("Fetching game data");
        com.google.firebase.firestore.DocumentReference dataRef = db.collection(FirestoreCollections.GAME_DATA).document(gameId);
        dataRef.get(Source.SERVER)
                .addOnSuccessListener(snapshot -> onGameDataSnapshotForReviewFetch(
                        gameId, snapshot, fallBackToFullReload))
                .addOnFailureListener(error -> {
                    System.out.println("Game data server fetch failed; using fallback");
                    dataRef.get()
                            .addOnSuccessListener(snapshot -> onGameDataSnapshotForReviewFetch(
                                    gameId, snapshot, fallBackToFullReload))
                            .addOnFailureListener(error2 -> {
                                System.out.println("Error fetching game data");
                                if (fallBackToFullReload) loadAllGames();
                            });
                });
    }

    private void refreshReviewGame(String gameId) {
        if (gameId == null || !gameIdsOrder.contains(gameId)) {
            loadAllGames();
            return;
        }
        fetchGameData(gameId, true);
    }

    private void onGameDataSnapshotForReviewFetch(String gameId, DocumentSnapshot documentSnapshot,
            boolean fallBackToFullReload) {
        if (!gameIdsOrder.contains(gameId)) {
            return;
        }
        if (documentSnapshot == null || !documentSnapshot.exists()) {
            System.out.println("Game data document does not exist");
            removeStaleGameRowForReview(gameId);
            return;
        }
        try {
            GameDataWrapper gameDataWrapper = documentSnapshot.toObject(GameDataWrapper.class);
            if (gameDataWrapper == null || gameDataWrapper.getData() == null) {
                removeStaleGameRowForReview(gameId);
                return;
            }
            GameData gameData = gameDataWrapper.getData();
            attachReviewGameAuthFetch(gameId, gameDataWrapper, gameData, fallBackToFullReload);
        } catch (Exception e) {
            System.out.println("Error deserializing game data");
        }
    }

    private void attachReviewGameAuthFetch(String gameId, GameDataWrapper gameDataWrapper,
            GameData gameData, boolean fallBackToFullReload) {
        com.google.firebase.firestore.DocumentReference authRef = db.collection(FirestoreCollections.GAMES).document(gameId);
        authRef.get(Source.SERVER)
                .addOnSuccessListener(authSnapshot -> onAuthSnapshotForReviewFetch(gameId, gameDataWrapper, gameData, authSnapshot))
                .addOnFailureListener(e -> authRef.get()
                        .addOnSuccessListener(authSnapshot -> onAuthSnapshotForReviewFetch(gameId, gameDataWrapper, gameData, authSnapshot))
                        .addOnFailureListener(e2 -> {
                            System.out.println("Error fetching game authorization");
                            if (fallBackToFullReload) loadAllGames();
                        }));
    }

    private void onAuthSnapshotForReviewFetch(String gameId, GameDataWrapper gameDataWrapper, GameData gameData,
                                                DocumentSnapshot authSnapshot) {
        if (!gameIdsOrder.contains(gameId)) {
            return;
        }
        if (authSnapshot == null || !authSnapshot.exists()) {
            removeStaleGameRowForReview(gameId);
            return;
        }
        GameAuth gameAuth = authSnapshot.toObject(GameAuth.class);
        String pin = gameAuth != null ? gameAuth.getPin() : "0000";
        String creatorUserId = gameAuth != null ? gameAuth.getCreatorUserId() : null;
        String creatorName = accountDisplayName(creatorUserId);
        String gameDisplayName = gameDisplayNameFromAuth(gameAuth);

        com.google.firebase.Timestamp createdAt = gameAuth != null ? gameAuth.getCreatedAt() : gameDataWrapper.getLastUpdated();

        if (creatorUserId != null && !creatorUserId.isEmpty()) {
            db.collection(FirestoreCollections.APP_USER)
                    .document(creatorUserId)
                    .get()
                    .addOnSuccessListener(userSnapshot -> {
                        if (!gameIdsOrder.contains(gameId)) {
                            return;
                        }
                        String creatorPhotoUrl = null;
                        long creatorProfileVersion = 0L;
                        if (userSnapshot.exists()) {
                            creatorPhotoUrl = userSnapshot.getString("photoUrl");
                            creatorProfileVersion = readProfileVersion(userSnapshot);
                        }
                        GameItem gameItem = applyEditorIdentity(
                                convertToGameItem(gameId, pin, gameData, createdAt,
                                        creatorName, creatorPhotoUrl, creatorUserId, gameDisplayName,
                                        creatorProfileVersion),
                                gameAuth);
                        putGameItemIfStillInLoad(gameId, gameItem);
                    })
                    .addOnFailureListener(e -> {
                        if (!gameIdsOrder.contains(gameId)) {
                            return;
                        }
                        GameItem gameItem = applyEditorIdentity(
                                convertToGameItem(gameId, pin, gameData, createdAt,
                                        creatorName, null, creatorUserId, gameDisplayName),
                                gameAuth);
                        putGameItemIfStillInLoad(gameId, gameItem);
                    });
        } else {
            GameItem gameItem = applyEditorIdentity(
                    convertToGameItem(gameId, pin, gameData, createdAt,
                            creatorName, null, null, gameDisplayName),
                    gameAuth);
            putGameItemIfStillInLoad(gameId, gameItem);
        }
    }
    
    /**
     * Setup real-time listener for a specific game (for Dashboard)
     */
    private void setupGameDataListener(String gameId) {
        if (summaryOnly) {
            return;
        }
        // If listener already exists, don't create duplicate
        if (gameDataListeners.containsKey(gameId)) {
            System.out.println("Game data listener already exists");
            return;
        }
        
        System.out.println("Setting up real-time game data listener");
        
        com.google.firebase.firestore.ListenerRegistration listener = db.collection(FirestoreCollections.GAME_DATA)
                .document(gameId)
                .addSnapshotListener((documentSnapshot, error) -> {
                    if (error != null) {
                        System.out.println("Error listening to game data");
                        withAuthSnapshot(gameId, authSnapshot -> {
                            if (hasGameDataAccess(authSnapshot.toObject(GameAuth.class), gameId)) {
                                refreshDashboardRowFromGameData(gameId);
                            } else {
                                ensurePlaceholderForRestrictedUser(authSnapshot);
                            }
                        });
                        return;
                    }
                    
                    if (documentSnapshot != null && documentSnapshot.exists()) {
                        try {
                            GameDataWrapper gameDataWrapper = documentSnapshot.toObject(GameDataWrapper.class);
                            if (gameDataWrapper != null && gameDataWrapper.getData() != null) {
                                GameData gameData = gameDataWrapper.getData();
                                long updateToken = beginDashboardRemoteUpdate(
                                        gameId, gameData, gameDataWrapper.getLastUpdated(),
                                        documentSnapshot);
                                if (updateToken < 0) {
                                    System.out.println("Skipping stale dashboard listener snapshot");
                                    return;
                                }
                                withAuthSnapshot(gameId, authSnapshot -> {
                                    if (isDashboardUpdateCurrent(gameId, updateToken)) {
                                        publishListenerRow(gameId, updateToken, gameDataWrapper,
                                                authSnapshot);
                                    }
                                });
                            }
                        } catch (Exception e) {
                            System.out.println("Error deserializing game data");
                        }
                    } else {
                        System.out.println("Game data document does not exist yet");
                    }
                });
        
        gameDataListeners.put(gameId, listener);
    }

    private void publishListenerRow(String gameId, long updateToken,
                                    GameDataWrapper gameDataWrapper, DocumentSnapshot authSnapshot) {
        GameData gameData = gameDataWrapper.getData();
        GameAuth gameAuth = authSnapshot.toObject(GameAuth.class);
        String pin = gameAuth != null ? gameAuth.getPin() : "0000";
        String creatorUserId = gameAuth != null ? gameAuth.getCreatorUserId() : null;
        String creatorName = accountDisplayName(creatorUserId);
        String gameDisplayName = gameDisplayNameFromAuth(gameAuth);
        repairDashboardSummaryIfStale(gameId, gameAuth, gameData);

        // Use createdAt from games collection instead of lastUpdated from gameData collection
        com.google.firebase.Timestamp createdAt = gameAuth != null
                ? gameAuth.getCreatedAt() : gameDataWrapper.getLastUpdated();

        withCreatorProfile(creatorUserId, profile -> {
            if (!isDashboardUpdateCurrent(gameId, updateToken)) {
                return;
            }
            GameItem gameItem = applyEditorIdentity(
                    convertToGameItem(gameId, pin, gameData, createdAt, creatorName,
                            profile.photoUrl, creatorUserId, gameDisplayName,
                            profile.profileVersion),
                    gameAuth);
            if (gameItem != null) {
                applyViewApprovalCountsFromGameSnapshot(authSnapshot, gameItem);
                gameItemsMap.put(gameId, gameItem);
                checkAndNotifyNewGame(gameItem);
                updateGameItemsList();
            }
        });
    }

    /** Ignores late one-shot fetch callbacks after {@link #gameIdsOrder} no longer includes the id. */
    private void putGameItemIfStillInLoad(String gameId, GameItem gameItem) {
        if (gameItem == null || !gameIdsOrder.contains(gameId)) {
            return;
        }
        gameItemsMap.put(gameId, gameItem);
        updateGameItemsList();
    }

    private void applyViewApprovalCountsFromGameSnapshot(@Nullable DocumentSnapshot snapshot,
                                                         @Nullable GameItem item) {
        if (snapshot == null || item == null) {
            return;
        }
        if (!canShowViewApprovalCounts(snapshot)) {
            clearViewApprovalCounts(item);
            return;
        }

        int requested = 0;
        int approved = 0;
        int rejected = 0;
        String creatorUserId = snapshot.getString("creatorUserId");
        Object raw = snapshot.get(GameViewApprovalRepository.PENDING_VIEW_REQUESTS_FIELD);
        if (raw instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> requestsByUser = (Map<String, Object>) raw;
            for (Map.Entry<String, Object> entry : requestsByUser.entrySet()) {
                if (creatorUserId != null && creatorUserId.equals(entry.getKey())) {
                    continue;
                }
                if (!(entry.getValue() instanceof Map)) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> requestData = (Map<String, Object>) entry.getValue();
                Object statusObj = requestData.get("status");
                GameViewApprovalStatus status = GameViewApprovalStatus.fromFirestore(
                        statusObj != null ? String.valueOf(statusObj) : null);
                switch (status) {
                    case APPROVED:
                        approved++;
                        break;
                    case REJECTED:
                        rejected++;
                        break;
                    case REQUESTED:
                    default:
                        requested++;
                        break;
                }
            }
        }
        item.setPendingViewRequestCount(requested);
        item.setApprovedViewRequestCount(approved);
        item.setRejectedViewRequestCount(rejected);
    }

    private boolean canShowViewApprovalCounts(@NonNull DocumentSnapshot snapshot) {
        com.google.firebase.auth.FirebaseUser user =
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return false;
        }
        if (AppUserRoleSession.getInstance().peekRole() == AppUserRoleSession.Role.ADMIN) {
            return true;
        }
        String uid = user.getUid();
        return uid.equals(snapshot.getString("creatorUserId"))
                || uid.equals(snapshot.getString("activeEditorUserId"));
    }

    private static void clearViewApprovalCounts(@NonNull GameItem item) {
        item.setPendingViewRequestCount(0);
        item.setApprovedViewRequestCount(0);
        item.setRejectedViewRequestCount(0);
    }

    private static void copyViewApprovalCounts(@NonNull GameItem from, @NonNull GameItem to) {
        to.setPendingViewRequestCount(from.getPendingViewRequestCount());
        to.setApprovedViewRequestCount(from.getApprovedViewRequestCount());
        to.setRejectedViewRequestCount(from.getRejectedViewRequestCount());
    }
    
    private void updateGameItemsList() {
        applyMyViewAccessStatusToGameItems();
        List<GameItem> gameItems = new ArrayList<>();
        // Maintain the order from gameIdsOrder
        for (String gameId : gameIdsOrder) {
            GameItem item = gameItemsMap.get(gameId);
            if (item != null) {
                gameItems.add(item);
            }
        }
        System.out.println("Updating game items list with " + gameItems.size() + " games");
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            gameItemsLiveData.setValue(gameItems);
        } else {
            gameItemsLiveData.postValue(gameItems);
        }
    }

    private void startMyViewApprovalsListener() {
        com.google.firebase.auth.FirebaseUser user =
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            myViewApprovalStatusByGame.clear();
            return;
        }
        if (myViewApprovalsListener != null) {
            myViewApprovalsListener.remove();
        }
        myViewApprovalsListener = viewApprovalRepository.listenMyViewApprovals(
                user.getUid(),
                statusByGameId -> {
                    Map<String, String> previous = myViewApprovalStatusByGame;
                    myViewApprovalStatusByGame = statusByGameId != null
                            ? new HashMap<>(statusByGameId) : new HashMap<>();
                    if (statusByGameId != null && !summaryOnly) {
                        for (Map.Entry<String, String> entry : statusByGameId.entrySet()) {
                            String gameId = entry.getKey();
                            if (!"approved".equalsIgnoreCase(entry.getValue())) {
                                continue;
                            }
                            String prior = previous != null ? previous.get(gameId) : null;
                            if ("approved".equalsIgnoreCase(prior)) {
                                continue;
                            }
                            setupGameDataListener(gameId);
                            refreshDashboardRowFromGameData(gameId);
                        }
                    }
                    applyMyViewAccessStatusToGameItems();
                    updateGameItemsListWithoutReapply();
                });
    }

    private void applyMyViewAccessStatusToGameItems() {
        com.google.firebase.auth.FirebaseUser user =
                com.google.firebase.auth.FirebaseAuth.getInstance().getCurrentUser();
        boolean isAdmin = AppUserRoleSession.getInstance().peekRole() == AppUserRoleSession.Role.ADMIN;
        String uid = user != null ? user.getUid() : null;
        for (GameItem item : gameItemsMap.values()) {
            if (item == null) {
                continue;
            }
            if (isAdmin || (uid != null && uid.equals(item.getCreatorUserId()))) {
                item.setMyViewAccessStatus(null);
            } else {
                item.setMyViewAccessStatus(myViewApprovalStatusByGame.get(item.getGameId()));
            }
        }
    }

    private void updateGameItemsListWithoutReapply() {
        List<GameItem> gameItems = new ArrayList<>();
        for (String gameId : gameIdsOrder) {
            GameItem item = gameItemsMap.get(gameId);
            if (item != null) {
                gameItems.add(item);
            }
        }
        gameItemsLiveData.postValue(gameItems);
    }

    private static String dashboardStatusForDisplay(@Nullable String status) {
        if (status == null || status.trim().isEmpty()
                || "In Progress".equalsIgnoreCase(status.trim())) {
            return "R1";
        }
        return status.trim();
    }

    private static int resolvePlayerCount(@NonNull GameData gameData) {
        if (gameData.getPlayers() != null && !gameData.getPlayers().isEmpty()) {
            return gameData.getPlayers().size();
        }
        return Math.max(gameData.getNumPlayers(), 0);
    }

    private static String gameDisplayNameFromAuth(GameAuth auth) {
        if (auth == null || auth.getDisplayName() == null) {
            return "";
        }
        return auth.getDisplayName();
    }

    private GameItem applyEditorIdentity(GameItem item, GameAuth auth) {
        if (item != null && auth != null) {
            item.setEditorUserId(auth.getDisplayEditorUserId());
            String activeEditorUserId = auth.getActiveEditorUserId();
            item.setHasActiveEditor(activeEditorUserId != null && !activeEditorUserId.trim().isEmpty());
            applyAccountIdentity(item);
        }
        applyLastEditedAt(item, auth);
        return item;
    }

    /**
     * Keeps the newest known edit time. A pending server timestamp reads as null and a row built
     * from an earlier fetch may lag a local save, so neither may move the time backwards.
     */
    private void applyLastEditedAt(@Nullable GameItem item, @Nullable GameAuth auth) {
        if (item == null) {
            return;
        }
        long newest = item.getLastEditedAtMillis();
        if (auth != null && auth.getLastEditedAt() != null) {
            newest = Math.max(newest, auth.getLastEditedAt().toDate().getTime());
        }
        GameItem existing = item.getGameId() == null ? null : gameItemsMap.get(item.getGameId());
        if (existing != null && existing != item) {
            newest = Math.max(newest, existing.getLastEditedAtMillis());
        }
        item.setLastEditedAtMillis(newest);
    }

    private void applyAccountIdentity(@Nullable GameItem item) {
        if (item == null) {
            return;
        }
        item.setCreatorName(accountDisplayName(item.getCreatorUserId()));
        item.setEditorName(accountDisplayName(item.getEditorUserId()));
    }

    @Nullable
    private String accountDisplayName(@Nullable String userId) {
        if (userId == null) {
            return null;
        }
        String displayName = accountDisplayNamesByUserId.get(userId);
        return displayName == null || displayName.trim().isEmpty() ? null : displayName.trim();
    }

    private GameItem convertToGameItem(
            String gameId,
            String pin,
            GameData gameData,
            com.google.firebase.Timestamp createdAt,
            String creatorName,
            String creatorPhotoUrl,
            String creatorUserId,
            String gameDisplayName) {
        return convertToGameItem(
                gameId,
                pin,
                gameData,
                createdAt,
                creatorName,
                creatorPhotoUrl,
                creatorUserId,
                gameDisplayName,
                0L);
    }

    private GameItem convertToGameItem(
            String gameId,
            String pin,
            GameData gameData,
            com.google.firebase.Timestamp createdAt,
            String creatorName,
            String creatorPhotoUrl,
            String creatorUserId,
            String gameDisplayName,
            long creatorProfileVersion) {
        // Calculate total score
        int totalScore = gameData.getTotalScore();
        
        // Format point value (convert from double to string with 2 decimal places)
        String gamePointFactorStr = String.format(Locale.getDefault(), "%.2f", gameData.getGamePointFactor());
        
        // Format Board Adjustment percentage
        String boardAdjustmentPercentageStr = String.format(Locale.getDefault(), "%.0f", gameData.getBoardAdjustmentPercent());
        
        // Calculate Board Points
        double boardPoints = gameData.getBoardPoints();
        String boardPointsStr = String.format(Locale.getDefault(), "%.0f", boardPoints);
        
        // Format creation date (from timestamp)
        String creationDateTime = formatTimestamp(createdAt);
        
        // Get game status (no need to filter "Approved" status since approved games are deleted from games collection)
        String gameStatus = gameData.getGameStatus();
        
        // Get number of players
        String numberOfPlayers = String.valueOf(resolvePlayerCount(gameData));

        GameItem gameItem = new GameItem(
                gameId,
                pin,
                String.valueOf(totalScore),
                gamePointFactorStr,
                creationDateTime,
                gameStatus,
                numberOfPlayers,
                boardAdjustmentPercentageStr,
                boardPointsStr,
                creatorName,
                gameData.getPlayers()
        );
        
        // Set creator photo URL and user ID
        gameItem.setCreatorPhotoUrl(creatorPhotoUrl);
        gameItem.setCreatorProfileVersion(creatorProfileVersion);
        gameItem.setCreatorUserId(creatorUserId);
        gameItem.setGameDisplayName(gameDisplayName != null ? gameDisplayName : "");
        
        return gameItem;
    }

    private static void applyCreatorProfile(GameItem item, DocumentSnapshot userSnapshot) {
        if (item == null || userSnapshot == null || !userSnapshot.exists()) {
            return;
        }
        String creatorPhotoUrl = userSnapshot.getString("photoUrl");
        String creatorName = userSnapshot.getString("displayName");
        if (creatorName != null && !creatorName.trim().isEmpty()) {
            item.setCreatorName(creatorName.trim());
        }
        if (creatorPhotoUrl != null) {
            item.setCreatorPhotoUrl(creatorPhotoUrl);
        }
        item.setCreatorProfileVersion(readProfileVersion(userSnapshot));
    }

    private static long readProfileVersion(DocumentSnapshot userSnapshot) {
        if (userSnapshot == null || !userSnapshot.exists()) {
            return 0L;
        }
        Long profileVersion = userSnapshot.getLong("profileVersion");
        return profileVersion != null ? profileVersion : 0L;
    }

    private String formatTimestamp(com.google.firebase.Timestamp timestamp) {
        if (timestamp == null) {
            return "Unknown";
        }
        
        java.util.Date date = timestamp.toDate();
        java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        return sdf.format(date);
    }
    
    /**
     * Check if a game is new
     */
    private void checkAndNotifyNewGame(GameItem game) {
        // Skip if no context available or game is completed
        if (appContext == null || game.isCompleted() || "Completed".equals(game.getGameStatus())) {
            return;
        }
        
        // Check if this is a new game we haven't seen before
        if (!seenGameIds.contains(game.getGameId())) {
            android.util.Log.d("GameRepository", "New game detected in repository");
            
            // Mark as seen
            seenGameIds.add(game.getGameId());
            
            android.util.Log.d("GameRepository", "New game marked as seen");
        }
    }
    
    /**
     * Parse point value from string to double
     */
    private double parseGamePointFactor(String gamePointFactorStr) {
        if (gamePointFactorStr == null || gamePointFactorStr.isEmpty()) {
            return 0.0;
        }
        try {
            String cleaned = gamePointFactorStr.trim();
            return Double.parseDouble(cleaned);
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    public void deleteGame(String gameId) {
        deleteGame(gameId, null, null);
    }

    public void deleteGame(String gameId, Runnable onSuccess, Consumer<String> onFailure) {
        deleteScoreHistoryForGames(java.util.Collections.singletonList(gameId), () -> {
            viewApprovalRepository.deleteAllForGame(gameId);
            // Keep games_v2 until history is gone so the admin-only cleanup runs first.
            db.collection(FirestoreCollections.GAME_DATA).document(gameId).delete()
                    .addOnSuccessListener(unused ->
                            db.collection(FirestoreCollections.GAMES).document(gameId).delete()
                                    .addOnSuccessListener(ignored -> {
                                        loadAllGames();
                                        if (onSuccess != null) {
                                            onSuccess.run();
                                        }
                                    })
                                    .addOnFailureListener(error -> reportDeleteFailure(
                                            "Failed to delete game: "
                                                    + safeErrorMessage(error),
                                            onFailure)))
                    .addOnFailureListener(error -> reportDeleteFailure(
                            "Failed to delete game data: " + safeErrorMessage(error),
                            onFailure));
        }, message -> reportDeleteFailure(message, onFailure));
    }

    /**
     * Deletes selected review games and their known view-approval records in one atomic batch.
     * A verification cleanup handles approval records created during the preparation race.
     */
    public void deleteGames(
            List<String> requestedGameIds,
            Runnable onSuccess,
            Consumer<String> onFailure) {
        LinkedHashMap<String, String> uniqueIds = new LinkedHashMap<>();
        if (requestedGameIds != null) {
            for (String gameId : requestedGameIds) {
                if (gameId != null && !gameId.trim().isEmpty()) {
                    uniqueIds.put(gameId, gameId);
                }
            }
        }
        List<String> gameIds = new ArrayList<>(uniqueIds.keySet());
        try {
            DeleteBatchValidator.validateSelectionCount(gameIds.size());
        } catch (IllegalArgumentException error) {
            reportDeleteFailure(error.getMessage(), onFailure);
            return;
        }

        viewApprovalRepository.loadDocumentReferencesForGames(
                gameIds,
                new GameViewApprovalRepository.DocumentReferencesCallback() {
                    @Override
                    public void onSuccess(@NonNull List<DocumentReference> approvalReferences) {
                        try {
                            DeleteBatchValidator.validateWriteCount(
                                    gameIds.size(), approvalReferences.size());
                        } catch (IllegalArgumentException error) {
                            reportDeleteFailure(error.getMessage(), onFailure);
                            return;
                        }

                        deleteScoreHistoryForGames(gameIds, () -> {
                            WriteBatch batch = db.batch();
                            for (String gameId : gameIds) {
                                batch.delete(db.collection(FirestoreCollections.GAME_DATA)
                                        .document(gameId));
                                batch.delete(db.collection(FirestoreCollections.GAMES)
                                        .document(gameId));
                            }
                            for (DocumentReference reference : approvalReferences) {
                                batch.delete(reference);
                            }
                            batch.commit()
                                    .addOnSuccessListener(unused -> {
                                        loadAllGames();
                                        viewApprovalRepository.cleanupAfterGamesRemoved(gameIds);
                                        if (onSuccess != null) {
                                            onSuccess.run();
                                        }
                                    })
                                    .addOnFailureListener(error -> reportDeleteFailure(
                                            "Game history was removed, but deleting the game records failed. Retry deletion. "
                                                    + safeErrorMessage(error),
                                            onFailure));
                        }, message -> reportDeleteFailure(message, onFailure));
                    }

                    @Override
                    public void onError(@NonNull String message) {
                        reportDeleteFailure(message, onFailure);
                    }
                });
    }

    /**
     * Firestore does not cascade parent-document deletes into subcollections. Remove every
     * immutable event before removing the game's canonical records.
     */
    private void deleteScoreHistoryForGames(
            List<String> gameIds, Runnable onSuccess, Consumer<String> onFailure) {
        deleteScoreHistoryForGameAt(gameIds, 0, onSuccess, onFailure);
    }

    private void deleteScoreHistoryForGameAt(
            List<String> gameIds, int index, Runnable onSuccess, Consumer<String> onFailure) {
        if (index >= gameIds.size()) {
            onSuccess.run();
            return;
        }
        String gameId = gameIds.get(index);
        loadScoreHistoryReferences(gameId, references ->
                deleteReferencesInChunks(references, 0,
                        () -> deleteScoreHistoryForGameAt(
                                gameIds, index + 1, onSuccess, onFailure),
                        error -> onFailure.accept(
                                "Could not delete score history for " + gameId + ": "
                                        + safeErrorMessage(error))),
                error -> onFailure.accept(
                        "Could not read score history for " + gameId + ": "
                                + safeErrorMessage(error)));
    }

    private void loadScoreHistoryReferences(
            String gameId,
            Consumer<List<DocumentReference>> onSuccess,
            Consumer<Exception> onFailure) {
        List<DocumentReference> references =
                java.util.Collections.synchronizedList(new ArrayList<>());
        AtomicInteger remaining = new AtomicInteger(10);
        AtomicBoolean failed = new AtomicBoolean(false);
        for (int round = 1; round <= 10; round++) {
            db.collection(FirestoreCollections.GAME_SCORE_HISTORY)
                    .document(gameId)
                    .collection("rounds")
                    .document(String.valueOf(round))
                    .collection("events")
                    .get()
                    .addOnSuccessListener(snapshot -> {
                        if (failed.get()) {
                            return;
                        }
                        for (DocumentSnapshot event : snapshot.getDocuments()) {
                            references.add(event.getReference());
                        }
                        if (remaining.decrementAndGet() == 0) {
                            onSuccess.accept(new ArrayList<>(references));
                        }
                    })
                    .addOnFailureListener(error -> {
                        if (failed.compareAndSet(false, true)) {
                            onFailure.accept(error);
                        }
                    });
        }
    }

    private void deleteReferencesInChunks(
            List<DocumentReference> references,
            int start,
            Runnable onSuccess,
            Consumer<Exception> onFailure) {
        if (start >= references.size()) {
            onSuccess.run();
            return;
        }
        int end = Math.min(start + 400, references.size());
        WriteBatch batch = db.batch();
        for (int i = start; i < end; i++) {
            batch.delete(references.get(i));
        }
        batch.commit()
                .addOnSuccessListener(unused -> deleteReferencesInChunks(
                        references, end, onSuccess, onFailure))
                .addOnFailureListener(onFailure::accept);
    }

    private void reportDeleteFailure(String message, Consumer<String> onFailure) {
        errorLiveData.setValue(message);
        if (onFailure != null) {
            onFailure.accept(message);
        }
    }

    private static String safeErrorMessage(Exception error) {
        return error.getMessage() != null
                ? error.getMessage()
                : error.getClass().getSimpleName();
    }

    public void updateGameStatus(String gameId, String newStatus) {
        if (gameId == null || gameId.trim().isEmpty()) return;
        DocumentReference dataRef = db.collection(FirestoreCollections.GAME_DATA).document(gameId);
        DocumentReference gameRef = db.collection(FirestoreCollections.GAMES).document(gameId);
        db.runTransaction(transaction -> {
            DocumentSnapshot snapshot = transaction.get(dataRef);
            if (!snapshot.exists()) throw new IllegalStateException("Game data not found.");
            GameDataWrapper wrapper = snapshot.toObject(GameDataWrapper.class);
            GameData before = wrapper == null ? null : wrapper.getData();
            if (before == null) throw new IllegalStateException("Game data is unavailable.");
            GameData after = GameDataPatchPolicy.copyGameShell(before);
            after.setPlayers(new ArrayList<>(before.getPlayers()));
            after.setGameStatus(newStatus);
            ScoreRegressionGuard.requireMetadataPreservesScores(before, after);
            Long revision = snapshot.getLong("revision");
            transaction.update(dataRef,
                    "data.gameStatus", newStatus,
                    "lastUpdated", com.google.firebase.firestore.FieldValue.serverTimestamp(),
                    "revision", (revision == null ? 0L : revision) + 1L);
            transaction.update(gameRef,
                    "dashboardGameStatus", newStatus,
                    GameAuth.FIELD_LAST_EDITED_AT,
                    com.google.firebase.firestore.FieldValue.serverTimestamp());
            return null;
        }).addOnSuccessListener(ignored -> loadAllGames())
                .addOnFailureListener(e -> errorLiveData.setValue(
                        "Failed to update game status: " + e.getMessage()));
    }

    /**
     * Update the Game Point factor and Board Adjustment percent for a game. Board Points in the UI
     * is derived on reload via {@link GameData#getBoardPoints()}.
     *
     * @param onSuccess optional; runs on the main thread after Firestore write succeeds (before list refresh completes).
     */
    public void updateGameEconomics(String gameId, double gamePointFactor, double boardAdjustmentPercent, Runnable onSuccess) {
        if (gameId == null || gameId.isEmpty()) {
            errorLiveData.setValue("Cannot update game: missing game id");
            return;
        }
        DocumentReference dataRef = db.collection(FirestoreCollections.GAME_DATA).document(gameId);
        DocumentReference gameRef = db.collection(FirestoreCollections.GAMES).document(gameId);
        db.runTransaction(transaction -> {
            DocumentSnapshot snapshot = transaction.get(dataRef);
            if (!snapshot.exists()) throw new IllegalStateException("Game data not found.");
            GameDataWrapper wrapper = snapshot.toObject(GameDataWrapper.class);
            GameData before = wrapper == null ? null : wrapper.getData();
            if (before == null) throw new IllegalStateException("Game data is unavailable.");
            GameData after = GameDataPatchPolicy.copyGameShell(before);
            after.setPlayers(new ArrayList<>(before.getPlayers()));
            after.setGamePointFactor(gamePointFactor);
            after.setBoardAdjustmentPercent(boardAdjustmentPercent);
            ScoreRegressionGuard.requireMetadataPreservesScores(before, after);
            Long revision = snapshot.getLong("revision");
            transaction.update(dataRef,
                    "data.gamePointFactor", gamePointFactor,
                    "data.boardAdjustmentPercent", boardAdjustmentPercent,
                    "lastUpdated", com.google.firebase.firestore.FieldValue.serverTimestamp(),
                    "revision", (revision == null ? 0L : revision) + 1L);
            Map<String, Object> dashboard = new HashMap<>();
            dashboard.put("dashboardGamePointFactor", gamePointFactor);
            dashboard.put("dashboardBoardAdjustmentPercent", boardAdjustmentPercent);
            dashboard.put(GameAuth.FIELD_LAST_EDITED_AT,
                    com.google.firebase.firestore.FieldValue.serverTimestamp());
            transaction.update(gameRef, dashboard);
            return null;
        }).addOnSuccessListener(ignored -> {
            loadAllGames();
            if (onSuccess != null) onSuccess.run();
        }).addOnFailureListener(e -> errorLiveData.setValue(
                "Failed to update game: " + e.getMessage()));
    }

    /**
     * Admin action: forcibly ends the current active editor's session on a game so someone else
     * can claim edit access. Mirrors {@code JoinGameViewModel.transferEditAccess} (rotates the PIN
     * and bumps {@code pinGeneration}/{@code editGeneration}), but is callable by an admin rather
     * than requiring the caller to already be the active editor.
     */
    public void kickOutEditor(String gameId, Runnable onSuccess, Consumer<String> onError) {
        if (gameId == null || gameId.isEmpty()) {
            if (onError != null) onError.accept("Cannot update game: missing game id");
            return;
        }
        DocumentReference gameRef = db.collection(FirestoreCollections.GAMES).document(gameId);
        DocumentReference gameDataRef = db.collection(FirestoreCollections.GAME_DATA).document(gameId);

        db.runTransaction(transaction -> {
            // Firestore transactions require every read before any write, so both documents are
            // fetched up front (mirrors JoinGameViewModel.transferEditAccess).
            DocumentSnapshot snapshot = transaction.get(gameRef);
            DocumentSnapshot dataSnapshot = transaction.get(gameDataRef);
            if (!snapshot.exists()) {
                throw new IllegalStateException("Game is no longer available.");
            }
            GameAuth auth = snapshot.toObject(GameAuth.class);
            String activeEditorUserId = auth != null ? auth.getActiveEditorUserId() : null;
            if (activeEditorUserId == null || activeEditorUserId.trim().isEmpty()) {
                throw new IllegalStateException("No active editor to remove.");
            }

            long currentGen = auth.getPinGenerationOrDefault();
            long newGen = currentGen + 1;
            String newPin = PinUtils.generatePin();

            Map<String, Object> updates = new HashMap<>();
            updates.put("pin", newPin);
            updates.put("pinGeneration", newGen);
            updates.put("lastEditorUserId", auth.getActiveEditorUserId());
            updates.put("activeEditorUserId", com.google.firebase.firestore.FieldValue.delete());
            transaction.update(gameRef, updates);

            if (dataSnapshot.exists()) {
                // Firestore rules only allow this admin write to gameData_v2 when it also bumps
                // "revision" by exactly 1 (see isAdminGameMetadataUpdate in firestore.rules),
                // the same requirement updateGameEconomics already satisfies above.
                Long revision = dataSnapshot.getLong("revision");
                transaction.update(gameDataRef,
                        "editGeneration", newGen,
                        "revision", (revision == null ? 0L : revision) + 1L);
            }
            return null;
        }).addOnSuccessListener(ignored -> {
            loadAllGames();
            if (onSuccess != null) onSuccess.run();
        }).addOnFailureListener(e -> {
            String message = e.getMessage();
            if (message == null || message.isEmpty()) {
                message = "Failed to remove editor. Please try again.";
            }
            if (onError != null) {
                onError.accept(message);
            } else {
                errorLiveData.setValue(message);
            }
        });
    }

    public void approveGame(GameItem gameItem) {
        approveGame(gameItem, null);
    }

    public void updatePlayerMappingAsAdmin(
            String gameId,
            String playerId,
            String userId,
            Runnable onSuccess,
            Consumer<String> onFailure) {
        Map<String, Object> request = new HashMap<>();
        request.put("gameId", gameId);
        request.put("playerId", playerId);
        request.put("userId", userId);
        FirebaseFunctions.getInstance("asia-south1")
                .getHttpsCallable("adminUpdateGamePlayerMapping")
                .call(request)
                .addOnSuccessListener(result -> {
                    refreshReviewGame(gameId);
                    if (onSuccess != null) onSuccess.run();
                })
                .addOnFailureListener(error -> {
                    String message = error.getMessage() == null
                            ? "Could not update player mapping." : error.getMessage();
                    if (onFailure != null) onFailure.accept(message);
                    else errorLiveData.setValue(message);
                });
    }

    /**
     * @param onAfterFullSuccess optional; runs after game is written to approvedGames and removed from games/gameData
     */
    public void approveGame(GameItem gameItem, Runnable onAfterFullSuccess) {
        if (gameItem == null || !gameItem.isCompleted()) {
            errorLiveData.setValue("Game must be completed before approval.");
            return;
        }
        List<GameItem> single = new ArrayList<>();
        single.add(gameItem);
        approveGamesAtomically(single, onAfterFullSuccess);
    }

    /**
     * Approves every completed game in one all-or-nothing Firestore transaction.
     */
    public void approveAllCompletedGames(List<GameItem> games, Runnable onAllComplete) {
        if (games == null || games.isEmpty()) {
            errorLiveData.setValue("No completed games to approve.");
            return;
        }
        List<GameItem> completed = new ArrayList<>();
        for (GameItem g : games) {
            if (g != null && g.isCompleted()) {
                completed.add(g);
            }
        }
        if (completed.isEmpty()) {
            errorLiveData.setValue("No completed games to approve.");
            return;
        }
        approveGamesAtomically(completed, onAllComplete);
    }

    private void approveGamesAtomically(List<GameItem> requested, Runnable onSuccess) {
        LinkedHashMap<String, GameItem> uniqueById = new LinkedHashMap<>();
        for (GameItem game : requested) {
            if (game == null || game.getGameId() == null || game.getGameId().trim().isEmpty()) {
                errorLiveData.setValue("Approval validation failed: a selected game has no id.");
                return;
            }
            uniqueById.put(game.getGameId(), game);
        }
        List<GameItem> games = new ArrayList<>(uniqueById.values());
        try {
            ApprovalBatchValidator.validateSelectionCount(games.size());
        } catch (IllegalArgumentException error) {
            errorLiveData.setValue(error.getMessage());
            return;
        }

        List<String> gameIds = new ArrayList<>(uniqueById.keySet());
        long preparationStartedAt = android.os.SystemClock.elapsedRealtime();
        viewApprovalRepository.loadDocumentReferencesForGames(
                gameIds,
                new GameViewApprovalRepository.DocumentReferencesCallback() {
                    @Override
                    public void onSuccess(@NonNull List<DocumentReference> cleanupReferences) {
                        try {
                            ApprovalBatchValidator.validateWriteCount(
                                    games.size(), cleanupReferences.size(), 0);
                        } catch (IllegalArgumentException error) {
                            errorLiveData.setValue(error.getMessage());
                            return;
                        }
                        runApprovalTransaction(
                                games,
                                gameIds,
                                cleanupReferences,
                                preparationStartedAt,
                                onSuccess);
                    }

                    @Override
                    public void onError(@NonNull String message) {
                        errorLiveData.setValue(message);
                    }
                });
    }

    private void runApprovalTransaction(
            List<GameItem> games,
            List<String> gameIds,
            List<DocumentReference> cleanupReferences,
            long startedAt,
            Runnable onSuccess) {
        java.util.Date approvalInstant = new java.util.Date();
        Timestamp approvalTimestamp = new Timestamp(approvalInstant);
        db.runTransaction(transaction -> {
                    List<DocumentSnapshot> gameDataSnapshots = new ArrayList<>();
                    for (String gameId : gameIds) {
                        gameDataSnapshots.add(transaction.get(
                                db.collection(FirestoreCollections.GAME_DATA)
                                        .document(gameId)));
                    }

                    List<ApprovedGameData> approvedGames = new ArrayList<>();
                    // Collected inside the transaction body so a retry cannot accumulate
                    // duplicates.
                    Map<String, GameData> approvedGameData = new LinkedHashMap<>();
                    // Statistics are derived only here. The transaction-local collection is
                    // recreated on each Firestore retry, preventing duplicate accumulation.
                    Map<String, List<PlayerStatsRecorder.PeriodDelta>> statsDeltas =
                            new LinkedHashMap<>();
                    for (int index = 0; index < games.size(); index++) {
                        GameItem gameItem = games.get(index);
                        DocumentSnapshot snapshot = gameDataSnapshots.get(index);
                        if (!snapshot.exists()) {
                            throw new IllegalStateException(
                                    "Validation failed for game " + gameItem.getGameId()
                                            + ": gameData_v2 document is missing.");
                        }
                        GameDataWrapper wrapper = snapshot.toObject(GameDataWrapper.class);
                        GameData gameData = ApprovalBatchValidator.validateGameData(
                                gameItem.getGameId(), wrapper);
                        approvedGames.add(buildApprovedGame(
                                gameItem, wrapper, gameData, approvalTimestamp));
                        approvedGameData.put(gameItem.getGameId(), gameData);
                        PlayerStatsRecorder.appendApprovalDeltas(
                                statsDeltas,
                                PlayerStatsRecorder.deltasForApproval(
                                        gameData, approvalInstant));
                    }

                    ApprovalBatchValidator.validateWriteCount(
                            games.size(), cleanupReferences.size(), statsDeltas.size());

                    // Firestore requires every read before the first write.
                    Map<String, DocumentSnapshot> statsSnapshots = new LinkedHashMap<>();
                    Map<String, DocumentSnapshot> profileSnapshots = new LinkedHashMap<>();
                    for (String userId : statsDeltas.keySet()) {
                        profileSnapshots.put(userId, transaction.get(
                                db.collection(FirestoreCollections.APP_USER)
                                        .document(userId)));
                        statsSnapshots.put(userId,
                                transaction.get(PlayerStatsRecorder.statsRef(db, userId)));
                    }
                    for (Map.Entry<String, DocumentSnapshot> entry
                            : profileSnapshots.entrySet()) {
                        DocumentSnapshot profile = entry.getValue();
                        String profileName = profile == null
                                ? null : profile.getString("profileName");
                        if (profile == null || !profile.exists()
                                || profileName == null || profileName.trim().isEmpty()) {
                            throw new IllegalStateException(
                                    "Player mapping is invalid for profile "
                                            + entry.getKey() + ". Ask an admin to repair it.");
                        }
                    }
                    for (Map.Entry<String, List<PlayerStatsRecorder.PeriodDelta>> entry
                            : statsDeltas.entrySet()) {
                        transaction.set(
                                PlayerStatsRecorder.statsRef(db, entry.getKey()),
                                PlayerStatsRecorder.buildStatsDocument(
                                        PlayerStatsRecorder.readStats(
                                                statsSnapshots.get(entry.getKey())),
                                        entry.getKey(),
                                        entry.getValue()));
                    }

                    for (int index = 0; index < games.size(); index++) {
                        String gameId = gameIds.get(index);
                        transaction.set(
                                db.collection(FirestoreCollections.APPROVED_GAMES)
                                        .document(gameId),
                                approvedGames.get(index));
                        transaction.delete(
                                db.collection(FirestoreCollections.GAMES).document(gameId));
                        transaction.delete(
                                db.collection(FirestoreCollections.GAME_DATA).document(gameId));
                    }
                    for (DocumentReference cleanupReference : cleanupReferences) {
                        transaction.delete(cleanupReference);
                    }
                    return approvedGameData;
                })
                .addOnSuccessListener(approvedGameData -> {
                    int approvedCount = approvedGameData.size();
                    long elapsed = android.os.SystemClock.elapsedRealtime() - startedAt;
                    android.util.Log.d("GameRepository",
                            "Atomic approval committed: games=" + approvedCount
                                    + " reads=" + approvedCount
                                    + " elapsedMs=" + elapsed);
                    loadAllGames();
                    loadApprovedGames();
                    viewApprovalRepository.cleanupAfterGamesRemoved(gameIds);
                    cleanupScoreHistoryAfterApproval(gameIds, 0);
                    if (onSuccess != null) {
                        onSuccess.run();
                    }
                })
                .addOnFailureListener(error -> {
                    String detail = error.getMessage() != null
                            ? error.getMessage()
                            : error.getClass().getSimpleName();
                    errorLiveData.setValue("Atomic approval failed; no games were changed. "
                            + detail);
                });
    }

    /**
     * Approval cannot delete the score-history events inside its transaction, because Firestore
     * transactions cannot query collections. Sweep them once the commit has landed; with
     * {@code gameData_v2} gone no further events can be written for these games.
     */
    private void cleanupScoreHistoryAfterApproval(List<String> gameIds, int attempt) {
        deleteScoreHistoryForGames(gameIds, () -> {}, message -> {
            if (attempt < 1) {
                cleanupScoreHistoryAfterApproval(gameIds, attempt + 1);
            } else {
                android.util.Log.w("GameRepository",
                        "Score-history cleanup after approval failed: " + message);
            }
        });
    }

    private ApprovedGameData buildApprovedGame(
            GameItem gameItem,
            GameDataWrapper wrapper,
            GameData gameData,
            Timestamp approvalTimestamp) {
        // One row per player, keeping the account behind it.
        List<ApprovedPlayer> approvedPlayers = new ArrayList<>();
        if (gameData.getPlayers() != null) {
            for (Player player : gameData.getPlayers()) {
                approvedPlayers.add(new ApprovedPlayer(
                        player.getName(), player.getUserId(), player.getTotalScore()));
            }
        }
        return new ApprovedGameData(
                gameItem.getGameId(),
                gameData.getNumPlayers(),
                gameData.getGamePointFactor(),
                gameData.getBoardAdjustmentPercent(),
                approvedPlayers,
                approvalTimestamp,
                wrapper.getVersion(),
                gameData.getBoardPoints(),
                "Completed",
                gameItem.getCreationDateTime());
    }

    private void updateGameStatusInOriginal(String gameId, String newStatus) {
        updateGameStatus(gameId, newStatus);
    }

    private static void preserveEditGeneration(DocumentSnapshot snapshot, GameDataWrapper wrapper) {
        if (snapshot == null || wrapper == null || !snapshot.contains("editGeneration")) {
            return;
        }
        Long editGen = snapshot.getLong("editGeneration");
        if (editGen != null) {
            wrapper.setEditGeneration(editGen);
        }
    }

    /**
     * Loads the approved games count and total board points for the Review screen.
     * A server-side count+sum aggregation is billed about one read per 1,000 documents; aggregations
     * need the network, so a failure (e.g. offline) falls back to reading every document.
     */
    public void loadApprovedGames() {
        AggregateField boardPointsSum = AggregateField.sum("boardPoints");
        db.collection(FirestoreCollections.APPROVED_GAMES)
                .aggregate(AggregateField.count(), boardPointsSum)
                .get(AggregateSource.SERVER)
                .addOnSuccessListener(snapshot -> {
                    Double total = snapshot.getDouble(boardPointsSum);
                    totalApprovedBoardAdjustmentLiveData.setValue(total != null ? total : 0.0);
                    approvedGamesCountLiveData.setValue((int) snapshot.getCount());
                })
                .addOnFailureListener(error -> {
                    System.out.println("GameRepository: Approved games aggregation failed; reading documents");
                    loadApprovedGamesFromDocuments();
                });
    }

    private void loadApprovedGamesFromDocuments() {
        db.collection(FirestoreCollections.APPROVED_GAMES)
                .get()
                .addOnSuccessListener(querySnapshot -> {
                    if (querySnapshot != null) {
                        double totalBoardAdjustment = 0.0;
                        int approvedCount = 0;
                        for (DocumentSnapshot document : querySnapshot.getDocuments()) {
                            try {
                                ApprovedGameData approvedGame = document.toObject(ApprovedGameData.class);
                                if (approvedGame != null) {
                                    totalBoardAdjustment += approvedGame.getBoardPointsAsDouble();
                                    approvedCount++;
                                }
                            } catch (Exception e) {
                                System.out.println("Error parsing approved game");
                            }
                        }
                        totalApprovedBoardAdjustmentLiveData.setValue(totalBoardAdjustment);
                        approvedGamesCountLiveData.setValue(approvedCount);
                        System.out.println("Calculated total approved boardAdjustment amount");
                        System.out.println("Total approved games count: " + approvedCount);
                    }
                })
                .addOnFailureListener(error -> {
                    System.out.println("GameRepository: Error fetching approved games");
                    errorLiveData.setValue("Failed to load approved games: " + error.getMessage());
                    totalApprovedBoardAdjustmentLiveData.setValue(0.0);
                    approvedGamesCountLiveData.setValue(0);
                });
    }

    /**
     * Loads pre-aggregated month documents (one read per month doc, no composite indexes).
     */
    public void loadReportsFromSavedSummaries() {
        db.collection(FirestoreCollections.APPROVED_GAMES_REPORT)
                .get()
                .addOnSuccessListener(querySnapshot -> {
                    List<Pair<String, MonthlyGamePointFactorReport>> tagged = new ArrayList<>();
                    for (DocumentSnapshot document : querySnapshot.getDocuments()) {
                        try {
                            ApprovedGamesReportMonth month = document.toObject(ApprovedGamesReportMonth.class);
                            if (month != null) {
                                tagged.add(new Pair<>(document.getId(), month.toMonthlyGamePointFactorReport()));
                            }
                        } catch (Exception e) {
                            System.out.println("Error parsing approved-games report document");
                        }
                    }
                    tagged.sort((a, b) -> b.first.compareTo(a.first));
                    List<MonthlyGamePointFactorReport> out = new ArrayList<>();
                    for (Pair<String, MonthlyGamePointFactorReport> p : tagged) {
                        out.add(p.second);
                    }
                    reportsSummariesLiveData.setValue(out);
                })
                .addOnFailureListener(e -> {
                    errorLiveData.setValue("Failed to load reports: " + e.getMessage());
                    reportsSummariesLiveData.setValue(new ArrayList<>());
                });
    }

    /**
     * Rebuilds {@code approvedGamesReport_v2/{yyyy-MM}} for the selected calendar month.
     * Uses a full collection read without {@code orderBy} (no composite index), then filters in memory
     * by {@link ReportAggregator#yearMonthKey(ApprovedGameData)} so games without {@code approvedAt}
     * still align with month grouping.
     */
    public void rebuildApprovedGamesReportForMonth(int year, int monthZeroBased,
                                                   Runnable onSuccess, Consumer<String> onFailure) {
        if (monthZeroBased < Calendar.JANUARY || monthZeroBased > Calendar.DECEMBER) {
            if (onFailure != null) {
                onFailure.accept("Invalid report month");
            }
            return;
        }
        final String yyyyMm = String.format(Locale.US, "%04d-%02d", year, monthZeroBased + 1);
        db.collection(FirestoreCollections.APPROVED_GAMES)
                .get()
                .addOnSuccessListener(querySnapshot -> {
                    List<ApprovedGameData> monthGames = new ArrayList<>();
                    for (DocumentSnapshot document : querySnapshot.getDocuments()) {
                        try {
                            ApprovedGameData g = document.toObject(ApprovedGameData.class);
                            if (g != null && yyyyMm.equals(ReportAggregator.yearMonthKey(g))) {
                                monthGames.add(g);
                            }
                        } catch (Exception e) {
                            System.out.println("Error parsing approved game");
                        }
                    }
                    MonthlyGamePointFactorReport report = ReportAggregator.buildMonthlyGamePointFactorReport(yyyyMm, monthGames);
                    ApprovedGamesReportMonth doc = new ApprovedGamesReportMonth(
                            report.getMonthYear(),
                            report.getGamePointFactorReports(),
                            Timestamp.now());
                    db.collection(FirestoreCollections.APPROVED_GAMES_REPORT)
                            .document(yyyyMm)
                            .set(doc)
                            .addOnSuccessListener(aVoid -> {
                                if (onSuccess != null) {
                                    onSuccess.run();
                                }
                            })
                            .addOnFailureListener(e -> {
                                if (onFailure != null) {
                                    onFailure.accept(e.getMessage());
                                }
                            });
                })
                .addOnFailureListener(e -> {
                    if (onFailure != null) {
                        onFailure.accept(e.getMessage());
                    }
                });
    }

    /**
     * Rebuilds {@code approvedGamesReport_v2/{yyyy-MM}} for the current calendar month.
     */
    public void rebuildApprovedGamesReportForCurrentMonth(Runnable onSuccess, Consumer<String> onFailure) {
        Calendar cal = Calendar.getInstance();
        rebuildApprovedGamesReportForMonth(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH),
                onSuccess, onFailure);
    }

    /**
     * TODO: Remove this after initial backfill — reads all {@code approvedGames} and writes one summary
     * document per calendar month (batched, max 450 writes per batch).
     */
    public void rebuildAllApprovedGamesReports(Runnable onSuccess, Consumer<String> onFailure) {
        db.collection(FirestoreCollections.APPROVED_GAMES)
                .get()
                .addOnSuccessListener(querySnapshot -> {
                    List<ApprovedGameData> all = new ArrayList<>();
                    for (DocumentSnapshot document : querySnapshot.getDocuments()) {
                        try {
                            ApprovedGameData g = document.toObject(ApprovedGameData.class);
                            if (g != null) {
                                all.add(g);
                            }
                        } catch (Exception e) {
                            System.out.println("Error parsing approved game");
                        }
                    }
                    Map<String, List<ApprovedGameData>> byMonth = new HashMap<>();
                    for (ApprovedGameData g : all) {
                        String key = ReportAggregator.yearMonthKey(g);
                        if (key == null) {
                            continue;
                        }
                        byMonth.computeIfAbsent(key, k -> new ArrayList<>()).add(g);
                    }
                    if (byMonth.isEmpty()) {
                        if (onSuccess != null) {
                            onSuccess.run();
                        }
                        return;
                    }
                    List<Map.Entry<String, List<ApprovedGameData>>> entries = new ArrayList<>(byMonth.entrySet());
                    commitReportsBatch(entries, 0, onSuccess, onFailure);
                })
                .addOnFailureListener(e -> {
                    if (onFailure != null) {
                        onFailure.accept(e.getMessage());
                    }
                });
    }

    private void commitReportsBatch(List<Map.Entry<String, List<ApprovedGameData>>> entries, int start,
            Runnable onSuccess, Consumer<String> onFailure) {
        if (start >= entries.size()) {
            if (onSuccess != null) {
                onSuccess.run();
            }
            return;
        }
        int end = Math.min(start + 450, entries.size());
        WriteBatch batch = db.batch();
        for (int i = start; i < end; i++) {
            Map.Entry<String, List<ApprovedGameData>> e = entries.get(i);
            MonthlyGamePointFactorReport report = ReportAggregator.buildMonthlyGamePointFactorReport(e.getKey(), e.getValue());
            ApprovedGamesReportMonth doc = new ApprovedGamesReportMonth(
                    report.getMonthYear(),
                    report.getGamePointFactorReports(),
                    Timestamp.now());
            batch.set(db.collection(FirestoreCollections.APPROVED_GAMES_REPORT).document(e.getKey()), doc);
        }
        int nextStart = end;
        batch.commit()
                .addOnSuccessListener(aVoid -> commitReportsBatch(entries, nextStart, onSuccess, onFailure))
                .addOnFailureListener(e -> {
                    if (onFailure != null) {
                        onFailure.accept(e.getMessage());
                    }
                });
    }

}
