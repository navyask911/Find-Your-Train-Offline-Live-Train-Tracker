package com.findyourtrain.app.core.work

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * Local WorkManager reminder fired 3 hours before departure for saved PNRs.
 * Runs entirely on-device without uploading PNR strings.
 */
class PnrReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : Worker(appContext, params) {

    override fun doWork(): Result {
        val label = inputData.getString(KEY_LABEL) ?: "Upcoming Train"
        val route = inputData.getString(KEY_ROUTE) ?: ""
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "PNR Journey Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Departure in ~3 hours: $label")
            .setContentText(if (route.isNotBlank()) "Route: $route · Open Find Your Train to track live." else "Open Find Your Train to track live.")
            .setAutoCancel(true)
            .build()

        nm.notify(label.hashCode(), notification)
        return Result.success()
    }

    companion object {
        private const val CHANNEL_ID = "find_your_train_pnr_reminder"
        private const val KEY_LABEL = "label"
        private const val KEY_ROUTE = "route"
        private const val THREE_HOURS_MS = 3L * 3_600_000L

        fun schedule(
            context: Context,
            pnrNumber: String,
            label: String,
            route: String,
            journeyDateMs: Long
        ) {
            val triggerAtMs = journeyDateMs - THREE_HOURS_MS
            val delayMs = triggerAtMs - System.currentTimeMillis()
            if (delayMs <= 0) return

            val input = Data.Builder()
                .putString(KEY_LABEL, label)
                .putString(KEY_ROUTE, route)
                .build()

            val request = OneTimeWorkRequestBuilder<PnrReminderWorker>()
                .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
                .setInputData(input)
                .build()

            WorkManager.getInstance(context)
                .enqueueUniqueWork("pnr_reminder_$pnrNumber", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
