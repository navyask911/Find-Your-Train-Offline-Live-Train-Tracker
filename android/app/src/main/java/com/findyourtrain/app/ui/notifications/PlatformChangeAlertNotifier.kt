package com.findyourtrain.app.ui.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.findyourtrain.app.R
import com.findyourtrain.app.core.util.PlatformChangeAlert

/** Displays a platform-change notification locally on this device only. */
internal object PlatformChangeAlertNotifier {
    private const val CHANNEL_ID = "platform_change_alerts"
    private const val CHANNEL_NAME = "Platform change alerts"

    fun canNotify(context: Context): Boolean {
        val appContext = context.applicationContext
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(appContext).areNotificationsEnabled()
    }

    fun notify(
        context: Context,
        alert: PlatformChangeAlert,
        stationName: String,
        reportCount: Int
    ) {
        val appContext = context.applicationContext
        if (!canNotify(appContext)) return

        val notificationManager = NotificationManagerCompat.from(appContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val systemManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE)
                as? android.app.NotificationManager
            systemManager?.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    android.app.NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Local alerts when community platform reports differ from the saved platform."
                }
            )
        }

        val launchIntent = appContext.packageManager
            .getLaunchIntentForPackage(appContext.packageName)
        val contentIntent = launchIntent?.let { intent ->
            PendingIntent.getActivity(
                appContext,
                alert.trainNo,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        val message = "$stationName (${alert.stationCode}): community reports indicate " +
            "PF ${alert.newPlatform} instead of PF ${alert.previousPlatform}."

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_train)
            .setContentTitle("Platform change · Train ${alert.trainNo}")
            .setContentText(message)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$message ($reportCount matching reports).")
            )
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .apply { if (contentIntent != null) setContentIntent(contentIntent) }
            .build()

        // The stable tag is the dedupe key, keeping separate station/platform
        // alerts distinct even though they share a notification ID.
        notificationManager.notify(alert.dedupeKey, 0, notification)
    }
}
