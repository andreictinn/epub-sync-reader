package com.andrei.epubsync

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.room.Room
import com.andrei.epubsync.analytics.GamificationPrefsStore
import com.andrei.epubsync.analytics.PacePlannerPrefsStore
import com.andrei.epubsync.analytics.ReadingPaceTracker
import com.andrei.epubsync.data.db.AppDatabase
import com.andrei.epubsync.data.scanner.LibraryScanner
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import com.andrei.epubsync.reader.ReaderPositionRepository
import com.andrei.epubsync.sync.GitHubGistSyncAdapter
import com.andrei.epubsync.sync.SyncEngine
import com.andrei.epubsync.sync.SyncPrefsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.UUID

class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("epub_sync_prefs", Context.MODE_PRIVATE)

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val deviceId: String = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString("device_id", it).apply()
    }

    val defaultDeviceLabel: String = when {
        Build.MODEL == "KFSNWI" -> "Amazon Fire Max 11"
        Build.MODEL.startsWith(Build.MANUFACTURER, ignoreCase = true) -> Build.MODEL
        else -> "${Build.MANUFACTURER.replaceFirstChar { c -> c.uppercase() }} ${Build.MODEL}"
    }

    private val _deviceLabelState = MutableStateFlow(
        prefs.getString("device_label", null)?.takeIf { it.isNotBlank() } ?: defaultDeviceLabel
    )
    val deviceLabelState: StateFlow<String> = _deviceLabelState.asStateFlow()

    val deviceLabel: String
        get() = _deviceLabelState.value

    fun updateDeviceLabel(newLabel: String) {
        val cleaned = newLabel.trim().ifBlank { defaultDeviceLabel }.take(40)
        prefs.edit().putString("device_label", cleaned).apply()
        _deviceLabelState.value = cleaned
        positionRepository.deviceLabel = cleaned
        paceTracker.deviceLabel = cleaned
        syncEngine.localDeviceLabel = cleaned
        appScope.launch {
            database.libraryDao().updateSessionDeviceLabel(deviceId, cleaned)
            database.libraryDao().updatePositionDeviceLabel(deviceId, cleaned)
            triggerBackgroundSync()
        }
    }

    val database: AppDatabase = Room.databaseBuilder(
        appContext,
        AppDatabase::class.java,
        "epub_sync.db"
    )
        .addMigrations(
            AppDatabase.MIGRATION_1_2,
            AppDatabase.MIGRATION_2_3,
            AppDatabase.MIGRATION_3_4
        )
        .build()

    val syncPrefsStore = SyncPrefsStore(appContext)
    val gamificationPrefsStore = GamificationPrefsStore(appContext)
    val pacePlannerPrefsStore = PacePlannerPrefsStore(appContext)

    val libraryScanner = LibraryScanner(
        context = appContext,
        libraryDao = database.libraryDao(),
        getTombstoneHashes = { syncPrefsStore.getTombstoneBookHashes() },
        addTombstoneHashes = { syncPrefsStore.addTombstoneBookHashes(it) }
    )

    val positionRepository = ReaderPositionRepository(
        libraryDao = database.libraryDao(),
        deviceId = deviceId,
        deviceLabel = deviceLabel
    )

    val paceTracker = ReadingPaceTracker(
        libraryDao = database.libraryDao(),
        deviceId = deviceId,
        deviceLabel = deviceLabel
    )

    val syncEngine = SyncEngine(
        libraryDao = database.libraryDao(),
        adapter = GitHubGistSyncAdapter(),
        prefsStore = syncPrefsStore,
        localDeviceId = deviceId,
        localDeviceLabel = deviceLabel
    )

    fun triggerBackgroundSync(minIntervalMs: Long = 0L, forcePush: Boolean = false) {
        val cfg = syncPrefsStore.state.value
        if (!cfg.isConfigured) return
        if (minIntervalMs > 0L) {
            val lastMs = cfg.lastSyncEpochMs ?: 0L
            if (System.currentTimeMillis() - lastMs < minIntervalMs) return
        }
        appScope.launch {
            syncEngine.syncNow(forcePushEvenIfClean = forcePush)
        }
    }
}

class EpubSyncApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        DiagnosticsLogger.init(this)
        DiagnosticsLogger.log("INFO", "App", "Started Vellum")
        container = AppContainer(this)
    }
}
