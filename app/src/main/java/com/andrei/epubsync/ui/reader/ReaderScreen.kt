package com.andrei.epubsync.ui.reader

import android.net.Uri
import android.view.View
import android.view.ViewGroup
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.doOnAttach
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.andrei.epubsync.analytics.ReadingPaceTracker
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import com.andrei.epubsync.reader.ReaderPositionRepository
import com.andrei.epubsync.reader.ReaderPrefsState
import com.andrei.epubsync.reader.ReaderPrefsStore
import com.andrei.epubsync.reader.ReaderTheme
import com.andrei.epubsync.reader.ReadingLayoutMode
import kotlinx.coroutines.launch
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.navigator.preferences.Theme as ReadiumTheme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.Publication
import org.readium.r2.shared.publication.services.locateProgression
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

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

private fun formatMinutesRemaining(mins: Int): String =
    if (mins >= 60) {
        val h = mins / 60
        val m = mins % 60
        if (m == 0) "~${h}h left" else "~${h}h ${m}m left"
    } else {
        "~${mins}m left"
    }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalReadiumApi::class)
@Composable
fun ReaderScreen(
    book: BookEntity,
    libraryDao: LibraryDao,
    positionRepo: ReaderPositionRepository,
    paceTracker: ReadingPaceTracker,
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
    var publication by remember { mutableStateOf<Publication?>(null) }
    var tocEntries by remember { mutableStateOf<List<FlatTocEntry>>(emptyList()) }
    var bookSessions by remember { mutableStateOf<List<ReadingSessionEntity>>(emptyList()) }
    var initialLocator by remember { mutableStateOf<Locator?>(null) }
    var currentLocator by remember { mutableStateOf<Locator?>(null) }
    var progression by remember { mutableDoubleStateOf(0.0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var navigatorRef by remember { mutableStateOf<EpubNavigatorFragment?>(null) }

    val containerId = remember { View.generateViewId() }
    val fragmentTag = remember(book.bookHash) { "epub_nav_${book.bookHash.take(12)}" }

    // Harmonize Android status/navigation bar icon brightness with Light / Sepia / Night reader theme
    SideEffect {
        val window = activity?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        val useLightIcons = prefsState.theme.isDarkChrome
        controller.isAppearanceLightStatusBars = !useLightIcons
        controller.isAppearanceLightNavigationBars = !useLightIcons
    }

    fun buildEpubPreferences(state: ReaderPrefsState): EpubPreferences {
        val readiumTheme = when (state.theme) {
            ReaderTheme.LIGHT -> ReadiumTheme.LIGHT
            ReaderTheme.SEPIA -> ReadiumTheme.SEPIA
            ReaderTheme.DARK -> ReadiumTheme.DARK
        }
        return EpubPreferences(
            theme = readiumTheme,
            scroll = state.layoutMode == ReadingLayoutMode.SCROLL,
            fontSize = state.fontSize,
            backgroundColor = ReadiumColor(state.theme.bgArgbInt),
            textColor = ReadiumColor(state.theme.fgArgbInt)
        )
    }

    fun applyPrefs(next: ReaderPrefsState) {
        prefsState = next
        prefsStore.save(next)
        navigatorRef?.submitPreferences(buildEpubPreferences(next))
    }

    fun saveBookmarkOnly() {
        val loc = currentLocator ?: return
        scope.launch {
            positionRepo.savePosition(book.bookHash, loc, markDirtyForSync = true)
        }
    }

    fun flushBookmarkAndEndSession(triggerRemoteSync: Boolean = false) {
        val loc = currentLocator
        scope.launch {
            if (loc != null) {
                positionRepo.savePosition(book.bookHash, loc, markDirtyForSync = true)
            }
            paceTracker.finishAndPersistSession()
            bookSessions = libraryDao.getSessionsForBook(book.bookHash)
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

            val saved = positionRepo.loadSavedLocator(book.bookHash)
            val startProg = saved?.locations?.totalProgression ?: saved?.locations?.progression ?: 0.0
            initialLocator = saved
            currentLocator = saved
            progression = startProg
            tocEntries = flattenToc(pub.tableOfContents)
            bookSessions = libraryDao.getSessionsForBook(book.bookHash)
            publication = pub
            paceTracker.startSession(bookHash = book.bookHash, currentProgression = startProg)
            DiagnosticsLogger.log("INFO", "ReaderScreen", "Opened '${book.title}' (${book.bookHash.take(8)})")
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
                        paceTracker.startSession(bookHash = book.bookHash, currentProgression = progression)
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    flushBookmarkAndEndSession(triggerRemoteSync = true)
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            // Restore default status bar contrast on exit
            activity?.window?.let { win ->
                val controller = WindowCompat.getInsetsController(win, view)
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
    val paceEstimate = remember(bookSessions, progression) {
        paceTracker.estimatePace(bookSessions, progression)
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
                AndroidView(
                    modifier = Modifier
                        .fillMaxSize()
                        .systemBarsPadding()
                        .padding(bottom = 24.dp),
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
                                        initialPreferences = buildEpubPreferences(prefsState)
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

                                // 1. Edge taps & arrow/volume keys turn pages
                                fragment.addInputListener(
                                    DirectionalNavigationAdapter(navigator = fragment)
                                )
                                // 2. Center tap toggles top/bottom reader controls
                                fragment.addInputListener(object : InputListener {
                                    override fun onTap(event: TapEvent): Boolean {
                                        showChrome = !showChrome
                                        return true
                                    }
                                })

                                lifecycleOwner.lifecycleScope.launch {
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

                // Subtle passive 1-line reading footer along the bottom safe area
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
                        text = activeChapterTitle ?: book.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = prefsState.theme.contentColor.copy(alpha = 0.55f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    val rightLabel = buildString {
                        append("${"%.1f".format(progression * 100)}%")
                        paceEstimate.estimatedMinutesRemaining?.let { mins ->
                            append("  •  ")
                            append(formatMinutesRemaining(mins))
                        }
                    }
                    Text(
                        text = rightLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = prefsState.theme.contentColor.copy(alpha = 0.55f),
                        modifier = Modifier.padding(start = 12.dp)
                    )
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
                        onClick = {
                            flushBookmarkAndEndSession()
                            onBack()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = prefsState.theme.chromeFgColor
                        ),
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Text("Library")
                    }
                },
                actions = {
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
                        Column {
                            Text(
                                text = "Progress: ${"%.1f".format(progression * 100)}%",
                                style = MaterialTheme.typography.labelLarge,
                                color = prefsState.theme.chromeFgColor
                            )
                            paceEstimate.estimatedMinutesRemaining?.let { mins ->
                                Text(
                                    text = formatMinutesRemaining(mins),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = prefsState.theme.chromeFgColor.copy(alpha = 0.72f)
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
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
                        onValueChange = { progression = it.toDouble() },
                        onValueChangeFinished = {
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

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ReaderTheme.entries.forEach { t ->
                            FilterChip(
                                selected = prefsState.theme == t,
                                onClick = { applyPrefs(prefsState.copy(theme = t)) },
                                label = { Text(t.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    labelColor = prefsState.theme.chromeFgColor
                                )
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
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
                    }
                }
            }
        }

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
                        fontWeight = FontWeight.SemiBold,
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
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = entry.title,
                                    style = if (isCurrent) {
                                        MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                                    } else {
                                        MaterialTheme.typography.bodyMedium
                                    },
                                    color = if (isCurrent) {
                                        prefsState.theme.chromeFgColor
                                    } else {
                                        prefsState.theme.chromeFgColor.copy(alpha = 0.85f)
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider(color = prefsState.theme.chromeFgColor.copy(alpha = 0.08f))
                        }
                    }
                }
            }
        }
    }
}
