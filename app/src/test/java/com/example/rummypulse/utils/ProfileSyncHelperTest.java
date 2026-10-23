package com.example.rummypulse.utils;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import android.net.Uri;
import android.text.TextUtils;
import com.example.rummypulse.data.AppUserRepository;
import com.google.android.gms.tasks.OnCompleteListener;
import com.google.android.gms.tasks.Task;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GetTokenResult;
import com.google.firebase.auth.UserProfileChangeRequest;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

public class ProfileSyncHelperTest {
    private final FirebaseAuth auth = mock(FirebaseAuth.class);
    private final FirebaseUser user = mock(FirebaseUser.class);
    private final AppUserRepository.AppUserCallback callback = mock(AppUserRepository.AppUserCallback.class);
    private final Pending<Void> reload = new Pending<>();
    private final Pending<Void> update = new Pending<>();
    private final Pending<GetTokenResult> token = new Pending<>();
    private MockedStatic<FirebaseAuth> authStatic;
    private MockedStatic<Uri> uriStatic;
    private MockedStatic<TextUtils> textStatic;
    private MockedConstruction<AppUserRepository> repositories;
    private final AppUserRepository.ProfileOverrides overrides = new AppUserRepository.ProfileOverrides("Game name", " https://photo/new ");

    @Before public void setUp() {
        authStatic = mockStatic(FirebaseAuth.class);
        authStatic.when(FirebaseAuth::getInstance).thenReturn(auth);
        uriStatic = mockStatic(Uri.class);
        textStatic = mockStatic(TextUtils.class);
        textStatic.when(() -> TextUtils.isEmpty(any())).thenAnswer(call -> {
            CharSequence value = call.getArgument(0);
            return value == null || value.length() == 0;
        });
        Uri oldPhoto = mock(Uri.class);
        when(oldPhoto.toString()).thenReturn("https://photo/old");
        Uri newPhoto = mock(Uri.class);
        when(newPhoto.toString()).thenReturn("https://photo/new");
        uriStatic.when(() -> Uri.parse("https://photo/new")).thenReturn(newPhoto);
        when(user.getUid()).thenReturn("original");
        when(auth.getCurrentUser()).thenReturn(user);
        when(user.getPhotoUrl()).thenReturn(oldPhoto);
        when(user.reload()).thenReturn(reload.task);
        when(user.updateProfile(any())).thenReturn(update.task);
        when(user.getIdToken(true)).thenReturn(token.task);
        repositories = mockConstruction(AppUserRepository.class);
    }

    @After public void tearDown() {
        repositories.close();
        uriStatic.close();
        textStatic.close();
        authStatic.close();
    }

    private void start() { ProfileSyncHelper.reloadAndSync(user, "Google", overrides, true, true, callback); }
    private void noSync() { assertTrue(repositories.constructed().isEmpty()); }
    private void failed() { verify(callback).onFailure(any(Exception.class)); noSync(); }
    private void changeAccount(boolean signOut) {
        FirebaseUser other = mock(FirebaseUser.class);
        when(other.getUid()).thenReturn("other");
        when(auth.getCurrentUser()).thenReturn(signOut ? null : other);
    }

    @Test public void changedPhotoIsSavedBeforeTokenAndOneSync() {
        start();
        noSync();
        verify(user, never()).updateProfile(any());
        reload.succeed();
        ArgumentCaptor<UserProfileChangeRequest> request = ArgumentCaptor.forClass(UserProfileChangeRequest.class);
        verify(user).updateProfile(request.capture());
        assertEquals("https://photo/new", request.getValue().getPhotoUri().toString());
        assertNull(request.getValue().getDisplayName());
        verify(user, never()).getIdToken(anyBoolean());
        update.succeed();
        verify(user).getIdToken(true);
        noSync();
        token.succeed();
        assertEquals(1, repositories.constructed().size());
        verify(repositories.constructed().get(0)).createOrUpdateUser(user, "Google", overrides, true, callback);
        verifyNoInteractions(callback);
    }

