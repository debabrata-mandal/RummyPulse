package com.example.rummypulse.utils;

import android.net.Uri;

import androidx.annotation.Nullable;

import com.example.rummypulse.data.AppUserRepository;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.UserProfileChangeRequest;

/** Synchronizes Firebase Auth identity data and explicit provider profile responses. */
public final class ProfileSyncHelper {

    private ProfileSyncHelper() {
    }

    public static void reloadAndSync(
            FirebaseUser user,
            String provider,
            @Nullable AppUserRepository.AppUserCallback callback) {
        reloadAndSync(user, provider, null, false, callback);
    }

    public static void reloadAndSync(
            FirebaseUser user,
            String provider,
            @Nullable AppUserRepository.ProfileOverrides overrides,
            boolean forceProfileVersionRefresh,
            @Nullable AppUserRepository.AppUserCallback callback) {
        reloadAndSync(user, provider, overrides, forceProfileVersionRefresh, false, callback);
    }

    /** {@code reuseRecentSync} applies only without overrides, which exist only after sign-in. */
    public static void reloadAndSync(
            FirebaseUser user,
            String provider,
            @Nullable AppUserRepository.ProfileOverrides overrides,
            boolean forceProfileVersionRefresh,
            boolean reuseRecentSync,
            @Nullable AppUserRepository.AppUserCallback callback) {
        if (user == null) {
            if (callback != null) {
                callback.onFailure(new IllegalArgumentException("FirebaseUser cannot be null"));
            }
            return;
        }
        if (overrides == null) {
            new AppUserRepository().createOrUpdateUser(
                    user,
                    provider,
                    null,
                    forceProfileVersionRefresh,
                    reuseRecentSync,
                    callback);
            return;
        }
        String uid = user.getUid();
        user.reload().addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                reportFailure(callback, task.getException());
                return;
            }
            FirebaseUser freshUser = currentUser(uid, callback);
            if (freshUser == null) return;
            String photoUrl = overrides.photoUrl == null ? "" : overrides.photoUrl.trim();
            Uri existingPhoto = freshUser.getPhotoUrl();
            if (!photoUrl.isEmpty() && !photoUrl.equals(existingPhoto == null ? null : existingPhoto.toString())) {
                UserProfileChangeRequest request = new UserProfileChangeRequest.Builder().setPhotoUri(Uri.parse(photoUrl)).build();
                freshUser.updateProfile(request).addOnCompleteListener(updateTask -> {
                    if (!updateTask.isSuccessful()) {
                        reportFailure(callback, updateTask.getException());
                        return;
                    }
                    refreshTokenAndSync(uid, provider, overrides, forceProfileVersionRefresh, callback);
                });
            } else {
                refreshTokenAndSync(uid, provider, overrides, forceProfileVersionRefresh, callback);
            }
        });
    }

    private static void refreshTokenAndSync(String uid, String provider, AppUserRepository.ProfileOverrides overrides, boolean forceProfileVersionRefresh, @Nullable AppUserRepository.AppUserCallback callback) {
        FirebaseUser user = currentUser(uid, callback);
        if (user == null) return;
        // Even an unchanged Auth photo can have a stale picture claim in the cached token.
        user.getIdToken(true).addOnCompleteListener(task -> {
            if (!task.isSuccessful()) {
                reportFailure(callback, task.getException());
                return;
            }
            FirebaseUser freshUser = currentUser(uid, callback);
            if (freshUser == null) return;
            new AppUserRepository().createOrUpdateUser(freshUser, provider, overrides, forceProfileVersionRefresh, callback);
        });
    }

    @Nullable
    private static FirebaseUser currentUser(String uid, @Nullable AppUserRepository.AppUserCallback callback) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null || !uid.equals(user.getUid())) {
            reportFailure(callback, new IllegalStateException("Signed-in user changed during profile refresh"));
            return null;
        }
        return user;
    }

    private static void reportFailure(@Nullable AppUserRepository.AppUserCallback callback, @Nullable Exception error) {
        if (callback != null) callback.onFailure(error != null ? error : new IllegalStateException("Profile refresh failed"));
    }
}
