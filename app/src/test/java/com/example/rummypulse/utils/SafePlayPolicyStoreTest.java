package com.example.rummypulse.utils;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.rummypulse.data.SafePlayPolicy;

import org.junit.Before;
import org.junit.Test;

public class SafePlayPolicyStoreTest {

    private Context context;
    private SharedPreferences preferences;
    private SharedPreferences.Editor editor;

    @Before
    public void setUp() {
        context = mock(Context.class);
        preferences = mock(SharedPreferences.class);
        editor = mock(SharedPreferences.Editor.class);
        when(context.getApplicationContext()).thenReturn(context);
        when(context.getSharedPreferences(anyString(), anyInt())).thenReturn(preferences);
        when(preferences.edit()).thenReturn(editor);
        when(editor.putInt(anyString(), anyInt())).thenReturn(editor);
        when(editor.clear()).thenReturn(editor);
    }

    @Test
    public void acceptanceIsCurrentOnlyAtOrAboveCurrentPolicyVersion() {
        when(preferences.getInt("accepted_version_uid-1", 0))
                .thenReturn(SafePlayPolicy.CURRENT_VERSION);
        when(preferences.getInt("accepted_version_uid-2", 0))
                .thenReturn(SafePlayPolicy.CURRENT_VERSION - 1);
        when(preferences.getInt("accepted_version_uid-3", 0))
                .thenReturn(SafePlayPolicy.CURRENT_VERSION + 1);

        assertTrue(SafePlayPolicyStore.hasCurrentAcceptance(context, "uid-1"));
        assertFalse(SafePlayPolicyStore.hasCurrentAcceptance(context, "uid-2"));
        assertTrue(SafePlayPolicyStore.hasCurrentAcceptance(context, "uid-3"));
    }

    @Test
    public void acceptanceIsScopedToTheUserId() {
        when(preferences.getInt("accepted_version_uid-1", 0))
                .thenReturn(SafePlayPolicy.CURRENT_VERSION);

        assertFalse(SafePlayPolicyStore.hasCurrentAcceptance(context, "uid-other"));
    }

    @Test
    public void missingContextOrUserId_isNeverAccepted() {
        assertFalse(SafePlayPolicyStore.hasCurrentAcceptance(null, "uid-1"));
        assertFalse(SafePlayPolicyStore.hasCurrentAcceptance(context, null));
        assertFalse(SafePlayPolicyStore.hasCurrentAcceptance(context, ""));
        verify(context, never()).getSharedPreferences(anyString(), anyInt());
    }

    @Test
    public void cacheCurrentAcceptance_storesCurrentVersionUnderUserKey() {
        SafePlayPolicyStore.cacheCurrentAcceptance(context, "uid-9");

        verify(context).getSharedPreferences(eq("rummypulse_safe_play_policy"), eq(Context.MODE_PRIVATE));
        verify(editor).putInt("accepted_version_uid-9", SafePlayPolicy.CURRENT_VERSION);
        verify(editor).apply();
    }

    @Test
    public void cacheCurrentAcceptance_ignoresMissingUserId() {
        SafePlayPolicyStore.cacheCurrentAcceptance(context, "");
        SafePlayPolicyStore.cacheCurrentAcceptance(null, "uid-9");

        verifyNoInteractions(preferences, editor);
    }

    @Test
    public void clearAll_wipesEveryCachedAcceptance() {
        SafePlayPolicyStore.clearAll(context);
        SafePlayPolicyStore.clearAll(null);

        verify(editor).clear();
        verify(editor).apply();
    }
}
