package com.findyourtrain.app.core.work

/**
 * Local scheduling rules for the 4-hour pre-departure chart reminder.
 * Future departures inside the reminder window are eligible immediately.
 * Past departures are skipped so WorkManager never receives a negative delay.
 */
object ChartPreparedSchedulePolicy {
    const val REMINDER_LEAD_TIME_MS = 4L * 60L * 60L * 1_000L
    const val OFFICIAL_NTES_URL = "https://enquiry.indianrail.gov.in/ntes/"

    fun isValidPnr(value: String): Boolean =
        value.length == 10 && value.all(Char::isDigit)

    /** Null means past departure; zero means immediate; positive values are delays in milliseconds. */
    fun calculateDelayMs(nowMs: Long, departureAtMs: Long): Long? {
        if (departureAtMs <= nowMs) return null
        val reminderAtMs = departureAtMs - REMINDER_LEAD_TIME_MS
        return if (reminderAtMs <= nowMs) 0L else reminderAtMs - nowMs
    }
}
