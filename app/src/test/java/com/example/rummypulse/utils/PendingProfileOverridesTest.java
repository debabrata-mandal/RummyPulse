package com.example.rummypulse.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.net.Uri;

import com.example.rummypulse.data.AppUserRepository;
import com.google.android.gms.auth.api.signin.GoogleSignInAccount;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

public class PendingProfileOverridesTest {

    @Before
    public void setUp() {
        PendingProfileOverrides.clear();
    }

    @After
    public void tearDown() {
        PendingProfileOverrides.clear();
    }

    @Test
    public void overridesAreHandedOutOnlyOnce() {
        AppUserRepository.ProfileOverrides overrides =
                new AppUserRepository.ProfileOverrides("Alice", "https://img/a");
        PendingProfileOverrides.set(overrides);

        assertSame(overrides, PendingProfileOverrides.consumeOverrides());
        assertNull(PendingProfileOverrides.consumeOverrides());
    }

    @Test
    public void settingOverridesRequestsOneProfileVersionRefresh() {
        PendingProfileOverrides.set(new AppUserRepository.ProfileOverrides("Alice", null));

        assertTrue(PendingProfileOverrides.consumeForceProfileVersionRefresh());
        assertFalse(PendingProfileOverrides.consumeForceProfileVersionRefresh());
    }

    @Test
    public void refreshFlagAndOverridesAreConsumedIndependently() {
        PendingProfileOverrides.set(new AppUserRepository.ProfileOverrides("Alice", null));

        PendingProfileOverrides.consumeOverrides();

        assertTrue(PendingProfileOverrides.consumeForceProfileVersionRefresh());
    }

    @Test
    public void settingNullCancelsAPendingRefresh() {
        PendingProfileOverrides.set(new AppUserRepository.ProfileOverrides("Alice", null));

        PendingProfileOverrides.set(null);

        assertNull(PendingProfileOverrides.consumeOverrides());
        assertFalse(PendingProfileOverrides.consumeForceProfileVersionRefresh());
    }

    @Test
    public void googleAccount_capturesNameAndPhotoAndForcesRefresh() {
        Uri photo = mock(Uri.class);
        when(photo.toString()).thenReturn("https://lh3/photo.jpg");
        GoogleSignInAccount account = mock(GoogleSignInAccount.class);
        when(account.getDisplayName()).thenReturn("Alice Smith");
        when(account.getPhotoUrl()).thenReturn(photo);

        PendingProfileOverrides.setFromGoogleAccount(account);

        AppUserRepository.ProfileOverrides overrides = PendingProfileOverrides.consumeOverrides();
        assertEquals("Alice Smith", overrides.displayName);
        assertEquals("https://lh3/photo.jpg", overrides.photoUrl);
        assertTrue(PendingProfileOverrides.consumeForceProfileVersionRefresh());
    }

    @Test
    public void googleAccountWithoutPhoto_keepsNameAndNullPhoto() {
        GoogleSignInAccount account = mock(GoogleSignInAccount.class);
        when(account.getDisplayName()).thenReturn("Bob");

        PendingProfileOverrides.setFromGoogleAccount(account);

        AppUserRepository.ProfileOverrides overrides = PendingProfileOverrides.consumeOverrides();
        assertEquals("Bob", overrides.displayName);
        assertNull(overrides.photoUrl);
    }

    @Test
    public void nullGoogleAccount_clearsEarlierPendingState() {
        PendingProfileOverrides.set(new AppUserRepository.ProfileOverrides("Alice", null));

        PendingProfileOverrides.setFromGoogleAccount(null);

        assertNull(PendingProfileOverrides.consumeOverrides());
        assertFalse(PendingProfileOverrides.consumeForceProfileVersionRefresh());
    }
}
