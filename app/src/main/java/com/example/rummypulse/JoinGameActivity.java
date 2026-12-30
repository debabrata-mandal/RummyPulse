package com.example.rummypulse;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.animation.ValueAnimator;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.CountDownTimer;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.LayoutInflater;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import androidx.lifecycle.ViewModelProvider;

import com.example.rummypulse.data.AppUser;
import com.example.rummypulse.data.AppUserDirectoryFilter;
import com.example.rummypulse.data.AppUserRepository;
import com.example.rummypulse.data.AppUserRoleSession;
import com.example.rummypulse.data.FirestoreCollections;
import com.example.rummypulse.data.GameAuth;
import com.example.rummypulse.data.GamePointsCalculator;
import com.example.rummypulse.data.GameViewApproval;
import com.example.rummypulse.data.GameViewApprovalStatus;
import com.example.rummypulse.data.Player;
import com.example.rummypulse.data.RoundScoreDraft;
import com.example.rummypulse.data.RoundScorePatch;
import com.example.rummypulse.databinding.ActivityJoinGameBinding;
import com.example.rummypulse.service.GroqGameNameService;
import com.example.rummypulse.data.GameRepository;
import com.example.rummypulse.data.GameDataSchema;
import com.example.rummypulse.data.GameIntegrityResult;
import com.example.rummypulse.data.GameIntegrityValidator;
import com.example.rummypulse.data.sync.GameOperationPayload;
import com.example.rummypulse.data.sync.GameOperationProjector;
import com.example.rummypulse.data.sync.GameOperationRepository;
import com.example.rummypulse.data.sync.GameOperationType;
import com.example.rummypulse.ui.join.GameRaceChartView;
import com.example.rummypulse.ui.join.JoinGameViewModel;
import com.example.rummypulse.ui.join.PlayerRoundStatistics;
import com.example.rummypulse.ui.join.PlayerRoundStatisticsCalculator;
import com.example.rummypulse.ui.join.RoundResultCalculator;
import com.example.rummypulse.ui.join.RoundSegmentBar;
import com.example.rummypulse.utils.ChristmasJinglePlayer;
import com.example.rummypulse.utils.DisplayNameUtils;
import com.example.rummypulse.utils.EditTimeFormatter;
import com.example.rummypulse.utils.CurrentUserProfileSession;
import com.example.rummypulse.utils.ModernToast;
import com.example.rummypulse.utils.ProfileAvatarBinder;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.journeyapps.barcodescanner.BarcodeEncoder;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class JoinGameActivity extends AppCompatActivity {
    private boolean initialGameJoinStarted;
    private boolean syncedEditActionInProgress;
    /** Set when a copy starts while holding edit access, so the old game is released afterwards. */
    private boolean releaseEditAccessAfterCopy;

    private JoinGameViewModel viewModel;
    private GameOperationRepository operationRepository;
    private ActivityJoinGameBinding binding;
    private String currentGameId;
    
    // Track previous ranks for animation
    private java.util.Map<String, Integer> previousRanks = new java.util.HashMap<>();
    /** Player row whose detail is open, or null when every row is closed. */
    private String expandedPlayerCardId;
    /** Whether the race chart is folded away for this session. */
    private boolean racePanelCollapsed;
    /** Direction of each player's last rank change: 1 for a climb, -1 for a drop. */
    private final java.util.Map<String, Integer> rankMovementByPlayerId = new java.util.HashMap<>();
    
    // Firestore listener for real-time updates
    private com.google.firebase.firestore.ListenerRegistration gameDataListener;
    private com.google.firebase.firestore.ListenerRegistration gameDefaultsListener;
    
    // Network monitoring
    private android.net.ConnectivityManager.NetworkCallback networkCallback;
    private boolean isConnected = true;
    private android.os.Handler reconnectHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    
    // Text-to-Speech
    private android.speech.tts.TextToSpeech textToSpeech;
    private boolean ttsInitialized = false;
    private android.os.Handler ttsHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private java.util.Map<String, Runnable> announcementRunnables = new java.util.HashMap<>();
    private java.util.Locale currentTtsLocale; // Will be loaded from preferences
    
    // Track previous scores for view mode announcements
    private java.util.Map<String, java.util.List<Integer>> previousPlayerScores = new java.util.HashMap<>();
    private boolean gameCompletionAnnounced = false;
    
    // Anti-spam: Track last announced values per player-round to prevent duplicate announcements
    private java.util.Map<String, Integer> lastAnnouncedScores = new java.util.HashMap<>();
    
    // Announcement queue management
    private java.util.Queue<Runnable> announcementQueue = new java.util.LinkedList<>();
    private boolean isAnnouncementInProgress = false;
    private static final long ANNOUNCEMENT_GAP_MS = 1000; // 1 second gap between announcements
    
    // Timing constants
    private static final long EDIT_MODE_DEBOUNCE_MS = 4000; // 4 seconds for edit mode
    private static final String REAL_PLAYER_CARD_TAG = "real_player_card";

    private enum PlayerListSortMode {
        GAME_ORDER,
        GAME_POINTS_ORDER
    }

    private PlayerListSortMode playerListSortMode = PlayerListSortMode.GAME_ORDER;
    private static final long VIEW_MODE_DEBOUNCE_MS = 2000; // 2 seconds for view mode
    private static final long BULK_UPDATE_DEBOUNCE_MS = 6000; // 6 seconds for bulk updates
    private static final long GAME_COMPLETION_BUFFER_MS = 2000; // 2 seconds buffer after pending announcements
    private static final long MAX_GAME_COMPLETION_DELAY_MS = 10000; // Maximum 10 seconds delay
    /** Every game is ten rounds; the round indicator draws one segment per round. */
    private static final int TOTAL_ROUNDS = 10;
    /** Must match {@code android:maxLength} on {@code edit_dialog_score}. */
    private static final int MAX_ROUND_SCORE = 999;
    private static final String ROUND_DRAFT_PREFERENCES = "round_score_drafts";
    private static final String PENDING_ROUND_PREFERENCES = "pending_round_scores";
    /** Completed-round count from the last observed game state; -1 until the first load. */
    private int lastObservedCompletedRound = -1;
    @Nullable
    private Dialog roundResultDialog;
    
    // Bulk update detection
    private long lastScoreChangeTime = 0;
    private int scoreChangesInWindow = 0;
    
    // Utterance ID counter for TTS tracking
    private int utteranceIdCounter = 0;

    /** Sequential score-entry dialog; dismissed in {@link #onPause()} to avoid leaks. */
    private AlertDialog activeSequentialScoreDialog;
    /** Scores remain local until every required player in this round is reviewed. */
    private RoundScoreDraft activeRoundScoreDraft;
    private boolean restoringPendingRounds;
    private boolean applyingProjectedGameState;
    private boolean projectingPendingGameState;
    private boolean pendingRoundSyncInProgress;
    private boolean legacyPendingRoundsMigrationStarted;
    private boolean roomDraftLoaded;
    private String cachedRoomDraft;
    private Runnable pendingRoundAfterSync;
    /** Player selected from the read-only gamePoints board for round-score details. */
    private String selectedViewRoundPlayerKey;
    /** Baseline for the view-mode header rank delta: whose rank it was, and what it was. */
    private String previousFocusPositionKey;
    private int previousFocusPosition;
    private String lastIntegrityWarningKey;

    /** Global admins may manage view requests without holding game edit access. */
    private boolean isAppAdmin;
    private AlertDialog copyGameDialog;
    private final AppUserRepository appUserRepository = new AppUserRepository();
    private List<AppUser> cachedDirectoryUsers;
    /** Mapped user IDs already looked up once, so an unreadable account cannot repeat the query. */
    private final java.util.Set<String> requestedDirectoryUserIds = new java.util.HashSet<>();
    private final AppUserRepository.DirectoryChangeListener directoryChangeListener =
            changedUsers -> runOnUiThread(() -> {
                if (!isFinishing() && cachedDirectoryUsers != null) {
                    prefetchPlayerDirectory();
                }
            });
    private final java.util.Set<String> pendingPlayerIds =
            new java.util.HashSet<>();
    private final java.util.Map<java.util.UUID, androidx.work.WorkInfo.State>
            observedOperationWorkStates = new java.util.HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        
        // Initialize ViewBinding
        binding = ActivityJoinGameBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        // Set up toolbar
        setSupportActionBar(binding.toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setDisplayShowHomeEnabled(true);
        }

        // Initialize ViewModel
        viewModel = new ViewModelProvider(this).get(JoinGameViewModel.class);
        operationRepository = GameOperationRepository.getInstance(getApplicationContext());
        AppUserRepository.addDirectoryChangeListener(directoryChangeListener);

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                handleBackPress();
            }
        });

        // Initialize views
        initializeViews();
        setupClickListeners();
        observeViewModel();
        observeCopyGame();
        observeOperationSync();
        setupAdminRoleObserver();
        
        // Setup network monitoring
        setupNetworkMonitoring();
        
        // Load saved language preference
        currentTtsLocale = loadLanguagePreference();
        
        // Initialize Text-to-Speech
        initializeTextToSpeech();

        // Get game ID from intent if available
        Intent intent = getIntent();
        if (intent != null && intent.hasExtra("GAME_ID")) {
            String gameId = intent.getStringExtra("GAME_ID");
            String joinType = intent.getStringExtra("JOIN_TYPE");
            
            if (gameId != null) {
                currentGameId = gameId; // Store the game ID
                applyGameHeaderText();

                // Keep toolbar title as "Game View" only
                if (getSupportActionBar() != null) {
                    getSupportActionBar().setTitle("Game View");
                }
                
                // Join only after Firebase confirms the resumed session.
            }
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        handleBackPress();
        return true;
    }
    
    private void handleBackPress() {
        // Check if user has edit access
        Boolean editAccess = viewModel.getEditAccessGranted().getValue();
        if (editAccess != null && editAccess) {
            // Show warning dialog before exiting edit mode
            showExitWarningDialog();
        } else {
            // Normal exit for view mode
            finish();
        }
    }
    
    private void showExitWarningDialog() {
        // Create custom dialog
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.setContentView(R.layout.dialog_exit_edit_mode);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        dialog.setCancelable(true);
        
        // Get views
        android.widget.CheckBox checkboxTransferAccess = dialog.findViewById(R.id.checkbox_transfer_access);
        View rowTransferAccess = dialog.findViewById(R.id.row_transfer_access);
        Button btnStay = dialog.findViewById(R.id.btn_stay);
        Button btnExit = dialog.findViewById(R.id.btn_exit);

        rowTransferAccess.setOnClickListener(v ->
                checkboxTransferAccess.setChecked(!checkboxTransferAccess.isChecked()));
        checkboxTransferAccess.setOnCheckedChangeListener((buttonView, isChecked) ->
                btnExit.setText(isChecked
                        ? R.string.exit_dialog_transfer_leave
                        : R.string.exit_dialog_leave));
        
        // Set up buttons
        btnStay.setOnClickListener(v -> dialog.dismiss());
        
        btnExit.setOnClickListener(v -> {
            dialog.dismiss();
            boolean transferAccess = checkboxTransferAccess.isChecked() && currentGameId != null;
            if (transferAccess) {
                beginTransferWhenSynced();
            } else {
                finish();
            }
        });

        dialog.show();
        applyActionDialogWidth(dialog);
    }

    private void beginTransferWhenSynced() {
        awaitEditChangesSynced(
                "Finish or sync pending round scores before transferring access.",
                "Finish the saved round before transferring access.",
                "Syncing before transfer",
                "Game changes are not ready to transfer. Please retry.",
                this::beginTransferWhenSynced,
                (gameId, waiting) -> viewModel.transferEditAccess(gameId,
                        new JoinGameViewModel.TransferCallback() {
                    @Override
                    public void onSuccess(String newPin, long newPinGeneration) {
                        waiting.dismiss();
                        syncedEditActionInProgress = false;
                        clearSavedPin(gameId);
                        showTransferAccessPinDialog(newPin);
                    }

                    @Override
                    public void onError(String message) {
                        waiting.dismiss();
                        syncedEditActionInProgress = false;
                        ModernToast.error(JoinGameActivity.this, message);
                    }
                }));
    }

    private interface SyncedEditAction {
        /** Runs once every edit is saved; must dismiss {@code waiting} and clear the in-progress flag. */
        void run(String gameId, AlertDialog waiting);
    }

    /**
     * Before giving up edit access, makes sure no round scores are pending and every queued game
     * change has reached the server, so nothing written under this edit session is lost.
     */
    private void awaitEditChangesSynced(String pendingRoundsMessage, String savedDraftMessage,
            String waitingTitle, String notReadyMessage, Runnable retry,
            SyncedEditAction onSynced) {
        if (syncedEditActionInProgress || currentGameId == null || operationRepository == null) return;
        if (!com.example.rummypulse.utils.VerifiedSessionGate.isVerified(currentUserUid())) {
            com.example.rummypulse.utils.VerifiedSessionGate.require(this, retry);
            return;
        }
        if (activeRoundScoreDraft != null || !loadPendingRounds().isEmpty()) {
            retryPendingRoundSaves(null);
            ModernToast.warning(this, pendingRoundsMessage);
            return;
        }
        String gameId = currentGameId;
        long editGeneration = viewModel.getActiveEditGeneration();
        operationRepository.hasRoundDraft(gameId, editGeneration, hasDraft -> {
            if (isFinishing() || isDestroyed()) return;
            if (hasDraft) {
                ModernToast.warning(this, savedDraftMessage);
                return;
            }
            syncedEditActionInProgress = true;
            ProgressBar progress = new ProgressBar(this);
            int padding = Math.round(24 * getResources().getDisplayMetrics().density);
            progress.setPadding(padding, padding, padding, padding);
            AlertDialog waiting = new AlertDialog.Builder(this, R.style.DarkDialogTheme)
                    .setTitle(waitingTitle)
                    .setMessage("Waiting for all game changes to be saved…")
                    .setView(progress)
                    .setCancelable(false)
                    .create();
            waiting.show();
            operationRepository.awaitIdle(gameId, 45_000, (ready, reason) -> {
                if (isFinishing() || isDestroyed()) return;
                if (!ready || !loadPendingRounds().isEmpty() || activeRoundScoreDraft != null
                        || !com.example.rummypulse.utils.VerifiedSessionGate.isVerified(currentUserUid())
                        || !Boolean.TRUE.equals(viewModel.getEditAccessGranted().getValue())
                        || editGeneration != viewModel.getActiveEditGeneration()) {
                    waiting.dismiss();
                    syncedEditActionInProgress = false;
                    ModernToast.warning(this, reason == null ? notReadyMessage : reason);
                    return;
                }
                onSynced.run(gameId, waiting);
            });
        });
    }

    private String currentUserUid() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return user == null ? null : user.getUid();
    }

    private void observeOperationSync() {
        androidx.work.WorkManager.getInstance(getApplicationContext())
                .getWorkInfosByTagLiveData("game-operation-sync")
                .observe(this, workInfos -> {
                    if (currentGameId == null || workInfos == null) {
                        return;
                    }
                    boolean completedForGame = false;
                    String gameTag = "game-operation-sync-" + currentGameId;
                    for (androidx.work.WorkInfo workInfo : workInfos) {
                        androidx.work.WorkInfo.State previousState =
                                observedOperationWorkStates.put(
                                        workInfo.getId(), workInfo.getState());
                        if (previousState != null
                                && previousState
                                != androidx.work.WorkInfo.State.SUCCEEDED
                                && workInfo.getTags().contains(gameTag)
                                && workInfo.getState()
                                == androidx.work.WorkInfo.State.SUCCEEDED) {
                            completedForGame = true;
                        }
                    }
                    refreshPendingOperationMarkers();
                    if (completedForGame && isNetworkAvailable()) {
                        fetchFreshGameData();
                    }
                });
    }

    private static final long TRANSFER_PIN_DONE_COUNTDOWN_MS = 10_000L;

    private void showTransferAccessPinDialog(String pin) {
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.setContentView(R.layout.dialog_transfer_access_pin);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        dialog.setCancelable(false);

        TextView textPin = dialog.findViewById(R.id.text_transfer_pin);
        textPin.setText(pin);

        Button btnDone = dialog.findViewById(R.id.btn_transfer_pin_done);
        int totalSec = (int) (TRANSFER_PIN_DONE_COUNTDOWN_MS / 1000);
        btnDone.setText(getString(R.string.transfer_pin_done_countdown, totalSec));

        final CountDownTimer[] timerRef = new CountDownTimer[1];
        final boolean[] completed = {false};
        Runnable complete = () -> {
            synchronized (completed) {
                if (completed[0]) {
                    return;
                }
                completed[0] = true;
            }
            if (timerRef[0] != null) {
                timerRef[0].cancel();
            }
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
            if (!isFinishing() && !isDestroyed()) {
                finish();
            }
        };

        timerRef[0] = new CountDownTimer(TRANSFER_PIN_DONE_COUNTDOWN_MS, 1000L) {
            @Override
            public void onTick(long millisUntilFinished) {
                int sec = Math.max(1, (int) ((millisUntilFinished + 999) / 1000));
                btnDone.setText(getString(R.string.transfer_pin_done_countdown, sec));
            }

            @Override
            public void onFinish() {
                btnDone.setText(R.string.transfer_pin_done);
                complete.run();
            }
        };

        dialog.setOnDismissListener(d -> {
            if (timerRef[0] != null) {
                timerRef[0].cancel();
            }
        });

        btnDone.setOnClickListener(v -> complete.run());

        dialog.show();
        applyActionDialogWidth(dialog);
        timerRef[0].start();
    }

    private void applyActionDialogWidth(android.app.Dialog dialog) {
        Window window = dialog.getWindow();
        if (window == null) {
            return;
        }
        android.util.DisplayMetrics displayMetrics = getResources().getDisplayMetrics();
        int maxWidthPx = Math.round(420 * displayMetrics.density);
        int horizontalMarginsPx = Math.round(32 * displayMetrics.density);
        int widthPx = Math.min(
                displayMetrics.widthPixels - horizontalMarginsPx,
                maxWidthPx);
        window.setLayout(widthPx, WindowManager.LayoutParams.WRAP_CONTENT);
    }
    
    @Override
    protected void onResume() {
        super.onResume();
        com.example.rummypulse.utils.VerifiedSessionGate.require(
                this, this::resumeVerifiedGameSession);
    }

    private void resumeVerifiedGameSession() {
        boolean returningToGame = initialGameJoinStarted;
        if (!initialGameJoinStarted && currentGameId != null) {
            initialGameJoinStarted = true;
            if (getIntent().getBooleanExtra("IS_CREATOR", false)) {
                ModernToast.success(this, "🎮 Welcome to your new game!");
                joinGameAsCreator(currentGameId);
            } else {
                joinGame(currentGameId);
            }
        }
        if (operationRepository != null && currentGameId != null && isNetworkAvailable()) {
            operationRepository.resumePendingSync(currentGameId);
        }
        setupGameDefaultsListener();
        checkEditSessionIfNeeded(() -> retryPendingRoundSaves(null));
        if (returningToGame) {
            AppUserRoleSession.getInstance().refreshForCurrentUser();
        }
    }

    private void setupAdminRoleObserver() {
        AppUserRoleSession.getInstance().getRole().observe(this, role -> {
            isAppAdmin = role == AppUserRoleSession.Role.ADMIN;
            invalidateOptionsMenu();
            refreshViewRequestsSection();
        });
    }

    private void refreshViewRequestsSection() {
        if (viewModel != null) {
            updateViewRequestsSectionVisibility();
        }
    }

    private void checkEditSessionIfNeeded(Runnable onStillValid) {
        if (currentGameId == null) {
            return;
        }
        Boolean editAccess = viewModel.getEditAccessGranted().getValue();
        if (editAccess == null || !editAccess) {
            return;
        }
        long localGen = viewModel.getActiveEditGeneration();
        if (localGen <= 0) {
            localGen = getSavedPinGeneration(currentGameId);
        }
        viewModel.validateEditSessionOnReconnect(currentGameId, localGen, onStillValid);
    }

    private void refreshStandingsUi(com.example.rummypulse.data.GameData gameData) {
        if (gameData == null) {
            return;
        }
        updateGameInfoHeader(gameData);
        generateStandingsTable(gameData);
        updateStandingsInfo(gameData);
    }
    
    /**
     * Initialize Text-to-Speech engine with Bengali language support
     */
    private void initializeTextToSpeech() {
        textToSpeech = new android.speech.tts.TextToSpeech(this, status -> {
            if (status == android.speech.tts.TextToSpeech.SUCCESS) {
                // Try Bengali first, fall back to English if not available
                int result = textToSpeech.setLanguage(currentTtsLocale);
                
                if (result == android.speech.tts.TextToSpeech.LANG_MISSING_DATA || 
                    result == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
                    // Bengali not available, fall back to English
                    System.out.println("Bengali TTS not available, falling back to English");
                    currentTtsLocale = java.util.Locale.US;
                    result = textToSpeech.setLanguage(currentTtsLocale);
                }
                
                if (result != android.speech.tts.TextToSpeech.LANG_MISSING_DATA && 
                    result != android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
                    ttsInitialized = true;
                    System.out.println("TTS initialized successfully with locale: " + currentTtsLocale.getDisplayLanguage());
                    System.out.println("TTS initialized successfully with locale: " + currentTtsLocale.getDisplayLanguage());
                    
                    // Set up utterance progress listener to know when speech completes
                    textToSpeech.setOnUtteranceProgressListener(new android.speech.tts.UtteranceProgressListener() {
                        @Override
                        public void onStart(String utteranceId) {
                            System.out.println("TTS: Started speaking utterance: " + utteranceId);
                        }

                        @Override
                        public void onDone(String utteranceId) {
                            System.out.println("TTS: Finished speaking utterance: " + utteranceId);
                            // Process next announcement after this one completes
                            ttsHandler.postDelayed(() -> {
                                isAnnouncementInProgress = false;
                                processAnnouncementQueue();
                            }, ANNOUNCEMENT_GAP_MS);
                        }

                        @Override
                        public void onError(String utteranceId) {
                            System.err.println("TTS: Error speaking utterance: " + utteranceId);
                            // Still process next announcement on error
                            ttsHandler.postDelayed(() -> {
                                isAnnouncementInProgress = false;
                                processAnnouncementQueue();
                            }, ANNOUNCEMENT_GAP_MS);
                        }
                    });
                } else {
                    System.out.println("TTS language not supported");
                }
            } else {
                System.out.println("TTS initialization failed");
            }
        });
    }
    
    /**
     * Announce player name and score with context-aware debounce and anti-spam
     * @param playerName Name of the player
     * @param score Score entered
     * @param playerIndex Index of the player (for unique key)
     * @param round Round number (1-based)
     * @param isEditMode True if in edit mode, false if in view mode
     */
    private void announceScoreWithDebounce(String playerName, int score, int playerIndex, int round, boolean isEditMode) {
        // Check if muted
        if (com.example.rummypulse.utils.LanguagePreferenceManager.isMuted(this)) {
            return;
        }
        
        if (!ttsInitialized || textToSpeech == null) {
            return;
        }
        
        // Anti-spam: Check if this exact score was already announced for this player-round
        String scoreKey = "player_" + playerIndex + "_round_" + round;
        Integer lastAnnouncedScore = lastAnnouncedScores.get(scoreKey);
        if (lastAnnouncedScore != null && lastAnnouncedScore == score) {
            System.out.println("TTS: Skipping duplicate announcement");
            return;
        }
        
        // Create unique key for this player
        String key = "player_" + playerIndex;
        
        // Cancel any pending announcement for this player
        Runnable existingRunnable = announcementRunnables.get(key);
        if (existingRunnable != null) {
            ttsHandler.removeCallbacks(existingRunnable);
        }
        
        // Detect bulk updates: multiple score changes within 1 second
        long currentTime = System.currentTimeMillis();
        if (currentTime - lastScoreChangeTime < 1000) {
            scoreChangesInWindow++;
        } else {
            scoreChangesInWindow = 1;
        }
        lastScoreChangeTime = currentTime;
        
        // Determine debounce delay based on context
        long debounceDelay;
        if (scoreChangesInWindow > 2) {
            // Bulk update detected: use longer delay
            debounceDelay = BULK_UPDATE_DEBOUNCE_MS;
            System.out.println("TTS: Bulk update detected, using " + debounceDelay + "ms delay");
        } else if (isEditMode) {
            // Edit mode: user is actively typing
            debounceDelay = EDIT_MODE_DEBOUNCE_MS;
        } else {
            // View mode: Firebase update, faster response
            debounceDelay = VIEW_MODE_DEBOUNCE_MS;
        }
        
        // Create new announcement runnable
        Runnable announcementRunnable = () -> {
            announceScore(playerName, score, round);
            announcementRunnables.remove(key);
            // Update last announced score for anti-spam
            lastAnnouncedScores.put(scoreKey, score);
        };
        
        // Store and schedule the announcement
        announcementRunnables.put(key, announcementRunnable);
        ttsHandler.postDelayed(announcementRunnable, debounceDelay);
        
        System.out.println("TTS: Scheduled score announcement with " + debounceDelay + "ms delay");
    }
    
    /**
     * Overloaded method for backward compatibility (defaults to edit mode)
     */
    private void announceScoreWithDebounce(String playerName, int score, int playerIndex, int round) {
        announceScoreWithDebounce(playerName, score, playerIndex, round, true);
    }
    
    /**
     * Announce player name and score using TTS with queue management
     * Supports Bengali and English announcements
     * @param playerName Name of the player
     * @param score Score to announce
     * @param round Round number (1-based)
     */
    private void announceScore(String playerName, int score, int round) {
        if (!ttsInitialized || textToSpeech == null) {
            return;
        }
        
        // Skip announcement for -1 (placeholder value)
        if (score == -1) {
            return;
        }
        
        // Create announcement text based on current locale
        String announcement;
        if (currentTtsLocale.getLanguage().equals("bn")) {
            // Bengali announcement: "খেলোয়াড় X রাউন্ড X এ xxx পয়েন্ট স্কোর করেছে"
            announcement = playerName + " রাউন্ড " + round + " এ " + score + " পয়েন্ট স্কোর করেছে";
        } else {
            // English announcement: "Player X score xxx point in round X"
            announcement = playerName + " score " + score + " point in round " + round;
        }
        
        // Add to queue instead of speaking directly
        queueAnnouncement(() -> {
            String utteranceId = "score_" + (utteranceIdCounter++);
            
            android.os.Bundle params = new android.os.Bundle();
            textToSpeech.speak(announcement, android.speech.tts.TextToSpeech.QUEUE_FLUSH, params, utteranceId);
            System.out.println("TTS: Speaking announcement");
        });
    }
    
    /**
     * Queue an announcement with minimum gap between announcements
     * @param announcementRunnable The runnable that performs the TTS speak
     */
    private void queueAnnouncement(Runnable announcementRunnable) {
        announcementQueue.offer(announcementRunnable);
        processAnnouncementQueue();
    }
    
    /**
     * Process the announcement queue with gaps between announcements
     * The UtteranceProgressListener will trigger processing of the next announcement
     * when the current one completes
     */
    private void processAnnouncementQueue() {
        if (isAnnouncementInProgress || announcementQueue.isEmpty()) {
            return;
        }
        
        isAnnouncementInProgress = true;
        Runnable nextAnnouncement = announcementQueue.poll();
        
        if (nextAnnouncement != null) {
            // Execute the announcement (which will call textToSpeech.speak with utterance ID)
            // The UtteranceProgressListener.onDone will be called when speech completes,
            // which will then call processAnnouncementQueue again for the next announcement
            nextAnnouncement.run();
        } else {
            isAnnouncementInProgress = false;
        }
    }
    
    /**
     * Clear all pending announcements (used when TTS is disabled or activity destroyed)
     */
    private void clearAnnouncementQueue() {
        announcementQueue.clear();
        isAnnouncementInProgress = false;
    }
    
    /**
     * Check for score changes and announce them in view mode (for real-time updates)
     * @param gameData Current game data with updated scores
     */
    private void announceScoreChangesInViewMode(com.example.rummypulse.data.GameData gameData) {
        if (!ttsInitialized || textToSpeech == null || gameData == null || gameData.getPlayers() == null) {
            return;
        }
        
        // Check each player for score changes
        for (int i = 0; i < gameData.getPlayers().size(); i++) {
            com.example.rummypulse.data.Player player = gameData.getPlayers().get(i);
            String playerKey = "player_" + i + "_" + player.getName();
            
            java.util.List<Integer> currentScores = player.getScores();
            java.util.List<Integer> previousScores = previousPlayerScores.get(playerKey);
            
            if (currentScores != null) {
                if (previousScores == null) {
                    // First time seeing this player - store scores but don't announce
                    previousPlayerScores.put(playerKey, new java.util.ArrayList<>(currentScores));
                } else {
                    // Check for differences
                    for (int round = 0; round < Math.min(currentScores.size(), previousScores.size()); round++) {
                        Integer currentScore = currentScores.get(round);
                        Integer previousScore = previousScores.get(round);
                        
                        // If score changed and is valid (not -1)
                        if (currentScore != null && !currentScore.equals(previousScore) && currentScore != -1) {
                            // Announce the new score with VIEW MODE debounce (2 seconds - faster)
                            final int playerIndex = i;
                            final int scoreToAnnounce = currentScore;
                            final int roundNumber = round + 1; // Convert to 1-based
                            announceScoreWithDebounce(player.getName(), scoreToAnnounce, playerIndex, roundNumber, false);
                        }
                    }
                    
                    // Update stored scores
                    previousPlayerScores.put(playerKey, new java.util.ArrayList<>(currentScores));
                }
            }
        }
    }
    
    /**
     * Announce game completion results when all 10 rounds are finished
     * @param gameData Game data with all scores
     */
    private void announceGameCompletion(com.example.rummypulse.data.GameData gameData) {
        // Check if muted
        if (com.example.rummypulse.utils.LanguagePreferenceManager.isMuted(this)) {
            return;
        }
        
        if (!ttsInitialized || textToSpeech == null || gameData == null || gameCompletionAnnounced) {
            return;
        }
        
        // Check if game is actually completed
        if (!isGameCompleted(gameData)) {
            return;
        }
        
        gameCompletionAnnounced = true;
        
        // Calculate dynamic delay based on pending announcements
        long calculatedDelay = calculateGameCompletionDelay();
        
        System.out.println("TTS: Scheduling game completion announcement with dynamic delay of " + calculatedDelay + "ms");
        
        // Delay the game completion announcement to ensure all score announcements complete first
        ttsHandler.postDelayed(() -> {
            // Calculate standings
            java.util.List<PlayerStanding> standings = calculateStandings(gameData);
            
            // Calculate total boardAdjustment
            double totalBoardPoints = calculateTotalBoardPoints(gameData);
            
            // Sort by total score (ascending - lower is better)
            standings.sort((a, b) -> Integer.compare(a.totalScore, b.totalScore));
            
            // Build announcement based on current locale
            StringBuilder announcement = new StringBuilder();
            
            boolean bengali = currentTtsLocale.getLanguage().equals("bn");
            announcement.append(getString(bengali
                    ? R.string.game_completion_intro_bn
                    : R.string.game_completion_intro_en));
            for (PlayerStanding standing : standings) {
                String result = String.format(
                        Locale.getDefault(), "%+.0f", standing.finalGamePoints);
                announcement.append(getString(
                        bengali
                                ? R.string.game_completion_player_bn
                                : R.string.game_completion_player_en,
                        standing.player.getName(),
                        standing.totalScore,
                        result));
            }
            if (totalBoardPoints > 0) {
                String boardPoints = String.format(
                        Locale.getDefault(), "%.0f", totalBoardPoints);
                announcement.append(getString(
                        bengali
                                ? R.string.game_completion_board_bn
                                : R.string.game_completion_board_en,
                        boardPoints));
            }
            
            // Queue the announcement (don't speak directly)
            final String announcementText = announcement.toString();
            System.out.println("TTS: Speaking game completion announcement");
            
            queueAnnouncement(() -> {
                String utteranceId = "game_completion_" + (utteranceIdCounter++);
                
                android.os.Bundle params = new android.os.Bundle();
                textToSpeech.speak(announcementText, android.speech.tts.TextToSpeech.QUEUE_FLUSH, params, utteranceId);
            });
        }, calculatedDelay);
    }
    
    /**
     * Calculate dynamic delay for game completion announcement
     * Checks pending score announcements and adds buffer
     * @return Delay in milliseconds (capped at MAX_GAME_COMPLETION_DELAY_MS)
     */
    private long calculateGameCompletionDelay() {
        // Count pending score announcements
        int pendingAnnouncements = announcementRunnables.size();
        
        if (pendingAnnouncements == 0) {
            // No pending announcements, use minimum buffer
            return GAME_COMPLETION_BUFFER_MS;
        }
        
        // Calculate delay: longest debounce time + buffer
        // We use the maximum possible debounce (BULK_UPDATE or EDIT_MODE) + buffer
        long maxDebounceTime = Math.max(EDIT_MODE_DEBOUNCE_MS, BULK_UPDATE_DEBOUNCE_MS);
        long calculatedDelay = maxDebounceTime + GAME_COMPLETION_BUFFER_MS;
        
        // Cap at maximum delay
        long finalDelay = Math.min(calculatedDelay, MAX_GAME_COMPLETION_DELAY_MS);
        
        System.out.println("TTS: Pending announcements: " + pendingAnnouncements + 
                          ", calculated delay: " + calculatedDelay + "ms, final delay: " + finalDelay + "ms");
        
        return finalDelay;
    }

    @Override
    protected void onPause() {
        flushPendingGameSave();
        super.onPause();
        if (activeSequentialScoreDialog != null && activeSequentialScoreDialog.isShowing()) {
            activeSequentialScoreDialog.dismiss();
        }
        activeSequentialScoreDialog = null;
    }

    @Override
    protected void onStart() {
        super.onStart();
        ChristmasJinglePlayer.playContinuously(this, this);
    }

    @Override
    protected void onStop() {
        super.onStop();
        ChristmasJinglePlayer.stop(this);
        dismissRoundResultOverlay();
    }

    /** Covers rounds finished here (edit mode) and rounds arriving live from another device (view mode). */
    private void playJingleIfNewRoundCompleted(com.example.rummypulse.data.GameData gameData) {
        if (gameData.getPlayers() == null || gameData.getPlayers().isEmpty()) {
            return;
        }
        int completedRounds = findLastCompletedRound(gameData);
        if (lastObservedCompletedRound >= 0 && completedRounds > lastObservedCompletedRound) {
            // Music already loops while this screen is open; this restarts it if it could not start then.
            ChristmasJinglePlayer.playContinuously(this, this);
            showRoundResultOverlay(gameData, completedRounds);
        }
        lastObservedCompletedRound = completedRounds;
    }

    /** Celebrates the signed-in player's score, game points and standing for the round just entered. */
    private void showRoundResultOverlay(com.example.rummypulse.data.GameData gameData, int round1Based) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        RoundResultCalculator.RoundResult result =
                RoundResultCalculator.calculate(gameData, round1Based, currentUserId());
        if (result == null) {
            return;
        }
        dismissRoundResultOverlay();

        View content = LayoutInflater.from(this).inflate(R.layout.dialog_round_result, null, false);
        Dialog dialog = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        dialog.setContentView(content);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT);
        }

        View card = content.findViewById(R.id.round_result_card);
        View glow = content.findViewById(R.id.round_result_glow);
        View avatarGroup = content.findViewById(R.id.round_result_avatar_group);
        View hero = content.findViewById(R.id.round_result_hero);
        View gpTile = content.findViewById(R.id.round_result_gp_tile);
        View rankTile = content.findViewById(R.id.round_result_rank_tile);
        TextView title = content.findViewById(R.id.round_result_title);
        TextView name = content.findViewById(R.id.round_result_player_name);
        TextView score = content.findViewById(R.id.round_result_score);
        TextView outcome = content.findViewById(R.id.round_result_outcome);
        TextView gp = content.findViewById(R.id.round_result_gp);
        TextView gpChange = content.findViewById(R.id.round_result_gp_change);
        TextView rank = content.findViewById(R.id.round_result_rank);
        TextView rankBadge = content.findViewById(R.id.round_result_rank_badge);
        TextView rankChange = content.findViewById(R.id.round_result_rank_change);
        TextView tapHint = content.findViewById(R.id.round_result_tap_hint);

        title.setText(getString(R.string.round_result_title, result.getRound1Based()));
        name.setText(formatPlayerDisplayName(result.getPlayer()));
        bindPlayerAvatar(content.findViewById(R.id.round_result_avatar), result.getPlayer(),
                R.drawable.bg_view_avatar);
        bindRoundResultOutcome(score, outcome, result.getOutcome());
        rankBadge.setText(getString(R.string.round_result_rank_badge, result.getRank()));
        rank.setText(getString(R.string.round_result_rank_value,
                result.getRank(), result.getPlayerCount()));
        bindRoundResultRankChange(rankChange, result);
        boolean showAmount = shouldShowStandingAmountForPlayer(gameData, result.getPlayer());
        if (showAmount) {
            gp.setTextColor(ContextCompat.getColor(this, gamePointsColorRes(result.getGamePoints())));
            gpChange.setText(getString(R.string.round_result_gp_change,
                    formatSignedGamePoints(result.getGamePointsChange())));
        } else {
            gp.setText(R.string.game_view_amount_hidden);
            gp.setTextColor(ContextCompat.getColor(this, R.color.view_text_muted));
            gpChange.setVisibility(View.GONE);
        }

        java.util.List<android.animation.Animator> loops = new java.util.ArrayList<>();
        content.setOnClickListener(view -> animateRoundResultOut(dialog, content));
        dialog.setOnDismissListener(dismissed -> {
            for (android.animation.Animator loop : loops) {
                loop.cancel();
            }
            if (roundResultDialog == dialog) {
                roundResultDialog = null;
            }
        });
        roundResultDialog = dialog;
        dialog.show();

        float density = getResources().getDisplayMetrics().density;
        content.setAlpha(0f);
        content.animate().alpha(1f).setDuration(220L).start();
        card.setAlpha(0f);
        card.setScaleX(0.85f);
        card.setScaleY(0.85f);
        card.setTranslationY(48f * density);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setInterpolator(new OvershootInterpolator(1.2f))
                .setDuration(520L).start();

        avatarGroup.setScaleX(0f);
        avatarGroup.setScaleY(0f);
        avatarGroup.animate().scaleX(1f).scaleY(1f)
                .setStartDelay(220L)
                .setInterpolator(new OvershootInterpolator(2f))
                .setDuration(480L).start();
        rankBadge.setScaleX(0f);
        rankBadge.setScaleY(0f);
        rankBadge.animate().scaleX(1f).scaleY(1f)
                .setStartDelay(1250L)
                .setInterpolator(new OvershootInterpolator(3f))
                .setDuration(400L).start();

        View[] staggered = {name, hero, gpTile, rankTile, tapHint};
        long[] delays = {330L, 420L, 700L, 800L, 1100L};
        for (int index = 0; index < staggered.length; index++) {
            View view = staggered[index];
            view.setAlpha(0f);
            view.setTranslationY(16f * density);
            view.animate().alpha(1f).translationY(0f)
                    .setStartDelay(delays[index])
                    .setDuration(380L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }

        ValueAnimator scoreCounter = ValueAnimator.ofInt(0, result.getRoundScore());
        scoreCounter.setStartDelay(450L);
        scoreCounter.setDuration(900L);
        scoreCounter.setInterpolator(new DecelerateInterpolator());
        scoreCounter.addUpdateListener(animator ->
                score.setText(String.valueOf((int) animator.getAnimatedValue())));
        score.setText("0");
        scoreCounter.start();

        if (showAmount) {
            ValueAnimator gpCounter = ValueAnimator.ofFloat(0f, (float) result.getGamePoints());
            gpCounter.setStartDelay(750L);
            gpCounter.setDuration(900L);
            gpCounter.setInterpolator(new DecelerateInterpolator());
            gpCounter.addUpdateListener(animator ->
                    gp.setText(formatSignedGamePoints((float) animator.getAnimatedValue())));
            gp.setText(formatSignedGamePoints(0));
            gpCounter.start();
        }

        ValueAnimator glowPulse = ValueAnimator.ofFloat(0.55f, 1f);
        glowPulse.setDuration(1800L);
        glowPulse.setRepeatMode(ValueAnimator.REVERSE);
        glowPulse.setRepeatCount(ValueAnimator.INFINITE);
        glowPulse.addUpdateListener(animator -> {
            float value = (float) animator.getAnimatedValue();
            glow.setAlpha(value);
            glow.setScaleX(0.9f + value * 0.15f);
            glow.setScaleY(0.9f + value * 0.15f);
        });
        glowPulse.start();
        loops.add(glowPulse);

        ValueAnimator hintPulse = ValueAnimator.ofFloat(1f, 0.35f);
        hintPulse.setStartDelay(1600L);
        hintPulse.setDuration(1100L);
        hintPulse.setRepeatMode(ValueAnimator.REVERSE);
        hintPulse.setRepeatCount(ValueAnimator.INFINITE);
        hintPulse.addUpdateListener(animator -> tapHint.setAlpha((float) animator.getAnimatedValue()));
        hintPulse.start();
        loops.add(hintPulse);
    }

    private void bindRoundResultOutcome(TextView score, TextView outcome,
                                        PlayerRoundStatisticsCalculator.RoundOutcome kind) {
        int colorRes;
        int labelRes;
        switch (kind) {
            case MADE_GAME:
                colorRes = R.color.view_mint;
                labelRes = R.string.round_result_made_game;
                break;
            case PACKED:
                colorRes = R.color.view_gold;
                labelRes = R.string.round_result_packed;
                break;
            case FULL_HAND:
                colorRes = R.color.view_coral;
                labelRes = R.string.round_result_full_hand;
                break;
            default:
                score.setTextColor(ContextCompat.getColor(this, R.color.view_text_primary));
                outcome.setVisibility(View.GONE);
                return;
        }
        int color = ContextCompat.getColor(this, colorRes);
        score.setTextColor(color);
        score.setShadowLayer(24f, 0f, 0f, (color & 0x00FFFFFF) | 0x80000000);
        android.graphics.drawable.GradientDrawable pill =
                new android.graphics.drawable.GradientDrawable();
        pill.setCornerRadius(100f * getResources().getDisplayMetrics().density);
        pill.setColor((color & 0x00FFFFFF) | 0x26000000);
        pill.setStroke(Math.round(getResources().getDisplayMetrics().density),
                (color & 0x00FFFFFF) | 0x80000000);
        outcome.setBackground(pill);
        outcome.setTextColor(color);
        outcome.setText(labelRes);
        outcome.setVisibility(View.VISIBLE);
    }

    private void bindRoundResultRankChange(TextView rankChange,
                                           RoundResultCalculator.RoundResult result) {
        if (result.getRound1Based() <= 1) {
            rankChange.setVisibility(View.GONE);
            return;
        }
        int movement = result.getPreviousRank() - result.getRank();
        if (movement > 0) {
            rankChange.setText(getString(R.string.round_result_rank_up, movement));
            rankChange.setTextColor(ContextCompat.getColor(this, R.color.view_mint));
        } else if (movement < 0) {
            rankChange.setText(getString(R.string.round_result_rank_down, -movement));
            rankChange.setTextColor(ContextCompat.getColor(this, R.color.view_coral));
        } else {
            rankChange.setText(R.string.round_result_rank_same);
            rankChange.setTextColor(ContextCompat.getColor(this, R.color.view_text_secondary));
        }
    }

    private String formatSignedGamePoints(double points) {
        String amount = String.format(Locale.getDefault(), "%.0f", Math.abs(points));
        if (Math.round(points) == 0) {
            return getString(R.string.game_points_zero);
        }
        return points > 0
                ? getString(R.string.format_game_points_positive, amount)
                : getString(R.string.format_game_points_negative, amount);
    }

    private int gamePointsColorRes(double points) {
        if (Math.round(points) > 0) {
            return R.color.view_mint;
        }
        return Math.round(points) < 0 ? R.color.view_coral : R.color.view_text_secondary;
    }

    private void animateRoundResultOut(Dialog dialog, View content) {
        content.setOnClickListener(null);
        content.animate().cancel();
        content.animate().alpha(0f).setDuration(220L)
                .withEndAction(() -> {
                    if (dialog.isShowing() && !isDestroyed()) {
                        dialog.dismiss();
                    }
                })
                .start();
    }

    private void dismissRoundResultOverlay() {
        Dialog dialog = roundResultDialog;
        roundResultDialog = null;
        if (dialog != null && dialog.isShowing()) {
            dialog.dismiss();
        }
    }

    /** Cancels legacy delayed writes; durable operations are already stored in Room. */
    private void flushPendingGameSave() {
        cancelPendingGameSave();
        GameRepository.getDashboardInstance().forcePublishDashboard();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        dismissRoundResultOverlay();
        if (binding != null) {
            binding.textGameEditedHeader.removeCallbacks(editedHeaderTicker);
        }
        AppUserRepository.removeDirectoryChangeListener(directoryChangeListener);
        
        // Clean up Firestore listener to prevent memory leaks
        if (gameDataListener != null) {
            gameDataListener.remove();
            gameDataListener = null;
        }
        if (gameDefaultsListener != null) {
            gameDefaultsListener.remove();
            gameDefaultsListener = null;
        }
        viewModel.stopEditGuardListener();

        // Unregister network callback
        if (networkCallback != null) {
            android.net.ConnectivityManager connectivityManager = 
                (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (connectivityManager != null) {
                try {
                    connectivityManager.unregisterNetworkCallback(networkCallback);
                } catch (Exception e) {
                    System.err.println("Error unregistering network callback");
                }
            }
        }
        
        // Remove any pending reconnect tasks
        reconnectHandler.removeCallbacksAndMessages(null);
        
        // Clean up Text-to-Speech
        if (textToSpeech != null) {
            textToSpeech.stop();
            textToSpeech.shutdown();
            textToSpeech = null;
        }
        
        // Clear announcement queue
        clearAnnouncementQueue();
        
        // Remove any pending TTS announcements
        ttsHandler.removeCallbacksAndMessages(null);
        
        // Clear tracking maps
        previousPlayerScores.clear();
        lastAnnouncedScores.clear();
        announcementRunnables.clear();
    }

    @Override
    public boolean onCreateOptionsMenu(android.view.Menu menu) {
        getMenuInflater().inflate(R.menu.menu_join_game, menu);
        return true;
    }

    @Override
    public boolean onPrepareOptionsMenu(android.view.Menu menu) {
        boolean editAccess = Boolean.TRUE.equals(viewModel.getEditAccessGranted().getValue());
        android.view.MenuItem editAccessItem = menu.findItem(R.id.action_edit_access);
        if (editAccessItem != null) {
            editAccessItem.setVisible(!editAccess);
        }
        android.view.MenuItem copyGameItem = menu.findItem(R.id.action_copy_game);
        if (copyGameItem != null) {
            copyGameItem.setVisible(canCopyCurrentGame());
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(android.view.MenuItem item) {
        if (item.getItemId() == R.id.action_edit_access) {
            requestEditAccess();
            return true;
        }
        if (item.getItemId() == R.id.action_copy_game) {
            showCopyGameDialog();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private boolean canCopyCurrentGame() {
        com.example.rummypulse.data.GameAuth auth = viewModel.getGameAuth().getValue();
        return com.example.rummypulse.data.GameCopyPolicy.canCopy(
                currentUserId(),
                auth != null ? auth.getCreatorUserId() : null,
                auth != null ? auth.getActiveEditorUserId() : null,
                Boolean.TRUE.equals(viewModel.getEditAccessGranted().getValue()),
                isAppAdmin);
    }

    private void observeCopyGame() {
        viewModel.getCopiedGameId().observe(this, newGameId -> {
            if (TextUtils.isEmpty(newGameId)) {
                return;
            }
            viewModel.clearCopiedGameId();
            if (copyGameDialog != null) {
                copyGameDialog.dismiss();
                copyGameDialog = null;
            }
            String oldGameId = currentGameId;
            boolean releaseOldGame = releaseEditAccessAfterCopy
                    && oldGameId != null
                    && Boolean.TRUE.equals(viewModel.getEditAccessGranted().getValue());
            releaseEditAccessAfterCopy = false;
            if (!releaseOldGame) {
                openCopiedGameAndClose(newGameId);
                return;
            }
            // Release edit access on the old game so the next open starts in view mode.
            viewModel.transferEditAccess(oldGameId, new JoinGameViewModel.TransferCallback() {
                @Override
                public void onSuccess(String newPin, long newPinGeneration) {
                    clearSavedPin(oldGameId);
                    openCopiedGameAndClose(newGameId);
                }

                @Override
                public void onError(String message) {
                    ModernToast.warning(JoinGameActivity.this,
                            getString(R.string.copy_game_release_failed));
                    openCopiedGameAndClose(newGameId);
                }
            });
        });
        viewModel.getCopyGameError().observe(this, message -> {
            if (TextUtils.isEmpty(message)) {
                return;
            }
            viewModel.clearCopyGameError();
            releaseEditAccessAfterCopy = false;
            ModernToast.error(this, message);
        });
        viewModel.getLastEditedAtMillis().observe(this, millis -> applyEditedHeaderText());
    }

    private static final long EDITED_HEADER_REFRESH_MS = 60_000L;

    private final Runnable editedHeaderTicker = new Runnable() {
        @Override
        public void run() {
            applyEditedHeaderText();
        }
    };

    /** Toolbar line under the title: "Edited 10 min ago", hidden until the game has been edited. */
    private void applyEditedHeaderText() {
        TextView editedHeader = binding.textGameEditedHeader;
        editedHeader.removeCallbacks(editedHeaderTicker);
        Long millis = viewModel.getLastEditedAtMillis().getValue();
        if (millis == null || millis <= 0L) {
            editedHeader.setVisibility(View.GONE);
            return;
        }
        editedHeader.setText(getString(
                R.string.game_last_edited, EditTimeFormatter.relative(millis)));
        editedHeader.setVisibility(View.VISIBLE);
        editedHeader.postDelayed(editedHeaderTicker, EDITED_HEADER_REFRESH_MS);
    }

    private void openCopiedGameAndClose(String newGameId) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        Intent intent = new Intent(this, JoinGameActivity.class);
        intent.putExtra("GAME_ID", newGameId);
        intent.putExtra("IS_CREATOR", true);
        startActivity(intent);
        ModernToast.success(this, getString(R.string.copy_game_success));
        finish();
    }

    /** Confirms "Copy game" with a freshly generated name, like the create-game dialog. */
    private void showCopyGameDialog() {
        com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
        if (gameData == null || gameData.getPlayers() == null
                || gameData.getPlayers().isEmpty()) {
            ModernToast.warning(this, "The game is still loading. Try again in a moment.");
            return;
        }
        if (!canCopyCurrentGame()) {
            ModernToast.error(this, "Only the game creator, editor or an admin can copy this game.");
            return;
        }
        View dialogView = LayoutInflater.from(this).inflate(
                R.layout.dialog_copy_game, null, false);
        TextInputLayout nameLayout = dialogView.findViewById(R.id.layout_copy_game_name);
        EditText nameField = dialogView.findViewById(R.id.edit_copy_game_name);
        ImageButton generateButton = dialogView.findViewById(R.id.btn_copy_game_generate_name);
        TextView message = dialogView.findViewById(R.id.text_copy_game_message);
        MaterialButton cancelButton = dialogView.findViewById(R.id.btn_copy_game_cancel);
        MaterialButton confirmButton = dialogView.findViewById(R.id.btn_copy_game_confirm);
        message.setText(getString(R.string.copy_game_dialog_message,
                gameData.getPlayers().size())
                + "\n\n"
                + getString(Boolean.TRUE.equals(viewModel.getEditAccessGranted().getValue())
                        ? R.string.copy_game_dialog_release_note
                        : R.string.copy_game_dialog_close_note));

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.DarkDialogTheme)
                .setView(dialogView)
                .setCancelable(true)
                .create();
        copyGameDialog = dialog;
        final boolean[] generatingName = {false};

        Runnable render = () -> {
            boolean copying = Boolean.TRUE.equals(viewModel.getCopyGameInProgress().getValue());
            confirmButton.setEnabled(!copying && !generatingName[0]);
            confirmButton.setText(copying
                    ? R.string.copy_game_copying
                    : R.string.copy_game_confirm);
            generateButton.setEnabled(!copying && !generatingName[0]);
            cancelButton.setEnabled(!copying);
            dialog.setCancelable(!copying);
            dialog.setCanceledOnTouchOutside(!copying);
        };
        java.util.function.Consumer<Boolean> generateName = reportFailure -> {
            if (!isNetworkAvailable() || !GroqGameNameService.isConfigured()) {
                if (reportFailure) {
                    ModernToast.error(this, getString(R.string.dialog_game_name_generate_failed));
                }
                return;
            }
            generatingName[0] = true;
            nameLayout.setHint(getString(R.string.dialog_game_name_generating));
            render.run();
            GroqGameNameService.suggestNameWithRetries(name -> {
                if (isFinishing() || isDestroyed() || !dialog.isShowing()) {
                    return;
                }
                generatingName[0] = false;
                nameLayout.setHint(getString(R.string.dialog_game_name_hint));
                if (!TextUtils.isEmpty(name)) {
                    nameField.setText(name);
                } else if (reportFailure) {
                    ModernToast.error(this, getString(R.string.dialog_game_name_generate_failed));
                }
                render.run();
            });
        };

        androidx.lifecycle.Observer<Boolean> progressObserver = ignored -> render.run();
        viewModel.getCopyGameInProgress().observe(this, progressObserver);
        dialog.setOnDismissListener(ignored -> {
            viewModel.getCopyGameInProgress().removeObserver(progressObserver);
            if (copyGameDialog == dialog) {
                copyGameDialog = null;
            }
        });

        cancelButton.setOnClickListener(v -> dialog.dismiss());
        generateButton.setOnClickListener(v -> generateName.accept(true));
        confirmButton.setOnClickListener(v -> {
            if (!isNetworkAvailable()) {
                ModernToast.error(this, getString(R.string.copy_game_offline));
                return;
            }
            String displayName = nameField.getText() != null
                    ? nameField.getText().toString().trim()
                    : "";
            if (!Boolean.TRUE.equals(viewModel.getEditAccessGranted().getValue())) {
                releaseEditAccessAfterCopy = false;
                viewModel.copyGame(displayName, isAppAdmin);
                return;
            }
            Runnable[] startCopy = new Runnable[1];
            startCopy[0] = () -> awaitEditChangesSynced(
                    "Finish or sync pending round scores before copying.",
                    "Finish the saved round before copying.",
                    "Syncing before copy",
                    "Game changes are not ready to copy. Please retry.",
                    startCopy[0],
                    (gameId, waiting) -> {
                        waiting.dismiss();
                        syncedEditActionInProgress = false;
                        if (!dialog.isShowing()) {
                            return;
                        }
                        releaseEditAccessAfterCopy = true;
                        viewModel.copyGame(displayName, isAppAdmin);
                    });
            startCopy[0].run();
        });

        dialog.show();
        applyActionDialogWidth(dialog);
        render.run();
        generateName.accept(false);
    }
    
    /**
     * Switch TTS language dynamically
     * @param locale New locale to use for TTS
     */
    private void switchLanguage(java.util.Locale locale) {
        if (textToSpeech == null || !ttsInitialized) {
            ModernToast.error(this, "Text-to-Speech not initialized");
            return;
        }
        
        int result = textToSpeech.setLanguage(locale);
        
        if (result == android.speech.tts.TextToSpeech.LANG_MISSING_DATA || 
            result == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
            // Language not available
            String languageName = locale.getDisplayLanguage();
            ModernToast.error(this, languageName + " voice not available. Please install language data.");
            
            // Show dialog to install language data
            showInstallLanguageDialog(locale);
        } else {
            // Language switched successfully
            currentTtsLocale = locale;
            String languageName = locale.getDisplayLanguage();
            ModernToast.success(this, "Voice language changed to " + languageName);
            System.out.println("TTS language switched to: " + languageName);
            
            // Save preference using utility class
            com.example.rummypulse.utils.LanguagePreferenceManager.saveLanguagePreference(this, locale);
        }
    }
    
    /**
     * Show dialog to guide user to install TTS language data
     */
    private void showInstallLanguageDialog(java.util.Locale locale) {
        String languageName = locale.getDisplayLanguage();
        View dialogView = LayoutInflater.from(this).inflate(
                R.layout.dialog_action_confirmation, null, false);
        ImageView icon = dialogView.findViewById(R.id.image_action_dialog_icon);
        TextView title = dialogView.findViewById(R.id.text_action_dialog_title);
        TextView subtitle =
                dialogView.findViewById(R.id.text_action_dialog_subtitle);
        TextView message =
                dialogView.findViewById(R.id.text_action_dialog_message);
        MaterialButton cancel =
                dialogView.findViewById(R.id.btn_action_dialog_cancel);
        MaterialButton install =
                dialogView.findViewById(R.id.btn_action_dialog_confirm);
        icon.setImageResource(R.drawable.ic_language);
        title.setText(getString(R.string.voice_language_data_missing_title));
        subtitle.setText(getString(R.string.voice_language_not_installed, languageName));
        message.setText(getString(R.string.voice_language_data_missing_message));
        install.setText(getString(R.string.voice_language_install));

        AlertDialog dialog = new AlertDialog.Builder(
                this, R.style.DarkDialogTheme)
                .setView(dialogView)
                .setCancelable(true)
                .create();
        cancel.setOnClickListener(v -> dialog.dismiss());
        install.setOnClickListener(v -> {
            dialog.dismiss();
            try {
                Intent intent = new Intent();
                intent.setAction(
                        android.speech.tts.TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA);
                startActivity(intent);
            } catch (Exception e) {
                ModernToast.error(this, "Could not open TTS settings");
            }
        });
        dialog.show();
        applyActionDialogWidth(dialog);
    }
    
    /**
     * Load language preference from utility class
     */
    private java.util.Locale loadLanguagePreference() {
        return com.example.rummypulse.utils.LanguagePreferenceManager.loadLanguagePreference(this);
    }

    private void initializeViews() {
        // Initially hide the cards and FAB
        binding.playersSection.setVisibility(View.GONE);
        binding.standingsCard.setVisibility(View.GONE);
        binding.btnAddPlayer.setVisibility(View.GONE); // Hide Add Player FAB in view mode
        binding.btnRefresh.setVisibility(View.GONE); // Hide Refresh FAB initially
    }
    
    private void showLoadingState() {
        binding.standingsCard.setVisibility(View.GONE);
        
        // Clear any existing standings
        binding.standingsTableContainer.removeAllViews();
        
        // Create placeholder standings for 2 players with zero values
        for (int i = 0; i < 2; i++) {
            View standingsRowView = LayoutInflater.from(this).inflate(R.layout.item_standings_card, binding.standingsTableContainer, false);
            
            // Set rank
            TextView rankText = standingsRowView.findViewById(R.id.text_rank);
            rankText.setText(String.valueOf(i + 1));

            // Set placeholder player name
            TextView playerName = standingsRowView.findViewById(R.id.text_player_name);
            playerName.setText(getString(R.string.player_number_label, i + 1));

            // Hide player ID during loading
            TextView playerId = standingsRowView.findViewById(R.id.text_player_id);
            playerId.setVisibility(View.GONE);

            // Set zero score (no label for cleaner look)
            TextView scoreText = standingsRowView.findViewById(R.id.text_score);
            scoreText.setText("0");

            // Set zero final points only (simplified display)
            TextView finalGamePointsText = standingsRowView.findViewById(R.id.text_final_game_points);
            applyStandingFinalGamePointsPlaceholder(finalGamePointsText);

            populateLoadingLastCompletedRound(standingsRowView);

            binding.standingsTableContainer.addView(standingsRowView);
        }
        
        // Set placeholder game info
        showLoadingGameInfo();
    }
    
    /**
     * Toolbar header: show {@code games_v2.displayName} when non-empty, otherwise game ID.
     */
    private void applyGameHeaderText() {
        if (currentGameId == null) {
            binding.textGameIdHeader.setText(getString(R.string.game_header_loading));
            return;
        }
        String name = viewModel.getGameDisplayName().getValue();
        if (name != null && !name.isEmpty()) {
            binding.textGameIdHeader.setText(name);
        } else {
            binding.textGameIdHeader.setText(currentGameId);
        }
    }

    private void showLoadingGameInfo() {
        applyGameHeaderText();
    }
    
    private void showLoadingPlayerCards() {
        // Clear existing player cards
        binding.playersContainer.removeAllViews();
        
        // Create placeholder player cards with zero scores
        for (int i = 0; i < 2; i++) {
            View playerCardView = LayoutInflater.from(this).inflate(R.layout.item_player_card, binding.playersContainer, false);
            
            // Set placeholder player name
            EditText playerNameText = playerCardView.findViewById(R.id.text_player_name);
            playerNameText.setText(getString(R.string.player_number_label, i + 1));
            playerNameText.setEnabled(false);

            TextView totalScoreView = playerCardView.findViewById(R.id.text_player_total_score);
            if (totalScoreView != null) {
                totalScoreView.setText("—");
            }
            
            binding.playersContainer.addView(playerCardView);
        }
    }

    private void setupClickListeners() {
        binding.btnClose.setOnClickListener(v -> handleBackPress());
        binding.btnAddPlayer.setOnClickListener(v -> onAddPlayerFabClicked());
        
        // Setup refresh button click listener (View Mode Only)
        binding.btnRefresh.setOnClickListener(v -> {
            if (currentGameId != null) {
                ModernToast.info(this, "Refreshing game data...");
                viewModel.refreshGameData(currentGameId);
            }
        });
        
        // Setup QR code click listener
        binding.iconQrCodeHeader.setOnClickListener(v -> {
            if (currentGameId != null) {
                showQrCodeDialog(currentGameId);
            }
        });
        
        // Setup share button click listener
        binding.btnShareHeader.setOnClickListener(v -> {
            shareStandingsToWhatsApp();
        });

        // View-mode actions live on the dedicated read-only surface. They intentionally
        // reuse the existing QR, share and refresh behavior.
        binding.viewModeContent.getRoot().findViewById(R.id.view_mode_back).setOnClickListener(v ->
                handleBackPress());
        binding.viewModeContent.getRoot().findViewById(R.id.view_mode_qr).setOnClickListener(v -> {
            if (currentGameId != null) {
                showQrCodeDialog(currentGameId);
            }
        });
        binding.viewModeContent.getRoot().findViewById(R.id.view_mode_overflow).setOnClickListener(v -> {
            android.view.ContextThemeWrapper popupContext = new android.view.ContextThemeWrapper(
                    this, R.style.ThemeOverlay_RummyPulse_ViewPopup);
            android.widget.PopupMenu popupMenu = new android.widget.PopupMenu(popupContext, v);
            popupMenu.getMenuInflater().inflate(R.menu.menu_join_game, popupMenu.getMenu());
            popupMenu.getMenu().findItem(R.id.action_copy_game).setVisible(canCopyCurrentGame());
            popupMenu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == R.id.action_edit_access) {
                    requestEditAccess();
                    return true;
                }
                if (item.getItemId() == R.id.action_copy_game) {
                    showCopyGameDialog();
                    return true;
                }
                return false;
            });
            popupMenu.show();
        });
        binding.btnEnterRoundScores.setOnClickListener(v -> startSequentialRoundScoreEntryFlow());

        binding.btnCorrectPastRound.setOnClickListener(v -> startPastRoundCorrectionFlow());
        
        // Setup collapsible sections
        setupCollapsibleSections();
        setupPlayerListSortToggle();
        setupRacePanelToggle();
    }

    /**
     * The chart is worth its height while a game is in play and less so once someone is only
     * entering the last scores, so it folds away. The choice is remembered for the session rather
     * than stored, since it is a preference about this screen right now, not about the game.
     */
    private void setupRacePanelToggle() {
        View header = binding.getRoot().findViewById(R.id.race_panel_header);
        View chart = binding.getRoot().findViewById(R.id.race_chart);
        View leadChange = binding.getRoot().findViewById(R.id.race_lead_change);
        ImageView chevron = binding.getRoot().findViewById(R.id.race_panel_chevron);
        if (header == null || chart == null || chevron == null) {
            return;
        }
        header.setOnClickListener(v -> {
            racePanelCollapsed = !racePanelCollapsed;
            chart.setVisibility(racePanelCollapsed ? View.GONE : View.VISIBLE);
            // The lead-change line belongs to the chart; on its own it reads as a stray sentence.
            if (leadChange != null && racePanelCollapsed) {
                leadChange.setVisibility(View.GONE);
            }
            chevron.setImageResource(racePanelCollapsed
                    ? R.drawable.ic_expand_more
                    : R.drawable.ic_expand_less);
            com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
            if (gameData != null && !racePanelCollapsed) {
                bindRacePanel(gameData);
            }
        });
    }

    private void setupPlayerListSortToggle() {
        binding.playerListSortToggle.check(R.id.btn_sort_game_order);
        binding.playerListSortToggle.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (!isChecked) {
                return;
            }
            PlayerListSortMode selectedMode = checkedId == R.id.btn_sort_game_points_order
                    ? PlayerListSortMode.GAME_POINTS_ORDER
                    : PlayerListSortMode.GAME_ORDER;
            if (selectedMode == playerListSortMode) {
                return;
            }
            playerListSortMode = selectedMode;
            com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
            if (gameData != null) {
                generatePlayerCards(gameData);
            }
        });
    }

    private void observeViewModel() {
        viewModel.getGameDisplayName().observe(this, ignored -> applyGameHeaderText());

        viewModel.getViewAccessBlocked().observe(this, reason -> {
            if (reason == null) {
                return;
            }
            if (reason == JoinGameViewModel.ViewAccessBlockedReason.PENDING) {
                com.example.rummypulse.utils.ViewAccessDialog.showPending(this, this::finish);
            } else if (reason == JoinGameViewModel.ViewAccessBlockedReason.REJECTED) {
                com.example.rummypulse.utils.ViewAccessDialog.showRejected(this, this::finish);
            } else {
                String msg = viewModel.getErrorMessage().getValue();
                com.example.rummypulse.utils.ViewAccessDialog.showError(this, msg, this::finish);
            }
            viewModel.clearViewAccessBlocked();
        });

        viewModel.getGameAuth().observe(this, auth -> {
            invalidateOptionsMenu();
            updateViewRequestsSectionVisibility();
            com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
            Boolean editAccess = viewModel.getEditAccessGranted().getValue();
            if (gameData != null && (editAccess == null || !editAccess)) {
                updateViewMode(gameData);
            }
        });

        viewModel.getPendingViewRequests().observe(this, this::renderViewRequests);

        viewModel.getPendingViewRequestsError().observe(this, error -> {
            if (!TextUtils.isEmpty(error)) {
                ModernToast.error(this, error);
                renderViewRequests(viewModel.getPendingViewRequests().getValue());
            }
        });

        viewModel.getGameData().observe(this, gameData -> {
            if (gameData != null) {
                Boolean editAccess = viewModel.getEditAccessGranted().getValue();
                GameDataSchema.normalize(gameData);
                requestMissingDirectoryUsers(gameData);
                if (Boolean.TRUE.equals(editAccess)
                        && currentGameId != null
                        && !applyingProjectedGameState
                        && !projectingPendingGameState) {
                    projectingPendingGameState = true;
                    operationRepository.saveAcknowledgedSnapshot(
                            currentGameId,
                            gameData,
                            viewModel.getLatestGameRevision(),
                            viewModel.getActiveEditGeneration());
                    operationRepository.projectPending(
                            currentGameId,
                            gameData,
                            new GameOperationRepository.Callback() {
                                @Override
                                public void onStored(
                                        com.example.rummypulse.data.GameData projected) {
                                    projectingPendingGameState = false;
                                    applyingProjectedGameState = true;
                                    viewModel.updateGameData(projected);
                                }

                                @Override
                                public void onError(String message) {
                                    projectingPendingGameState = false;
                                    ModernToast.warning(
                                            JoinGameActivity.this, message);
                                }
                            });
                    return;
                }
                if (applyingProjectedGameState) {
                    applyingProjectedGameState = false;
                }
                if (Boolean.TRUE.equals(editAccess)) {
                    migrateLegacyPendingRoundsToOperationQueue(gameData);
                    loadRoomRoundDraftOnce();
                }
                if (Boolean.TRUE.equals(editAccess) && !restoringPendingRounds) {
                    com.example.rummypulse.data.GameData withPending =
                            applyPendingRoundsToCopy(gameData);
                    if (withPending != gameData) {
                        restoringPendingRounds = true;
                        viewModel.replaceLocalGameData(withPending);
                        return;
                    }
                } else if (restoringPendingRounds) {
                    restoringPendingRounds = false;
                }
                playJingleIfNewRoundCompleted(gameData);
                refreshViewRequestsSection();
                displayGameData(gameData);
                refreshPendingOperationMarkers();
                handleIntegrityState(gameData, Boolean.TRUE.equals(editAccess));
                
                // Set up real-time listener if in view mode (no edit access)
                if (editAccess == null || !editAccess) {
                    System.out.println("Game data loaded in VIEW MODE - setting up real-time listener");
                    setupRealtimeListener();
                } else {
                    System.out.println("Game data loaded in EDIT MODE - real-time listener NOT started (edit access granted)");
                    // If edit access is already granted, check if player cards need to be generated
                    // Check if REAL player cards exist (with EditText fields that have tags)
                    // Loading placeholders don't have these tags, so we'll regenerate
                    boolean realPlayerCardsExist = false;
                    if (binding.playersContainer.getChildCount() > 0) {
                        View firstCard = binding.playersContainer.getChildAt(0);
                        if (REAL_PLAYER_CARD_TAG.equals(firstCard.getTag())) {
                            realPlayerCardsExist = true;
                        }
                    }
                    
                    if (!realPlayerCardsExist) {
                        System.out.println("Player cards don't exist yet (or are placeholders) - generating them");
                        updatePlayersInfo(gameData);
                        generatePlayerCards(gameData);
                        updateCurrentRound(gameData);
                        updateScoreEntryButtonsVisibility(gameData);
                    } else {
                        System.out.println("Rendering existing player cards from canonical state");
                        renderPlayerCardsFromState(gameData);
                        updatePlayersInfo(gameData);
                        updateStandings(gameData);
                        updateCurrentRound(gameData);
                        updateScoreEntryButtonsVisibility(gameData);
                    }
                }
            }
        });

        viewModel.getErrorMessage().observe(this, errorMessage -> {
            if (!TextUtils.isEmpty(errorMessage)) {
                ModernToast.error(this, errorMessage);
            }
        });

        viewModel.getSuccessMessage().observe(this, successMessage -> {
            if (!TextUtils.isEmpty(successMessage)) {
                ModernToast.success(this, successMessage);
            }
        });

        viewModel.getEditSessionStale().observe(this, stale -> {
            if (Boolean.TRUE.equals(stale)) {
                if (currentGameId != null) {
                    clearSavedPin(currentGameId);
                }
                ModernToast.info(this, getString(R.string.edit_access_transferred_offline));
                viewModel.clearEditSessionStale();
                if (currentGameId != null) {
                    viewModel.refreshGameData(currentGameId);
                }
            }
        });

        viewModel.getEditAccessGranted().observe(this, granted -> {
            refreshViewRequestsSection();
            if (granted) {
                applyScreenMode(true);
                prefetchPlayerDirectory();
                binding.textAdminMode.setVisibility(View.VISIBLE);
                // Show Players section and Add Player FAB when edit access is granted
                binding.playersSection.setVisibility(View.VISIBLE);
                binding.btnAddPlayer.setVisibility(View.VISIBLE);
                updateScoreEntryButtonsVisibility(viewModel.getGameData().getValue());
                // Hide Refresh FAB in edit mode
                binding.btnRefresh.setVisibility(View.GONE);
                
                // Always show loading placeholders when switching to edit mode
                // The real player cards will be generated when fresh data arrives in the gameData observer
                showLoadingPlayerCards();
                System.out.println("Edit access granted - showing loading placeholders, waiting for fresh data");
                
                // Hide the 3-dot menu when edit access is granted
                invalidateOptionsMenu();
                // Don't show duplicate success message here since it's already shown in ViewModel
                System.out.println("Edit access granted - Players section should now be visible");
                
                // Save PIN and generation for persistent edit access across app restarts
                String pin = viewModel.getGamePin().getValue();
                if (currentGameId != null && pin != null) {
                    savePin(currentGameId, pin, viewModel.getActiveEditGeneration());
                }
                if (isNetworkAvailable()) {
                    retryPendingRoundSaves(null);
                }
                
                // Show online/offline indicator when edit access is granted
                runOnUiThread(() -> {
                    updateOnlineOfflineIndicators();
                });
                
                // Update header PIN visibility (show masked in edit mode)
                updateHeaderPinVisibility();
                
                // Remove real-time listener in edit mode to prevent interference with score updates
                // The listener causes issues with score updates in standings for users in edit mode
                if (gameDataListener != null) {
                    System.out.println("EDIT ACCESS GRANTED - Removing real-time listener in edit mode");
                    gameDataListener.remove();
                    gameDataListener = null;
                } else {
                    System.out.println("EDIT ACCESS GRANTED - No listener to remove (already in edit mode or listener was not active)");
                }

                // Watch the games_v2 doc (not gameData_v2) so a remote kick-out is reflected
                // immediately instead of only on the next save attempt or app resume.
                if (currentGameId != null) {
                    viewModel.startEditGuardListener(currentGameId);
                }
            } else {
                applyScreenMode(false);
                binding.btnCorrectPastRound.setVisibility(View.GONE);
                // In view mode - set up real-time listener for game data updates
                System.out.println("EDIT ACCESS DENIED - Setting up real-time listener for view mode");
                setupRealtimeListener();
                viewModel.stopEditGuardListener();
                // Hide online/offline indicators in view mode
                if (binding.editOnlineIndicator != null && binding.editOfflineIndicator != null) {
                    binding.editOnlineIndicator.setVisibility(View.GONE);
                    binding.editOfflineIndicator.setVisibility(View.GONE);
                }
                // Show Refresh FAB in view mode (only when standings are visible)
                if (binding.standingsCard != null && binding.standingsCard.getVisibility() == View.VISIBLE) {
                    binding.btnRefresh.setVisibility(View.VISIBLE);
                }
                // Update header PIN visibility (hide in view mode)
                updateHeaderPinVisibility();
            }
            updateScoreEntryButtonsVisibility(viewModel.getGameData().getValue());
        });

        // Observe loading state
        viewModel.getIsLoading().observe(this, isLoading -> {
            if (isLoading != null) {
                System.out.println("Loading state changed: " + isLoading);
                if (isLoading) {
                    System.out.println("Showing loading spinner with blur");
                    binding.loadingOverlay.setVisibility(View.VISIBLE);
                    binding.loadingOverlay.bringToFront(); // Ensure it's on top
                    // Apply blur effect to the main content
                    applyBlurEffect(true);
                    
                    // Show loading placeholders only during actual loading
                    showLoadingState();
                } else {
                    System.out.println("Hiding loading spinner");
                    binding.loadingOverlay.setVisibility(View.GONE);
                    // Remove blur effect
                    applyBlurEffect(false);
                }
            }
        });
    }

    private void joinGame(String gameId) {
        if (TextUtils.isEmpty(gameId)) {
            ModernToast.error(this, "Game ID is required");
            return;
        }

        if (gameId.length() != 9) {
            ModernToast.error(this, "Game ID must be 9 characters");
            return;
        }

        currentGameId = gameId;
        applyGameHeaderText();

        // Check if user had edit access for this game previously
        String savedPin = getSavedPin(gameId);
        if (savedPin != null) {
            // User had edit access before, try to restore it
            System.out.println("Restoring edit access for game");
            viewModel.joinGameWithCachedEditSession(
                    gameId, savedPin, getSavedPinGeneration(gameId));
        } else {
            // Join game in view mode (no PIN required)
            viewModel.joinGame(gameId, false, null);
        }
    }
    
    /**
     * Join game as creator with automatic edit access and PIN saving
     */
    private void joinGameAsCreator(String gameId) {
        currentGameId = gameId;
        applyGameHeaderText();

        com.google.firebase.firestore.FirebaseFirestore.getInstance()
            .collection(FirestoreCollections.GAMES)
            .document(gameId)
            .get()
            .addOnSuccessListener(documentSnapshot -> {
                if (documentSnapshot.exists()) {
                    try {
                        com.example.rummypulse.data.GameAuth gameAuth =
                            documentSnapshot.toObject(com.example.rummypulse.data.GameAuth.class);
                        if (gameAuth != null && gameAuth.getPin() != null) {
                            viewModel.joinGame(gameId, true, gameAuth.getPin(), true);
                        } else {
                            viewModel.joinGame(gameId, false, null, true);
                        }
                    } catch (Exception e) {
                        viewModel.joinGame(gameId, false, null, true);
                    }
                } else {
                    ModernToast.error(this, "Game not found");
                }
            })
            .addOnFailureListener(e -> ModernToast.error(this, "Failed to load game"));
    }
    
    /**
     * Save PIN for a game when edit access is granted
     */
    private void savePin(String gameId, String pin, long pinGeneration) {
        if (gameId != null && pin != null) {
            android.content.SharedPreferences prefs = getSharedPreferences("RummyPulse_EditAccess", MODE_PRIVATE);
            prefs.edit()
                    .putString("pin_" + gameId, pin)
                    .putLong("pinGen_" + gameId, pinGeneration)
                    .putString("editorUid_" + gameId, currentUserId())
                    .apply();
        }
    }

    private String getSavedPin(String gameId) {
        if (gameId != null) {
            android.content.SharedPreferences prefs = getSharedPreferences("RummyPulse_EditAccess", MODE_PRIVATE);
            String savedEditor = prefs.getString("editorUid_" + gameId, null);
            if (savedEditor != null && !savedEditor.equals(currentUserId())) {
                return null;
            }
            return prefs.getString("pin_" + gameId, null);
        }
        return null;
    }

    private long getSavedPinGeneration(String gameId) {
        if (gameId != null) {
            android.content.SharedPreferences prefs = getSharedPreferences("RummyPulse_EditAccess", MODE_PRIVATE);
            return prefs.getLong("pinGen_" + gameId, 1L);
        }
        return 1L;
    }

    private void clearSavedPin(String gameId) {
        if (gameId != null) {
            android.content.SharedPreferences prefs = getSharedPreferences("RummyPulse_EditAccess", MODE_PRIVATE);
            prefs.edit()
                    .remove("pin_" + gameId)
                    .remove("pinGen_" + gameId)
                    .remove("editorUid_" + gameId)
                    .apply();
        }
    }

    private String currentUserId() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        return user == null ? "" : user.getUid();
    }

    private void requestEditAccess() {
        // Get game ID from intent
        Intent intent = getIntent();
        if (intent != null && intent.hasExtra("GAME_ID")) {
            String gameId = intent.getStringExtra("GAME_ID");
            if (gameId != null) {
                // Show PIN input dialog
                showPinInputDialog(gameId);
            }
        } else {
            ModernToast.error(this, "Game ID not found");
        }
    }

    private void showPinInputDialog(String gameId) {
        // Create custom dialog
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.setContentView(R.layout.dialog_pin_input);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        dialog.setCancelable(true);
        
        // Get views
        com.google.android.material.textfield.TextInputEditText pinInput = dialog.findViewById(R.id.edit_pin_input);
        Button btnVerify = dialog.findViewById(R.id.btn_verify);
        Button btnCancel = dialog.findViewById(R.id.btn_cancel);
        
        // Set up PIN input
        pinInput.requestFocus();
        
        // Set up buttons
        btnCancel.setOnClickListener(v -> dialog.dismiss());
        
        btnVerify.setOnClickListener(v -> {
            String enteredPin = pinInput.getText().toString().trim();
            if (enteredPin.length() == 4) {
                dialog.dismiss();
                // Request edit access with PIN
                viewModel.joinGame(gameId, true, enteredPin);
            } else {
                pinInput.setError("Please enter a 4-digit PIN");
                ModernToast.error(this, "Please enter a 4-digit PIN");
            }
        });
        
        // Handle Enter key
        pinInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                btnVerify.performClick();
                return true;
            }
            return false;
        });
        
        dialog.show();
        applyActionDialogWidth(dialog);
        
        // Show keyboard
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            android.view.inputmethod.InputMethodManager imm = 
                (android.view.inputmethod.InputMethodManager) getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            imm.showSoftInput(pinInput, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        }, 100);
    }


    private void displayGameData(com.example.rummypulse.data.GameData gameData) {
        // Show the cards - only hide players section if edit access is not granted
        Boolean editAccess = viewModel.getEditAccessGranted().getValue();
        applyScreenMode(Boolean.TRUE.equals(editAccess));
        if (editAccess == null || !editAccess) {
            binding.playersSection.setVisibility(View.GONE); // Hidden in view mode only
        }
        binding.standingsCard.setVisibility(View.GONE);

        // Header: name from games_v2.displayName when set, else game ID
        applyGameHeaderText();

        // Update compact info header (dashboard style)
        updateGameInfoHeader(gameData);

        // Update game info in standings section only
        updateStandingsInfo(gameData);

        // Generate standings table
        generateStandingsTable(gameData);
        setupGameDefaultsListener();

        // Update current round
        updateCurrentRound(gameData);
        updateScoreEntryButtonsVisibility(gameData);

        // Hide admin mode initially
        binding.textAdminMode.setVisibility(View.GONE);
        
        // Update gamePoints explanation with dynamic values
        updateGamePointsExplanation(gameData);
        if (editAccess == null || !editAccess) {
            if (cachedDirectoryUsers == null) {
                prefetchPlayerDirectory();
            }
            updateViewMode(gameData);
        }
    }

    /**
     * Switches the surface without changing any of the existing edit-mode content.
     * The read-only surface is an overlay so mode transitions cannot leave stale
     * edit controls visible.
     */
    private void applyScreenMode(boolean editMode) {
        if (binding == null || binding.viewModeContent == null) {
            return;
        }
        binding.viewModeContent.getRoot().setVisibility(editMode ? View.GONE : View.VISIBLE);
        binding.appBar.setVisibility(editMode ? View.VISIBLE : View.GONE);
        binding.gameEditContent.setVisibility(editMode ? View.VISIBLE : View.GONE);
        binding.gameInfoHeader.setVisibility(editMode ? View.VISIBLE : View.GONE);
        binding.btnAddPlayer.setVisibility(editMode ? View.VISIBLE : View.GONE);
        binding.btnEnterRoundScores.setVisibility(editMode
                ? binding.btnEnterRoundScores.getVisibility() : View.GONE);
        binding.btnRefresh.setVisibility(editMode ? View.GONE : View.VISIBLE);
    }

    private void updateViewMode(com.example.rummypulse.data.GameData gameData) {
        if (gameData == null || binding == null || binding.viewModeContent == null) {
            return;
        }
        View root = binding.viewModeContent.getRoot();
        TextView title = root.findViewById(R.id.view_mode_game_title);
        TextView gameId = root.findViewById(R.id.view_mode_game_id);
        View roundIndicator = root.findViewById(R.id.view_mode_round_indicator);
        TextView gamePointsStatus = root.findViewById(R.id.view_mode_game_points_status);
        TextView playerPosition = root.findViewById(R.id.view_mode_player_position);
        TextView playerBalance = root.findViewById(R.id.view_mode_player_balance);
        TextView balanceLabel = root.findViewById(R.id.view_mode_balance_label);
        TextView boardAdjustmentSummary = root.findViewById(R.id.view_mode_board_adjustment_summary);
        TextView totalPlayers = root.findViewById(R.id.view_mode_total_players);
        TextView gamePointFactor = root.findViewById(R.id.view_mode_game_point_factor);

        String displayName = viewModel.getGameDisplayName().getValue();
        title.setText(TextUtils.isEmpty(displayName) ? "Rummy Game" : displayName);
        gameId.setText(currentGameId == null ? "" : getString(R.string.game_id_header, currentGameId));

        bindRoundIndicator(roundIndicator, gameData, false);
        totalPlayers.setText(String.valueOf(
                gameData.getPlayers() == null ? 0 : gameData.getPlayers().size()));
        gamePointFactor.setText(getString(
                R.string.format_game_point_factor,
                formatGamePointFactor(gameData.getGamePointFactor())));
        boardAdjustmentSummary.setText(getString(
                R.string.format_board_points_summary,
                gameData.getBoardAdjustmentPercent(),
                Math.round(calculateTotalBoardPoints(gameData))));
        renderCurrentPlayerPerformance(gameData, gamePointsStatus,
                playerPosition, balanceLabel, playerBalance);
        renderViewModeGamePointsRows(gameData);
        renderViewModeRoundRows(gameData);
    }

    /**
     * Fills the shared round indicator. Edit mode and read-only mode include the same layout, so
     * the round always reads identically whichever way the game was opened.
     *
     * @param hostHasStatusBadge whether the surrounding header already shows a status badge of its
     *     own. The edit header carries a connectivity badge, so it suppresses the live pill and two
     *     pills never sit side by side reading as one duplicated status; the read-only header has
     *     no badge of its own, so the pill is what tells a viewer the game is still running.
     */
    private void bindRoundIndicator(
            View indicator,
            com.example.rummypulse.data.GameData gameData,
            boolean hostHasStatusBadge) {
        if (indicator == null || gameData == null) {
            return;
        }
        int currentRound = calculateCurrentRound(gameData);
        boolean completed = isGameCompleted(gameData);
        int shownRound = completed ? TOTAL_ROUNDS : currentRound;
        int completedRounds = completed ? TOTAL_ROUNDS : Math.max(0, currentRound - 1);

        View pill = indicator.findViewById(R.id.round_status_pill);
        View dot = indicator.findViewById(R.id.round_status_dot);
        TextView statusLabel = indicator.findViewById(R.id.round_status_label);
        TextView currentNumber = indicator.findViewById(R.id.round_current_number);
        TextView totalLabel = indicator.findViewById(R.id.round_total_label);
        RoundSegmentBar segments = indicator.findViewById(R.id.round_segment_bar);

        int accent = ContextCompat.getColor(this, completed
                ? R.color.round_complete_green
                : R.color.round_progress_cyan);
        // A finished game always says so; a running one only where nothing else already does.
        pill.setVisibility(completed || !hostHasStatusBadge ? View.VISIBLE : View.GONE);
        pill.setBackgroundResource(completed
                ? R.drawable.round_indicator_pill_complete
                : R.drawable.round_indicator_pill_live);
        dot.setBackgroundResource(completed
                ? R.drawable.round_indicator_dot_complete
                : R.drawable.round_indicator_dot_live);
        statusLabel.setText(completed
                ? R.string.round_indicator_complete
                : R.string.round_indicator_live);
        statusLabel.setTextColor(accent);
        currentNumber.setText(String.valueOf(shownRound));
        currentNumber.setTextColor(accent);
        totalLabel.setText(getString(R.string.round_indicator_total, TOTAL_ROUNDS));

        segments.setRounds(TOTAL_ROUNDS, completedRounds, completed ? 0 : currentRound);

        // Screen readers get the sentence form; the visual split into pill and numeral would
        // otherwise be announced as disconnected fragments.
        indicator.setContentDescription(getString(
                completed ? R.string.game_round_status_complete : R.string.game_round_status_live,
                shownRound,
                TOTAL_ROUNDS));
    }

    private void renderCurrentPlayerPerformance(
            com.example.rummypulse.data.GameData gameData,
            TextView title,
            TextView positionView,
            TextView balanceLabel,
            TextView balanceView) {
        List<PlayerStanding> standings = calculateStandings(gameData);
        standings.sort((a, b) -> Integer.compare(a.totalScore, b.totalScore));

        View viewRoot = binding.viewModeContent.getRoot();
        View personalMetrics = viewRoot.findViewById(R.id.view_mode_personal_metrics);
        View playerStats = viewRoot.findViewById(R.id.view_mode_player_stats);
        TextView initials = viewRoot.findViewById(R.id.view_mode_player_initials);
        TextView positionDelta = viewRoot.findViewById(R.id.view_mode_position_delta);
        View rankBlock = viewRoot.findViewById(R.id.view_mode_rank_block);
        RoundSegmentBar segments = viewRoot.findViewById(R.id.round_segment_bar);

        Player mappedPlayer = findMappedPlayerForViewer(gameData);
        Player focusPlayer = mappedPlayer != null
                ? mappedPlayer
                : findPlayerBySelectionKey(gameData, selectedViewRoundPlayerKey);
        if (focusPlayer == null) {
            title.setText(getString(R.string.game_overview_title));
            if (personalMetrics != null) {
                personalMetrics.setVisibility(View.GONE);
            }
            if (playerStats != null) {
                playerStats.setVisibility(View.GONE);
            }
            if (initials != null) {
                initials.setVisibility(View.GONE);
            }
            if (positionDelta != null) {
                positionDelta.setVisibility(View.GONE);
            }
            if (rankBlock != null) {
                rankBlock.setVisibility(View.GONE);
            }
            // With nobody in focus there is no score to colour the bar by, so it goes back to
            // reading as plain progress through the game.
            if (segments != null) {
                segments.setRoundScores(null);
            }
            previousFocusPositionKey = null;
            previousFocusPosition = 0;
            return;
        }

        PlayerStanding focusStanding = findStandingForPlayer(standings, focusPlayer);
        int focusPosition = -1;
        if (focusStanding != null) {
            for (int i = 0; i < standings.size(); i++) {
                if (standings.get(i) == focusStanding) {
                    focusPosition = i + 1;
                    break;
                }
            }
        }

        if (personalMetrics != null) {
            personalMetrics.setVisibility(View.VISIBLE);
        }
        if (playerStats != null) {
            playerStats.setVisibility(View.VISIBLE);
        }
        renderViewModePlayerStatistics(gameData, focusPlayer);

        String focusName = formatPlayerDisplayName(focusPlayer);
        // The avatar carries the identity, so the heading no longer repeats the name in a
        // possessive form that cannot be translated.
        title.setText(isViewModeSelfPlayer(gameData, focusPlayer)
                ? getString(R.string.my_performance_title)
                : focusName);
        if (initials != null) {
            initials.setVisibility(View.VISIBLE);
            initials.setText(playerInitials(focusName));
        }
        if (rankBlock != null) {
            rankBlock.setVisibility(View.VISIBLE);
        }
        if (segments != null) {
            segments.setRoundScores(roundScoresOf(focusPlayer));
        }
        renderPositionDelta(positionDelta, viewPlayerSelectionKey(focusPlayer), focusPosition);
        balanceLabel.setText(getString(R.string.view_header_label_balance));
        if (focusPosition > 0) {
            String rank = getString(
                    R.string.view_header_rank_value, focusPosition, standings.size());
            // "9" is the answer; "of 10" is the scale it sits on, so it recedes.
            positionView.setText(withSubordinateTail(rank, rank.indexOf(' '), 0.62f, true));
        } else {
            positionView.setText(getString(R.string.game_view_amount_hidden));
        }
        if (focusStanding == null
                || !shouldShowStandingAmountForPlayer(gameData, focusStanding.player)) {
            balanceView.setText(getString(R.string.game_view_amount_hidden));
            balanceView.setTextColor(ContextCompat.getColor(this, R.color.view_text_muted));
        } else if (focusStanding.finalGamePoints > 0) {
            balanceView.setText(withSubordinateUnit(getString(
                    R.string.format_game_points_positive,
                    String.format(Locale.getDefault(), "%.0f", focusStanding.finalGamePoints))));
            balanceView.setTextColor(ContextCompat.getColor(this, R.color.view_mint));
        } else if (focusStanding.finalGamePoints < 0) {
            balanceView.setText(withSubordinateUnit(getString(
                    R.string.format_game_points_negative,
                    String.format(Locale.getDefault(), "%.0f", Math.abs(focusStanding.finalGamePoints)))));
            balanceView.setTextColor(ContextCompat.getColor(this, R.color.view_coral));
        } else {
            balanceView.setText(withSubordinateUnit(getString(R.string.game_points_zero)));
            balanceView.setTextColor(ContextCompat.getColor(this, R.color.view_text_secondary));
        }
    }

    /**
     * Shrinks the trailing unit on the header balance so the figure itself carries the emphasis.
     * Text without a unit suffix is returned untouched, which covers the hidden-amount dash.
     */
    private CharSequence withSubordinateUnit(String balanceText) {
        return withSubordinateTail(balanceText, balanceText.lastIndexOf(' '), 0.42f, false);
    }

    /**
     * Demotes everything from {@code splitIndex} onwards, so one string can carry a figure and the
     * qualifier that follows it at two levels of emphasis. Returns the text unchanged when there is
     * nothing to split on.
     *
     * @param mute whether the tail also drops to the muted colour, or only shrinks
     */
    private CharSequence withSubordinateTail(
            String text, int splitIndex, float scale, boolean mute) {
        if (splitIndex <= 0 || splitIndex >= text.length()) {
            return text;
        }
        SpannableString spanned = new SpannableString(text);
        spanned.setSpan(new RelativeSizeSpan(scale), splitIndex, text.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (mute) {
            spanned.setSpan(
                    new ForegroundColorSpan(ContextCompat.getColor(this, R.color.view_text_muted)),
                    splitIndex,
                    text.length(),
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return spanned;
    }

    /**
     * The focused player's score per round, padded to the full round count so the segment bar can
     * index straight into it. A null entry is a round that has not been scored yet.
     */
    private Integer[] roundScoresOf(Player player) {
        Integer[] scores = new Integer[TOTAL_ROUNDS];
        if (player == null || player.getScores() == null) {
            return scores;
        }
        List<Integer> playerScores = player.getScores();
        for (int round = 0; round < TOTAL_ROUNDS && round < playerScores.size(); round++) {
            Integer score = playerScores.get(round);
            scores[round] = score != null && score >= 0 ? score : null;
        }
        return scores;
    }

    /**
     * Up to two initials for the header avatar. A single-word name contributes one letter rather
     * than a truncated pair, so "Priya" reads as P and not PR.
     */
    private String playerInitials(String playerName) {
        if (TextUtils.isEmpty(playerName)) {
            return "?";
        }
        StringBuilder builder = new StringBuilder();
        for (String part : playerName.trim().split("\\s+")) {
            if (part.isEmpty()) {
                continue;
            }
            builder.append(Character.toUpperCase(part.charAt(0)));
            if (builder.length() == 2) {
                break;
            }
        }
        return builder.length() == 0 ? "?" : builder.toString();
    }

    /**
     * Shows how far the focused player moved since the previous snapshot. Only movement is worth a
     * line: an unchanged position would add a row that says nothing, so it stays hidden. The
     * baseline resets whenever the focus moves to a different player, so one player's rank is never
     * compared against another's.
     */
    private void renderPositionDelta(TextView deltaView, String focusKey, int focusPosition) {
        if (deltaView == null) {
            return;
        }
        boolean sameFocus = focusKey != null && focusKey.equals(previousFocusPositionKey);
        int movement = sameFocus && previousFocusPosition > 0 && focusPosition > 0
                ? previousFocusPosition - focusPosition
                : 0;
        previousFocusPositionKey = focusKey;
        previousFocusPosition = focusPosition;

        if (movement == 0) {
            deltaView.setVisibility(View.GONE);
            return;
        }
        int places = Math.abs(movement);
        boolean climbed = movement > 0;
        deltaView.setVisibility(View.VISIBLE);
        deltaView.setText(getResources().getQuantityString(
                climbed ? R.plurals.position_delta_up : R.plurals.position_delta_down,
                places,
                places));
        deltaView.setTextColor(ContextCompat.getColor(
                this, climbed ? R.color.view_mint : R.color.view_coral));
    }

    private boolean isViewModeSelfPlayer(
            com.example.rummypulse.data.GameData gameData, Player player) {
        if (player == null) {
            return false;
        }
        Player mappedPlayer = findMappedPlayerForViewer(gameData);
        if (mappedPlayer != null) {
            return isSamePlayer(mappedPlayer, player);
        }
        String userId = currentUserId();
        if (!TextUtils.isEmpty(userId) && userId.equals(player.getUserId())) {
            return true;
        }
        String publicName = CurrentUserProfileSession.getDisplayName();
        if (!TextUtils.isEmpty(publicName) && !TextUtils.isEmpty(player.getName())) {
            return DisplayNameUtils.firstNameLastInitial(publicName)
                    .equalsIgnoreCase(formatPlayerDisplayName(player))
                    || DisplayNameUtils.firstName(publicName)
                            .equalsIgnoreCase(player.getName());
        }
        return false;
    }

    private boolean isSamePlayer(Player left, Player right) {
        if (left == null || right == null) {
            return false;
        }
        if (!TextUtils.isEmpty(left.getPlayerId())
                && left.getPlayerId().equals(right.getPlayerId())) {
            return true;
        }
        return !TextUtils.isEmpty(left.getUserId())
                && left.getUserId().equals(right.getUserId());
    }

    private PlayerStanding findStandingForPlayer(
            List<PlayerStanding> standings, Player player) {
        if (player == null || standings == null) {
            return null;
        }
        for (PlayerStanding standing : standings) {
            if (isSamePlayer(player, standing.player)) {
                return standing;
            }
        }
        return null;
    }

    private void renderViewModePlayerStatistics(
            com.example.rummypulse.data.GameData gameData, Player player) {
        PlayerRoundStatistics statistics =
                PlayerRoundStatisticsCalculator.calculate(player, gameData);
        View viewRoot = binding.viewModeContent.getRoot();
        ((TextView) viewRoot.findViewById(R.id.view_mode_made_game_count))
                .setText(String.valueOf(statistics.getMadeGameCount()));
        ((TextView) viewRoot.findViewById(R.id.view_mode_packed_count))
                .setText(String.valueOf(statistics.getPackedCount()));
        ((TextView) viewRoot.findViewById(R.id.view_mode_full_hand_count))
                .setText(String.valueOf(statistics.getFullHandCount()));
    }

    private void renderViewModeGamePointsRows(com.example.rummypulse.data.GameData gameData) {
        if (binding == null || binding.viewModeContent == null || gameData == null) {
            return;
        }
        View viewRoot = binding.viewModeContent.getRoot();
        LinearLayout positiveRows = viewRoot.findViewById(R.id.view_mode_positive_rows);
        LinearLayout negativeRows = viewRoot.findViewById(R.id.view_mode_negative_rows);
        LinearLayout hiddenRows = viewRoot.findViewById(R.id.view_mode_hidden_rows);
        View hiddenSection = viewRoot.findViewById(R.id.view_mode_hidden_game_points);
        TextView positiveEmpty = viewRoot.findViewById(R.id.view_mode_positive_empty);
        TextView negativeEmpty = viewRoot.findViewById(R.id.view_mode_negative_empty);
        TextView positiveCountView = viewRoot.findViewById(R.id.view_mode_receives_count);
        TextView negativeCountView = viewRoot.findViewById(R.id.view_mode_pays_count);
        if (positiveRows == null || negativeRows == null || hiddenRows == null
                || positiveEmpty == null || negativeEmpty == null
                || positiveCountView == null || negativeCountView == null) {
            return;
        }
        positiveRows.removeAllViews();
        negativeRows.removeAllViews();
        hiddenRows.removeAllViews();
        List<PlayerStanding> standings = calculateStandings(gameData);
        standings.sort((a, b) -> Integer.compare(a.totalScore, b.totalScore));
        Player mappedPlayer = findMappedPlayerForViewer(gameData);
        if (selectedViewRoundPlayerKey == null) {
            if (mappedPlayer != null) {
                selectedViewRoundPlayerKey = viewPlayerSelectionKey(mappedPlayer);
            } else if (!standings.isEmpty()) {
                selectedViewRoundPlayerKey = viewPlayerSelectionKey(standings.get(0).player);
            }
        }
        int positiveCount = 0;
        int negativeCount = 0;
        for (int i = 0; i < standings.size(); i++) {
            PlayerStanding standing = standings.get(i);
            boolean amountVisible = shouldShowStandingAmountForPlayer(gameData, standing.player);
            LinearLayout targetRows;
            // The gamePoints direction is safe to expose because scores are already
            // visible. Keep restricted amounts hidden, but still place each player in
            // the correct positive/negative column using the internally calculated result.
            if (standing.finalGamePoints < 0) {
                targetRows = negativeRows;
                negativeCount++;
            } else {
                targetRows = positiveRows;
                positiveCount++;
            }
            View row = LayoutInflater.from(this).inflate(
                    R.layout.item_view_game_points_row, targetRows, false);
            boolean isCurrentPlayer = isViewModeSelfPlayer(gameData, standing.player);
            String selectionKey = viewPlayerSelectionKey(standing.player);
            boolean isSelected = selectionKey.equals(selectedViewRoundPlayerKey);
            row.setBackgroundResource(isSelected
                    ? R.drawable.bg_view_player_row_current : R.drawable.bg_view_player_row);
            ((TextView) row.findViewById(R.id.view_game_points_rank)).setText(String.valueOf(i + 1));
            String displayName = formatPlayerDisplayName(standing.player);
            ((TextView) row.findViewById(R.id.view_game_points_name)).setText(isCurrentPlayer
                    ? displayName + "  ·  You" : displayName);
            ((TextView) row.findViewById(R.id.view_game_points_score)).setText(
                    getResources().getQuantityString(
                            R.plurals.standing_score_points,
                            standing.totalScore,
                            standing.totalScore));
            View avatarHost = row.findViewById(R.id.view_game_points_avatar_host);
            TextView direction = row.findViewById(R.id.view_game_points_direction);
            TextView amount = row.findViewById(R.id.view_game_points_amount);
            if (direction == null || amount == null) {
                continue;
            }
            if (!amountVisible) {
                applyStandingFinalGamePointsPlaceholder(amount);
                amount.setBackgroundResource(R.drawable.bg_view_amount_neutral);
                if (standing.finalGamePoints > 0) {
                    direction.setText(getString(R.string.edit_game_points_direction_receives));
                } else if (standing.finalGamePoints < 0) {
                    direction.setText(getString(R.string.edit_game_points_direction_pays));
                } else {
                    direction.setText(getString(R.string.edit_game_points_direction_even));
                }
            } else if (standing.finalGamePoints > 0) {
                amount.setText(getString(
                        R.string.format_game_points_positive,
                        String.format(Locale.getDefault(), "%.0f", standing.finalGamePoints)));
                amount.setTextColor(ContextCompat.getColor(this, R.color.view_mint));
                amount.setBackgroundResource(R.drawable.bg_view_amount_receive);
                direction.setText(getString(R.string.edit_game_points_direction_receives));
            } else if (standing.finalGamePoints < 0) {
                amount.setText(getString(
                        R.string.format_game_points_negative,
                        String.format(Locale.getDefault(), "%.0f", Math.abs(standing.finalGamePoints))));
                amount.setTextColor(ContextCompat.getColor(this, R.color.view_coral));
                amount.setBackgroundResource(R.drawable.bg_view_amount_pay);
                direction.setText(getString(R.string.edit_game_points_direction_pays));
            } else {
                amount.setText(getString(R.string.format_game_points_rounded, 0));
                amount.setTextColor(ContextCompat.getColor(this, R.color.view_text_secondary));
                amount.setBackgroundResource(R.drawable.bg_view_amount_neutral);
                direction.setText(getString(R.string.edit_game_points_direction_even));
            }
            row.setClickable(true);
            row.setFocusable(true);
            row.setOnClickListener(v -> {
                selectedViewRoundPlayerKey = selectionKey;
                renderViewModeGamePointsRows(gameData);
                renderViewModeRoundRows(gameData);
            });
            targetRows.addView(row);
            bindPlayerAvatar(row.findViewById(R.id.view_game_points_avatar_host),
                    standing.player, R.drawable.bg_view_avatar);
        }
        positiveCountView.setText(String.valueOf(positiveCount));
        negativeCountView.setText(String.valueOf(negativeCount));
        positiveEmpty.setVisibility(positiveCount == 0 ? View.VISIBLE : View.GONE);
        negativeEmpty.setVisibility(negativeCount == 0 ? View.VISIBLE : View.GONE);
        if (hiddenSection != null) {
            hiddenSection.setVisibility(View.GONE);
        }
    }

    private String viewPlayerSelectionKey(Player player) {
        if (player == null) {
            return "";
        }
        if (!TextUtils.isEmpty(player.getPlayerId())) {
            return "p:" + player.getPlayerId();
        }
        if (!TextUtils.isEmpty(player.getUserId())) {
            return "u:" + player.getUserId();
        }
        return "n:" + String.valueOf(player.getName());
    }

    private Player findMappedPlayerForViewer(com.example.rummypulse.data.GameData gameData) {
        String userId = currentUserId();
        if (TextUtils.isEmpty(userId) || gameData == null || gameData.getPlayers() == null) {
            return null;
        }
        Player creatorSlot = null;
        for (Player player : gameData.getPlayers()) {
            if (userId.equals(player.getUserId())) {
                return player;
            }
            if (Boolean.TRUE.equals(player.getIsCreator())) {
                creatorSlot = player;
            }
        }
        com.example.rummypulse.data.GameAuth auth = viewModel.getGameAuth().getValue();
        if (auth != null && userId.equals(auth.getCreatorUserId())) {
            return creatorSlot;
        }
        return null;
    }

    private Player findPlayerBySelectionKey(
            com.example.rummypulse.data.GameData gameData, String selectionKey) {
        if (TextUtils.isEmpty(selectionKey) || gameData == null || gameData.getPlayers() == null) {
            return null;
        }
        for (Player player : gameData.getPlayers()) {
            if (selectionKey.equals(viewPlayerSelectionKey(player))) {
                return player;
            }
        }
        return null;
    }

    private void renderViewModeRoundRows(com.example.rummypulse.data.GameData gameData) {
        LinearLayout container = binding.viewModeContent.getRoot().findViewById(R.id.view_mode_round_rows);
        TextView empty = binding.viewModeContent.getRoot().findViewById(R.id.view_mode_round_empty);
        TextView title = binding.viewModeContent.getRoot().findViewById(R.id.view_mode_round_title);
        TextView subtitle = binding.viewModeContent.getRoot().findViewById(R.id.view_mode_round_subtitle);
        View totalContainer = binding.viewModeContent.getRoot().findViewById(
                R.id.view_mode_round_total_container);
        TextView totalScore = binding.viewModeContent.getRoot().findViewById(
                R.id.view_mode_round_total_score);
        container.removeAllViews();
        Player displayPlayer = findPlayerBySelectionKey(gameData, selectedViewRoundPlayerKey);
        if (displayPlayer == null) {
            displayPlayer = findMappedPlayerForViewer(gameData);
        }
        if (displayPlayer == null) {
            container.setVisibility(View.GONE);
            empty.setVisibility(View.VISIBLE);
            title.setText(getString(R.string.view_mode_round_scores_title));
            subtitle.setText(getString(R.string.view_mode_select_player_subtitle));
            empty.setText(getString(R.string.view_mode_select_player_empty));
            totalContainer.setVisibility(View.GONE);
            return;
        }
        container.setVisibility(View.VISIBLE);
        empty.setVisibility(View.GONE);
        totalContainer.setVisibility(View.VISIBLE);
        totalScore.setText(String.valueOf(displayPlayer.getTotalScore()));
        boolean isCurrentPlayer = isViewModeSelfPlayer(gameData, displayPlayer);
        title.setText(isCurrentPlayer
                ? getString(R.string.my_round_scores_title)
                : formatPlayerDisplayName(displayPlayer) + "'s Scores");
        subtitle.setText(getString(R.string.players_round_scores_subtitle));
        int currentRound = calculateCurrentRound(gameData);
        LinearLayout row = null;
        for (int round = 0; round < 10; round++) {
            if (round % 5 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
                container.addView(row);
            }
            View tile = LayoutInflater.from(this).inflate(
                    R.layout.item_view_round_score, row, false);
            LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(
                    0, dpToPx(68), 1f);
            tileParams.setMargins(dpToPx(3), dpToPx(3), dpToPx(3), dpToPx(3));
            tile.setLayoutParams(tileParams);
            TextView roundView = tile.findViewById(R.id.view_round_number);
            TextView scoreView = tile.findViewById(R.id.view_round_score);
            roundView.setText(getString(R.string.dialog_pick_round_chip, round + 1));
            Integer score = displayPlayer.getScores() != null
                    && round < displayPlayer.getScores().size()
                    ? displayPlayer.getScores().get(round) : null;
            if (score != null && score >= 0) {
                scoreView.setText(String.valueOf(score));
                if (score == 0 || score < 40) {
                    tile.setBackgroundResource(R.drawable.bg_view_round_good);
                    scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_mint));
                } else if (score <= 65) {
                    tile.setBackgroundResource(R.drawable.bg_view_round_medium);
                    scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_gold));
                } else {
                    tile.setBackgroundResource(R.drawable.bg_view_round_high);
                    scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_coral));
                }
            } else if (round + 1 == currentRound && !isGameCompleted(gameData)) {
                scoreView.setText("…");
                tile.setBackgroundResource(R.drawable.bg_view_round_active);
                scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_violet_light));
            } else {
                scoreView.setText("–");
                tile.setBackgroundResource(R.drawable.bg_view_round_cell);
                scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_text_muted));
            }
            row.addView(tile);
        }
    }

    /**
     * Keeps the edit-mode scroll clear of the floating header by measuring it rather than trusting
     * a fixed inset. The header overlays the scroll, so its height has to be handed back as top
     * padding; that height moves with the caption sizes and with the reader's font scale, so a
     * hard-coded value drifts into either an overlap or a gap.
     */
    private void syncEditContentInset() {
        View header = binding.gameInfoHeader;
        View content = binding.gameEditContent;
        if (header.getVisibility() != View.VISIBLE) {
            return;
        }
        header.post(() -> {
            int gap = Math.round(16f * getResources().getDisplayMetrics().density);
            int inset = Math.max(0, header.getBottom() - content.getTop() + gap);
            if (content.getPaddingTop() != inset) {
                content.setPadding(
                        content.getPaddingLeft(),
                        inset,
                        content.getPaddingRight(),
                        content.getPaddingBottom());
            }
        });
    }

    private void updateGameInfoHeader(com.example.rummypulse.data.GameData gameData) {
        // This is the legacy edit-mode header. The dedicated read-only surface has
        // its own gamePoints hero and must never render this card over it.
        boolean editMode = Boolean.TRUE.equals(viewModel.getEditAccessGranted().getValue());
        binding.gameInfoHeader.setVisibility(editMode ? View.VISIBLE : View.GONE);
        syncEditContentInset();

        // Setup Share button click listener (set up each time header is updated)
        binding.btnShareHeader.setOnClickListener(v -> {
            shareStandingsToWhatsApp();
        });
        
        // Update Point Value
        binding.textHeaderGamePointFactor.setText(getString(
                R.string.format_game_point_factor,
                formatGamePointFactor(gameData.getGamePointFactor())));
        
        // Update Number of Players
        int numberOfPlayers = gameData.getPlayers() != null ? gameData.getPlayers().size() : 0;
        binding.textHeaderPlayers.setText(String.valueOf(numberOfPlayers));
        
        // The edit header already shows a connectivity badge, so it suppresses the live pill.
        bindRoundIndicator(binding.editHeaderRoundIndicator.getRoot(), gameData, true);
        
        // Update BoardAdjustment %
        binding.textHeaderBoardAdjustment.setText(String.format(
                Locale.getDefault(), "%.0f%% · ", gameData.getBoardAdjustmentPercent()));
        
        // Update Total BoardAdjustment Amount (rounded, no decimals)
        double totalBoardPoints = calculateTotalBoardPoints(gameData);
        binding.textHeaderTotalBoardPoints.setText(getString(
                R.string.format_game_points_rounded, Math.round(totalBoardPoints)));

        renderEditHeaderPerformance(gameData);
        
        // Game PIN is not shown in the compact header (same layout in edit and view mode)
        updateHeaderPinVisibility();

        updateScoreEntryButtonsVisibility(gameData);
    }

    private void renderEditHeaderPerformance(
            com.example.rummypulse.data.GameData gameData) {
        FirebaseUser currentUser = FirebaseAuth.getInstance().getCurrentUser();
        String userId = currentUser == null ? null : currentUser.getUid();
        List<PlayerStanding> standings = calculateStandings(gameData);
        standings.sort((left, right) -> Integer.compare(left.totalScore, right.totalScore));

        PlayerStanding mappedStanding = null;
        int position = -1;
        if (!TextUtils.isEmpty(userId)) {
            for (int index = 0; index < standings.size(); index++) {
                if (userId.equals(standings.get(index).player.getUserId())) {
                    mappedStanding = standings.get(index);
                    position = index + 1;
                    break;
                }
            }
        }

        RoundSegmentBar segments = binding.editHeaderRoundIndicator.getRoot()
                .findViewById(R.id.round_segment_bar);

        if (mappedStanding == null) {
            binding.editHeaderPerformanceTitle.setText(getString(R.string.game_overview_title));
            binding.editHeaderPlayerInitials.setVisibility(View.GONE);
            binding.editHeaderPlayerPosition.setText(
                    getString(R.string.game_view_amount_hidden));
            binding.editHeaderPlayerBalance.setText(
                    getString(R.string.game_view_amount_hidden));
            binding.editHeaderPlayerBalance.setTextColor(
                    ContextCompat.getColor(this, R.color.view_text_muted));
            if (segments != null) {
                segments.setRoundScores(null);
            }
            bindEditHeaderStatistics(null, gameData);
            return;
        }

        binding.editHeaderPerformanceTitle.setText(getString(R.string.my_performance_title));
        binding.editHeaderPlayerInitials.setVisibility(View.VISIBLE);
        binding.editHeaderPlayerInitials.setText(
                playerInitials(formatPlayerDisplayName(mappedStanding.player)));
        String rank = getString(R.string.view_header_rank_value, position, standings.size());
        binding.editHeaderPlayerPosition.setText(
                withSubordinateTail(rank, rank.indexOf(' '), 0.62f, true));
        if (segments != null) {
            segments.setRoundScores(roundScoresOf(mappedStanding.player));
        }
        if (!shouldShowStandingAmountForPlayer(gameData, mappedStanding.player)) {
            binding.editHeaderPlayerBalance.setText(
                    getString(R.string.game_view_amount_hidden));
            binding.editHeaderPlayerBalance.setTextColor(
                    ContextCompat.getColor(this, R.color.view_text_muted));
        } else if (mappedStanding.finalGamePoints > 0) {
            binding.editHeaderPlayerBalance.setText(withSubordinateUnit(getString(
                    R.string.format_game_points_positive,
                    String.format(Locale.getDefault(), "%.0f", mappedStanding.finalGamePoints))));
            binding.editHeaderPlayerBalance.setTextColor(
                    ContextCompat.getColor(this, R.color.view_mint));
        } else if (mappedStanding.finalGamePoints < 0) {
            binding.editHeaderPlayerBalance.setText(withSubordinateUnit(getString(
                    R.string.format_game_points_negative,
                    String.format(Locale.getDefault(), "%.0f", Math.abs(mappedStanding.finalGamePoints)))));
            binding.editHeaderPlayerBalance.setTextColor(
                    ContextCompat.getColor(this, R.color.view_coral));
        } else {
            binding.editHeaderPlayerBalance.setText(
                    withSubordinateUnit(getString(R.string.game_points_zero)));
            binding.editHeaderPlayerBalance.setTextColor(
                    ContextCompat.getColor(this, R.color.view_text_secondary));
        }
        bindEditHeaderStatistics(mappedStanding.player, gameData);
    }

    private void bindEditHeaderStatistics(
            Player player, com.example.rummypulse.data.GameData gameData) {
        PlayerRoundStatistics statistics =
                PlayerRoundStatisticsCalculator.calculate(player, gameData);
        binding.editHeaderMadeGameCount.setText(
                String.valueOf(statistics.getMadeGameCount()));
        binding.editHeaderPackedCount.setText(
                String.valueOf(statistics.getPackedCount()));
        binding.editHeaderFullHandCount.setText(
                String.valueOf(statistics.getFullHandCount()));
    }

    /**
     * Shows the header action to open the one-player-at-a-time score wizard when in edit mode
     * and the game still has at least one incomplete round.
     */
    private void updateEnterRoundScoresButtonVisibility(com.example.rummypulse.data.GameData gameData) {
        Boolean editAccess = viewModel.getEditAccessGranted().getValue();
        if (editAccess == null || !editAccess) {
            binding.btnEnterRoundScores.setVisibility(View.GONE);
            return;
        }
        if (gameData == null || gameData.getPlayers() == null || gameData.getPlayers().isEmpty()) {
            binding.btnEnterRoundScores.setVisibility(View.GONE);
            return;
        }
        boolean show = hasCompletePlayerMappings(gameData) && !isGameCompleted(gameData);
        binding.btnEnterRoundScores.setVisibility(show ? View.VISIBLE : View.GONE);
    }

    private void updateScoreEntryButtonsVisibility(com.example.rummypulse.data.GameData gameData) {
        updateEnterRoundScoresButtonVisibility(gameData);
        updateCorrectPastRoundButtonVisibility(gameData);
    }

    /** Shows the edit icon when at least one past round can be corrected. */
    private void updateCorrectPastRoundButtonVisibility(com.example.rummypulse.data.GameData gameData) {
        Boolean editAccess = viewModel.getEditAccessGranted().getValue();
        if (editAccess == null || !editAccess) {
            binding.btnCorrectPastRound.setVisibility(View.GONE);
            return;
        }
        if (!hasCompletePlayerMappings(gameData)) {
            binding.btnCorrectPastRound.setVisibility(View.GONE);
            return;
        }
        int maxPast = getMaxCorrectablePastRound(gameData);
        binding.btnCorrectPastRound.setVisibility(maxPast >= 1 ? View.VISIBLE : View.GONE);
    }

    /** Past rounds that can be corrected: R1..R(active-1), or R1..R10 when game is complete. */
    private int getMaxCorrectablePastRound(com.example.rummypulse.data.GameData gameData) {
        if (gameData == null || gameData.getPlayers() == null || gameData.getPlayers().isEmpty()) {
            return 0;
        }
        if (isGameCompleted(gameData)) {
            return 10;
        }
        GameIntegrityResult integrity = GameIntegrityValidator.validate(gameData);
        int active = getActiveIncompleteRound1BasedOrZero(gameData);
        // A hole that later rounds already contradict must stay repairable. That hole is
        // always the active round, so include it; otherwise the range stops one short of
        // the only round needing correction and leaves no way in.
        if (integrity.hasLaterRoundConflict()) {
            return integrity.getFirstMissingRound();
        }
        return active > 1 ? active - 1 : 0;
    }
    
    private void updateHeaderPinVisibility() {
        binding.textHeaderGamePin.setVisibility(View.GONE);
        binding.headerPinDivider.setVisibility(View.GONE);
    }
    
    private double calculateTotalBoardPoints(com.example.rummypulse.data.GameData gameData) {
        if (gameData == null || gameData.getPlayers() == null) {
            return 0.0;
        }

        return calculateGamePoints(gameData).getBoardPoints();
    }

    private GamePointsCalculator.Result calculateGamePoints(
            com.example.rummypulse.data.GameData gameData) {
        List<Integer> playerScores = new ArrayList<>();
        if (gameData != null && gameData.getPlayers() != null) {
            for (Player player : gameData.getPlayers()) {
                playerScores.add(player != null ? player.getTotalScore() : 0);
            }
        }
        return GamePointsCalculator.calculate(
                playerScores,
                gameData != null ? gameData.getGamePointFactor() : 0,
                gameData != null ? gameData.getBoardAdjustmentPercent() : 0,
                gameData != null ? gameData.getNumPlayers() : 0);
    }

    private void generatePlayerCards(com.example.rummypulse.data.GameData gameData) {
        if (isDragging) {
            return;
        }
        if (gameData == null || gameData.getPlayers() == null) {
            return;
        }
        GameDataSchema.normalize(gameData);
        bindRacePanel(gameData);
        binding.playersContainer.removeAllViews();
        java.util.Map<String, PlayerStanding> standingsByPlayerId =
                buildStandingsByPlayerId(gameData);

        if (playerListSortMode == PlayerListSortMode.GAME_POINTS_ORDER) {
            generateGamePointsOrderedPlayerCards(gameData, standingsByPlayerId);
        } else {
            generateGameOrderedPlayerCards(gameData, standingsByPlayerId);
        }
    }

    private void generateGameOrderedPlayerCards(
            com.example.rummypulse.data.GameData gameData,
            java.util.Map<String, PlayerStanding> standingsByPlayerId) {
        for (int playerIndex = 0; playerIndex < gameData.getPlayers().size(); playerIndex++) {
            com.example.rummypulse.data.Player player = gameData.getPlayers().get(playerIndex);
            binding.playersContainer.addView(
                    createPlayerCardView(
                            player,
                            gameData,
                            standingsByPlayerId,
                            playerIndex));
        }
    }

    private void generateGamePointsOrderedPlayerCards(
            com.example.rummypulse.data.GameData gameData,
            java.util.Map<String, PlayerStanding> standingsByPlayerId) {
        for (com.example.rummypulse.data.Player player :
                getGamePointsOrderedPlayers(gameData, standingsByPlayerId)) {
            binding.playersContainer.addView(
                    createPlayerCardView(
                            player,
                            gameData,
                            standingsByPlayerId,
                            -1));
        }
    }

    private java.util.List<com.example.rummypulse.data.Player> getGamePointsOrderedPlayers(
            com.example.rummypulse.data.GameData gameData,
            java.util.Map<String, PlayerStanding> standingsByPlayerId) {
        java.util.List<PlayerStanding> positive = new java.util.ArrayList<>();
        java.util.List<PlayerStanding> negative = new java.util.ArrayList<>();
        java.util.List<PlayerStanding> even = new java.util.ArrayList<>();
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            PlayerStanding standing = standingsByPlayerId.get(player.getPlayerId());
            if (standing == null) {
                PlayerStanding placeholder = new PlayerStanding();
                placeholder.player = player;
                even.add(placeholder);
                continue;
            }
            if (standing.finalGamePoints > 0) {
                positive.add(standing);
            } else if (standing.finalGamePoints < 0) {
                negative.add(standing);
            } else {
                even.add(standing);
            }
        }
        Comparator<PlayerStanding> byRank = Comparator.comparingInt(s -> s.rank);
        positive.sort(byRank);
        negative.sort(byRank);
        even.sort(byRank);

        java.util.List<com.example.rummypulse.data.Player> ordered = new java.util.ArrayList<>();
        for (PlayerStanding standing : positive) {
            ordered.add(standing.player);
        }
        for (PlayerStanding standing : negative) {
            ordered.add(standing.player);
        }
        for (PlayerStanding standing : even) {
            ordered.add(standing.player);
        }
        return ordered;
    }

    private View createPlayerCardView(
            com.example.rummypulse.data.Player player,
            com.example.rummypulse.data.GameData gameData,
            java.util.Map<String, PlayerStanding> standingsByPlayerId,
            int playerIndex) {
        final String stablePlayerId = player.getPlayerId();
        View playerCardView = LayoutInflater.from(this).inflate(
                R.layout.item_player_card, binding.playersContainer, false);

        EditText playerName = playerCardView.findViewById(R.id.text_player_name);
        View mapPlayerButton = playerCardView.findViewById(R.id.btn_map_player);
        playerName.setText(formatPlayerDisplayName(player));
        playerName.setEnabled(false);
        playerName.setFocusable(false);
        playerName.setCursorVisible(false);
        applyPlayerNameLock(playerName);

        TextView playerId = playerCardView.findViewById(R.id.text_player_id);
        if (gameData.getNumPlayers() > 2 && player.getRandomNumber() != null) {
            playerId.setText(getString(R.string.player_id_prefix, player.getRandomNumber()));
            playerId.setVisibility(View.VISIBLE);
        }
        TextView pendingSync =
                playerCardView.findViewById(R.id.text_player_pending_sync);
        pendingSync.setVisibility(
                pendingPlayerIds.contains(stablePlayerId)
                        ? View.VISIBLE
                        : View.GONE);

        // Linking and removing both belong to the mapping dialog the avatar opens, so the card
        // itself carries no controls - it is something you read.
        bindMapPlayerButton(mapPlayerButton, player);
        mapPlayerButton.setOnClickListener(v ->
                openMapPlayerDialog(stablePlayerId, mapPlayerButton, playerName));

        ImageView dragHandle = playerCardView.findViewById(R.id.drag_handle);
        Boolean editAccess = viewModel.getEditAccessGranted().getValue();
        boolean dragEnabled = editAccess != null && editAccess
                && playerListSortMode == PlayerListSortMode.GAME_ORDER
                && playerIndex >= 0;
        if (dragEnabled) {
            dragHandle.setVisibility(View.VISIBLE);
            setupDragAndDrop(playerCardView, stablePlayerId);
        } else {
            dragHandle.setVisibility(View.GONE);
        }

        bindMergedPlayerMetrics(playerCardView, player, gameData, standingsByPlayerId);

        playerCardView.setOnClickListener(v -> togglePlayerCardDetail(stablePlayerId));
        bindPlayerCardExpansion(playerCardView, stablePlayerId);
        playerCardView.setTag(REAL_PLAYER_CARD_TAG);
        playerCardView.setTag(R.id.text_player_id, stablePlayerId);
        return playerCardView;
    }

    /**
     * Opens the player-mapping dialog against the freshest game data rather than the copy the row
     * was built from, because a row can sit on screen across several updates.
     */
    private void openMapPlayerDialog(String playerId, View mapButton, EditText playerNameView) {
        Boolean canEdit = viewModel.getEditAccessGranted().getValue();
        if (!Boolean.TRUE.equals(canEdit)) {
            ModernToast.info(this, getString(R.string.map_player_editor_only));
            return;
        }
        com.example.rummypulse.data.GameData latestGameData = viewModel.getGameData().getValue();
        com.example.rummypulse.data.Player latestPlayer =
                GameDataSchema.findPlayer(latestGameData, playerId);
        if (latestGameData == null || latestPlayer == null) {
            ModernToast.error(this, "Latest game data is unavailable. Please retry.");
            return;
        }
        showMapPlayerDialog(playerId, latestPlayer, latestGameData, mapButton, playerNameView);
    }

    /**
     * Opens one player's detail and closes whichever was open. Tapping the row is the whole
     * control, so a second row opening while the first stays open would push the thing just tapped
     * off screen as often as not.
     */
    private void togglePlayerCardDetail(String playerId) {
        expandedPlayerCardId = TextUtils.equals(expandedPlayerCardId, playerId) ? null : playerId;
        com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
        if (gameData != null) {
            renderPlayerCardsFromState(gameData);
        }
    }

    /**
     * Applies the open or closed state. Expansion is tracked on the activity rather than the view
     * so it survives the list being rebuilt under it by an incoming score.
     */
    private void bindPlayerCardExpansion(View playerCard, String playerId) {
        View detail = playerCard.findViewById(R.id.player_card_detail);
        if (detail == null) {
            return;
        }
        detail.setVisibility(
                TextUtils.equals(expandedPlayerCardId, playerId) ? View.VISIBLE : View.GONE);
    }

    /**
     * Fills the open row's hand counts. The calculator is the one both performance headers use and
     * works entirely off in-memory scores, so opening a row costs no read.
     */
    private void bindPlayerCardDetail(
            View playerCard,
            com.example.rummypulse.data.Player player,
            com.example.rummypulse.data.GameData gameData) {
        TextView made = playerCard.findViewById(R.id.text_player_made_count);
        TextView packed = playerCard.findViewById(R.id.text_player_packed_count);
        TextView fullHand = playerCard.findViewById(R.id.text_player_full_hand_count);
        if (made == null || packed == null || fullHand == null) {
            return;
        }
        PlayerRoundStatistics statistics =
                PlayerRoundStatisticsCalculator.calculate(player, gameData);
        made.setText(String.valueOf(statistics.getMadeGameCount()));
        packed.setText(String.valueOf(statistics.getPackedCount()));
        fullHand.setText(String.valueOf(statistics.getFullHandCount()));
        bindPlayerCardRoundTiles(playerCard, player, gameData);
    }

    /**
     * The ten round tiles inside an open card, drawn the way the round scores are drawn everywhere
     * else in the app. Only the open card builds them: every other row would be inflating ten
     * views it is not showing, on every score that lands.
     */
    private void bindPlayerCardRoundTiles(
            View playerCard,
            com.example.rummypulse.data.Player player,
            com.example.rummypulse.data.GameData gameData) {
        LinearLayout rows = playerCard.findViewById(R.id.player_card_round_rows);
        if (rows == null) {
            return;
        }
        if (!TextUtils.equals(expandedPlayerCardId, player.getPlayerId())) {
            rows.removeAllViews();
            return;
        }
        rows.removeAllViews();

        int currentRound = calculateCurrentRound(gameData);
        boolean completed = isGameCompleted(gameData);
        float density = getResources().getDisplayMetrics().density;
        int margin = Math.round(3 * density);
        for (int rowIndex = 0; rowIndex < 2; rowIndex++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            if (rowIndex > 0) {
                rowParams.topMargin = margin * 2;
            }
            row.setLayoutParams(rowParams);
            rows.addView(row);

            for (int column = 0; column < 5; column++) {
                int roundIndex = rowIndex * 5 + column;
                View tile = LayoutInflater.from(this).inflate(
                        R.layout.item_view_round_score, row, false);
                LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(
                        0, Math.round(58 * density), 1f);
                tileParams.setMargins(margin, 0, margin, 0);
                tile.setLayoutParams(tileParams);
                ((TextView) tile.findViewById(R.id.view_round_number))
                        .setText(getString(R.string.dialog_pick_round_chip, roundIndex + 1));
                TextView scoreView = tile.findViewById(R.id.view_round_score);
                Integer score = player.getScores() != null
                        && roundIndex < player.getScores().size()
                        ? player.getScores().get(roundIndex) : null;
                if (score != null && score >= 0) {
                    scoreView.setText(String.valueOf(score));
                    if (score < 40) {
                        tile.setBackgroundResource(R.drawable.bg_view_round_good);
                        scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_mint));
                    } else if (score <= 65) {
                        tile.setBackgroundResource(R.drawable.bg_view_round_medium);
                        scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_gold));
                    } else {
                        tile.setBackgroundResource(R.drawable.bg_view_round_high);
                        scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_coral));
                    }
                } else if (!completed && roundIndex + 1 == currentRound) {
                    scoreView.setText("…");
                    tile.setBackgroundResource(R.drawable.bg_view_round_active);
                    scoreView.setTextColor(
                            ContextCompat.getColor(this, R.color.view_violet_light));
                } else {
                    scoreView.setText("–");
                    tile.setBackgroundResource(R.drawable.bg_view_round_cell);
                    scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_text_muted));
                }
                row.addView(tile);
            }
        }
    }

    private static final int[] RACE_LINE_COLORS = {
            R.color.race_line_1, R.color.race_line_2, R.color.race_line_3, R.color.race_line_4,
            R.color.race_line_5, R.color.race_line_6, R.color.race_line_7, R.color.race_line_8};

    /**
     * Draws the game so far as one line per player. Every number comes from scores already held in
     * {@code gameData}, so the panel costs no read; it is the same data the list shows, read along
     * the round axis instead of only at its last value.
     */
    private void bindRacePanel(com.example.rummypulse.data.GameData gameData) {
        View panel = binding.getRoot().findViewById(R.id.race_panel);
        if (panel == null) {
            return;
        }
        boolean editMode = Boolean.TRUE.equals(viewModel.getEditAccessGranted().getValue());
        int playedRounds = findLastCompletedRound(gameData);
        List<com.example.rummypulse.data.Player> players = gameData.getPlayers();
        // Before a single round is in there is no race to draw, and an empty grid is just noise.
        if (!editMode || players == null || players.isEmpty() || playedRounds < 1) {
            panel.setVisibility(View.GONE);
            return;
        }
        panel.setVisibility(View.VISIBLE);
        if (racePanelCollapsed) {
            return;
        }

        java.util.Map<String, PlayerStanding> standings = buildStandingsByPlayerId(gameData);
        Player viewerPlayer = findMappedPlayerForViewer(gameData);
        String viewerId = viewerPlayer == null ? null : viewerPlayer.getPlayerId();

        List<GameRaceChartView.RaceLine> raceLines = new ArrayList<>(players.size());
        for (int index = 0; index < players.size(); index++) {
            com.example.rummypulse.data.Player player = players.get(index);
            PlayerStanding standing = standings.get(player.getPlayerId());
            boolean emphasised = (standing != null && standing.rank == 1)
                    || (viewerId != null && viewerId.equals(player.getPlayerId()));
            raceLines.add(new GameRaceChartView.RaceLine(
                    formatPlayerDisplayName(player),
                    ContextCompat.getColor(
                            this, RACE_LINE_COLORS[index % RACE_LINE_COLORS.length]),
                    cumulativeTotalsOf(player, playedRounds),
                    emphasised));
        }
        ((GameRaceChartView) panel.findViewById(R.id.race_chart))
                .setRace(raceLines, TOTAL_ROUNDS);

        bindRaceLeadChange(panel, gameData, playedRounds);
    }

    /** Running total after each played round. A round nobody scored ends the run. */
    private List<Integer> cumulativeTotalsOf(
            com.example.rummypulse.data.Player player, int playedRounds) {
        List<Integer> totals = new ArrayList<>(playedRounds);
        List<Integer> scores = player.getScores();
        if (scores == null) {
            return totals;
        }
        int running = 0;
        for (int round = 0; round < playedRounds && round < scores.size(); round++) {
            Integer score = scores.get(round);
            if (score == null || score < 0) {
                break;
            }
            running += score;
            totals.add(running);
        }
        return totals;
    }

    /**
     * Names the round where the current leader took the lead. Hidden while the leader has held it
     * from the first round, because "nobody has been overtaken" is not worth a line of its own.
     */
    private void bindRaceLeadChange(
            View panel, com.example.rummypulse.data.GameData gameData, int playedRounds) {
        TextView leadChange = panel.findViewById(R.id.race_lead_change);
        List<com.example.rummypulse.data.Player> players = gameData.getPlayers();
        String previousLeaderId = null;
        int changedAtRound = 0;
        com.example.rummypulse.data.Player leaderAtChange = null;

        for (int round = 1; round <= playedRounds; round++) {
            com.example.rummypulse.data.Player leader = null;
            int bestTotal = Integer.MAX_VALUE;
            for (com.example.rummypulse.data.Player player : players) {
                List<Integer> totals = cumulativeTotalsOf(player, round);
                if (totals.size() < round) {
                    continue;
                }
                int total = totals.get(round - 1);
                if (total < bestTotal) {
                    bestTotal = total;
                    leader = player;
                }
            }
            if (leader == null) {
                continue;
            }
            if (previousLeaderId != null && !previousLeaderId.equals(leader.getPlayerId())) {
                changedAtRound = round;
                leaderAtChange = leader;
            }
            previousLeaderId = leader.getPlayerId();
        }

        if (changedAtRound == 0 || leaderAtChange == null) {
            leadChange.setVisibility(View.GONE);
            return;
        }
        leadChange.setVisibility(View.VISIBLE);
        leadChange.setText(getString(
                R.string.race_lead_change,
                changedAtRound,
                formatPlayerDisplayName(leaderAtChange)));
    }

    private boolean shouldRegeneratePlayerCards(com.example.rummypulse.data.GameData gameData) {
        if (gameData == null || gameData.getPlayers() == null) {
            return true;
        }
        java.util.List<String> renderedPlayerIds = renderedPlayerCardIds();
        if (renderedPlayerIds.size() != gameData.getPlayers().size()) {
            return true;
        }
        java.util.List<com.example.rummypulse.data.Player> expectedPlayers;
        if (playerListSortMode == PlayerListSortMode.GAME_ORDER) {
            expectedPlayers = gameData.getPlayers();
        } else {
            expectedPlayers = getGamePointsOrderedPlayers(
                    gameData, buildStandingsByPlayerId(gameData));
        }
        for (int index = 0; index < expectedPlayers.size(); index++) {
            if (!expectedPlayers.get(index).getPlayerId().equals(renderedPlayerIds.get(index))) {
                return true;
            }
        }
        return false;
    }

    private java.util.List<String> renderedPlayerCardIds() {
        java.util.List<String> playerIds = new java.util.ArrayList<>();
        for (int index = 0; index < binding.playersContainer.getChildCount(); index++) {
            View child = binding.playersContainer.getChildAt(index);
            if (!REAL_PLAYER_CARD_TAG.equals(child.getTag())) {
                continue;
            }
            Object renderedId = child.getTag(R.id.text_player_id);
            if (renderedId instanceof String) {
                playerIds.add((String) renderedId);
            }
        }
        return playerIds;
    }

    private View findPlayerCardById(String playerId) {
        if (TextUtils.isEmpty(playerId)) {
            return null;
        }
        for (int index = 0; index < binding.playersContainer.getChildCount(); index++) {
            View child = binding.playersContainer.getChildAt(index);
            if (!REAL_PLAYER_CARD_TAG.equals(child.getTag())) {
                continue;
            }
            Object renderedId = child.getTag(R.id.text_player_id);
            if (playerId.equals(renderedId)) {
                return child;
            }
        }
        return null;
    }

    private void renderPlayerCardsFromState(
            com.example.rummypulse.data.GameData gameData) {
        if (isDragging) {
            return;
        }
        bindRacePanel(gameData);
        if (shouldRegeneratePlayerCards(gameData)) {
            generatePlayerCards(gameData);
            return;
        }
        java.util.Map<String, PlayerStanding> standingsByPlayerId =
                buildStandingsByPlayerId(gameData);
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            View card = findPlayerCardById(player.getPlayerId());
            if (card == null) {
                generatePlayerCards(gameData);
                return;
            }
            EditText name = card.findViewById(R.id.text_player_name);
            String displayName = formatPlayerDisplayName(player);
            if (!displayName.contentEquals(name.getText())) {
                name.setText(displayName);
            }
            applyPlayerNameLock(name);
            bindMapPlayerButton(card.findViewById(R.id.btn_map_player), player);
            bindPlayerCardExpansion(card, player.getPlayerId());
            bindMergedPlayerMetrics(card, player, gameData, standingsByPlayerId);
            TextView pending = card.findViewById(R.id.text_player_pending_sync);
            pending.setVisibility(
                    pendingPlayerIds.contains(player.getPlayerId())
                            ? View.VISIBLE
                            : View.GONE);
        }
    }

    private void prefetchPlayerDirectory() {
        appUserRepository.getUsersCached(new AppUserRepository.UsersCallback() {
            @Override
            public void onSuccess(List<AppUser> users) {
                runOnUiThread(() -> applyCachedPlayerDirectory(users));
            }

            @Override
            public void onFailure(Exception exception) {
                // The picker shows a retryable error if the user opens it before a later retry.
            }
        });
    }

    private void applyCachedPlayerDirectory(List<AppUser> users) {
        if (isFinishing()) {
            return;
        }
        cachedDirectoryUsers = sortDirectoryUsers(users);
        refreshPlayerAvatars();
        requestMissingDirectoryUsers(viewModel.getGameData().getValue());
        List<GameViewApproval> requests = viewModel.getPendingViewRequests().getValue();
        if (requests != null) {
            renderViewRequests(requests);
        }
        com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
        if (gameData == null) {
            return;
        }
        Boolean editAccess = viewModel.getEditAccessGranted().getValue();
        if (Boolean.TRUE.equals(editAccess)) {
            renderPlayerCardsFromState(gameData);
        } else {
            updateViewMode(gameData);
        }
    }

    /**
     * A player mapped to an account this device has not loaded yet (for example a profile created
     * after the directory was cached) shows its stored name but no photo; fetch profile changes once.
     */
    private void requestMissingDirectoryUsers(com.example.rummypulse.data.GameData gameData) {
        if (cachedDirectoryUsers == null || gameData == null || gameData.getPlayers() == null) {
            return;
        }
        java.util.Set<String> knownUserIds = new java.util.HashSet<>();
        for (AppUser user : cachedDirectoryUsers) {
            if (user != null && user.getUserId() != null) {
                knownUserIds.add(user.getUserId());
            }
        }
        boolean missing = false;
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            String userId = player != null ? player.getUserId() : null;
            if (!TextUtils.isEmpty(userId) && !knownUserIds.contains(userId)
                    && requestedDirectoryUserIds.add(userId)) {
                missing = true;
            }
        }
        if (missing) {
            appUserRepository.refreshProfileChangesNow(null);
        }
    }

    private List<AppUser> sortDirectoryUsers(List<AppUser> users) {
        List<AppUser> sorted = users == null ? new ArrayList<>() : new ArrayList<>(users);
        sorted.sort(Comparator.comparing(
                this::userDisplayName,
                String.CASE_INSENSITIVE_ORDER));
        return sorted;
    }

    private List<AppUser> mappingDirectoryUsers(List<AppUser> users) {
        return sortDirectoryUsers(AppUserDirectoryFilter.forPlayerMapping(users));
    }

    private void bindMapPlayerButton(View avatarHost, com.example.rummypulse.data.Player player) {
        if (avatarHost == null || player == null) {
            return;
        }
        boolean linked = !TextUtils.isEmpty(player.getUserId());
        bindPlayerAvatar(
                avatarHost,
                player,
                linked ? R.drawable.bg_edit_avatar_linked : R.drawable.bg_view_avatar);
        avatarHost.setContentDescription(linked
                ? getString(R.string.map_player_linked_icon_description, player.getName())
                : getString(R.string.map_player_icon_description));
    }

    private void bindPlayerAvatar(
            View avatarHost,
            com.example.rummypulse.data.Player player,
            @DrawableRes int initialsBackgroundRes) {
        if (avatarHost == null || player == null || isFinishing()) {
            return;
        }
        ImageView avatarImage = avatarHost.findViewById(R.id.player_avatar_image);
        TextView avatarInitial = avatarHost.findViewById(R.id.player_avatar_initial);
        if (avatarInitial == null) {
            return;
        }
        String displayName = resolveAvatarDisplayName(player);
        avatarInitial.setText(DisplayNameUtils.initials(displayName));
        avatarInitial.setBackgroundResource(initialsBackgroundRes);
        avatarInitial.setTextColor(ContextCompat.getColor(this, R.color.view_violet_light));
        avatarInitial.setAlpha(1f);
        ProfileAvatarBinder.bind(
                avatarHost,
                avatarImage,
                avatarInitial,
                player.getUserId(),
                displayName,
                indexCachedPhotoUrlsByUserId(),
                indexCachedProfileVersionsByUserId(),
                null);
    }

    private String resolveAvatarDisplayName(com.example.rummypulse.data.Player player) {
        if (player != null
                && !TextUtils.isEmpty(player.getUserId())
                && cachedDirectoryUsers != null) {
            for (AppUser user : cachedDirectoryUsers) {
                if (player.getUserId().equals(user.getUserId())) {
                    return userDisplayName(user);
                }
            }
        }
        return player == null || player.getName() == null ? "" : player.getName();
    }

    private Map<String, String> indexCachedPhotoUrlsByUserId() {
        Map<String, String> byUserId = new HashMap<>();
        if (cachedDirectoryUsers == null) {
            return byUserId;
        }
        for (AppUser user : cachedDirectoryUsers) {
            if (user == null || TextUtils.isEmpty(user.getUserId())) {
                continue;
            }
            String photoUrl = user.getPhotoUrl();
            if (!TextUtils.isEmpty(photoUrl)) {
                byUserId.put(user.getUserId(), photoUrl.trim());
            }
        }
        return byUserId;
    }

    private Map<String, Long> indexCachedProfileVersionsByUserId() {
        Map<String, Long> byUserId = new HashMap<>();
        if (cachedDirectoryUsers == null) {
            return byUserId;
        }
        for (AppUser user : cachedDirectoryUsers) {
            if (user == null || TextUtils.isEmpty(user.getUserId())) {
                continue;
            }
            byUserId.put(user.getUserId(), user.getProfileVersion());
        }
        return byUserId;
    }

    private void applyPlayerNameLock(EditText playerName) {
        if (playerName == null) {
            return;
        }
        playerName.setEnabled(false);
        playerName.setFocusable(false);
        playerName.setFocusableInTouchMode(false);
        playerName.setCursorVisible(false);
        playerName.setLongClickable(false);
        // A disabled EditText still swallows the touch because it stays clickable, which left the
        // player's name - the most obvious thing to press - doing nothing. Let the row have it.
        playerName.setClickable(false);
        playerName.setAlpha(1f);
    }

    private void showMapPlayerDialog(
            String playerId,
            com.example.rummypulse.data.Player player,
            com.example.rummypulse.data.GameData gameData,
            View mapButton,
            EditText playerNameView) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_map_player, null);
        AlertDialog dialog = new AlertDialog.Builder(this, R.style.DarkDialogTheme)
                .setView(dialogView)
                .create();
        TextView subtitle = dialogView.findViewById(R.id.text_map_player_subtitle);
        TextView currentMapping = dialogView.findViewById(R.id.text_current_mapping);
        EditText search = dialogView.findViewById(R.id.input_user_search);
        ListView list = dialogView.findViewById(R.id.list_users);
        ProgressBar progress = dialogView.findViewById(R.id.progress_users);
        TextView empty = dialogView.findViewById(R.id.text_users_empty);
        View refresh = dialogView.findViewById(R.id.btn_refresh_users);
        dialogView.findViewById(R.id.btn_remove_player_mapping).setOnClickListener(v -> {
            // Re-read the game rather than trusting the copy this dialog opened with: a score can
            // land while it is up, and removal has to act on what is true now.
            com.example.rummypulse.data.GameData latest = viewModel.getGameData().getValue();
            com.example.rummypulse.data.Player latestPlayer =
                    GameDataSchema.findPlayer(latest, playerId);
            if (latest == null || latestPlayer == null) {
                ModernToast.error(this, "Latest game data is unavailable. Please retry.");
                return;
            }
            dialog.dismiss();
            showDeletePlayerConfirmation(latestPlayer, latest);
        });
        Button unlink = dialogView.findViewById(R.id.btn_unlink_user);
        Button cancel = dialogView.findViewById(R.id.btn_cancel_mapping);

        subtitle.setText(getString(R.string.map_player_subtitle, player.getName()));
        refresh.setVisibility(View.VISIBLE);
        unlink.setVisibility(TextUtils.isEmpty(player.getUserId()) ? View.GONE : View.VISIBLE);
        cancel.setOnClickListener(v -> dialog.dismiss());
        unlink.setOnClickListener(v -> {
            String oldName = player.getName();
            String linkedUserId = player.getUserId();
            if (TextUtils.isEmpty(linkedUserId)) {
                dialog.dismiss();
                return;
            }
            dialog.dismiss();
            ModernToast.info(this, getString(
                    R.string.map_player_unlinking_background, oldName));
            enqueueGameOperation(
                    GameOperationType.UNMAP_USER,
                    playerId,
                    new GameOperationPayload(),
                    () -> ModernToast.success(
                            JoinGameActivity.this,
                            getString(R.string.map_player_unlinked, oldName)));
        });

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int maxWidth = Math.round(420 * dm.density);
            int width = Math.min(Math.round(dm.widthPixels * 0.92f), maxWidth);
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        progress.setVisibility(View.VISIBLE);
        list.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        AppUserRepository.UsersCallback directoryCallback = new AppUserRepository.UsersCallback() {
            @Override
            public void onSuccess(List<AppUser> users) {
                if (!dialog.isShowing()) return;
                applyCachedPlayerDirectory(users);
                refresh.setEnabled(true);
                if (dialog.isShowing()) {
                    bindUserDirectory(dialog, playerId, player, gameData,
                            mapButton, playerNameView,
                            search, list, progress, empty, currentMapping,
                            cachedDirectoryUsers, mappingDirectoryUsers(users));
                }
            }

            @Override
            public void onFailure(Exception exception) {
                if (dialog.isShowing()) {
                    progress.setVisibility(View.GONE);
                    refresh.setEnabled(true);
                    if (list.getAdapter() == null) {
                        empty.setVisibility(View.VISIBLE);
                        empty.setText(R.string.map_player_load_failed);
                    }
                }
            }
        };
        refresh.setOnClickListener(v -> {
            refresh.setEnabled(false);
            progress.setVisibility(View.VISIBLE);
            appUserRepository.refreshUsers(directoryCallback);
        });
        refresh.setEnabled(false);
        appUserRepository.getUsersCached(directoryCallback);
    }

    private void bindUserDirectory(
            AlertDialog dialog,
            String playerId,
            com.example.rummypulse.data.Player player,
            com.example.rummypulse.data.GameData gameData,
            View mapButton,
            EditText playerNameView,
            EditText search,
            ListView list,
            ProgressBar progress,
            TextView empty,
            TextView currentMapping,
            List<AppUser> allUsers,
            List<AppUser> mappingUsers) {
        List<AppUser> visibleUsers = new ArrayList<>(mappingUsers);
        ArrayAdapter<AppUser> adapter = new ArrayAdapter<AppUser>(
                this, R.layout.item_map_user, R.id.text_user_name, visibleUsers) {
            @Override
            public View getView(int position, View convertView, android.view.ViewGroup parent) {
                View row = super.getView(position, convertView, parent);
                AppUser user = getItem(position);
                TextView title = row.findViewById(R.id.text_user_name);
                TextView detail = row.findViewById(R.id.text_user_detail);
                ImageView avatarImage = row.findViewById(R.id.user_avatar_image);
                TextView avatarInitial = row.findViewById(R.id.user_avatar_initial);
                ImageView selectedIcon = row.findViewById(R.id.icon_user_selected);
                boolean isSelected = user != null
                        && !TextUtils.isEmpty(player.getUserId())
                        && player.getUserId().equals(user.getUserId());
                String displayName = userDisplayName(user);
                title.setText(displayName);
                detail.setText(userDetail(user, player.getUserId()));
                if (user != null) {
                    ProfileAvatarBinder.bindWithPhotoUrl(
                            row,
                            avatarImage,
                            avatarInitial,
                            displayName,
                            user.getPhotoUrl(),
                            user.getProfileVersion(),
                            null,
                            false,
                            null,
                            null);
                }
                selectedIcon.setVisibility(isSelected ? View.VISIBLE : View.GONE);
                row.setBackgroundResource(isSelected
                        ? R.drawable.user_mapping_selected_background
                        : R.drawable.user_mapping_row_background);
                return row;
            }
        };
        list.setAdapter(adapter);
        progress.setVisibility(View.GONE);
        updateUserListVisibility(list, empty, visibleUsers);
        int linkedUserIndex = findLinkedUserIndex(allUsers, player.getUserId());
        if (!TextUtils.isEmpty(player.getUserId())) {
            currentMapping.setVisibility(View.VISIBLE);
            if (linkedUserIndex >= 0) {
                AppUser linkedUser = allUsers.get(linkedUserIndex);
                currentMapping.setText(getString(R.string.map_player_current_mapping,
                        userDisplayName(linkedUser)));
                list.setItemChecked(linkedUserIndex, true);
                list.post(() -> list.setSelection(Math.max(0, linkedUserIndex - 1)));
            } else {
                currentMapping.setText(R.string.map_player_linked_user_unavailable);
            }
        } else {
            currentMapping.setVisibility(View.GONE);
        }

        android.text.TextWatcher previousWatcher = (android.text.TextWatcher) search.getTag(R.id.input_user_search);
        if (previousWatcher != null) search.removeTextChangedListener(previousWatcher);
        android.text.TextWatcher searchWatcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable editable) {
                String query = editable.toString().trim().toLowerCase(Locale.ROOT);
                visibleUsers.clear();
                for (AppUser user : mappingUsers) {
                    String haystack = userDisplayName(user).toLowerCase(Locale.ROOT);
                    if (query.isEmpty() || haystack.contains(query)) {
                        visibleUsers.add(user);
                    }
                }
                adapter.notifyDataSetChanged();
                updateUserListVisibility(list, empty, visibleUsers);
            }
        };
        search.addTextChangedListener(searchWatcher);
        search.setTag(R.id.input_user_search, searchWatcher);
        searchWatcher.afterTextChanged(search.getText());

        list.setOnItemClickListener((parent, row, position, id) -> {
            AppUser selected = visibleUsers.get(position);
            com.example.rummypulse.data.GameData projected =
                    viewModel.getGameData().getValue();
            com.example.rummypulse.data.Player existing =
                    findPlayerLinkedTo(projected, selected.getUserId(), player);
            if (existing != null) {
                ModernToast.warning(this, getString(R.string.map_player_duplicate_profile));
                return;
            }
            if (selected.getUserId().equals(player.getUserId())) {
                dialog.dismiss();
                return;
            }
            Runnable replace = () -> applySelectedPlayerMapping(
                    dialog, playerId, player, selected);
            if (!TextUtils.isEmpty(player.getUserId())) {
                new AlertDialog.Builder(this, R.style.DarkDialogTheme)
                        .setTitle(R.string.review_replace_mapping_title)
                        .setMessage(R.string.review_replace_mapping_message)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.review_change_mapping,
                                (confirmation, which) -> replace.run())
                        .show();
            } else {
                replace.run();
            }
        });
    }

    private void applySelectedPlayerMapping(
            AlertDialog dialog,
            String playerId,
            com.example.rummypulse.data.Player player,
            AppUser selected) {
        String gamePlayerName = player.getName();
        String profileName = userDisplayName(selected);
        cancelPendingGameSave();
        dialog.dismiss();
        ModernToast.info(this, getString(
                R.string.map_player_linking_background,
                gamePlayerName,
                profileName));
        enqueueGameOperation(
                GameOperationType.MAP_USER,
                playerId,
                GameOperationPayload.mapping(selected.getUserId(), profileName),
                () -> ModernToast.success(
                        JoinGameActivity.this,
                        getString(R.string.map_player_linked,
                                gamePlayerName, profileName)));
    }

    private int findLinkedUserIndex(List<AppUser> users, String linkedUserId) {
        if (users == null || TextUtils.isEmpty(linkedUserId)) {
            return -1;
        }
        for (int index = 0; index < users.size(); index++) {
            AppUser user = users.get(index);
            if (user != null && linkedUserId.equals(user.getUserId())) {
                return index;
            }
        }
        return -1;
    }

    private void updateUserListVisibility(
            ListView list, TextView empty, List<AppUser> users) {
        boolean hasUsers = users != null && !users.isEmpty();
        list.setVisibility(hasUsers ? View.VISIBLE : View.GONE);
        empty.setVisibility(hasUsers ? View.GONE : View.VISIBLE);
        if (!hasUsers) {
            empty.setText(R.string.map_player_no_users);
        }
    }

    private com.example.rummypulse.data.Player findPlayerLinkedTo(
            com.example.rummypulse.data.GameData gameData,
            String userId,
            com.example.rummypulse.data.Player excluded) {
        if (gameData == null || gameData.getPlayers() == null || TextUtils.isEmpty(userId)) {
            return null;
        }
        for (com.example.rummypulse.data.Player candidate : gameData.getPlayers()) {
            boolean samePlayer = excluded != null
                    && excluded.getPlayerId() != null
                    && excluded.getPlayerId().equals(candidate.getPlayerId());
            if (!samePlayer && userId.equals(candidate.getUserId())) {
                return candidate;
            }
        }
        return null;
    }

    private String userDisplayName(AppUser user) {
        if (user == null) {
            return getString(R.string.unknown_user);
        }
        if (!TextUtils.isEmpty(user.getDisplayName())) {
            return user.getDisplayName().trim();
        }
        return getString(R.string.unknown_user);
    }

    private String formatPlayerDisplayName(com.example.rummypulse.data.Player player) {
        if (player == null) {
            return "";
        }
        return DisplayNameUtils.playerLabel(
                player.getName(), player.getUserId(), indexCachedUserDisplayNames());
    }

    private Map<String, String> indexCachedUserDisplayNames() {
        Map<String, String> byUserId = new HashMap<>();
        if (cachedDirectoryUsers == null) {
            return byUserId;
        }
        for (AppUser user : cachedDirectoryUsers) {
            if (user == null || TextUtils.isEmpty(user.getUserId())) {
                continue;
            }
            String name = userDisplayName(user);
            if (!TextUtils.isEmpty(name)
                    && !name.equals(getString(R.string.unknown_user))) {
                byUserId.put(user.getUserId(), name);
            }
        }
        return byUserId;
    }

    private String playerAvatarInitials(com.example.rummypulse.data.Player player) {
        String sourceName = player == null ? "" : player.getName();
        if (player != null && !TextUtils.isEmpty(player.getUserId())
                && cachedDirectoryUsers != null) {
            for (AppUser user : cachedDirectoryUsers) {
                if (player.getUserId().equals(user.getUserId())) {
                    sourceName = userDisplayName(user);
                    break;
                }
            }
        }
        return initialsForName(sourceName);
    }

    private String initialsForName(String name) {
        return DisplayNameUtils.initials(name);
    }

    private void refreshPlayerAvatars() {
        com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
        if (gameData == null || gameData.getPlayers() == null) {
            return;
        }
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            View card = findPlayerCardById(player.getPlayerId());
            if (card == null) {
                continue;
            }
            View avatar = card.findViewById(R.id.btn_map_player);
            if (avatar != null) {
                bindMapPlayerButton(avatar, player);
            }
        }
    }

    private String userDetail(AppUser user, String linkedUserId) {
        if (user != null && user.getUserId() != null
                && user.getUserId().equals(linkedUserId)) {
            return getString(R.string.map_player_currently_linked);
        }
        return "";
    }

    private void bindPlayerTotalScore(TextView totalScoreView, com.example.rummypulse.data.Player player) {
        if (totalScoreView == null || player == null) {
            return;
        }
        styleTotalScoreTextView(totalScoreView, player.getTotalScore());
    }

    private java.util.Map<String, PlayerStanding> buildStandingsByPlayerId(
            com.example.rummypulse.data.GameData gameData) {
        java.util.Map<String, PlayerStanding> byPlayerId =
                new java.util.LinkedHashMap<>();
        if (gameData == null || gameData.getPlayers() == null) {
            return byPlayerId;
        }
        java.util.List<PlayerStanding> ranked = calculateStandings(gameData);
        ranked.sort((left, right) -> Integer.compare(left.totalScore, right.totalScore));
        for (int index = 0; index < ranked.size(); index++) {
            PlayerStanding standing = ranked.get(index);
            standing.rank = index + 1;
            if (standing.player != null && !TextUtils.isEmpty(standing.player.getPlayerId())) {
                byPlayerId.put(standing.player.getPlayerId(), standing);
            }
        }
        return byPlayerId;
    }

    private void bindMergedPlayerMetrics(
            View playerCard,
            com.example.rummypulse.data.Player player,
            com.example.rummypulse.data.GameData gameData,
            java.util.Map<String, PlayerStanding> standingsByPlayerId) {
        if (playerCard == null || player == null || gameData == null) {
            return;
        }
        bindPlayerCardDetail(playerCard, player, gameData);
        PlayerStanding standing = standingsByPlayerId.get(player.getPlayerId());
        TextView position = playerCard.findViewById(R.id.text_player_position);
        TextView total = playerCard.findViewById(R.id.text_player_total_score);
        TextView amount = playerCard.findViewById(R.id.text_final_game_points);
        if (standing == null) {
            position.setText("—");
            total.setText("—");
            applyStandingFinalGamePointsPlaceholder(amount);
            applyPlayerCardRoleStyle(playerCard, null, player);
            bindPlayerGapBar(playerCard, null, standingsByPlayerId);
            bindRankMovement(playerCard, null);
            return;
        }

        position.setText(String.valueOf(standing.rank));
        styleTotalScoreTextView(total, standing.totalScore);
        applyStandingFinalGamePointsDisplay(amount, standing, gameData);
        applyPlayerCardRoleStyle(playerCard, standing, player);
        bindPlayerGapBar(playerCard, standing, standingsByPlayerId);

        String playerKey = player.getPlayerId();
        Integer previousRank = previousRanks.put(playerKey, standing.rank);
        if (previousRank != null && previousRank != standing.rank) {
            rankMovementByPlayerId.put(
                    playerKey, standing.rank < previousRank ? 1 : -1);
            int animation = standing.rank < previousRank
                    ? R.anim.rank_up_animation
                    : R.anim.rank_down_animation;
            playerCard.startAnimation(
                    android.view.animation.AnimationUtils.loadAnimation(this, animation));
        }
        bindRankMovement(playerCard, rankMovementByPlayerId.get(playerKey));
    }

    /**
     * Marks the direction of this player's most recent rank change. The card animation that already
     * fires on a change is gone in a moment; this keeps the same signal on screen until the rank
     * moves again, so a player who steps away still sees which way they went. It reads no data of
     * its own - the movement is taken from the rank comparison the animation already makes.
     *
     * @param movement 1 for a climb, -1 for a drop, null when the rank has not moved yet
     */
    private void bindRankMovement(View playerCard, Integer movement) {
        TextView caret = playerCard.findViewById(R.id.player_rank_movement);
        if (caret == null) {
            return;
        }
        if (movement == null || movement == 0) {
            caret.setText("");
            return;
        }
        boolean climbed = movement > 0;
        caret.setText(climbed ? "▲" : "▼");
        caret.setTextColor(ContextCompat.getColor(
                this, climbed ? R.color.view_mint : R.color.view_coral));
    }

    /**
     * Sizes the bar under the player name against the highest total in the game, so the distance
     * between players is legible without comparing the numbers one by one. Lower is better in
     * rummy, so the leader draws the shortest bar. Every total comes from the standings already
     * built for this bind - the bar costs no read.
     */
    private void bindPlayerGapBar(
            View playerCard,
            PlayerStanding standing,
            java.util.Map<String, PlayerStanding> standingsByPlayerId) {
        View track = playerCard.findViewById(R.id.player_gap_track);
        View fill = playerCard.findViewById(R.id.player_gap_fill);
        View remainder = playerCard.findViewById(R.id.player_gap_remainder);
        if (track == null || fill == null || remainder == null) {
            return;
        }
        if (standing == null) {
            track.setVisibility(View.INVISIBLE);
            return;
        }
        int worstTotal = 0;
        for (PlayerStanding other : standingsByPlayerId.values()) {
            worstTotal = Math.max(worstTotal, other.totalScore);
        }
        track.setVisibility(View.VISIBLE);
        // Before anyone has scored every total is zero; a full-width bar for all would read as a
        // result nobody has earned yet, so the track stays empty until there is a spread to show.
        float fraction = worstTotal <= 0
                ? 0f
                : Math.min(1f, (float) standing.totalScore / worstTotal);
        setHorizontalWeight(fill, fraction);
        setHorizontalWeight(remainder, 1f - fraction);
        fill.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(this, totalScoreColor(standing.totalScore))));
    }

    private void setHorizontalWeight(View view, float weight) {
        LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) view.getLayoutParams();
        if (params.weight != weight) {
            params.weight = weight;
            view.setLayoutParams(params);
        }
    }

    private void applyPlayerCardRoleStyle(
            View playerCard,
            PlayerStanding standing,
            com.example.rummypulse.data.Player player) {
        if (playerCard == null) {
            return;
        }
        View stripe = playerCard.findViewById(R.id.player_role_stripe);
        View avatarHost = playerCard.findViewById(R.id.btn_map_player);
        int initialsBackground = R.drawable.bg_view_avatar;
        if (standing == null) {
            if (stripe != null) {
                stripe.setVisibility(View.GONE);
            }
            if (avatarHost != null && player != null) {
                bindPlayerAvatar(avatarHost, player, initialsBackground);
            }
            return;
        }
        if (standing.finalGamePoints > 0) {
            if (stripe != null) {
                stripe.setVisibility(View.VISIBLE);
                stripe.setBackgroundColor(ContextCompat.getColor(this, R.color.view_mint));
            }
            initialsBackground = R.drawable.bg_view_avatar_receive;
        } else if (standing.finalGamePoints < 0) {
            if (stripe != null) {
                stripe.setVisibility(View.VISIBLE);
                stripe.setBackgroundColor(ContextCompat.getColor(this, R.color.view_coral));
            }
            initialsBackground = R.drawable.bg_view_avatar_pay;
        } else {
            if (stripe != null) {
                stripe.setVisibility(View.VISIBLE);
                stripe.setBackgroundColor(
                        ContextCompat.getColor(this, R.color.view_text_secondary));
            }
        }
        com.example.rummypulse.data.Player avatarPlayer =
                standing.player != null ? standing.player : player;
        if (avatarHost != null && avatarPlayer != null) {
            bindPlayerAvatar(avatarHost, avatarPlayer, initialsBackground);
        }
    }

    private void styleTotalScoreTextView(TextView totalScoreView, int total) {
        totalScoreView.setText(String.valueOf(total));
        totalScoreView.setTypeface(null, android.graphics.Typeface.BOLD);
        totalScoreView.setTextColor(ContextCompat.getColor(this, totalScoreColor(total)));
    }

    /** Single source for the total-score bands, so the figure and its gap bar never disagree. */
    private int totalScoreColor(int total) {
        if (total < 40) {
            return R.color.view_mint;
        }
        return total <= 120 ? R.color.view_gold : R.color.view_coral;
    }

    private void refreshPlayerTotalScoreOnCard(int playerIndex, com.example.rummypulse.data.GameData gameData) {
        if (gameData == null || gameData.getPlayers() == null
                || playerIndex < 0 || playerIndex >= gameData.getPlayers().size()) {
            return;
        }
        com.example.rummypulse.data.Player player = gameData.getPlayers().get(playerIndex);
        View playerCard = findPlayerCardById(player.getPlayerId());
        if (playerCard == null || !REAL_PLAYER_CARD_TAG.equals(playerCard.getTag())) {
            generatePlayerCards(gameData);
            return;
        }
        bindMergedPlayerMetrics(
                playerCard, player, gameData, buildStandingsByPlayerId(gameData));
    }

    private void refreshAllPlayerTotalScores(com.example.rummypulse.data.GameData gameData) {
        if (gameData == null || gameData.getPlayers() == null) {
            return;
        }
        java.util.Map<String, PlayerStanding> standingsByPlayerId =
                buildStandingsByPlayerId(gameData);
        if (shouldRegeneratePlayerCards(gameData)) {
            generatePlayerCards(gameData);
            return;
        }
        for (int index = 0; index < gameData.getPlayers().size(); index++) {
            com.example.rummypulse.data.Player player = gameData.getPlayers().get(index);
            View card = findPlayerCardById(player.getPlayerId());
            if (card == null) {
                generatePlayerCards(gameData);
                return;
            }
            bindMergedPlayerMetrics(card, player, gameData, standingsByPlayerId);
        }
    }

    /** Opens round picker, then walks all players for the selected past round. */
    private void startPastRoundCorrectionFlow() {
        Boolean editAccess = viewModel.getEditAccessGranted().getValue();
        if (editAccess == null || !editAccess) {
            return;
        }
        com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
        if (!hasCompletePlayerMappings(gameData)) {
            return;
        }
        int maxPast = getMaxCorrectablePastRound(gameData);
        if (maxPast < 1) {
            ModernToast.info(this, getString(R.string.correct_past_round_none));
            return;
        }
        showPastRoundPickerDialog(gameData, maxPast);
    }

    private void showPastRoundPickerDialog(com.example.rummypulse.data.GameData gameData, int maxPastRound) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_pick_past_round, null, false);
        GridLayout grid = dialogView.findViewById(R.id.grid_round_chips);
        MaterialButton btnCancel = dialogView.findViewById(R.id.btn_pick_round_cancel);
        MaterialButton btnContinue = dialogView.findViewById(R.id.btn_pick_round_continue);

        final int[] selectedRound = {0};
        final MaterialButton[] selectedButton = {null};

        final int columnCount = Math.max(1, Math.min(4, maxPastRound));
        grid.setColumnCount(columnCount);
        btnContinue.setEnabled(false);
        float density = getResources().getDisplayMetrics().density;
        int chipMargin = Math.round(5 * density);
        int chipHeight = Math.round(52 * density);

        for (int round = 1; round <= maxPastRound; round++) {
            MaterialButton chip = new MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle);
            chip.setText(getString(R.string.dialog_pick_round_chip, round));
            chip.setTag(round);
            chip.setAllCaps(false);
            chip.setCheckable(true);
            chip.setSingleLine(true);
            chip.setTextSize(15);
            chip.setMinWidth(0);
            chip.setMinimumWidth(0);
            chip.setMinHeight(chipHeight);
            chip.setMinimumHeight(chipHeight);
            chip.setInsetTop(0);
            chip.setInsetBottom(0);
            chip.setPadding(0, 0, 0, 0);
            chip.setGravity(android.view.Gravity.CENTER);
            int[][] chipStates = new int[][]{
                    new int[]{android.R.attr.state_checked},
                    new int[]{}
            };
            chip.setBackgroundTintList(new android.content.res.ColorStateList(
                    chipStates,
                    new int[]{
                            ContextCompat.getColor(this, R.color.view_violet),
                            ContextCompat.getColor(this, R.color.view_surface)
                    }));
            chip.setTextColor(new android.content.res.ColorStateList(
                    chipStates,
                    new int[]{
                            ContextCompat.getColor(this, R.color.view_text_primary),
                            ContextCompat.getColor(this, R.color.view_violet_light)
                    }));
            chip.setStrokeColor(android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.view_violet_light)));
            chip.setStrokeWidth(Math.round(1 * density));
            chip.setCornerRadius(Math.round(12 * density));

            GridLayout.LayoutParams params = new GridLayout.LayoutParams();
            params.width = 0;
            params.height = chipHeight;
            params.columnSpec = GridLayout.spec(
                    (round - 1) % columnCount, 1f);
            params.rowSpec = GridLayout.spec((round - 1) / columnCount);
            params.setMargins(chipMargin, chipMargin, chipMargin, chipMargin);
            chip.setLayoutParams(params);

            final int roundNum = round;
            chip.setOnClickListener(v -> {
                if (selectedButton[0] != null) {
                    selectedButton[0].setChecked(false);
                }
                selectedButton[0] = chip;
                chip.setChecked(true);
                selectedRound[0] = roundNum;
                btnContinue.setEnabled(true);
            });

            grid.addView(chip);
        }

        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.DarkDialogTheme);
        builder.setView(dialogView);
        builder.setCancelable(true);
        AlertDialog dialog = builder.create();

        btnCancel.setOnClickListener(v -> dialog.dismiss());
        btnContinue.setOnClickListener(v -> {
            if (selectedRound[0] <= 0) {
                ModernToast.info(this, getString(R.string.dialog_pick_past_round_subtitle));
                return;
            }
            dialog.dismiss();
            com.example.rummypulse.data.GameData live = viewModel.getGameData().getValue();
            if (live == null || live.getPlayers() == null || live.getPlayers().isEmpty()) {
                return;
            }
            showCorrectionPlayerPicker(live, selectedRound[0]);
        });

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int maxWidth = Math.round(420 * dm.density);
            int width = Math.min(Math.round(dm.widthPixels * 0.92f), maxWidth);
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }

    private void showCorrectionPlayerPicker(
            com.example.rummypulse.data.GameData gameData, int round1Based) {
        View dialogView = LayoutInflater.from(this).inflate(
                R.layout.dialog_correct_player_picker, null, false);
        TextView roundBadge =
                dialogView.findViewById(R.id.text_correct_player_round_badge);
        LinearLayout playerRows =
                dialogView.findViewById(R.id.container_correct_player_rows);
        MaterialButton cancel =
                dialogView.findViewById(R.id.btn_correct_player_cancel);
        roundBadge.setText(getString(
                R.string.dialog_correct_player_round_badge, round1Based));

        AlertDialog dialog = new AlertDialog.Builder(this, R.style.DarkDialogTheme)
                .setView(dialogView)
                .setCancelable(true)
                .create();

        for (int i = 0; i < gameData.getPlayers().size(); i++) {
            final int playerIndex = i;
            com.example.rummypulse.data.Player player =
                    gameData.getPlayers().get(i);
            View row = LayoutInflater.from(this).inflate(
                    R.layout.item_correct_player, playerRows, false);
            View avatar = row.findViewById(R.id.text_correct_player_avatar);
            TextView name = row.findViewById(R.id.text_correct_player_name);
            TextView score = row.findViewById(R.id.text_correct_player_score);

            String playerName = TextUtils.isEmpty(player.getName())
                    ? getString(R.string.dialog_enter_round_score_section_player)
                    : formatPlayerDisplayName(player);
            bindPlayerAvatar(avatar, player, R.drawable.bg_view_avatar);
            name.setText(playerName);
            int currentScore = 0;
            if (player.getScores() != null
                    && player.getScores().size() >= round1Based
                    && player.getScores().get(round1Based - 1) != null
                    && player.getScores().get(round1Based - 1) >= 0) {
                currentScore = player.getScores().get(round1Based - 1);
            }
            score.setText(getResources().getQuantityString(
                    R.plurals.dialog_correct_player_current_score,
                    currentScore,
                    currentScore));
            row.setOnClickListener(v -> {
                dialog.dismiss();
                activeRoundScoreDraft =
                        RoundScoreDraft.start(gameData, round1Based, true);
                persistLocalRoundDraft(gameData);
                showSequentialScoreDialogForPlayer(
                        gameData, round1Based, playerIndex, true);
            });
            playerRows.addView(row);
        }

        cancel.setOnClickListener(v -> dialog.dismiss());
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int maxWidth = Math.round(420 * dm.density);
            int width = Math.min(Math.round(dm.widthPixels * 0.92f), maxWidth);
            int desiredHeight = Math.round(
                    (225 + Math.min(gameData.getPlayers().size(), 6) * 77) * dm.density);
            int height = Math.min(desiredHeight, Math.round(dm.heightPixels * 0.84f));
            window.setLayout(width, height);
        }
    }

    // Drag and drop variables
    private View draggedView = null;
    private int draggedIndex = -1;
    private String draggedPlayerId;
    private float dragStartY = 0;
    private View placeholderView = null;
    private boolean isDragging = false;

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private void setupDragAndDrop(View playerCardView, String stablePlayerId) {
        ImageView dragHandle = playerCardView.findViewById(R.id.drag_handle);
        
        // Set up touch listener on drag handle
        dragHandle.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent event) {
                return handleDragTouch(playerCardView, stablePlayerId, event);
            }
        });
    }
    
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private boolean handleDragTouch(
            View playerCardView,
            String stablePlayerId,
            android.view.MotionEvent event) {
        switch (event.getAction()) {
            case android.view.MotionEvent.ACTION_DOWN:
                if (isDragging || findPlayerCardById(stablePlayerId) != playerCardView) {
                    return false;
                }
                finishActivePlayerNameEdit();
                // Request parent to not intercept touch events
                if (playerCardView.getParent() != null) {
                    playerCardView.getParent().requestDisallowInterceptTouchEvent(true);
                }
                
                // Start drag
                draggedView = playerCardView;
                draggedIndex = binding.playersContainer.indexOfChild(playerCardView);
                draggedPlayerId = stablePlayerId;
                dragStartY = event.getRawY();
                isDragging = true;
                
                // Create placeholder view at the same position
                createPlaceholderView();
                
                // Make the dragged view semi-transparent and elevated for visual feedback
                playerCardView.setAlpha(0.6f);
                playerCardView.setElevation(12f);
                
                // Set up touch listener on the entire card to continue dragging if finger moves off handle
                playerCardView.setOnTouchListener(new View.OnTouchListener() {
                    @Override
                    public boolean onTouch(View v, android.view.MotionEvent e) {
                        // Only handle if we're already dragging this card
                        if (isDragging && draggedView == playerCardView) {
                            return handleDragTouch(playerCardView, stablePlayerId, e);
                        }
                        return false;
                    }
                });
                
                return true;
                
            case android.view.MotionEvent.ACTION_MOVE:
                if (isDragging && draggedView == playerCardView) {
                    // Continue to request parent to not intercept
                    if (playerCardView.getParent() != null) {
                        playerCardView.getParent().requestDisallowInterceptTouchEvent(true);
                    }
                    
                    // Update placeholder position based on touch Y
                    float currentY = event.getRawY();
                    updatePlaceholderPosition(currentY);
                }
                return true;
                
            case android.view.MotionEvent.ACTION_UP:
                // Allow parent to intercept touch events again
                if (playerCardView.getParent() != null) {
                    playerCardView.getParent().requestDisallowInterceptTouchEvent(false);
                }
                
                // Remove touch listener from card to restore normal interactions
                playerCardView.setOnTouchListener(null);
                
                if (isDragging && draggedView == playerCardView) {
                    completeDrag();
                }
                return true;

            case android.view.MotionEvent.ACTION_CANCEL:
                if (playerCardView.getParent() != null) {
                    playerCardView.getParent().requestDisallowInterceptTouchEvent(false);
                }
                playerCardView.setOnTouchListener(null);
                if (isDragging && draggedView == playerCardView) {
                    cancelDrag();
                }
                return true;
        }
        return false;
    }

    private void createPlaceholderView() {
        if (placeholderView != null) {
            binding.playersContainer.removeView(placeholderView);
        }
        
        // Create a placeholder view with same dimensions as player card
        placeholderView = new View(this);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            draggedView.getHeight()
        );
        params.setMargins(0, 0, 0, 12); // Match the marginBottom from player card
        placeholderView.setLayoutParams(params);
        placeholderView.setBackgroundColor(0x33FFFFFF); // Semi-transparent white
        placeholderView.setMinimumHeight(draggedView.getHeight());
        
        // Insert placeholder at dragged position
        int insertIndex = binding.playersContainer.indexOfChild(draggedView);
        if (insertIndex >= 0) {
            binding.playersContainer.addView(placeholderView, insertIndex);
        } else {
            binding.playersContainer.addView(placeholderView);
        }
    }

    private void updatePlaceholderPosition(float touchY) {
        if (placeholderView == null || draggedView == null) return;
        
        // Get container location on screen
        int[] containerLocation = new int[2];
        binding.playersContainer.getLocationOnScreen(containerLocation);
        float containerTop = containerLocation[1];
        float relativeY = touchY - containerTop;
        
        int childCount = binding.playersContainer.getChildCount();
        int targetIndex = draggedIndex; // Default to original position
        
        // Find which child the touch is over (excluding placeholder and dragged view)
        for (int i = 0; i < childCount; i++) {
            View child = binding.playersContainer.getChildAt(i);
            if (child == placeholderView || child == draggedView) continue;
            
            // Get child location relative to container
            float childTop = child.getY();
            float childBottom = childTop + child.getHeight();
            float childCenter = childTop + child.getHeight() / 2;
            
            // Check if touch is within this child's bounds
            if (relativeY >= childTop && relativeY <= childBottom) {
                // Determine target index based on whether touch is above or below center
                if (relativeY < childCenter) {
                    targetIndex = i;
                } else {
                    targetIndex = i + 1;
                }
                break;
            } else if (relativeY < childTop) {
                // Touch is above this child, insert before it
                targetIndex = i;
                break;
            }
        }
        
        // If touch is below all children, insert at end
        if (relativeY > binding.playersContainer.getHeight()) {
            targetIndex = childCount;
        }
        
        // Adjust target index to account for placeholder and dragged view
        int currentPlaceholderIndex = binding.playersContainer.indexOfChild(placeholderView);
        if (currentPlaceholderIndex >= 0) {
            // Adjust target based on placeholder position
            if (targetIndex > currentPlaceholderIndex && targetIndex > draggedIndex) {
                targetIndex--;
            } else if (targetIndex < currentPlaceholderIndex && targetIndex < draggedIndex) {
                // No adjustment needed
            }
        }
        
        // Ensure target index is valid
        targetIndex = Math.max(0, Math.min(targetIndex, childCount - 1));
        
        // Move placeholder if position changed
        int currentIndex = binding.playersContainer.indexOfChild(placeholderView);
        if (currentIndex != targetIndex && targetIndex >= 0) {
            binding.playersContainer.removeView(placeholderView);
            binding.playersContainer.addView(placeholderView, targetIndex);
        }
    }

    private void completeDrag() {
        com.example.rummypulse.data.GameData latestGameData =
                viewModel.getGameData().getValue();
        java.util.List<String> order = buildPlayerOrderFromDragLayout(latestGameData);
        clearDragVisuals();
        if (latestGameData == null || order == null) {
            finishDragAndRender();
            return;
        }
        GameDataSchema.normalize(latestGameData);
        if (order.equals(latestGameData.getPlayerOrder())) {
            finishDragAndRender();
            return;
        }
        enqueueGameOperation(
                GameOperationType.SET_PLAYER_ORDER,
                null,
                GameOperationPayload.order(order),
                this::finishDragAndRender,
                this::finishDragAndRender);
    }

    private java.util.List<String> buildPlayerOrderFromDragLayout(
            com.example.rummypulse.data.GameData latestGameData) {
        if (latestGameData == null || latestGameData.getPlayers() == null
                || draggedPlayerId == null || placeholderView == null) {
            return null;
        }
        java.util.List<String> order = new java.util.ArrayList<>();
        for (int index = 0; index < binding.playersContainer.getChildCount(); index++) {
            View child = binding.playersContainer.getChildAt(index);
            if (child == placeholderView) {
                order.add(draggedPlayerId);
                continue;
            }
            if (child == draggedView || !REAL_PLAYER_CARD_TAG.equals(child.getTag())) {
                continue;
            }
            Object playerId = child.getTag(R.id.text_player_id);
            if (playerId instanceof String) {
                order.add((String) playerId);
            }
        }
        java.util.Set<String> expected = new java.util.HashSet<>();
        for (com.example.rummypulse.data.Player player : latestGameData.getPlayers()) {
            expected.add(player.getPlayerId());
        }
        if (order.size() != expected.size()
                || !expected.equals(new java.util.HashSet<>(order))) {
            return null;
        }
        return order;
    }

    private void finishActivePlayerNameEdit() {
        for (int index = 0; index < binding.playersContainer.getChildCount(); index++) {
            View card = binding.playersContainer.getChildAt(index);
            if (!REAL_PLAYER_CARD_TAG.equals(card.getTag())) {
                continue;
            }
            EditText playerName = card.findViewById(R.id.text_player_name);
            if (playerName != null && playerName.hasFocus()) {
                playerName.clearFocus();
                return;
            }
        }
    }

    private void cancelDrag() {
        clearDragVisuals();
        finishDragAndRender();
    }

    private void clearDragVisuals() {
        if (placeholderView != null && placeholderView.getParent() == binding.playersContainer) {
            binding.playersContainer.removeView(placeholderView);
        }
        placeholderView = null;
        if (draggedView != null) {
            draggedView.setAlpha(1.0f);
            draggedView.setElevation(2f);
        }
    }

    private void finishDragAndRender() {
        draggedView = null;
        draggedIndex = -1;
        draggedPlayerId = null;
        dragStartY = 0;
        isDragging = false;
        com.example.rummypulse.data.GameData latestGameData =
                viewModel.getGameData().getValue();
        if (latestGameData != null) {
            renderPlayerCardsFromState(latestGameData);
        }
    }

    /**
     * First round (1..10) where not every player has a valid score; {@code 0} if every round is complete.
     */
    private int getActiveIncompleteRound1BasedOrZero(com.example.rummypulse.data.GameData gameData) {
        for (int round = 1; round <= 10; round++) {
            if (!isRoundComplete(round, gameData)) {
                return round;
            }
        }
        return 0;
    }

    private boolean isPlayerRoundCompleteForRound(com.example.rummypulse.data.Player player, int round1Based) {
        if (player == null || player.getScores() == null || player.getScores().size() < round1Based) {
            return false;
        }
        Integer existing = player.getScores().get(round1Based - 1);
        return existing != null && existing >= 0;
    }

    private void persistLocalRoundDraft(com.example.rummypulse.data.GameData gameData) {
        if (currentGameId == null || activeRoundScoreDraft == null
                || gameData == null || gameData.getPlayers() == null) {
            return;
        }
        String stored = viewModel.getActiveEditGeneration()
                + ";"
                + playerListFingerprint(gameData)
                + ";"
                + activeRoundScoreDraft.serialize();
        getSharedPreferences(ROUND_DRAFT_PREFERENCES, MODE_PRIVATE)
                .edit()
                .putString(roundDraftPreferenceKey(), stored)
                .apply();
        cachedRoomDraft = stored;
        operationRepository.saveRoundDraft(
                currentGameId, viewModel.getActiveEditGeneration(), stored);
    }

    private void restoreLocalRoundDraft(com.example.rummypulse.data.GameData gameData) {
        if (activeRoundScoreDraft != null || currentGameId == null
                || gameData == null || gameData.getPlayers() == null) {
            return;
        }
        String stored = getSharedPreferences(ROUND_DRAFT_PREFERENCES, MODE_PRIVATE)
                .getString(roundDraftPreferenceKey(), null);
        if (stored == null) {
            stored = cachedRoomDraft;
        }
        if (stored == null) {
            return;
        }
        try {
            String[] parts = stored.split(";", 3);
            if (parts.length != 3
                    || Long.parseLong(parts[0]) != viewModel.getActiveEditGeneration()
                    || !parts[1].equals(playerListFingerprint(gameData))) {
                clearLocalRoundDraft();
                return;
            }
            RoundScoreDraft restored = RoundScoreDraft.deserialize(parts[2]);
            if (restored.getPlayerCount() != gameData.getPlayers().size()) {
                clearLocalRoundDraft();
                return;
            }
            activeRoundScoreDraft = restored;
        } catch (RuntimeException invalidDraft) {
            clearLocalRoundDraft();
        }
    }

    private void clearLocalRoundDraft() {
        if (currentGameId == null) {
            return;
        }
        getSharedPreferences(ROUND_DRAFT_PREFERENCES, MODE_PRIVATE)
                .edit()
                .remove(roundDraftPreferenceKey())
                .apply();
        cachedRoomDraft = null;
        operationRepository.deleteRoundDraft(
                currentGameId, viewModel.getActiveEditGeneration());
    }

    private String roundDraftPreferenceKey() {
        return "game_" + currentGameId;
    }

    private static String playerListFingerprint(
            com.example.rummypulse.data.GameData gameData) {
        StringBuilder identity = new StringBuilder();
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            identity.append(player.getPlayerId() != null ? player.getPlayerId() : "")
                    .append('|')
                    .append(';');
        }
        return Integer.toHexString(identity.toString().hashCode());
    }

    private void loadRoomRoundDraftOnce() {
        if (roomDraftLoaded || currentGameId == null || operationRepository == null) {
            return;
        }
        roomDraftLoaded = true;
        operationRepository.loadRoundDraft(
                currentGameId,
                viewModel.getActiveEditGeneration(),
                serializedDraft -> {
                    cachedRoomDraft = serializedDraft;
                    if (serializedDraft != null
                            && getSharedPreferences(
                                    ROUND_DRAFT_PREFERENCES, MODE_PRIVATE)
                                    .getString(roundDraftPreferenceKey(), null) == null) {
                        getSharedPreferences(ROUND_DRAFT_PREFERENCES, MODE_PRIVATE)
                                .edit()
                                .putString(roundDraftPreferenceKey(), serializedDraft)
                                .apply();
                    }
                });
    }

    private void startSequentialRoundScoreEntryFlow() {
        Boolean editAccess = viewModel.getEditAccessGranted().getValue();
        if (editAccess == null || !editAccess) {
            return;
        }
        com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
        if (gameData == null || gameData.getPlayers() == null || gameData.getPlayers().isEmpty()) {
            ModernToast.info(this, getString(R.string.enter_round_scores_all_done));
            return;
        }
        if (!hasCompletePlayerMappings(gameData)) {
            ModernToast.warning(this, getString(R.string.player_mapping_required_for_scoring));
            return;
        }
        if (isGameCompleted(gameData)) {
            ModernToast.info(this, getString(R.string.enter_round_scores_game_over));
            return;
        }
        GameIntegrityResult integrity = GameIntegrityValidator.validate(gameData);
        if (integrity.hasLaterRoundConflict()) {
            // Sequential entry cannot reach the hole while later rounds hold data, so send
            // the editor into correction mode for that round rather than dead-ending.
            showCorrectionPlayerPicker(gameData, integrity.getFirstMissingRound());
            return;
        }
        int round1 = getActiveIncompleteRound1BasedOrZero(gameData);
        if (round1 == 0) {
            ModernToast.info(this, getString(R.string.enter_round_scores_all_done));
            return;
        }
        restoreLocalRoundDraft(gameData);
        boolean canResumeDraft = activeRoundScoreDraft != null
                && !activeRoundScoreDraft.isCorrectionMode()
                && activeRoundScoreDraft.getRound1Based() == round1;
        if (canResumeDraft) {
            activeRoundScoreDraft = activeRoundScoreDraft.reconcile(gameData);
            persistLocalRoundDraft(gameData);
        } else {
            activeRoundScoreDraft = RoundScoreDraft.start(gameData, round1, false);
            persistLocalRoundDraft(gameData);
        }
        int firstPlayer = activeRoundScoreDraft.findNextUnreviewed(0);
        if (firstPlayer < 0 && activeRoundScoreDraft.isComplete()) {
            // A completed draft can remain after a network failure while the activity
            // was backgrounded. Reopen its final player so the editor can retry.
            firstPlayer = activeRoundScoreDraft.getPlayerCount() - 1;
        }
        if (firstPlayer < 0) {
            activeRoundScoreDraft = null;
            ModernToast.info(this, getString(R.string.enter_round_scores_all_done));
            return;
        }
        showSequentialScoreDialogForPlayer(gameData, round1, firstPlayer,
                activeRoundScoreDraft.isCorrectionMode());
    }

    private void showSequentialScoreDialogForPlayer(com.example.rummypulse.data.GameData gameData, int round1Based, int playerIndex) {
        showSequentialScoreDialogForPlayer(gameData, round1Based, playerIndex, false);
    }

    private boolean hasCompletePlayerMappings(
            com.example.rummypulse.data.GameData gameData) {
        if (gameData == null || gameData.getPlayers() == null
                || gameData.getPlayers().size() < 2) {
            return false;
        }
        java.util.Set<String> mappedUsers = new java.util.HashSet<>();
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            if (player == null || TextUtils.isEmpty(player.getUserId())
                    || !mappedUsers.add(player.getUserId())) {
                return false;
            }
        }
        return true;
    }

    private void showSequentialScoreDialogForPlayer(com.example.rummypulse.data.GameData gameData, int round1Based, int playerIndex, boolean correctionMode) {
        com.example.rummypulse.data.GameData liveData = viewModel.getGameData().getValue();
        if (liveData == null || liveData.getPlayers() == null
                || liveData.getPlayers().isEmpty()) {
            return;
        }
        gameData = liveData;
        if (activeRoundScoreDraft == null
                || activeRoundScoreDraft.getRound1Based() != round1Based
                || activeRoundScoreDraft.isCorrectionMode() != correctionMode) {
            activeRoundScoreDraft =
                    RoundScoreDraft.start(gameData, round1Based, correctionMode);
            persistLocalRoundDraft(gameData);
        } else {
            activeRoundScoreDraft = activeRoundScoreDraft.reconcile(gameData);
            persistLocalRoundDraft(gameData);
        }
        if (!correctionMode
                && (playerIndex < 0 || playerIndex >= gameData.getPlayers().size())) {
            int reconciledPlayer = activeRoundScoreDraft.findNextUnreviewed(0);
            playerIndex = reconciledPlayer >= 0
                    ? reconciledPlayer
                    : activeRoundScoreDraft.getPlayerCount() - 1;
        } else if (correctionMode
                && (playerIndex < 0 || playerIndex >= gameData.getPlayers().size())) {
            return;
        }
        com.example.rummypulse.data.Player player = gameData.getPlayers().get(playerIndex);
        final String displayedPlayerId = player.getPlayerId();

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_enter_round_score, null, false);
        View roundBanner = dialogView.findViewById(R.id.layout_dialog_round_banner);
        TextView titleView = dialogView.findViewById(R.id.text_dialog_round_title);
        TextView roundNumberView = dialogView.findViewById(R.id.text_dialog_round_number);
        TextView subtitleView = dialogView.findViewById(R.id.text_dialog_round_subtitle);
        View avatarView = dialogView.findViewById(R.id.text_dialog_player_avatar);
        TextView nameView = dialogView.findViewById(R.id.text_dialog_player_name);
        TextView progressView = dialogView.findViewById(R.id.text_dialog_progress);
        ProgressBar progressBar = dialogView.findViewById(R.id.progress_bar_dialog);
        TextInputLayout layoutScore = dialogView.findViewById(R.id.layout_dialog_score);
        EditText scoreEdit = dialogView.findViewById(R.id.edit_dialog_score);
        MaterialButton btnCancel = dialogView.findViewById(R.id.btn_dialog_cancel);
        MaterialButton btnBack = dialogView.findViewById(R.id.btn_dialog_back);
        MaterialButton btnConfirm = dialogView.findViewById(R.id.btn_dialog_confirm);

        titleView.setText(correctionMode
                ? R.string.dialog_correct_round_score_round_label
                : R.string.dialog_enter_round_score_round_label);
        roundNumberView.setText(String.valueOf(round1Based));
        roundBanner.setContentDescription(getString(correctionMode
                ? R.string.dialog_correct_round_score_title
                : R.string.dialog_enter_round_score_title, round1Based));
        subtitleView.setText(getString(correctionMode
                ? R.string.dialog_correct_round_score_subtitle
                : R.string.dialog_enter_round_score_subtitle));
        bindMapPlayerButton(avatarView, player);
        nameView.setText(formatPlayerDisplayName(player));
        int numPlayers = gameData.getPlayers().size();
        progressView.setText(getString(R.string.dialog_enter_round_score_player_progress, playerIndex + 1, numPlayers));
        progressBar.setMax(numPlayers);
        progressBar.setProgress(playerIndex + 1);
        boolean hasMore = !correctionMode && playerIndex + 1 < numPlayers;
        btnBack.setVisibility(!correctionMode && playerIndex > 0
                ? View.VISIBLE : View.GONE);
        btnConfirm.setText(getString(correctionMode
                ? R.string.dialog_correct_round_score_save
                : (hasMore
                        ? R.string.dialog_enter_round_score_next
                        : R.string.dialog_enter_round_score_done)));

        int draftScore = activeRoundScoreDraft.getScore(playerIndex);
        if (draftScore >= 0 && draftScore <= MAX_ROUND_SCORE) {
            scoreEdit.setText(String.valueOf(draftScore));
        } else {
            scoreEdit.setText("");
        }
        layoutScore.setError(null);

        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.DarkDialogTheme);
        builder.setView(dialogView);
        builder.setCancelable(true);

        AlertDialog dialog = builder.create();
        activeSequentialScoreDialog = dialog;
        final RoundScoreDraft draftForDialog = activeRoundScoreDraft;
        final boolean[] saveInProgress = {false};

        btnCancel.setOnClickListener(v -> {
            dialog.dismiss();
            activeSequentialScoreDialog = null;
        });

        btnBack.setOnClickListener(v -> {
            if (saveInProgress[0]) {
                return;
            }
            com.example.rummypulse.data.GameData gd = viewModel.getGameData().getValue();
            if (gd == null || gd.getPlayers() == null || gd.getPlayers().isEmpty()) {
                return;
            }
            RoundScoreDraft workingDraft = draftForDialog.reconcile(gd);
            int currentPlayerIndex = GameDataSchema.findPlayerIndex(gd, displayedPlayerId);
            if (currentPlayerIndex <= 0) {
                return;
            }

            String text = scoreEdit.getText().toString().trim();
            if (!text.isEmpty()) {
                int value;
                try {
                    value = Integer.parseInt(text);
                } catch (NumberFormatException ex) {
                    layoutScore.setError(getString(R.string.dialog_enter_round_score_invalid));
                    return;
                }
                if (value < 0 || value > MAX_ROUND_SCORE) {
                    layoutScore.setError(getString(R.string.dialog_enter_round_score_invalid));
                    return;
                }
                workingDraft.recordScore(currentPlayerIndex, value);
            }

            activeRoundScoreDraft = workingDraft;
            persistLocalRoundDraft(gd);
            dialog.dismiss();
            int previousPlayerIndex = currentPlayerIndex - 1;
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                    () -> showSequentialScoreDialogForPlayer(
                            gd, round1Based, previousPlayerIndex, false),
                    120);
        });

        dialog.setOnDismissListener(d -> {
            if (activeSequentialScoreDialog == dialog) {
                activeSequentialScoreDialog = null;
            }
        });

        final int finalRound1 = round1Based;
        final boolean finalCorrectionMode = correctionMode;
        btnConfirm.setOnClickListener(v -> {
            if (saveInProgress[0]) {
                return;
            }
            String text = scoreEdit.getText().toString().trim();
            if (text.isEmpty()) {
                layoutScore.setError(getString(R.string.dialog_enter_round_score_invalid));
                return;
            }
            int value;
            try {
                value = Integer.parseInt(text);
            } catch (NumberFormatException ex) {
                layoutScore.setError(getString(R.string.dialog_enter_round_score_invalid));
                return;
            }
            if (value < 0 || value > MAX_ROUND_SCORE) {
                layoutScore.setError(getString(R.string.dialog_enter_round_score_invalid));
                return;
            }
            layoutScore.setError(null);

            com.example.rummypulse.data.GameData gd = viewModel.getGameData().getValue();
            if (gd == null || gd.getPlayers() == null || gd.getPlayers().isEmpty()) {
                activeRoundScoreDraft = null;
                clearLocalRoundDraft();
                dialog.dismiss();
                return;
            }
            RoundScoreDraft workingDraft = draftForDialog.reconcile(gd);
            int currentPlayerIndex =
                    GameDataSchema.findPlayerIndex(gd, displayedPlayerId);
            if (currentPlayerIndex < 0) {
                activeRoundScoreDraft = workingDraft;
                persistLocalRoundDraft(gd);
                dialog.dismiss();
                int remainingPlayer = finalCorrectionMode
                        ? -1
                        : workingDraft.findNextUnreviewed(0);
                if (remainingPlayer >= 0) {
                    com.example.rummypulse.data.GameData latest = gd;
                    new android.os.Handler(android.os.Looper.getMainLooper())
                            .postDelayed(
                                    () -> showSequentialScoreDialogForPlayer(
                                            latest,
                                            finalRound1,
                                            remainingPlayer,
                                            false),
                                    120);
                }
                return;
            }
            activeRoundScoreDraft = workingDraft;
            com.example.rummypulse.data.Player p =
                    gd.getPlayers().get(currentPlayerIndex);
            workingDraft.recordScore(currentPlayerIndex, value);
            persistLocalRoundDraft(gd);
            announceScoreWithDebounce(
                    p.getName(), value, currentPlayerIndex, finalRound1);
            int next = finalCorrectionMode
                    ? -1
                    : (currentPlayerIndex + 1 < gd.getPlayers().size()
                            ? currentPlayerIndex + 1 : -1);
            if (!finalCorrectionMode && next >= 0) {
                dialog.dismiss();
                com.example.rummypulse.data.GameData gdAfter =
                        viewModel.getGameData().getValue();
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(
                        () -> showSequentialScoreDialogForPlayer(gdAfter, finalRound1, next, finalCorrectionMode), 120);
                return;
            }

            final com.example.rummypulse.data.GameData completedRound;
            final RoundScorePatch pendingPatch;
            try {
                if (finalCorrectionMode) {
                    completedRound = workingDraft.applyReviewedToCopy(gd);
                    pendingPatch = RoundScorePatch.forPlayer(
                            completedRound,
                            finalRound1,
                            viewModel.getActiveEditGeneration(),
                            currentPlayerIndex);
                } else {
                    completedRound = workingDraft.applyToCopy(gd);
                    pendingPatch = RoundScorePatch.fromGameData(
                            completedRound,
                            finalRound1,
                            false,
                            viewModel.getActiveEditGeneration());
                }
            } catch (RuntimeException error) {
                layoutScore.setError(error.getMessage());
                return;
            }

            cancelPendingGameSave();
            saveInProgress[0] = true;
            java.util.Map<String, Integer> scoresByPlayerId = new java.util.LinkedHashMap<>();
            if (finalCorrectionMode) {
                com.example.rummypulse.data.Player completedPlayer =
                        GameDataSchema.findPlayer(completedRound, p.getPlayerId());
                if (completedPlayer == null) {
                    layoutScore.setError("Player identity changed.");
                    saveInProgress[0] = false;
                    return;
                }
                scoresByPlayerId.put(
                        completedPlayer.getPlayerId(),
                        completedPlayer.getScores().get(finalRound1 - 1));
            } else {
                for (com.example.rummypulse.data.Player completedPlayer
                        : completedRound.getPlayers()) {
                    scoresByPlayerId.put(
                            completedPlayer.getPlayerId(),
                            completedPlayer.getScores().get(finalRound1 - 1));
                }
            }
            pendingPlayerIds.addAll(scoresByPlayerId.keySet());
            operationRepository.enqueue(
                    currentGameId,
                    viewModel.getActiveEditGeneration(),
                    viewModel.getGameData().getValue(),
                    GameOperationType.UPDATE_SCORE,
                    null,
                    GameOperationPayload.scores(
                            finalRound1, scoresByPlayerId, finalCorrectionMode),
                    new GameOperationRepository.Callback() {
                        @Override
                        public void onStored(
                                com.example.rummypulse.data.GameData projected) {
                            clearLocalRoundDraft();
                            activeRoundScoreDraft = null;
                            applyingProjectedGameState = true;
                            viewModel.updateGameData(projected);
                            viewModel.markEditedNow();
                            dialog.dismiss();
                            saveInProgress[0] = false;
                            updateStandings(projected);
                            updateCurrentRound(projected);
                            updateScoreEntryButtonsVisibility(projected);
                            announceGameCompletion(projected);
                            ModernToast.info(
                                    JoinGameActivity.this,
                                    isNetworkAvailable()
                                            ? getResources().getQuantityString(
                                                    R.plurals.round_saved_syncing_background,
                                                    finalRound1,
                                                    finalRound1)
                                            : getString(
                                                    R.string.round_saved_offline_pending_sync));
                        }

                        @Override
                        public void onError(String message) {
                            saveInProgress[0] = false;
                            layoutScore.setError(message);
                        }
                    });
        });

        scoreEdit.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                btnConfirm.performClick();
                return true;
            }
            return false;
        });

        Window window = dialog.getWindow();
        if (window != null) {
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }

        dialog.show();

        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int maxPx = getResources().getDimensionPixelSize(
                    R.dimen.dialog_score_entry_max_width);
            int widthPx = Math.min((int) (dm.widthPixels * 0.92f), maxPx);
            window.setLayout(widthPx, WindowManager.LayoutParams.WRAP_CONTENT);
        }

        scoreEdit.requestFocus();
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(() -> {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(scoreEdit, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            }
        }, 150);
    }

    private boolean isRoundComplete(int round, com.example.rummypulse.data.GameData gameData) {
        if (gameData.getPlayers() == null) {
            return false;
        }
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            if (!isPlayerRoundCompleteForRound(player, round)) {
                return false;
            }
        }
        return true;
    }

    private void updateCurrentRound(com.example.rummypulse.data.GameData gameData) {
        int currentRound = calculateCurrentRound(gameData);
        // Update current round in both info cards
        updatePlayersInfo(gameData);
        updateStandingsInfo(gameData);
        
        // Round badge removed - no longer updating (redundant with top panel info)
        // All player cards' round badges are hidden
    }

    private int calculateCurrentRound(com.example.rummypulse.data.GameData gameData) {
        // Find the first round that is not completed by ALL players
        for (int round = 1; round <= 10; round++) {
            if (!isRoundComplete(round, gameData)) {
                return round; // This is the current round - not all players have completed it
            }
        }
        
        // If all rounds 1-10 are complete, we're still on round 10 (game over)
        return 10;
    }
    
    private boolean shouldShowStandingAmountForPlayer(
            com.example.rummypulse.data.GameData gameData,
            com.example.rummypulse.data.Player player) {
        String playerUserId = player == null ? null : player.getUserId();
        return com.example.rummypulse.data.GamePointVisibilityPolicy.shouldShowPlayerGamePoints(
                isLiveAmountDisplayEnabled(),
                gameData != null && isGameCompleted(gameData),
                playerUserId,
                currentUserId());
    }

    private boolean isLiveAmountDisplayEnabled() {
        return com.example.rummypulse.data.GameDefaultsRepository
                .getInstance(getApplicationContext())
                .isShowLiveGamePointsEnabled();
    }

    private void applyStandingFinalGamePointsPlaceholder(TextView finalGamePointsText) {
        if (finalGamePointsText == null) {
            return;
        }
        finalGamePointsText.setText(getString(R.string.game_view_amount_hidden));
        finalGamePointsText.setTextColor(ContextCompat.getColor(this, R.color.view_text_muted));
        finalGamePointsText.setBackground(null);
    }

    private void applyStandingFinalGamePointsDisplay(TextView finalGamePointsText, PlayerStanding standing,
                                               com.example.rummypulse.data.GameData gameData) {
        if (finalGamePointsText == null) {
            return;
        }
        if (!shouldShowStandingAmountForPlayer(gameData, standing.player)) {
            applyStandingFinalGamePointsPlaceholder(finalGamePointsText);
            return;
        }
        String amount = String.format(Locale.getDefault(), "%.0f", Math.abs(standing.finalGamePoints));
        if (standing.finalGamePoints > 0) {
            finalGamePointsText.setText(getString(R.string.format_game_points_positive, amount));
            finalGamePointsText.setTextColor(ContextCompat.getColor(this, R.color.view_mint));
            finalGamePointsText.setBackgroundResource(R.drawable.bg_view_amount_receive);
        } else if (standing.finalGamePoints < 0) {
            finalGamePointsText.setText(getString(R.string.format_game_points_negative, amount));
            finalGamePointsText.setTextColor(ContextCompat.getColor(this, R.color.view_coral));
            finalGamePointsText.setBackgroundResource(R.drawable.bg_view_amount_pay);
        } else {
            finalGamePointsText.setText(R.string.game_points_zero);
            finalGamePointsText.setTextColor(ContextCompat.getColor(this, R.color.view_text_secondary));
            finalGamePointsText.setBackground(null);
        }
    }

    private boolean isGameCompleted(com.example.rummypulse.data.GameData gameData) {
        return GameIntegrityValidator.validate(gameData).isComplete();
    }

    /** Viewers cannot run the repair flow, so this only reports the state. */
    private void showIntegrityWarning(GameIntegrityResult integrity) {
        new AlertDialog.Builder(this)
                .setTitle("Score data needs repair")
                .setMessage("Scoring is paused because round " + integrity.getFirstMissingRound()
                        + " is incomplete. " + integrity.describe()
                        + "\n\nAn editor of this game has to repair it. Totals shown here stay"
                        + " incomplete until they do.")
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void handleIntegrityState(com.example.rummypulse.data.GameData gameData,
            boolean hasEditAccess) {
        GameIntegrityResult integrity = GameIntegrityValidator.validate(gameData);
        if (!integrity.hasLaterRoundConflict()) {
            lastIntegrityWarningKey = null;
            return;
        }
        String key = currentGameId + ":" + viewModel.getLatestGameRevision()
                + ":" + integrity.getFirstMissingRound()
                + ":" + integrity.getAffectedPlayerIds();
        if (key.equals(lastIntegrityWarningKey)) return;
        lastIntegrityWarningKey = key;
        if (!hasEditAccess) {
            showIntegrityWarning(integrity);
            return;
        }
        viewModel.loadRecoveryPreview(currentGameId, integrity.getFirstMissingRound(),
                new JoinGameViewModel.RecoveryPreviewCallback() {
                    @Override
                    public void onAvailable(JoinGameViewModel.RecoveryPreview preview) {
                        if (!isFinishing() && !isDestroyed()) {
                            showRecoveryConfirmation(gameData, integrity, preview);
                        }
                    }

                    @Override
                    public void onUnavailable(String message) {
                        if (!isFinishing() && !isDestroyed()) {
                            new AlertDialog.Builder(JoinGameActivity.this)
                                    .setTitle("Score data needs manual repair")
                                    .setMessage(integrity.describe() + "\n\n" + message
                                            + " Further score entry and completion are blocked.")
                                    .setPositiveButton(android.R.string.ok, null)
                                    .show();
                        }
                    }
                });
    }

    private void showRecoveryConfirmation(com.example.rummypulse.data.GameData gameData,
            GameIntegrityResult integrity, JoinGameViewModel.RecoveryPreview preview) {
        StringBuilder values = new StringBuilder();
        Map<String, Integer> recovered = preview.getScoresByPlayerId();
        for (String playerId : integrity.getAffectedPlayerIds()) {
            Player player = GameDataSchema.findPlayer(gameData, playerId);
            Integer score = recovered.get(playerId);
            values.append("\n• ")
                    .append(player != null ? player.getName() : playerId)
                    .append(": ")
                    .append(score == null ? "unavailable" : score);
        }
        new AlertDialog.Builder(this)
                .setTitle("Restore Round " + preview.getRound1Based() + "?")
                .setMessage("Immutable cloud history contains these missing scores:"
                        + values + "\n\nOnly missing values will be restored. Existing scores will not change.")
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton("Restore", (dialog, which) ->
                        viewModel.restoreMissingRound(currentGameId, preview,
                                new JoinGameViewModel.RoundSaveCallback() {
                                    @Override
                                    public void onSuccess() {
                                        ModernToast.success(JoinGameActivity.this,
                                                "Round restored from immutable history.");
                                    }

                                    @Override
                                    public void onError(String message) {
                                        lastIntegrityWarningKey = null;
                                        ModernToast.error(JoinGameActivity.this, message);
                                    }
                                }))
                .show();
    }

    private void generateStandingsTable(com.example.rummypulse.data.GameData gameData) {
        // Clear existing standings
        binding.standingsTableContainer.removeAllViews();

        // Calculate standings (no header needed)
        updateStandings(gameData);
    }

    private void updateStandings(com.example.rummypulse.data.GameData gameData) {
        binding.standingsCard.setVisibility(View.GONE);
        binding.standingsTableContainer.removeAllViews();
        refreshAllPlayerTotalScores(gameData);
    }
    @SuppressWarnings("unused")
    private void updateLegacyStandings(com.example.rummypulse.data.GameData gameData) {
        // Validate input data
        if (gameData == null || gameData.getPlayers() == null || gameData.getPlayers().isEmpty()) {
            System.err.println("Cannot update standings: gameData or players is null/empty");
            return;
        }
        
        // Clear existing standings rows
        binding.standingsTableContainer.removeAllViews();

        // First pass: collect all scores
        java.util.List<PlayerStanding> standings = new java.util.ArrayList<>();
        
        for (int i = 0; i < gameData.getPlayers().size(); i++) {
            com.example.rummypulse.data.Player player = gameData.getPlayers().get(i);
            int totalScore = player.getTotalScore();

            PlayerStanding standing = new PlayerStanding();
            standing.player = player;
            standing.totalScore = totalScore;
            
            standings.add(standing);
        }

        GamePointsCalculator.Result gamePoints = calculateGamePoints(gameData);
        for (int i = 0; i < standings.size(); i++) {
            PlayerStanding standing = standings.get(i);
            GamePointsCalculator.PlayerGamePoints playerPoints =
                    gamePoints.getPlayerResults().get(i);
            standing.baseGamePoints = playerPoints.getBaseGamePoints();
            standing.boardAdjustmentPoints = playerPoints.getBoardAdjustmentPoints();
            standing.finalGamePoints = playerPoints.getFinalGamePoints();
        }

        // Sort by total score (ascending - lower is better in Rummy)
        standings.sort((a, b) -> Integer.compare(a.totalScore, b.totalScore));

        // Add standings rows
        for (int i = 0; i < standings.size(); i++) {
            PlayerStanding standing = standings.get(i);
            View standingsRowView = LayoutInflater.from(this).inflate(R.layout.item_standings_card, binding.standingsTableContainer, false);
            
            // Check for rank changes and apply animations
            String playerKey = standing.player.getName(); // Use name as unique identifier
            int currentRank = i + 1;
            Integer previousRank = previousRanks.get(playerKey);
            
            // Set rank
            TextView rankText = standingsRowView.findViewById(R.id.text_rank);
            if (i == 0) rankText.setText("🥇");
            else if (i == 1) rankText.setText("🥈");
            else if (i == 2) rankText.setText("🥉");
            else rankText.setText(String.valueOf(i + 1));
            
            // Apply rank change animation if rank changed
            if (previousRank != null && previousRank != currentRank) {
                if (currentRank < previousRank) {
                    // Rank improved (moved up) - celebration animation
                    android.view.animation.Animation rankUpAnim = android.view.animation.AnimationUtils.loadAnimation(this, R.anim.rank_up_animation);
                    standingsRowView.startAnimation(rankUpAnim);
                } else {
                    // Rank worsened (moved down) - shake animation
                    android.view.animation.Animation rankDownAnim = android.view.animation.AnimationUtils.loadAnimation(this, R.anim.rank_down_animation);
                    standingsRowView.startAnimation(rankDownAnim);
                }
            }
            
            // Update previous rank for next comparison
            previousRanks.put(playerKey, currentRank);

            // Set player name
            TextView playerName = standingsRowView.findViewById(R.id.text_player_name);
            playerName.setText(formatPlayerDisplayName(standing.player));

            // Player ID is hidden (not displayed in standings)
            // TextView playerIdText = standingsRowView.findViewById(R.id.text_player_id);

            // Set score (with "Score:" label for clarity)
            TextView scoreText = standingsRowView.findViewById(R.id.text_score);
            scoreText.setText(String.valueOf(standing.totalScore));

            TextView finalGamePointsText = standingsRowView.findViewById(R.id.text_final_game_points);
            applyStandingFinalGamePointsDisplay(finalGamePointsText, standing, gameData);

            populateLastCompletedRound(standingsRowView, standing.player, gameData);

            binding.standingsTableContainer.addView(standingsRowView);
        }
    }

    private void populateLoadingLastCompletedRound(View standingsRowView) {
        TextView label = standingsRowView.findViewById(R.id.text_last_round_label);
        TextView score = standingsRowView.findViewById(R.id.text_last_round_score);
        label.setText(R.string.standing_last_round);
        score.setText("—");
        score.setTextColor(ContextCompat.getColor(this, R.color.view_text_muted));
    }

    private void populateLastCompletedRound(
            View standingsRowView,
            com.example.rummypulse.data.Player player,
            com.example.rummypulse.data.GameData gameData) {
        TextView label = standingsRowView.findViewById(R.id.text_last_round_label);
        TextView scoreView = standingsRowView.findViewById(R.id.text_last_round_score);
        int lastCompletedRound = findLastCompletedRound(gameData);
        if (lastCompletedRound < 1
                || player == null
                || player.getScores() == null
                || player.getScores().size() < lastCompletedRound) {
            label.setText(R.string.standing_last_round);
            scoreView.setText("—");
            scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_text_muted));
            return;
        }

        Integer lastScore = player.getScores().get(lastCompletedRound - 1);
        label.setText(getResources().getQuantityString(
                R.plurals.standing_round_score,
                lastCompletedRound,
                lastCompletedRound));
        if (lastScore == null || lastScore < 0) {
            scoreView.setText("—");
            scoreView.setTextColor(ContextCompat.getColor(this, R.color.view_text_muted));
            return;
        }

        scoreView.setText(String.valueOf(lastScore));
        int scoreColor = lastScore > 80
                ? R.color.view_coral
                : lastScore >= 40
                ? R.color.view_gold
                : R.color.view_mint;
        scoreView.setTextColor(ContextCompat.getColor(this, scoreColor));
    }

    private int findLastCompletedRound(
            com.example.rummypulse.data.GameData gameData) {
        if (gameData == null || gameData.getPlayers() == null
                || gameData.getPlayers().isEmpty()) {
            return 0;
        }
        int lastCompletedRound = 0;
        for (int round = 1; round <= 10; round++) {
            if (!isRoundComplete(round, gameData)) {
                break;
            }
            lastCompletedRound = round;
        }
        return lastCompletedRound;
    }

    /**
     * Populate round scores with dashes for loading state
     */
    private void populateLoadingRoundScores(View standingsRowView) {
        int[] roundScoreIds = {
            R.id.round_1_score, R.id.round_2_score, R.id.round_3_score, R.id.round_4_score, R.id.round_5_score,
            R.id.round_6_score, R.id.round_7_score, R.id.round_8_score, R.id.round_9_score, R.id.round_10_score
        };

        for (int roundScoreId : roundScoreIds) {
            TextView roundScoreText = standingsRowView.findViewById(roundScoreId);
            if (roundScoreText != null) {
                roundScoreText.setText("-");
                roundScoreText.setTextColor(getResources().getColor(R.color.text_secondary, getTheme()));
            }
        }
    }

    /**
     * Populate the 10 round score boxes for a player
     */
    private void populateRoundScores(View standingsRowView, com.example.rummypulse.data.Player player, com.example.rummypulse.data.GameData gameData) {
        // Array of round score TextViews
        int[] roundScoreIds = {
            R.id.round_1_score, R.id.round_2_score, R.id.round_3_score, R.id.round_4_score, R.id.round_5_score,
            R.id.round_6_score, R.id.round_7_score, R.id.round_8_score, R.id.round_9_score, R.id.round_10_score
        };

        // Get current round for blinking animation
        int currentRound = calculateCurrentRound(gameData);

        for (int round = 0; round < 10; round++) {
            TextView roundScoreText = standingsRowView.findViewById(roundScoreIds[round]);
            if (roundScoreText != null) {
                // Clear any existing animation first
                roundScoreText.clearAnimation();
                
                Integer score = null;
                if (player.getScores() != null && round < player.getScores().size()) {
                    score = player.getScores().get(round);
                }
                
                if (score != null && score >= 0) {
                    // Valid score (including 0)
                    if (score == 0) {
                        // Zero score (winning round) - show empty box with green filled background
                        roundScoreText.setText(""); // Empty - color indicates winning round
                        roundScoreText.setBackground(ContextCompat.getDrawable(this, R.drawable.round_score_box_zero));
                        roundScoreText.setTextColor(getResources().getColor(android.R.color.white, getTheme()));
                        roundScoreText.setTypeface(android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.BOLD);
                        roundScoreText.setPaintFlags(roundScoreText.getPaintFlags() | android.graphics.Paint.FAKE_BOLD_TEXT_FLAG);
                    } else {
                        // Show the score value
                        roundScoreText.setText(String.valueOf(score));
                        // Regular score - use colored boundary based on score value
                        
                        if (score > 65) {
                            // Very high score (bad round) - red boundary and text
                            roundScoreText.setBackground(ContextCompat.getDrawable(this, R.drawable.round_score_box_red));
                            roundScoreText.setTextColor(getResources().getColor(R.color.error_red, getTheme()));
                        } else if (score >= 40) {
                            // High score - yellow boundary
                            roundScoreText.setBackground(ContextCompat.getDrawable(this, R.drawable.round_score_box_yellow));
                            roundScoreText.setTextColor(getResources().getColor(R.color.text_primary, getTheme()));
                        } else {
                            // Low score (good performance) - green boundary
                            roundScoreText.setBackground(ContextCompat.getDrawable(this, R.drawable.round_score_box_green));
                            roundScoreText.setTextColor(getResources().getColor(R.color.text_primary, getTheme()));
                        }
                        
                        // Make ALL scores bold for better readability
                        roundScoreText.setTypeface(android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.BOLD);
                        roundScoreText.setPaintFlags(roundScoreText.getPaintFlags() | android.graphics.Paint.FAKE_BOLD_TEXT_FLAG);
                    }
                } else {
                    // No score yet (null or -1) - show dash or asterisks for current round
                    if ((round + 1) == currentRound) {
                        // Current round - show cycling asterisks with blinking animation (* → ** → ***)
                        roundScoreText.setBackground(ContextCompat.getDrawable(this, R.drawable.round_score_box));
                        roundScoreText.setTextColor(getResources().getColor(R.color.warning_orange, getTheme())); // Orange color for visibility
                        roundScoreText.setTypeface(android.graphics.Typeface.DEFAULT_BOLD, android.graphics.Typeface.BOLD);
                        roundScoreText.setPaintFlags(roundScoreText.getPaintFlags() | android.graphics.Paint.FAKE_BOLD_TEXT_FLAG);
                        
                        // Start with one asterisk
                        roundScoreText.setText("*");
                        
                        // Start blinking animation
                        android.view.animation.Animation blinkAnimation = android.view.animation.AnimationUtils.loadAnimation(this, R.anim.blink_animation);
                        roundScoreText.startAnimation(blinkAnimation);
                        
                        // Use Handler to cycle asterisks every 400ms (* → ** → *** → * → ...)
                        android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
                        final int[] asteriskCount = {1}; // Start with 1 asterisk
                        Runnable asteriskChanger = new Runnable() {
                            @Override
                            public void run() {
                                // Only change if this TextView still has the animation running
                                if (roundScoreText.getAnimation() != null) {
                                    // Cycle through 1, 2, 3 asterisks
                                    asteriskCount[0] = (asteriskCount[0] % 3) + 1;
                                    String asterisks = "";
                                    for (int i = 0; i < asteriskCount[0]; i++) {
                                        asterisks += "*";
                                    }
                                    roundScoreText.setText(asterisks);
                                    // Schedule next change
                                    handler.postDelayed(this, 400); // Change every 400ms
                                }
                            }
                        };
                        // Start the asterisk cycling after initial delay
                        handler.postDelayed(asteriskChanger, 400);
                    } else {
                        // Future rounds - show dash
                        roundScoreText.setText("-");
                        roundScoreText.setBackground(ContextCompat.getDrawable(this, R.drawable.round_score_box));
                        roundScoreText.setTextColor(getResources().getColor(R.color.text_secondary, getTheme()));
                        roundScoreText.setTypeface(null, android.graphics.Typeface.NORMAL);
                        roundScoreText.setPaintFlags(roundScoreText.getPaintFlags() & ~android.graphics.Paint.FAKE_BOLD_TEXT_FLAG);
                    }
                }
            }
        }
    }

    private void updatePlayersInfo(com.example.rummypulse.data.GameData gameData) {
        // Players info card has been removed - all info now shown in top header
        // This method is kept for compatibility but does nothing
    }

    private void setupCollapsibleSections() {
        placeViewRequestsAfterStandings();
        binding.viewRequestsContent.setVisibility(View.GONE);
        binding.viewRequestsCollapseIcon.setImageResource(R.drawable.ic_expand_more);

        // Setup Players section collapsible
        binding.playersHeader.setOnClickListener(v -> {
            toggleSection(binding.playersContent, binding.playersCollapseIcon);
        });
        
        // Setup Standings section collapsible
        binding.standingsHeader.setOnClickListener(v -> {
            toggleSection(binding.standingsContent, binding.standingsCollapseIcon);
        });
        
        // Setup GamePoints section collapsible
        binding.gamePointsHeader.setOnClickListener(v -> {
            toggleSection(binding.gamePointsContent, binding.gamePointsToggleIcon);
        });

        binding.viewRequestsHeader.setOnClickListener(v -> {
            toggleSection(binding.viewRequestsContent, binding.viewRequestsCollapseIcon);
        });
        View viewRoot = binding.viewModeContent.getRoot();
        View viewRequestsHeader = viewRoot.findViewById(R.id.view_mode_requests_header);
        View viewRequestsContent = viewRoot.findViewById(R.id.view_mode_requests_content);
        ImageView viewRequestsIcon =
                viewRoot.findViewById(R.id.view_mode_requests_collapse_icon);
        viewRequestsHeader.setOnClickListener(v ->
                toggleSection(viewRequestsContent, viewRequestsIcon));
    }

    private void placeViewRequestsAfterStandings() {
        android.view.ViewParent requestParent = binding.viewRequestsCard.getParent();
        if (!(requestParent instanceof android.view.ViewGroup)
                || requestParent != binding.standingsCard.getParent()) {
            return;
        }
        android.view.ViewGroup parent = (android.view.ViewGroup) requestParent;
        android.view.ViewGroup.LayoutParams layoutParams =
                binding.viewRequestsCard.getLayoutParams();
        parent.removeView(binding.viewRequestsCard);
        int standingsIndex = parent.indexOfChild(binding.standingsCard);
        parent.addView(binding.viewRequestsCard, standingsIndex + 1, layoutParams);
    }

    private void updateViewRequestsSectionVisibility() {
        if (binding == null || isFinishing() || isDestroyed()) {
            return;
        }
        boolean isAdmin = isAppAdmin
                || AppUserRoleSession.getInstance().peekRole() == AppUserRoleSession.Role.ADMIN;
        boolean canManage = viewModel.updatePendingViewRequestsListener(currentGameId, isAdmin);
        binding.viewRequestsCard.setVisibility(canManage ? View.VISIBLE : View.GONE);
        View viewModeCard = binding.viewModeContent.getRoot()
                .findViewById(R.id.view_mode_requests_card);
        viewModeCard.setVisibility(canManage ? View.VISIBLE : View.GONE);
    }

    private void renderViewRequests(List<GameViewApproval> requests) {
        if (binding == null || binding.viewRequestsContainer == null) {
            return;
        }
        renderViewRequestsInto(
                binding.viewRequestsContainer,
                binding.textViewRequestsEmpty,
                binding.textViewRequestsBadge,
                requests);
        View viewRoot = binding.viewModeContent.getRoot();
        renderViewRequestsInto(
                viewRoot.findViewById(R.id.view_mode_requests_container),
                viewRoot.findViewById(R.id.view_mode_requests_empty),
                viewRoot.findViewById(R.id.view_mode_requests_badge),
                requests);
    }

    private void renderViewRequestsInto(LinearLayout container, TextView emptyView,
            TextView badgeView, List<GameViewApproval> requests) {
        container.removeAllViews();

        int count = requests != null ? requests.size() : 0;
        int pendingCount = 0;
        if (requests != null) {
            for (GameViewApproval request : requests) {
                if (request != null && request.getStatusEnum() == GameViewApprovalStatus.REQUESTED) {
                    pendingCount++;
                }
            }
        }
        if (count > 0) {
            badgeView.setVisibility(View.VISIBLE);
            if (pendingCount > 0 && pendingCount < count) {
                badgeView.setText(
                        getResources().getQuantityString(
                                R.plurals.view_request_badge_summary,
                                count,
                                count,
                                pendingCount));
            } else if (pendingCount > 0) {
                badgeView.setText(
                        getResources().getQuantityString(
                                R.plurals.view_request_pending_badge,
                                pendingCount,
                                pendingCount));
            } else {
                badgeView.setText(getResources().getQuantityString(
                        R.plurals.view_request_total_badge, count, count));
            }
            emptyView.setVisibility(View.GONE);
        } else {
            badgeView.setVisibility(View.GONE);
            emptyView.setVisibility(View.VISIBLE);
            String loadError = viewModel.getPendingViewRequestsError().getValue();
            if (!TextUtils.isEmpty(loadError)) {
                emptyView.setText(loadError);
            } else {
                emptyView.setText(R.string.view_request_empty);
            }
        }

        if (requests == null || currentGameId == null) {
            return;
        }

        DateFormat dateFormat = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault());
        for (GameViewApproval request : requests) {
            if (request == null || request.getUserId() == null) {
                continue;
            }
            View row = LayoutInflater.from(this).inflate(R.layout.item_view_request_card,
                    container, false);

            TextView userView = row.findViewById(R.id.text_view_request_user);
            TextView timeView = row.findViewById(R.id.text_view_request_time);
            TextView statusView = row.findViewById(R.id.text_view_request_status);
            TextView avatarView = row.findViewById(R.id.view_request_avatar);
            MaterialButton approveBtn = row.findViewById(R.id.btn_view_request_approve);
            MaterialButton rejectBtn = row.findViewById(R.id.btn_view_request_reject);

            // Already resolved from the cached directory, so the avatar costs no extra lookup.
            String requesterName = resolveApprovalUserDisplayName(request.getUserId());
            userView.setText(requesterName);
            avatarView.setText(playerInitials(requesterName));

            GameViewApprovalStatus status = request.getStatusEnum();
            if (status == GameViewApprovalStatus.APPROVED) {
                statusView.setText(R.string.view_request_status_approved);
                statusView.setTextColor(getColor(R.color.success_green));
            } else if (status == GameViewApprovalStatus.REJECTED) {
                statusView.setText(R.string.view_request_status_rejected);
                statusView.setTextColor(getColor(R.color.error_red));
            } else {
                statusView.setText(R.string.view_request_status_pending);
                statusView.setTextColor(getColor(R.color.warning_orange));
            }

            if (request.getRequestedAt() != null) {
                timeView.setText(getString(R.string.view_request_requested_at,
                        dateFormat.format(request.getRequestedAt().toDate())));
            } else {
                timeView.setText("");
            }

            String userId = request.getUserId();
            approveBtn.setEnabled(true);
            rejectBtn.setEnabled(true);
            approveBtn.setAlpha(status == GameViewApprovalStatus.APPROVED ? 1f : 0.7f);
            rejectBtn.setAlpha(status == GameViewApprovalStatus.REJECTED ? 1f : 0.7f);
            approveBtn.setOnClickListener(v -> viewModel.approveViewRequest(currentGameId, userId));
            rejectBtn.setOnClickListener(v -> viewModel.rejectViewRequest(currentGameId, userId));

            container.addView(row);
        }
    }

    private String resolveApprovalUserDisplayName(String userId) {
        if (!TextUtils.isEmpty(userId) && cachedDirectoryUsers != null) {
            for (AppUser user : cachedDirectoryUsers) {
                if (user != null && userId.equals(user.getUserId())) {
                    return userDisplayName(user);
                }
            }
        }
        return getString(R.string.unknown_user);
    }

    private void toggleSection(View contentView, ImageView arrowIcon) {
        if (contentView.getId() == R.id.players_content) {
            // For players section, only toggle the players_container (not the info card)
            View playersContainer = findViewById(R.id.players_container);
            if (playersContainer != null) {
                if (playersContainer.getVisibility() == View.VISIBLE) {
                    // Collapse - hide only the player cards
                    playersContainer.setVisibility(View.GONE);
                    arrowIcon.setImageResource(R.drawable.ic_expand_more);
                } else {
                    // Expand - show the player cards
                    playersContainer.setVisibility(View.VISIBLE);
                    arrowIcon.setImageResource(R.drawable.ic_expand_less);
                }
            }
        } else if (contentView.getId() == R.id.standings_content) {
            // For standings section, toggle the standings table
            View standingsTableContainer = findViewById(R.id.standings_table_container);
            
            if (standingsTableContainer != null) {
                if (standingsTableContainer.getVisibility() == View.VISIBLE) {
                    // Collapse - hide the standings table
                    standingsTableContainer.setVisibility(View.GONE);
                    arrowIcon.setImageResource(R.drawable.ic_expand_more);
                } else {
                    // Expand - show the standings table
                    standingsTableContainer.setVisibility(View.VISIBLE);
                    arrowIcon.setImageResource(R.drawable.ic_expand_less);
                }
            }
        } else {
            // Default behavior for other sections
            if (contentView.getVisibility() == View.VISIBLE) {
                // Collapse
                contentView.setVisibility(View.GONE);
                arrowIcon.setImageResource(R.drawable.ic_expand_more);
            } else {
                // Expand
                contentView.setVisibility(View.VISIBLE);
                arrowIcon.setImageResource(R.drawable.ic_expand_less);
            }
        }
    }


    // Helper method to convert dp to pixels
    private int dpToPx(int dp) {
        float density = getResources().getDisplayMetrics().density;
        return Math.round(dp * density);
    }

    private void updateStandingsInfo(com.example.rummypulse.data.GameData gameData) {
        // Standings info card has been removed - all info now shown in top header
        // This method is kept for compatibility but does nothing
    }

    private void updateGamePointsExplanation(com.example.rummypulse.data.GameData gameData) {
        try {
            double gamePointFactor = gameData.getGamePointFactor();
            double boardAdjustmentPercent = gameData.getBoardAdjustmentPercent();
            int playerCount = gameData.getPlayers() != null ? gameData.getPlayers().size() : 4;
            
            // Format values - preserve fractional parts for point value
            String gamePointFactorText = formatGamePointFactor(gamePointFactor);
            
            String boardAdjustmentPercentText = String.format(Locale.getDefault(), "%.0f", boardAdjustmentPercent) + "%";
            
            // Update Winners Rule
            TextView winnersRule = findViewById(R.id.text_game_points_winners_rule);
            if (winnersRule != null) {
                winnersRule.setText(getString(R.string.game_points_winners_rule_dynamic, boardAdjustmentPercentText));
            }
            
            // Update Formula
            TextView formulaText = findViewById(R.id.text_game_points_formula);
            if (formulaText != null) {
                formulaText.setText(getString(
                        R.string.game_points_formula_description_dynamic, playerCount, gamePointFactorText));
            }
            
            // Update BoardAdjustment Rule
            TextView boardAdjustmentRule = findViewById(R.id.text_game_points_board_adjustment_rule);
            if (boardAdjustmentRule != null) {
                boardAdjustmentRule.setText(getString(R.string.game_points_board_adjustment_rule_dynamic, boardAdjustmentPercentText));
            }
            
            // Update Example Description
            TextView exampleDesc = findViewById(R.id.text_game_points_example_description);
            if (exampleDesc != null) {
                exampleDesc.setText(getString(
                        R.string.game_points_example_intro_dynamic, playerCount, gamePointFactorText));
            }
            
            // Update Example Formula
            TextView exampleFormula = findViewById(R.id.text_game_points_example_formula);
            if (exampleFormula != null) {
                exampleFormula.setText(getResources().getQuantityString(
                        R.plurals.game_points_example_formula_dynamic,
                        playerCount,
                        playerCount,
                        gamePointFactorText));
            }
            
        } catch (Exception e) {
            System.out.println("Error updating gamePoints explanation");
        }
    }

    private String formatGamePointFactor(double value) {
        // Remove unnecessary trailing zeros while preserving meaningful decimals
        if (value == Math.floor(value)) {
            // Whole number - show without decimals
            return String.format(Locale.getDefault(), "%.0f", value);
        } else {
            // Has decimals - format to remove trailing zeros
            String formatted = String.format(Locale.getDefault(), "%.2f", value);
            // Remove trailing zeros after decimal point
            formatted = formatted.replaceAll("0*$", "").replaceAll("\\.$", "");
            return formatted;
        }
    }

    private void applyBlurEffect(boolean apply) {
        try {
            if (apply) {
                // Apply blur effect to the main content areas only
                View[] viewsToBlur = {
                    binding.playersSection,
                    binding.standingsCard,
                    findViewById(R.id.admin_mode_card)
                };
                
                for (View view : viewsToBlur) {
                    if (view != null) {
                        view.animate()
                            .alpha(0.6f)
                            .scaleX(0.98f)
                            .scaleY(0.98f)
                            .setDuration(200)
                            .start();
                    }
                }
                
                // Also blur the floating action button
                binding.btnAddPlayer.animate()
                    .alpha(0.5f)
                    .scaleX(0.9f)
                    .scaleY(0.9f)
                    .setDuration(200)
                    .start();
                    
            } else {
                // Remove blur effect
                View[] viewsToRestore = {
                    binding.playersSection,
                    binding.standingsCard,
                    findViewById(R.id.admin_mode_card)
                };
                
                for (View view : viewsToRestore) {
                    if (view != null) {
                        view.animate()
                            .alpha(1.0f)
                            .scaleX(1.0f)
                            .scaleY(1.0f)
                            .setDuration(200)
                            .start();
                    }
                }
                
                // Restore floating action button
                binding.btnAddPlayer.animate()
                    .alpha(1.0f)
                    .scaleX(1.0f)
                    .scaleY(1.0f)
                    .setDuration(200)
                    .start();
            }
        } catch (Exception e) {
            System.out.println("Error applying blur effect");
        }
    }
    
    /**
     * True if any player has at least one round score treated as entered (≥ 0) in model data.
     */
    private boolean hasAnyEnteredScoreInGame(com.example.rummypulse.data.GameData gameData) {
        if (gameData == null || gameData.getPlayers() == null) {
            return false;
        }
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            if (player.getScores() != null) {
                for (Integer s : player.getScores()) {
                    if (s != null && s >= 0) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Scores for a player added mid-game: 1 for fully completed rounds before the last completed one,
     * a value on the last completed round that makes the new player's cumulative total equal to
     * {@code (highest cumulative total among existing players) + increment}. It is placed on the
     * <strong>last completed</strong> round ({@code activeRound - 1}), not on the next open round
     * ({@code activeRound}); earlier completed rounds retain placeholder scores of 1. When the game is
     * already complete, round 10 gets the balancing value. Rounds after the backfilled cell stay
     * {@code -1} until played. Multiple adds during the same open round reuse the cached backfill score
     * on {@link com.example.rummypulse.data.GameData}.
     */
    private java.util.List<Integer> buildScoresForNewMidGamePlayer(com.example.rummypulse.data.GameData gameData) {
        int increment = (int) com.example.rummypulse.data.GameDefaultsRepository.getInstance(getApplicationContext())
                .getMidGameIncrementOrFallback();
        int activeRound = getActiveIncompleteRound1BasedOrZero(gameData);
        return com.example.rummypulse.data.MidGameJoinScoreCalculator.buildScores(
                gameData, activeRound, increment);
    }

    private void onAddPlayerFabClicked() {
        com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
        if (gameData == null) {
            return;
        }
        addNewPlayerDirectly();
    }

    private void addNewPlayerDirectly() {
        com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
        if (gameData == null) return;
        if (gameData.getPlayers().size() >= 15) {
            ModernToast.warning(this, "Cannot add more players. Maximum 15 players allowed.");
            return;
        }
        // Always offer the profile picker. Adding an unknown player and mapping it afterwards
        // costs two operations and leaves the game briefly showing a placeholder name; picking
        // the profile up front links the player in the single ADD_PLAYER write.
        showAddMappedPlayerDialog(gameData);
    }

    private void showAddMappedPlayerDialog(
            com.example.rummypulse.data.GameData gameData) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_map_player, null);
        AlertDialog dialog = new AlertDialog.Builder(this, R.style.DarkDialogTheme)
                .setView(dialogView)
                .create();
        ((TextView) dialogView.findViewById(R.id.text_map_player_title))
                .setText(R.string.add_player_select_profile_title);
        ((TextView) dialogView.findViewById(R.id.text_map_player_subtitle))
                .setText(R.string.add_player_select_profile_subtitle);
        dialogView.findViewById(R.id.container_add_player_catch_up_warning)
                .setVisibility(hasAnyEnteredScoreInGame(gameData) ? View.VISIBLE : View.GONE);
        dialogView.findViewById(R.id.text_current_mapping).setVisibility(View.GONE);
        dialogView.findViewById(R.id.btn_unlink_user).setVisibility(View.GONE);
        dialogView.findViewById(R.id.btn_cancel_mapping)
                .setOnClickListener(v -> dialog.dismiss());
        EditText search = dialogView.findViewById(R.id.input_user_search);
        ListView list = dialogView.findViewById(R.id.list_users);
        ProgressBar progress = dialogView.findViewById(R.id.progress_users);
        TextView empty = dialogView.findViewById(R.id.text_users_empty);
        View refresh = dialogView.findViewById(R.id.btn_refresh_users);
        refresh.setVisibility(View.VISIBLE);
        progress.setVisibility(View.VISIBLE);
        list.setVisibility(View.GONE);
        empty.setVisibility(View.GONE);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int width = Math.min(Math.round(dm.widthPixels * 0.92f), Math.round(420 * dm.density));
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        List<AppUser> available = new ArrayList<>();
        List<AppUser> visible = new ArrayList<>();
        ArrayAdapter<AppUser> adapter = new ArrayAdapter<AppUser>(
                JoinGameActivity.this,
                R.layout.item_map_user,
                R.id.text_user_name,
                visible) {
            @Override
            public View getView(int position, View convertView, android.view.ViewGroup parent) {
                View row = super.getView(position, convertView, parent);
                AppUser user = getItem(position);
                String displayName = userDisplayName(user);
                ((TextView) row.findViewById(R.id.text_user_name)).setText(displayName);
                ((TextView) row.findViewById(R.id.text_user_detail)).setText("");
                row.findViewById(R.id.icon_user_selected).setVisibility(View.GONE);
                ProfileAvatarBinder.bindWithPhotoUrl(
                        row,
                        row.findViewById(R.id.user_avatar_image),
                        row.findViewById(R.id.user_avatar_initial),
                        displayName,
                        user == null ? null : user.getPhotoUrl(),
                        user == null ? 0L : user.getProfileVersion(),
                        null,
                        false,
                        null,
                        null);
                return row;
            }
        };
        list.setAdapter(adapter);
        Runnable applySearch = () -> {
            String query = search.getText() == null
                    ? "" : search.getText().toString().trim().toLowerCase(Locale.ROOT);
            visible.clear();
            for (AppUser user : available) {
                if (query.isEmpty() || userDisplayName(user)
                        .toLowerCase(Locale.ROOT).contains(query)) {
                    visible.add(user);
                }
            }
            adapter.notifyDataSetChanged();
            updateUserListVisibility(list, empty, visible);
            if (visible.isEmpty()) empty.setText(R.string.add_player_contact_admin);
        };
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(android.text.Editable value) {
                applySearch.run();
            }
        });
        list.setOnItemClickListener((parent, row, position, id) -> {
            AppUser selected = visible.get(position);
            dialog.dismiss();
            addNewPlayer(selected);
        });
        AppUserRepository.UsersCallback directoryCallback = new AppUserRepository.UsersCallback() {
            @Override
            public void onSuccess(List<AppUser> users) {
                if (!dialog.isShowing()) return;
                available.clear();
                for (AppUser user : mappingDirectoryUsers(users)) {
                    if (findPlayerLinkedTo(gameData, user.getUserId(), null) == null) {
                        available.add(user);
                    }
                }
                progress.setVisibility(View.GONE);
                refresh.setEnabled(true);
                applySearch.run();
            }

            @Override
            public void onFailure(Exception exception) {
                if (!dialog.isShowing()) return;
                progress.setVisibility(View.GONE);
                refresh.setEnabled(true);
                if (available.isEmpty()) {
                    list.setVisibility(View.GONE);
                    empty.setVisibility(View.VISIBLE);
                    empty.setText(R.string.map_player_load_failed);
                }
            }
        };
        refresh.setOnClickListener(v -> {
            refresh.setEnabled(false);
            progress.setVisibility(View.VISIBLE);
            appUserRepository.refreshUsers(directoryCallback);
        });
        refresh.setEnabled(false);
        appUserRepository.getUsersCached(directoryCallback);
    }

    private void addNewPlayer(AppUser selectedUser) {
        // Get current game data
        com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
        if (gameData == null) return;
        String playerName = userDisplayName(selectedUser);
        
        // Create new player
        com.example.rummypulse.data.Player newPlayer = new com.example.rummypulse.data.Player();
        newPlayer.setPlayerId(java.util.UUID.randomUUID().toString());
        newPlayer.setName(playerName);
        
        newPlayer.setUserId(selectedUser.getUserId());
        newPlayer.setIsCreator(false);

        java.util.List<Integer> scores;
        if (hasAnyEnteredScoreInGame(gameData)) {
            scores = buildScoresForNewMidGamePlayer(gameData);
            newPlayer.setMidGameJoinActiveRound(
                    getActiveIncompleteRound1BasedOrZero(gameData));
        } else {
            scores = new java.util.ArrayList<>();
            for (int i = 0; i < 10; i++) {
                scores.add(-1);
            }
        }
        newPlayer.setScores(scores);
        
        assignRandomNumberIfNeeded(gameData, newPlayer);
        
        enqueueGameOperation(
                GameOperationType.ADD_PLAYER,
                newPlayer.getPlayerId(),
                GameOperationPayload.player(newPlayer),
                () -> ModernToast.success(
                        this, "Player '" + playerName + "' added locally; syncing…"));
    }

    private void assignRandomNumberIfNeeded(
            com.example.rummypulse.data.GameData gameData,
            com.example.rummypulse.data.Player newPlayer) {
        if (gameData.getPlayers().size() < 2) return;
        java.util.Set<Integer> existingNumbers = new java.util.HashSet<>();
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            if (player.getRandomNumber() != null) existingNumbers.add(player.getRandomNumber());
        }
        int randomNumber;
        do {
            randomNumber = 10 + new java.util.Random().nextInt(90);
        } while (existingNumbers.contains(randomNumber));
        newPlayer.setRandomNumber(randomNumber);
    }
    
    private void showDeletePlayerConfirmation(com.example.rummypulse.data.Player player, com.example.rummypulse.data.GameData gameData) {
        // Don't allow deleting if only 2 players remain
        if (gameData.getPlayers().size() <= 2) {
            ModernToast.warning(this, "Cannot delete player. Minimum 2 players required.");
            return;
        }
        
        // Create custom dialog with proper button styling
        android.app.Dialog dialog = new android.app.Dialog(this, R.style.DarkDialogTheme);
        dialog.setContentView(R.layout.dialog_delete_player);
        dialog.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        dialog.setCancelable(true);
        
        // Get views
        TextView deleteMessage = dialog.findViewById(R.id.text_delete_message);
        Button btnCancel = dialog.findViewById(R.id.btn_cancel);
        Button btnDelete = dialog.findViewById(R.id.btn_delete);
        
        // Set player-specific message
        deleteMessage.setText(getString(
                R.string.delete_player_dialog_message, player.getName()));
        
        // Set up buttons
        btnCancel.setOnClickListener(v -> dialog.dismiss());
        
        btnDelete.setOnClickListener(v -> {
            dialog.dismiss();
            deletePlayer(player, gameData);
        });
        
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            int maxWidth = Math.round(420 * dm.density);
            int width = Math.min(Math.round(dm.widthPixels * 0.92f), maxWidth);
            window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }
    
    private void deletePlayer(com.example.rummypulse.data.Player player, com.example.rummypulse.data.GameData gameData) {
        enqueueGameOperation(
                GameOperationType.DELETE_PLAYER,
                player.getPlayerId(),
                new GameOperationPayload(),
                () -> ModernToast.success(
                        this, "Player '" + player.getName() + "' deleted locally; syncing…"));
    }

    private void enqueueGameOperation(
            GameOperationType type,
            String playerId,
            GameOperationPayload payload,
            Runnable onStored) {
        enqueueGameOperation(type, playerId, payload, onStored, null);
    }

    private void enqueueGameOperation(
            GameOperationType type,
            String playerId,
            GameOperationPayload payload,
            Runnable onStored,
            Runnable onError) {
        com.example.rummypulse.data.GameData current = viewModel.getGameData().getValue();
        if (operationRepository == null || currentGameId == null || current == null) {
            ModernToast.error(this, "Game state is unavailable.");
            if (onError != null) {
                onError.run();
            }
            return;
        }
        GameDataSchema.normalize(current);
        markPayloadPending(playerId, payload);
        operationRepository.enqueue(
                currentGameId,
                viewModel.getActiveEditGeneration(),
                current,
                type,
                playerId,
                payload,
                new GameOperationRepository.Callback() {
                    @Override
                    public void onStored(com.example.rummypulse.data.GameData projected) {
                        applyingProjectedGameState = true;
                        viewModel.updateGameData(projected);
                        viewModel.markEditedNow();
                        refreshPendingOperationMarkers();
                        if (onStored != null) {
                            onStored.run();
                        }
                    }

                    @Override
                    public void onError(String message) {
                        ModernToast.error(JoinGameActivity.this, message);
                        if (onError != null) {
                            onError.run();
                        }
                    }
                });
    }

    private void markPayloadPending(String playerId, GameOperationPayload payload) {
        if (playerId != null) {
            pendingPlayerIds.add(playerId);
        }
        if (payload != null && payload.playerOrder != null) {
            pendingPlayerIds.addAll(payload.playerOrder);
        }
        if (payload != null && payload.scoresByPlayerId != null) {
            pendingPlayerIds.addAll(payload.scoresByPlayerId.keySet());
        }
        if (payload != null && payload.fromPlayerId != null) {
            pendingPlayerIds.add(payload.fromPlayerId);
        }
    }

    private void refreshPendingOperationMarkers() {
        if (operationRepository == null || currentGameId == null) {
            return;
        }
        operationRepository.loadPendingPlayerIds(currentGameId, ids -> {
            pendingPlayerIds.clear();
            pendingPlayerIds.addAll(ids);
            com.example.rummypulse.data.GameData current =
                    viewModel.getGameData().getValue();
            if (current == null || current.getPlayers() == null) {
                return;
            }
            for (com.example.rummypulse.data.Player player : current.getPlayers()) {
                View card = findPlayerCardById(player.getPlayerId());
                if (card == null) {
                    continue;
                }
                TextView badge =
                        card.findViewById(R.id.text_player_pending_sync);
                if (badge != null) {
                    badge.setVisibility(
                            pendingPlayerIds.contains(player.getPlayerId())
                                    ? View.VISIBLE
                                    : View.GONE);
                }
            }
        });
    }

    // Debouncing for Firebase saves
    private android.os.Handler saveHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable saveRunnable;
    private static final int SAVE_DELAY_MS = 1000; // 1 second delay

    private void cancelPendingGameSave() {
        if (saveRunnable != null) {
            saveHandler.removeCallbacks(saveRunnable);
            saveRunnable = null;
        }
    }
    
    private void showQrCodeDialog(String gameId) {
        // Create dialog
        AlertDialog.Builder builder = new AlertDialog.Builder(this, R.style.DarkDialogTheme);
        
        // Inflate custom layout
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_qr_code, null);
        
        // Get views
        ImageView qrCodeImage = dialogView.findViewById(R.id.qr_code_image);
        TextView gameIdText = dialogView.findViewById(R.id.text_game_id_qr);
        ImageView closeButton = dialogView.findViewById(R.id.btn_close);
        
        // Set game information
        gameIdText.setText(getString(R.string.game_id_label, gameId));
        
        // Generate QR code
        try {
            BarcodeEncoder barcodeEncoder = new BarcodeEncoder();
            Bitmap bitmap = barcodeEncoder.encodeBitmap(gameId, BarcodeFormat.QR_CODE, 300, 300);
            qrCodeImage.setImageBitmap(bitmap);
        } catch (WriterException e) {
            ModernToast.error(this, "❌ Failed to generate QR code");
            return;
        }
        
        // Set up dialog
        builder.setView(dialogView);
        AlertDialog dialog = builder.create();
        
        // Set QR code click listener to copy Game ID
        qrCodeImage.setOnClickListener(v -> {
            copyToClipboard(gameId, "Game ID");
            ModernToast.success(this, "📋 Game ID copied to clipboard!");
        });
        
        // Set close button listener
        closeButton.setOnClickListener(v -> dialog.dismiss());
        
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        }
        applyActionDialogWidth(dialog);
    }
    
    private void copyToClipboard(String text, String label) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText(label, text);
        clipboard.setPrimaryClip(clip);
    }
    
    /**
     * Set up real-time Firestore listener for game data updates in view mode
     * This ensures the standings update automatically when other players modify scores or names
     * Note: Listener is NOT set up in edit mode to prevent interference with score updates
     */
    private void setupGameDefaultsListener() {
        if (gameDefaultsListener != null) {
            return;
        }
        gameDefaultsListener = com.google.firebase.firestore.FirebaseFirestore.getInstance()
                .collection(com.example.rummypulse.data.GameDefaultsRepository.COLLECTION)
                .document(com.example.rummypulse.data.GameDefaultsRepository.DOCUMENT_ID)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null || snapshot == null || !snapshot.exists()) {
                        return;
                    }
                    com.example.rummypulse.data.GameDefaultsRepository.getInstance(getApplicationContext())
                            .applyConfigSnapshot(snapshot);
                    com.example.rummypulse.data.GameData data = viewModel.getGameData().getValue();
                    if (data != null && !isFinishing()) {
                        runOnUiThread(() -> refreshStandingsUi(data));
                    }
                });
    }

    private void setupRealtimeListener() {
        if (currentGameId == null) {
            System.out.println("Cannot setup listener: currentGameId is null");
            return;
        }
        
        // Don't set up listener in edit mode (causes issues with score updates)
        Boolean editAccess = viewModel != null ? viewModel.getEditAccessGranted().getValue() : null;
        if (editAccess != null && editAccess) {
            System.out.println("Cannot setup listener: Currently in EDIT MODE (listener disabled in edit mode)");
            return;
        }
        
        // Don't create duplicate listeners
        if (gameDataListener != null) {
            System.out.println("Real-time listener already exists for game");
            return;
        }
        
        System.out.println("Setting up real-time game listener");
        
        // Set up Firestore listener with metadata changes to track cache vs server data
        com.google.firebase.firestore.FirebaseFirestore db = com.google.firebase.firestore.FirebaseFirestore.getInstance();
        gameDataListener = db.collection(FirestoreCollections.GAME_DATA)
            .document(currentGameId)
            .addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE, (documentSnapshot, error) -> {
                if (error != null) {
                    System.err.println("Error listening to game data");
                    return;
                }
                
                if (documentSnapshot != null && documentSnapshot.exists()) {
                    try {
                        // Check if data is from cache or server
                        boolean hasPendingWrites = documentSnapshot.getMetadata().hasPendingWrites();
                        String dataSource = documentSnapshot.getMetadata().isFromCache() ? "LOCAL CACHE" : "SERVER";
                        System.out.println("Real-time game update received [Source: " + dataSource + "]");
                        System.out.println("Game document data received");
                        if (hasPendingWrites) {
                            System.out.println("Skipping local pending write snapshot - waiting for committed data...");
                            return;
                        }
                        
                        // If data is from cache and we're online, skip this update and wait for server data
                        if (documentSnapshot.getMetadata().isFromCache() && isConnected && isNetworkAvailable()) {
                            System.out.println("Skipping cached data - waiting for server update...");
                            return;
                        }
                        
                        viewModel.applyServerEditTime(documentSnapshot);

                        // The actual game data is nested inside the 'data' field
                        Object dataField = documentSnapshot.get("data");
                        if (dataField instanceof java.util.Map) {
                            @SuppressWarnings("unchecked")
                            java.util.Map<String, Object> dataMap = (java.util.Map<String, Object>) dataField;
                            
                            com.example.rummypulse.data.GameData gameData =
                                    parseGameDataFromMap(dataMap);
                            
                            System.out.println("Players field: " + (gameData.getPlayers() != null ? gameData.getPlayers().size() + " players" : "null"));
                            
                            // Update UI on main thread
                            runOnUiThread(() -> {
                                // Validate game data before updating UI
                                if (gameData.getPlayers() != null && !gameData.getPlayers().isEmpty()) {
                                    // Check if we're in edit mode (though listener should not be active in edit mode)
                                    Boolean isEditMode = viewModel.getEditAccessGranted().getValue();
                                    
                                    if (isEditMode != null && isEditMode) {
                                        // EDIT MODE: Smart update based on what changed
                                        com.example.rummypulse.data.GameData currentGameData = viewModel.getGameData().getValue();
                                        
                                        // Check if player list changed (players added/removed)
                                        boolean playerListChanged = hasPlayerListChanged(currentGameData, gameData);
                                        
                                        if (playerListChanged) {
                                            System.out.println("Real-time update in EDIT MODE - player list changed, updating player cards");
                                long revision = documentSnapshot.getLong("revision") == null
                                        ? 0L
                                        : documentSnapshot.getLong("revision");
                                if (!viewModel.updateGameDataFromSnapshot(
                                        gameData, revision)) {
                                    return;
                                }
                                            generatePlayerCards(gameData);
                                            updatePlayersInfo(gameData);
                                            updateStandings(gameData);
                                            updateStandingsInfo(gameData);
                                            updateGameInfoHeader(gameData);
                                            
                                            // Check if game is completed and announce results
                                            announceGameCompletion(gameData);
                                            
                                            ModernToast.info(this, "Player list updated");
                                        } else {
                                            // Only scores changed - preserve input fields, update standings only
                                            System.out.println("Real-time update in EDIT MODE - scores changed only, updating standings, preserving input fields");
                                            
                                            // Update ViewModel with fresh scores (but keep same player list structure)
                                            if (currentGameData != null) {
                                                // Merge fresh scores into current gameData
                                                java.util.List<com.example.rummypulse.data.Player> currentPlayers = currentGameData.getPlayers();
                                                java.util.List<com.example.rummypulse.data.Player> freshPlayers = gameData.getPlayers();
                                                
                                                if (currentPlayers != null && freshPlayers != null && currentPlayers.size() == freshPlayers.size()) {
                                                    // Update scores for existing players
                                                    for (int i = 0; i < currentPlayers.size() && i < freshPlayers.size(); i++) {
                                                        com.example.rummypulse.data.Player currentPlayer = currentPlayers.get(i);
                                                        com.example.rummypulse.data.Player freshPlayer = freshPlayers.get(i);
                                                        
                                                        // Only update scores if player matches (by name or userId)
                                                        if (currentPlayer.getName().equals(freshPlayer.getName()) ||
                                                            (currentPlayer.getUserId() != null && currentPlayer.getUserId().equals(freshPlayer.getUserId()))) {
                                                            currentPlayer.setScores(freshPlayer.getScores());
                                                        }
                                                    }
                                                    
                                                    // Update other fields
                                                    currentGameData.setGamePointFactor(gameData.getGamePointFactor());
                                                    currentGameData.setBoardAdjustmentPercent(gameData.getBoardAdjustmentPercent());
                                                    currentGameData.setNumPlayers(gameData.getNumPlayers());
                                                    
                                                    // Update ViewModel
                                                    viewModel.updateGameData(currentGameData);
                                                }
                                            }
                                            
                                            // Update standings and other read-only displays
                                            com.example.rummypulse.data.GameData merged = viewModel.getGameData().getValue();
                                            if (merged != null) {
                                                refreshAllPlayerTotalScores(merged);
                                                updateScoreEntryButtonsVisibility(merged);
                                            }
                                            updateStandings(gameData);
                                            updateStandingsInfo(gameData);
                                            updateGameInfoHeader(gameData);
                                            
                                            // Check if game is completed and announce results
                                            announceGameCompletion(gameData);
                                        }
                                    } else {
                                        // VIEW MODE: Update everything including player cards
                                        System.out.println("Real-time update in VIEW MODE - updating all UI elements");
                                        viewModel.updateGameData(gameData);
                                        updateViewMode(gameData);
                                        updateStandings(gameData);
                                        updateStandingsInfo(gameData);
                                        updatePlayersInfo(gameData);
                                        updateGameInfoHeader(gameData);
                                        
                                        // Announce score changes in view mode
                                        announceScoreChangesInViewMode(gameData);
                                        
                                        // Check if game is completed and announce results
                                        announceGameCompletion(gameData);
                                    }
                                } else {
                                    System.err.println("Real-time update received but players data is null or empty");
                                }
                            });
                        } else {
                            System.err.println("Data field is not a Map or is null");
                        }
                    } catch (Exception e) {
                        System.err.println("Error parsing game data");
                    }
                } else {
                    System.out.println("Game document does not exist");
                }
            });
    }
    
    /**
     * Setup network monitoring to track connectivity and update status indicator
     */
    private void setupNetworkMonitoring() {
        android.net.ConnectivityManager connectivityManager = 
            (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        
        if (connectivityManager == null) {
            return;
        }
        
        final android.net.Network networkAtRegistration = connectivityManager.getActiveNetwork();
        networkCallback = new android.net.ConnectivityManager.NetworkCallback() {
            private boolean firstCallbackHandled;

            @Override
            public void onAvailable(android.net.Network network) {
                // Registration reports the current network at once; the initial join already
                // loads fresh data, so only a later network counts as a reconnect.
                boolean alreadyConnected = !firstCallbackHandled
                        && network.equals(networkAtRegistration);
                firstCallbackHandled = true;
                runOnUiThread(() -> {
                    isConnected = true;
                    updateNetworkStatus(true);
                    if (!alreadyConnected) {
                        attemptReconnect();
                    }
                });
            }

            @Override
            public void onLost(android.net.Network network) {
                firstCallbackHandled = true;
                runOnUiThread(() -> {
                    isConnected = false;
                    updateNetworkStatus(false);
                });
            }
        };

        connectivityManager.registerDefaultNetworkCallback(networkCallback);
        
        // Initial status check
        updateNetworkStatus(isNetworkAvailable());
    }
    
    /**
     * Check if network is currently available
     */
    private boolean isNetworkAvailable() {
        android.net.ConnectivityManager connectivityManager = 
            (android.net.ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        
        if (connectivityManager == null) {
            return false;
        }
        
        android.net.Network network = connectivityManager.getActiveNetwork();
        if (network == null) return false;

        android.net.NetworkCapabilities capabilities =
            connectivityManager.getNetworkCapabilities(network);
        return capabilities != null &&
               (capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ||
                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ||
                capabilities.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET));
    }
    
    /**
     * Update online/offline indicators based on network status
     * @param connected Current network connection status
     */
    private void updateOnlineOfflineIndicators(boolean connected) {
        if (binding == null) {
            return;
        }
        binding.editOnlineIndicator.setVisibility(View.GONE);
        binding.editOfflineIndicator.setVisibility(View.GONE);
    }
    
    /**
     * Update online/offline indicators - convenience method that checks network status
     */
    private void updateOnlineOfflineIndicators() {
        updateOnlineOfflineIndicators(isNetworkAvailable());
    }
    
    /**
     * Update network status indicator UI
     */
    private void updateNetworkStatus(boolean connected) {
        if (binding.networkStatusIndicator == null) {
            return;
        }
        
        View statusDot = binding.statusDot;
        TextView statusText = binding.statusText;
        LinearLayout statusIndicator = binding.networkStatusIndicator;
        
        if (connected) {
            statusText.setText(getString(R.string.network_status_online));
            statusText.setTextColor(ContextCompat.getColor(this, R.color.view_mint));
            if (statusDot != null) {
                statusDot.setBackgroundResource(R.drawable.status_dot);
                android.graphics.drawable.GradientDrawable drawable = 
                    (android.graphics.drawable.GradientDrawable) statusDot.getBackground();
                drawable.setColor(ContextCompat.getColor(this, R.color.view_mint));
            }
            statusIndicator.setBackgroundResource(R.drawable.bg_view_live_badge);
            
            // Update online/offline indicators for edit mode
            runOnUiThread(() -> {
                Boolean editAccess = viewModel.getEditAccessGranted().getValue();
                if (editAccess != null && editAccess) {
                    updateOnlineOfflineIndicators(connected);
                }
            });
        } else {
            // Show "Offline" status
            statusText.setText(getString(R.string.network_status_offline));
            statusText.setTextColor(ContextCompat.getColor(this, R.color.view_coral));
            if (statusDot != null) {
                statusDot.setBackgroundResource(R.drawable.status_dot);
                android.graphics.drawable.GradientDrawable drawable = 
                    (android.graphics.drawable.GradientDrawable) statusDot.getBackground();
                drawable.setColor(ContextCompat.getColor(this, R.color.view_coral));
            }
            statusIndicator.setBackgroundResource(R.drawable.bg_edit_offline_badge);
            
            // Update online/offline indicators for edit mode
            runOnUiThread(() -> {
                Boolean editAccess = viewModel.getEditAccessGranted().getValue();
                if (editAccess != null && editAccess) {
                    updateOnlineOfflineIndicators(connected);
                }
            });
        }
    }
    
    /**
     * Attempt to reconnect Firebase listener when network is restored
     */
    private void attemptReconnect() {
        if (currentGameId == null) {
            return;
        }
        
        System.out.println("Network restored, attempting to reconnect and refresh data...");
        
        // Remove old listener if exists
        if (gameDataListener != null) {
            gameDataListener.remove();
            gameDataListener = null;
        }
        
        // Wait a bit before reconnecting to ensure network is stable
        reconnectHandler.postDelayed(() -> {
            if (isConnected && isNetworkAvailable()) {
                // Only reconnect listener in view mode (not in edit mode)
                Boolean editAccess = viewModel.getEditAccessGranted().getValue();
                if (editAccess == null || !editAccess) {
                    // View mode - reconnect listener
                    System.out.println("Reconnecting Firebase game listener (VIEW MODE)");
                    
                    // Force fetch fresh data from server first
                    fetchFreshGameData();
                    
                    // Then setup real-time listener (will not create duplicate if already exists)
                    setupRealtimeListener();
                } else {
                    // Edit mode - validate session then refresh if still valid
                    System.out.println("Network restored in EDIT MODE - validating edit session");
                    checkEditSessionIfNeeded(
                            () -> retryPendingRoundSaves(this::fetchFreshGameData));
                }
                
                // Network status indicator already shows connection state, no need for toast
            }
        }, 1000); // 1 second delay
    }

    private void persistPendingRound(RoundScorePatch patch) {
        if (currentGameId == null || patch == null) {
            return;
        }
        String key = pendingRoundKey(patch);
        String existingValue =
                getSharedPreferences(PENDING_ROUND_PREFERENCES, MODE_PRIVATE)
                        .getString(key, null);
        RoundScorePatch valueToStore = patch;
        if (existingValue != null) {
            try {
                valueToStore = RoundScorePatch.deserialize(existingValue).merge(patch);
            } catch (RuntimeException invalidExisting) {
                valueToStore = patch;
            }
        }
        getSharedPreferences(PENDING_ROUND_PREFERENCES, MODE_PRIVATE)
                .edit()
                .putString(key, valueToStore.serialize())
                .apply();
    }

    private void migrateLegacyPendingRoundsToOperationQueue(
            com.example.rummypulse.data.GameData gameData) {
        if (legacyPendingRoundsMigrationStarted
                || operationRepository == null
                || currentGameId == null
                || gameData == null) {
            return;
        }
        legacyPendingRoundsMigrationStarted = true;
        GameDataSchema.normalize(gameData);
        for (RoundScorePatch patch : loadPendingRounds()) {
            if (patch.getEditGeneration() != viewModel.getActiveEditGeneration()) {
                continue;
            }
            java.util.Map<String, Integer> scores = new java.util.LinkedHashMap<>();
            boolean resolved = true;
            for (RoundScorePatch.Entry entry : patch.getEntries()) {
                String playerId = resolvePendingIdentity(gameData, entry.getIdentity());
                if (playerId == null) {
                    resolved = false;
                    break;
                }
                scores.put(playerId, entry.getScore());
            }
            if (!resolved || scores.isEmpty()) {
                continue;
            }
            operationRepository.enqueue(
                    currentGameId,
                    patch.getEditGeneration(),
                    gameData,
                    GameOperationType.UPDATE_SCORE,
                    null,
                    GameOperationPayload.scores(
                            patch.getRound1Based(), scores, patch.isCorrection()),
                    new GameOperationRepository.Callback() {
                        @Override
                        public void onStored(
                                com.example.rummypulse.data.GameData projected) {
                            removePendingRound(patch);
                            applyingProjectedGameState = true;
                            viewModel.updateGameData(projected);
                            viewModel.markEditedNow();
                        }

                        @Override
                        public void onError(String message) {
                            ModernToast.warning(
                                    JoinGameActivity.this,
                                    "A saved round is still waiting for recovery: " + message);
                        }
                    });
        }
    }

    private String resolvePendingIdentity(
            com.example.rummypulse.data.GameData gameData, String identity) {
        if (identity == null || gameData.getPlayers() == null) {
            return null;
        }
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            if (identity.equals("p:" + player.getPlayerId())
                    || (player.getUserId() != null
                    && identity.equals("u:" + player.getUserId()))
                    || (player.getRandomNumber() != null
                    && identity.equals("r:" + player.getRandomNumber()))
                    || (player.getName() != null
                    && identity.equals("n:" + player.getName()))) {
                return player.getPlayerId();
            }
        }
        return null;
    }

    private void removePendingRound(RoundScorePatch patch) {
        if (currentGameId == null || patch == null) {
            return;
        }
        String key = pendingRoundKey(patch);
        String currentValue =
                getSharedPreferences(PENDING_ROUND_PREFERENCES, MODE_PRIVATE)
                        .getString(key, null);
        // Do not remove a newer correction coalesced while this patch was uploading.
        if (currentValue != null && !currentValue.equals(patch.serialize())) {
            return;
        }
        getSharedPreferences(PENDING_ROUND_PREFERENCES, MODE_PRIVATE)
                .edit()
                .remove(key)
                .apply();
    }

    private String pendingRoundKey(RoundScorePatch patch) {
        return currentGameId + "_g" + patch.getEditGeneration()
                + "_r" + patch.getRound1Based();
    }

    private List<RoundScorePatch> loadPendingRounds() {
        List<RoundScorePatch> pending = new ArrayList<>();
        if (currentGameId == null) {
            return pending;
        }
        String prefix = currentGameId + "_";
        Map<String, ?> stored =
                getSharedPreferences(PENDING_ROUND_PREFERENCES, MODE_PRIVATE).getAll();
        for (Map.Entry<String, ?> entry : stored.entrySet()) {
            if (!entry.getKey().startsWith(prefix)
                    || !(entry.getValue() instanceof String)) {
                continue;
            }
            try {
                pending.add(RoundScorePatch.deserialize((String) entry.getValue()));
            } catch (RuntimeException invalid) {
                getSharedPreferences(PENDING_ROUND_PREFERENCES, MODE_PRIVATE)
                        .edit()
                        .remove(entry.getKey())
                        .apply();
            }
        }
        pending.sort(Comparator.comparingInt(RoundScorePatch::getRound1Based));
        return pending;
    }

    private com.example.rummypulse.data.GameData applyPendingRoundsToCopy(
            com.example.rummypulse.data.GameData source) {
        com.example.rummypulse.data.GameData result = source;
        long activeGeneration = viewModel.getActiveEditGeneration();
        boolean changed = false;
        for (RoundScorePatch patch : loadPendingRounds()) {
            if (patch.getEditGeneration() != activeGeneration) {
                continue;
            }
            try {
                result = patch.applyToLatest(result);
                changed = true;
            } catch (RuntimeException conflict) {
                ModernToast.warning(this, conflict.getMessage());
            }
        }
        return changed ? result : source;
    }

    private void retryPendingRoundSaves(Runnable afterSync) {
        if (legacyPendingRoundsMigrationStarted) {
            if (afterSync != null) {
                afterSync.run();
            }
            return;
        }
        if (pendingRoundSyncInProgress) {
            if (afterSync != null) {
                pendingRoundAfterSync = afterSync;
            }
            return;
        }
        if (!isNetworkAvailable() || viewModel == null || currentGameId == null
                || !Boolean.TRUE.equals(viewModel.getEditAccessGranted().getValue())) {
            if (afterSync != null) {
                afterSync.run();
            }
            return;
        }
        long activeGeneration = viewModel.getActiveEditGeneration();
        List<RoundScorePatch> currentSession = new ArrayList<>();
        boolean hasOlderSession = false;
        for (RoundScorePatch patch : loadPendingRounds()) {
            if (patch.getEditGeneration() == activeGeneration) {
                currentSession.add(patch);
            } else {
                hasOlderSession = true;
            }
        }
        if (hasOlderSession) {
            ModernToast.warning(this, getString(R.string.pending_round_edit_access_changed));
        }
        if (currentSession.isEmpty()) {
            if (afterSync != null) {
                afterSync.run();
            }
            return;
        }
        pendingRoundSyncInProgress = true;
        retryPendingRoundAtIndex(currentSession, 0, afterSync);
    }

    private void retryPendingRoundAtIndex(List<RoundScorePatch> pending, int index,
            Runnable afterSync) {
        if (index >= pending.size()) {
            pendingRoundSyncInProgress = false;
            Runnable completion = afterSync != null ? afterSync : pendingRoundAfterSync;
            pendingRoundAfterSync = null;
            // Pick up rounds completed while this serial batch was uploading.
            retryPendingRoundSaves(completion);
            return;
        }
        RoundScorePatch patch = pending.get(index);
        viewModel.saveCompletedRoundAtomically(
                currentGameId, patch, new JoinGameViewModel.RoundSaveCallback() {
                    @Override
                    public void onSuccess() {
                        removePendingRound(patch);
                        retryPendingRoundAtIndex(pending, index + 1, afterSync);
                    }

                    @Override
                    public void onSavedOffline() {
                        // Keep the durable record; the next connectivity callback retries it.
                        pendingRoundSyncInProgress = false;
                        pendingRoundAfterSync = null;
                    }

                    @Override
                    public void onError(String message) {
                        pendingRoundSyncInProgress = false;
                        ModernToast.warning(JoinGameActivity.this,
                                getString(R.string.pending_round_sync_conflict, message));
                        Runnable completion =
                                afterSync != null ? afterSync : pendingRoundAfterSync;
                        pendingRoundAfterSync = null;
                        if (completion != null) {
                            completion.run();
                        }
                    }
                });
    }
    
    /**
     * Checks if the player list has changed (players added or removed)
     * Compares current local gameData with incoming fresh gameData
     */
    private boolean hasPlayerListChanged(com.example.rummypulse.data.GameData currentData, com.example.rummypulse.data.GameData freshData) {
        if (currentData == null || freshData == null) {
            return true; // If either is null, consider it changed
        }
        
        java.util.List<com.example.rummypulse.data.Player> currentPlayers = currentData.getPlayers();
        java.util.List<com.example.rummypulse.data.Player> freshPlayers = freshData.getPlayers();
        
        if (currentPlayers == null || freshPlayers == null) {
            return true;
        }
        
        // Check if player count changed
        if (currentPlayers.size() != freshPlayers.size()) {
            System.out.println("Player list changed: count " + currentPlayers.size() + " -> " + freshPlayers.size());
            return true;
        }
        
        // Check if any players were added/removed by comparing userId and name combinations
        // Create sets of player identifiers for comparison
        java.util.Set<String> currentPlayerIds = new java.util.HashSet<>();
        for (com.example.rummypulse.data.Player player : currentPlayers) {
            String identifier = !TextUtils.isEmpty(player.getPlayerId())
                    ? player.getPlayerId()
                    : (player.getUserId() != null ? player.getUserId() : "")
                            + "|" + player.getName();
            currentPlayerIds.add(identifier);
        }
        
        java.util.Set<String> freshPlayerIds = new java.util.HashSet<>();
        for (com.example.rummypulse.data.Player player : freshPlayers) {
            String identifier = !TextUtils.isEmpty(player.getPlayerId())
                    ? player.getPlayerId()
                    : (player.getUserId() != null ? player.getUserId() : "")
                            + "|" + player.getName();
            freshPlayerIds.add(identifier);
        }
        
        // If sets don't match, players were added/removed
        boolean changed = !currentPlayerIds.equals(freshPlayerIds);
        if (changed) {
            System.out.println("Player list changed: players added or removed");
        }
        return changed;
    }
    
    /**
     * Force fetch fresh game data from server (not cache) when network reconnects
     */
    private void fetchFreshGameData() {
        if (currentGameId == null) {
            return;
        }
        
        System.out.println("Fetching fresh game data from server...");
        
        com.google.firebase.firestore.FirebaseFirestore db = com.google.firebase.firestore.FirebaseFirestore.getInstance();
        db.collection(FirestoreCollections.GAME_DATA)
            .document(currentGameId)
            .get(com.google.firebase.firestore.Source.SERVER) // Force server fetch, not cache
            .addOnSuccessListener(documentSnapshot -> {
                if (documentSnapshot != null && documentSnapshot.exists()) {
                    System.out.println("Fresh data fetched from server successfully");
                    try {
                        Object dataField = documentSnapshot.get("data");
                        if (dataField instanceof java.util.Map) {
                            @SuppressWarnings("unchecked")
                            java.util.Map<String, Object> dataMap = (java.util.Map<String, Object>) dataField;
                            
                            // Convert to GameData object (same logic as in listener)
                            com.example.rummypulse.data.GameData gameData = parseGameDataFromMap(dataMap);
                            
                            // Update UI with fresh data
                            runOnUiThread(() -> {
                                if (gameData != null && gameData.getPlayers() != null && !gameData.getPlayers().isEmpty()) {
                                    System.out.println("Updating UI with fresh server data");
                                    viewModel.applyServerEditTime(documentSnapshot);
                                    long revision =
                                            documentSnapshot.getLong("revision") == null
                                                    ? 0L
                                                    : documentSnapshot.getLong("revision");
                                    viewModel.updateGameDataFromSnapshot(
                                            gameData, revision);
                                    updateStandings(gameData);
                                    updateStandingsInfo(gameData);
                                    updatePlayersInfo(gameData);
                                    updateGameInfoHeader(gameData);
                                }
                            });
                        }
                    } catch (Exception e) {
                        System.err.println("Error parsing fresh game data");
                    }
                } else {
                    System.err.println("Fresh data fetch: document does not exist");
                }
            })
            .addOnFailureListener(e -> {
                System.err.println("Failed to fetch fresh data from server");
            });
    }
    
    /**
     * Parse game data from Firestore map
     */
    private com.example.rummypulse.data.GameData parseGameDataFromMap(java.util.Map<String, Object> dataMap) {
        try {
            com.example.rummypulse.data.GameData gameData = new com.example.rummypulse.data.GameData();
            
            // Map basic fields
            if (dataMap.get("numPlayers") instanceof Number) {
                gameData.setNumPlayers(((Number) dataMap.get("numPlayers")).intValue());
            }
            if (dataMap.get("gamePointFactor") instanceof Number) {
                gameData.setGamePointFactor(((Number) dataMap.get("gamePointFactor")).doubleValue());
            }
            if (dataMap.get("boardAdjustmentPercent") instanceof Number) {
                gameData.setBoardAdjustmentPercent(((Number) dataMap.get("boardAdjustmentPercent")).doubleValue());
            }
            if (dataMap.get("schemaVersion") instanceof Number) {
                gameData.setSchemaVersion(
                        ((Number) dataMap.get("schemaVersion")).intValue());
            }

            java.util.List<com.example.rummypulse.data.Player> players =
                    new java.util.ArrayList<>();
            Object playersByIdField = dataMap.get("playersById");
            Object orderField = dataMap.get("playerOrder");
            if (playersByIdField instanceof java.util.Map
                    && orderField instanceof java.util.List) {
                @SuppressWarnings("unchecked")
                java.util.Map<String, Object> playersById =
                        (java.util.Map<String, Object>) playersByIdField;
                for (Object orderedId : (java.util.List<?>) orderField) {
                    if (!(orderedId instanceof String)
                            || !(playersById.get(orderedId) instanceof java.util.Map)) {
                        continue;
                    }
                    @SuppressWarnings("unchecked")
                    java.util.Map<String, Object> playerMap =
                            (java.util.Map<String, Object>) playersById.get(orderedId);
                    com.example.rummypulse.data.Player player =
                            parsePlayerFromMap(playerMap);
                    if (TextUtils.isEmpty(player.getPlayerId())) {
                        player.setPlayerId((String) orderedId);
                    }
                    players.add(player);
                }
            } else if (dataMap.get("players") instanceof java.util.List) {
                Object playersField = dataMap.get("players");
                @SuppressWarnings("unchecked")
                java.util.List<java.util.Map<String, Object>> playersMapList = (java.util.List<java.util.Map<String, Object>>) playersField;
                for (java.util.Map<String, Object> playerMap : playersMapList) {
                    players.add(parsePlayerFromMap(playerMap));
                }
            }
            gameData.setPlayers(players);
            GameDataSchema.normalize(gameData);
            return gameData;
        } catch (Exception e) {
            System.err.println("Error parsing game data map");
            return null;
        }
    }

    private com.example.rummypulse.data.Player parsePlayerFromMap(
            java.util.Map<String, Object> playerMap) {
        com.example.rummypulse.data.Player player =
                new com.example.rummypulse.data.Player();
        if (playerMap.get("playerId") instanceof String) {
            player.setPlayerId((String) playerMap.get("playerId"));
        }
        if (playerMap.get("name") instanceof String) {
            player.setName((String) playerMap.get("name"));
        }
        if (playerMap.get("randomNumber") instanceof Number) {
            player.setRandomNumber(
                    ((Number) playerMap.get("randomNumber")).intValue());
        }
        player.setUserId(playerMap.get("userId") instanceof String
                ? (String) playerMap.get("userId")
                : null);
        player.setIsCreator(playerMap.get("isCreator") instanceof Boolean
                ? (Boolean) playerMap.get("isCreator")
                : null);
        player.setMidGameJoinActiveRound(
                playerMap.get("midGameJoinActiveRound") instanceof Number
                        ? ((Number) playerMap.get("midGameJoinActiveRound")).intValue()
                        : null);
        java.util.List<Integer> scores = new java.util.ArrayList<>();
        if (playerMap.get("scores") instanceof java.util.List) {
            for (Object score : (java.util.List<?>) playerMap.get("scores")) {
                scores.add(score instanceof Number ? ((Number) score).intValue() : -1);
            }
        }
        player.setScores(scores);
        return player;
    }

    // Helper class for standings
    private void shareStandingsToWhatsApp() {
        com.example.rummypulse.data.GameData gameData = viewModel.getGameData().getValue();
        
        if (gameData == null) {
            ModernToast.error(this, getString(R.string.share_game_points_no_data));
            return;
        }
        
        // Format the standings data as text
        String shareText = formatStandingsText(gameData);
        
        // Create share intent
        Intent shareIntent = new Intent(Intent.ACTION_SEND);
        shareIntent.setType("text/plain");
        shareIntent.putExtra(Intent.EXTRA_TEXT, shareText);
        
        // Create chooser to allow user to select WhatsApp or other apps
        Intent chooserIntent = Intent.createChooser(
                shareIntent, getString(R.string.share_game_points_chooser));
        
        try {
            startActivity(chooserIntent);
        } catch (android.content.ActivityNotFoundException e) {
            ModernToast.error(this, getString(R.string.share_game_points_no_handler));
        }
    }
    
    private String formatStandingsText(com.example.rummypulse.data.GameData gameData) {
        StringBuilder text = new StringBuilder();
        
        // Add game header
        text.append(getString(R.string.share_game_points_header)).append("\n");
        // Calculate standings
        java.util.List<PlayerStanding> standings = calculateStandings(gameData);
        
        // Calculate total boardAdjustment
        double totalBoardPoints = 0;
        for (PlayerStanding standing : standings) {
            totalBoardPoints += standing.boardAdjustmentPoints;
        }
        
        // Add game info
        if (currentGameId != null) {
            text.append(getString(R.string.share_game_id_line, currentGameId)).append("\n");
        }
        text.append(getString(R.string.share_players_line, gameData.getNumPlayers())).append("\n");
        text.append(getString(
                R.string.share_game_point_factor_line,
                formatGamePointFactor(gameData.getGamePointFactor()))).append("\n");
        text.append(getString(
                R.string.share_board_adjustment_line,
                String.format(Locale.getDefault(), "%.0f%%", gameData.getBoardAdjustmentPercent())))
                .append("\n");
        text.append(getString(
                R.string.share_board_points_line,
                String.format(Locale.getDefault(), "%.0f GP", totalBoardPoints))).append("\n");
        text.append("━━━━━━━━━━━━━━━━━━━━━━\n");
        
        // Sort by total score (ascending - lower is better)
        standings.sort((a, b) -> Integer.compare(a.totalScore, b.totalScore));
        
        // Add standings header
        text.append(getString(R.string.share_standings_title)).append("\n");
        
        // Add each player's standing (compact format)
        for (int i = 0; i < standings.size(); i++) {
            PlayerStanding standing = standings.get(i);
            
            // Rank emoji
            String rankEmoji;
            if (i == 0) rankEmoji = "🥇";
            else if (i == 1) rankEmoji = "🥈";
            else if (i == 2) rankEmoji = "🥉";
            else rankEmoji = String.valueOf(i + 1) + ".";
            
            text.append(getString(
                    R.string.share_player_score_line,
                    rankEmoji,
                    standing.player.getName(),
                    standing.totalScore));
            if (shouldShowStandingAmountForPlayer(gameData, standing.player)) {
                text.append(getString(
                        R.string.share_player_game_points_suffix,
                        String.format(Locale.getDefault(), "%+.0f GP", standing.finalGamePoints)));
            }
            text.append("\n");
        }
        
        text.append("━━━━━━━━━━━━━━━━━━━━━━\n");
        text.append(getString(R.string.share_game_points_footer)).append("\n");
        
        return text.toString();
    }
    
    private java.util.List<PlayerStanding> calculateStandings(com.example.rummypulse.data.GameData gameData) {
        java.util.List<PlayerStanding> standings = new java.util.ArrayList<>();
        // First pass: collect all scores
        for (com.example.rummypulse.data.Player player : gameData.getPlayers()) {
            int totalScore = 0;
            
            // Get scores from game data
            if (player.getScores() != null) {
                for (Integer score : player.getScores()) {
                    if (score != null && score > 0) {
                        totalScore += score;
                    }
                }
            }
            
            PlayerStanding standing = new PlayerStanding();
            standing.player = player;
            standing.totalScore = totalScore;
            standings.add(standing);
        }

        GamePointsCalculator.Result gamePoints = calculateGamePoints(gameData);
        for (int i = 0; i < standings.size(); i++) {
            PlayerStanding standing = standings.get(i);
            GamePointsCalculator.PlayerGamePoints playerPoints =
                    gamePoints.getPlayerResults().get(i);
            standing.baseGamePoints = playerPoints.getBaseGamePoints();
            standing.boardAdjustmentPoints = playerPoints.getBoardAdjustmentPoints();
            standing.finalGamePoints = playerPoints.getFinalGamePoints();
        }
        
        return standings;
    }
    
    private static class PlayerStanding {
        com.example.rummypulse.data.Player player;
        int rank;
        int totalScore;
        double baseGamePoints;
        double boardAdjustmentPoints;
        double finalGamePoints;
    }
}
