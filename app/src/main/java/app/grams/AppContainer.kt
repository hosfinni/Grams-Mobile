package app.grams

import android.app.Application
import app.grams.data.db.GramsDatabase
import app.grams.data.settings.SecretStore
import app.grams.data.settings.SettingsStore
import app.grams.media.CloudThumbFetcher
import app.grams.media.CloudThumbKeyer
import app.grams.media.LocalThumbFetcher
import app.grams.media.LocalThumbKeyer
import app.grams.media.MediaHasher
import app.grams.media.MediaScanner
import app.grams.media.MediaWriter
import app.grams.media.OriginalCache
import java.io.File
import app.grams.media.PreviewCache
import app.grams.media.Thumbnailer
import app.grams.sync.DeviceConditions
import app.grams.sync.InstantSyncService
import app.grams.sync.LibraryIndex
import app.grams.sync.SyncEngine
import app.grams.sync.SyncLog
import app.grams.sync.SyncScheduler
import app.grams.telegram.TelegramApi
import app.grams.telegram.TelegramEndpoint
import coil3.ImageLoader
import coil3.request.crossfade
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Hand-wired dependencies. Small enough that a DI framework would only add ceremony. */
class AppContainer(private val app: Application) {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val settings = SettingsStore(app)
    val secrets = SecretStore(app)
    val db: GramsDatabase = GramsDatabase.build(app)

    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val api = TelegramApi(http) {
        TelegramEndpoint(settings.snapshot().apiBaseUrl, secrets.currentToken().orEmpty())
    }

    val scanner = MediaScanner(app)
    val thumbnailer = Thumbnailer(app)
    private val hasher = MediaHasher(app)
    private val writer = MediaWriter(app)
    val previews = PreviewCache(app, api)
    val originals = OriginalCache(File(app.cacheDir, "originals"), api)
    val conditions = DeviceConditions(app)
    val log = SyncLog(db.log())
    val index = LibraryIndex(api, db, settings, log)
    val scheduler = SyncScheduler(app)

    val engine = SyncEngine(
        context = app,
        settings = settings,
        secrets = secrets,
        db = db,
        api = api,
        index = index,
        scanner = scanner,
        hasher = hasher,
        thumbnailer = thumbnailer,
        writer = writer,
        previews = previews,
        conditions = conditions,
        log = log,
    )

    val imageLoader: ImageLoader = ImageLoader.Builder(app)
        .components {
            add(CloudThumbFetcher.Factory(previews))
            add(CloudThumbKeyer())
            add(LocalThumbFetcher.Factory(thumbnailer))
            add(LocalThumbKeyer())
        }
        .crossfade(true)
        .build()

    /** A client for credentials the user is still trying out during setup. */
    fun apiFor(token: String, baseUrl: String): TelegramApi = api.withEndpoint(TelegramEndpoint(baseUrl, token))

    /** Forgets the bot, the group and all sync state on this device. Gallery files are untouched. */
    suspend fun disconnect() {
        scheduler.cancelAll()
        InstantSyncService.stop(app)
        secrets.saveToken(null)
        settings.disconnect()
        index.forget()
        withContext(Dispatchers.IO) { db.clearAllTables() }
        imageLoader.memoryCache?.clear()
        previews.clear()
        originals.clear()
    }
}

