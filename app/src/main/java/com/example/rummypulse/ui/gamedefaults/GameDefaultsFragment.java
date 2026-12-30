package com.example.rummypulse.ui.gamedefaults;

import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import com.example.rummypulse.R;
import com.example.rummypulse.data.AppUserRoleSession;
import com.example.rummypulse.data.GameDefaults;
import com.example.rummypulse.databinding.FragmentGameDefaultsBinding;
import com.example.rummypulse.utils.ModernToast;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.Timestamp;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DateFormat;
import java.util.Locale;

public class GameDefaultsFragment extends Fragment {

    private FragmentGameDefaultsBinding binding;
    private GameDefaultsViewModel viewModel;
    /** True when {@link AppUserRoleSession} reports {@link AppUserRoleSession.Role#ADMIN} (appUser.role == admin_user). */
    private boolean isAdmin;
    private boolean suppressSwitchCallback;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        viewModel = new ViewModelProvider(this).get(GameDefaultsViewModel.class);
        binding = FragmentGameDefaultsBinding.inflate(inflater, container, false);
        return binding.getRoot();
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        binding.btnSaveDefaults.setOnClickListener(v -> attemptSave());

        binding.switchShowLiveGamePoints.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitchCallback || !isAdmin) {
                return;
            }
            viewModel.saveShowLiveGamePoints(isChecked, true);
        });

        binding.switchShowDashboardApprovalCounts.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitchCallback) {
                return;
            }
            viewModel.saveShowDashboardApprovalCounts(isChecked);
        });

        binding.switchShowDashboardOverview.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitchCallback || !isAdmin) {
                return;
            }
            viewModel.saveShowDashboardOverview(isChecked, true);
        });

        binding.switchShowDashboardLeaderboard.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitchCallback || !isAdmin) {
                return;
            }
            viewModel.saveShowDashboardLeaderboard(isChecked, true);
            applyAdminOnlyFieldStates();
        });

        binding.switchShowDashboardLeaderboardGamePoints.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (suppressSwitchCallback || !isAdmin) {
                return;
            }
            viewModel.saveShowDashboardLeaderboardGamePoints(isChecked, true);
        });

        viewModel.getDefaults().observe(getViewLifecycleOwner(), this::populateFieldsFromDefaults);
        viewModel.getLoading().observe(getViewLifecycleOwner(), loading -> {
            boolean b = Boolean.TRUE.equals(loading);
            binding.loadingOverlay.setVisibility(b ? View.VISIBLE : View.GONE);
            binding.btnSaveDefaults.setEnabled(!b);
        });
        viewModel.getError().observe(getViewLifecycleOwner(), err -> {
            if (err != null && !err.isEmpty()) {
                ModernToast.error(requireContext(), err);
            }
        });
        viewModel.getSaveSuccess().observe(getViewLifecycleOwner(), ok -> {
            if (Boolean.TRUE.equals(ok)) {
                ModernToast.success(requireContext(), getString(R.string.game_defaults_saved));
                viewModel.clearSaveSuccessFlag();
            }
        });

        AppUserRoleSession.getInstance().getRole().observe(getViewLifecycleOwner(), role -> {
            if (binding == null) {
                return;
            }
            isAdmin = role == AppUserRoleSession.Role.ADMIN;
            applyAdminOnlyFieldStates();
        });

        viewModel.load();
    }

    private void applyAdminOnlyFieldStates() {
        if (binding == null) {
            return;
        }
        binding.layoutDefaultBoardAdjustment.setEnabled(isAdmin);
        binding.editDefaultBoardAdjustment.setEnabled(isAdmin);
        binding.editDefaultBoardAdjustment.setFocusable(isAdmin);
        binding.editDefaultBoardAdjustment.setFocusableInTouchMode(isAdmin);
        binding.editDefaultBoardAdjustment.setCursorVisible(isAdmin);
        if (isAdmin) {
            binding.layoutDefaultBoardAdjustment.setStartIconDrawable(
                    ContextCompat.getDrawable(requireContext(), R.drawable.ic_percent));
            binding.layoutDefaultBoardAdjustment.setStartIconTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.accent_blue_light)));
            binding.layoutDefaultBoardAdjustment.setStartIconContentDescription(null);
            binding.layoutDefaultBoardAdjustment.setHelperText(null);
        } else {
            binding.layoutDefaultBoardAdjustment.setStartIconDrawable(
                    ContextCompat.getDrawable(requireContext(), R.drawable.ic_lock));
            binding.layoutDefaultBoardAdjustment.setStartIconTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.text_secondary)));
            binding.layoutDefaultBoardAdjustment.setStartIconContentDescription(
                    getString(R.string.cd_game_defaults_board_adjustment_locked));
            binding.layoutDefaultBoardAdjustment.setHelperText(getString(R.string.game_defaults_board_adjustment_admin_only_helper));
        }

        binding.switchShowLiveGamePoints.setEnabled(isAdmin);
        binding.switchShowDashboardApprovalCounts.setEnabled(true);
        binding.iconDashboardApprovalCounts.setImageDrawable(
                ContextCompat.getDrawable(requireContext(), R.drawable.ic_visibility));
        binding.iconDashboardApprovalCounts.setImageTintList(
                ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.accent_blue_light)));
        binding.iconDashboardApprovalCounts.setContentDescription(null);
        binding.switchShowDashboardApprovalCounts.setContentDescription(null);
        binding.textDashboardApprovalCountsHelper.setVisibility(View.GONE);
        if (isAdmin) {
            binding.iconDisplayIntermediate.setImageDrawable(
                    ContextCompat.getDrawable(requireContext(), R.drawable.ic_visibility));
            binding.iconDisplayIntermediate.setImageTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.accent_blue_light)));
            binding.iconDisplayIntermediate.setContentDescription(null);
            binding.switchShowLiveGamePoints.setContentDescription(null);
            binding.textDisplayIntermediateHelper.setVisibility(View.GONE);
        } else {
            binding.iconDisplayIntermediate.setImageDrawable(
                    ContextCompat.getDrawable(requireContext(), R.drawable.ic_lock));
            binding.iconDisplayIntermediate.setImageTintList(
                    ColorStateList.valueOf(ContextCompat.getColor(requireContext(), R.color.text_secondary)));
            binding.iconDisplayIntermediate.setContentDescription(
                    getString(R.string.cd_game_defaults_display_intermediate_locked));
            binding.switchShowLiveGamePoints.setContentDescription(
                    getString(R.string.cd_game_defaults_display_intermediate_locked));
            binding.textDisplayIntermediateHelper.setVisibility(View.VISIBLE);
        }

        applyLeaderboardFieldStates();
    }

    /**
     * Both leaderboard flags are global, so only admins may change them. The amounts switch also
     * depends on the leaderboard being visible at all.
     */
    private void applyLeaderboardFieldStates() {
        binding.switchShowDashboardOverview.setEnabled(isAdmin);
        styleSettingIcon(binding.iconDashboardOverview, isAdmin);
        binding.switchShowDashboardOverview.setContentDescription(isAdmin
                ? null
                : getString(R.string.cd_game_defaults_dashboard_overview_locked));
        binding.textDashboardOverviewHelper.setVisibility(isAdmin ? View.GONE : View.VISIBLE);

        binding.switchShowDashboardLeaderboard.setEnabled(isAdmin);
        boolean leaderboardOn = binding.switchShowDashboardLeaderboard.isChecked();
        binding.switchShowDashboardLeaderboardGamePoints.setEnabled(isAdmin && leaderboardOn);

        styleSettingIcon(binding.iconDashboardLeaderboard, isAdmin);
        styleSettingIcon(binding.iconDashboardLeaderboardAmounts, isAdmin && leaderboardOn);

        binding.switchShowDashboardLeaderboard.setContentDescription(isAdmin
                ? null
                : getString(R.string.cd_game_defaults_leaderboard_locked));
        binding.switchShowDashboardLeaderboardGamePoints.setContentDescription(isAdmin
                ? null
                : getString(R.string.cd_game_defaults_leaderboard_locked));

        binding.textDashboardLeaderboardHelper.setVisibility(isAdmin ? View.GONE : View.VISIBLE);
        if (!isAdmin) {
            binding.textDashboardLeaderboardAmountsHelper.setText(
                    R.string.game_defaults_leaderboard_admin_only_helper);
            binding.textDashboardLeaderboardAmountsHelper.setVisibility(View.VISIBLE);
        } else if (!leaderboardOn) {
            binding.textDashboardLeaderboardAmountsHelper.setText(
                    R.string.game_defaults_leaderboard_amounts_off_helper);
            binding.textDashboardLeaderboardAmountsHelper.setVisibility(View.VISIBLE);
        } else {
            binding.textDashboardLeaderboardAmountsHelper.setVisibility(View.GONE);
        }
    }

    private void styleSettingIcon(android.widget.ImageView icon, boolean unlocked) {
        icon.setImageDrawable(ContextCompat.getDrawable(requireContext(),
                unlocked ? R.drawable.ic_visibility : R.drawable.ic_lock));
        icon.setImageTintList(ColorStateList.valueOf(ContextCompat.getColor(requireContext(),
                unlocked ? R.color.accent_blue_light : R.color.text_secondary)));
        icon.setContentDescription(null);
    }

    private void populateFieldsFromDefaults(GameDefaults g) {
        if (g == null || binding == null) {
            return;
        }
        binding.editDefaultGamePointFactor.setText(formatPoint(g.getDefaultGamePointFactor()));
        binding.editDefaultBoardAdjustment.setText(String.valueOf((int) Math.round(g.getDefaultBoardAdjustmentPercent())));
        binding.editMidGameIncrement.setText(String.valueOf(g.getDefaultMidGameNewPlayerScoreIncrement()));
        suppressSwitchCallback = true;
        binding.switchShowLiveGamePoints.setChecked(g.isShowLiveGamePoints());
        binding.switchShowDashboardApprovalCounts.setChecked(g.isShowDashboardApprovalCounts());
        binding.switchShowDashboardOverview.setChecked(g.isShowDashboardOverview());
        binding.switchShowDashboardLeaderboard.setChecked(g.isShowDashboardLeaderboard());
        binding.switchShowDashboardLeaderboardGamePoints.setChecked(g.isShowDashboardLeaderboardGamePoints());
        suppressSwitchCallback = false;
        clearFieldErrors();
        binding.textAudit.setText(buildAuditText(g));
        applyAdminOnlyFieldStates();
    }

    private String buildAuditText(GameDefaults g) {
        Timestamp ts = g.getUpdatedAt();
        String when = ts != null
                ? DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault())
                .format(ts.toDate())
                : getString(R.string.game_defaults_audit_never);
        String who = g.getUpdatedByUserName();
        if (who == null || who.isEmpty()) {
            who = g.getUpdatedByUserId();
        }
        if (who == null || who.isEmpty()) {
            who = getString(R.string.game_defaults_audit_unknown_user);
        }
        return getString(R.string.game_defaults_audit_format, when, who);
    }

    private void attemptSave() {
        clearFieldErrors();
        Double point = parsePoint(binding.layoutDefaultGamePointFactor, binding.editDefaultGamePointFactor.getText().toString());
        if (point == null) {
            return;
        }
        Long inc = parseLongNonNegative(binding.layoutMidGameIncrement, binding.editMidGameIncrement.getText().toString());
        if (inc == null) {
            return;
        }
        if (isAdmin) {
            Integer boardAdjustment = parseIntField(binding.layoutDefaultBoardAdjustment, binding.editDefaultBoardAdjustment.getText().toString(),
                    getString(R.string.dialog_board_adjustment_required),
                    getString(R.string.dialog_board_adjustment_invalid), 0, 100);
            if (boardAdjustment == null) {
                return;
            }
            viewModel.save(point, (double) boardAdjustment, inc,
                    binding.switchShowLiveGamePoints.isChecked(),
                    binding.switchShowDashboardApprovalCounts.isChecked(),
                    true);
        } else {
            viewModel.save(point, null, inc, null,
                    binding.switchShowDashboardApprovalCounts.isChecked(),
                    false);
        }
    }

    private void clearFieldErrors() {
        binding.layoutDefaultGamePointFactor.setError(null);
        binding.layoutDefaultBoardAdjustment.setError(null);
        binding.layoutMidGameIncrement.setError(null);
    }

    @Nullable
    private Double parsePoint(TextInputLayout layout, String raw) {
        String s = raw != null ? raw.trim() : "";
        if (TextUtils.isEmpty(s)) {
            layout.setError(getString(R.string.dialog_game_point_factor_required));
            return null;
        }
        try {
            double v = Double.parseDouble(s);
            if (v <= 0 || v > 100) {
                layout.setError(getString(R.string.dialog_game_point_factor_invalid));
                return null;
            }
            double snapped = Math.round(v * 20.0) / 20.0;
            if (snapped < 0.05) {
                snapped = 0.05;
            }
            if (snapped > 100.0) {
                snapped = 100.0;
            }
            layout.setError(null);
            return snapped;
        } catch (NumberFormatException e) {
            layout.setError(getString(R.string.dialog_game_point_factor_invalid));
            return null;
        }
    }

    @Nullable
    private Integer parseIntField(TextInputLayout layout, String raw, String emptyErr, String rangeErr, int min, int max) {
        String s = raw != null ? raw.trim() : "";
        if (TextUtils.isEmpty(s)) {
            layout.setError(emptyErr);
            return null;
        }
        try {
            int v = Integer.parseInt(s);
            if (v < min || v > max) {
                layout.setError(rangeErr);
                return null;
            }
            layout.setError(null);
            return v;
        } catch (NumberFormatException e) {
            layout.setError(rangeErr);
            return null;
        }
    }

    @Nullable
    private Long parseLongNonNegative(TextInputLayout layout, String raw) {
        String s = raw != null ? raw.trim() : "";
        if (TextUtils.isEmpty(s)) {
            layout.setError(getString(R.string.game_defaults_increment_required));
            return null;
        }
        try {
            long v = Long.parseLong(s);
            if (v < 0) {
                layout.setError(getString(R.string.game_defaults_increment_invalid));
                return null;
            }
            layout.setError(null);
            return v;
        } catch (NumberFormatException e) {
            layout.setError(getString(R.string.game_defaults_increment_invalid));
            return null;
        }
    }

    private static String formatPoint(double v) {
        BigDecimal bd = BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        return bd.toPlainString();
    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        binding = null;
    }
}
