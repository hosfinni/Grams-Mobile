package app.grams

import android.app.Application
import app.grams.sync.Notifications
import kotlinx.coroutines.launch

class GramsApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        Notifications.createChannels(this)
        container.appScope.launch {
            container.settings.ensureDeviceIdentity()
            // Make sure the background triggers exist even if the process was just restarted.
            val settings = container.settings.snapshot()
            if (settings.isConfigured) container.scheduler.ensureScheduled(settings)
        }
    }
}
