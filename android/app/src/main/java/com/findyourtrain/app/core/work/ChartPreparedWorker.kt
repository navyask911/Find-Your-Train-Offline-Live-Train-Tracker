package com.findyourtrain.app.core.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.findyourtrain.app.R
import com.findyourtrain.app.core.pnr.ChartPreparedNotificationAction
import com.findyourtrain.app.data.user.UserDataDatabase
import com.findyourtrain.app.ui.MainActivity
import java.util.concurrent.TimeUnit

/**
 * Local-only chart-prepared reminder. PNR data remains in WorkManager input
 * data and user_data.db; no network or Supabase client is used.
 */
class ChartPreparedWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val pnrNumber = inputData.getString(KEY_PNR_NUMBER)
            ?.takeIf(ChartPreparedSchedulePolicy::isValidPnr)
            ?: return Result.success()
        val departureAtMs = inputData.getLong(KEY_DEPARTURE_AT_MS, Long.MIN_VALUE)

        val savedPnr = try {
            UserDataDatabase.getInstance(applicationContext).dao().getPnr(pnrNumber)
        } catch (_: Exception) {
            return Result.retry()
        } ?: return Result.success()

        // An updated or deleted PNR must never surface a stale notification.
        if (savedPnr.journeyDate != departureAtMs) return Result.success()

        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    applicationContext.getString(R.string.chart_prepared_channel_name),
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }

        val label = inputData.getString(KEY_LABEL)
            ?.takeIf { it.isNotBlank() }
            ?: applicationContext.getString(R.string.chart_prepared_fallback_label)
        val openIntent = Intent(applicationContext, MainActivity::class.java).apply {
            action = ChartPreparedNotificationAction.ACTION_OPEN_CHART_PREPARED
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(ChartPreparedNotificationAction.EXTRA_PNR_NUMBER, pnrNumber)
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            pnrNumber.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(
                applicationContext.getString(R.string.chart_prepared_notification_title, label)
            )
            .setContentText(applicationContext.getString(R.string.chart_prepared_notification_text))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .addAction(
                android.R.drawable.ic_menu_view,
                applicationContext.getString(R.string.chart_prepared_notification_action),
                pendingIntent
            )
            .build()

        manager.notify(pnrNumber.hashCode() and 0x7fffffff, notification)
        return Result.success()
    }

    companion object {
        private const val CHANNEL_ID = "find_your_train_chart_prepared"
        private const val KEY_PNR_NUMBER = "pnr_number"
        private const val KEY_LABEL = "label"
        private const val KEY_DEPARTURE_AT_MS = "departure_at_ms"
        private const val UNIQUE_WORK_PREFIX = "chart_prepared_"
        private const val LEGACY_WORK_PREFIX = "pnr_reminder_"
        private const val WORK_TAG = "chart_prepared_reminder"

        fun schedule(
            context: Context,
            pnrNumber: String,
            label: String,
            departureAtMs: Long,
            nowMs: Long = System.currentTimeMillis()
        ) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            val normalizedPnr = pnrNumber.filter(Char::isDigit).take(10)
            workManager.cancelUniqueWork(legacyWorkName(normalizedPnr))
            if (!ChartPreparedSchedulePolicy.isValidPnr(normalizedPnr)) {
                workManager.cancelUniqueWork(uniqueWorkName(pnrNumber))
                return
            }

            val delayMs = ChartPreparedSchedulePolicy.calculateDelayMs(nowMs, departureAtMs)
            if (delayMs == null) {
                workManager.cancelUniqueWork(uniqueWorkName(normalizedPnr))
                return
            }

            val input = Data.Builder()
                .putString(KEY_PNR_NUMBER, normalizedPnr)
                .putString(KEY_LABEL, label)
                .putLong(KEY_DEPARTURE_AT_MS, departureAtMs)
                .build()
            val request = OneTimeWorkRequestBuilder<ChartPreparedWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(input)
                .addTag(WORK_TAG)
                .build()

            // REPLACE atomically supersedes any prior schedule for this PNR.
            workManager.enqueueUniqueWork(
                uniqueWorkName(normalizedPnr),
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        fun cancel(context: Context, pnrNumber: String) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            workManager.cancelUniqueWork(uniqueWorkName(pnrNumber))
            workManager.cancelUniqueWork(legacyWorkName(pnrNumber))
        }

        fun cancelAll(context: Context, pnrNumbers: List<String>) {
            val workManager = WorkManager.getInstance(context.applicationContext)
            workManager.cancelAllWorkByTag(WORK_TAG)
            pnrNumbers.forEach { pnrNumber ->
                workManager.cancelUniqueWork(legacyWorkName(pnrNumber))
            }
        }

        private fun uniqueWorkName(pnrNumber: String): String =
            "$UNIQUE_WORK_PREFIX$pnrNumber"

        private fun legacyWorkName(pnrNumber: String): String =
            "$LEGACY_WORK_PREFIX$pnrNumber"
    }
}
