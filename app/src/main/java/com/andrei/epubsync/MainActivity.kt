package com.andrei.epubsync

import android.app.Application
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.andrei.epubsync.analytics.GamificationEngine
import com.andrei.epubsync.analytics.InsightsEngine
import com.andrei.epubsync.analytics.PaceForecastEngine
import com.andrei.epubsync.analytics.ReadingLabEngine
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import com.andrei.epubsync.ui.diagnostics.DiagnosticsScreen
import com.andrei.epubsync.ui.insights.InsightsScreen
import com.andrei.epubsync.ui.library.LibraryScreen
import com.andrei.epubsync.ui.library.LibraryViewModel
import com.andrei.epubsync.ui.reader.ReaderScreen
import com.andrei.epubsync.ui.settings.SettingsScreen
import com.andrei.epubsync.ui.theme.EpubSyncTheme

private sealed interface AppRoute {
    data object Library : AppRoute
    data class Reader(val book: BookEntity) : AppRoute
    data object Insights : AppRoute
    data object Settings : AppRoute
    data object Diagnostics : AppRoute
}

class MainActivity : FragmentActivity() {

    private var pendingOpenEpubUri by mutableStateOf<Uri?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val container = (application as EpubSyncApplication).container
        maybeApplyDebugProvisioningIntent(intent, container)
        pendingOpenEpubUri = extractEpubViewUri(intent)

