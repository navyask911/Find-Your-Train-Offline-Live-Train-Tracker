package com.findyourtrain.app.core.enrichment

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.findyourtrain.app.BuildConfig
import com.findyourtrain.app.data.timetable.TimetableDatabase
import com.findyourtrain.app.data.timetable.VerifiedTrainScheduleParser
import com.findyourtrain.app.data.user.UserDataDatabase
import java.security.KeyFactory
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class UnknownTrainEnrichmentWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val optedIn = UnknownTrainEnrichmentPreferences(applicationContext).isOptedIn()
        val endpoint = BuildConfig.UNKNOWN_TRAIN_ENRICHMENT_ENDPOINT
        val apiKey = BuildConfig.UNKNOWN_TRAIN_ENRICHMENT_API_KEY
        if (!UnknownTrainEnrichmentPolicy.isEnabled(
                endpoint, apiKey, BuildConfig.TIMETABLE_PATCH_RSA_PUBLIC_KEY, optedIn
            )) {
            // Fail closed before creating any connection: no endpoint/key/consent means no network.
            return@withContext Result.success()
        }

        val userDao = UserDataDatabase.getInstance(applicationContext).dao()
        val pending = userDao.getPendingMissingTrains(limit = 50)
        if (pending.isEmpty()) return@withContext Result.success()

        try {
            val signed = HttpsUnknownTrainEnrichmentService().fetchVerifiedSchedules(
                trainNumbers = pending.map { it.trainNo }.distinct(),
                endpoint = endpoint,
                apiKey = apiKey
            )
            val publicKeyText = BuildConfig.TIMETABLE_PATCH_RSA_PUBLIC_KEY.trim()
            require(publicKeyText.isNotEmpty()) {
                "A pinned RSA public key is required to accept enrichment schedules."
            }
            val publicKey = KeyFactory.getInstance("RSA").generatePublic(
                X509EncodedKeySpec(android.util.Base64.decode(publicKeyText, android.util.Base64.DEFAULT))
            )
            val verifier = Signature.getInstance("SHA256withRSA")
            verifier.initVerify(publicKey)
            verifier.update(signed.payload)
            require(verifier.verify(signed.signature)) {
                "Enrichment schedule signature verification failed."
            }

            val schedules = VerifiedTrainScheduleParser.parseSignedPayload(signed.payload)
            val timetableDao = TimetableDatabase.getInstance(applicationContext).dao()
            val matchedNumbers = mutableSetOf<Int>()
            schedules.forEach { schedule ->
                val requested = pending.firstOrNull {
                    it.trainNo == schedule.trainNo || it.trainNo == schedule.previousTrainNo
                } ?: return@forEach
                timetableDao.persistVerifiedTrainSchedule(schedule)
                matchedNumbers += requested.trainNo
                schedule.previousTrainNo?.let(matchedNumbers::add)
            }
            val now = System.currentTimeMillis()
            pending.forEach { row ->
                userDao.updateMissingTrainStatus(
                    trainNo = row.trainNo,
                    status = if (row.trainNo in matchedNumbers) "ENRICHED" else "NO_VERIFIED_MATCH",
                    updatedAtMs = now
                )
            }
            Result.success()
        } catch (error: IllegalArgumentException) {
            pending.forEach {
                userDao.updateMissingTrainStatus(it.trainNo, "ENRICHMENT_REJECTED", System.currentTimeMillis())
            }
            Result.failure()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}
