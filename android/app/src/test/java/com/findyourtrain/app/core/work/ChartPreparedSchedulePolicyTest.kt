package com.findyourtrain.app.core.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartPreparedSchedulePolicyTest {
    @Test
    fun departureMoreThanFourHoursAwaySchedulesPositiveDelay() {
        val now = 1_000_000L
        val departure = now + 10L * 60L * 60L * 1_000L

        assertEquals(
            6L * 60L * 60L * 1_000L,
            ChartPreparedSchedulePolicy.calculateDelayMs(now, departure)
        )
    }

    @Test
    fun departureInsideFourHourWindowTriggersImmediately() {
        val now = 5_000_000L
        val departure = now + 90L * 60L * 1_000L

        assertEquals(0L, ChartPreparedSchedulePolicy.calculateDelayMs(now, departure))
        assertEquals(
            0L,
            ChartPreparedSchedulePolicy.calculateDelayMs(
                now,
                now + ChartPreparedSchedulePolicy.REMINDER_LEAD_TIME_MS
            )
        )
    }

    @Test
    fun pastDepartureIsSkippedWithoutNegativeDelay() {
        val now = 9_000_000L

        assertNull(ChartPreparedSchedulePolicy.calculateDelayMs(now, now - 1L))
        assertNull(ChartPreparedSchedulePolicy.calculateDelayMs(now, now))
    }

    @Test
    fun officialNtesUrlRemainsBareAndContainsNoPnrParameters() {
        val url = ChartPreparedSchedulePolicy.OFFICIAL_NTES_URL

        assertEquals("https://enquiry.indianrail.gov.in/ntes/", url)
        assertFalse(url.contains("?"))
        assertFalse(url.contains("#"))
        assertFalse(url.contains("0123456789"))
        assertTrue(ChartPreparedSchedulePolicy.isValidPnr("0123456789"))
        assertFalse(ChartPreparedSchedulePolicy.isValidPnr("123456789"))
    }
}