        setContent {
            EpubSyncTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    EpubSyncApp(
                        container = container,
                        pendingOpenEpubUri = pendingOpenEpubUri,
                        onConsumePendingOpenEpubUri = { pendingOpenEpubUri = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val container = (application as EpubSyncApplication).container
        maybeApplyDebugProvisioningIntent(intent, container)
        extractEpubViewUri(intent)?.let { uri ->
            pendingOpenEpubUri = uri
        }
    }

    private fun extractEpubViewUri(intent: Intent?): Uri? {
        if (intent == null || intent.action != Intent.ACTION_VIEW) return null
        return intent.data
    }

    private fun maybeApplyDebugProvisioningIntent(intent: Intent?, container: AppContainer) {
        if (intent == null) return
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!isDebuggable) return

        val gistId = intent.getStringExtra("gist_id")?.trim()
        val token = intent.getStringExtra("github_token")?.trim()
        if (!gistId.isNullOrBlank() && !token.isNullOrBlank()) {
            container.syncPrefsStore.updateCredentials(gistId, token)
            DiagnosticsLogger.log("INFO", "MainActivity", "Provisioned Gist sync credentials via USB debug intent")
            container.triggerBackgroundSync(forcePush = true)
            intent.removeExtra("gist_id")
            intent.removeExtra("github_token")
        }
        val customDeviceLabel = intent.getStringExtra("device_label")?.trim()
        if (!customDeviceLabel.isNullOrBlank()) {
            container.updateDeviceLabel(customDeviceLabel)
            DiagnosticsLogger.log("INFO", "MainActivity", "Set device label to '$customDeviceLabel' via USB debug intent")
            intent.removeExtra("device_label")
        }
    }
}

@Composable
private fun EpubSyncApp(
    container: AppContainer,
    pendingOpenEpubUri: Uri?,
    onConsumePendingOpenEpubUri: () -> Unit
) {
    val context = LocalContext.current
    val application = context.applicationContext as Application
    val lifecycleOwner = LocalLifecycleOwner.current

    var currentRoute by remember { mutableStateOf<AppRoute>(AppRoute.Library) }

    LaunchedEffect(pendingOpenEpubUri) {
        val uri = pendingOpenEpubUri ?: return@LaunchedEffect
        onConsumePendingOpenEpubUri()
        val imported = container.libraryScanner.importAndMoveEpub(uri)
        if (imported != null) {
            currentRoute = AppRoute.Reader(imported)
            container.triggerBackgroundSync()
        } else {
            Toast.makeText(context, "Could not open EPUB file", Toast.LENGTH_SHORT).show()
        }
    }

    // Auto-pull latest cross-device bookmarks whenever returning to the app
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) {
                container.triggerBackgroundSync(minIntervalMs = 15_000L)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val allBooks by container.database.libraryDao()
        .observeAllBooks()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val allSessions by container.database.libraryDao()
        .observeAllSessions()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val allAnnotations by container.database.libraryDao()
        .observeAllActiveAnnotations()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val syncConfig by container.syncPrefsStore.state.collectAsStateWithLifecycle()
    val isSyncing by container.syncEngine.isSyncing.collectAsStateWithLifecycle()
    val gamificationPrefs by container.gamificationPrefsStore.state.collectAsStateWithLifecycle()
    val pacePlannerPrefs by container.pacePlannerPrefsStore.state.collectAsStateWithLifecycle()
    val deviceLabel by container.deviceLabelState.collectAsStateWithLifecycle()

    val allPositions by container.database.libraryDao()
        .observeAllPositions()
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val gamificationSnapshot = remember(allBooks, allSessions, allAnnotations, pacePlannerPrefs.mindfulSessionsCompleted) {
        GamificationEngine.computeSnapshot(
            books = allBooks,
            sessions = allSessions,
            annotations = allAnnotations,
            mindfulSessionsCompleted = pacePlannerPrefs.mindfulSessionsCompleted
        )
    }

    // Seed baseline silently once library data loads on first run so existing history doesn't spam a banner
    LaunchedEffect(gamificationPrefs.hasSeededBaseline, allBooks.isNotEmpty(), allSessions.isNotEmpty()) {
        if (!gamificationPrefs.hasSeededBaseline && (allBooks.isNotEmpty() || allSessions.isNotEmpty())) {
            container.gamificationPrefsStore.markSnapshotSeen(gamificationSnapshot)
        }
    }

    val celebrationBanner = remember(gamificationSnapshot, gamificationPrefs) {
        container.gamificationPrefsStore.pendingCelebration(gamificationSnapshot)
    }

    val libraryFactory = remember(application, container) {
        LibraryViewModel.Factory(
            application = application,
            libraryDao = container.database.libraryDao(),
            scanner = container.libraryScanner,
            addTombstoneBookHashes = { container.syncPrefsStore.addTombstoneBookHashes(it) },
            onRequestBackgroundSync = { container.triggerBackgroundSync() }
        )
    }

    val libraryVm: LibraryViewModel = viewModel(factory = libraryFactory)
    val libraryUiState by libraryVm.uiState.collectAsStateWithLifecycle()

    when (val route = currentRoute) {
        is AppRoute.Library -> {
            LibraryScreen(
                onOpenBook = { book -> currentRoute = AppRoute.Reader(book) },
                onOpenInsights = {
                    container.gamificationPrefsStore.markSnapshotSeen(gamificationSnapshot)
                    currentRoute = AppRoute.Insights
                },
                onOpenSettings = { currentRoute = AppRoute.Settings },
                isSyncConfigured = syncConfig.isConfigured,
                isSyncing = isSyncing,
                syncSummary = syncConfig.lastSyncSummary,
                onSyncClick = {
                    if (syncConfig.isConfigured) {
                        container.triggerBackgroundSync(forcePush = false)
                    } else {
                        currentRoute = AppRoute.Settings
                    }
                },
                celebrationBanner = celebrationBanner,
                onOpenCelebration = {
                    container.gamificationPrefsStore.markSnapshotSeen(gamificationSnapshot)
                    currentRoute = AppRoute.Insights
                },
                onDismissCelebration = {
                    container.gamificationPrefsStore.markSnapshotSeen(gamificationSnapshot)
                },
                allBooks = allBooks,
                allPositions = allPositions,
                allSessions = allSessions,
                deviceLabel = deviceLabel,
                pacePlannerPrefs = pacePlannerPrefs,
                onSetTargetDate = { hash, date ->
                    container.pacePlannerPrefsStore.setTargetDate(hash, date)
                },
                onSetPaceDisplayStyle = { style ->
                    container.pacePlannerPrefsStore.setDisplayStyle(style)
                },
                onSetUseDevicePace = { enabled ->
                    container.pacePlannerPrefsStore.setUseDeviceSpecificPace(enabled)
                },
                viewModel = libraryVm
            )
        }

        is AppRoute.Reader -> {
            BackHandler { currentRoute = AppRoute.Library }
            val latestBook = allBooks.find { it.bookHash == route.book.bookHash } ?: route.book
            ReaderScreen(
                book = latestBook,
                allBooks = allBooks,
                allSessions = allSessions,
                deviceLabel = deviceLabel,
                libraryDao = container.database.libraryDao(),
                positionRepo = container.positionRepository,
                paceTracker = container.paceTracker,
                appScope = container.appScope,
                scanner = container.libraryScanner,
                sharedHttpClient = container.sharedHttpClient,
                sharedAssetRetriever = container.sharedAssetRetriever,
                onRescanLibrary = { libraryVm.rescanLibrary() },
                readerLevel = gamificationSnapshot.profile.level,
                gamificationEnabled = gamificationPrefs.gamificationEnabled,
                pacePlannerPrefs = pacePlannerPrefs,
                onSetTargetDate = { date ->
                    container.pacePlannerPrefsStore.setTargetDate(latestBook.bookHash, date)
                },
                onSetPaceDisplayStyle = { style ->
                    container.pacePlannerPrefsStore.setDisplayStyle(style)
                },
                onSetUseDevicePace = { enabled ->
                    container.pacePlannerPrefsStore.setUseDeviceSpecificPace(enabled)
                },
                onMindfulAnchorCompleted = {
                    container.pacePlannerPrefsStore.recordMindfulSessionCompleted()
                },
                onRequestBackgroundSync = {
                    container.triggerBackgroundSync(debounceMs = 4_000L)
                },
                onBack = { currentRoute = AppRoute.Library }
            )
        }

        is AppRoute.Insights -> {
            BackHandler { currentRoute = AppRoute.Library }
            val metrics = remember(allBooks, allSessions) {
                InsightsEngine.computeSummaryMetrics(allBooks, allSessions)
            }
            val genreStats = remember(allBooks, allSessions) {
                InsightsEngine.computeGenreStats(allBooks, allSessions)
            }
            val yearlyGroups = remember(allBooks) {
                InsightsEngine.groupFinishedBooksByYear(allBooks)
            }
            val tasteProfile = remember(allBooks) {
                InsightsEngine.computeTasteProfile(allBooks)
            }
            val booksByHash = remember(allBooks) {
                allBooks.associateBy { it.bookHash }
            }
            val readingRhythm = remember(allSessions, booksByHash, deviceLabel) {
                PaceForecastEngine.computeReadingRhythm(
                    sessions = allSessions,
                    booksByHash = booksByHash,
                    currentDeviceLabel = deviceLabel
                )
            }
            val readingLab = remember(allBooks, allSessions, deviceLabel) {
                ReadingLabEngine.analyze(
                    books = allBooks,
                    sessions = allSessions,
                    currentDeviceLabel = deviceLabel
                )
            }
            val activeBookForecasts = remember(allBooks, allPositions, allSessions, booksByHash, deviceLabel, pacePlannerPrefs) {
                val positionsByHash = allPositions.associateBy { it.bookHash }
                allBooks
                    .filter { book ->
                        val prog = positionsByHash[book.bookHash]?.progression ?: 0.0
                        prog > 0.0 && !book.isFinished && !book.isDnf
                    }
                    .sortedByDescending { positionsByHash[it.bookHash]?.updatedAtEpochMs ?: 0L }
                    .map { book ->
                        val prog = positionsByHash[book.bookHash]?.progression ?: 0.0
                        book to PaceForecastEngine.forecastBook(
                            book = book,
                            currentProgression = prog,
                            allSessions = allSessions,
                            booksByHash = booksByHash,
                            currentDeviceLabel = deviceLabel,
                            useDeviceSpecificPace = pacePlannerPrefs.useDeviceSpecificPace,
                            targetDate = pacePlannerPrefs.targetDateFor(book.bookHash)
                        )
                    }
            }

            InsightsScreen(
                books = allBooks,
                sessions = allSessions,
                metrics = metrics,
                genreStats = genreStats,
                yearlyGroups = yearlyGroups,
                tasteProfile = tasteProfile,
                gamification = gamificationSnapshot,
                gamificationPrefs = gamificationPrefs,
                readingRhythm = readingRhythm,
                readingLab = readingLab,
                activeBookForecasts = activeBookForecasts,
                pacePlannerPrefs = pacePlannerPrefs,
                onSetPaceDisplayStyle = { style ->
                    container.pacePlannerPrefsStore.setDisplayStyle(style)
                },
                onSetUseDevicePace = { enabled ->
                    container.pacePlannerPrefsStore.setUseDeviceSpecificPace(enabled)
                },
                onToggleGamification = { enabled ->
                    container.gamificationPrefsStore.setGamificationEnabled(enabled)
                },
                onSetPinnedTitle = { title ->
                    container.gamificationPrefsStore.setPinnedTitle(title)
                },
                onSaveBookOrganization = { book, update ->
                    libraryVm.saveBookOrganization(book, update)
                },
                onEnsureSuggestedGenres = { book ->
                    libraryVm.ensureSuggestedGenresLoaded(book)
                },
                onBack = { currentRoute = AppRoute.Library }
            )
        }

        is AppRoute.Settings -> {
            BackHandler { currentRoute = AppRoute.Library }
            SettingsScreen(
                deviceLabel = deviceLabel,
                defaultDeviceLabel = container.defaultDeviceLabel,
                deviceId = container.deviceId,
                bookCount = allBooks.size,
                sessionCount = allSessions.size,
                isScanning = libraryUiState.isScanning,
                folderUriString = libraryUiState.folderUriString,
                syncPrefsStore = container.syncPrefsStore,
                syncEngine = container.syncEngine,
                libraryScanner = container.libraryScanner,
                gamificationPrefs = gamificationPrefs,
                pacePlannerPrefs = pacePlannerPrefs,
                onUpdateDeviceLabel = { newName -> container.updateDeviceLabel(newName) },
                onRescanLibrary = { libraryVm.rescanLibrary() },
                onFolderSelected = { uri -> libraryVm.onFolderSelected(uri) },
                onRestoreTrashedAndRescan = { cb -> libraryVm.restoreTrashedAndRescan(cb) },
                onToggleGamification = { enabled ->
                    container.gamificationPrefsStore.setGamificationEnabled(enabled)
                },
                onSetPaceDisplayStyle = { style ->
                    container.pacePlannerPrefsStore.setDisplayStyle(style)
                },
                onSetUseDevicePace = { enabled ->
                    container.pacePlannerPrefsStore.setUseDeviceSpecificPace(enabled)
                },
                onOpenDiagnostics = { currentRoute = AppRoute.Diagnostics },
                onBack = { currentRoute = AppRoute.Library }
            )
        }

        is AppRoute.Diagnostics -> {
            BackHandler { currentRoute = AppRoute.Settings }
            DiagnosticsScreen(
                deviceLabel = deviceLabel,
                defaultDeviceLabel = container.defaultDeviceLabel,
                deviceId = container.deviceId,
                bookCount = allBooks.size,
                sessionCount = allSessions.size,
                syncPrefsStore = container.syncPrefsStore,
                syncEngine = container.syncEngine,
                onUpdateDeviceLabel = { newName -> container.updateDeviceLabel(newName) },
                onRestoreTrashedAndRescan = { cb -> libraryVm.restoreTrashedAndRescan(cb) },
                onBack = { currentRoute = AppRoute.Settings }
            )
        }
    }
}
