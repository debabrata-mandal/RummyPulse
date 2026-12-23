package com.example.rummypulse.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Locale;
import java.util.TimeZone;

public class EditTimeFormatterTest {

    private static final Locale LOCALE = Locale.US;
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    // 2025-12-24 12:00:00 UTC
    private static final long NOW = 1_766_577_600_000L;
    private static final long MINUTE = 60_000L;

    @Test
    public void relative_coversEachBucket() {
        assertEquals("just now", EditTimeFormatter.relative(NOW - 30_000L, NOW, LOCALE, UTC));
        assertEquals("10 min ago", EditTimeFormatter.relative(NOW - 10 * MINUTE, NOW, LOCALE, UTC));
        assertEquals("3 hr ago", EditTimeFormatter.relative(NOW - 185 * MINUTE, NOW, LOCALE, UTC));
        assertEquals("1 day ago", EditTimeFormatter.relative(NOW - 25 * 60 * MINUTE, NOW, LOCALE, UTC));
        assertEquals("6 days ago",
                EditTimeFormatter.relative(NOW - 6 * 24 * 60 * MINUTE, NOW, LOCALE, UTC));
        assertEquals("Dec 14",
                EditTimeFormatter.relative(NOW - 10 * 24 * 60 * MINUTE, NOW, LOCALE, UTC));
    }

    @Test
    public void relative_clockSkewIntoFutureShowsJustNow() {
        assertEquals("just now", EditTimeFormatter.relative(NOW + 5 * MINUTE, NOW, LOCALE, UTC));
    }

    @Test
    public void startedAndEditedLine_hiddenWhenNeverEdited() {
        assertNull(EditTimeFormatter.startedAndEditedLine(
                "2025-12-24 10:58:00", 0L, NOW, LOCALE, UTC));
    }

    @Test
    public void startedAndEditedLine_shortensStartByAge() {
        long edited = NOW - 10 * MINUTE;
        assertEquals("Started 10:58 AM · Edited 10 min ago",
                EditTimeFormatter.startedAndEditedLine(
                        "2025-12-24 10:58:00", edited, NOW, LOCALE, UTC));
        assertEquals("Started Dec 20, 10:58 AM · Edited 10 min ago",
                EditTimeFormatter.startedAndEditedLine(
                        "2025-12-20 10:58:00", edited, NOW, LOCALE, UTC));
        assertEquals("Started Dec 20, 2024 · Edited 10 min ago",
                EditTimeFormatter.startedAndEditedLine(
                        "2024-12-20 10:58:00", edited, NOW, LOCALE, UTC));
    }

    @Test
    public void startedAndEditedLine_unparseableStartShowsEditOnly() {
        assertEquals("Edited 10 min ago",
                EditTimeFormatter.startedAndEditedLine(
                        "recently", NOW - 10 * MINUTE, NOW, LOCALE, UTC));
    }
}
