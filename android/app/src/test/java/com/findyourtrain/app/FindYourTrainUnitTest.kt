package com.findyourtrain.app

import com.findyourtrain.app.core.tracking.AlarmMode
import com.findyourtrain.app.core.tracking.CellPing
import com.findyourtrain.app.core.tracking.DestinationAlarmConfig
import com.findyourtrain.app.core.tracking.RollingCellTracker
import com.findyourtrain.app.core.tracking.TravelDirection
import com.findyourtrain.app.core.sync.SupabaseApiContract
import com.findyourtrain.app.core.util.PlatformConsensus
import com.findyourtrain.app.core.updater.SupabaseStorageContract
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.data.timetable.HybridLocationMatcher
import com.findyourtrain.app.data.timetable.StationEntity
import com.findyourtrain.app.data.timetable.StationRoutePoint
import com.findyourtrain.app.data.timetable.StationSearchTerms
import com.findyourtrain.app.data.timetable.TimetablePositionEstimator
import com.findyourtrain.app.data.timetable.TimetableRunState
import com.findyourtrain.app.data.timetable.TimetableSchedulePoint
import java.time.LocalDate
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM unit tests for Find Your Train core logic (Phase 6).
 */
class FindYourTrainUnitTest {

    @Test
    fun supabaseClient_acceptsPublishableKeyWithoutJwtAssumptions() {
        val client = com.findyourtrain.app.core.sync.SupabaseSyncClient(
            supabaseUrl = SupabaseApiContract.PROJECT_URL,
            publishableKey = "sb_publishable_test"
        )
        assertTrue(client.isConfigured)
    }

    @Test
    fun supabaseClient_staysOfflineWhenBuildConfigurationIsBlank() {
        val client = com.findyourtrain.app.core.sync.SupabaseSyncClient(
            supabaseUrl = "",
            publishableKey = ""
        )
        assertFalse(client.isConfigured)
    }

    @Test
    fun supabaseClient_rejectsAnyProjectOtherThanFindYourTrain() {
        val client = com.findyourtrain.app.core.sync.SupabaseSyncClient(
            supabaseUrl = "https://another-project.supabase.co",
            publishableKey = "sb_publishable_test"
        )
        assertFalse(client.isConfigured)
    }

    @Test
    fun supabaseApiContract_matchesAuditedLiveSchemaAndValidatesInputs() {
        assertEquals("created_at", SupabaseApiContract.TRAIN_PINGS_TIMESTAMP_COLUMN)
        assertEquals("status_note", SupabaseApiContract.MANUAL_REPORT_STATUS_COLUMN)
        assertTrue(SupabaseApiContract.hasRequiredMnc(404))
        assertFalse(SupabaseApiContract.hasRequiredMnc(null))
        assertEquals("12609", SupabaseApiContract.normalizeTrainNumber(12609))
        assertNull(SupabaseApiContract.normalizeTrainNumber(0))
        assertNull(SupabaseApiContract.normalizeTrainNumber(100000))
        assertEquals("MYS", SupabaseApiContract.normalizeStationCode(" mys "))
        assertNull(SupabaseApiContract.normalizeStationCode("M"))
        assertEquals("ARRIVED", SupabaseApiContract.normalizeEventType("arrived"))
        assertNull(SupabaseApiContract.normalizeEventType("CANCELLED"))
        assertTrue(SupabaseApiContract.isReporterHash("a".repeat(64)))
        assertFalse(SupabaseApiContract.isReporterHash("not-a-hash"))
    }

    @Test
    fun supabaseStorageContract_acceptsOnlyContentAddressedObjectsInTargetBucket() {
        val sha = "a".repeat(64)
        val valid = "https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/" +
            "fytt-public-assets/bundles/timetable/v202613/$sha/timetable.db.gz"
        assertTrue(SupabaseStorageContract.isAllowedManifestUrl(SupabaseStorageContract.STORAGE_MANIFEST_URL))
        assertTrue(SupabaseStorageContract.isAllowedDatabaseUrl(valid, "timetable", 202613, sha))
        assertFalse(
            SupabaseStorageContract.isAllowedDatabaseUrl(
                valid.replace("iqkglamxzvjgjuntojgg", "another-project"),
                "timetable",
                202613,
                sha
            )
        )
        assertFalse(
            SupabaseStorageContract.isAllowedDatabaseUrl(
                valid.replace("fytt-public-assets", "other-bucket"),
                "timetable",
                202613,
                sha
            )
        )
        assertFalse(
            SupabaseStorageContract.isAllowedDatabaseUrl(
                valid.replace("/v202613/", "/v202612/"),
                "timetable",
                202613,
                sha
            )
        )
        assertEquals(50_000_000L, SupabaseStorageContract.MAX_SINGLE_FILE_BYTES)
    }

