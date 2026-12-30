package com.example.rummypulse.ui.festive;

import java.util.Calendar;

/** Decides when the New Year fireworks are shown: 30 December through 6 January. */
public final class NewYearSeason {

    private static final int FIRST_DECEMBER_DAY = 30;
    private static final int LAST_JANUARY_DAY = 6;

    private NewYearSeason() {
    }

    public static boolean isActive(Calendar date) {
        int month = date.get(Calendar.MONTH);
        int day = date.get(Calendar.DAY_OF_MONTH);
        return (month == Calendar.DECEMBER && day >= FIRST_DECEMBER_DAY)
                || (month == Calendar.JANUARY && day <= LAST_JANUARY_DAY);
    }

    public static boolean isActiveNow() {
        return isActive(Calendar.getInstance());
    }

    /** The year being welcomed: next year in late December, the current year in January. */
    public static int celebratedYear(Calendar date) {
        int year = date.get(Calendar.YEAR);
        return date.get(Calendar.MONTH) == Calendar.DECEMBER ? year + 1 : year;
    }
}
