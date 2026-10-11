package app.grams.data.settings

import android.content.Context
import android.os.Build
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.grams.telegram.TelegramEndpoint
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

enum class ReverseMode { OFF, PREVIEWS, ORIGINALS }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class AppSettings(
    val onboarded: Boolean = false,
    val botId: Long? = null,
    val botName: String? = null,
    val botUsername: String? = null,
    val chatId: Long? = null,
    val chatTitle: String? = null,
    val apiBaseUrl: String = TelegramEndpoint.OFFICIAL_BASE_URL,
    val uploadEnabled: Boolean = true,
    val instantUpload: Boolean = true,
    val includePhotos: Boolean = true,
    val includeVideos: Boolean = true,
    val allFolders: Boolean = false,
    val folders: Set<String> = setOf(DEFAULT_FOLDER),
    val uploadSince: Long = 0L,
    val reverseMode: ReverseMode = ReverseMode.PREVIEWS,
    val wifiOnly: Boolean = false,
    val videosWifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val silentUploads: Boolean = true,
    val paused: Boolean = false,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val gridColumns: Int = 4,
    val halftonePreviews: Boolean = true,
    val deviceId: String = "",
    val deviceName: String = Build.MODEL ?: "Android",
    val mediaStoreVersion: String? = null,
    val lastGeneration: Long = 0,
    val lastFullScan: Long = 0,
    val manifestMessageId: Long? = null,
    val manifestUniqueId: String? = null,
    val manifestRev: Long = 0,
    val lastManifestPull: Long = 0,
    val lastSyncAt: Long = 0,
    /** Local catalogue has entries the pinned index doesn't have yet. Persisted so it survives restarts. */
    val indexDirty: Boolean = false,
    val lastIndexPublish: Long = 0,
) {
    val isConfigured: Boolean get() = onboarded && chatId != null && botId != null
    val endpointIsOfficial: Boolean
        get() = apiBaseUrl.trim().trimEnd('/').equals(TelegramEndpoint.OFFICIAL_BASE_URL, ignoreCase = true)

    companion object {
        const val DEFAULT_FOLDER = "DCIM/Camera/"
    }
}

private val Context.settingsStore by preferencesDataStore(name = "settings")

/** Typed keys so screens can write one setting without knowing about DataStore. */
object Keys {
    val ONBOARDED = booleanPreferencesKey("onboarded")
    val BOT_ID = longPreferencesKey("bot_id")
    val BOT_NAME = stringPreferencesKey("bot_name")
    val BOT_USERNAME = stringPreferencesKey("bot_username")
    val CHAT_ID = longPreferencesKey("chat_id")
    val CHAT_TITLE = stringPreferencesKey("chat_title")
    val API_BASE_URL = stringPreferencesKey("api_base_url")
    val UPLOAD_ENABLED = booleanPreferencesKey("upload_enabled")
    val INSTANT_UPLOAD = booleanPreferencesKey("instant_upload")
    val INCLUDE_PHOTOS = booleanPreferencesKey("include_photos")
    val INCLUDE_VIDEOS = booleanPreferencesKey("include_videos")
    val ALL_FOLDERS = booleanPreferencesKey("all_folders")
    val FOLDERS = stringSetPreferencesKey("folders")
    val UPLOAD_SINCE = longPreferencesKey("upload_since")
    val REVERSE_MODE = stringPreferencesKey("reverse_mode")
    val WIFI_ONLY = booleanPreferencesKey("wifi_only")
    val VIDEOS_WIFI_ONLY = booleanPreferencesKey("videos_wifi_only")
    val CHARGING_ONLY = booleanPreferencesKey("charging_only")
    val SILENT_UPLOADS = booleanPreferencesKey("silent_uploads")
    val PAUSED = booleanPreferencesKey("paused")
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val GRID_COLUMNS = intPreferencesKey("grid_columns")
    val HALFTONE_PREVIEWS = booleanPreferencesKey("halftone_previews")
    val DEVICE_ID = stringPreferencesKey("device_id")
    val DEVICE_NAME = stringPreferencesKey("device_name")
    val MEDIA_STORE_VERSION = stringPreferencesKey("media_store_version")
    val LAST_GENERATION = longPreferencesKey("last_generation")
    val LAST_FULL_SCAN = longPreferencesKey("last_full_scan")
    val MANIFEST_MESSAGE_ID = longPreferencesKey("manifest_message_id")
    val MANIFEST_UNIQUE_ID = stringPreferencesKey("manifest_unique_id")
    val MANIFEST_REV = longPreferencesKey("manifest_rev")
    val LAST_MANIFEST_PULL = longPreferencesKey("last_manifest_pull")
    val LAST_SYNC_AT = longPreferencesKey("last_sync_at")
    val INDEX_DIRTY = booleanPreferencesKey("index_dirty")
    val LAST_INDEX_PUBLISH = longPreferencesKey("last_index_publish")
}

class SettingsStore(private val context: Context) {