    @Test
    fun rollingBuffer_capsAtFiveAndDetectsForwardDirection() {
        val tracker = RollingCellTracker(maxBufferSize = 5)
        val baseTime = 1_700_000_000_000L
        for (i in 1..7) {
            tracker.push(
                CellPing(
                    cid = 20000 + i,
                    lac = 4040,
                    mnc = 45,
                    signalDbm = -80,
                    routeSegmentId = 1260901,
                    offsetKm = i * 5.0,
                    totalTrainKm = i * 5.0,
                    timestampMs = baseTime + i * 300_000L // 5 min intervals -> ~60 km/h
                )
            )
        }
        val snapshot = tracker.snapshot()
        assertEquals(5, snapshot.size)
        val est = tracker.analyze(defaultSpeedKmh = 60)
        assertEquals(TravelDirection.FORWARD, est.direction)
        assertEquals("High", est.confidenceLabel)
        assertTrue(est.speedKmh in 55..65)
    }

    @Test
    fun deadReckoning_extrapolatesWithinRouteBounds() {
        val extrapolated = RollingCellTracker.extrapolateDeadReckoningKm(
            lastKnownKm = 100.0,
            elapsedMinutes = 15.0,
            avgSegmentSpeedKmh = 60,
            maxRouteKm = 138.8
        )
        assertEquals(115.0, extrapolated, 0.01)

        val clamped = RollingCellTracker.extrapolateDeadReckoningKm(
            lastKnownKm = 130.0,
            elapsedMinutes = 30.0,
            avgSegmentSpeedKmh = 80,
            maxRouteKm = 138.8
        )
        assertEquals(138.8, clamped, 0.01)
    }

    @Test
    fun destinationAlarm_triggersByDistanceAndTime() {
        val kmAlarm = DestinationAlarmConfig(
            trainNo = 12609,
            stationCode = "MYS",
            stationName = "Mysuru Jn",
            targetDistanceKm = 138.8,
            mode = AlarmMode.DISTANCE_KM,
            threshold = 15
        )
        assertFalse(RollingCellTracker.shouldTriggerAlarm(kmAlarm, currentKm = 110.0, speedKmh = 60))
        assertTrue(RollingCellTracker.shouldTriggerAlarm(kmAlarm, currentKm = 125.0, speedKmh = 60))

        val timeAlarm = kmAlarm.copy(mode = AlarmMode.TIME_MIN, threshold = 20)
        assertFalse(RollingCellTracker.shouldTriggerAlarm(timeAlarm, currentKm = 100.0, speedKmh = 60))
        assertTrue(RollingCellTracker.shouldTriggerAlarm(timeAlarm, currentKm = 120.0, speedKmh = 60))
    }

    @Test
    fun platformConsensus_requiresThreeMatchingReportsBeforeSwitching() {
        val now = 1_700_000_000_000L
        val r1 = PlatformConsensus.applyReport("4", "OSM", 2, "7", pendingMatchCount = 0, nowMs = now)
        assertFalse(r1.promoted)
        assertEquals("4", r1.platformNo)

        val r2 = PlatformConsensus.applyReport("4", "OSM", 2, "7", pendingMatchCount = 1, nowMs = now)
        assertFalse(r2.promoted)
        assertEquals("4", r2.platformNo)

        val r3 = PlatformConsensus.applyReport("4", "OSM", 2, "7", pendingMatchCount = 2, nowMs = now)
        assertTrue(r3.promoted)
        assertEquals("7", r3.platformNo)
        assertEquals("USER_CONFIRMED", r3.source)
        assertEquals(3, r3.confidenceCount)
    }

    @Test
    fun platformTrustBadge_turnsGreenOnlyWhenConfirmedWithinSevenDays() {
        val now = 1_700_000_000_000L
        val fresh = PlatformConsensus.evaluateBadge(
            platformNo = "5",
            fallbackHint = "4",
            source = "USER_CONFIRMED",
            confidenceCount = 6,
            lastVerifiedAt = now - 2 * 86_400_000L,
            nowMs = now
        )
        assertTrue(fresh.isVerifiedRecent)
        assertTrue(fresh.label.contains("✓"))

        val stale = PlatformConsensus.evaluateBadge(
            platformNo = "5",
            fallbackHint = "4",
            source = "USER_CONFIRMED",
            confidenceCount = 6,
            lastVerifiedAt = now - 9 * 86_400_000L,
            nowMs = now
        )
        assertFalse(stale.isVerifiedRecent)
        assertTrue(stale.label.contains("~"))
    }

    @Test
    fun pnrArchiveThreshold_isExactly48Hours() {
        assertEquals(48L * 3_600_000L, UserDataDatabase.ARCHIVE_THRESHOLD_MS)
        val now = 1_700_000_000_000L
        val cutoff = now - UserDataDatabase.ARCHIVE_THRESHOLD_MS
        val activeJourney = now - 12 * 3_600_000L
        val pastJourney = now - 72 * 3_600_000L
        assertTrue(activeJourney >= cutoff)
        assertTrue(pastJourney < cutoff)
    }

