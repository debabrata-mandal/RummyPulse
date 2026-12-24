package com.example.rummypulse.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.example.rummypulse.data.AppUser;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class UserProfileIndexTest {

    private static AppUser user(String userId, String displayName, String photoUrl, long version) {
        AppUser user = new AppUser();
        user.setUserId(userId);
        user.setDisplayName(displayName);
        user.setPhotoUrl(photoUrl);
        user.setProfileVersion(version);
        return user;
    }

    @Test
    public void displayNames_areTrimmedAndBlankNamesAreLeftOut() {
        Map<String, String> names = UserProfileIndex.displayNamesByUserId(Arrays.asList(
                user("u1", "  Alice Smith ", null, 1),
                user("u2", "   ", null, 1),
                user("u3", null, null, 1)));

        assertEquals(Collections.singletonMap("u1", "Alice Smith"), names);
    }

    @Test
    public void photoUrls_areTrimmedAndBlankUrlsAreLeftOut() {
        Map<String, String> photos = UserProfileIndex.photoUrlsByUserId(Arrays.asList(
                user("u1", "Alice", " https://img/alice ", 1),
                user("u2", "Bob", "", 1),
                user("u3", "Cara", null, 1)));

        assertEquals(Collections.singletonMap("u1", "https://img/alice"), photos);
    }

    @Test
    public void everyIndex_skipsNullUsersAndUsersWithoutId() {
        java.util.List<AppUser> users = Arrays.asList(
                null,
                user(null, "Ghost", "https://img/ghost", 9),
                user("u1", "Alice", "https://img/alice", 4));

        assertEquals(Collections.singleton("u1"), UserProfileIndex.displayNamesByUserId(users).keySet());
        assertEquals(Collections.singleton("u1"), UserProfileIndex.photoUrlsByUserId(users).keySet());
        assertEquals(Collections.singletonMap("u1", 4L), UserProfileIndex.profileVersionsByUserId(users));
    }

    @Test
    public void profileVersions_includeUsersEvenWithoutNameOrPhoto() {
        Map<String, Long> versions = UserProfileIndex.profileVersionsByUserId(Arrays.asList(
                user("u1", null, null, 0),
                user("u2", "", "", 7)));

        Map<String, Long> expected = new HashMap<>();
        expected.put("u1", 0L);
        expected.put("u2", 7L);
        assertEquals(expected, versions);
    }

    @Test
    public void laterDuplicateUserIdWins() {
        Map<String, String> names = UserProfileIndex.displayNamesByUserId(Arrays.asList(
                user("u1", "Old Name", null, 1),
                user("u1", "New Name", null, 2)));

        assertEquals("New Name", names.get("u1"));
    }

    @Test
    public void nullUserList_givesEmptyMutableMaps() {
        Map<String, String> names = UserProfileIndex.displayNamesByUserId(null);
        names.put("added", "later");

        assertTrue(UserProfileIndex.photoUrlsByUserId(null).isEmpty());
        assertTrue(UserProfileIndex.profileVersionsByUserId(null).isEmpty());
        assertFalse(names.isEmpty());
    }

    @Test
    public void profileVersionForUserId_defaultsToZeroWhenUnknown() {
        Map<String, Long> versions = Collections.singletonMap("u1", 5L);

        assertEquals(5L, UserProfileIndex.profileVersionForUserId("u1", versions));
        assertEquals(0L, UserProfileIndex.profileVersionForUserId("u2", versions));
        assertEquals(0L, UserProfileIndex.profileVersionForUserId(null, versions));
        assertEquals(0L, UserProfileIndex.profileVersionForUserId("u1", null));
    }
}
