package app.grams.sync

import android.app.Service
import android.content.Intent
import android.os.IBinder

class InstantSyncService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
}
