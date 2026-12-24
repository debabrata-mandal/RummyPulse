package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.lang.reflect.Field;

public class AppUserSyncStoreTest {

    private static final long NOW = 1_800_000_000_000L;
    private static final String FINGERPRINT = "google|a@b.c|Asha|https://photo";

    private InMemorySharedPreferences prefs;

    @Before
    public void setUp() throws Exception {
        resetPreferences();
        prefs = new InMemorySharedPreferences();
        Context context = mock(Context.class);
        when(context.getApplicationContext()).thenReturn(context);
        when(context.getSharedPreferences(eq("app_user_sync_cache"), anyInt())).thenReturn(prefs);
        AppUserSyncStore.initialize(context);
    }

    @After
    public void tearDown() throws Exception {
        resetPreferences();
    }

    private static void resetPreferences() throws Exception {
        Field field = AppUserSyncStore.class.getDeclaredField("preferences");
        field.setAccessible(true);
        field.set(null, null);
    }

    @Test
    public void uninitializedStoreNeverReportsRecentSync() throws Exception {
        resetPreferences();

        AppUserSyncStore.recordSync("uid", FINGERPRINT, NOW);

        assertFalse(AppUserSyncStore.hasRecentSync("uid", FINGERPRINT, NOW));
    }

    @Test
    public void recordedSyncIsReusedForSameAccountAndFingerprint() {
        AppUserSyncStore.recordSync("uid", FINGERPRINT, NOW);

        assertTrue(AppUserSyncStore.hasRecentSync("uid", FINGERPRINT, NOW + 1_000L));
    }

    @Test
    public void changedFingerprintOrOtherAccountRequiresFullSync() {
        AppUserSyncStore.recordSync("uid", FINGERPRINT, NOW);

        assertFalse(AppUserSyncStore.hasRecentSync("uid", FINGERPRINT + "-new-photo", NOW));
        assertFalse(AppUserSyncStore.hasRecentSync("other-uid", FINGERPRINT, NOW));
        assertFalse(AppUserSyncStore.hasRecentSync(null, FINGERPRINT, NOW));
    }

    @Test
    public void recordedSyncExpiresAfterReuseWindow() {
        AppUserSyncStore.recordSync("uid", FINGERPRINT, NOW);

        assertTrue(AppUserSyncStore.hasRecentSync(
                "uid", FINGERPRINT, NOW + AppUserSyncPolicy.RECENT_SYNC_REUSE_MS - 1L));
        assertFalse(AppUserSyncStore.hasRecentSync(
                "uid", FINGERPRINT, NOW + AppUserSyncPolicy.RECENT_SYNC_REUSE_MS));
        assertFalse(AppUserSyncStore.hasRecentSync("uid", FINGERPRINT, NOW - 1L));
    }

    @Test
    public void storesOnlyAHashOfTheFingerprint() {
        AppUserSyncStore.recordSync("uid", FINGERPRINT, NOW);

        String stored = prefs.getString("fingerprint_uid", null);
        assertEquals(64, stored.length());
        assertTrue(stored.matches("[0-9a-f]{64}"));
        for (Object value : prefs.getAll().values()) {
            assertFalse(String.valueOf(value).contains("a@b.c"));
        }
    }

    @Test
    public void clearForgetsEveryAccount() {
        AppUserSyncStore.recordSync("uid", FINGERPRINT, NOW);
        AppUserSyncStore.recordSync("uid-2", FINGERPRINT, NOW);

        AppUserSyncStore.clear();

        assertFalse(AppUserSyncStore.hasRecentSync("uid", FINGERPRINT, NOW));
        assertFalse(AppUserSyncStore.hasRecentSync("uid-2", FINGERPRINT, NOW));
    }
}
