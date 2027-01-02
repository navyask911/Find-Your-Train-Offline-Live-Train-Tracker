package com.findyourtrain.app.data.timetable

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimetablePositionEstimatorTest {
    private val today = LocalDate.of(2027, 1, 2)
    private val multiDayStops = listOf(
        point("SBC", 18 * 60 + 10, 18 * 60 + 20, 0.0, 1),
        point("UBL", 22 * 60 + 50, 23 * 60, 100.0, 2),
        point("DWR", 1_440 + 7 * 60 + 55, 1_440 + 8 * 60, 450.0, 3),
        point("BPL", 1_440 + 17 * 60 + 50, 1_440 + 18 * 60, 1_050.0, 4),
        point("GWL", 2_880 + 7 * 60 + 50, 2_880 + 8 * 60, 1_700.0, 5),
        point("AGC", 2_880 + 16 * 60 + 50, 2_880 + 17 * 60, 2_200.0, 6),
        point("NDLS", 2_880 + 23 * 60 + 30, 2_880 + 23 * 60 + 30, 2_400.0, 7)
    )

    @Test
    fun dailyMultiDayTrainResolvesThreeConcurrentOriginDatesAtTheSameWallClockTime() {
        val sameWallClock = today.atTime(18, 30)
            .atZone(TimetablePositionEstimator.IST)
            .toInstant()
            .toEpochMilli()

        val day1 = estimate(today, sameWallClock)
        val day2 = estimate(today.minusDays(1), sameWallClock)
        val day3 = estimate(today.minusDays(2), sameWallClock)

        assertEquals(TimetableRunState.IN_PROGRESS, day1?.state)
        assertEquals(TimetableRunState.IN_PROGRESS, day2?.state)
        assertEquals(TimetableRunState.IN_PROGRESS, day3?.state)
        assertEquals("SBC", day1?.stationCode)
        assertEquals("BPL", day2?.stationCode)
        assertEquals("AGC", day3?.stationCode)

        assertEquals(3.7037, day1!!.distanceKm, 0.01)
        assertEquals(3.7037f / 2_400f, day1.progressFraction, 0.0001f)
        assertEquals(1_073.494f / 2_400f, day2!!.progressFraction, 0.0001f)
        assertEquals(2_246.1538f / 2_400f, day3!!.progressFraction, 0.0001f)
        assertTrue(day1.progressFraction < day2.progressFraction)
        assertTrue(day2.progressFraction < day3.progressFraction)
    }

    @Test
    fun reportsNotYetDepartedAndShowsOriginCountdown() {
        val start = originInstant(today)
        val tenMinutesBefore = start.minusSeconds(10 * 60L)
        val estimate = TimetablePositionEstimator.estimate(
            stops = multiDayStops,
            runDays = 127,
            journeyStartDate = today,
            nowMs = tenMinutesBefore.toEpochMilli()
        )

        assertEquals(TimetableRunState.NOT_YET_DEPARTED, estimate?.state)
        assertEquals("SBC", estimate?.stationCode)
        assertEquals(10L, estimate?.minutesRemaining)
        assertEquals(0f, estimate?.progressFraction)
    }

    @Test
    fun keepsTrainAtStationDuringScheduledHalt() {
        val estimate = estimateAtElapsed(today, 817)

        assertEquals(TimetableRunState.IN_PROGRESS, estimate?.state)
        assertEquals("DWR", estimate?.stationCode)
        assertEquals("BPL", estimate?.nextStationCode)
        assertEquals(450.0, estimate?.distanceKm ?: -1.0, 0.001)
        assertEquals(3L, estimate?.minutesRemaining)
        assertEquals(0f, estimate?.segmentFraction)
    }

    @Test
    fun interpolatesSmoothlyBetweenScheduledStops() {
        val estimate = estimateAtElapsed(today, 100)
        val expectedSegmentFraction = 100f / 270f
        val expectedDistance = 100.0 * expectedSegmentFraction

        assertEquals(TimetableRunState.IN_PROGRESS, estimate?.state)
        assertEquals("SBC", estimate?.stationCode)
        assertEquals("UBL", estimate?.nextStationCode)
        assertEquals(expectedSegmentFraction, estimate?.segmentFraction ?: -1f, 0.0001f)
        assertEquals(expectedDistance, estimate?.distanceKm ?: -1.0, 0.01)
    }

    @Test
    fun reportsArrivedWhenElapsedTimeReachesOrExceedsJourneyDuration() {
        val estimate = estimateAtElapsed(today, 3_190)

        assertEquals(TimetableRunState.ARRIVED, estimate?.state)
        assertEquals("NDLS", estimate?.stationCode)
        assertEquals(1f, estimate?.progressFraction)
        assertEquals(0L, estimate?.minutesRemaining)
    }

    @Test
    fun rollsDayOneToDayTwoAcrossMidnightUsingOriginDepartureDate() {
        val overnightStops = listOf(
            point("SBC", 23 * 60 + 40, 23 * 60 + 50, 0.0, 1),
            point("MYS", 1_440 + 30, 1_440 + 35, 100.0, 2)
        )
        val afterMidnight = today.plusDays(1).atTime(0, 10)
            .atZone(TimetablePositionEstimator.IST)
            .toInstant()
            .toEpochMilli()

        val estimate = TimetablePositionEstimator.estimate(
            stops = overnightStops,
            runDays = 127,
            journeyStartDate = today,
            nowMs = afterMidnight
        )

        assertEquals(TimetableRunState.IN_PROGRESS, estimate?.state)
        assertEquals("MYS", estimate?.stationCode)
        assertEquals(50.0, estimate?.distanceKm ?: -1.0, 0.01)
        assertEquals(0.5f, estimate?.progressFraction ?: -1f, 0.0001f)
    }

    @Test
    fun runSelectorSkipsNonRunningWeekdaysAndNumbersDaysByCalendarAge() {
        val thursday = LocalDate.of(2027, 1, 7)
        val tuesdayAndThursday = (1 shl 1) or (1 shl 3)

        val options = TimetablePositionEstimator.journeyStartRunOptions(
            stops = multiDayStops,
            runDays = tuesdayAndThursday,
            today = thursday
        )

        assertEquals(listOf(thursday, thursday.minusDays(2)), options.map { it.originDepartureDate })
        assertEquals(listOf(1, 3), options.map { it.dayNumber })
        assertEquals(
            listOf("Started Today (Day 1)", "Started 2 Days Ago (Day 3)"),
            options.map { it.label }
        )
        assertTrue(options.all {
            TimetablePositionEstimator.isScheduledOn(it.originDepartureDate, tuesdayAndThursday)
        })
        assertFalse(TimetablePositionEstimator.isScheduledOn(thursday.minusDays(1), tuesdayAndThursday))
    }

    @Test
    fun searchDateAtIntermediateFromStationResolvesToTheCorrectOriginDepartureDate() {
        val originDate = TimetablePositionEstimator.originDepartureDateForStationDeparture(
            stops = multiDayStops,
            stationCode = "BPL",
            stationDepartureDate = today
        )

        assertEquals(today.minusDays(1), originDate)
        assertEquals(today.plusDays(2), TimetablePositionEstimator.dateForRunDay(today, 1 shl 0))
        assertEquals(today, TimetablePositionEstimator.dateForRunDay(today, null))
    }

    @Test
    fun doesNotEstimateARunOnADisabledOriginWeekday() {
        val mondayOnly = 1
        val estimate = TimetablePositionEstimator.estimate(
            stops = multiDayStops,
            runDays = mondayOnly,
            journeyStartDate = today,
            nowMs = today.atTime(21, 0).atZone(TimetablePositionEstimator.IST).toInstant().toEpochMilli()
        )

        assertEquals(TimetableRunState.NOT_SCHEDULED, estimate?.state)
    }

    @Test
    fun keepsCompatibilityWithRowsThatWrapClockTimesWithoutExplicitDayOffsets() {
        val unoffsetStops = listOf(
            point("SBC", 23 * 60 + 40, 23 * 60 + 50, 0.0, 1),
            point("MYS", 30, 35, 100.0, 2)
        )
        val afterMidnight = today.plusDays(1).atTime(0, 10)
            .atZone(TimetablePositionEstimator.IST)
            .toInstant()
            .toEpochMilli()

        val estimate = TimetablePositionEstimator.estimate(
            stops = unoffsetStops,
            runDays = 127,
            journeyStartDate = today,
            nowMs = afterMidnight
        )

        assertEquals(TimetableRunState.IN_PROGRESS, estimate?.state)
        assertEquals(50.0, estimate?.distanceKm ?: -1.0, 0.01)
    }

    private fun estimate(startDate: LocalDate, nowMs: Long) =
        TimetablePositionEstimator.estimate(
            stops = multiDayStops,
            runDays = 127,
            journeyStartDate = startDate,
            nowMs = nowMs
        )

    private fun estimateAtElapsed(startDate: LocalDate, elapsedMinutes: Long) =
        TimetablePositionEstimator.estimate(
            stops = multiDayStops,
            runDays = 127,
            journeyStartDate = startDate,
            nowMs = originInstant(startDate).plusSeconds(elapsedMinutes * 60L).toEpochMilli()
        )

    private fun originInstant(date: LocalDate) =
        date.atStartOfDay(TimetablePositionEstimator.IST)
            .plusMinutes(18 * 60L + 20L)
            .toInstant()

    private fun point(
        stationCode: String,
        arrivalMin: Int,
        departureMin: Int,
        distanceKm: Double,
        stopSequence: Int
    ) = TimetableSchedulePoint(
        stationCode = stationCode,
        stationName = stationCode,
        arrivalMin = arrivalMin,
        departureMin = departureMin,
        distanceKm = distanceKm,
        stopSequence = stopSequence
    )
}
