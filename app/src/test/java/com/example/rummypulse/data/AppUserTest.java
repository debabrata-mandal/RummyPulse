package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class AppUserTest {

    @Test
    public void managedProfileIsRecognisedFromProfileTypeOrProvider() {
        AppUser byType = new AppUser();
        byType.setProfileType("MANAGED");
        byType.setProvider("google");
        assertTrue(byType.isManagedProfile());

        AppUser byProvider = new AppUser();
        byProvider.setProvider("Managed");
        assertTrue(byProvider.isManagedProfile());
    }

    @Test
    public void signInProfilesAreNotManaged() {
        AppUser user = new AppUser("uid", "google", UserRole.REGULAR_USER, "a@b.c", "A");
        assertFalse(user.isManagedProfile());

        user.setProfileType("standard");
        assertFalse(user.isManagedProfile());
    }

    @Test
    public void actualNameFallsBackToGoogleDisplayName() {
        AppUser user = new AppUser();
        assertNull(user.getActualName());

        user.setGoogleDisplayName("Google Name");
        assertEquals("Google Name", user.getActualName());

        user.setActualName("Real Name");
        assertEquals("Real Name", user.getActualName());
    }
}
