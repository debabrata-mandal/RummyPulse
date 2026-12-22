package com.example.rummypulse.ui.dashboard;

import android.os.Handler;
import android.os.Looper;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MediatorLiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;

import com.example.rummypulse.data.AppUser;
import com.example.rummypulse.data.AppUserRepository;
import com.example.rummypulse.utils.DisplayNameUtils;
import com.example.rummypulse.utils.CurrentUserProfileSession;
import com.example.rummypulse.utils.UserProfileIndex;
import com.example.rummypulse.data.GameRepository;
import com.example.rummypulse.data.GameCreationPolicy;
import com.example.rummypulse.data.GameCreationWriter;
import com.example.rummypulse.data.PlayerLeaderboardRepository;
import com.example.rummypulse.data.PlayerStats;
import com.example.rummypulse.data.PlayerStatsRepository;
import com.example.rummypulse.ui.home.GameItem;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.example.rummypulse.utils.PinUtils;
import com.google.firebase.firestore.FirebaseFirestoreException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class DashboardViewModel extends ViewModel {

    private final GameRepository gameRepository;
    private final PlayerStatsRepository playerStatsRepository;
    private final PlayerLeaderboardRepository leaderboardRepository;
    private final AppUserRepository appUserRepository = new AppUserRepository();
    private final MediatorLiveData<Leaderboard> leaderboard;
    private final MutableLiveData<Map<String, String>> accountDisplayNames =
            new MutableLiveData<>(Collections.emptyMap());
    private final MutableLiveData<Map<String, String>> photoUrlsByUserId =
            new MutableLiveData<>(Collections.emptyMap());
    private final MutableLiveData<Map<String, Long>> profileVersionsByUserId =
            new MutableLiveData<>(Collections.emptyMap());
    private final AppUserRepository.DirectoryChangeListener directoryChangeListener =
            changedUsers -> loadAccountDisplayNames();
    private final MutableLiveData<Boolean> showAllGames;
    private final MutableLiveData<StatsPeriod> selectedPeriod;
    private final MutableLiveData<List<GameItem>> mInProgressGames;
    private final MutableLiveData<List<GameItem>> mCompletedGames;
    private final MutableLiveData<String> mActiveGamesCount;
    private final MutableLiveData<String> mCompletedGamesCount;
    private final MutableLiveData<String> newGameCreated;
    private final MutableLiveData<GameCreationData> gameCreationEvent;
    private final MutableLiveData<GameCreationState> gameCreationState;
    private final java.util.Set<String> seenGameIds = new java.util.HashSet<>();
    private final Handler creationHandler = new Handler(Looper.getMainLooper());
    private CreationRequest activeCreationRequest;
    private Runnable creationSlowNotice;
    private boolean creationInProgress;
    private boolean retryQueued;

    public enum GameCreationStatus {
        IDLE,
        CREATING,
        SLOW,
        RETRY_QUEUED,
        SUCCESS,
        ERROR
    }

    public static final class GameCreationState {
        public final GameCreationStatus status;
        public final String message;

        private GameCreationState(GameCreationStatus status, String message) {
            this.status = status;
            this.message = message;
        }
    }
    
    // Helper class to hold game creation data
    public static class GameCreationData {
        public final String gameId;
        public final String creatorName;
        public final double gamePointFactor;
        
        public GameCreationData(String gameId, String creatorName, double gamePointFactor) {
            this.gameId = gameId;
            this.creatorName = creatorName;
            this.gamePointFactor = gamePointFactor;
        }
    }

    private static final class CreationRequest {
        final String requestId;
        final String gameId;
        final String pin;
        final String creatorUserId;
        final String creatorName;
        final double gamePointFactor;
        final double boardAdjustmentPercentage;
        final String displayName;

        CreationRequest(
                String requestId,
                String gameId,
                String pin,
                String creatorUserId,
                String creatorName,
                double gamePointFactor,
                double boardAdjustmentPercentage,
                String displayName) {
            this.requestId = requestId;
            this.gameId = gameId;
            this.pin = pin;
            this.creatorUserId = creatorUserId;
            this.creatorName = creatorName;
            this.gamePointFactor = gamePointFactor;
            this.boardAdjustmentPercentage = boardAdjustmentPercentage;
            this.displayName = displayName;
        }
    }

    public DashboardViewModel() {
        gameRepository = GameRepository.getDashboardInstance();
        playerStatsRepository = new PlayerStatsRepository();
        playerStatsRepository.start();
        leaderboardRepository = PlayerLeaderboardRepository.getInstance();
        leaderboardRepository.start();
        showAllGames = new MutableLiveData<>(gameRepository.isShowingAllGames());
        selectedPeriod = new MutableLiveData<>(StatsPeriod.THIS_MONTH);

        // Ranking is recomputed locally, so changing period never touches Firestore.
        leaderboard = new MediatorLiveData<>();
        leaderboard.setValue(Leaderboard.empty());
        leaderboard.addSource(
                leaderboardRepository.getAllStats(), stats -> rebuildLeaderboard());
        leaderboard.addSource(selectedPeriod, period -> rebuildLeaderboard());
        leaderboard.addSource(accountDisplayNames, names -> rebuildLeaderboard());
        loadAccountDisplayNames();
        AppUserRepository.addDirectoryChangeListener(directoryChangeListener);
        mInProgressGames = new MutableLiveData<>();
        mCompletedGames = new MutableLiveData<>();
        mActiveGamesCount = new MutableLiveData<>();
        mCompletedGamesCount = new MutableLiveData<>();
        newGameCreated = new MutableLiveData<>();
        gameCreationEvent = new MutableLiveData<>();
        gameCreationState = new MutableLiveData<>(
                new GameCreationState(GameCreationStatus.IDLE, null));
        
        // Observe all games and filter for in-progress and completed ones
        gameRepository.getGameItems().observeForever(allGames -> {
            if (allGames != null) {
                List<GameItem> inProgressGames = new ArrayList<>();
                List<GameItem> completedGames = new ArrayList<>();
                
                // Get current user ID
                String currentUserId = FirebaseAuth.getInstance().getCurrentUser() != null 
                    ? FirebaseAuth.getInstance().getCurrentUser().getUid() 
                    : null;
                
                for (GameItem game : allGames) {
                    if (game.isCompleted() || "Completed".equals(game.getGameStatus())) {
                        completedGames.add(game);
                    } else {
                        inProgressGames.add(game);
                        
                        // Check if this is a new game that the current user did NOT create
                        if (!seenGameIds.contains(game.getGameId())) {
                            android.util.Log.d("DashboardViewModel", "New game detected");
                            
                            // Mark as seen
                            seenGameIds.add(game.getGameId());
                            
                            // Check if this is from a different user
                            boolean isDifferentUser = false;
                            String reason = "";
                            
                            if (game.getCreatorUserId() == null) {
                                isDifferentUser = true;
                                reason = "creator ID is missing";
                            } else if (currentUserId != null && !currentUserId.equals(game.getCreatorUserId())) {
                                isDifferentUser = true;
                                reason = "different user";
                            } else {
                                reason = "user is creator";
                            }
                            
                            if (isDifferentUser) {
                                String creatorName = game.getCreatorName() != null ? game.getCreatorName() : "Someone";
                                double gamePointFactor = parseGamePointFactor(game.getGamePointFactor());
                                
                                android.util.Log.d("DashboardViewModel",
                                        "New game from another user: " + reason);
                                
                                gameCreationEvent.setValue(new GameCreationData(
                                    game.getGameId(), 
                                    creatorName, 
                                    gamePointFactor
                                ));
                            } else {
                                android.util.Log.d("DashboardViewModel",
                                        "Game created by current user: " + reason);
                            }
                        }
                    }
                }
                
                mInProgressGames.setValue(inProgressGames);
                mCompletedGames.setValue(completedGames);
                
                // Update separate counts
                int activeCount = inProgressGames.size();
                int completedCount = completedGames.size();
                
                // Set active games count
                if (activeCount == 0) {
                    mActiveGamesCount.setValue("Active Games");
                } else if (activeCount == 1) {
                    mActiveGamesCount.setValue("Active Games (1)");
                } else {
                    mActiveGamesCount.setValue("Active Games (" + activeCount + ")");
                }
                
                // Set completed games count
                if (completedCount == 0) {
                    mCompletedGamesCount.setValue("Completed Games");
                } else if (completedCount == 1) {
                    mCompletedGamesCount.setValue("Completed Games (1)");
                } else {
                    mCompletedGamesCount.setValue("Completed Games (" + completedCount + ")");
                }
            } else {
                mInProgressGames.setValue(new ArrayList<>());
                mCompletedGames.setValue(new ArrayList<>());
                mActiveGamesCount.setValue("Active Games");
                mCompletedGamesCount.setValue("Completed Games");
            }
        });
        
        // Load games initially
        loadGames();
    }

    public LiveData<List<GameItem>> getInProgressGames() {
        return mInProgressGames;
    }

    public LiveData<List<GameItem>> getCompletedGames() {
        return mCompletedGames;
    }

    public LiveData<String> getActiveGamesCount() {
        return mActiveGamesCount;
    }

    public LiveData<String> getCompletedGamesCount() {
        return mCompletedGamesCount;
    }

    public LiveData<String> getNewGameCreated() {
        return newGameCreated;
    }
    
    public void clearNewGameCreated() {
        newGameCreated.setValue(null);
    }
    
    public LiveData<GameCreationData> getGameCreationEvent() {
        return gameCreationEvent;
    }

    public LiveData<GameCreationState> getGameCreationState() {
        return gameCreationState;
    }

    public boolean isGameCreationInProgress() {
        return creationInProgress;
    }

    public void resetGameCreationState() {
        if (!creationInProgress) {
            activeCreationRequest = null;
            retryQueued = false;
            gameCreationState.setValue(new GameCreationState(GameCreationStatus.IDLE, null));
        }
    }
    
    public void clearGameCreationEvent() {
        gameCreationEvent.setValue(null);
    }

    public void loadGames() {
        gameRepository.startDashboardListener();
        playerStatsRepository.start();
        leaderboardRepository.start();
    }

    public LiveData<PlayerStats> getPlayerStats() {
        return playerStatsRepository.getStats();
    }

    public LiveData<Leaderboard> getLeaderboard() {
        return leaderboard;
    }

    public LiveData<Map<String, String>> getAccountDisplayNames() {
        return accountDisplayNames;
    }

    public LiveData<Map<String, String>> getPhotoUrlsByUserId() {
        return photoUrlsByUserId;
    }

    public LiveData<Map<String, Long>> getProfileVersionsByUserId() {
        return profileVersionsByUserId;
    }

    private void rebuildLeaderboard() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        Map<String, String> accountNames = accountDisplayNames.getValue();
        Leaderboard board = Leaderboard.from(
                leaderboardRepository.getAllStats().getValue(),
                selectedPeriod.getValue(),
                user == null ? null : user.getUid(),
                accountNames);
        leaderboard.setValue(Leaderboard.withShortDisplayNames(board, accountNames));
    }

    private void loadAccountDisplayNames() {
        appUserRepository.getUsersCached(new AppUserRepository.UsersCallback() {
            @Override
            public void onSuccess(List<AppUser> users) {
                Map<String, String> displayNames = indexAccountDisplayNames(users);
                accountDisplayNames.setValue(displayNames);
                gameRepository.setAccountDisplayNames(displayNames);
                photoUrlsByUserId.setValue(UserProfileIndex.photoUrlsByUserId(users));
                profileVersionsByUserId.setValue(UserProfileIndex.profileVersionsByUserId(users));
            }

            @Override
            public void onFailure(Exception exception) {
                // Stats-only fallback still shortens multi-word names where possible.
            }
        });
    }

    private static Map<String, String> indexAccountDisplayNames(List<AppUser> users) {
        Map<String, String> byUserId = new HashMap<>();
        if (users == null) {
            return byUserId;
        }
        for (AppUser user : users) {
            if (user == null || user.getUserId() == null) {
                continue;
            }
            String displayName = preferredAccountName(user);
            if (displayName != null) {
                byUserId.put(user.getUserId(), displayName);
            }
        }
        return byUserId;
    }

    private static String preferredAccountName(AppUser user) {
        String displayName = user.getDisplayName();
        if (displayName != null && !displayName.trim().isEmpty()) {
            return displayName.trim();
        }
        return null;
    }

    public LiveData<Boolean> getShowAllGames() {
        return showAllGames;
    }

    /**
     * Switches the games list between the user's own games and every game. Performance figures are
     * always personal and are unaffected by this scope.
     */
    public void setShowAllGames(boolean showAll) {
        if (Boolean.valueOf(showAll).equals(showAllGames.getValue())) {
            return;
        }
        showAllGames.setValue(showAll);
        gameRepository.setShowAllGames(showAll);
    }

    public LiveData<StatsPeriod> getSelectedPeriod() {
        return selectedPeriod;
    }

    /** Local only: every period is already present in the single stats document. */
    public void setSelectedPeriod(StatsPeriod period) {
        if (period != null && period != selectedPeriod.getValue()) {
            selectedPeriod.setValue(period);
        }
    }

    /** Resolves the bucket for a period, never null. */
    public PlayerStats.Bucket bucketFor(PlayerStats stats, StatsPeriod period) {
        if (period == null) {
            return new PlayerStats.Bucket();
        }
        return period.bucketOf(stats);
    }

    public void refreshCreatorDashboardRows() {
        gameRepository.refreshCreatorDashboardRows();
    }

    public void joinGame(GameItem game) {
        joinGame(game, "player"); // Default to player
    }
    
    public void joinGame(GameItem game, String joinType) {
        // TODO: Implement join game functionality
        // This could involve:
        // 1. Adding current user to the game as specified role (player/moderator)
        // 2. Navigating to game screen
        // 3. Updating game state
        // joinType can be "player" or "moderator"
    }

    public void createNewGame(double gamePointFactor, double boardAdjustmentPercentage) {
        createNewGame(gamePointFactor, boardAdjustmentPercentage, null);
    }

    public void createNewGame(double gamePointFactor, double boardAdjustmentPercentage, String optionalDisplayName) {
        if (creationInProgress) {
            return;
        }
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        if (currentUser == null) {
            gameCreationState.setValue(new GameCreationState(
                    GameCreationStatus.ERROR,
                    "Your session is unavailable. Sign in again and retry."));
            return;
        }
        String creatorName = CurrentUserProfileSession.getDisplayName();
        activeCreationRequest = new CreationRequest(
                UUID.randomUUID().toString(),
                GameCreationWriter.generateGameId(),
                PinUtils.generatePin(),
                currentUser.getUid(),
                creatorName != null ? creatorName : "Player",
                gamePointFactor,
                boardAdjustmentPercentage,
                optionalDisplayName != null ? optionalDisplayName.trim() : "");
        retryQueued = false;
        runCreationTransaction(activeCreationRequest);
    }

    public void retryGameCreation() {
        if (activeCreationRequest == null) {
            gameCreationState.setValue(new GameCreationState(
                    GameCreationStatus.ERROR,
                    "Nothing to retry. Enter the game details again."));
            return;
        }
        if (creationInProgress) {
            retryQueued = true;
            gameCreationState.setValue(new GameCreationState(
                    GameCreationStatus.RETRY_QUEUED,
                    "Retry ready. Waiting for the current attempt to finish safely…"));
            return;
        }
        retryQueued = false;
        runCreationTransaction(activeCreationRequest);
    }

    private void runCreationTransaction(CreationRequest request) {
        creationInProgress = true;
        gameCreationState.setValue(new GameCreationState(
                GameCreationStatus.CREATING,
                "Creating game securely…"));
        scheduleCreationSlowNotice(request);

        Map<String, Map<String, Object>> playersById = new java.util.LinkedHashMap<>();
        List<String> playerOrder = new ArrayList<>();
        Map<String, Object> creatorPlayer = new HashMap<>();
        String creatorPlayerId = java.util.UUID.randomUUID().toString();
        creatorPlayer.put("playerId", creatorPlayerId);
        String creatorPlayerName = DisplayNameUtils.firstNameLastInitial(request.creatorName);
        if (creatorPlayerName.isEmpty()) {
            creatorPlayerName = "You";
        }
        creatorPlayer.put("name", creatorPlayerName);
        creatorPlayer.put("scores", new ArrayList<>(java.util.Collections.nCopies(10, -1)));
        creatorPlayer.put("randomNumber", null);
        creatorPlayer.put("isCreator", true); // Mark as creator
        creatorPlayer.put("userId", request.creatorUserId);
        playersById.put(creatorPlayerId, creatorPlayer);
        playerOrder.add(creatorPlayerId);

        // Seeds the My Games filter; additional players are selected from appUser_v2 in edit mode.
        GameCreationWriter.write(
                new GameCreationWriter.Request(
                        request.requestId,
                        request.gameId,
                        request.pin,
                        request.creatorUserId,
                        request.displayName,
                        request.gamePointFactor,
                        request.boardAdjustmentPercentage,
                        playersById,
                        playerOrder,
                        java.util.Collections.singletonList(request.creatorUserId)),
                new GameCreationWriter.Callback() {
                    @Override
                    public void onSuccess(String gameId) {
                        handleCreationSuccess(request);
                    }

                    @Override
                    public void onFailure(Exception error) {
                        handleCreationFailure(request, error);
                    }
                });
    }

    private void scheduleCreationSlowNotice(CreationRequest request) {
        cancelCreationSlowNotice();
        creationSlowNotice = () -> {
            if (creationInProgress && activeCreationRequest == request) {
                gameCreationState.setValue(new GameCreationState(
                        GameCreationStatus.SLOW,
                        "The network is taking longer than expected. You can queue one safe retry."));
            }
        };
        creationHandler.postDelayed(
                creationSlowNotice,
                GameCreationPolicy.SLOW_NETWORK_NOTICE_MS);
    }

    private void handleCreationSuccess(CreationRequest request) {
        if (activeCreationRequest != request) {
            return;
        }
        cancelCreationSlowNotice();
        creationInProgress = false;
        retryQueued = false;
        gameCreationState.setValue(new GameCreationState(
                GameCreationStatus.SUCCESS,
                "Game created successfully."));
        newGameCreated.setValue(request.gameId);
        gameCreationEvent.setValue(new GameCreationData(
                request.gameId, request.creatorName, request.gamePointFactor));
        android.util.Log.d("GameCreation", "Atomic game creation committed");
    }

    private void handleCreationFailure(CreationRequest request, Exception error) {
        if (activeCreationRequest != request) {
            return;
        }
        cancelCreationSlowNotice();
        creationInProgress = false;
        android.util.Log.e("GameCreation", "Atomic game creation failed", error);
        if (retryQueued) {
            retryQueued = false;
            runCreationTransaction(request);
            return;
        }
        gameCreationState.setValue(new GameCreationState(
                GameCreationStatus.ERROR,
                creationErrorMessage(error)));
    }

    private static String creationErrorMessage(Exception error) {
        if (error instanceof FirebaseFirestoreException) {
            FirebaseFirestoreException.Code code =
                    ((FirebaseFirestoreException) error).getCode();
            if (code == FirebaseFirestoreException.Code.UNAVAILABLE
                    || code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED) {
                return "Could not reach the server. Check your internet connection and retry.";
            }
            if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                return "Permission denied while creating the game. Sign in again or contact support.";
            }
        }
        String detail = error.getMessage();
        return detail != null ? detail : "Game creation failed. Please retry.";
    }

    private void cancelCreationSlowNotice() {
        if (creationSlowNotice != null) {
            creationHandler.removeCallbacks(creationSlowNotice);
            creationSlowNotice = null;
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
    
    @Override
    protected void onCleared() {
        AppUserRepository.removeDirectoryChangeListener(directoryChangeListener);
        super.onCleared();
        cancelCreationSlowNotice();
        playerStatsRepository.stop();
        // The leaderboard listener is shared with the player ranking screen, so navigating there
        // must not tear it down. Sign-out stops it in MainActivity.
        // Clean up listeners when ViewModel is destroyed
        if (gameRepository != null) {
            gameRepository.removeListeners();
        }
    }
}
