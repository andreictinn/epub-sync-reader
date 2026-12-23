package com.andrei.epubsync.ui.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily as ComposeFontFamily
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import androidx.compose.ui.text.font.FontWeight as ComposeFontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.andrei.epubsync.data.db.AnnotationEntity
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.BookRatingTags
import com.andrei.epubsync.data.scanner.LibraryScanner
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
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
import com.andrei.epubsync.ui.library.QuickRateSheet
import com.andrei.epubsync.ui.library.launchAllFilesAccessSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.publication.services.positionsByReadingOrder
import org.readium.r2.shared.publication.services.protectionError
import org.readium.r2.shared.util.AbsoluteUrl
import org.readium.r2.shared.util.Url
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.data.ReadError
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File
import java.io.FileNotFoundException
import java.time.LocalDate
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs

private data class ReaderLoadError(
    val title: String,
    val message: String,
    val technicalDetail: String? = null,
    val suggestGrantAllFilesAccess: Boolean = false,
    val suggestRescanLibrary: Boolean = false,
    val canResetStartPosition: Boolean = false
)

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
                addSource("fonts/Literata-Regular.ttf", preload = false)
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
                addSource("fonts/AtkinsonHyperlegible-Regular.ttf", preload = false)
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalReadiumApi::class, ExperimentalLayoutApi::class)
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
    scanner: LibraryScanner? = null,
    sharedHttpClient: DefaultHttpClient? = null,
    sharedAssetRetriever: AssetRetriever? = null,
    onRescanLibrary: () -> Unit = {},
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
    val systemDarkTheme = isSystemInDarkTheme()
    val latestSystemDarkTheme by rememberUpdatedState(systemDarkTheme)

    val prefsStore = remember { ReaderPrefsStore(context) }
    var prefsState by remember { mutableStateOf(prefsStore.load()) }
    val latestLayoutMode by rememberUpdatedState(prefsState.layoutMode)
    var showChrome by remember(book.bookHash) { mutableStateOf(false) }
    var showTocSheet by remember(book.bookHash) { mutableStateOf(false) }
    var showAnnotationsSheet by remember(book.bookHash) { mutableStateOf(false) }
    var showRhythmSheet by remember(book.bookHash) { mutableStateOf(false) }
    var activeAnchorMinutes by remember(book.bookHash) { mutableStateOf<Int?>(null) }
    var completedAnchorMessage by remember(book.bookHash) { mutableStateOf<String?>(null) }
    var showEndOfBookRateSheet by remember(book.bookHash) { mutableStateOf(false) }
    var exitAfterRateSheet by remember(book.bookHash) { mutableStateOf(false) }
    var statusToast by remember(book.bookHash) { mutableStateOf<String?>(null) }

    var openAttempt by remember(book.bookHash) { mutableIntStateOf(0) }
    var ignoreSavedLocatorOnOpen by remember(book.bookHash) { mutableStateOf(false) }
    var loadingStage by remember(book.bookHash) { mutableStateOf("Checking local EPUB file…") }
    var publication by remember(book.bookHash) { mutableStateOf<Publication?>(null) }
    var tocEntries by remember(book.bookHash) { mutableStateOf<List<FlatTocEntry>>(emptyList()) }
    var pageIndex by remember(book.bookHash) { mutableStateOf(BookPageIndex.EMPTY) }
    var bookSessions by remember(book.bookHash) { mutableStateOf<List<ReadingSessionEntity>>(emptyList()) }
    var bookTotalWords by remember(book.bookHash, book.estimatedTotalWords) { mutableStateOf(book.estimatedTotalWords) }
    var initialLocator by remember(book.bookHash) { mutableStateOf<Locator?>(null) }
    var currentLocator by remember(book.bookHash) { mutableStateOf<Locator?>(null) }
    var progression by remember(book.bookHash) { mutableDoubleStateOf(0.0) }
    var isScrubbingSlider by remember(book.bookHash) { mutableStateOf(false) }
    var readerError by remember(book.bookHash) { mutableStateOf<ReaderLoadError?>(null) }
    var navigatorRef by remember(book.bookHash) { mutableStateOf<EpubNavigatorFragment?>(null) }
    var openStartEpochMs by remember(book.bookHash) { mutableStateOf(0L) }
    var hasRenderedFirstLocation by remember(book.bookHash) { mutableStateOf(false) }
    var showSlowRenderHint by remember(book.bookHash) { mutableStateOf(false) }
    var pendingFragmentAttach by remember(book.bookHash) { mutableStateOf(false) }
    val wiredFragments = remember(book.bookHash) {
        Collections.newSetFromMap(WeakHashMap<EpubNavigatorFragment, Boolean>())
    }

    val annotations by libraryDao.observeActiveAnnotationsForBook(book.bookHash)
        .collectAsStateWithLifecycle(initialValue = emptyList())

    val containerId = remember(book.bookHash, openAttempt) { View.generateViewId() }
    val fragmentTag = remember(book.bookHash, openAttempt) { "epub_nav_${book.bookHash.take(12)}_$openAttempt" }

    val shouldHideSystemBars = prefsState.distractionFreeMode &&
        !showChrome &&
        !showTocSheet &&
        !showAnnotationsSheet &&
        !showRhythmSheet &&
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

    fun attachScrollSwipeLockRecursive(view: View?, lockHorizontalSwipe: Boolean) {
        if (view == null) return
        if (view is android.webkit.WebView) {
            view.setOnTouchListener { v, _ ->
                if (lockHorizontalSwipe) {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                }
                false
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                attachScrollSwipeLockRecursive(view.getChildAt(i), lockHorizontalSwipe)
            }
        }
    }

    fun applyScrollSwipeLock(fragment: EpubNavigatorFragment?, mode: ReadingLayoutMode) {
        val lock = (mode == ReadingLayoutMode.SCROLL)
        attachScrollSwipeLockRecursive(fragment?.view, lock)
    }

    // Lock horizontal chapter-swiping in Scroll mode so diagonal vertical scrolls never jump chapters
    LaunchedEffect(navigatorRef, prefsState.layoutMode, hasRenderedFirstLocation, currentLocator?.href) {
        val nav = navigatorRef ?: return@LaunchedEffect
        applyScrollSwipeLock(nav, prefsState.layoutMode)
        delay(200L)
        applyScrollSwipeLock(nav, prefsState.layoutMode)
    }

    fun applyPrefs(next: ReaderPrefsState) {
        val fontChanged = next.fontChoice != prefsState.fontChoice
        prefsState = next
        prefsStore.save(next)
        navigatorRef?.submitPreferences(buildEpubPreferences(next))
        applyScrollSwipeLock(navigatorRef, next.layoutMode)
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

    fun attachOrRecoverNavigatorFragment(activePub: Publication) {
        val act = activity ?: run {
            readerError = ReaderLoadError(
                title = "Unable to Initialize Reader Host",
                message = "The reader screen could not attach to the Android Fragment host activity."
            )
            return
        }
        val fm = act.supportFragmentManager
        if (fm.isDestroyed) return
        if (fm.isStateSaved) {
            pendingFragmentAttach = true
            DiagnosticsLogger.log("WARN", "ReaderScreen", "FragmentManager state saved during attach; deferring to ON_RESUME")
            return
        }
        pendingFragmentAttach = false

        try {
            val spineHrefs = activePub.readingOrder
                .mapNotNull { BookPageIndex.normalizeHref(it.href.toString()) }
                .toSet()

            val navigatorListener = object : EpubNavigatorFragment.Listener {
                override fun onExternalLinkActivated(url: AbsoluteUrl) {
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url.toString()))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(intent)
                    }
                }

                override fun onResourceLoadFailed(url: Url, error: ReadError) {
                    val failedHref = BookPageIndex.normalizeHref(url.toString()) ?: url.toString()
                    DiagnosticsLogger.log(
                        "ERROR",
                        "ReaderScreen",
                        "Resource load failed in '${book.title}' ($failedHref): ${error.message}"
                    )
                    val isSpineChapter = spineHrefs.any { spine ->
                        failedHref == spine || failedHref.endsWith(spine) || spine.endsWith(failedHref)
                    }
                    if (isSpineChapter || !hasRenderedFirstLocation) {
                        scope.launch {
                            readerError = ReaderLoadError(
                                title = "Failed to Render Book Chapter",
                                message = "Vellum opened the EPUB archive, but failed to load chapter content ($failedHref). The chapter file may be encrypted, corrupted, or no longer readable.",
                                technicalDetail = "${error.javaClass.simpleName}: ${error.message}",
                                suggestRescanLibrary = true,
                                canResetStartPosition = initialLocator != null
                            )
                        }
                    }
                }
            }

            val existing = fm.findFragmentByTag(fragmentTag) as? EpubNavigatorFragment
            val fragment = if (existing != null) {
                existing
            } else {
                val navFactory = EpubNavigatorFactory(activePub)
                fm.fragmentFactory = navFactory.createFragmentFactory(
                    initialLocator = initialLocator,
                    initialPreferences = buildEpubPreferences(prefsState),
                    listener = navigatorListener,
                    configuration = buildCustomFontNavigatorConfig()
                )
                (fm.fragmentFactory.instantiate(
                    act.classLoader,
                    EpubNavigatorFragment::class.java.name
                ) as EpubNavigatorFragment).also { created ->
                    fm.beginTransaction()
                        .replace(containerId, created, fragmentTag)
                        .commitNowAllowingStateLoss()
                }
            }

            navigatorRef = fragment

            if (wiredFragments.add(fragment)) {
                val directionalNav = DirectionalNavigationAdapter(navigator = fragment)
                fragment.addInputListener(object : InputListener {
                    override fun onTap(event: TapEvent): Boolean {
                        if (latestLayoutMode == ReadingLayoutMode.PAGINATED && directionalNav.onTap(event)) {
                            return true
                        }
                        statusToast = null
                        showChrome = !showChrome
                        return true
                    }
                })
                applyScrollSwipeLock(fragment, prefsState.layoutMode)

                fragment.lifecycleScope.launch {
                    fragment.currentLocator.collect { loc ->
                        if (!hasRenderedFirstLocation && openStartEpochMs > 0L) {
                            val firstLocMs = System.currentTimeMillis() - openStartEpochMs
                            DiagnosticsLogger.log(
                                "INFO",
                                "ReaderScreen",
                                "First locator emitted for '${book.title}' in ${firstLocMs}ms (${loc.href})"
                            )
                        }
                        hasRenderedFirstLocation = true
                        showSlowRenderHint = false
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
        } catch (t: Throwable) {
            DiagnosticsLogger.log(
                "ERROR",
                "ReaderScreen",
                "Navigator initialization failed for '${book.title}': ${t.javaClass.simpleName}: ${t.message}"
            )
            readerError = ReaderLoadError(
                title = "Reader Engine Failed to Start",
                message = "Android's WebView / Readium navigator encountered an error while rendering this EPUB. Ensure Android System WebView is enabled and up to date.",
                technicalDetail = "${t.javaClass.simpleName}: ${t.message ?: "No detail"}",
                canResetStartPosition = initialLocator != null
            )
        }
    }

    // Watchdog: if publication opened cleanly but WebView hasn't emitted a rendered page within 8s, surface recovery actions
    LaunchedEffect(publication, readerError, hasRenderedFirstLocation, openAttempt) {
        showSlowRenderHint = false
        if (publication != null && readerError == null && !hasRenderedFirstLocation) {
            delay(8_000L)
            if (publication != null && readerError == null && !hasRenderedFirstLocation) {
                DiagnosticsLogger.log(
                    "WARN",
                    "ReaderScreen",
                    "Slow chapter render (>8s) for '${book.title}' (pendingAttach=$pendingFragmentAttach, savedLoc=${initialLocator?.href})"
                )
                showSlowRenderHint = true
            }
        }
    }

    // Index full-book page positions asynchronously (with disk cache) so the chapter renders immediately
    LaunchedEffect(publication, book.bookHash, book.fileSizeBytes) {
        val activePub = publication ?: return@LaunchedEffect
        val posStart = System.currentTimeMillis()
        val cached = withContext(Dispatchers.IO) {
            BookPageIndex.loadCached(context, book.bookHash, book.fileSizeBytes)
        }
        val builtPageIndex = if (cached != null) {
            DiagnosticsLogger.log(
                "INFO",
                "ReaderScreen",
                "Loaded cached page index (${cached.totalPages} pages) for '${book.title}' in ${System.currentTimeMillis() - posStart}ms"
            )
            cached
        } else {
            val computed = withContext(Dispatchers.IO) {
                val idx = runCatching {
                    BookPageIndex.fromPositionsByReadingOrder(activePub.positionsByReadingOrder())
                }.getOrDefault(BookPageIndex.EMPTY)
                BookPageIndex.saveCached(context, book.bookHash, book.fileSizeBytes, idx)
                idx
            }
            val posElapsed = System.currentTimeMillis() - posStart
            DiagnosticsLogger.log(
                "INFO",
                "ReaderScreen",
                "Indexed ${computed.totalPages} pages for '${book.title}' in ${posElapsed}ms (async)"
            )
            computed
        }
        pageIndex = builtPageIndex

        if (bookTotalWords == null && builtPageIndex.totalPages > 0) {
            val resolvedWords = (builtPageIndex.totalPages * 180).coerceAtLeast(500)
            bookTotalWords = resolvedWords
            withContext(Dispatchers.IO) {
                libraryDao.updateEstimatedTotalWords(
                    bookHash = book.bookHash,
                    estimatedTotalWords = resolvedWords
                )
            }
        }
    }

    LaunchedEffect(book.bookHash, book.localUri, openAttempt) {
        openStartEpochMs = System.currentTimeMillis()
        readerError = null
        hasRenderedFirstLocation = false
        showSlowRenderHint = false
        navigatorRef = null
        pageIndex = BookPageIndex.EMPTY
        publication?.let { prev ->
            publication = null
            runCatching { prev.close() }
        }

        loadingStage = "Checking local EPUB file…"
        var resolvedUriStr = book.localUri
        if (resolvedUriStr.isNullOrBlank()) {
            loadingStage = "Searching /Books for matching EPUB…"
            resolvedUriStr = scanner?.tryRelinkBookFile(book)
        }

        if (resolvedUriStr.isNullOrBlank()) {
            val missingAllFiles = !LibraryScanner.hasAllFilesAccess()
            val msg = if (missingAllFiles) {
                "This book is in your library, but Vellum does not have All Files Access yet to link its .epub file from your device storage."
            } else {
                "This book's metadata is synced from your cloud library, but no matching .epub file (SHA-256 ${book.bookHash.take(10)}…) was found in /Books on this device."
            }
            DiagnosticsLogger.log("WARN", "ReaderScreen", "Missing localUri for '${book.title}' (allFiles=${!missingAllFiles})")
            readerError = ReaderLoadError(
                title = if (missingAllFiles) "Storage Access Needed" else "EPUB File Not Found on Device",
                message = msg,
                technicalDetail = "Book hash: ${book.bookHash.take(16)}…",
                suggestGrantAllFilesAccess = missingAllFiles,
                suggestRescanLibrary = true
            )
            return@LaunchedEffect
        }

        var uncommittedPub: Publication? = null
        try {
            val preflightError = withContext(Dispatchers.IO) {
                var activeUri = Uri.parse(resolvedUriStr)
                when (activeUri.scheme) {
                    "file" -> {
                        val path = activeUri.path
                        val file = if (!path.isNullOrBlank()) File(path) else null
                        if (file == null || !file.exists()) {
                            val relinked = scanner?.tryRelinkBookFile(book)
                            if (relinked != null) {
                                resolvedUriStr = relinked
                                activeUri = Uri.parse(relinked)
                                null
                            } else {
                                libraryDao.clearLocalFile(book.bookHash)
                                libraryDao.deleteCachedFingerprintsByHashes(listOf(book.bookHash))
                                ReaderLoadError(
                                    title = "EPUB File Was Moved or Removed",
                                    message = "The EPUB file is no longer at its last recorded path. If you moved or renamed your books, tap 'Rescan Device & Retry'.",
                                    technicalDetail = "Missing path: ${path ?: resolvedUriStr}",
                                    suggestGrantAllFilesAccess = !LibraryScanner.hasAllFilesAccess(),
                                    suggestRescanLibrary = true
                                )
                            }
                        } else if (file.length() <= 0L) {
                            ReaderLoadError(
                                title = "Empty EPUB File (0 Bytes)",
                                message = "This .epub file is 0 bytes on disk (likely truncated during copy). Re-copy the original EPUB file to /Books.",
                                technicalDetail = "Path: ${file.absolutePath}"
                            )
                        } else if (!file.canRead()) {
                            val missingPerm = !LibraryScanner.hasAllFilesAccess()
                            ReaderLoadError(
                                title = if (missingPerm) "Storage Permission Required" else "Cannot Read EPUB File",
                                message = if (missingPerm) {
                                    "Android blocked direct file read access. Enable 'All Files Access' for Vellum so it can open books in /Books."
                                } else {
                                    "The EPUB file exists on disk, but Android denied read access (check if removable SD storage is mounted)."
                                },
                                technicalDetail = "Path: ${file.absolutePath}",
                                suggestGrantAllFilesAccess = missingPerm,
                                suggestRescanLibrary = true
                            )
                        } else {
                            null
                        }
                    }

                    "content" -> {
                        try {
                            val afd = context.contentResolver.openAssetFileDescriptor(activeUri, "r")
                            if (afd == null) {
                                ReaderLoadError(
                                    title = "Unable to Open Folder Document",
                                    message = "Android's storage provider returned an empty stream for this EPUB. Re-select your Books folder in Library.",
                                    technicalDetail = "URI: $resolvedUriStr",
                                    suggestRescanLibrary = true
                                )
                            } else {
                                afd.close()
                                null
                            }
                        } catch (se: SecurityException) {
                            ReaderLoadError(
                                title = "Folder Permission Expired",
                                message = "Android revoked folder read permission for this EPUB. Return to Library and re-pick your Books folder (or enable Whole-Device Auto-Scan).",
                                technicalDetail = "SecurityException: ${se.message}",
                                suggestGrantAllFilesAccess = !LibraryScanner.hasAllFilesAccess()
                            )
                        } catch (fnf: FileNotFoundException) {
                            libraryDao.clearLocalFile(book.bookHash)
                            libraryDao.deleteCachedFingerprintsByHashes(listOf(book.bookHash))
                            ReaderLoadError(
                                title = "EPUB File Missing from Folder",
                                message = "This EPUB document no longer exists in the selected folder.",
                                technicalDetail = "URI: $resolvedUriStr",
                                suggestRescanLibrary = true
                            )
                        }
                    }

                    else -> null
                }
            }

            if (preflightError != null) {
                DiagnosticsLogger.log("ERROR", "ReaderScreen", "${preflightError.title} for '${book.title}': ${preflightError.technicalDetail}")
                readerError = preflightError
                return@LaunchedEffect
            }

            loadingStage = "Opening EPUB archive…"
            val uri = Uri.parse(resolvedUriStr)
            val url = uri.toAbsoluteUrl()
            if (url == null) {
                readerError = ReaderLoadError(
                    title = "Invalid Book URI",
                    message = "The stored file address for this EPUB could not be parsed.",
                    technicalDetail = "URI: $resolvedUriStr",
                    suggestRescanLibrary = true
                )
                return@LaunchedEffect
            }

            val openStartMs = System.currentTimeMillis()
            val openOutcome = withContext(Dispatchers.IO) {
                val httpClient = sharedHttpClient ?: DefaultHttpClient()
                val assetRetriever = sharedAssetRetriever ?: AssetRetriever(context.contentResolver, httpClient)
                val asset = assetRetriever.retrieve(url).getOrElse { err ->
                    return@withContext Pair<Publication?, ReaderLoadError?>(
                        null,
                        ReaderLoadError(
                            title = "Failed to Open EPUB File",
                            message = "Vellum could not read the EPUB file container. Verify the file is a valid .epub archive and storage permissions are enabled.",
                            technicalDetail = "${err.javaClass.simpleName}: ${err.message} ($resolvedUriStr)",
                            suggestGrantAllFilesAccess = !LibraryScanner.hasAllFilesAccess(),
                            suggestRescanLibrary = true
                        )
                    )
                }

                val parser = DefaultPublicationParser(
                    context = context,
                    httpClient = httpClient,
                    assetRetriever = assetRetriever,
                    pdfFactory = null
                )
                val opener = PublicationOpener(publicationParser = parser)
                val pub = opener.open(asset, allowUserInteraction = true).getOrElse { err ->
                    runCatching { asset.close() }
                    return@withContext Pair<Publication?, ReaderLoadError?>(
                        null,
                        ReaderLoadError(
                            title = "Failed to Parse EPUB Format",
                            message = "This file could not be parsed as a valid EPUB book. The ZIP archive or OPF package metadata may be corrupted.",
                            technicalDetail = "${err.javaClass.simpleName}: ${err.message}",
                            suggestRescanLibrary = true
                        )
                    )
                }

                if (pub.isRestricted) {
                    val protMsg = pub.protectionError?.message ?: "Encrypted / DRM-restricted content"
                    runCatching { pub.close() }
                    return@withContext Pair<Publication?, ReaderLoadError?>(
                        null,
                        ReaderLoadError(
                            title = "DRM-Protected EPUB",
                            message = "This EPUB is locked with Digital Rights Management (DRM) and cannot be opened. Only DRM-free EPUB files can be rendered.",
                            technicalDetail = protMsg
                        )
                    )
                }

                if (pub.readingOrder.isEmpty()) {
                    runCatching { pub.close() }
                    return@withContext Pair<Publication?, ReaderLoadError?>(
                        null,
                        ReaderLoadError(
                            title = "No Readable Chapters in EPUB",
                            message = "The EPUB archive opened, but its spine contains 0 readable chapters.",
                            technicalDetail = "URI: $resolvedUriStr"
                        )
                    )
                }

                // Probe the first chapter stream upfront to catch encrypted/corrupt ZIP entries before WebView mounts
                val firstLink = pub.readingOrder.first()
                val firstResource = pub.get(firstLink)
                val probeErr: ReadError? = if (firstResource != null) {
                    try {
                        var failure: ReadError? = null
                        firstResource.read(range = 0L until 64L).getOrElse { readErr ->
                            failure = readErr
                            ByteArray(0)
                        }
                        failure
                    } finally {
                        runCatching { firstResource.close() }
                    }
                } else {
                    null
                }
                if (probeErr != null) {
                    runCatching { pub.close() }
                    return@withContext Pair<Publication?, ReaderLoadError?>(
                        null,
                        ReaderLoadError(
                            title = "Unreadable or Encrypted Chapter Data",
                            message = "The EPUB metadata opened, but chapter '${firstLink.href}' could not be decoded. The file may use unsupported DRM encryption or have a damaged ZIP entry.",
                            technicalDetail = "${probeErr.javaClass.simpleName}: ${probeErr.message}"
                        )
                    )
                }

                Pair<Publication?, ReaderLoadError?>(pub, null)
            }

            val openErr = openOutcome.second
            if (openErr != null) {
                DiagnosticsLogger.log("ERROR", "ReaderScreen", "${openErr.title} for '${book.title}': ${openErr.technicalDetail}")
                readerError = openErr
                return@LaunchedEffect
            }

            val pub = openOutcome.first!!
            uncommittedPub = pub
            val openElapsedMs = System.currentTimeMillis() - openStartMs

            loadingStage = "Restoring reading position…"
            val restoreStartMs = System.currentTimeMillis()
            val (validatedLocator, loadedSessions) = withContext(Dispatchers.IO) {
                val rawSaved = if (ignoreSavedLocatorOnOpen) {
                    null
                } else {
                    positionRepo.loadSavedLocator(book.bookHash)
                }

                val resolvedSaved = if (rawSaved != null) {
                    val savedClean = BookPageIndex.normalizeHref(rawSaved.href.toString())
                    val matchesSpine = savedClean != null && pub.readingOrder.any { link ->
                        val linkClean = BookPageIndex.normalizeHref(link.href.toString())
                        linkClean != null && (
                            linkClean == savedClean ||
                                linkClean.endsWith(savedClean) ||
                                savedClean.endsWith(linkClean)
                            )
                    }
                    if (matchesSpine) {
                        rawSaved
                    } else {
                        val fallbackProg = (rawSaved.locations.totalProgression ?: rawSaved.locations.progression ?: 0.0)
                            .coerceIn(0.0, 1.0)
                        DiagnosticsLogger.log(
                            "WARN",
                            "ReaderScreen",
                            "Saved locator '${rawSaved.href}' not in spine for '${book.title}'; falling back to progression ${"%.2f".format(fallbackProg)}"
                        )
                        if (fallbackProg > 0.0) pub.locateProgression(fallbackProg) else null
                    }
                } else {
                    null
                }

                val sessions = libraryDao.getSessionsForBook(book.bookHash)
                Pair(resolvedSaved, sessions)
            }
            val restoreElapsedMs = System.currentTimeMillis() - restoreStartMs

            val startProg = validatedLocator?.locations?.totalProgression
                ?: validatedLocator?.locations?.progression
                ?: 0.0
            initialLocator = validatedLocator
            currentLocator = validatedLocator
            progression = startProg
            tocEntries = flattenToc(pub.tableOfContents)
            bookSessions = loadedSessions
            loadingStage = "Rendering chapter…"
            publication = pub
            uncommittedPub = null
            paceTracker.startSession(
                bookHash = book.bookHash,
                currentProgression = startProg,
                fontLabel = prefsState.fontChoice.label,
                bookEstimatedTotalWords = bookTotalWords
            )
            DiagnosticsLogger.log(
                "INFO",
                "ReaderScreen",
                "Opened '${book.title}' (${book.bookHash.take(8)}) openMs=${openElapsedMs} restoreMs=${restoreElapsedMs} words=${bookTotalWords ?: -1}"
            )
        } catch (ce: CancellationException) {
            uncommittedPub?.let { runCatching { it.close() } }
            throw ce
        } catch (e: Throwable) {
            uncommittedPub?.let { runCatching { it.close() } }
            readerError = ReaderLoadError(
                title = "Unexpected Reader Error",
                message = "An unexpected error occurred while opening '${book.title}'.",
                technicalDetail = "${e.javaClass.simpleName}: ${e.message ?: "Unknown error"}",
                suggestRescanLibrary = true
            )
            DiagnosticsLogger.log("ERROR", "ReaderScreen", "Exception opening '${book.title}': ${e.javaClass.simpleName}: ${e.message}")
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
                    val activePub = publication
                    if (pendingFragmentAttach && activePub != null && readerError == null) {
                        attachOrRecoverNavigatorFragment(activePub)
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
            // Restore window flags, brightness, and system bars matching app light/dark theme on exit
            activity?.window?.let { win ->
                win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                val lp = win.attributes
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                win.attributes = lp
                val controller = WindowCompat.getInsetsController(win, view)
                controller.show(WindowInsetsCompat.Type.systemBars())
                controller.isAppearanceLightStatusBars = !latestSystemDarkTheme
                controller.isAppearanceLightNavigationBars = !latestSystemDarkTheme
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
            showRhythmSheet -> showRhythmSheet = false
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
            readerError != null -> {
                val err = readerError!!
                var copiedLogs by remember(err) { mutableStateOf(false) }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .verticalScroll(rememberScrollState())
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = prefsState.theme.chromeBgColor
                        ),
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(28.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = err.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = ComposeFontWeight.Bold,
                                        color = prefsState.theme.chromeFgColor
                                    )
                                    Text(
                                        text = book.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = prefsState.theme.chromeFgColor.copy(alpha = 0.72f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Text(
                                text = err.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = prefsState.theme.chromeFgColor
                            )

                            err.technicalDetail?.takeIf { it.isNotBlank() }?.let { detail ->
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = prefsState.theme.surfaceColor.copy(alpha = 0.7f),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = ComposeFontFamily.Monospace,
                                        color = prefsState.theme.contentColor.copy(alpha = 0.85f),
                                        modifier = Modifier.padding(10.dp)
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (err.suggestGrantAllFilesAccess && !LibraryScanner.hasAllFilesAccess()) {
                                    Button(
                                        onClick = { launchAllFilesAccessSettings(context) }
                                    ) {
                                        Text("Enable All Files Access")
                                    }
                                }
                                if (err.canResetStartPosition) {
                                    Button(
                                        onClick = {
                                            ignoreSavedLocatorOnOpen = true
                                            openAttempt++
                                        }
                                    ) {
                                        Text("Open from Chapter 1")
                                    }
                                }
                                if (err.suggestRescanLibrary) {
                                    Button(
                                        onClick = {
                                            scope.launch {
                                                onRescanLibrary()
                                                openAttempt++
                                            }
                                        }
                                    ) {
                                        Text("Rescan Device & Retry")
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = { openAttempt++ },
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = prefsState.theme.chromeFgColor
                                        )
                                    ) {
                                        Text("Retry")
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(
                                            ClipData.newPlainText("vellum_reader_error", DiagnosticsLogger.exportText())
                                        )
                                        copiedLogs = true
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = prefsState.theme.chromeFgColor
                                    )
                                ) {
                                    Text(if (copiedLogs) "Copied Logs" else "Copy Diagnostics")
                                }
                                OutlinedButton(
                                    onClick = onBack,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = prefsState.theme.chromeFgColor
                                    )
                                ) {
                                    Text("Back to Library")
                                }
                            }
                        }
                    }
                }
            }

            publication == null || activity == null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        color = prefsState.theme.contentColor
                    )
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = ComposeFontWeight.SemiBold,
                        color = prefsState.theme.contentColor,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (activity == null) "Waiting for reader host activity…" else loadingStage,
                        style = MaterialTheme.typography.bodySmall,
                        color = prefsState.theme.contentColor.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(16.dp))
                    TextButton(onClick = onBack) {
                        Text("Cancel", color = prefsState.theme.contentColor.copy(alpha = 0.8f))
                    }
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
                androidx.compose.runtime.key(book.bookHash, openAttempt) {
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
                                    attachOrRecoverNavigatorFragment(activePub)
                                }
                            }
                        }
                    )
                }

                // Slow-render watchdog recovery card if WebView takes >8s without emitting a rendered page
                AnimatedVisibility(
                    visible = showSlowRenderHint && !hasRenderedFirstLocation && readerError == null,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                ) {
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = prefsState.theme.chromeBgColor.copy(alpha = 0.98f)
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "Chapter is taking longer than expected to render",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = ComposeFontWeight.SemiBold,
                                color = prefsState.theme.chromeFgColor
                            )
                            Text(
                                text = "If a synced reading position didn't match this EPUB's layout, try opening from Chapter 1 or retrying.",
                                style = MaterialTheme.typography.bodySmall,
                                color = prefsState.theme.chromeFgColor.copy(alpha = 0.8f)
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (initialLocator != null && !ignoreSavedLocatorOnOpen) {
                                    Button(
                                        onClick = {
                                            ignoreSavedLocatorOnOpen = true
                                            openAttempt++
                                        }
                                    ) {
                                        Text("Open from Chapter 1")
                                    }
                                }
                                if (prefsState.layoutMode == ReadingLayoutMode.SCROLL) {
                                    OutlinedButton(
                                        onClick = {
                                            applyPrefs(prefsState.copy(layoutMode = ReadingLayoutMode.PAGINATED))
                                            openAttempt++
                                        },
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            contentColor = prefsState.theme.chromeFgColor
                                        )
                                    ) {
                                        Text("Switch to Paged")
                                    }
                                }
                                OutlinedButton(
                                    onClick = { openAttempt++ },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = prefsState.theme.chromeFgColor
                                    )
                                ) {
                                    Text("Retry")
                                }
                                OutlinedButton(
                                    onClick = onBack,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = prefsState.theme.chromeFgColor
                                    )
                                ) {
                                    Text("Back to Library")
                                }
                            }
                        }
                    }
                }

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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    navigatorRef?.goBackward(animated = false)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = prefsState.theme.chromeFgColor
                            )
                        ) {
                            Text("Prev", style = MaterialTheme.typography.labelMedium)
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
                            },
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    navigatorRef?.goForward(animated = false)
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = prefsState.theme.chromeFgColor
                            )
                        ) {
                            Text("Next", style = MaterialTheme.typography.labelMedium)
                        }
                    }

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
