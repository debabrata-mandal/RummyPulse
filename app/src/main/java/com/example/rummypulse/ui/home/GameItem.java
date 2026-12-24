package com.example.rummypulse.ui.home;

import com.example.rummypulse.data.Player;
import java.util.List;
import java.util.Locale;

public class GameItem {
    private String gameId;
    private String gamePin;
    private String totalScore;
    private String gamePointFactor;
    private String creationDateTime;
    private String gameStatus;
    private String numberOfPlayers;
    private String boardAdjustmentPercentage;
    private String boardPoints;
    private String age;
    private String creatorName;
    private String creatorPhotoUrl;
    private long creatorProfileVersion;
    private String creatorUserId;
    private String editorName;
    private String editorUserId;
    /** True when {@code games_v2.activeEditorUserId} is currently set (someone actively holds edit access). */
    private boolean hasActiveEditor;
    /** From {@code games_v2.displayName}; may be empty. */
    private String gameDisplayName;
    /** Current user's view approval for this game: requested, approved, rejected, or null. */
    private String myViewAccessStatus;
    private int pendingViewRequestCount;
    private int approvedViewRequestCount;
    private int rejectedViewRequestCount;
    /** Epoch millis of the last saved change, or 0 when the game has never been edited. */
    private long lastEditedAtMillis;
    private List<Player> players;

    public GameItem() {
        // Default constructor for Firebase
    }

    public GameItem(String gameId, String gamePin, String totalScore, String gamePointFactor,
                   String creationDateTime, String gameStatus,
                   String numberOfPlayers, String boardAdjustmentPercentage, String boardPoints) {
        this.gameId = gameId;
        this.gamePin = gamePin;
        this.totalScore = totalScore;
        this.gamePointFactor = gamePointFactor;
        this.creationDateTime = creationDateTime;
        this.gameStatus = gameStatus;
        this.numberOfPlayers = numberOfPlayers;
        this.boardAdjustmentPercentage = boardAdjustmentPercentage;
        this.boardPoints = boardPoints;
        this.age = calculateAge(creationDateTime);
    }

    public GameItem(String gameId, String gamePin, String totalScore, String gamePointFactor,
                   String creationDateTime, String gameStatus,
                   String numberOfPlayers, String boardAdjustmentPercentage, String boardPoints, String creatorName) {
        this.gameId = gameId;
        this.gamePin = gamePin;
        this.totalScore = totalScore;
        this.gamePointFactor = gamePointFactor;
        this.creationDateTime = creationDateTime;
        this.gameStatus = gameStatus;
        this.numberOfPlayers = numberOfPlayers;
        this.boardAdjustmentPercentage = boardAdjustmentPercentage;
        this.boardPoints = boardPoints;
        this.creatorName = creatorName;
        this.age = calculateAge(creationDateTime);
    }

    public GameItem(String gameId, String gamePin, String totalScore, String gamePointFactor,
                   String creationDateTime, String gameStatus,
                   String numberOfPlayers, String boardAdjustmentPercentage, String boardPoints, List<Player> players) {
        this.gameId = gameId;
        this.gamePin = gamePin;
        this.totalScore = totalScore;
        this.gamePointFactor = gamePointFactor;
        this.creationDateTime = creationDateTime;
        this.gameStatus = gameStatus;
        this.numberOfPlayers = numberOfPlayers;
        this.boardAdjustmentPercentage = boardAdjustmentPercentage;
        this.boardPoints = boardPoints;
        this.players = players;
        this.age = calculateAge(creationDateTime);
    }

    public GameItem(String gameId, String gamePin, String totalScore, String gamePointFactor,
                   String creationDateTime, String gameStatus,
                   String numberOfPlayers, String boardAdjustmentPercentage, String boardPoints, String creatorName, List<Player> players) {
        this.gameId = gameId;
        this.gamePin = gamePin;
        this.totalScore = totalScore;
        this.gamePointFactor = gamePointFactor;
        this.creationDateTime = creationDateTime;
        this.gameStatus = gameStatus;
        this.numberOfPlayers = numberOfPlayers;
        this.boardAdjustmentPercentage = boardAdjustmentPercentage;
        this.boardPoints = boardPoints;
        this.creatorName = creatorName;
        this.players = players;
        this.age = calculateAge(creationDateTime);
    }

    // Getters
    public String getGameId() { return gameId; }
    public String getGamePin() { return gamePin; }
    public String getTotalScore() { return totalScore; }
    public String getGamePointFactor() { return gamePointFactor; }
    public String getCreationDateTime() { return creationDateTime; }
    public String getGameStatus() { return gameStatus; }
    public String getNumberOfPlayers() { return numberOfPlayers; }
    public String getBoardAdjustmentPercentage() { return boardAdjustmentPercentage; }
    public String getBoardPoints() { return boardPoints; }
    public String getAge() { return age; }
    public String getCreatorName() { return creatorName; }
    public String getCreatorPhotoUrl() { return creatorPhotoUrl; }

    public long getCreatorProfileVersion() {
        return creatorProfileVersion;
    }
    public String getCreatorUserId() { return creatorUserId; }
    public String getEditorName() {
        return editorName != null && !editorName.trim().isEmpty()
                ? editorName : creatorName;
    }
    public String getEditorUserId() {
        return editorUserId != null && !editorUserId.trim().isEmpty()
                ? editorUserId : creatorUserId;
    }
    public String getEditorPhotoUrl() {
        String displayEditorId = getEditorUserId();
        return displayEditorId != null && displayEditorId.equals(creatorUserId)
                ? creatorPhotoUrl : null;
    }
    public boolean hasActiveEditor() { return hasActiveEditor; }
    public String getGameDisplayName() { return gameDisplayName; }
    public String getMyViewAccessStatus() { return myViewAccessStatus; }
    public int getPendingViewRequestCount() { return pendingViewRequestCount; }
    public int getApprovedViewRequestCount() { return approvedViewRequestCount; }
    public int getRejectedViewRequestCount() { return rejectedViewRequestCount; }
    public long getLastEditedAtMillis() { return lastEditedAtMillis; }

