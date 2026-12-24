package com.example.rummypulse.data;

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

public class DeviceCacheReloadStoreTest {

    private static final long NOW = 1_800_000_000_000L;

    @Before
    public void setUp() throws Exception {
        resetPreferences();
        Context context = mock(Context.class);
        when(context.getApplicationContext()).thenReturn(context);
        when(context.getSharedPreferences(eq("device_cache_reloads"), anyInt()))
                .thenReturn(new InMemorySharedPreferences());
        DeviceCacheReloadStore.initialize(context);
    }

    @After
    public void tearDown() throws Exception {
        resetPreferences();
    }

    private static void resetPreferences() throws Exception {
        Field field = DeviceCacheReloadStore.class.getDeclaredField("preferences");
        field.setAccessible(true);
        field.set(null, null);
    }

    @Test
    public void cacheCannotSeedBeforeAnyFullReload() {
        assertFalse(DeviceCacheReloadStore.canSeedFromDeviceCache(
                DeviceCacheReloadStore.USER_DIRECTORY, NOW));
    }

    @Test
    public void uninitializedStoreNeverSeeds() throws Exception {
        resetPreferences();

        DeviceCacheReloadStore.recordFullReload(DeviceCacheReloadStore.USER_DIRECTORY, NOW);

        assertFalse(DeviceCacheReloadStore.canSeedFromDeviceCache(
                DeviceCacheReloadStore.USER_DIRECTORY, NOW));
    }

    @Test
    public void fullReloadEnablesSeedingForThatCollectionUntilIntervalPasses() {
        DeviceCacheReloadStore.recordFullReload(DeviceCacheReloadStore.USER_DIRECTORY, NOW);

        assertTrue(DeviceCacheReloadStore.canSeedFromDeviceCache(
                DeviceCacheReloadStore.USER_DIRECTORY, NOW + 1_000L));
        assertFalse(DeviceCacheReloadStore.canSeedFromDeviceCache(
                DeviceCacheReloadStore.PLAYER_STATS, NOW + 1_000L));
        assertFalse(DeviceCacheReloadStore.canSeedFromDeviceCache(
                DeviceCacheReloadStore.USER_DIRECTORY,
                NOW + DeviceCachePolicy.FULL_RELOAD_INTERVAL_MS));
    }

    @Test
    public void clearOnlyForgetsTheGivenCollection() {
        DeviceCacheReloadStore.recordFullReload(DeviceCacheReloadStore.USER_DIRECTORY, NOW);
        DeviceCacheReloadStore.recordFullReload(DeviceCacheReloadStore.PLAYER_STATS, NOW);

        DeviceCacheReloadStore.clear(DeviceCacheReloadStore.USER_DIRECTORY);

        assertFalse(DeviceCacheReloadStore.canSeedFromDeviceCache(
                DeviceCacheReloadStore.USER_DIRECTORY, NOW));
        assertTrue(DeviceCacheReloadStore.canSeedFromDeviceCache(
                DeviceCacheReloadStore.PLAYER_STATS, NOW));
    }
}
