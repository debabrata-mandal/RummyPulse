package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class GameViewApprovalStatusTest {

    @Test
    public void fromFirestoreMatchesStoredValueIgnoringCase() {
        assertEquals(GameViewApprovalStatus.APPROVED,
                GameViewApprovalStatus.fromFirestore("approved"));
        assertEquals(GameViewApprovalStatus.REJECTED,
                GameViewApprovalStatus.fromFirestore("REJECTED"));
        assertEquals(GameViewApprovalStatus.REQUESTED,
                GameViewApprovalStatus.fromFirestore("Requested"));
    }

    @Test
    public void missingOrUnknownStatusIsTreatedAsRequested() {
        assertEquals(GameViewApprovalStatus.REQUESTED, GameViewApprovalStatus.fromFirestore(null));
        assertEquals(GameViewApprovalStatus.REQUESTED, GameViewApprovalStatus.fromFirestore(""));
        assertEquals(GameViewApprovalStatus.REQUESTED,
                GameViewApprovalStatus.fromFirestore("revoked"));
    }

    @Test
    public void viewApprovalExposesParsedStatus() {
        GameViewApproval approval = new GameViewApproval();
        approval.setStatus("Approved");
        assertEquals(GameViewApprovalStatus.APPROVED, approval.getStatusEnum());

        approval.setStatus(null);
        assertEquals(GameViewApprovalStatus.REQUESTED, approval.getStatusEnum());
    }
}
