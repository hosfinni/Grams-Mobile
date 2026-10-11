package app.grams.sync

import android.content.Context
import android.provider.MediaStore
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.grams.data.settings.AppSettings
import java.time.Duration
import java.util.concurrent.TimeUnit

/**
 * Background plumbing. Three ways a sync gets started without the app on screen:
 *  - a JobScheduler content trigger on MediaStore (fires seconds after a photo is saved),
 *  - the optional instant-upload foreground service (fires immediately),
 *  - an hourly periodic job as a safety net.
 */
class SyncScheduler(private val context: Context) {

    private val wm: WorkManager get() = WorkManager.getInstance(context)

    fun ensureScheduled(s: AppSettings) {
        if (!s.isConfigured) {
            cancelAll()
            InstantSyncService.stop(context)
            return
        }
        schedulePeriodic(s)
        armMediaTrigger(chained = false)
        if (s.instantUpload && s.uploadEnabled && !s.paused) {
            InstantSyncService.start(context)
        } else {
            InstantSyncService.stop(context)
        }
    }

    /** Runs a sync as soon as possible (expedited when quota allows). */
    fun requestSync(trigger: SyncTrigger) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInputData(workDataOf(SyncWorker.KEY_TRIGGER to trigger.name))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniqueWork(WORK_NOW, ExistingWorkPolicy.KEEP, request)
    }

    /** Follow-up for a run that couldn't finish: waits for the right network/charger or a delay. */
    fun afterRun(outcome: SyncOutcome, s: AppSettings) {
        when (outcome) {
            is SyncOutcome.Waiting -> scheduleResume(s, delaySeconds = 0, waitForUnmetered = s.wifiOnly || "Wi-Fi" in outcome.reason)
            is SyncOutcome.Retry -> scheduleResume(s, delaySeconds = (outcome.afterSeconds ?: 60L).coerceIn(5, 3600), waitForUnmetered = s.wifiOnly)
            is SyncOutcome.Later -> scheduleResume(s, delaySeconds = outcome.afterSeconds.coerceIn(5, 3600), waitForUnmetered = false)
            else -> Unit
        }
    }

    private fun scheduleResume(s: AppSettings, delaySeconds: Long, waitForUnmetered: Boolean) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (waitForUnmetered) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresCharging(s.chargingOnly)
            .build()
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setInputData(workDataOf(SyncWorker.KEY_TRIGGER to SyncTrigger.RETRY.name))
            .setConstraints(constraints)
            .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniqueWork(WORK_RESUME, ExistingWorkPolicy.REPLACE, request)
    }

    private fun schedulePeriodic(s: AppSettings) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (s.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .setRequiresCharging(s.chargingOnly)
            .build()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.HOURS, 20, TimeUnit.MINUTES)
            .setInputData(workDataOf(SyncWorker.KEY_TRIGGER to SyncTrigger.PERIODIC.name))
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /**
     * Content-URI triggered jobs fire once, so the worker re-arms the trigger every time it runs.
     * Appending from inside the running worker queues the next trigger right behind it.
     */
    fun armMediaTrigger(chained: Boolean) {
        val constraints = Constraints.Builder()
            .addContentUriTrigger(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true)
            .addContentUriTrigger(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true)
            .setTriggerContentUpdateDelay(Duration.ofMillis(500))
            .setTriggerContentMaxDelay(Duration.ofSeconds(4))
            .build()
        val request = OneTimeWorkRequestBuilder<MediaTriggerWorker>()
            .setConstraints(constraints)
            .build()
        wm.enqueueUniqueWork(
            WORK_MEDIA,
            if (chained) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun cancelAll() {
        listOf(WORK_NOW, WORK_RESUME, WORK_PERIODIC, WORK_MEDIA).forEach { wm.cancelUniqueWork(it) }
    }

    companion object {
        const val WORK_NOW = "sync-now"
        const val WORK_RESUME = "sync-resume"
        const val WORK_PERIODIC = "sync-periodic"
        const val WORK_MEDIA = "media-trigger"
    }
}