    val settings: Flow<AppSettings> = context.settingsStore.data
        .map { it.toSettings() }
        .distinctUntilChanged()

    suspend fun snapshot(): AppSettings = settings.first()

    suspend fun <T> set(key: Preferences.Key<T>, value: T?) {
        context.settingsStore.edit { prefs -> if (value == null) prefs.remove(key) else prefs[key] = value }
    }

    suspend fun edit(block: (MutablePreferences) -> Unit) {
        context.settingsStore.edit { block(it) }
    }

    /** Forces the next scan to walk the whole gallery (folder or date filters changed). */
    suspend fun resetScanCursor() = edit {
        it.remove(Keys.LAST_GENERATION)
        it.remove(Keys.MEDIA_STORE_VERSION)
    }

    suspend fun ensureDeviceIdentity() {
        edit { prefs ->
            if (prefs[Keys.DEVICE_ID].isNullOrBlank()) prefs[Keys.DEVICE_ID] = UUID.randomUUID().toString()
            if (prefs[Keys.DEVICE_NAME].isNullOrBlank()) prefs[Keys.DEVICE_NAME] = Build.MODEL ?: "Android"
        }
    }

    /** Wipes the connection and sync bookkeeping but keeps appearance preferences. */
    suspend fun disconnect() = edit { prefs ->
        val theme = prefs[Keys.THEME_MODE]
        val grid = prefs[Keys.GRID_COLUMNS]
        val halftone = prefs[Keys.HALFTONE_PREVIEWS]
        val deviceId = prefs[Keys.DEVICE_ID]
        val deviceName = prefs[Keys.DEVICE_NAME]
        prefs.clear()
        theme?.let { prefs[Keys.THEME_MODE] = it }
        grid?.let { prefs[Keys.GRID_COLUMNS] = it }
        halftone?.let { prefs[Keys.HALFTONE_PREVIEWS] = it }
        deviceId?.let { prefs[Keys.DEVICE_ID] = it }
        deviceName?.let { prefs[Keys.DEVICE_NAME] = it }
    }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            onboarded = this[Keys.ONBOARDED] ?: d.onboarded,
            botId = this[Keys.BOT_ID],
            botName = this[Keys.BOT_NAME],
            botUsername = this[Keys.BOT_USERNAME],
            chatId = this[Keys.CHAT_ID],
            chatTitle = this[Keys.CHAT_TITLE],
            apiBaseUrl = this[Keys.API_BASE_URL] ?: d.apiBaseUrl,
            uploadEnabled = this[Keys.UPLOAD_ENABLED] ?: d.uploadEnabled,
            instantUpload = this[Keys.INSTANT_UPLOAD] ?: d.instantUpload,
            includePhotos = this[Keys.INCLUDE_PHOTOS] ?: d.includePhotos,
            includeVideos = this[Keys.INCLUDE_VIDEOS] ?: d.includeVideos,
            allFolders = this[Keys.ALL_FOLDERS] ?: d.allFolders,
            folders = this[Keys.FOLDERS] ?: d.folders,
            uploadSince = this[Keys.UPLOAD_SINCE] ?: d.uploadSince,
            reverseMode = this[Keys.REVERSE_MODE]?.let { runCatching { ReverseMode.valueOf(it) }.getOrNull() } ?: d.reverseMode,
            wifiOnly = this[Keys.WIFI_ONLY] ?: d.wifiOnly,
            videosWifiOnly = this[Keys.VIDEOS_WIFI_ONLY] ?: d.videosWifiOnly,
            chargingOnly = this[Keys.CHARGING_ONLY] ?: d.chargingOnly,
            silentUploads = this[Keys.SILENT_UPLOADS] ?: d.silentUploads,
            paused = this[Keys.PAUSED] ?: d.paused,
            themeMode = this[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.themeMode,
            gridColumns = (this[Keys.GRID_COLUMNS] ?: d.gridColumns).coerceIn(2, 6),
            halftonePreviews = this[Keys.HALFTONE_PREVIEWS] ?: d.halftonePreviews,
            deviceId = this[Keys.DEVICE_ID] ?: d.deviceId,
            deviceName = this[Keys.DEVICE_NAME] ?: d.deviceName,
            mediaStoreVersion = this[Keys.MEDIA_STORE_VERSION],
            lastGeneration = this[Keys.LAST_GENERATION] ?: 0L,
            lastFullScan = this[Keys.LAST_FULL_SCAN] ?: 0L,
            manifestMessageId = this[Keys.MANIFEST_MESSAGE_ID],
            manifestUniqueId = this[Keys.MANIFEST_UNIQUE_ID],
            manifestRev = this[Keys.MANIFEST_REV] ?: 0L,
            lastManifestPull = this[Keys.LAST_MANIFEST_PULL] ?: 0L,
            lastSyncAt = this[Keys.LAST_SYNC_AT] ?: 0L,
            indexDirty = this[Keys.INDEX_DIRTY] ?: false,
            lastIndexPublish = this[Keys.LAST_INDEX_PUBLISH] ?: 0L,
        )
    }
}