    @Test
    fun stationPrefixSearch_expandsTumkurTumakuruAndCityAliases() {
        assertEquals("tum*", StationSearchTerms.fts5PrefixQuery("TUM"))
        assertTrue(
            StationSearchTerms.queryVariants("TUM").containsAll(
                listOf("TUMKUR", "TUMAKURU", "TK")
            )
        )
        assertTrue(StationSearchTerms.queryVariants("Bangalore").contains("BENGALURU"))
        assertTrue(StationSearchTerms.queryVariants("Bengaluru").contains("BANGALORE"))
        assertTrue(StationSearchTerms.queryVariants("Mysore").contains("MYSURU"))
        assertEquals("Bengaluru Cantt. (Bangalore)", StationSearchTerms.displayName("BANGALORE CANTT"))
        assertEquals("Tumakuru Jn (Tumkur)", StationSearchTerms.displayName("TUMKUR JN"))
        assertEquals("Mysuru Jn (Mysore)", StationSearchTerms.displayName("MYSURU JN"))
    }

    @Test
    fun nearestStations_areSortedByHaversineDistance() {
        val stations = listOf(
            StationEntity(1, "FAR", "Far Station", 13.10, 77.70),
            StationEntity(2, "NEAR", "Nearby Station", 12.98, 77.60),
            StationEntity(3, "MID", "Middle Station", 13.02, 77.63),
            StationEntity(4, "BAD", "No Coordinate Station", 0.0, 0.0)
        )
        val nearest = HybridLocationMatcher.nearestStations(12.979, 77.601, stations)
        assertEquals(listOf("NEAR", "MID", "FAR"), nearest.map { it.station.code })
        assertTrue(nearest.first().distanceKm < nearest[1].distanceKm)
    }

    @Test
    fun gpsSnapsToTheClosestRouteSegmentAndInterpolatesKm() {
        val route = listOf(
            StationRoutePoint("AAA", "Station A", 12.0, 77.0, 0.0),
            StationRoutePoint("BBB", "Station B", 12.0, 78.0, 100.0)
        )
        val snapped = HybridLocationMatcher.snapToRoute(12.01, 77.5, route)
        assertTrue(snapped != null)
        assertEquals(50.0, snapped!!.routeDistanceKm, 1.0)
        assertTrue(snapped.distanceToRouteKm < 2.0)
    }

    @Test
    fun timetableEstimator_interpolatesPositionUsingIstScheduleTimes() {
        val points = listOf(
            TimetableSchedulePoint("AAA", "Station A", 8 * 60, 8 * 60 + 5, 0.0),
            TimetableSchedulePoint("BBB", "Station B", 9 * 60, 9 * 60 + 2, 60.0),
            TimetableSchedulePoint("CCC", "Station C", 10 * 60, 10 * 60, 120.0)
        )
        val journeyStartDate = LocalDate.of(2026, 12, 21)
        val now = LocalDateTime.of(2026, 12, 21, 8, 32)
            .atZone(TimetablePositionEstimator.IST).toInstant().toEpochMilli()
        val estimate = TimetablePositionEstimator.estimate(
            points,
            runDays = 127,
            journeyStartDate = journeyStartDate,
            nowMs = now
        )
        assertTrue(estimate != null)
        assertEquals(29.45, estimate!!.distanceKm, 0.1)
        assertEquals("AAA", estimate.stationCode)
        assertEquals("BBB", estimate.nextStationCode)
        assertEquals(0.24545f, estimate.progressFraction, 0.01f)
    }

    @Test
    fun timetableEstimatorReportsPreDepartureAndRejectsANonRunningOriginDate() {
        val points = listOf(
            TimetableSchedulePoint("AAA", "Station A", 8 * 60, 8 * 60, 0.0),
            TimetableSchedulePoint("BBB", "Station B", 9 * 60, 9 * 60, 50.0)
        )
        val journeyStartDate = LocalDate.of(2026, 12, 21)
        val beforeDeparture = LocalDateTime.of(2026, 12, 21, 7, 0)
            .atZone(TimetablePositionEstimator.IST).toInstant().toEpochMilli()
        val preDepartureEstimate = TimetablePositionEstimator.estimate(
            points,
            runDays = 127,
            journeyStartDate = journeyStartDate,
            nowMs = beforeDeparture
        )
        assertEquals(TimetableRunState.NOT_YET_DEPARTED, preDepartureEstimate?.state)
        // 2026-12-21 is Monday; a Sunday-only service is not scheduled for this origin date.
        val duringRun = LocalDateTime.of(2026, 12, 21, 8, 30)
            .atZone(TimetablePositionEstimator.IST).toInstant().toEpochMilli()
        val nonRunningEstimate = TimetablePositionEstimator.estimate(
            points,
            runDays = 64,
            journeyStartDate = journeyStartDate,
            nowMs = duringRun
        )
        assertEquals(TimetableRunState.NOT_SCHEDULED, nonRunningEstimate?.state)
    }

    @Test
    fun formatMinutesAndRunDays_decodeOffsetsAndBitmasks() {
        assertEquals("08:05", PlatformConsensus.formatMinutes(485))
        assertEquals("00:15 +1d", PlatformConsensus.formatMinutes(1455))
        assertEquals("Daily", PlatformConsensus.decodeRunDays(127))
        assertEquals("Mon–Sat", PlatformConsensus.decodeRunDays(63))
        assertEquals("Except Tue", PlatformConsensus.decodeRunDays(125))
    }
}
