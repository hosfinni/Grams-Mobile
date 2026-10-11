package app.grams.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import app.grams.data.db.LogDao
import app.grams.data.db.LogEntity
import app.grams.data.settings.AppSettings

enum class SyncPhase { IDLE, CHECKING, SCANNING, UPLOADING, PUBLISHING, DOWNLOADING, PREVIEWS, WAITING, ERROR }

enum class TransferDirection { UP, DOWN }

data class Transfer(
    val key: String,
    val name: String,
    val direction: TransferDirection,
    val bytesDone: Long,
    val bytesTotal: Long,
    val startedAt: Long,
    val mediaId: Long? = null,
    val cloudId: String? = null,
    val part: Int = 1,
    val partCount: Int = 1,
) {
    val fraction: Float get() = if (bytesTotal <= 0) 0f else (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f)
    val bytesPerSecond: Long
        get() {
            val elapsed = (System.currentTimeMillis() - startedAt).coerceAtLeast(1)
            return bytesDone * 1000 / elapsed
        }
}

data class SyncState(
    val phase: SyncPhase = SyncPhase.IDLE,
    val message: String? = null,
    val transfer: Transfer? = null,
    /** Items finished in this run / items known at the start of the run. */
    val done: Int = 0,
    val total: Int = 0,
    val lastError: String? = null,
    val running: Boolean = false,
    val previewsDone: Int = 0,
    val previewsTotal: Int = 0,
)

enum class SyncTrigger { MANUAL, APP_OPEN, MEDIA_CHANGE, INSTANT, PERIODIC, BOOT, SETTINGS, RETRY;

    val isUserVisible: Boolean get() = this == MANUAL || this == APP_OPEN || this == SETTINGS
}

sealed interface SyncOutcome {
    data object Done : SyncOutcome
    data object Busy : SyncOutcome
    data object NotConfigured : SyncOutcome
    data object Paused : SyncOutcome
    /** Transfers are blocked by the user's conditions (Wi-Fi, charging) or no network. */
    data class Waiting(val reason: String) : SyncOutcome
    /** Transient failure; try again later. */
    data class Retry(val reason: String, val afterSeconds: Long? = null) : SyncOutcome
    /** Setup is broken (token revoked, bot removed from group). Needs the user. */
    data class Broken(val reason: String) : SyncOutcome
    /** Finished, but something was deliberately postponed (e.g. batching index writes). */
    data class Later(val afterSeconds: Long) : SyncOutcome
}

class DeviceConditions(private val context: Context) {

    private val connectivity get() = context.getSystemService(ConnectivityManager::class.java)

    fun isOnline(): Boolean {
        val caps = connectivity?.let { it.getNetworkCapabilities(it.activeNetwork) } ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    fun isUnmetered(): Boolean {
        val caps = connectivity?.let { it.getNetworkCapabilities(it.activeNetwork) } ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED)
    }

    fun isCharging(): Boolean = context.getSystemService(BatteryManager::class.java)?.isCharging == true

    /** Why automatic transfers can't run right now, or null if they can. */
    fun blockReason(settings: AppSettings): String? = when {
        !isOnline() -> "Waiting for a connection"
        settings.wifiOnly && !isUnmetered() -> "Waiting for Wi-Fi"
        settings.chargingOnly && !isCharging() -> "Waiting for charger"
        else -> null
    }
}

class SyncLog(private val dao: LogDao) {
    suspend fun info(message: String) = write("INFO", message)
    suspend fun warn(message: String) = write("WARN", message)
    suspend fun error(message: String) = write("ERROR", message)

    private suspend fun write(level: String, message: String) {
        runCatching {
            dao.insert(LogEntity(time = System.currentTimeMillis(), level = level, message = message))
            if (System.nanoTime() % 20 == 0L) dao.trim(KEEP)
        }
    }

    private companion object {
        const val KEEP = 300
    }
}

fun Long.formatBytes(): String {
    if (this < 1024) return "$this B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = this.toDouble() / 1024
    var unit = 0
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return if (value >= 100) "%.0f %s".format(value, units[unit]) else "%.1f %s".format(value, units[unit])
}
