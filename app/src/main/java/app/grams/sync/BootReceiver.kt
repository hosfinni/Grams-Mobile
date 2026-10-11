package app.grams.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.grams.GramsApp
import kotlinx.coroutines.launch

/** Restores instant upload and background jobs after a reboot or an app update. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val container = (context.applicationContext as GramsApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                val settings = container.settings.snapshot()
                container.scheduler.ensureScheduled(settings)
                if (settings.isConfigured) container.scheduler.requestSync(SyncTrigger.BOOT)
            } finally {
                pending.finish()
            }
        }
    }
}
