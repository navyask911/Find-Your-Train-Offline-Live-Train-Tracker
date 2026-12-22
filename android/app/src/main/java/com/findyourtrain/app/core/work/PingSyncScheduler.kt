package com.findyourtrain.app.core.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object PingSyncScheduler {
    const val NORMAL_WORK_NAME = "fytt-train-ping-sync-unmetered"
    const val URGENT_WORK_NAME = "fytt-train-ping-sync-connected"

    /** Normal flushes prefer unmetered networks; trip-end/cap flushes accept any connection. */
    fun enqueue(context: Context, urgent: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (urgent) NetworkType.CONNECTED else NetworkType.UNMETERED)
            .build()
        val request = OneTimeWorkRequestBuilder<TrainPingSyncWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            if (urgent) URGENT_WORK_NAME else NORMAL_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun cancelPending(context: Context) {
        WorkManager.getInstance(context.applicationContext).apply {
            cancelUniqueWork(NORMAL_WORK_NAME)
            cancelUniqueWork(URGENT_WORK_NAME)
        }
    }
}
