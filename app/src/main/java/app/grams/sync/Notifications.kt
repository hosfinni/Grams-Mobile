package app.grams.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.grams.MainActivity
import app.grams.R

object Notifications {
    const val CHANNEL_SYNC = "sync"
    const val CHANNEL_WATCHER = "watcher"
    const val ID_WATCHER = 41
    const val ID_SYNC = 42

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_SYNC, context.getString(R.string.channel_sync), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.channel_sync_desc)
                    setShowBadge(false)
                },
                NotificationChannel(CHANNEL_WATCHER, context.getString(R.string.channel_watcher), NotificationManager.IMPORTANCE_MIN).apply {
                    description = context.getString(R.string.channel_watcher_desc)
                    setShowBadge(false)
                },
            ),
        )
    }

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun watcher(context: Context, state: SyncState): Notification {
        val transfer = state.transfer
        val builder = Notification.Builder(context, CHANNEL_WATCHER)
            .setSmallIcon(R.drawable.ic_stat_grams)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_SERVICE)
        if (transfer != null) {
            val verb = if (transfer.direction == TransferDirection.UP) "Uploading" else "Downloading"
            builder.setContentTitle("$verb ${transfer.name}")
                .setContentText(progressText(state))
                .setProgress(1000, (transfer.fraction * 1000).toInt(), false)
        } else {
            builder.setContentTitle("Instant upload is on")
                .setContentText(state.message ?: "New photos go to Telegram as soon as they're taken")
        }
        return builder.build()
    }

    fun sync(context: Context, state: SyncState): Notification {
        val transfer = state.transfer
        return Notification.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ic_stat_grams)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentTitle(
                when {
                    transfer?.direction == TransferDirection.DOWN -> "Downloading from Telegram"
                    transfer != null -> "Backing up to Telegram"
                    else -> "Syncing"
                },
            )
            .setContentText(transfer?.let { "${it.name} · ${progressText(state)}" } ?: state.message ?: "Checking your library")
            .apply {
                if (transfer != null) setProgress(1000, (transfer.fraction * 1000).toInt(), false) else setProgress(0, 0, true)
            }
            .build()
    }

    private fun progressText(state: SyncState): String {
        val t = state.transfer ?: return state.message.orEmpty()
        val counter = if (state.total > 1) "${(state.done + 1).coerceAtMost(state.total)} of ${state.total} · " else ""
        return "$counter${t.bytesDone.formatBytes()} / ${t.bytesTotal.formatBytes()}"
    }
}
