package com.findyourtrain.app.core.tracking

import android.location.Location
import android.os.Build
import android.telephony.CellIdentityGsm
import android.telephony.CellIdentityLte
import android.telephony.CellIdentityNr
import android.telephony.CellIdentityWcdma
import android.telephony.CellInfo
import android.telephony.CellInfoGsm
import android.telephony.CellInfoLte
import android.telephony.CellInfoNr
import android.telephony.CellInfoWcdma
import com.findyourtrain.app.data.user.LearnedTowerEntity

data class LearnedTowerIdentity(
    val cellId: Long,
    val lac: Int,
    val mnc: Int,
    val mcc: Int
)

data class LearnedTowerGpsFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Double,
    val fixTimeMs: Long
)

enum class LearnedTowerRecordStatus {
    RECORDED,
    QUEUED,
    DISABLED,
    INVALID_IDENTITY,
    BUNDLED_TOWER,
    OUTSIDE_RAIL_CORRIDOR,
    BATTERY_THROTTLED
}

data class LearnedTowerRecordResult(
    val status: LearnedTowerRecordStatus,
    val storedRows: Int = 0
)

/** Local-only recorder for cell identities missing from the bundled towers.db. */
class LearnedTowerRecorder(
    private val bundledTowerExists: suspend (LearnedTowerIdentity) -> Boolean,
    private val upsertLearnedTower: suspend (LearnedTowerEntity) -> Unit,
    private val matcherFor: (Double, Double) -> RailMapMatcher?
) {
    private val pending = LinkedHashMap<LearnedTowerIdentity, LearnedTowerEntity>()
    private var lastObservedIdentity: LearnedTowerIdentity? = null
    private var lastQueuedAtMs: Long = 0L
    private var lastFlushAtMs: Long = 0L

    suspend fun record(
        cellInfo: CellInfo,
        location: Location?,
        insideTrainEnabled: Boolean,
        knownRailHandoff: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): LearnedTowerRecordResult {
        val identity = identityFromCellInfo(cellInfo)
            ?: return LearnedTowerRecordResult(LearnedTowerRecordStatus.INVALID_IDENTITY)
        val fix = location?.let {
            LearnedTowerGpsFix(it.latitude, it.longitude, it.accuracy.toDouble(), it.time)
        }
        return record(identity, fix, insideTrainEnabled, knownRailHandoff, nowMs)
    }

    /** Pure-data entry point for deterministic JVM contract tests. */
    suspend fun record(
        identity: LearnedTowerIdentity,
        gpsFix: LearnedTowerGpsFix?,
        insideTrainEnabled: Boolean,
        knownRailHandoff: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ): LearnedTowerRecordResult {
        if (!insideTrainEnabled) return LearnedTowerRecordResult(LearnedTowerRecordStatus.DISABLED)
        if (!identity.isValid()) return LearnedTowerRecordResult(LearnedTowerRecordStatus.INVALID_IDENTITY)
        if (bundledTowerExists(identity)) {
            return LearnedTowerRecordResult(LearnedTowerRecordStatus.BUNDLED_TOWER)
        }

        // Stale or inaccurate GPS is not trusted; the cell can still be learned with NULL coordinates.
        val acceptedFix = gpsFix?.takeIf { it.isFreshAndAccurate(nowMs) }
        if (acceptedFix != null) {
            val insideRailCorridor = matcherFor(acceptedFix.latitude, acceptedFix.longitude)
                ?.isInsideRailCorridor(
                    acceptedFix.latitude,
                    acceptedFix.longitude,
                    RailMapMatcher.DEFAULT_CORRIDOR_METERS
                ) == true
            if (!insideRailCorridor && !knownRailHandoff) {
                return LearnedTowerRecordResult(LearnedTowerRecordStatus.OUTSIDE_RAIL_CORRIDOR)
            }
        }

        val changedTower = lastObservedIdentity != identity
        if (!changedTower && lastQueuedAtMs > 0L &&
            nowMs - lastQueuedAtMs < MIN_REPEAT_INTERVAL_MS
        ) return LearnedTowerRecordResult(LearnedTowerRecordStatus.BATTERY_THROTTLED)

        val existingPending = pending[identity]
        pending[identity] = LearnedTowerEntity(
            id = existingPending?.id ?: 0L,
            cellId = identity.cellId,
            lac = identity.lac,
            mnc = identity.mnc,
            mcc = identity.mcc,
            latitude = acceptedFix?.latitude ?: existingPending?.latitude,
            longitude = acceptedFix?.longitude ?: existingPending?.longitude,
            accuracyMeters = acceptedFix?.accuracyMeters ?: existingPending?.accuracyMeters,
            firstSeenMs = existingPending?.firstSeenMs ?: nowMs,
            lastSeenMs = nowMs,
            seenCount = (existingPending?.seenCount ?: 0) + 1
        )
        lastObservedIdentity = identity
        lastQueuedAtMs = nowMs

        return if (changedTower || lastFlushAtMs == 0L) {
            val flushed = flushPending(nowMs, force = true)
            LearnedTowerRecordResult(
                if (flushed > 0) LearnedTowerRecordStatus.RECORDED else LearnedTowerRecordStatus.QUEUED,
                flushed
            )
        } else {
            LearnedTowerRecordResult(LearnedTowerRecordStatus.QUEUED)
        }
    }

    /** Called by the active foreground service every five seconds. */
    suspend fun flushPending(nowMs: Long = System.currentTimeMillis(), force: Boolean = false): Int {
        if (pending.isEmpty()) return 0
        if (!force && lastFlushAtMs > 0L && nowMs - lastFlushAtMs < BATCH_INTERVAL_MS) return 0
        val rows = pending.values.toList()
        rows.forEach { upsertLearnedTower(it) }
        pending.clear()
        lastFlushAtMs = nowMs
        return rows.size
    }

    fun stop() {
        pending.clear()
        lastObservedIdentity = null
        lastQueuedAtMs = 0L
        lastFlushAtMs = 0L
    }

    private fun LearnedTowerIdentity.isValid(): Boolean =
        cellId >= 0L && lac >= 0 && lac != Int.MAX_VALUE && mnc in 0..999 && mcc in 0..999

    private fun LearnedTowerGpsFix.isFreshAndAccurate(nowMs: Long): Boolean =
        nowMs - fixTimeMs in 0L until GPS_FRESH_WINDOW_MS &&
            accuracyMeters.isFinite() && accuracyMeters in 0.0..MAX_GPS_ACCURACY_METERS &&
            latitude.isFinite() && latitude in -90.0..90.0 &&
            longitude.isFinite() && longitude in -180.0..180.0

    companion object {
        const val GPS_FRESH_WINDOW_MS = 30_000L
        const val MAX_GPS_ACCURACY_METERS = 100.0
        const val MIN_REPEAT_INTERVAL_MS = 10_000L
        const val BATCH_INTERVAL_MS = 5_000L

        fun identityFromCellInfo(cellInfo: CellInfo): LearnedTowerIdentity? = when (cellInfo) {
            is CellInfoLte -> {
                val cell = cellInfo.cellIdentity as CellIdentityLte
                buildIdentity(cell.ci.toLong(), cell.tac, cell.mccString, cell.mcc, cell.mncString, cell.mnc)
            }
            is CellInfoWcdma -> {
                val cell = cellInfo.cellIdentity as CellIdentityWcdma
                buildIdentity(cell.cid.toLong(), cell.lac, cell.mccString, cell.mcc, cell.mncString, cell.mnc)
            }
            is CellInfoGsm -> {
                val cell = cellInfo.cellIdentity as CellIdentityGsm
                buildIdentity(cell.cid.toLong(), cell.lac, cell.mccString, cell.mcc, cell.mncString, cell.mnc)
            }
            is CellInfoNr -> {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) null
                else {
                    val cell = cellInfo.cellIdentity as CellIdentityNr
                    buildIdentity(cell.nci, cell.tac, cell.mccString, Int.MAX_VALUE, cell.mncString, Int.MAX_VALUE)
                }
            }
            else -> null
        }

        private fun buildIdentity(
            cellId: Long,
            lac: Int,
            mccString: String?,
            legacyMcc: Int,
            mncString: String?,
            legacyMnc: Int
        ): LearnedTowerIdentity? {
            val mcc = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                mccString?.toIntOrNull()
            } else {
                legacyMcc.takeIf { it != Int.MAX_VALUE }
            }) ?: return null
            val mnc = (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                mncString?.toIntOrNull()
            } else {
                legacyMnc.takeIf { it != Int.MAX_VALUE }
            }) ?: return null
            return LearnedTowerIdentity(cellId, lac, mnc, mcc).takeIf {
                it.cellId >= 0L && it.lac >= 0 && it.lac != Int.MAX_VALUE &&
                    it.mnc in 0..999 && it.mcc in 0..999
            }
        }
    }
}
