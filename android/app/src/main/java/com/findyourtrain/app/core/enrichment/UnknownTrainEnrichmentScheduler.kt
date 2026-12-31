package com.findyourtrain.app.core.enrichment

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.findyourtrain.app.BuildConfig

object UnknownTrainEnrichmentScheduler {
    private const val UNIQUE_WORK_NAME = "fytt-unknown-train-enrichment"

    fun enqueueIfOptedIn(context: Context) {
        val optedIn = UnknownTrainEnrichmentPreferences(context).isOptedIn()
        if (!UnknownTrainEnrichmentPolicy.isEnabled(
                BuildConfig.UNKNOWN_TRAIN_ENRICHMENT_ENDPOINT,
                BuildConfig.UNKNOWN_TRAIN_ENRICHMENT_API_KEY,
                BuildConfig.TIMETABLE_PATCH_RSA_PUBLIC_KEY,
                optedIn
            )
        ) return

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<UnknownTrainEnrichmentWorker>()
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
