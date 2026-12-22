package com.example.rummypulse.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Builds the roster for "Copy game": a fresh game with the same players and no round data.
 *
 * <p>Players keep their name, linked account and player number, but get new immutable IDs,
 * empty scores and no mid-game-join markers, so nothing from the source game's rounds leaks in.
 */
public final class GameCopyPolicy {

    public static final int ROUND_COUNT = 10;

    private GameCopyPolicy() {
    }

    public static final class Roster {
        public final Map<String, Map<String, Object>> playersById;
        public final List<String> playerOrder;
        /** The copier first, then every linked player, without duplicates. */
        public final List<String> memberUserIds;

        Roster(Map<String, Map<String, Object>> playersById,
                List<String> playerOrder,
                List<String> memberUserIds) {
            this.playersById = playersById;
            this.playerOrder = playerOrder;
            this.memberUserIds = memberUserIds;
        }
    }

    /**
     * Copying writes a new game the copier owns, so it is limited to the people who already
     * control this one: its creator, its current editor and app admins.
     */
    public static boolean canCopy(
            String userId,
            String creatorUserId,
            String activeEditorUserId,
            boolean editAccessGranted,
            boolean isAppAdmin) {
        if (isBlank(userId)) {
            return false;
        }
        return editAccessGranted
                || isAppAdmin
                || userId.equals(creatorUserId)
                || userId.equals(activeEditorUserId);
    }

    /**
     * @param copierCreatedSource when true the source's creator flags are kept; otherwise the
     *                            creator slot moves to the copier's own player row, if any.
     */
    public static Roster copyRoster(
            List<Player> sourcePlayers,
            String copierUserId,
            boolean copierCreatedSource,
            Supplier<String> playerIdFactory) {
        Map<String, Map<String, Object>> playersById = new LinkedHashMap<>();
        List<String> playerOrder = new ArrayList<>();
        Set<String> members = new LinkedHashSet<>();
        if (!isBlank(copierUserId)) {
            members.add(copierUserId);
        }
        if (sourcePlayers != null) {
            for (Player source : sourcePlayers) {
                if (source == null) {
                    continue;
                }
                String playerId = playerIdFactory.get();
                String userId = isBlank(source.getUserId()) ? null : source.getUserId().trim();
                boolean isCreator = copierCreatedSource
                        ? Boolean.TRUE.equals(source.getIsCreator())
                        : userId != null && userId.equals(copierUserId);

                Map<String, Object> player = new HashMap<>();
                player.put("playerId", playerId);
                player.put("name", source.getName() != null ? source.getName() : "");
                player.put("scores", new ArrayList<>(Collections.nCopies(ROUND_COUNT, -1)));
                player.put("randomNumber", source.getRandomNumber());
                player.put("isCreator", isCreator);
                player.put("userId", userId);
                playersById.put(playerId, player);
                playerOrder.add(playerId);
                if (userId != null) {
                    members.add(userId);
                }
            }
        }
        return new Roster(playersById, playerOrder, new ArrayList<>(members));
    }

    private static boolean isBlank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
