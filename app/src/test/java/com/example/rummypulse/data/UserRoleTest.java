package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class UserRoleTest {

    @Test
    public void fromStringMatchesStoredValueIgnoringCase() {
        assertEquals(UserRole.ADMIN_USER, UserRole.fromString("admin_user"));
        assertEquals(UserRole.ADMIN_USER, UserRole.fromString("Admin_User"));
        assertEquals(UserRole.REGULAR_USER, UserRole.fromString("REGULAR_USER"));
    }

    @Test
    public void fromStringFallsBackToRegularUser() {
        assertEquals(UserRole.REGULAR_USER, UserRole.fromString(null));
        assertEquals(UserRole.REGULAR_USER, UserRole.fromString(""));
        assertEquals(UserRole.REGULAR_USER, UserRole.fromString("admin"));
        assertEquals(UserRole.REGULAR_USER, UserRole.fromString(" admin_user "));
    }

    @Test
    public void toStringRoundTripsThroughFromString() {
        for (UserRole role : UserRole.values()) {
            assertEquals(role, UserRole.fromString(role.toString()));
        }
    }
}