    @Test public void unchangedPhotoSkipsWriteAndWaitsForToken() {
        Uri photo = mock(Uri.class);
        when(photo.toString()).thenReturn("https://photo/new");
        when(user.getPhotoUrl()).thenReturn(photo);
        start(); reload.succeed();
        verify(user, never()).updateProfile(any());
        verify(user).getIdToken(true);
        noSync();
        token.succeed();
        assertEquals(1, repositories.constructed().size());
    }

    private void missingPhoto(String photo) {
        ProfileSyncHelper.reloadAndSync(user, "Google", new AppUserRepository.ProfileOverrides(null, photo), false, callback);
        reload.succeed();
        verify(user, never()).updateProfile(any());
        verify(user).getIdToken(true);
        token.succeed();
        assertEquals(1, repositories.constructed().size());
    }
    @Test public void nullPhotoPreservesExistingPhoto() { missingPhoto(null); }
    @Test public void blankPhotoPreservesExistingPhoto() { missingPhoto(" \t "); }

    @Test public void startupReusesSyncWithoutAuthRequests() {
        ProfileSyncHelper.reloadAndSync(user, "Google", null, false, true, callback);
        verify(repositories.constructed().get(0)).createOrUpdateUser(user, "Google", null, false, true, callback);
        verifyNoInteractions(user, auth);
    }
    @Test public void reloadFailureStopsSync() {
        start(); reload.fail(); failed();
        verify(user, never()).updateProfile(any());
        verify(user, never()).getIdToken(anyBoolean());
    }
    @Test public void updateFailureStopsSync() {
        start(); reload.succeed(); update.fail(); failed();
        verify(user, never()).getIdToken(anyBoolean());
    }
    @Test public void tokenFailureStopsSync() { start(); reload.succeed(); update.succeed(); token.fail(); failed(); }
    @Test public void switchDuringReloadStopsPhotoWrite() {
        start(); changeAccount(false); reload.succeed(); failed();
        verify(user, never()).updateProfile(any());
    }
    @Test public void signOutDuringReloadStopsPhotoWrite() {
        start(); changeAccount(true); reload.succeed(); failed();
        verify(user, never()).updateProfile(any());
    }
    @Test public void switchDuringUpdateStopsTokenRefresh() {
        start(); reload.succeed(); changeAccount(false); update.succeed(); failed();
        verify(user, never()).getIdToken(anyBoolean());
    }
    @Test public void signOutDuringUpdateStopsTokenRefresh() {
        start(); reload.succeed(); changeAccount(true); update.succeed(); failed();
        verify(user, never()).getIdToken(anyBoolean());
    }
    @Test public void switchDuringTokenStopsSync() {
        start(); reload.succeed(); update.succeed(); changeAccount(false); token.succeed(); failed();
    }
    @Test public void signOutDuringTokenStopsSync() {
        start(); reload.succeed(); update.succeed(); changeAccount(true); token.succeed(); failed();
    }
    @Test public void nullUserReportsFailure() {
        ProfileSyncHelper.reloadAndSync(null, "Google", overrides, true, callback); failed();
        verifyNoInteractions(auth);
    }
    @Test public void nullUserWithoutCallbackIsSafe() {
        ProfileSyncHelper.reloadAndSync(null, "Google", null); noSync(); verifyNoInteractions(auth);
    }

    /** Hold each SDK completion independently, without depending on Android's main looper. */
    private static class Pending<T> {
        final Task<T> task;
        OnCompleteListener<T> listener;
        @SuppressWarnings("unchecked") Pending() {
            task = mock(Task.class);
            when(task.addOnCompleteListener(any())).thenAnswer(call -> {
                listener = call.getArgument(0);
                return task;
            });
        }
        void succeed() { when(task.isSuccessful()).thenReturn(true); assertNotNull(listener); listener.onComplete(task); }
        void fail() {
            when(task.isSuccessful()).thenReturn(false);
            when(task.getException()).thenReturn(new IllegalStateException("Auth request failed"));
            assertNotNull(listener); listener.onComplete(task);
        }
    }
}
