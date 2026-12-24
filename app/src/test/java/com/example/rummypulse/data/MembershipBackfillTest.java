package com.example.rummypulse.data;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import android.content.Context;

import org.junit.Test;

public class MembershipBackfillTest {

    @Test
    public void completionIsTrackedPerUser() {
        Context context = mock(Context.class);
        when(context.getApplicationContext()).thenReturn(context);
        when(context.getSharedPreferences(eq("rummypulse_membership_backfill"), anyInt()))
                .thenReturn(new InMemorySharedPreferences());

        assertFalse(MembershipBackfill.isComplete(context, "user-a"));

        MembershipBackfill.markComplete(context, "user-a");

        assertTrue(MembershipBackfill.isComplete(context, "user-a"));
        assertFalse(MembershipBackfill.isComplete(context, "user-b"));
    }
}
