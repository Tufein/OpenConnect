package nl.tufein.openconnect.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import nl.tufein.openconnect.OpenConnectApp
import java.util.concurrent.TimeUnit

/**
 * M2 PR-C2: the periodic encrypted device-sync job, planned exactly like the other background jobs
 * (15 minutes, connection required, battery not low, exponential backoff, KEEP so re-enabling at app start
 * does not push the next run away). It only exists while [DeviceSyncController.enable] planned it; the switch
 * itself lives in settings and is read again inside every run.
 */
class WorkManagerDeviceSync(private val context: Context) : BackgroundSync {
    override fun set(enabled: Boolean) {
        val manager = try {
            WorkManager.getInstance(context)
        } catch (_: IllegalStateException) {
            return // WorkManager is not up (it is not in a bare unit test); there is nothing to schedule on
        }
        if (!enabled) {
            manager.cancelUniqueWork(NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<DeviceSyncWorker>(INTERVAL_MINUTES, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).setRequiresBatteryNotLow(true).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.MINUTES)
            .build()
        manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    companion object {
        const val NAME = "device-sync"
        const val INTERVAL_MINUTES = 15L
    }
}

/**
 * One device-sync round from the container's controller. The controller checks the switch itself, so a run
 * that finds it off (or the relay gone, or our own bytes rejected) succeeds quietly — retrying those sooner
 * would only hammer the person's own server; a network-shaped failure gets a couple of backed-off retries,
 * after which the next quarter-hour run is the better moment.
 */
class DeviceSyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val controller = (applicationContext as OpenConnectApp).container.deviceSync
        return when (controller.syncInBackground().outcome) {
            DeviceSyncOutcome.Disabled,
            DeviceSyncOutcome.NotConfigured,
            DeviceSyncOutcome.RelayNotFound,
            DeviceSyncOutcome.Rejected,
            DeviceSyncOutcome.Ok -> Result.success()

            DeviceSyncOutcome.NoNetwork, DeviceSyncOutcome.Failed ->
                if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
        }
    }

    private companion object {
        const val MAX_RETRIES = 2
    }
}
