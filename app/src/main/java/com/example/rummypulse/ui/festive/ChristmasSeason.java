package com.example.rummypulse.ui.festive;

import java.util.Calendar;

/**
 * Decides when the Christmas snow is shown: 1 to 29 December. From 30 December the
 * {@link NewYearSeason} fireworks take over.
 */
public final class ChristmasSeason {

    private ChristmasSeason() {
    }

    public static boolean isActive(Calendar date) {
        return date.get(Calendar.MONTH) == Calendar.DECEMBER && !NewYearSeason.isActive(date);
    }

    public static boolean isActiveNow() {
        return isActive(Calendar.getInstance());
    }
}
