package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.time.Instant;
import java.util.Date;

public class PlayerStatsKeysTest {

    private static Date at(String isoInstant) {
        return Date.from(Instant.parse(isoInstant));
    }

    @Test
    public void monthKeyUsesIndiaTimeRatherThanUtc() {
        // 18:00 UTC on 31 Jan is 23:30 IST, still January.
        assertEquals("2026-01", PlayerStatsKeys.monthKey(at("2026-01-31T18:00:00Z")));
        // 20:00 UTC on 31 Jan is 01:30 IST on 1 Feb.
        assertEquals("2026-02", PlayerStatsKeys.monthKey(at("2026-01-31T20:00:00Z")));
    }

    @Test
    public void monthKeyIsZeroPadded() {
        assertEquals("2026-09", PlayerStatsKeys.monthKey(at("2026-09-15T06:00:00Z")));
        assertEquals("2026-12", PlayerStatsKeys.monthKey(at("2026-12-15T06:00:00Z")));
    }

    @Test
    public void weekKeyFollowsIsoWeekNumbering() {
        assertEquals("2026-W36", PlayerStatsKeys.weekKey(at("2026-09-01T06:00:00Z")));
        // Weeks start on Monday: Sunday 4 Jan 2026 closes W01 and Monday 5 Jan opens W02.
        assertEquals("2026-W01", PlayerStatsKeys.weekKey(at("2026-01-04T06:00:00Z")));
        assertEquals("2026-W02", PlayerStatsKeys.weekKey(at("2026-01-05T06:00:00Z")));
    }

    @Test
    public void earlyJanuaryCanBelongToPreviousIsoYear() {
        // 1 Jan 2021 is a Friday, so it is in week 53 of 2020.
        assertEquals("2020-W53", PlayerStatsKeys.weekKey(at("2021-01-01T06:00:00Z")));
        // 3 Jan 2027 is a Sunday that closes week 53 of 2026; the next day starts 2027-W01.
        assertEquals("2026-W53", PlayerStatsKeys.weekKey(at("2027-01-03T06:00:00Z")));
        assertEquals("2027-W01", PlayerStatsKeys.weekKey(at("2027-01-04T06:00:00Z")));
    }

    @Test
    public void lateDecemberCanBelongToNextIsoYear() {
        // 29 Dec 2025 is the Monday of the week holding Thursday 1 Jan 2026.
        assertEquals("2026-W01", PlayerStatsKeys.weekKey(at("2025-12-29T06:00:00Z")));
        assertEquals("2025-W01", PlayerStatsKeys.weekKey(at("2024-12-30T06:00:00Z")));
    }

    @Test
    public void weekBoundaryIsMondayMidnightInIndiaTime() {
        // Sunday 29 Dec 2024 23:30 IST is still week 52 of 2024.
        assertEquals("2024-W52", PlayerStatsKeys.weekKey(at("2024-12-29T18:00:00Z")));
        // Monday 30 Dec 2024 01:30 IST, although still Sunday in UTC.
        assertEquals("2025-W01", PlayerStatsKeys.weekKey(at("2024-12-29T20:00:00Z")));
    }
}
