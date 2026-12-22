package com.example.rummypulse.ui.festive;

import java.util.Calendar;

/** Decides when the Christmas decorations are shown: all of December through 6 January. */
public final class ChristmasSeason {

    private static final int LAST_JANUARY_DAY = 6;

    private ChristmasSeason() {
    }

    public static boolean isActive(Calendar date) {
        int month = date.get(Calendar.MONTH);
        return month == Calendar.DECEMBER
                || (month == Calendar.JANUARY && date.get(Calendar.DAY_OF_MONTH) <= LAST_JANUARY_DAY);
    }

    public static boolean isActiveNow() {
        return isActive(Calendar.getInstance());
    }
}
