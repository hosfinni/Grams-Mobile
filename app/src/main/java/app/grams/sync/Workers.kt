package app.grams.sync

import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import app.grams.GramsApp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Runs one sync. Shows a progress notification while transferring when Android allows it. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as GramsApp).container
        val trigger = inputData.getString(KEY_TRIGGER)
            ?.let { runCatching { SyncTrigger.valueOf(it) }.getOrNull() }
            ?: SyncTrigger.PERIODIC
        val settings = c.settings.snapshot()
        if (!settings.isConfigured) return Result.success()

        // Long transfers survive better as a foreground service. Android may refuse to promote a
        // worker started from the background; the sync still runs, just without the notification.
        val foreground = !InstantSyncService.isRunning && hasHeavyWork(c) && runCatching {
            setForeground(foregroundInfo(c.engine.state.value))
        }.isSuccess

        val outcome = coroutineScope {
            val updater = if (foreground) {
                launch {
                    val nm = applicationContext.getSystemService(NotificationManager::class.java)
                    while (isActive) {
                        delay(1_000)
                        nm?.notify(Notifications.ID_SYNC, Notifications.sync(applicationContext, c.engine.state.value))
                    }
                }
            } else {
                null
            }
            try {
                c.engine.run(trigger)
            } finally {
                updater?.cancel()
            }
        }

        return when (outcome) {
            is SyncOutcome.Retry -> if (runAttemptCount < 6) Result.retry() else Result.success()
            is SyncOutcome.Waiting, is SyncOutcome.Later -> {
                c.scheduler.afterRun(outcome, c.settings.snapshot())
                Result.success()
            }
            else -> Result.success()
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val c = (applicationContext as GramsApp).container
        return foregroundInfo(c.engine.state.value)
    }

    private fun foregroundInfo(state: SyncState) = ForegroundInfo(
        Notifications.ID_SYNC,
        Notifications.sync(applicationContext, state),
        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
    )

    private suspend fun hasHeavyWork(c: app.grams.AppContainer): Boolean {
        val s = c.settings.snapshot()
        return (s.uploadEnabled && c.db.local().pendingCount() > 0) ||
            c.db.cloud().downloadQueueSize(s.reverseMode == app.grams.data.settings.ReverseMode.ORIGINALS) > 0
    }

    companion object {
        const val KEY_TRIGGER = "trigger"
    }
}

/** Fired by a MediaStore content trigger: something was added to or changed in the gallery. */
class MediaTriggerWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = (applicationContext as GramsApp).container
        // Re-arm first so changes that happen while we upload are not missed.
        c.scheduler.armMediaTrigger(chained = true)
        val settings = c.settings.snapshot()
        if (!settings.isConfigured || !settings.uploadEnabled || settings.paused) return Result.success()
        val outcome = c.engine.run(SyncTrigger.MEDIA_CHANGE)
        c.scheduler.afterRun(outcome, settings)
        return Result.success()
    }
}
