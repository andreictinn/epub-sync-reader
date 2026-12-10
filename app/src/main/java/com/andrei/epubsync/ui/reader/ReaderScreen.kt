package com.andrei.epubsync.ui.reader

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import androidx.compose.ui.text.font.FontWeight as ComposeFontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.doOnAttach
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.andrei.epubsync.analytics.PaceDisplayStyle
import com.andrei.epubsync.analytics.PaceForecastEngine
import com.andrei.epubsync.analytics.PacePlannerPrefsState
import com.andrei.epubsync.analytics.ReadingPaceTracker
import java.time.LocalDate
import com.andrei.epubsync.data.db.AnnotationEntity
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.BookRatingTags
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import com.andrei.epubsync.ui.library.QuickRateSheet
import com.andrei.epubsync.reader.BookCompletionDetector
import com.andrei.epubsync.reader.BookPageIndex
import com.andrei.epubsync.reader.ReaderFontChoice
import com.andrei.epubsync.reader.ReaderPositionRepository
import com.andrei.epubsync.reader.ReaderPrefsState
import com.andrei.epubsync.reader.ReaderPrefsStore
import com.andrei.epubsync.reader.ReaderTheme
import com.andrei.epubsync.reader.ReadingLayoutMode
import com.andrei.epubsync.reader.formatChapterPagesRemaining
import com.andrei.epubsync.reader.formatFooterStats
import com.andrei.epubsync.reader.formatVerboseMinutesRemaining
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.epub.css.FontStyle
import org.readium.r2.navigator.epub.css.FontWeight
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.Spread
import org.readium.r2.navigator.preferences.Theme as ReadiumTheme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.publication.services.positionsByReadingOrder
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import kotlin.math.abs

private data class FlatTocEntry(
    val link: Link,
    val title: String,
    val depth: Int,
    val cleanHref: String
)

private fun flattenToc(links: List<Link>, depth: Int = 0): List<FlatTocEntry> =
    links.flatMap { link ->
        val cleanHref = link.href.toString().substringBefore('#').trimStart('/')
        val title = link.title?.trim()?.takeIf { it.isNotBlank() } ?: cleanHref
        listOf(FlatTocEntry(link = link, title = title, depth = depth, cleanHref = cleanHref)) +
            flattenToc(link.children, depth + 1)
    }

