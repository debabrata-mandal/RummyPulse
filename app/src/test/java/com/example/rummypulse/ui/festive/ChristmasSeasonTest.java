package com.example.rummypulse.ui.festive;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Calendar;

public class ChristmasSeasonTest {

    private static Calendar date(int year, int month, int day) {
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(year, month, day);
        return calendar;
    }

    @Test
    public void activeFromFirstOfDecemberThroughSixthOfJanuary() {
        assertTrue(ChristmasSeason.isActive(date(2026, Calendar.DECEMBER, 1)));
        assertTrue(ChristmasSeason.isActive(date(2026, Calendar.DECEMBER, 31)));
        assertTrue(ChristmasSeason.isActive(date(2027, Calendar.JANUARY, 6)));
    }

    @Test
    public void inactiveOutsideTheSeason() {
        assertFalse(ChristmasSeason.isActive(date(2026, Calendar.NOVEMBER, 30)));
        assertFalse(ChristmasSeason.isActive(date(2027, Calendar.JANUARY, 7)));
        assertFalse(ChristmasSeason.isActive(date(2027, Calendar.JULY, 15)));
    }
}
