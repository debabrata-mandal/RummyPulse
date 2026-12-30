package com.example.rummypulse.ui.festive;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Calendar;

public class NewYearSeasonTest {

    private static Calendar date(int year, int month, int day) {
        Calendar calendar = Calendar.getInstance();
        calendar.clear();
        calendar.set(year, month, day);
        return calendar;
    }

    @Test
    public void activeFromThirtiethOfDecemberThroughSixthOfJanuary() {
        assertTrue(NewYearSeason.isActive(date(2026, Calendar.DECEMBER, 30)));
        assertTrue(NewYearSeason.isActive(date(2027, Calendar.JANUARY, 1)));
        assertTrue(NewYearSeason.isActive(date(2027, Calendar.JANUARY, 6)));
    }

    @Test
    public void inactiveOutsideTheSeason() {
        assertFalse(NewYearSeason.isActive(date(2026, Calendar.DECEMBER, 29)));
        assertFalse(NewYearSeason.isActive(date(2027, Calendar.JANUARY, 7)));
        assertFalse(NewYearSeason.isActive(date(2027, Calendar.JULY, 31)));
    }

    @Test
    public void celebratesNextYearInLateDecemberAndCurrentYearInJanuary() {
        assertEquals(2027, NewYearSeason.celebratedYear(date(2026, Calendar.DECEMBER, 30)));
        assertEquals(2027, NewYearSeason.celebratedYear(date(2027, Calendar.JANUARY, 6)));
    }
}