@OptIn(ExperimentalReadiumApi::class)
private fun buildCustomFontNavigatorConfig(): EpubNavigatorFragment.Configuration =
    EpubNavigatorFragment.Configuration(
        servedAssets = listOf("fonts/*")
    ).apply {
        addFontFamilyDeclaration(FontFamily("Literata")) {
            addFontFace {
                addSource("fonts/Literata-Regular.ttf", preload = true)
                setFontStyle(FontStyle.NORMAL)
                setFontWeight(200..900)
            }
            addFontFace {
                addSource("fonts/Literata-Italic.ttf", preload = false)
                setFontStyle(FontStyle.ITALIC)
                setFontWeight(200..900)
            }
        }
        addFontFamilyDeclaration(FontFamily("Atkinson Hyperlegible")) {
            addFontFace {
                addSource("fonts/AtkinsonHyperlegible-Regular.ttf", preload = true)
                setFontStyle(FontStyle.NORMAL)
                setFontWeight(FontWeight.NORMAL)
            }
            addFontFace {
                addSource("fonts/AtkinsonHyperlegible-Italic.ttf", preload = false)
                setFontStyle(FontStyle.ITALIC)
                setFontWeight(FontWeight.NORMAL)
            }
            addFontFace {
                addSource("fonts/AtkinsonHyperlegible-Bold.ttf", preload = false)
                setFontStyle(FontStyle.NORMAL)
                setFontWeight(FontWeight.BOLD)
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalReadiumApi::class)
@Composable
fun ReaderScreen(
    book: BookEntity,
    allBooks: List<BookEntity> = emptyList(),
    allSessions: List<ReadingSessionEntity>,
    deviceLabel: String,
    libraryDao: LibraryDao,
    positionRepo: ReaderPositionRepository,
    paceTracker: ReadingPaceTracker,
    appScope: CoroutineScope,
    readerLevel: Int = 1,
    gamificationEnabled: Boolean = true,
    pacePlannerPrefs: PacePlannerPrefsState = PacePlannerPrefsState(),
    onSetTargetDate: (LocalDate?) -> Unit = {},
    onSetPaceDisplayStyle: (PaceDisplayStyle) -> Unit = {},
    onSetUseDevicePace: (Boolean) -> Unit = {},
    onMindfulAnchorCompleted: () -> Int = { 0 },
    onRequestBackgroundSync: () -> Unit = {},
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = context as? FragmentActivity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()

    val prefsStore = remember { ReaderPrefsStore(context) }
    var prefsState by remember { mutableStateOf(prefsStore.load()) }
    var showChrome by remember { mutableStateOf(false) }
    var showTocSheet by remember { mutableStateOf(false) }
    var showAnnotationsSheet by remember { mutableStateOf(false) }
    var showRhythmSheet by remember { mutableStateOf(false) }
    var activeAnchorMinutes by remember(book.bookHash) { mutableStateOf<Int?>(null) }
    var completedAnchorMessage by remember(book.bookHash) { mutableStateOf<String?>(null) }
    var showEndOfBookRateSheet by remember(book.bookHash) { mutableStateOf(false) }
    var exitAfterRateSheet by remember(book.bookHash) { mutableStateOf(false) }
    var statusToast by remember { mutableStateOf<String?>(null) }

    var publication by remember { mutableStateOf<Publication?>(null) }
    var tocEntries by remember { mutableStateOf<List<FlatTocEntry>>(emptyList()) }
    var pageIndex by remember { mutableStateOf(BookPageIndex.EMPTY) }
    var bookSessions by remember { mutableStateOf<List<ReadingSessionEntity>>(emptyList()) }
    var bookTotalWords by remember(book.estimatedTotalWords) { mutableStateOf(book.estimatedTotalWords) }
    var initialLocator by remember { mutableStateOf<Locator?>(null) }
    var currentLocator by remember { mutableStateOf<Locator?>(null) }
    var progression by remember { mutableDoubleStateOf(0.0) }
    var isScrubbingSlider by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var navigatorRef by remember { mutableStateOf<EpubNavigatorFragment?>(null) }

    val annotations by libraryDao.observeActiveAnnotationsForBook(book.bookHash)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val containerId = remember { View.generateViewId() }
    val fragmentTag = remember(book.bookHash) { "epub_nav_${book.bookHash.take(12)}" }

    val shouldHideSystemBars = prefsState.distractionFreeMode &&
        !showChrome &&
        !showTocSheet &&
        !showAnnotationsSheet &&
        !showEndOfBookRateSheet
    val latestShouldHideSystemBars by rememberUpdatedState(shouldHideSystemBars)

    LaunchedEffect(statusToast) {
        if (statusToast != null) {
            delay(2200L)
            statusToast = null
        }
    }

    // Apply status-bar contrast, immersive mode, keep-screen-on, and custom reader brightness cleanly
    SideEffect {
        val window = activity?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        val useLightIcons = prefsState.theme.isDarkChrome
        controller.isAppearanceLightStatusBars = !useLightIcons
        controller.isAppearanceLightNavigationBars = !useLightIcons
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (shouldHideSystemBars) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }

        if (prefsState.keepScreenOn) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        val lp = window.attributes
        val targetBrightness = if (prefsState.customBrightness < 0f) {
            WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        } else {
            prefsState.customBrightness.coerceIn(0.04f, 1.0f)
        }
        if (abs(lp.screenBrightness - targetBrightness) > 0.005f) {
            lp.screenBrightness = targetBrightness
            window.attributes = lp
        }
    }

    // Re-apply Readium highlight decorations whenever synced/local highlights change
    LaunchedEffect(annotations, navigatorRef) {
        val nav = navigatorRef ?: return@LaunchedEffect
        val decorations = annotations
            .filter { it.kind == AnnotationEntity.KIND_HIGHLIGHT }
            .mapNotNull { ann ->
                val loc = runCatching { Locator.fromJSON(JSONObject(ann.locatorJson)) }.getOrNull()
                    ?: return@mapNotNull null
                Decoration(
                    id = ann.annotationId,
                    locator = loc,
                    style = Decoration.Style.Highlight(tint = 0x66FFD54F)
                )
            }
        runCatching { nav.applyDecorations(decorations, group = "user_highlights") }
    }

    fun buildEpubPreferences(state: ReaderPrefsState): EpubPreferences {
        val readiumTheme = when (state.theme) {
            ReaderTheme.LIGHT -> ReadiumTheme.LIGHT
            ReaderTheme.SEPIA, ReaderTheme.PARCHMENT -> ReadiumTheme.SEPIA
            ReaderTheme.DARK,
            ReaderTheme.NORDIC_SLATE,
            ReaderTheme.AMOLED_MIDNIGHT,
            ReaderTheme.SHIRE_MOSS,
            ReaderTheme.STORMLIGHT_SAPPHIRE,
            ReaderTheme.CORUSCANT_DUSK -> ReadiumTheme.DARK
        }
        val family = state.fontChoice.cssFamilyName?.let { FontFamily(it) }
        return EpubPreferences(
            theme = readiumTheme,
            spread = Spread.NEVER, // Always single-page even on 11-inch Fire Max 11 landscape
            scroll = state.layoutMode == ReadingLayoutMode.SCROLL,
            fontFamily = family,
            publisherStyles = if (family != null) false else null,
            fontSize = state.fontSize,
            backgroundColor = ReadiumColor(state.theme.bgArgbInt),
            textColor = ReadiumColor(state.theme.fgArgbInt)
        )
    }

    fun applyPrefs(next: ReaderPrefsState) {
        val fontChanged = next.fontChoice != prefsState.fontChoice
        prefsState = next
        prefsStore.save(next)
        navigatorRef?.submitPreferences(buildEpubPreferences(next))
        if (fontChanged) {
            scope.launch {
                paceTracker.switchFontMidSession(next.fontChoice.label)
                bookSessions = libraryDao.getSessionsForBook(book.bookHash)
            }
        }
    }

    fun saveBookmarkOnly() {
        val loc = currentLocator ?: return
        scope.launch {
            positionRepo.savePosition(book.bookHash, loc, markDirtyForSync = true)
        }
    }

    fun flushBookmarkAndEndSession(
        triggerRemoteSync: Boolean = false,
        refreshBookSessions: Boolean = false
    ) {
        val loc = currentLocator
        appScope.launch {
            if (loc != null) {
                positionRepo.savePosition(book.bookHash, loc, markDirtyForSync = true)
            }
            paceTracker.finishAndPersistSession()
            if (refreshBookSessions) {
                val updated = libraryDao.getSessionsForBook(book.bookHash)
                scope.launch { bookSessions = updated }
            }
            if (triggerRemoteSync) {
                onRequestBackgroundSync()
            }
        }
    }

    LaunchedEffect(book.bookHash, book.localUri) {
        val rawUri = book.localUri
        if (rawUri.isNullOrBlank()) {
            errorMessage = "No local EPUB file is linked on this device."
            return@LaunchedEffect
        }
        try {
            val uri = Uri.parse(rawUri)
            val url = uri.toAbsoluteUrl()
            if (url == null) {
                errorMessage = "Invalid book URI: $rawUri"
                return@LaunchedEffect
            }

            val httpClient = DefaultHttpClient()
            val assetRetriever = AssetRetriever(context.contentResolver, httpClient)
            val asset = assetRetriever.retrieve(url).getOrElse { err ->
                errorMessage = "Failed to open EPUB file: ${err.message}"
                DiagnosticsLogger.log("ERROR", "ReaderScreen", "Asset error for ${book.title}: ${err.message}")
                return@LaunchedEffect
            }

            val parser = DefaultPublicationParser(
                context = context,
                httpClient = httpClient,
                assetRetriever = assetRetriever,
                pdfFactory = null
            )
            val opener = PublicationOpener(publicationParser = parser)
            val pub = opener.open(asset, allowUserInteraction = true).getOrElse { err ->
                asset.close()
                errorMessage = "Failed to parse EPUB: ${err.message}"
                DiagnosticsLogger.log("ERROR", "ReaderScreen", "Parse error for ${book.title}: ${err.message}")
                return@LaunchedEffect
            }

            // Build deterministic page index from Readium's 1,024-byte text blocks (~180 words per position)
            val builtPageIndex = runCatching {
                BookPageIndex.fromPositionsByReadingOrder(pub.positionsByReadingOrder())
            }.getOrDefault(BookPageIndex.EMPTY)
            pageIndex = builtPageIndex

            val resolvedWords = bookTotalWords ?: if (builtPageIndex.totalPages > 0) {
                (builtPageIndex.totalPages * 180).coerceAtLeast(500)
            } else {
                null
            }

            if (resolvedWords != null && book.estimatedTotalWords == null) {
                bookTotalWords = resolvedWords
                libraryDao.updateEstimatedTotalWords(
                    bookHash = book.bookHash,
                    estimatedTotalWords = resolvedWords,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            }

            val saved = positionRepo.loadSavedLocator(book.bookHash)
            val startProg = saved?.locations?.totalProgression ?: saved?.locations?.progression ?: 0.0
            initialLocator = saved
            currentLocator = saved
            progression = startProg
            tocEntries = flattenToc(pub.tableOfContents)
            bookSessions = libraryDao.getSessionsForBook(book.bookHash)
            publication = pub
            paceTracker.startSession(
                bookHash = book.bookHash,
                currentProgression = startProg,
                fontLabel = prefsState.fontChoice.label,
                bookEstimatedTotalWords = resolvedWords
            )
            DiagnosticsLogger.log("INFO", "ReaderScreen", "Opened '${book.title}' (${book.bookHash.take(8)}) words=${resolvedWords ?: -1}")
        } catch (e: Exception) {
            errorMessage = "Reader error: ${e.message}"
            DiagnosticsLogger.log("ERROR", "ReaderScreen", "Exception opening '${book.title}': ${e.message}")
        }
    }

    DisposableEffect(lifecycleOwner, book.bookHash) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    if (publication != null) {
                        paceTracker.startSession(
                            bookHash = book.bookHash,
                            currentProgression = progression,
                            fontLabel = prefsState.fontChoice.label,
                            bookEstimatedTotalWords = bookTotalWords
                        )
                    }
                }
                Lifecycle.Event.ON_RESUME -> {
                    activity?.window?.let { win ->
                        val controller = WindowCompat.getInsetsController(win, view)
                        if (latestShouldHideSystemBars) {
                            controller.hide(WindowInsetsCompat.Type.systemBars())
                        } else {
                            controller.show(WindowInsetsCompat.Type.systemBars())
                        }
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    flushBookmarkAndEndSession(triggerRemoteSync = true, refreshBookSessions = true)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Restore window flags, brightness, and system bars on exit
            activity?.window?.let { win ->
                win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val lp = win.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                win.attributes = lp
                val controller = WindowCompat.getInsetsController(win, view)
                controller.show(WindowInsetsCompat.Type.systemBars())
                controller.isAppearanceLightStatusBars = true
                controller.isAppearanceLightNavigationBars = true
            }
            val fm = activity?.supportFragmentManager
            val existingFrag = fm?.findFragmentByTag(fragmentTag)
            if (existingFrag != null && !fm.isStateSaved) {
                fm.beginTransaction().remove(existingFrag).commitNowAllowingStateLoss()
            }
            flushBookmarkAndEndSession(triggerRemoteSync = true)
            publication?.close()
        }
    }

    val activeHrefClean = remember(currentLocator) {
        currentLocator?.href?.toString()?.substringBefore('#')?.trimStart('/')
    }
    val activeChapterTitle = remember(activeHrefClean, tocEntries, currentLocator) {
        currentLocator?.title?.takeIf { it.isNotBlank() }
            ?: tocEntries.lastOrNull { entry ->
                activeHrefClean != null && (
                    activeHrefClean == entry.cleanHref ||
                        activeHrefClean.endsWith(entry.cleanHref) ||
                        entry.cleanHref.endsWith(activeHrefClean)
                    )
            }?.title
    }
    val nearbyBookmark = remember(annotations, progression) {
        annotations.firstOrNull {
            it.kind == AnnotationEntity.KIND_BOOKMARK && abs(it.progression - progression) < 0.003
        }
    }
    val paceEstimate = remember(bookSessions, allSessions, progression, bookTotalWords) {
        paceTracker.estimatePace(
            bookSessions = bookSessions,
            currentProgression = progression,
            allSessions = allSessions,
            bookEstimatedTotalWords = bookTotalWords
        )
    }
    val booksByHash = remember(allBooks, book, bookTotalWords) {
        buildMap {
            allBooks.forEach { put(it.bookHash, it) }
            put(book.bookHash, book.copy(estimatedTotalWords = bookTotalWords ?: book.estimatedTotalWords))
        }
    }
    val bookForecast = remember(
        book,
        bookTotalWords,
        progression,
        allSessions,
        booksByHash,
        deviceLabel,
        pacePlannerPrefs
    ) {
        PaceForecastEngine.forecastBook(
            book = book.copy(estimatedTotalWords = bookTotalWords ?: book.estimatedTotalWords),
            currentProgression = progression,
            allSessions = allSessions,
            booksByHash = booksByHash,
            currentDeviceLabel = deviceLabel,
            useDeviceSpecificPace = pacePlannerPrefs.useDeviceSpecificPace,
            targetDate = pacePlannerPrefs.targetDateFor(book.bookHash)
        )
    }

    // Quiet Mindful Session Anchor timer — no ticking countdown on the reading canvas
    LaunchedEffect(activeAnchorMinutes) {
        val targetMins = activeAnchorMinutes ?: return@LaunchedEffect
        delay(targetMins * 60_000L)
        val totalDone = onMindfulAnchorCompleted()
        activeAnchorMinutes = null
        completedAnchorMessage = buildString {
            append("${targetMins}m mindful session complete")
            if (gamificationEnabled) append(" · +25 XP")
            if (totalDone > 1) append(" ($totalDone quiet sessions)")
            else append(" · finish your page whenever you're ready")
        }
    }
    val currentPage = remember(pageIndex, currentLocator, progression, isScrubbingSlider) {
        pageIndex.resolveCurrentPage(
            locator = currentLocator,
            progression = progression,
            isScrubbing = isScrubbingSlider
        )
    }
    val pagesLeftInChapter = remember(pageIndex, activeHrefClean, currentPage, isScrubbingSlider) {
        if (isScrubbingSlider) null else pageIndex.pagesRemainingInResource(activeHrefClean, currentPage)
    }

    fun toggleBookmarkAtCurrentSpot() {
        val loc = currentLocator ?: return
        scope.launch {
            val now = System.currentTimeMillis()
            if (nearbyBookmark != null) {
                libraryDao.softDeleteAnnotation(nearbyBookmark.annotationId, now)
                statusToast = "Removed bookmark"
            } else {
                val snippet = loc.text.highlight?.take(140) ?: loc.text.before?.takeLast(90)
                libraryDao.upsertAnnotation(
                    AnnotationEntity(
                        bookHash = book.bookHash,
                        kind = AnnotationEntity.KIND_BOOKMARK,
                        locatorJson = loc.toJSON().toString(),
                        progression = progression.coerceIn(0.0, 1.0),
                        chapterTitle = activeChapterTitle,
                        selectedText = snippet,
                        createdAtEpochMs = now,
                        updatedAtEpochMs = now,
                        sourceDeviceLabel = deviceLabel,
                        needsSync = true
                    )
                )
                val pageLabel = currentPage?.let { "p. $it (" } ?: ""
                val pageClose = if (currentPage != null) ")" else ""
                statusToast = "Saved bookmark at $pageLabel${"%.1f".format(progression * 100)}%$pageClose"
            }
            onRequestBackgroundSync()
        }
    }

    fun saveHighlightFromCurrentSelection() {
        val nav = navigatorRef ?: return
        scope.launch {
            val sel = runCatching { nav.currentSelection() }.getOrNull()
            val selLoc = sel?.locator
            val quote = selLoc?.text?.highlight?.trim()
            if (selLoc == null || quote.isNullOrBlank()) {
                statusToast = "Long-press text in the book first, then tap Highlight"
                return@launch
            }
            val now = System.currentTimeMillis()
            val prog = (selLoc.locations.totalProgression ?: selLoc.locations.progression ?: progression)
                .coerceIn(0.0, 1.0)
            libraryDao.upsertAnnotation(
                AnnotationEntity(
                    bookHash = book.bookHash,
                    kind = AnnotationEntity.KIND_HIGHLIGHT,
                    locatorJson = selLoc.toJSON().toString(),
                    progression = prog,
                    chapterTitle = activeChapterTitle,
                    selectedText = quote.take(500),
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                    sourceDeviceLabel = deviceLabel,
                    needsSync = true
                )
            )
            runCatching { nav.clearSelection() }
            statusToast = "Saved highlight (${quote.take(28)}...)"
            onRequestBackgroundSync()
        }
    }

    val lastSpineHrefClean = remember(publication) {
        val order = publication?.readingOrder.orEmpty()
        if (order.size > 1) {
            BookPageIndex.normalizeHref(order.last().href.toString())
        } else {
            null
        }
    }
    val isOnLastSpineItem = remember(activeHrefClean, lastSpineHrefClean) {
        activeHrefClean != null && lastSpineHrefClean != null && (
            activeHrefClean == lastSpineHrefClean ||
                activeHrefClean.endsWith(lastSpineHrefClean) ||
                lastSpineHrefClean.endsWith(activeHrefClean)
            )
    }
    val showFinishPill = remember(
        publication,
        book.isFinished,
        isScrubbingSlider,
        currentPage,
        pageIndex.totalPages,
        progression,
        isOnLastSpineItem
    ) {
        publication != null && BookCompletionDetector.shouldShowFinishPill(
            isFinished = book.isFinished,
            isScrubbing = isScrubbingSlider,
            currentPage = currentPage,
            totalPages = pageIndex.totalPages,
            progression = progression,
            isOnLastSpineItem = isOnLastSpineItem
        )
    }

    fun requestExitReader() {
        val shouldPrompt = publication != null && BookCompletionDetector.shouldPromptOnExit(
            isFinished = book.isFinished,
            currentPage = currentPage,
            totalPages = pageIndex.totalPages,
            progression = progression,
            isOnLastSpineItem = isOnLastSpineItem
        )
        if (shouldPrompt) {
            showChrome = false
            exitAfterRateSheet = true
            showEndOfBookRateSheet = true
        } else {
            flushBookmarkAndEndSession(triggerRemoteSync = true)
            onBack()
        }
    }

    BackHandler {
        when {
            showEndOfBookRateSheet -> {
                showEndOfBookRateSheet = false
                if (exitAfterRateSheet) {
                    exitAfterRateSheet = false
                    flushBookmarkAndEndSession(triggerRemoteSync = true)
                    onBack()
                }
            }
            showTocSheet -> showTocSheet = false
            showAnnotationsSheet -> showAnnotationsSheet = false
            showChrome -> showChrome = false
            else -> requestExitReader()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(prefsState.theme.surfaceColor)
    ) {
        when {
            errorMessage != null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(errorMessage!!, color = prefsState.theme.contentColor)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = onBack) { Text("Back to Library") }
                }
            }

            publication == null || activity == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }

            else -> {
                val activePub = publication!!
                val readerModifier = if (prefsState.distractionFreeMode) {
                    Modifier
                        .fillMaxSize()
                        .displayCutoutPadding()
                        .padding(vertical = 8.dp)
                } else {
                    Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .padding(bottom = 24.dp)
                }
                AndroidView(
                    modifier = readerModifier,
                    factory = { ctx ->
                        FragmentContainerView(ctx).apply {
                            id = containerId
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )

                            doOnAttach {
                                val fm = activity.supportFragmentManager
                                if (fm.isDestroyed || fm.isStateSaved) return@doOnAttach

                                val existing = fm.findFragmentByTag(fragmentTag) as? EpubNavigatorFragment
                                val fragment = if (existing != null) {
                                    existing
                                } else {
                                    val navFactory = EpubNavigatorFactory(activePub)
                                    fm.fragmentFactory = navFactory.createFragmentFactory(
                                        initialLocator = initialLocator,
                                        initialPreferences = buildEpubPreferences(prefsState),
                                        configuration = buildCustomFontNavigatorConfig()
                                    )
                                    (fm.fragmentFactory.instantiate(
                                        activity.classLoader,
                                        EpubNavigatorFragment::class.java.name
                                    ) as EpubNavigatorFragment).also { created ->
                                        fm.beginTransaction()
                                            .replace(containerId, created, fragmentTag)
                                            .commitNowAllowingStateLoss()
                                    }
                                }

                                navigatorRef = fragment

                                fragment.addInputListener(
                                    DirectionalNavigationAdapter(navigator = fragment)
                                )
                                fragment.addInputListener(object : InputListener {
                                    override fun onTap(event: TapEvent): Boolean {
                                        statusToast = null
                                        showChrome = !showChrome
                                        return true
                                    }
                                })

                                fragment.lifecycleScope.launch {
                                    fragment.currentLocator.collect { loc ->
                                        currentLocator = loc
                                        val updated = loc.locations.totalProgression
                                            ?: loc.locations.progression
                                            ?: progression
                                        progression = updated
                                        paceTracker.onUserInteraction(newProgression = updated)
                                        positionRepo.savePosition(
                                            bookHash = book.bookHash,
                                            locator = loc,
                                            markDirtyForSync = true
                                        )
                                    }
                                }
                            }
                        }
                    }
                )

                // Subtle passive 1-line reading footer along the bottom safe area (hidden in distraction-free mode)
                if (!prefsState.distractionFreeMode) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .fillMaxWidth()
                            .height(24.dp)
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = statusToast ?: activeChapterTitle ?: book.title,
                            style = MaterialTheme.typography.labelSmall,
                            color = prefsState.theme.contentColor.copy(alpha = if (statusToast != null) 0.85f else 0.55f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        val rightLabel = formatFooterStats(
                            mode = prefsState.footerMode,
                            currentPage = currentPage,
                            totalPages = pageIndex.totalPages,
                            progression = progression,
                            estimatedMinutesRemaining = if (pacePlannerPrefs.displayStyle == PaceDisplayStyle.HIDDEN) {
                                null
                            } else {
                                bookForecast.estimatedMinutesRemaining ?: paceEstimate.estimatedMinutesRemaining
                            }
                        )
                        Text(
                            text = rightLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = prefsState.theme.contentColor.copy(alpha = 0.55f),
                            maxLines = 1,
                            modifier = Modifier
                                .clickable {
                                    applyPrefs(prefsState.copy(footerMode = prefsState.footerMode.next()))
                                }
                                .padding(start = 12.dp)
                        )
                    }
                }

                // Gentle Mindful Session Anchor completion banner (dismissible, non-blocking)
                AnimatedVisibility(
                    visible = completedAnchorMessage != null && !showChrome,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Surface(
                        onClick = { completedAnchorMessage = null },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.96f),
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        tonalElevation = 4.dp,
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = completedAnchorMessage ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Text(
                                text = "Dismiss",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Non-blocking completion pill on the final stretch of the book
                AnimatedVisibility(
                    visible = showFinishPill && !showChrome && !showEndOfBookRateSheet,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .navigationBarsPadding()
                        .padding(end = 16.dp, bottom = if (prefsState.distractionFreeMode) 16.dp else 34.dp)
                ) {
                    Surface(
                        onClick = {
                            exitAfterRateSheet = false
                            showEndOfBookRateSheet = true
                        },
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        shadowElevation = 4.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                modifier = Modifier.height(16.dp)
                            )
                            Text(
                                text = "Finish & Rate",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = ComposeFontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showChrome,
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            TopAppBar(
                title = {
                    Text(
                        text = book.title,
                        color = prefsState.theme.chromeFgColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    OutlinedButton(
                        onClick = { requestExitReader() },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = prefsState.theme.chromeFgColor
                        ),
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text("Library")
                    }
                },
                actions = {
                    IconButton(onClick = { toggleBookmarkAtCurrentSpot() }) {
                        Icon(
                            imageVector = if (nearbyBookmark != null) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                            contentDescription = "Bookmark Current Spot",
                            tint = prefsState.theme.chromeFgColor
                        )
                    }
                    IconButton(onClick = { saveHighlightFromCurrentSelection() }) {
                        Icon(
                            imageVector = Icons.Default.FormatQuote,
                            contentDescription = "Highlight Selected Text",
                            tint = prefsState.theme.chromeFgColor
                        )
                    }
                    if (annotations.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showAnnotationsSheet = true },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = prefsState.theme.chromeFgColor
                            ),
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Text("Marks (${annotations.size})")
                        }
                    }
                    if (tocEntries.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { showTocSheet = true },
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = prefsState.theme.chromeFgColor
                            ),
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Text("Chapters")
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = prefsState.theme.chromeBgColor.copy(alpha = 0.97f),
                    titleContentColor = prefsState.theme.chromeFgColor
                )
            )
        }

        AnimatedVisibility(
            visible = showChrome && publication != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                tonalElevation = 4.dp,
                color = prefsState.theme.chromeBgColor.copy(alpha = 0.98f),
                contentColor = prefsState.theme.chromeFgColor,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            val progressHeader = if (currentPage != null && pageIndex.isAvailable) {
                                "Page $currentPage of ${pageIndex.totalPages}  •  ${"%.1f".format(progression * 100)}%"
                            } else {
                                "Progress: ${"%.1f".format(progression * 100)}%"
                            }
                            Text(
                                text = progressHeader,
                                style = MaterialTheme.typography.labelLarge,
                                color = prefsState.theme.chromeFgColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val rhythmHint = PaceForecastEngine.formatCardHint(
                                forecast = bookForecast,
                                style = pacePlannerPrefs.displayStyle
                            )
                            val paceLine = buildList {
                                if (rhythmHint != null) {
                                    add(rhythmHint)
                                } else if (pacePlannerPrefs.displayStyle != PaceDisplayStyle.HIDDEN) {
                                    paceEstimate.estimatedMinutesRemaining?.let { add(formatVerboseMinutesRemaining(it)) }
                                }
                                pagesLeftInChapter?.let { add(formatChapterPagesRemaining(it)) }
                                if (pacePlannerPrefs.displayStyle == PaceDisplayStyle.DETAILED) {
                                    (bookForecast.effectiveWpm ?: paceEstimate.estimatedWordsPerMinute)?.let { add("$it WPM") }
                                }
                                if (activeAnchorMinutes != null) {
                                    add("${activeAnchorMinutes}m anchor active")
                                }
                            }.joinToString(" • ")
                            Text(
                                text = paceLine.ifEmpty { "Reading Rhythm & Session Anchor" },
                                style = MaterialTheme.typography.labelSmall,
                                color = prefsState.theme.chromeFgColor.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .clickable {
                                        showChrome = false
                                        showRhythmSheet = true
                                    }
                                    .padding(vertical = 2.dp)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (!book.isFinished) {
                                OutlinedButton(
                                    onClick = {
                                        showChrome = false
                                        exitAfterRateSheet = false
                                        showEndOfBookRateSheet = true
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = prefsState.theme.chromeFgColor
                                    )
                                ) { Text("Finish") }
                            }
                            OutlinedButton(
                                onClick = {
                                    applyPrefs(
                                        prefsState.copy(
                                            fontSize = (prefsState.fontSize - 0.1).coerceAtLeast(0.75)
                                        )
                                    )
                                },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = prefsState.theme.chromeFgColor
                                )
                            ) { Text("A-") }
                            OutlinedButton(
                                onClick = {
                                    applyPrefs(
                                        prefsState.copy(
                                            fontSize = (prefsState.fontSize + 0.1).coerceAtMost(2.0)
                                        )
                                    )
                                },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = prefsState.theme.chromeFgColor
                                )
                            ) { Text("A+") }
                        }
                    }

                    Slider(
                        value = progression.toFloat().coerceIn(0f, 1f),
                        onValueChange = {
                            isScrubbingSlider = true
                            progression = it.toDouble()
                        },
                        onValueChangeFinished = {
                            isScrubbingSlider = false
                            val pub = publication ?: return@Slider
                            val desiredProg = progression
                            scope.launch {
                                val target = pub.locateProgression(desiredProg)
                                if (target != null) {
                                    navigatorRef?.go(target, animated = false)
                                    currentLocator = target
                                    paceTracker.onUserInteraction(newProgression = desiredProg)
                                    saveBookmarkOnly()
                                }
                            }
                        }
                    )

                    // Font selector row (for individuated reading speed experiment)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReaderFontChoice.entries.forEach { fc ->
                            FilterChip(
                                selected = prefsState.fontChoice == fc,
                                onClick = { applyPrefs(prefsState.copy(fontChoice = fc)) },
                                label = { Text(fc.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    labelColor = prefsState.theme.chromeFgColor
                                )
                            )
                        }
                    }

                    // Theme + Layout + Keep-Screen-On row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReaderTheme.entries.forEach { t ->
                            val unlocked = t.isUnlockedAt(readerLevel, gamificationEnabled)
                            FilterChip(
                                selected = prefsState.theme == t,
                                onClick = {
                                    if (unlocked) {
                                        applyPrefs(prefsState.copy(theme = t))
                                    } else {
                                        statusToast = "${t.label} unlocks at Reader Level ${t.unlockLevel}"
                                    }
                                },
                                label = {
                                    Text(
                                        if (unlocked) t.label else "🔒 ${t.label} (Lv ${t.unlockLevel})"
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    labelColor = if (unlocked) {
                                        prefsState.theme.chromeFgColor
                                    } else {
                                        prefsState.theme.chromeFgColor.copy(alpha = 0.55f)
                                    }
                                )
                            )
                        }
                        ReadingLayoutMode.entries.forEach { mode ->
                            FilterChip(
                                selected = prefsState.layoutMode == mode,
                                onClick = { applyPrefs(prefsState.copy(layoutMode = mode)) },
                                label = { Text(mode.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    labelColor = prefsState.theme.chromeFgColor
                                )
                            )
                        }
                        FilterChip(
                            selected = prefsState.keepScreenOn,
                            onClick = { applyPrefs(prefsState.copy(keepScreenOn = !prefsState.keepScreenOn)) },
                            label = { Text("Keep Awake") },
                            colors = FilterChipDefaults.filterChipColors(
                                labelColor = prefsState.theme.chromeFgColor
                            )
                        )
                        FilterChip(
                            selected = prefsState.distractionFreeMode,
                            onClick = { applyPrefs(prefsState.copy(distractionFreeMode = !prefsState.distractionFreeMode)) },
                            label = { Text("Full Screen") },
                            colors = FilterChipDefaults.filterChipColors(
                                labelColor = prefsState.theme.chromeFgColor
                            )
                        )
                    }

                    // Brightness slider + System Auto reset
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (prefsState.customBrightness < 0f) {
                                "Bright: Auto"
                            } else {
                                "Bright: ${(prefsState.customBrightness * 100).toInt()}%"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = prefsState.theme.chromeFgColor
                        )
                        Slider(
                            value = if (prefsState.customBrightness < 0f) 0.5f else prefsState.customBrightness,
                            onValueChange = { v ->
                                applyPrefs(prefsState.copy(customBrightness = v.coerceIn(0.04f, 1.0f)))
                            },
                            modifier = Modifier.weight(1f)
                        )
                        if (prefsState.customBrightness >= 0f) {
                            OutlinedButton(
                                onClick = { applyPrefs(prefsState.copy(customBrightness = -1f)) },
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = prefsState.theme.chromeFgColor
                                )
                            ) {
                                Text("Auto")
                            }
                        }
                    }
                }
            }
        }

        // Floating toast pill when passive footer is hidden in distraction-free mode
        AnimatedVisibility(
            visible = prefsState.distractionFreeMode && statusToast != null,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = if (showChrome) 72.dp else 16.dp, start = 24.dp, end = 24.dp)
        ) {
            statusToast?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    tonalElevation = 6.dp,
                    shadowElevation = 4.dp,
                    color = prefsState.theme.chromeBgColor.copy(alpha = 0.96f),
                    contentColor = prefsState.theme.chromeFgColor
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Bookmarks & Highlights Bottom Sheet
        if (showAnnotationsSheet) {
            ModalBottomSheet(
                onDismissRequest = { showAnnotationsSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = prefsState.theme.chromeBgColor,
                contentColor = prefsState.theme.chromeFgColor
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Bookmarks & Highlights (${annotations.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = ComposeFontWeight.SemiBold,
                        color = prefsState.theme.chromeFgColor,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                    HorizontalDivider(color = prefsState.theme.chromeFgColor.copy(alpha = 0.15f))
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 32.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(annotations, key = { it.annotationId }) { ann ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showAnnotationsSheet = false
                                        showChrome = false
                                        val loc = runCatching { Locator.fromJSON(JSONObject(ann.locatorJson)) }.getOrNull()
                                        if (loc != null) {
                                            navigatorRef?.go(loc, animated = false)
                                        }
                                    }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    val annPage = remember(ann.locatorJson, ann.progression, pageIndex) {
                                        runCatching {
                                            Locator.fromJSON(JSONObject(ann.locatorJson))?.locations?.position
                                        }.getOrNull() ?: pageIndex.estimatePageFromProgression(ann.progression)
                                    }
                                    val annHeader = buildList {
                                        add(if (ann.kind == AnnotationEntity.KIND_HIGHLIGHT) "Highlight" else "Bookmark")
                                        annPage?.let { add("p. $it") }
                                        add("${"%.1f".format(ann.progression * 100)}%")
                                        ann.chapterTitle?.takeIf { it.isNotBlank() }?.let { add(it) }
                                    }.joinToString(" • ")
                                    Text(
                                        text = annHeader,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = ComposeFontWeight.SemiBold,
                                        color = prefsState.theme.chromeFgColor
                                    )
                                    if (!ann.selectedText.isNullOrBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = "“${ann.selectedText}”",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontStyle = ComposeFontStyle.Italic,
                                            color = prefsState.theme.chromeFgColor.copy(alpha = 0.82f),
                                            maxLines = 3,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            libraryDao.softDeleteAnnotation(ann.annotationId, System.currentTimeMillis())
                                            onRequestBackgroundSync()
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Delete",
                                        tint = prefsState.theme.chromeFgColor.copy(alpha = 0.7f)
                                    )
                                }
                            }
                            HorizontalDivider(color = prefsState.theme.chromeFgColor.copy(alpha = 0.08f))
                        }
                    }
                }
            }
        }

        // Chapters (TOC) Bottom Sheet
        if (showTocSheet && tocEntries.isNotEmpty()) {
            ModalBottomSheet(
                onDismissRequest = { showTocSheet = false },
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = prefsState.theme.chromeBgColor,
                contentColor = prefsState.theme.chromeFgColor
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = "Chapters (${tocEntries.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = ComposeFontWeight.SemiBold,
                        color = prefsState.theme.chromeFgColor,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                    )
                    HorizontalDivider(color = prefsState.theme.chromeFgColor.copy(alpha = 0.15f))
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 32.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(tocEntries) { entry ->
                            val isCurrent = activeHrefClean != null && (
                                activeHrefClean == entry.cleanHref ||
                                    activeHrefClean.endsWith(entry.cleanHref)
                                )
                            val chapterStartPage = remember(entry.cleanHref, pageIndex) {
                                pageIndex.startPageForHref(entry.cleanHref)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showTocSheet = false
                                        showChrome = false
                                        navigatorRef?.go(entry.link, animated = false)
                                    }
                                    .padding(
                                        start = (20 + entry.depth * 16).dp,
                                        end = 20.dp,
                                        top = 14.dp,
                                        bottom = 14.dp
                                    ),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = entry.title,
                                    style = if (isCurrent) {
                                        MaterialTheme.typography.bodyMedium.copy(fontWeight = ComposeFontWeight.Bold)
                                    } else {
                                        MaterialTheme.typography.bodyMedium
                                    },
                                    color = if (isCurrent) {
                                        prefsState.theme.chromeFgColor
                                    } else {
                                        prefsState.theme.chromeFgColor.copy(alpha = 0.85f)
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (chapterStartPage != null) {
                                    Text(
                                        text = "p. $chapterStartPage",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = prefsState.theme.chromeFgColor.copy(alpha = if (isCurrent) 0.85f else 0.55f),
                                        modifier = Modifier.padding(start = 12.dp)
                                    )
                                }
                            }
                            HorizontalDivider(color = prefsState.theme.chromeFgColor.copy(alpha = 0.08f))
                        }
                    }
                }
            }
        }

        if (showRhythmSheet) {
            ReadingRhythmSheet(
                bookTitle = book.title,
                forecast = bookForecast,
                prefsState = pacePlannerPrefs,
                activeAnchorMinutes = activeAnchorMinutes,
                onStartMindfulAnchor = { mins ->
                    activeAnchorMinutes = mins
                    completedAnchorMessage = null
                    statusToast = "Quiet ${mins}m session anchor started"
                },
                onCancelMindfulAnchor = {
                    activeAnchorMinutes = null
                    statusToast = "Session anchor ended"
                },
                onSetTargetDate = onSetTargetDate,
                onSetDisplayStyle = onSetPaceDisplayStyle,
                onSetUseDevicePace = onSetUseDevicePace,
                onDismiss = { showRhythmSheet = false }
            )
        }

        if (showEndOfBookRateSheet) {
            val shouldExitAfter = exitAfterRateSheet
            QuickRateSheet(
                book = book,
                headline = "Finished this book?",
                primaryActionLabel = "Finish & Save",
                skipActionLabel = if (shouldExitAfter) "Not Yet — Leave" else "Not Yet",
                onDismiss = {
                    showEndOfBookRateSheet = false
                    exitAfterRateSheet = false
                    if (shouldExitAfter) {
                        flushBookmarkAndEndSession(triggerRemoteSync = true)
                        onBack()
                    }
                },
                onSkip = {
                    showEndOfBookRateSheet = false
                    exitAfterRateSheet = false
                    if (shouldExitAfter) {
                        flushBookmarkAndEndSession(triggerRemoteSync = true)
                        onBack()
                    }
                },
                onSave = { selectedRating, selectedTags ->
                    showEndOfBookRateSheet = false
                    exitAfterRateSheet = false
                    val normalizedRating = BookRatingTags.normalizeRating(selectedRating)
                    appScope.launch {
                        val nowMs = System.currentTimeMillis()
                        val yearNow = java.time.Instant.ofEpochMilli(nowMs)
                            .atZone(java.time.ZoneId.systemDefault())
                            .year
                        libraryDao.updateBookRatingAndFinish(
                            bookHash = book.bookHash,
                            isFinished = true,
                            finishedAtEpochMs = book.finishedAtEpochMs ?: nowMs,
                            finishedYear = book.finishedYear ?: yearNow,
                            rating = normalizedRating,
                            ratedAtEpochMs = if (normalizedRating != null) nowMs else null,
                            ratingTagsJson = BookRatingTags.encodeTags(selectedTags),
                            updatedAtEpochMs = nowMs
                        )
                        if (shouldExitAfter) {
                            val loc = currentLocator
                            if (loc != null) {
                                positionRepo.savePosition(book.bookHash, loc, markDirtyForSync = true)
                            }
                            paceTracker.finishAndPersistSession()
                        } else {
                            scope.launch {
                                statusToast = if (normalizedRating != null) {
                                    "Marked finished • Rated $normalizedRating★"
                                } else {
                                    "Marked finished ($yearNow)"
                                }
                            }
                        }
                        onRequestBackgroundSync()
                    }
                    if (shouldExitAfter) {
                        onBack()
                    }
                }
            )
        }
    }
}
