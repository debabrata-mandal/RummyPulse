package com.example.rummypulse.utils;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Formats the "Started … · Edited … ago" text shown for games. Pure so it can be unit tested.
 */
public final class EditTimeFormatter {

    private static final long MINUTE_MS = 60_000L;
    private static final String CREATION_PATTERN = "yyyy-MM-dd HH:mm:ss";

    private EditTimeFormatter() {
    }

    /** Returns e.g. "just now", "10 min ago", "3 hr ago", "2 days ago", or "Dec 24" after a week. */
    public static String relative(long editedAtMillis, long nowMillis,
            Locale locale, TimeZone timeZone) {
        long minutes = Math.max(0L, nowMillis - editedAtMillis) / MINUTE_MS;
        if (minutes < 1) {
            return "just now";
        }
        if (minutes < 60) {
            return minutes + " min ago";
        }
        long hours = minutes / 60;
        if (hours < 24) {
            return hours + " hr ago";
        }
        long days = hours / 24;
        if (days < 7) {
            return days == 1 ? "1 day ago" : days + " days ago";
        }
        return format("MMM d", editedAtMillis, locale, timeZone);
    }

    /** Short start time: "10:58 AM" today, "Dec 24, 10:58 AM" this year, else "Dec 24, 2025". */
    public static String startedShort(long createdAtMillis, long nowMillis,
            Locale locale, TimeZone timeZone) {
        Calendar created = Calendar.getInstance(timeZone, locale);
        created.setTimeInMillis(createdAtMillis);
        Calendar now = Calendar.getInstance(timeZone, locale);
        now.setTimeInMillis(nowMillis);
        boolean sameYear = created.get(Calendar.YEAR) == now.get(Calendar.YEAR);
        if (sameYear && created.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)) {
            return format("hh:mm a", createdAtMillis, locale, timeZone);
        }
        if (sameYear) {
            return format("MMM d, hh:mm a", createdAtMillis, locale, timeZone);
        }
        return format("MMM d, yyyy", createdAtMillis, locale, timeZone);
    }

    /**
     * Card line for an edited game, or {@code null} when it has never been edited so callers keep
     * their existing "Started …" text.
     */
    public static String startedAndEditedLine(String creationDateTime, long editedAtMillis,
            long nowMillis, Locale locale, TimeZone timeZone) {
        if (editedAtMillis <= 0L) {
            return null;
        }
        String edited = "Edited " + relative(editedAtMillis, nowMillis, locale, timeZone);
        long createdAtMillis = parseCreationMillis(creationDateTime, locale, timeZone);
        if (createdAtMillis <= 0L) {
            return edited;
        }
        return "Started " + startedShort(createdAtMillis, nowMillis, locale, timeZone)
                + " · " + edited;
    }

    public static String startedAndEditedLine(String creationDateTime, long editedAtMillis) {
        return startedAndEditedLine(creationDateTime, editedAtMillis,
                System.currentTimeMillis(), Locale.getDefault(), TimeZone.getDefault());
    }

    public static String relative(long editedAtMillis) {
        return relative(editedAtMillis, System.currentTimeMillis(),
                Locale.getDefault(), TimeZone.getDefault());
    }

    /** Parses the dashboard "yyyy-MM-dd HH:mm:ss" creation string; returns 0 when unparseable. */
    static long parseCreationMillis(String creationDateTime, Locale locale, TimeZone timeZone) {
        if (creationDateTime == null || creationDateTime.trim().isEmpty()) {
            return 0L;
        }
        try {
            SimpleDateFormat parser = new SimpleDateFormat(CREATION_PATTERN, locale);
            parser.setTimeZone(timeZone);
            Date parsed = parser.parse(creationDateTime.trim());
            return parsed == null ? 0L : parsed.getTime();
        } catch (java.text.ParseException e) {
            return 0L;
        }
    }

    private static String format(String pattern, long millis, Locale locale, TimeZone timeZone) {
        SimpleDateFormat formatter = new SimpleDateFormat(pattern, locale);
        formatter.setTimeZone(timeZone);
        return formatter.format(new Date(millis));
    }
}
