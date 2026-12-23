package com.example.rummypulse.ui.dashboard;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import com.example.rummypulse.utils.ProfileAvatarLoader;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.journeyapps.barcodescanner.BarcodeEncoder;

import androidx.annotation.NonNull;
import android.annotation.SuppressLint;
import androidx.recyclerview.widget.RecyclerView;

import com.example.rummypulse.R;
import com.example.rummypulse.data.GameDefaultsRepository;
import com.example.rummypulse.ui.home.GameItem;
import com.example.rummypulse.utils.EditTimeFormatter;
import com.example.rummypulse.utils.GameAttributionFormatter;

import com.example.rummypulse.utils.UserProfileIndex;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class DashboardGameAdapter extends RecyclerView.Adapter<DashboardGameAdapter.GameViewHolder> {

    private List<GameItem> gameItems = new ArrayList<>();
    private Map<String, String> photoUrlByUserId = new HashMap<>();
    private Map<String, Long> profileVersionByUserId = new HashMap<>();
    private OnGameJoinListener joinListener;
    private boolean isCompletedGamesAdapter = false;
    private android.os.Handler updateHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable updateRunnable;

    public interface OnGameJoinListener {
        void onJoinGame(GameItem game, int position, String joinType);
    }

    public void setOnGameJoinListener(OnGameJoinListener listener) {
        this.joinListener = listener;
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setPhotoUrlByUserId(Map<String, String> photoUrlsByUserId) {
        photoUrlByUserId = photoUrlsByUserId != null ? photoUrlsByUserId : new HashMap<>();
        notifyDataSetChanged();
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setProfileVersionByUserId(Map<String, Long> profileVersionsByUserId) {
        profileVersionByUserId = profileVersionsByUserId != null
                ? profileVersionsByUserId
                : new HashMap<>();
        notifyDataSetChanged();
    }

    @SuppressLint("NotifyDataSetChanged")
    public void setGameItems(List<GameItem> gameItems) {
        this.gameItems = gameItems != null ? gameItems : new ArrayList<>();
        notifyDataSetChanged();
        startTimeUpdates();
    }
    
    private void startTimeUpdates() {
        // Cancel any existing updates
        if (updateRunnable != null) {
            updateHandler.removeCallbacks(updateRunnable);
        }
        
        // Create new update runnable
        updateRunnable = new Runnable() {
            @Override
            public void run() {
                // Update only the time text for all visible items
                notifyItemRangeChanged(0, gameItems.size(), "time_update");
                // Schedule next update in 60 seconds
                updateHandler.postDelayed(this, 60000);
            }
        };
        
        // Start updates after 60 seconds
        updateHandler.postDelayed(updateRunnable, 60000);
    }
    
    public void stopTimeUpdates() {
        if (updateRunnable != null) {
            updateHandler.removeCallbacks(updateRunnable);
        }
    }

    public void setIsCompletedGamesAdapter(boolean isCompletedGamesAdapter) {
        this.isCompletedGamesAdapter = isCompletedGamesAdapter;
    }

    @NonNull
    @Override
    public GameViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_dashboard_game, parent, false);
        return new GameViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull GameViewHolder holder, int position) {
        onBindViewHolder(holder, position, new ArrayList<>());
    }
    
    @Override
    public void onBindViewHolder(@NonNull GameViewHolder holder, int position, @NonNull List<Object> payloads) {
        GameItem item = gameItems.get(position);
        
        // If this is a partial update for time only
        if (!payloads.isEmpty() && payloads.contains("time_update")) {
            holder.createdTimeText.setText(buildTimeLine(holder.itemView.getContext(), item));
            return;
        }
        
        // Full bind
        // Title: display name when set, else "Game #" + id
        holder.gameIdText.setText(item.getDashboardPrimaryLabel());
        
        // Set game status
        String status = item.getGameStatus();
        if (status == null || status.isEmpty()) {
            status = "In Progress";
        }
        holder.gameStatusText.setText(status);
        
        // Set status background based on status
        if ("Completed".equals(status)) {
            holder.gameStatusText.setBackgroundResource(R.drawable.status_background_green);
        } else if (status.startsWith("R")) {
            holder.gameStatusText.setBackgroundResource(R.drawable.status_background_green);
        } else {
            holder.gameStatusText.setBackgroundResource(R.drawable.status_background_orange);
        }

        if (item.isViewAccessPending()) {
            holder.viewAccessStatusText.setVisibility(View.VISIBLE);
            holder.viewAccessStatusText.setText(R.string.dashboard_view_access_pending);
            holder.viewAccessStatusText.setTextColor(
                    holder.itemView.getContext().getColor(R.color.white));
            holder.viewAccessStatusText.setBackgroundResource(R.drawable.status_background_orange);
        } else if (item.isViewAccessRejected()) {
            holder.viewAccessStatusText.setVisibility(View.VISIBLE);
            holder.viewAccessStatusText.setText(R.string.dashboard_view_access_rejected);
            holder.viewAccessStatusText.setTextColor(
                    holder.itemView.getContext().getColor(R.color.white));
            holder.viewAccessStatusText.setBackgroundResource(R.drawable.delete_button_background);
        } else {
            holder.viewAccessStatusText.setVisibility(View.GONE);
        }

        Context context = holder.itemView.getContext();
        boolean showApprovalCounts = GameDefaultsRepository.getInstance(context)
                .isShowDashboardApprovalCountsEnabled();
        if (showApprovalCounts && item.hasViewRequestCounts()) {
            holder.viewRequestCountsSection.setVisibility(View.VISIBLE);
            holder.pendingViewCountText.setText(context.getString(
                    R.string.dashboard_view_count_pending,
                    item.getPendingViewRequestCount()));
            holder.approvedViewCountText.setText(context.getString(
                    R.string.dashboard_view_count_approved,
                    item.getApprovedViewRequestCount()));
            holder.rejectedViewCountText.setText(context.getString(
                    R.string.dashboard_view_count_rejected,
                    item.getRejectedViewRequestCount()));
        } else {
            holder.viewRequestCountsSection.setVisibility(View.GONE);
        }
        
        // Set players count
        holder.playersText.setText(String.valueOf(item.getNumberOfPlayers()));
        
        // Set point value with color coding
        String gamePointFactor = item.getGamePointFactor();
        if (gamePointFactor == null || gamePointFactor.isEmpty()) {
            holder.gamePointFactorText.setText(context.getString(
                    R.string.format_game_point_factor, "0"));
            holder.gamePointFactorText.setTextColor(holder.itemView.getContext().getColor(R.color.success_green));
        } else {
            holder.gamePointFactorText.setText(context.getString(
                    R.string.format_game_point_factor, gamePointFactor));
            
            // Color code based on point value
            try {
                double value = Double.parseDouble(gamePointFactor);
                int color;
                
                if (value <= 0.25) {
                    // Green for 0 to 0.25
                    color = holder.itemView.getContext().getColor(R.color.success_green);
                } else if (value <= 0.50) {
                    // Yellow for 0.25 to 0.50
                    color = holder.itemView.getContext().getColor(R.color.warning_orange);
                } else {
                    // Red for above 0.50
                    color = holder.itemView.getContext().getColor(R.color.error_red);
                }
                
                holder.gamePointFactorText.setTextColor(color);
                holder.gamePointFactorText.setShadowLayer(12, 0, 0, color);
            } catch (NumberFormatException e) {
                // Default to blue if parsing fails
                int defaultColor = holder.itemView.getContext().getColor(R.color.accent_blue);
                holder.gamePointFactorText.setTextColor(defaultColor);
                holder.gamePointFactorText.setShadowLayer(12, 0, 0, defaultColor);
            }
        }
        
        // Set Board Adjustment percentage
        holder.boardAdjustmentText.setText(item.getBoardAdjustmentPercentage());
        
        // Set created time, plus the last edit when the game has been edited
        holder.createdTimeText.setText(buildTimeLine(holder.itemView.getContext(), item));
        
        // Creator ownership and current/last editor are separate identities.
        holder.creatorSection.setVisibility(View.VISIBLE);
        
        if (item.getCreatorName() != null && !item.getCreatorName().trim().isEmpty()) {
            String creatorPhotoUrl = resolveCreatorPhotoUrl(item);
            long creatorProfileVersion = resolveCreatorProfileVersion(item);
            if (creatorPhotoUrl != null && !creatorPhotoUrl.isEmpty()) {
                ProfileAvatarLoader.loadCenterCrop(
                        holder.creatorProfileImage,
                        creatorPhotoUrl,
                        creatorProfileVersion);
            } else {
                holder.creatorProfileImage.setImageResource(R.drawable.ic_person);
                holder.creatorProfileImage.setScaleType(android.widget.ImageView.ScaleType.CENTER);
                holder.creatorProfileImage.setPadding(8, 8, 8, 8);
            }
        } else {
            holder.creatorProfileImage.setImageResource(R.drawable.ic_person);
            holder.creatorProfileImage.setScaleType(android.widget.ImageView.ScaleType.CENTER);
            holder.creatorProfileImage.setPadding(8, 8, 8, 8);
        }
        holder.creatorEditorLineText.setText(
                GameAttributionFormatter.formatCreatorEditorLine(context, item));
        
        // Set card click behavior based on game status
        final String finalStatus = status;
        holder.itemView.setOnClickListener(v -> {
            if (joinListener != null) {
                String joinType = (isCompletedGamesAdapter || "Completed".equals(finalStatus)) ? "view" : "player";
                joinListener.onJoinGame(item, position, joinType);
            }
        });
        
        // Set QR code icon click listener
        holder.qrCodeIcon.setOnClickListener(v -> {
            showQrCodeDialog(v.getContext(), item);
        });
    }

    @Override
    public int getItemCount() {
        return gameItems.size();
    }

    private String buildTimeLine(Context context, GameItem item) {
        String edited = EditTimeFormatter.startedAndEditedLine(
                item.getCreationDateTime(), item.getLastEditedAtMillis());
        if (edited != null) {
            return edited;
        }
        return context.getString(
                R.string.player_consolidation_started, formatDateTime(item.getCreationDateTime()));
    }

    private String formatDateTime(String dateTime) {
        if (dateTime == null || dateTime.isEmpty()) {
            return "recently";
        }
        
        try {
            // Parse the date time and calculate relative time
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
            java.util.Date creationDate = sdf.parse(dateTime);
            long currentTime = System.currentTimeMillis();
            long creationTime = creationDate.getTime();
            long diffInMillis = currentTime - creationTime;
            
            // Convert to different time units
            long diffInMinutes = diffInMillis / (1000 * 60);
            long diffInHours = diffInMillis / (1000 * 60 * 60);
            long diffInDays = diffInMillis / (1000 * 60 * 60 * 24);
            
            // Format the actual time
            java.text.SimpleDateFormat timeFormat = new java.text.SimpleDateFormat("hh:mm a", Locale.getDefault());
            String actualTime = timeFormat.format(creationDate);
            
            if (diffInMinutes < 1) {
                return "just now at " + actualTime;
            } else if (diffInMinutes < 60) {
                return diffInMinutes + " minutes ago at " + actualTime;
            } else if (diffInHours < 24) {
                return diffInHours + " hours ago at " + actualTime;
            } else if (diffInDays < 7) {
                java.text.SimpleDateFormat dateTimeFormat = new java.text.SimpleDateFormat("MMM dd 'at' hh:mm a", Locale.getDefault());
                return dateTimeFormat.format(creationDate);
            } else {
                // For older dates, show the actual date and time
                java.text.SimpleDateFormat displayFormat = new java.text.SimpleDateFormat("MMM dd, yyyy 'at' hh:mm a", Locale.getDefault());
                return displayFormat.format(creationDate);
            }
        } catch (Exception e) {
            // If parsing fails, try to handle Firebase Timestamp format
            try {
                // Firebase timestamps are usually in milliseconds
                long timestamp = Long.parseLong(dateTime);
                long currentTime = System.currentTimeMillis();
                long diffInMillis = currentTime - timestamp;
                
                long diffInMinutes = diffInMillis / (1000 * 60);
                long diffInHours = diffInMillis / (1000 * 60 * 60);
                long diffInDays = diffInMillis / (1000 * 60 * 60 * 24);
                
                // Format the actual time
                java.text.SimpleDateFormat timeFormat = new java.text.SimpleDateFormat("hh:mm a", Locale.getDefault());
                java.util.Date date = new java.util.Date(timestamp);
                String actualTime = timeFormat.format(date);
                
                if (diffInMinutes < 1) {
                    return "just now at " + actualTime;
                } else if (diffInMinutes < 60) {
                    return diffInMinutes + " minutes ago at " + actualTime;
                } else if (diffInHours < 24) {
                    return diffInHours + " hours ago at " + actualTime;
                } else if (diffInDays < 7) {
                    java.text.SimpleDateFormat dateTimeFormat = new java.text.SimpleDateFormat("MMM dd 'at' hh:mm a", Locale.getDefault());
                    return dateTimeFormat.format(date);
                } else {
                    java.text.SimpleDateFormat displayFormat = new java.text.SimpleDateFormat("MMM dd, yyyy 'at' hh:mm a", Locale.getDefault());
                    return displayFormat.format(date);
                }
            } catch (Exception ex) {
                return "recently";
            }
        }
    }
    
    private void showQrCodeDialog(Context context, GameItem gameItem) {
        // Create dialog
        AlertDialog.Builder builder = new AlertDialog.Builder(context, R.style.DarkDialogTheme);
        
        // Inflate custom layout
        View dialogView = LayoutInflater.from(context).inflate(R.layout.dialog_qr_code, null);
        
        // Get views
        ImageView qrCodeImage = dialogView.findViewById(R.id.qr_code_image);
        TextView gameIdText = dialogView.findViewById(R.id.text_game_id_qr);
        ImageView closeButton = dialogView.findViewById(R.id.btn_close);
        
        // Set game information
        gameIdText.setText(context.getString(R.string.game_id_label, gameItem.getGameId()));
        
        // Generate QR code
        try {
            BarcodeEncoder barcodeEncoder = new BarcodeEncoder();
            Bitmap bitmap = barcodeEncoder.encodeBitmap(gameItem.getGameId(), BarcodeFormat.QR_CODE, 300, 300);
            qrCodeImage.setImageBitmap(bitmap);
        } catch (WriterException e) {
            com.example.rummypulse.utils.ModernToast.error(context, "❌ Failed to generate QR code");
            return;
        }
        
        // Set up dialog
        builder.setView(dialogView);
        AlertDialog dialog = builder.create();
        
        // Set QR code click listener to copy Game ID
        qrCodeImage.setOnClickListener(v -> {
            copyToClipboard(context, gameItem.getGameId(), "Game ID");
            com.example.rummypulse.utils.ModernToast.success(context, "📋 Game ID copied to clipboard!");
        });
        
        // Set close button listener
        closeButton.setOnClickListener(v -> dialog.dismiss());
        
        dialog.show();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(
                    new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
            int width = Math.min(Math.round(dm.widthPixels * 0.92f),
                    Math.round(420 * dm.density));
            dialog.getWindow().setLayout(
                    width, android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        }
    }
    
    private void copyToClipboard(Context context, String text, String label) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText(label, text);
        clipboard.setPrimaryClip(clip);
    }

    private String resolveCreatorPhotoUrl(GameItem item) {
        String creatorUserId = item.getCreatorUserId();
        if (creatorUserId != null && !creatorUserId.isEmpty()) {
            String livePhotoUrl = photoUrlByUserId.get(creatorUserId);
            if (livePhotoUrl != null && !livePhotoUrl.trim().isEmpty()) {
                return livePhotoUrl.trim();
            }
        }
        return item.getCreatorPhotoUrl();
    }

    private long resolveCreatorProfileVersion(GameItem item) {
        String creatorUserId = item.getCreatorUserId();
        if (creatorUserId != null && !creatorUserId.isEmpty()) {
            return UserProfileIndex.profileVersionForUserId(
                    creatorUserId, profileVersionByUserId);
        }
        return item.getCreatorProfileVersion();
    }

    static class GameViewHolder extends RecyclerView.ViewHolder {
        TextView gameIdText, gameStatusText, playersText, gamePointFactorText, boardAdjustmentText,
                createdTimeText, creatorEditorLineText;
        TextView viewAccessStatusText, pendingViewCountText, approvedViewCountText, rejectedViewCountText;
        ImageView qrCodeIcon, creatorProfileImage;
        LinearLayout creatorSection, viewRequestCountsSection;

        GameViewHolder(@NonNull View itemView) {
            super(itemView);
            gameIdText = itemView.findViewById(R.id.text_game_id);
            gameStatusText = itemView.findViewById(R.id.text_game_status);
            viewAccessStatusText = itemView.findViewById(R.id.text_view_access_status);
            viewRequestCountsSection = itemView.findViewById(R.id.view_request_counts_section);
            pendingViewCountText = itemView.findViewById(R.id.text_pending_view_count);
            approvedViewCountText = itemView.findViewById(R.id.text_approved_view_count);
            rejectedViewCountText = itemView.findViewById(R.id.text_rejected_view_count);
            playersText = itemView.findViewById(R.id.text_players);
            gamePointFactorText = itemView.findViewById(R.id.text_game_point_factor);
            boardAdjustmentText = itemView.findViewById(R.id.text_board_adjustment);
            createdTimeText = itemView.findViewById(R.id.text_created_time);
            creatorEditorLineText = itemView.findViewById(R.id.text_creator_editor_line);
            creatorProfileImage = itemView.findViewById(R.id.image_creator_profile);
            creatorSection = itemView.findViewById(R.id.creator_section);
            qrCodeIcon = itemView.findViewById(R.id.icon_qr_code_dashboard);
        }
    }
}