    public boolean isViewAccessPending() {
        return "requested".equalsIgnoreCase(myViewAccessStatus);
    }

    public boolean isViewAccessRejected() {
        return "rejected".equalsIgnoreCase(myViewAccessStatus);
    }

    /**
     * Dashboard card title: {@code games_v2.displayName} when set, otherwise {@code Game #} + id (legacy style).
     */
    public String getDashboardPrimaryLabel() {
        if (gameDisplayName != null && !gameDisplayName.trim().isEmpty()) {
            return gameDisplayName.trim();
        }
        return "Game #" + (gameId != null ? gameId : "");
    }

    public List<Player> getPlayers() { return players; }

    // Setters
    public void setGameId(String gameId) { this.gameId = gameId; }
    public void setGamePin(String gamePin) { this.gamePin = gamePin; }
    public void setTotalScore(String totalScore) { this.totalScore = totalScore; }
    public void setGamePointFactor(String gamePointFactor) { this.gamePointFactor = gamePointFactor; }
    public void setCreationDateTime(String creationDateTime) { this.creationDateTime = creationDateTime; }
    public void setGameStatus(String gameStatus) { this.gameStatus = gameStatus; }
    public void setNumberOfPlayers(String numberOfPlayers) { this.numberOfPlayers = numberOfPlayers; }
    public void setBoardAdjustmentPercentage(String boardAdjustmentPercentage) { this.boardAdjustmentPercentage = boardAdjustmentPercentage; }
    public void setBoardPoints(String boardPoints) { this.boardPoints = boardPoints; }
    public void setAge(String age) { this.age = age; }
    public void setCreatorName(String creatorName) { this.creatorName = creatorName; }
    public void setCreatorPhotoUrl(String creatorPhotoUrl) { this.creatorPhotoUrl = creatorPhotoUrl; }

    public void setCreatorProfileVersion(long creatorProfileVersion) {
        this.creatorProfileVersion = creatorProfileVersion;
    }
    public void setCreatorUserId(String creatorUserId) { this.creatorUserId = creatorUserId; }
    public void setEditorName(String editorName) { this.editorName = editorName; }
    public void setEditorUserId(String editorUserId) { this.editorUserId = editorUserId; }
    public void setHasActiveEditor(boolean hasActiveEditor) { this.hasActiveEditor = hasActiveEditor; }
    public void setGameDisplayName(String gameDisplayName) { this.gameDisplayName = gameDisplayName; }
    public void setMyViewAccessStatus(String myViewAccessStatus) { this.myViewAccessStatus = myViewAccessStatus; }
    public void setPendingViewRequestCount(int pendingViewRequestCount) { this.pendingViewRequestCount = Math.max(0, pendingViewRequestCount); }
    public void setApprovedViewRequestCount(int approvedViewRequestCount) { this.approvedViewRequestCount = Math.max(0, approvedViewRequestCount); }
    public void setRejectedViewRequestCount(int rejectedViewRequestCount) { this.rejectedViewRequestCount = Math.max(0, rejectedViewRequestCount); }
    public void setLastEditedAtMillis(long lastEditedAtMillis) { this.lastEditedAtMillis = Math.max(0L, lastEditedAtMillis); }
    public void setPlayers(List<Player> players) { this.players = players; }

    public boolean hasViewRequestCounts() {
        return pendingViewRequestCount > 0
                || approvedViewRequestCount > 0
                || rejectedViewRequestCount > 0;
    }

    // Helper methods for better data handling
    public int getTotalScoreAsInt() {
        try {
            return Integer.parseInt(totalScore);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public double getGamePointFactorAsDouble() {
        if (gamePointFactor == null) {
            return 0.0;
        }
        try {
            return Double.parseDouble(gamePointFactor);
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    public double getBoardPointsAsDouble() {
        if (boardPoints == null) {
            return 0.0;
        }
        try {
            return Double.parseDouble(boardPoints);
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    public int getNumberOfPlayersAsInt() {
        try {
            return Integer.parseInt(numberOfPlayers);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public boolean isCompleted() {
        return "Completed".equals(gameStatus);
    }

    public boolean isActive() {
        return "Active".equals(gameStatus);
    }

    private String calculateAge(String creationDateTime) {
        try {
            // Parse the creation date time (format: "yyyy-MM-dd HH:mm:ss")
            java.text.SimpleDateFormat sdf = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
            java.util.Date creationDate = sdf.parse(creationDateTime);
            long currentTime = System.currentTimeMillis();
            long timeDiff = currentTime - creationDate.getTime();
            
            // Convert to different units
            long minutes = timeDiff / (1000 * 60);
            long hours = minutes / 60;
            long days = hours / 24;
            
            if (days > 0) {
                return days + "d " + (hours % 24) + "h";
            } else if (hours > 0) {
                return hours + "h " + (minutes % 60) + "m";
            } else if (minutes > 0) {
                return minutes + "m";
            } else {
                return "Just now";
            }
        } catch (Exception e) {
            return "Unknown";
        }
    }
}
