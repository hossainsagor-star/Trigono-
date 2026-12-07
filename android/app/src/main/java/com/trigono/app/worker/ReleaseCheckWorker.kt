package com.trigono.app.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.trigono.app.TrigonoApplication
import java.util.concurrent.TimeUnit

/**
 * Periodic background check using Android WorkManager (without FCM or push services).
 * Respects Android Doze and scheduling limits; notifies when a newer enabled release is published.
 */
class ReleaseCheckWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? TrigonoApplication ?: return Result.success()
        val rtdbResult = app.container.rtdbRepository.fetchLatestRelease()
        val release = rtdbResult.getOrNull() ?: return Result.success()
        app.container.notificationManager.processIncomingReleaseForNotification(release)
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "trigono_periodic_release_check"

        fun schedulePeriodicCheck(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val request = PeriodicWorkRequestBuilder<ReleaseCheckWorker>(
                15, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
