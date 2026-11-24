package app.grams.sync

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import app.grams.GramsApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Instant upload: a lightweight foreground service that watches MediaStore and starts a sync
 * the moment the camera finishes writing a photo. Uploads run in this process, so there is no
 * job-scheduling delay at all.
 */
class InstantSyncService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pokes = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private var observer: ContentObserver? = null

    private val container get() = (application as GramsApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        try {
            startForeground(
                Notifications.ID_WATCHER,
                Notifications.watcher(this, container.engine.state.value),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE
                },
            )
        } catch (e: Exception) {
            // Android refused (background start restrictions). The content-trigger job still covers us.
            stopSelf()
            return
        }
        isRunning = true

        val handler = Handler(Looper.getMainLooper())
        observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) = poke()
            override fun onChange(selfChange: Boolean, uri: Uri?) = poke()
        }.also {
            contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, it)
            contentResolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, it)
        }

        // Debounce bursts (the camera writes a file in several steps), then sync.
        scope.launch {
            pokes.collectLatest {
                delay(DEBOUNCE_MS)
                // Not a child of collectLatest: a new poke must not cancel an upload in flight.
                scope.launch { runSync() }
            }
        }

        scope.launch {
            val nm = getSystemService(NotificationManager::class.java)
            var last = 0L
            container.engine.state.collect { state ->
                val now = System.currentTimeMillis()
                if (now - last > 700 || state.transfer == null) {
                    last = now
                    nm?.notify(Notifications.ID_WATCHER, Notifications.watcher(this@InstantSyncService, state))
                }
            }
        }

        poke()
    }

    private fun poke() {
        container.engine.poke()
        pokes.tryEmit(Unit)
    }

    private suspend fun runSync() {
        val settings = container.settings.snapshot()
        if (!settings.isConfigured || !settings.uploadEnabled || !settings.instantUpload) {
            stopSelf()
            return
        }
        val outcome = container.engine.run(SyncTrigger.INSTANT)
        container.scheduler.afterRun(outcome, settings)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        poke()
        return START_STICKY
    }

    override fun onDestroy() {
        isRunning = false
        observer?.let { contentResolver.unregisterContentObserver(it) }
        observer = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val DEBOUNCE_MS = 700L

        @Volatile
        var isRunning: Boolean = false
            private set

        /** Returns false when Android refuses to start it (app in background without exemption). */
        fun start(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, InstantSyncService::class.java))
            true
        } catch (e: Exception) {
            false
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, InstantSyncService::class.java))
        }
    }
}

