package com.findyourtrain.app.core.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.findyourtrain.app.core.sync.PingSyncMode
import com.findyourtrain.app.core.tracking.ActiveTrainSelectionPreferences
import com.findyourtrain.app.core.sync.SupabaseSyncClient
import com.findyourtrain.app.core.sync.TrainPingBatchCodec
import com.findyourtrain.app.core.util.UserSettingsStore
import com.findyourtrain.app.data.pings.TrainPingDatabase
import kotlinx.coroutines.CancellationException

/** Uploads only the local cell/GPS outbox; it never opens user_data.db. */
class TrainPingSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return try {
            val selectionStorage = ActiveTrainSelectionPreferences(applicationContext)
            if (selectionStorage.readSelection() == null) return Result.success()
            val dao = TrainPingDatabase.getInstance(applicationContext).dao()
            val settings = UserSettingsStore(applicationContext).load()
            val mode = PingSyncMode.fromKey(settings.pingSyncMode)
            if (mode == PingSyncMode.OFF) {
                dao.clearOutbox()
                return Result.success()
            }
            if (!settings.insideTrainEnabled) dao.stripGpsCoordinates()

            dao.deleteOlderThan(System.currentTimeMillis() - MAX_OUTBOX_AGE_MS)
            if (dao.outboxCount() == 0) return Result.success()

            val client = SupabaseSyncClient()
            if (!client.isConfigured) return Result.retry()

            // This daily-rotating, random-salt token is rate-limit-only; it is
            // neither a hardware ID nor part of the submitted batch payload.
            val pingRateLimitToken = client.dailyPingRateLimitToken(applicationContext)

            // Bound each invocation; WorkManager reschedules remaining rows via retry.
            repeat(MAX_BATCHES_PER_RUN) {
                if (selectionStorage.readSelection() == null) return Result.success()
                val currentSettings = UserSettingsStore(applicationContext).load()
                if (PingSyncMode.fromKey(currentSettings.pingSyncMode) == PingSyncMode.OFF) {
                    dao.clearOutbox()
                    return Result.success()
                }
                // A rider can switch GPS off while this worker is active. Scrub
                // any still-queued fix before selecting the next upload batch.
                if (!currentSettings.insideTrainEnabled) dao.stripGpsCoordinates()

                val rows = dao.oldestBatch(TrainPingBatchCodec.MAX_ROWS_PER_BATCH)
                if (rows.isEmpty()) return Result.success()
                val batch = TrainPingBatchCodec.encode(rows)
                if (selectionStorage.readSelection() == null) return Result.success()
                if (!client.sendTrainPingBatch(batch, pingRateLimitToken)) return Result.retry()
                // Stable per-ping IDs make the same batch idempotent when a network
                // failure happens after the server commits but before local deletion.
                dao.deleteByIds(batch.rowIds)
            }
            if (dao.outboxCount() == 0) Result.success() else Result.retry()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val MAX_BATCHES_PER_RUN = 5
        private const val MAX_OUTBOX_AGE_MS = 7L * 24L * 60L * 60L * 1000L
    }
}
