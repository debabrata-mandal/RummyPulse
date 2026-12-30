package com.example.rummypulse.ui.dashboard;

import android.animation.ValueAnimator;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.inputmethod.EditorInfo;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import android.annotation.SuppressLint;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Observer;
import androidx.lifecycle.ViewModelProvider;
import androidx.navigation.fragment.NavHostFragment;
import androidx.transition.AutoTransition;
import androidx.transition.TransitionManager;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.example.rummypulse.JoinGameActivity;
import com.example.rummypulse.R;
import com.example.rummypulse.data.GameDefaults;
import com.example.rummypulse.data.GameDefaultsRepository;
import com.example.rummypulse.data.PlayerStats;
import com.example.rummypulse.databinding.FragmentDashboardBinding;
import com.example.rummypulse.service.GroqGameNameService;
import com.example.rummypulse.ui.home.GameItem;
import com.example.rummypulse.ui.playerranking.PlayerRankingFragment;
import com.example.rummypulse.utils.ChristmasJinglePlayer;
import com.example.rummypulse.utils.DisplayNameUtils;
import com.example.rummypulse.utils.CurrentUserProfileSession;
import com.example.rummypulse.utils.ProfileAvatarBinder;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class DashboardFragment extends Fragment implements DashboardGameAdapter.OnGameJoinListener {

    private FragmentDashboardBinding binding;
    private DashboardViewModel dashboardViewModel;
    private DashboardGameAdapter gameAdapter;
    private DashboardGameAdapter completedGameAdapter;
    private boolean isActiveExpanded = true;
    private boolean isCompletedExpanded = false;
    private boolean isNetworkAvailable = false;
    private boolean hasRealtimeData = false;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;
    private Runnable openCreateDialogNetworkUpdater;
    private PlayerStats latestStats;
    private boolean showLeaderboardAmounts = true;
    private final Map<TextView, ValueAnimator> runningAnimators = new HashMap<>();
    private static final long COUNTER_DURATION_MS = 520L;

    public View onCreateView(@NonNull LayoutInflater inflater,
                             ViewGroup container, Bundle savedInstanceState) {
        dashboardViewModel = new ViewModelProvider(this).get(DashboardViewModel.class);

        binding = FragmentDashboardBinding.inflate(inflater, container, false);
        View root = binding.getRoot();
        refreshProfileHeader();

        setupRecyclerView();
        setupSwipeRefresh();
        setupCollapsibleSections();
        setupConnectivityMonitoring();
        setupCreateGameButton();
        setupPeriodSelector();
        setupScopeSelector();
        observeViewModel();
        updateLiveStatusChip();
        
        return root;
    }

    private void loadPlayerAvatar() {
        String photoUrl = com.example.rummypulse.utils.CurrentUserProfileSession.getPhotoUrl();
        if (photoUrl == null) {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user != null && user.getPhotoUrl() != null) {
                photoUrl = user.getPhotoUrl().toString();
            }
        }
        if (photoUrl == null || getContext() == null) {
            return;
        }
        com.example.rummypulse.utils.ProfileAvatarLoader.loadCircle(
                binding.imagePlayerAvatar,
                photoUrl,
                com.example.rummypulse.utils.CurrentUserProfileSession.getProfileVersion());
    }

    private void refreshProfileHeader() {
        if (binding == null) {
            return;
        }
        binding.textDashboardTitle.setText(buildWelcomeTitle());
        loadPlayerAvatar();
    }

    private void setupPeriodSelector() {
        binding.segmentAllTime.setOnClickListener(
                v -> dashboardViewModel.setSelectedPeriod(StatsPeriod.ALL_TIME));
        binding.segmentThisMonth.setOnClickListener(
                v -> dashboardViewModel.setSelectedPeriod(StatsPeriod.THIS_MONTH));
        binding.segmentLastMonth.setOnClickListener(
                v -> dashboardViewModel.setSelectedPeriod(StatsPeriod.LAST_MONTH));
        binding.segmentThisWeek.setOnClickListener(
                v -> dashboardViewModel.setSelectedPeriod(StatsPeriod.THIS_WEEK));
    }

    private void setupScopeSelector() {
        binding.segmentMyGames.setOnClickListener(
                v -> dashboardViewModel.setShowAllGames(false));
        binding.segmentAllGames.setOnClickListener(
                v -> dashboardViewModel.setShowAllGames(true));
    }

    private void setupRecyclerView() {
        // Setup active games adapter with custom layout manager that doesn't recycle views
        gameAdapter = new DashboardGameAdapter();
        gameAdapter.setOnGameJoinListener(this);
        
        // Use a custom LinearLayoutManager that properly measures all items
        LinearLayoutManager layoutManager = new LinearLayoutManager(getContext()) {
            @Override
            public boolean canScrollVertically() {
                return false; // Disable vertical scrolling in RecyclerView since parent ScrollView handles it
            }
        };
        binding.recyclerViewGames.setLayoutManager(layoutManager);
        binding.recyclerViewGames.setAdapter(gameAdapter);
        
        // Setup completed games adapter with custom layout manager
        completedGameAdapter = new DashboardGameAdapter();
        completedGameAdapter.setIsCompletedGamesAdapter(true);
        completedGameAdapter.setOnGameJoinListener(this);
        
        LinearLayoutManager completedLayoutManager = new LinearLayoutManager(getContext()) {
            @Override
            public boolean canScrollVertically() {
                return false; // Disable vertical scrolling in RecyclerView since parent ScrollView handles it
            }
        };
        binding.recyclerViewCompletedGames.setLayoutManager(completedLayoutManager);
        binding.recyclerViewCompletedGames.setAdapter(completedGameAdapter);
    }

    private void setupSwipeRefresh() {
        binding.swipeRefresh.setOnRefreshListener(() -> {
            hasRealtimeData = false;
            updateLiveStatusChip();
            com.example.rummypulse.utils.ModernToast.progress(getContext(), "🔄 Refreshing active games...");
            dashboardViewModel.loadGames();
            dashboardViewModel.refreshCreatorDashboardRows();
        });
        
        // Set swipe refresh colors
        binding.swipeRefresh.setColorSchemeResources(
                com.example.rummypulse.R.color.accent_blue,
                com.example.rummypulse.R.color.accent_blue_dark,
                com.example.rummypulse.R.color.accent_blue_light
        );
    }

    private void observeViewModel() {
        CurrentUserProfileSession.getChanges().observe(
                getViewLifecycleOwner(), ignored -> refreshProfileHeader());

        binding.textActiveGamesHeader.setText(getString(R.string.dashboard_section_active_games));
        binding.textCompletedGamesHeader.setText(getString(R.string.dashboard_section_completed_games));

        // Observe in-progress games
        dashboardViewModel.getInProgressGames().observe(getViewLifecycleOwner(), games -> {
            gameAdapter.setGameItems(games);
            hasRealtimeData = true;
            int activeCount = games != null ? games.size() : 0;
            binding.textActiveGamesCount.setText(String.valueOf(activeCount));
            binding.textMetricActive.setText(String.valueOf(activeCount));
            binding.textActiveEmpty.setVisibility(activeCount == 0 ? View.VISIBLE : View.GONE);
            updateOverviewTotal();
            updateLiveStatusChip();
            updateEmptyStateVisibility();
            binding.swipeRefresh.setRefreshing(false);
        });

        // Observe completed games
        dashboardViewModel.getCompletedGames().observe(getViewLifecycleOwner(), completedGames -> {
            completedGameAdapter.setGameItems(completedGames);
            hasRealtimeData = true;
            int completedCount = completedGames != null ? completedGames.size() : 0;
            binding.textCompletedGamesCount.setText(String.valueOf(completedCount));
            binding.textMetricCompleted.setText(String.valueOf(completedCount));
            binding.textCompletedEmpty.setVisibility(completedCount == 0 ? View.VISIBLE : View.GONE);
            updateOverviewTotal();
            updateLiveStatusChip();

            // Update empty state visibility based on both active and completed games
            updateEmptyStateVisibility();
        });

        // Performance: one stats document feeds every period, so switching is purely local.
        dashboardViewModel.getPlayerStats().observe(getViewLifecycleOwner(), stats -> {
            latestStats = stats;
            renderPerformance(true);
        });

        dashboardViewModel.getSelectedPeriod().observe(getViewLifecycleOwner(), period -> {
            applyPeriodSelection(period);
            renderPerformance(true);
        });

        dashboardViewModel.getLeaderboard().observe(
                getViewLifecycleOwner(), this::renderLeaderboard);
        dashboardViewModel.getAccountDisplayNames().observe(getViewLifecycleOwner(), names ->
                renderLeaderboard(dashboardViewModel.getLeaderboard().getValue()));
        dashboardViewModel.getPhotoUrlsByUserId().observe(getViewLifecycleOwner(), urls -> {
            gameAdapter.setPhotoUrlByUserId(urls);
            completedGameAdapter.setPhotoUrlByUserId(urls);
            renderLeaderboard(dashboardViewModel.getLeaderboard().getValue());
        });
        dashboardViewModel.getProfileVersionsByUserId().observe(getViewLifecycleOwner(), versions -> {
            gameAdapter.setProfileVersionByUserId(versions);
            completedGameAdapter.setProfileVersionByUserId(versions);
        });

        dashboardViewModel.getShowAllGames().observe(getViewLifecycleOwner(), showAll -> {
            boolean all = Boolean.TRUE.equals(showAll);
            styleSegment(binding.segmentMyGames, !all);
            styleSegment(binding.segmentAllGames, all);
        });

        // Observe game creation event (only for games created by others)
        dashboardViewModel.getGameCreationEvent().observe(getViewLifecycleOwner(), gameCreationData -> {
            if (gameCreationData != null && getContext() != null) {
                android.util.Log.d("DashboardFragment", "Received game creation event");
                
                dashboardViewModel.clearGameCreationEvent();
            }
        });
        
        // Observe new game creation
        dashboardViewModel.getNewGameCreated().observe(getViewLifecycleOwner(), gameId -> {
            if (gameId != null) {
                // Navigate to the newly created game with creator access
                Intent intent = new Intent(getContext(), JoinGameActivity.class);
                intent.putExtra("GAME_ID", gameId);
                intent.putExtra("IS_CREATOR", true); // Flag to indicate creator access
                startActivity(intent);
                
                // Clear the value to prevent re-navigation when returning to dashboard
                dashboardViewModel.clearNewGameCreated();
            }
        });
    }

    private void updateEmptyStateVisibility() {
        boolean hasActiveGames = gameAdapter.getItemCount() > 0;
        boolean hasCompletedGames = completedGameAdapter.getItemCount() > 0;
        
        if (!hasActiveGames && !hasCompletedGames) {
            binding.emptyState.setVisibility(View.VISIBLE);
        } else {
            binding.emptyState.setVisibility(View.GONE);
        }
    }

    private void setupCollapsibleSections() {
        applySectionState(false);
        binding.activeHeaderRow.setOnClickListener(v -> {
            isActiveExpanded = !isActiveExpanded;
            applySectionState(true);
        });
        binding.completedHeaderRow.setOnClickListener(v -> {
            isCompletedExpanded = !isCompletedExpanded;
            applySectionState(true);
        });
    }

    private void updateOverviewTotal() {
        int active = gameAdapter != null ? gameAdapter.getItemCount() : 0;
        int completed = completedGameAdapter != null ? completedGameAdapter.getItemCount() : 0;
        binding.textMetricTotal.setText(String.valueOf(active + completed));
        binding.textScopeSummary.setText(getString(
                R.string.dashboard_scope_summary, active, completed, active + completed));
    }

    private void applyPeriodSelection(StatsPeriod period) {
        StatsPeriod selected = period == null ? StatsPeriod.THIS_MONTH : period;
        styleSegment(binding.segmentAllTime, selected == StatsPeriod.ALL_TIME);
        styleSegment(binding.segmentThisMonth, selected == StatsPeriod.THIS_MONTH);
        styleSegment(binding.segmentLastMonth, selected == StatsPeriod.LAST_MONTH);
        styleSegment(binding.segmentThisWeek, selected == StatsPeriod.THIS_WEEK);
        binding.textPerfNetLabel.setText(selected.getNetLabelRes());
    }

    private void styleSegment(TextView segment, boolean selected) {
        segment.setBackgroundResource(selected
                ? R.drawable.bg_segment_selected
                : R.drawable.bg_segment_unselected);
        segment.setTextColor(ContextCompat.getColor(requireContext(), selected
                ? R.color.text_primary
                : R.color.view_text_secondary));
    }

    /**
     * Renders the selected period. Values are animated from their previous state because switching
     * periods reads no data, so a spinner would be misleading.
     */
    private void renderPerformance(boolean animate) {
        if (binding == null) {
            return;
        }
        boolean showOverview = GameDefaultsRepository.getInstance(requireContext())
                .isShowDashboardOverviewEnabled();
        binding.groupDashboardPerformance.setVisibility(showOverview ? View.VISIBLE : View.GONE);
        if (!showOverview) {
            return;
        }
        StatsPeriod period = dashboardViewModel.getSelectedPeriod().getValue();
        PlayerStats.Bucket bucket = dashboardViewModel.bucketFor(latestStats, period);

        boolean hasGames = bucket.getGames() > 0;
        binding.textPerfEmpty.setVisibility(hasGames ? View.GONE : View.VISIBLE);

        double net = bucket.getFinalGamePoints();
        int netColor = !hasGames || Math.abs(net) < 0.5
                ? R.color.view_text_secondary
                : net > 0 ? R.color.view_mint : R.color.view_coral;
        binding.textPerfNet.setTextColor(ContextCompat.getColor(requireContext(), netColor));

        animateAmount(binding.textPerfNet, net, animate);
        animateCount(binding.textPerfGames, bucket.getGames(), "", animate);
        animateCount(binding.textPerfWins, bucket.getWins(), "", animate);
        animateCount(binding.textPerfWinRate, bucket.winRatePercent(), "%", animate);
    }

    /**
     * Draws every ranked player as one donut, winners first so the ring reads clockwise from the
     * leader. Slice size is the net magnitude; colour carries the direction.
     */
    private void renderLeaderboard(Leaderboard leaderboard) {
        if (binding == null) {
            return;
        }
        GameDefaultsRepository defaults = GameDefaultsRepository.getInstance(requireContext());
        if (!defaults.isShowDashboardLeaderboardEnabled()) {
            binding.cardLeaderboard.setVisibility(View.GONE);
            return;
        }
        binding.cardLeaderboard.setVisibility(View.VISIBLE);
        showLeaderboardAmounts = defaults.isLeaderboardGamePointsVisible();

        Leaderboard board = leaderboard == null ? Leaderboard.empty() : leaderboard;
        boolean empty = board.isEmpty();

        binding.textLeaderboardEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        binding.groupLeaderboardChart.setVisibility(empty ? View.GONE : View.VISIBLE);
        binding.containerLeaderboardLegend.setVisibility(empty ? View.GONE : View.VISIBLE);
        binding.textLeaderboardOpenRanking.setVisibility(empty ? View.GONE : View.VISIBLE);

        // The donut shows only the four extremes, so both it and the hint open the full table.
        View.OnClickListener openRanking = v -> openPlayerRanking();
        binding.groupLeaderboardChart.setOnClickListener(openRanking);
        binding.textLeaderboardOpenRanking.setOnClickListener(openRanking);
        binding.textLeaderboardSummary.setText(empty
                ? ""
                : getResources().getQuantityString(
                        R.plurals.dashboard_leaderboard_summary,
                        board.getRankedPlayers(),
                        board.getRankedPlayers()));
        if (empty) {
            binding.viewLeaderboardDonut.setSlices(new ArrayList<>());
            binding.containerLeaderboardLegend.removeAllViews();
            return;
        }

        List<LeaderboardEntry> entries = new ArrayList<>(board.getTop());
        entries.addAll(board.getBottom());
        int[] colors = sliceColorsFor(board);

        List<LeaderboardDonutView.Slice> slices = new ArrayList<>(entries.size());
        for (int i = 0; i < entries.size(); i++) {
            LeaderboardEntry entry = entries.get(i);
            slices.add(new LeaderboardDonutView.Slice(
                    (float) Math.abs(entry.getFinalGamePoints()),
                    colors[i],
                    // Amounts live on the ring; withholding them leaves the arcs unlabelled.
                    showLeaderboardAmounts ? formatSignedAmount(entry.getFinalGamePoints()) : null));
        }
        binding.viewLeaderboardDonut.setSlices(slices);

        LeaderboardEntry leader = entries.get(0);
        String leaderName = fullAccountName(leader.getUserId(), leader.getDisplayName());
        bindLeaderboardCenter(leader, leaderName);
        bindLeaderboardLegend(entries, colors);
    }

    private void bindLeaderboardCenter(LeaderboardEntry leader, String leaderName) {
        binding.textLeaderboardCenterName.setText(leaderName);

        Map<String, String> photoUrls = dashboardViewModel.getPhotoUrlsByUserId().getValue();
        String photoUrl = null;
        if (leader.getUserId() != null && photoUrls != null) {
            String resolved = photoUrls.get(leader.getUserId());
            if (resolved != null && !resolved.trim().isEmpty()) {
                photoUrl = resolved.trim();
            }
        }

        long profileVersion = 0L;
        Map<String, Long> profileVersions =
                dashboardViewModel.getProfileVersionsByUserId().getValue();
        if (leader.getUserId() != null && profileVersions != null) {
            Long version = profileVersions.get(leader.getUserId());
            profileVersion = version != null ? version : 0L;
        }

        if (photoUrl != null) {
            binding.leaderboardCenterScrim.setVisibility(View.VISIBLE);
            applyLeaderboardCenterTextStyle(true);
            ProfileAvatarBinder.bindWithPhotoUrl(
                    binding.leaderboardCenterContent,
                    binding.imageLeaderboardCenterAvatar,
                    binding.textLeaderboardCenterAvatar,
                    leaderName,
                    photoUrl,
                    profileVersion,
                    ColorStateList.valueOf(ContextCompat.getColor(
                            requireContext(), R.color.leaderboard_slice_win_1)),
                    true,
                    null,
                    () -> {
                        binding.leaderboardCenterScrim.setVisibility(View.GONE);
                        applyLeaderboardCenterTextStyle(false);
                    });
            return;
        }

        com.bumptech.glide.Glide.with(this).clear(binding.imageLeaderboardCenterAvatar);
        binding.imageLeaderboardCenterAvatar.setVisibility(View.GONE);
        binding.textLeaderboardCenterAvatar.setVisibility(View.VISIBLE);
        binding.textLeaderboardCenterAvatar.setText(
                DisplayNameUtils.initials(leaderName));
        binding.textLeaderboardCenterAvatar.setBackgroundResource(R.drawable.circle_background);
        binding.textLeaderboardCenterAvatar.setBackgroundTintList(ColorStateList.valueOf(
                ContextCompat.getColor(requireContext(), R.color.leaderboard_slice_win_1)));
        binding.leaderboardCenterScrim.setVisibility(View.GONE);
        applyLeaderboardCenterTextStyle(false);
    }

    private void applyLeaderboardCenterTextStyle(boolean onPhoto) {
        if (onPhoto) {
            binding.textLeaderboardCenterLabel.setTextColor(
                    ContextCompat.getColor(requireContext(), android.R.color.white));
            binding.textLeaderboardCenterName.setTextColor(
                    ContextCompat.getColor(requireContext(), android.R.color.white));
            binding.textLeaderboardCenterLabel.setShadowLayer(3f, 0f, 1f, Color.BLACK);
            binding.textLeaderboardCenterName.setShadowLayer(4f, 0f, 1f, Color.BLACK);
            return;
        }
        binding.textLeaderboardCenterLabel.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.view_text_secondary));
        binding.textLeaderboardCenterName.setTextColor(
                ContextCompat.getColor(requireContext(), R.color.text_primary));
        binding.textLeaderboardCenterLabel.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT);
        binding.textLeaderboardCenterName.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT);
    }

    @Nullable
    private String fullAccountName(@Nullable String userId, @Nullable String fallback) {
        Map<String, String> accountNames = dashboardViewModel.getAccountDisplayNames().getValue();
        if (userId != null && accountNames != null) {
            String fullName = accountNames.get(userId);
            if (fullName != null && !fullName.trim().isEmpty()) {
                return fullName.trim();
            }
        }
        return fallback == null ? "" : fallback;
    }

    /** Opens the full ranking on the period the dashboard is currently showing. */
    private void openPlayerRanking() {
        StatsPeriod period = dashboardViewModel.getSelectedPeriod().getValue();
        Bundle args = new Bundle();
        args.putString(
                PlayerRankingFragment.ARG_PERIOD,
                (period == null ? StatsPeriod.THIS_MONTH : period).name());
        NavHostFragment.findNavController(this).navigate(R.id.nav_player_ranking, args);
    }

    /** Greens for the winning slices, reds for the losing ones, brightest at each extreme. */
    private int[] sliceColorsFor(Leaderboard board) {
        int[] winColors = {
                ContextCompat.getColor(requireContext(), R.color.leaderboard_slice_win_1),
                ContextCompat.getColor(requireContext(), R.color.leaderboard_slice_win_2)};
        int[] lossColors = {
                ContextCompat.getColor(requireContext(), R.color.leaderboard_slice_loss_1),
                ContextCompat.getColor(requireContext(), R.color.leaderboard_slice_loss_2)};

        int topCount = board.getTop().size();
        int bottomCount = board.getBottom().size();
        int[] colors = new int[topCount + bottomCount];
        for (int i = 0; i < topCount; i++) {
            colors[i] = winColors[Math.min(i, winColors.length - 1)];
        }
        for (int i = 0; i < bottomCount; i++) {
            // Last entry is the worst result, so it takes the brightest red.
            int fromEnd = bottomCount - 1 - i;
            colors[topCount + i] = lossColors[Math.max(0, lossColors.length - 1 - fromEnd)];
        }
        return colors;
    }

    /** Two cells per row, so four players stay compact under the ring. */
    private void bindLeaderboardLegend(List<LeaderboardEntry> entries, int[] colors) {
        ViewGroup legend = binding.containerLeaderboardLegend;
        legend.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(legend.getContext());

        LinearLayout row = null;
        for (int i = 0; i < entries.size(); i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(legend.getContext());
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setBaselineAligned(false);
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT);
                rowParams.topMargin = dpToPx(6);
                row.setLayoutParams(rowParams);
                legend.addView(row);
            }
            row.addView(buildLegendCell(inflater, row, entries.get(i), colors[i], i % 2 == 1));
        }

        // An odd count would leave a stretched final cell, so pad the gap.
        if (entries.size() % 2 == 1 && row != null) {
            View filler = new View(legend.getContext());
            filler.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
            row.addView(filler);
        }
    }

    private View buildLegendCell(
            LayoutInflater inflater,
            ViewGroup parent,
            LeaderboardEntry entry,
            int color,
            boolean secondColumn) {
        View cell = inflater.inflate(R.layout.item_leaderboard_legend, parent, false);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (secondColumn) {
            params.leftMargin = dpToPx(6);
        }
        cell.setLayoutParams(params);
        cell.setBackgroundResource(entry.isCurrentUser()
                ? R.drawable.bg_leaderboard_row_self
                : R.drawable.bg_leaderboard_row);

        cell.findViewById(R.id.legend_dot)
                .setBackgroundTintList(ColorStateList.valueOf(color));

        TextView name = cell.findViewById(R.id.legend_name);
        name.setText(entry.isCurrentUser()
                ? getString(R.string.dashboard_leaderboard_legend_you, entry.getDisplayName())
                : entry.getDisplayName());

        ((TextView) cell.findViewById(R.id.legend_detail)).setText(getString(
                R.string.dashboard_leaderboard_legend_detail, entry.getRank()));
        return cell;
    }

    private int dpToPx(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private void animateAmount(TextView target, double value, boolean animate) {
        double from = animate ? parseAmount(target.getText()) : value;
        cancelAnimator(target);
        if (!animate || Math.abs(from - value) < 0.5) {
            target.setText(formatSignedAmount(value));
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat((float) from, (float) value);
        animator.setDuration(COUNTER_DURATION_MS);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a ->
                target.setText(formatSignedAmount((Float) a.getAnimatedValue())));
        runningAnimators.put(target, animator);
        animator.start();
    }

    private void setCountText(TextView target, long value, String suffix) {
        if (suffix.isEmpty()) {
            target.setText(String.valueOf(value));
        } else {
            target.setText(getString(R.string.dashboard_percent_format, value));
        }
    }

    private void animateCount(TextView target, long value, String suffix, boolean animate) {
        long from = animate ? parseCount(target.getText()) : value;
        cancelAnimator(target);
        if (!animate || from == value) {
            setCountText(target, value, suffix);
            return;
        }
        ValueAnimator animator = ValueAnimator.ofInt((int) from, (int) value);
        animator.setDuration(COUNTER_DURATION_MS);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(a ->
                setCountText(target, (Integer) a.getAnimatedValue(), suffix));
        runningAnimators.put(target, animator);
        animator.start();
    }

    private void cancelAnimator(TextView target) {
        ValueAnimator existing = runningAnimators.remove(target);
        if (existing != null) {
            existing.cancel();
        }
    }

    private void cancelAllAnimators() {
        for (ValueAnimator animator : runningAnimators.values()) {
            animator.cancel();
        }
        runningAnimators.clear();
    }

    private static String formatSignedAmount(double value) {
        return LeaderboardAmountFormatter.formatSigned(value);
    }

    private static double parseAmount(CharSequence text) {
        if (text == null) {
            return 0;
        }
        String digits = text.toString().replaceAll("[^0-9-]", "");
        if (digits.isEmpty() || "-".equals(digits)) {
            return 0;
        }
        try {
            return Double.parseDouble(digits);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static long parseCount(CharSequence text) {
        if (text == null) {
            return 0;
        }
        String digits = text.toString().replaceAll("[^0-9]", "");
        if (digits.isEmpty()) {
            return 0;
        }
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private String buildWelcomeTitle() {
        String firstName = DisplayNameUtils.firstName(CurrentUserProfileSession.getProfileName());
        if (!firstName.isEmpty()) {
            return "Welcome " + firstName;
        }
        return "Welcome";
    }

    private void applySectionState(boolean animate) {
        if (animate) {
            AutoTransition transition = new AutoTransition();
            transition.setDuration(220);
            TransitionManager.beginDelayedTransition((ViewGroup) binding.getRoot(), transition);
        }

        binding.activeSectionContent.setVisibility(isActiveExpanded ? View.VISIBLE : View.GONE);
        binding.iconActiveExpand.setImageResource(isActiveExpanded ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);

        binding.completedSectionContent.setVisibility(isCompletedExpanded ? View.VISIBLE : View.GONE);
        binding.iconCompletedExpand.setImageResource(isCompletedExpanded ? R.drawable.ic_expand_less : R.drawable.ic_expand_more);
    }

    private void setupConnectivityMonitoring() {
        connectivityManager = (ConnectivityManager) requireContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        isNetworkAvailable = checkNetworkAvailable();
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                isNetworkAvailable = checkNetworkAvailable();
                if (isAdded()) {
                    requireActivity().runOnUiThread(() -> {
                        updateLiveStatusChip();
                        if (openCreateDialogNetworkUpdater != null) {
                            openCreateDialogNetworkUpdater.run();
                        }
                    });
                }
            }

            @Override
            public void onCapabilitiesChanged(
                    @NonNull Network network,
                    @NonNull NetworkCapabilities networkCapabilities) {
                isNetworkAvailable = checkNetworkAvailable();
                if (isAdded()) {
                    requireActivity().runOnUiThread(() -> {
                        updateLiveStatusChip();
                        if (openCreateDialogNetworkUpdater != null) {
                            openCreateDialogNetworkUpdater.run();
                        }
                    });
                }
            }

            @Override
            public void onLost(@NonNull Network network) {
                isNetworkAvailable = checkNetworkAvailable();
                if (isAdded()) {
                    requireActivity().runOnUiThread(() -> {
                        updateLiveStatusChip();
                        if (openCreateDialogNetworkUpdater != null) {
                            openCreateDialogNetworkUpdater.run();
                        }
                    });
                }
            }
        };
    }

    private boolean checkNetworkAvailable() {
        if (connectivityManager == null) {
            return false;
        }
        Network network = connectivityManager.getActiveNetwork();
        if (network == null) {
            return false;
        }
        NetworkCapabilities capabilities = connectivityManager.getNetworkCapabilities(network);
        return capabilities != null
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
    }

    private void updateLiveStatusChip() {
        if (binding == null) {
            return;
        }

        if (!isNetworkAvailable) {
            binding.textLiveStatus.setText(R.string.dashboard_status_offline);
            binding.textLiveStatus.setBackgroundResource(R.drawable.bg_dashboard_status_offline);
            binding.textLiveStatus.setAlpha(1.0f);
            return;
        }

        if (!hasRealtimeData) {
            binding.textLiveStatus.setText(R.string.dashboard_status_syncing);
            binding.textLiveStatus.setBackgroundResource(R.drawable.bg_dashboard_status_syncing);
            binding.textLiveStatus.setAlpha(1.0f);
            return;
        }

        binding.textLiveStatus.setText(R.string.dashboard_status_live);
        binding.textLiveStatus.setBackgroundResource(R.drawable.bg_dashboard_status_live);
        binding.textLiveStatus.setAlpha(1.0f);
    }

    @Override
    public void onJoinGame(GameItem game, int position, String joinType) {
        if (game.isViewAccessPending()) {
            com.example.rummypulse.utils.ViewAccessDialog.showPending(getContext(), null);
            return;
        }
        if (game.isViewAccessRejected()) {
            com.example.rummypulse.utils.ViewAccessDialog.showRejected(getContext(), null);
            return;
        }

        if ("view".equals(joinType)) {
            com.example.rummypulse.utils.ModernToast.info(getContext(), "👁️ Viewing completed game #" + game.getGameId());
        } else {
            String roleText = "moderator".equals(joinType) ? "Moderator" : "Player";
            String emoji = "moderator".equals(joinType) ? "🛡️" : "👤";
            com.example.rummypulse.utils.ModernToast.info(getContext(), emoji + " Joining game #" + game.getGameId() + " as " + roleText);
        }
        
        // Navigate to JoinGameActivity with the game ID
        Intent intent = new Intent(getContext(), JoinGameActivity.class);
        intent.putExtra("GAME_ID", game.getGameId());
        intent.putExtra("JOIN_TYPE", joinType);
        startActivity(intent);
    }

    private void setupCreateGameButton() {
        binding.fabCreateGame.setOnClickListener(v -> showCreateGameDialog());
    }

    private void showCreateGameDialog() {
        View dialogView = LayoutInflater.from(getContext()).inflate(R.layout.dialog_create_game, null);

        TextInputLayout layoutGameDisplayName = dialogView.findViewById(R.id.layout_game_display_name);
        TextInputEditText editGameDisplayName = dialogView.findViewById(R.id.edit_game_display_name);
        ImageButton btnGenerateGameName = dialogView.findViewById(R.id.btn_generate_game_name);
        TextInputLayout layoutGamePointFactor = dialogView.findViewById(R.id.layout_game_point_factor);
        TextInputEditText editGamePointFactor = dialogView.findViewById(R.id.edit_game_point_factor);
        ImageButton btnPointDecrement = dialogView.findViewById(R.id.btn_game_point_factor_decrement);
        ImageButton btnPointIncrement = dialogView.findViewById(R.id.btn_game_point_factor_increment);
        TextView textBoardAdjustmentPercentDisplay = dialogView.findViewById(R.id.text_board_adjustment_percent_display);
        View layoutCreationStatus = dialogView.findViewById(R.id.layout_creation_status);
        View progressCreation = dialogView.findViewById(R.id.progress_creation);
        TextView textCreationStatus = dialogView.findViewById(R.id.text_creation_status);
        Button btnCancel = dialogView.findViewById(R.id.btn_cancel);
        Button btnCreate = dialogView.findViewById(R.id.btn_create);

        CharSequence defaultGameNameHint = getString(R.string.dialog_game_name_hint);

        AlertDialog dialog = new AlertDialog.Builder(getContext(), R.style.DarkDialogTheme)
                .setView(dialogView)
                .setCancelable(true)
                .create();

        final boolean[] nameGenerationInProgress = {false};
        final boolean[] retryMode = {false};
        final boolean[] successShown = {false};

        dashboardViewModel.resetGameCreationState();

        Runnable renderCreationAvailability = () -> {
            DashboardViewModel.GameCreationState state =
                    dashboardViewModel.getGameCreationState().getValue();
            DashboardViewModel.GameCreationStatus status = state != null
                    ? state.status
                    : DashboardViewModel.GameCreationStatus.IDLE;
            boolean active = status == DashboardViewModel.GameCreationStatus.CREATING
                    || status == DashboardViewModel.GameCreationStatus.RETRY_QUEUED;
            boolean slow = status == DashboardViewModel.GameCreationStatus.SLOW;
            boolean error = status == DashboardViewModel.GameCreationStatus.ERROR;
            retryMode[0] = slow || error;

            if (status == DashboardViewModel.GameCreationStatus.SUCCESS) {
                if (!successShown[0] && isAdded() && getContext() != null) {
                    successShown[0] = true;
                    com.example.rummypulse.utils.ModernToast.success(
                            getContext(), "Game created successfully.");
                    dialog.dismiss();
                }
                return;
            }

            if (active || slow || error) {
                layoutCreationStatus.setVisibility(View.VISIBLE);
                textCreationStatus.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.view_text_secondary));
                textCreationStatus.setText(state != null && state.message != null
                        ? state.message
                        : "Creating game…");
                progressCreation.setVisibility(active ? View.VISIBLE : View.GONE);
            } else if (!isNetworkAvailable) {
                layoutCreationStatus.setVisibility(View.VISIBLE);
                progressCreation.setVisibility(View.GONE);
                textCreationStatus.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.view_coral));
                textCreationStatus.setText(R.string.dialog_create_game_offline);
            } else {
                layoutCreationStatus.setVisibility(View.GONE);
                textCreationStatus.setTextColor(
                        ContextCompat.getColor(requireContext(), R.color.view_text_secondary));
            }

            btnCreate.setText(retryMode[0]
                    ? R.string.dialog_create_game_retry
                    : active
                    ? R.string.dialog_create_game_creating
                    : R.string.dialog_create_game_confirm);
            btnCreate.setEnabled(!active
                    && !nameGenerationInProgress[0]
                    && isNetworkAvailable);
            btnGenerateGameName.setEnabled(!active
                    && !nameGenerationInProgress[0]
                    && isNetworkAvailable
                    && GroqGameNameService.isConfigured());
            btnCancel.setEnabled(!dashboardViewModel.isGameCreationInProgress());
            dialog.setCancelable(!dashboardViewModel.isGameCreationInProgress());
            dialog.setCanceledOnTouchOutside(!dashboardViewModel.isGameCreationInProgress());
        };

        openCreateDialogNetworkUpdater = () -> {
            isNetworkAvailable = checkNetworkAvailable();
            renderCreationAvailability.run();
        };

        Observer<DashboardViewModel.GameCreationState> creationObserver =
                state -> renderCreationAvailability.run();
        dashboardViewModel.getGameCreationState().observe(
                getViewLifecycleOwner(), creationObserver);

        dialog.setOnDismissListener(ignored -> {
            dashboardViewModel.getGameCreationState().removeObserver(creationObserver);
            openCreateDialogNetworkUpdater = null;
            dashboardViewModel.resetGameCreationState();
        });

        btnCancel.setOnClickListener(v -> {
            if (!dashboardViewModel.isGameCreationInProgress()) {
                dialog.dismiss();
            }
        });

        btnGenerateGameName.setOnClickListener(v -> {
            isNetworkAvailable = checkNetworkAvailable();
            if (!isNetworkAvailable) {
                layoutCreationStatus.setVisibility(View.VISIBLE);
                progressCreation.setVisibility(View.GONE);
                textCreationStatus.setText(R.string.dialog_create_game_offline);
                renderCreationAvailability.run();
                return;
            }
            if (!GroqGameNameService.isConfigured()) {
                com.example.rummypulse.utils.ModernToast.error(getContext(),
                        getString(R.string.dialog_game_name_groq_missing));
                return;
            }
            nameGenerationInProgress[0] = true;
            btnGenerateGameName.setEnabled(false);
            layoutGameDisplayName.setHint(getString(R.string.dialog_game_name_generating));
            GroqGameNameService.suggestNameWithRetries(name -> {
                if (!isAdded() || getContext() == null) {
                    return;
                }
                layoutGameDisplayName.setHint(defaultGameNameHint);
                nameGenerationInProgress[0] = false;
                btnGenerateGameName.setEnabled(true);
                if (name != null && !name.isEmpty()) {
                    editGameDisplayName.setText(name);
                } else {
                    com.example.rummypulse.utils.ModernToast.error(getContext(),
                            getString(R.string.dialog_game_name_generate_failed));
                }
                renderCreationAvailability.run();
            });
        });

        if (GroqGameNameService.isConfigured() && isNetworkAvailable) {
            nameGenerationInProgress[0] = true;
            btnCreate.setEnabled(false);
            btnGenerateGameName.setEnabled(false);
            layoutGameDisplayName.setHint(getString(R.string.dialog_game_name_generating));
            GroqGameNameService.suggestNameWithRetries(name -> {
                if (!isAdded() || getContext() == null) {
                    return;
                }
                layoutGameDisplayName.setHint(defaultGameNameHint);
                nameGenerationInProgress[0] = false;
                if (name != null && !name.isEmpty()) {
                    editGameDisplayName.setText(name);
                }
                btnCreate.setEnabled(true);
                btnGenerateGameName.setEnabled(true);
                renderCreationAvailability.run();
            });
        } else {
            editGameDisplayName.setText("");
        }

        GameDefaultsRepository defaultsRepo = GameDefaultsRepository.getInstance(requireContext());
        GameDefaults gd = defaultsRepo.getCachedResolved();
        final double[] gamePointFactorState = {clampGamePointFactor(gd.getDefaultGamePointFactor())};
        final double[] boardAdjustmentFromDefaults = {clampBoardAdjustmentPercentForCreateGame(gd.getDefaultBoardAdjustmentPercent())};

        Runnable refreshPointFieldUi = () -> {
            editGamePointFactor.setText(formatPlainDecimalForField(gamePointFactorState[0]));
            layoutGamePointFactor.setError(null);
            btnPointDecrement.setEnabled(gamePointFactorState[0] > 0.05 + 1e-9);
            btnPointIncrement.setEnabled(gamePointFactorState[0] < 100.0 - 1e-9);
        };
        Runnable refreshBoardAdjustmentFieldUi = () -> {
            textBoardAdjustmentPercentDisplay.setText(
                    String.format(Locale.US, "%.0f%%", boardAdjustmentFromDefaults[0]));
        };

        editGamePointFactor.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus || !isAdded()) {
                return;
            }
            if (!tryCommitPointField(layoutGamePointFactor, editGamePointFactor, gamePointFactorState)) {
                editGamePointFactor.setText(formatPlainDecimalForField(gamePointFactorState[0]));
            }
            btnPointDecrement.setEnabled(gamePointFactorState[0] > 0.05 + 1e-9);
            btnPointIncrement.setEnabled(gamePointFactorState[0] < 100.0 - 1e-9);
        });
        editGamePointFactor.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                if (tryCommitPointField(layoutGamePointFactor, editGamePointFactor, gamePointFactorState)) {
                    editGamePointFactor.clearFocus();
                }
                btnPointDecrement.setEnabled(gamePointFactorState[0] > 0.05 + 1e-9);
                btnPointIncrement.setEnabled(gamePointFactorState[0] < 100.0 - 1e-9);
                return true;
            }
            return false;
        });

        btnPointDecrement.setOnClickListener(v -> {
            gamePointFactorState[0] = clampGamePointFactor(gamePointFactorState[0] - 0.05);
            refreshPointFieldUi.run();
        });
        btnPointIncrement.setOnClickListener(v -> {
            gamePointFactorState[0] = clampGamePointFactor(gamePointFactorState[0] + 0.05);
            refreshPointFieldUi.run();
        });
        btnPointDecrement.setOnLongClickListener(v -> {
            gamePointFactorState[0] = clampGamePointFactor(gamePointFactorState[0] - 1.0);
            refreshPointFieldUi.run();
            return true;
        });
        btnPointIncrement.setOnLongClickListener(v -> {
            gamePointFactorState[0] = clampGamePointFactor(gamePointFactorState[0] + 1.0);
            refreshPointFieldUi.run();
            return true;
        });

        refreshPointFieldUi.run();
        refreshBoardAdjustmentFieldUi.run();

        btnCreate.setOnClickListener(v -> {
            isNetworkAvailable = checkNetworkAvailable();
            if (!isNetworkAvailable) {
                layoutCreationStatus.setVisibility(View.VISIBLE);
                progressCreation.setVisibility(View.GONE);
                textCreationStatus.setText(R.string.dialog_create_game_offline);
                renderCreationAvailability.run();
                return;
            }
            if (retryMode[0]) {
                dashboardViewModel.retryGameCreation();
                return;
            }
            if (!tryCommitPointField(layoutGamePointFactor, editGamePointFactor, gamePointFactorState)) {
                return;
            }

            double gamePointFactor = gamePointFactorState[0];
            double boardAdjustmentPercentage = clampBoardAdjustmentPercentForCreateGame(
                    defaultsRepo.getCachedResolved().getDefaultBoardAdjustmentPercent());

            String displayName = editGameDisplayName.getText() != null
                    ? editGameDisplayName.getText().toString().trim()
                    : "";
            dashboardViewModel.createNewGame(gamePointFactor, boardAdjustmentPercentage, displayName);
        });

        final double[] baselinePoint = {gamePointFactorState[0]};

        dialog.show();
        renderCreationAvailability.run();

        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT));
            android.util.DisplayMetrics dm = requireContext().getResources().getDisplayMetrics();
            int maxPx = getResources().getDimensionPixelSize(R.dimen.dialog_create_game_max_width);
            int widthPx = Math.min((int) (dm.widthPixels * 0.92f), maxPx);
            window.setLayout(widthPx, WindowManager.LayoutParams.WRAP_CONTENT);
        }

        defaultsRepo.refreshFromServer(() -> {
            if (!isAdded() || getContext() == null || !dialog.isShowing()) {
                return;
            }
            GameDefaults fresh = defaultsRepo.getCachedResolved();
            boardAdjustmentFromDefaults[0] = clampBoardAdjustmentPercentForCreateGame(fresh.getDefaultBoardAdjustmentPercent());
            refreshBoardAdjustmentFieldUi.run();

            boolean stillAtBaseline = Math.abs(gamePointFactorState[0] - baselinePoint[0]) < 1e-9;
            if (!stillAtBaseline) {
                return;
            }
            gamePointFactorState[0] = clampGamePointFactor(fresh.getDefaultGamePointFactor());
            baselinePoint[0] = gamePointFactorState[0];
            refreshPointFieldUi.run();
        });
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        cancelAllAnimators();
        // Stop time updates when fragment is destroyed
        if (gameAdapter != null) {
            gameAdapter.stopTimeUpdates();
        }
        if (completedGameAdapter != null) {
            completedGameAdapter.stopTimeUpdates();
        }
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (Exception ignored) {
                // No-op: callback may not be registered.
            }
        }
        openCreateDialogNetworkUpdater = null;
        binding = null;
    }

    @Override
    @SuppressLint("NotifyDataSetChanged")
    public void onStart() {
        super.onStart();
        if (getContext() != null) {
            GameDefaultsRepository.getInstance(requireContext()).refreshFromServer(() -> {
                if (!isAdded()) {
                    return;
                }
                if (gameAdapter != null) {
                    gameAdapter.notifyDataSetChanged();
                }
                if (completedGameAdapter != null) {
                    completedGameAdapter.notifyDataSetChanged();
                }
                // Overview and leaderboard visibility, plus amount masking, come from these defaults.
                renderPerformance(false);
                renderLeaderboard(dashboardViewModel.getLeaderboard().getValue());
            });
        }
        if (connectivityManager != null && networkCallback != null) {
            try {
                NetworkRequest request = new NetworkRequest.Builder()
                        .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                        .build();
                connectivityManager.registerNetworkCallback(request, networkCallback);
            } catch (Exception ignored) {
                // Keep last known status if callback registration fails.
            }
        }
        isNetworkAvailable = checkNetworkAvailable();
        updateLiveStatusChip();
        ChristmasJinglePlayer.playContinuously(requireContext(), this);
    }

    @Override
    public void onStop() {
        super.onStop();
        ChristmasJinglePlayer.stop(this);
    }

    private static String formatPlainDecimalForField(double v) {
        BigDecimal bd = BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        return bd.toPlainString();
    }

    private boolean tryCommitPointField(TextInputLayout layout, TextInputEditText edit, double[] state) {
        String s = edit.getText() != null ? edit.getText().toString().trim() : "";
        if (TextUtils.isEmpty(s)) {
            layout.setError(getString(R.string.dialog_game_point_factor_required));
            return false;
        }
        try {
            double raw = Double.parseDouble(s);
            if (raw <= 0 || raw > 100) {
                layout.setError(getString(R.string.dialog_game_point_factor_invalid));
                return false;
            }
            state[0] = clampGamePointFactor(snapToFivePaise(raw));
            edit.setText(formatPlainDecimalForField(state[0]));
            layout.setError(null);
            return true;
        } catch (NumberFormatException e) {
            layout.setError(getString(R.string.dialog_game_point_factor_invalid));
            return false;
        }
    }

    private static double snapToFivePaise(double value) {
        return Math.round(value * 20.0) / 20.0;
    }

    private static double clampGamePointFactor(double value) {
        double s = snapToFivePaise(value);
        if (s < 0.05) {
            return 0.05;
        }
        if (s > 100.0) {
            return 100.0;
        }
        return s;
    }

    private static double clampBoardAdjustmentPercentForCreateGame(double v) {
        if (v < 0) {
            return 0;
        }
        if (v > 100) {
            return 100;
        }
        return v;
    }
}
