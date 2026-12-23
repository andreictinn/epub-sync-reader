package com.andrei.epubsync.ui.library

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andrei.epubsync.R
import com.andrei.epubsync.analytics.BookPaceForecast
import com.andrei.epubsync.analytics.CelebrationBanner
import com.andrei.epubsync.analytics.InsightsEngine
import com.andrei.epubsync.analytics.PaceDisplayStyle
import com.andrei.epubsync.analytics.PaceForecastEngine
import com.andrei.epubsync.analytics.PacePlannerPrefsState
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingPositionEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.ui.reader.ReadingRhythmSheet
import com.andrei.epubsync.data.model.BookGenres
import com.andrei.epubsync.data.model.genreList
import com.andrei.epubsync.data.scanner.EpubCoverCache
import com.andrei.epubsync.ui.theme.AntiqueGold
import com.andrei.epubsync.ui.theme.ForestDeep
import com.andrei.epubsync.ui.theme.MetallicGoldBorderBrush
import com.andrei.epubsync.ui.theme.MetallicGoldBrush
import com.andrei.epubsync.ui.theme.ParchmentCream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate

internal fun launchAllFilesAccessSettings(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val perAppIntent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        if (runCatching { context.startActivity(perAppIntent) }.isSuccess) {
            return true
        }
        val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { context.startActivity(fallback) }.isSuccess
    }
    return true
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onOpenBook: (BookEntity) -> Unit,
    onOpenInsights: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    isSyncConfigured: Boolean,
    isSyncing: Boolean,
    syncSummary: String,
    onSyncClick: () -> Unit,
    celebrationBanner: CelebrationBanner? = null,
    onOpenCelebration: () -> Unit = {},
    onDismissCelebration: () -> Unit = {},
    allBooks: List<BookEntity> = emptyList(),
    allPositions: List<ReadingPositionEntity> = emptyList(),
    allSessions: List<ReadingSessionEntity> = emptyList(),
    deviceLabel: String = "",
    pacePlannerPrefs: PacePlannerPrefsState = PacePlannerPrefsState(),
    onSetTargetDate: (bookHash: String, targetDate: LocalDate?) -> Unit = { _, _ -> },
    onSetPaceDisplayStyle: (PaceDisplayStyle) -> Unit = {},
    onSetUseDevicePace: (Boolean) -> Unit = {},
    viewModel: LibraryViewModel
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val coroutineScope = rememberCoroutineScope()

    var editingBookSnapshot by remember { mutableStateOf<BookEntity?>(null) }
    var quickRateBook by remember { mutableStateOf<BookEntity?>(null) }
    var rhythmSheetItem by remember { mutableStateOf<Pair<BookEntity, BookPaceForecast>?>(null) }
    var showPickNextSheet by remember { mutableStateOf(false) }
    val allBooksByHash = remember(state.items) {
        state.items.associate { it.book.bookHash to it.book }
    }
    var showGenreMenu by remember { mutableStateOf(false) }
    var showYearMenu by remember { mutableStateOf(false) }
    var showRatingMenu by remember { mutableStateOf(false) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedBookHashes by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkOrganizeSheet by remember { mutableStateOf(false) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }

    val activeEditingBook = editingBookSnapshot?.let { snap ->
        state.items.firstOrNull { it.book.bookHash == snap.bookHash }?.book ?: snap
    }

    LaunchedEffect(activeEditingBook?.bookHash) {
        activeEditingBook?.let { viewModel.ensureSuggestedGenresLoaded(it) }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshPermissionStateAndMaybeScan()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.onFolderSelected(uri)
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (isSelectionMode) {
                Surface(
                    tonalElevation = 3.dp,
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${selectedBookHashes.size} selected",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { showBulkDeleteDialog = true },
                                enabled = selectedBookHashes.isNotEmpty(),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text("Delete")
                            }
                            Button(
                                onClick = { showBulkOrganizeSheet = true },
                                enabled = selectedBookHashes.isNotEmpty()
                            ) {
                                Text("Edit Genre / Year")
                            }
                        }
                    }
                }
            }
        },
        topBar = {
            if (isSelectionMode) {
                TopAppBar(
                    title = { Text("${selectedBookHashes.size} selected") },
                    navigationIcon = {
                        IconButton(
                            onClick = {
                                isSelectionMode = false
                                selectedBookHashes = emptySet()
                            }
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Exit Bulk Select")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                selectedBookHashes = state.items.map { it.book.bookHash }.toSet()
                            }
                        ) {
                            Text("Select all")
                        }
                        if (selectedBookHashes.isNotEmpty()) {
                            TextButton(onClick = { selectedBookHashes = emptySet() }) {
                                Text("Clear")
                            }
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(ForestDeep)
                                    .border(
                                        width = 1.2.dp,
                                        brush = MetallicGoldBorderBrush,
                                        shape = RoundedCornerShape(8.dp)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_launcher_monochrome),
                                    contentDescription = null,
                                    tint = AntiqueGold,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            Column {
                                Text("Library (${state.items.size})")
                                if (isSyncConfigured) {
                                    Text(
                                        text = if (isSyncing) "Syncing with GitHub Gist..." else syncSummary,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        if (state.counts.all > 0) {
                            IconButton(
                                onClick = {
                                    isSelectionMode = true
                                    selectedBookHashes = emptySet()
                                }
                            ) {
                                Icon(Icons.Default.Checklist, contentDescription = "Bulk Select Books")
                            }
                        }
                        IconButton(
                            onClick = onSyncClick,
                            enabled = !isSyncing
                        ) {
                            Icon(
                                imageVector = when {
                                    !isSyncConfigured -> Icons.Default.CloudOff
                                    isSyncing -> Icons.Default.CloudSync
                                    else -> Icons.Default.CloudDone
                                },
                                contentDescription = "Cloud Sync",
                                tint = if (isSyncConfigured) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.outline
                                }
                            )
                        }
                        if (state.hasAllFilesAccess || state.folderUriString != null) {
                            IconButton(
                                onClick = { viewModel.rescanLibrary() },
                                enabled = !state.isScanning
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Scan Device for EPUBs")
                            }
                        }
                        IconButton(onClick = { folderPicker.launch(null) }) {
                            Icon(Icons.Default.FolderOpen, contentDescription = "Choose EPUB Folder")
                        }
                        IconButton(onClick = onOpenInsights) {
                            Icon(Icons.Default.BarChart, contentDescription = "Reading Analytics")
                        }
                        IconButton(onClick = onOpenDiagnostics) {
                            Icon(Icons.Outlined.Build, contentDescription = "Sync & Diagnostics")
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            if (state.isScanning || isSyncing) {
                LinearProgressIndicator(
                    color = MaterialTheme.colorScheme.secondary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }

            celebrationBanner?.let { banner ->
                Card(
                    onClick = onOpenCelebration,
                    border = BorderStroke(1.2.dp, MetallicGoldBorderBrush),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "✨ ${banner.headline}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = banner.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(onClick = onDismissCelebration) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss celebration",
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }

            if (!state.hasAllFilesAccess) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Whole-Device Auto-Scan",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Automatically pull & consolidate EPUBs from Downloads, WhatsApp & SD card into /Books.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (!launchAllFilesAccessSettings(context)) {
                                    coroutineScope.launch {
                                        snackbarHostState.showSnackbar("All-Files Settings unavailable on this device — select your Books folder")
                                    }
                                    folderPicker.launch(null)
                                }
                            }
                        ) {
                            Text("Enable")
                        }
                    }
                }
            }

            state.lastScanSummary?.let { summary ->
                val detail = buildString {
                    append("Scan: ${summary.indexedCount} new, ${summary.skippedUnchangedCount} cached")
                    if (summary.consolidatedMovedCount > 0) {
                        append(", ${summary.consolidatedMovedCount} moved to /Books")
                    }
                    if (summary.prunedDuplicatesCount > 0) {
                        append(", ${summary.prunedDuplicatesCount} dupes cleaned")
                    }
                    append(" (${summary.elapsedMs} ms)")
                }
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = viewModel::onSearchQueryChanged,
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                placeholder = { Text("Search by title, author, or genre...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(8.dp))

            // Filter & Sort Chip Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!isSelectionMode && state.counts.unread > 0) {
                    AssistChip(
                        onClick = { showPickNextSheet = true },
                        label = { Text("Pick Next Read") }
                    )
                }
                ShelfFilter.entries.forEach { filter ->
                    val count = when (filter) {
                        ShelfFilter.ALL -> state.counts.all
                        ShelfFilter.READING -> state.counts.reading
                        ShelfFilter.UNREAD -> state.counts.unread
                        ShelfFilter.FINISHED -> state.counts.finished
                        ShelfFilter.DNF -> state.counts.dnf
                    }
                    val isChipSelected = state.activeFilter == filter
                    FilterChip(
                        selected = isChipSelected,
                        onClick = { viewModel.onFilterSelected(filter) },
                        label = { Text("${filter.label} ($count)") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.secondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isChipSelected,
                            selectedBorderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.75f),
                            selectedBorderWidth = 1.dp
                        )
                    )
                }

                Spacer(Modifier.width(4.dp))

                if (state.availableGenres.isNotEmpty() || state.selectedGenre != null) {
                    Box {
                        FilterChip(
                            selected = state.selectedGenre != null,
                            onClick = { showGenreMenu = true },
                            label = { Text(state.selectedGenre?.let { "Genre: $it" } ?: "Genre: All") },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                        DropdownMenu(
                            expanded = showGenreMenu,
                            onDismissRequest = { showGenreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("All genres") },
                                onClick = {
                                    viewModel.onGenreFilterSelected(null)
                                    showGenreMenu = false
                                }
                            )
                            state.availableGenres.forEach { genre ->
                                DropdownMenuItem(
                                    text = { Text(genre) },
                                    onClick = {
                                        viewModel.onGenreFilterSelected(genre)
                                        showGenreMenu = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (state.availableYears.isNotEmpty() || state.hasUndatedFinished || state.selectedYear != null) {
                    Box {
                        val yearLabel = when (val y = state.selectedYear) {
                            null -> "Year: All"
                            YEAR_FILTER_UNDATED -> "Year: Undated"
                            else -> "Year: $y"
                        }
                        FilterChip(
                            selected = state.selectedYear != null,
                            onClick = { showYearMenu = true },
                            label = { Text(yearLabel) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                        DropdownMenu(
                            expanded = showYearMenu,
                            onDismissRequest = { showYearMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("All years") },
                                onClick = {
                                    viewModel.onYearFilterSelected(null)
                                    showYearMenu = false
                                }
                            )
                            state.availableYears.forEach { year ->
                                DropdownMenuItem(
                                    text = { Text(year.toString()) },
                                    onClick = {
                                        viewModel.onYearFilterSelected(year)
                                        showYearMenu = false
                                    }
                                )
                            }
                            if (state.hasUndatedFinished) {
                                DropdownMenuItem(
                                    text = { Text("Undated") },
                                    onClick = {
                                        viewModel.onYearFilterSelected(YEAR_FILTER_UNDATED)
                                        showYearMenu = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (state.hasRatedBooks || state.counts.finished > 0 || state.selectedRatingFilter != RatingFilter.ALL) {
                    Box {
                        val ratingChipLabel = when (state.selectedRatingFilter) {
                            RatingFilter.ALL -> "Rating: All"
                            else -> "Rating: ${state.selectedRatingFilter.label}"
                        }
                        FilterChip(
                            selected = state.selectedRatingFilter != RatingFilter.ALL,
                            onClick = { showRatingMenu = true },
                            label = { Text(ratingChipLabel) },
                            trailingIcon = {
                                Icon(
                                    imageVector = Icons.Default.ArrowDropDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                        DropdownMenu(
                            expanded = showRatingMenu,
                            onDismissRequest = { showRatingMenu = false }
                        ) {
                            RatingFilter.entries.forEach { rf ->
                                DropdownMenuItem(
                                    text = { Text(rf.label) },
                                    onClick = {
                                        viewModel.onRatingFilterSelected(rf)
                                        showRatingMenu = false
                                    }
                                )
                            }
                        }
                    }
                }

                val nextSort = when (state.activeSort) {
                    ShelfSort.RECENT -> ShelfSort.TITLE
                    ShelfSort.TITLE -> ShelfSort.AUTHOR
                    ShelfSort.AUTHOR -> ShelfSort.RATING
                    ShelfSort.RATING -> ShelfSort.RECENT
                }
                AssistChip(
                    onClick = { viewModel.onSortSelected(nextSort) },
                    label = { Text("Sort: ${state.activeSort.label}") }
                )
            }

            Spacer(Modifier.height(8.dp))

            if (state.items.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = when {
                                state.counts.all > 0 -> "No books match the current filter or search."
                                !state.hasAllFilesAccess -> "Enable Whole-Device Auto-Scan above (or pick a folder) to index your EPUBs."
                                else -> "No EPUB files found on this device yet."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (state.selectedGenre != null || state.selectedYear != null || state.selectedRatingFilter != RatingFilter.ALL) {
                            OutlinedButton(onClick = { viewModel.clearCategoryFilters() }) {
                                Text("Clear filters")
                            }
                        }
                        if (state.counts.all == 0 && !state.hasAllFilesAccess) {
                            Button(
                                onClick = {
                                    if (!launchAllFilesAccessSettings(context)) {
                                        folderPicker.launch(null)
                                    }
                                }
                            ) {
                                Text("Enable Whole-Device Scan")
                            }
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 300.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(state.items, key = { it.book.bookHash }) { item ->
                        val isSelected = item.book.bookHash in selectedBookHashes
                        val progress = (item.position?.progression ?: 0.0).coerceIn(0.0, 1.0)
                        val isInProgress = progress > 0.0 && !item.book.isFinished && !item.book.isDnf
                        val forecast = remember(
                            isInProgress,
                            item.book,
                            progress,
                            allSessions,
                            deviceLabel,
                            pacePlannerPrefs
                        ) {
                            if (isInProgress && pacePlannerPrefs.displayStyle != PaceDisplayStyle.HIDDEN) {
                                PaceForecastEngine.forecastBook(
                                    book = item.book,
                                    currentProgression = progress,
                                    allSessions = allSessions,
                                    booksByHash = allBooksByHash,
                                    currentDeviceLabel = deviceLabel.ifBlank { null },
                                    useDeviceSpecificPace = pacePlannerPrefs.useDeviceSpecificPace,
                                    targetDate = pacePlannerPrefs.targetDateFor(item.book.bookHash)
                                )
                            } else {
                                null
                            }
                        }
                        val rhythmHint = remember(forecast, pacePlannerPrefs.displayStyle) {
                            forecast?.let {
                                PaceForecastEngine.formatCardHint(it, pacePlannerPrefs.displayStyle)
                            }
                        }
                        BookCard(
                            item = item,
                            isSelectionMode = isSelectionMode,
                            isSelected = isSelected,
                            rhythmHint = rhythmHint,
                            onRhythmClick = forecast?.let { f -> { rhythmSheetItem = item.book to f } },
                            onOpen = {
                                if (isSelectionMode) {
                                    selectedBookHashes = if (isSelected) {
                                        selectedBookHashes - item.book.bookHash
                                    } else {
                                        selectedBookHashes + item.book.bookHash
                                    }
                                } else {
                                    onOpenBook(item.book)
                                }
                            },
                            onOrganize = { editingBookSnapshot = item.book },
                            onCheckmarkClick = {
                                if (item.book.isFinished) {
                                    editingBookSnapshot = item.book
                                } else if (item.book.rating == null) {
                                    viewModel.toggleBookFinished(item.book)
                                    quickRateBook = item.book.copy(
                                        isFinished = true,
                                        isDnf = false,
                                        finishedYear = LocalDate.now().year
                                    )
                                } else {
                                    viewModel.toggleBookFinished(item.book)
                                    val yearNow = LocalDate.now().year
                                    coroutineScope.launch {
                                        snackbarHostState.currentSnackbarData?.dismiss()
                                        val res = snackbarHostState.showSnackbar(
                                            message = "Marked finished ($yearNow)",
                                            actionLabel = "Change year",
                                            duration = SnackbarDuration.Short
                                        )
                                        if (res == SnackbarResult.ActionPerformed) {
                                            editingBookSnapshot = item.book.copy(
                                                isFinished = true,
                                                finishedYear = yearNow
                                            )
                                        }
                                    }
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    activeEditingBook?.let { bookToEdit ->
        val otherTitleKeys = remember(state.items, bookToEdit.bookHash) {
            state.items
                .asSequence()
                .filter { it.book.bookHash != bookToEdit.bookHash }
                .mapNotNull {
                    com.andrei.epubsync.data.scanner.MetadataNormalizer.computeTitleDedupeKey(
                        it.book.title,
                        it.book.author
                    )
                }
                .toSet()
        }
        BookOrganizeSheet(
            book = bookToEdit,
            customGenres = state.customGenres,
            existingTitleKeys = otherTitleKeys,
            onDismiss = { editingBookSnapshot = null },
            onSave = { update ->
                viewModel.saveBookOrganization(book = bookToEdit, update = update)
            },
            onDeleteFromLibrary = {
                viewModel.deleteBooksFromLibrary(listOf(bookToEdit)) { movedFiles ->
                    coroutineScope.launch {
                        val msg = if (movedFiles > 0) {
                            "Deleted “${bookToEdit.title}” (moved to /Books/.trash)"
                        } else {
                            "Removed “${bookToEdit.title}” from library"
                        }
                        snackbarHostState.showSnackbar(msg)
                    }
                }
            },
            onRemoveLocalFileOnly = {
                viewModel.removeLocalFileOnly(bookToEdit)
                val historyLabel = if (bookToEdit.isDnf) "DNF" else "Finished"
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Removed local file for “${bookToEdit.title}” (kept in $historyLabel history)")
                }
            }
        )
    }

    if (showPickNextSheet) {
        val booksForRec = allBooks.ifEmpty { state.items.map { it.book } }
        val positionsMap = remember(allPositions, state.items) {
            if (allPositions.isNotEmpty()) {
                allPositions.associateBy { it.bookHash }
            } else {
                state.items.mapNotNull { it.position }.associateBy { it.bookHash }
            }
        }
        val tasteProfile = remember(booksForRec) {
            InsightsEngine.computeTasteProfile(booksForRec)
        }
        PickNextReadSheet(
            books = booksForRec,
            positionsByHash = positionsMap,
            sessions = allSessions,
            tasteProfile = tasteProfile,
            deviceLabel = deviceLabel,
            pacePlannerPrefs = pacePlannerPrefs,
            onStartReading = onOpenBook,
            onDismiss = { showPickNextSheet = false }
        )
    }

    rhythmSheetItem?.let { (bookForSheet, _) ->
        val latestItem = state.items.firstOrNull { it.book.bookHash == bookForSheet.bookHash }
        val latestBook = latestItem?.book ?: bookForSheet
        val latestProgress = (latestItem?.position?.progression ?: 0.0).coerceIn(0.0, 1.0)
        val liveForecast = remember(latestBook, latestProgress, allSessions, deviceLabel, pacePlannerPrefs) {
            PaceForecastEngine.forecastBook(
                book = latestBook,
                currentProgression = latestProgress,
                allSessions = allSessions,
                booksByHash = allBooksByHash,
                currentDeviceLabel = deviceLabel.ifBlank { null },
                useDeviceSpecificPace = pacePlannerPrefs.useDeviceSpecificPace,
                targetDate = pacePlannerPrefs.targetDateFor(latestBook.bookHash)
            )
        }
        ReadingRhythmSheet(
            bookTitle = latestBook.title,
            forecast = liveForecast,
            prefsState = pacePlannerPrefs,
            onSetTargetDate = { date -> onSetTargetDate(latestBook.bookHash, date) },
            onSetDisplayStyle = onSetPaceDisplayStyle,
            onSetUseDevicePace = onSetUseDevicePace,
            onDismiss = { rhythmSheetItem = null }
        )
    }

    quickRateBook?.let { bookToRate ->
        QuickRateSheet(
            book = bookToRate,
            headline = "How was this book?",
            primaryActionLabel = "Save Rating",
            skipActionLabel = "Skip",
            onDismiss = { quickRateBook = null },
            onSkip = { quickRateBook = null },
            onSave = { rating, tags ->
                viewModel.saveQuickRatingAndFinish(
                    book = bookToRate,
                    rating = rating,
                    ratingTags = tags,
                    markFinished = true
                )
                quickRateBook = null
            }
        )
    }

    if (showBulkDeleteDialog && selectedBookHashes.isNotEmpty()) {
        val selectedBooks = remember(state.items, selectedBookHashes) {
            state.items.map { it.book }.filter { it.bookHash in selectedBookHashes }
        }
        val finishedSelectedCount = selectedBooks.count { it.isFinished }
        AlertDialog(
            onDismissRequest = { showBulkDeleteDialog = false },
            title = {
                Text("Delete ${selectedBooks.size} ${if (selectedBooks.size == 1) "book" else "books"}?")
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Local EPUB files will be moved to /Books/.trash (kept for 30 days) and removed across your synced devices. Reading minutes and streaks stay intact."
                    )
                    if (finishedSelectedCount > 0) {
                        Text(
                            text = "Note: $finishedSelectedCount selected ${if (finishedSelectedCount == 1) "book is" else "books are"} marked Finished and will be removed from your Finished Books count.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val count = selectedBooks.size
                        showBulkDeleteDialog = false
                        viewModel.deleteBooksFromLibrary(selectedBooks) { movedFiles ->
                            coroutineScope.launch {
                                val suffix = if (movedFiles > 0) " (moved $movedFiles file(s) to /Books/.trash)" else ""
                                snackbarHostState.showSnackbar("Removed $count ${if (count == 1) "book" else "books"}$suffix")
                            }
                        }
                        isSelectionMode = false
                        selectedBookHashes = emptySet()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showBulkOrganizeSheet && selectedBookHashes.isNotEmpty()) {
        val presentGenres = remember(state.items, selectedBookHashes) {
            BookGenres.dedupeGenres(
                state.items
                    .filter { it.book.bookHash in selectedBookHashes }
                    .flatMap { it.book.genreList() }
            ).sortedBy { it.lowercase() }
        }
        BulkOrganizeSheet(
            selectedCount = selectedBookHashes.size,
            presentGenresOnSelection = presentGenres,
            customGenres = state.customGenres,
            onDismiss = { showBulkOrganizeSheet = false },
            onApply = { addGenres, removeGenres, yearAction, targetYear ->
                val count = selectedBookHashes.size
                viewModel.bulkOrganizeBooks(
                    bookHashes = selectedBookHashes,
                    addGenres = addGenres,
                    removeGenres = removeGenres,
                    yearAction = yearAction,
                    targetYear = targetYear
                )
                isSelectionMode = false
                selectedBookHashes = emptySet()
                coroutineScope.launch {
                    snackbarHostState.showSnackbar("Updated $count ${if (count == 1) "book" else "books"}")
                }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BookCard(
    item: BookShelfItem,
    isSelectionMode: Boolean,
    isSelected: Boolean,
    rhythmHint: String? = null,
    onRhythmClick: (() -> Unit)? = null,
    onOpen: () -> Unit,
    onOrganize: () -> Unit,
    onCheckmarkClick: () -> Unit
) {
    val book = item.book
    val genres = remember(book.genresJson) { book.genreList() }
    val progress = (item.position?.progression ?: 0.0).coerceIn(0.0, 1.0)
    val hasLocalFile = !book.localUri.isNullOrBlank()

    val coverBitmap by produceState<ImageBitmap?>(initialValue = null, book.coverCachePath) {
        val path = book.coverCachePath
        value = if (!path.isNullOrBlank() && path != EpubCoverCache.NO_COVER_SENTINEL) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val file = File(path)
                    if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap()
                    else null
                }.getOrNull()
            }
        } else {
            null
        }
    }

    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(width = 62.dp, height = 92.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap!!,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ForestDeep)
                            .padding(4.dp)
                            .border(
                                width = 1.dp,
                                brush = MetallicGoldBorderBrush,
                                shape = RoundedCornerShape(4.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = book.title.take(2).uppercase(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = ParchmentCream
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = book.author ?: "Unknown Author",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (isSelectionMode) {
                        Checkbox(
                            checked = isSelected,
                            onCheckedChange = { onOpen() }
                        )
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = onOrganize,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = "Edit Genre & Year Read",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = onCheckmarkClick,
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    imageVector = if (book.isFinished) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                                    contentDescription = if (book.isFinished) "Edit Year Read" else "Mark Finished",
                                    tint = if (book.isFinished) {
                                        MaterialTheme.colorScheme.secondary
                                    } else {
                                        MaterialTheme.colorScheme.outline
                                    }
                                )
                            }
                        }
                    }
                }

                val bookRating = book.rating?.takeIf { it in 1..5 }
                if (bookRating != null || (book.isDnf && !book.isFinished) || genres.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (bookRating != null) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = RatingStarGold.copy(alpha = 0.16f),
                                border = BorderStroke(0.9.dp, RatingStarGold.copy(alpha = 0.65f))
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Star,
                                        contentDescription = null,
                                        tint = RatingStarGold,
                                        modifier = Modifier.size(12.dp)
                                    )
                                    Text(
                                        text = "$bookRating",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                        if (book.isDnf && !book.isFinished) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
                            ) {
                                Text(
                                    text = "DNF",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        genres.take(3).forEach { genre ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f),
                                border = BorderStroke(0.9.dp, MetallicGoldBorderBrush)
                            ) {
                                Text(
                                    text = genre,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        if (genres.size > 3) {
                            Text(
                                text = "+${genres.size - 3}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterVertically)
                            )
                        }
                    }
                }

                if (progress > 0.0 || book.isFinished) {
                    val barValue = if (book.isFinished) 1f else progress.toFloat()
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(barValue.coerceIn(0f, 1f))
                                .height(5.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(MetallicGoldBrush)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = when {
                                book.isFinished -> book.finishedYear?.let { "Finished ($it)" } ?: "Finished (Undated)"
                                book.isDnf -> "DNF (${"%.1f".format(progress * 100)}%)"
                                else -> "${"%.1f".format(progress * 100)}% read"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (book.isDnf && !book.isFinished) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                        item.position?.sourceDeviceLabel?.let { src ->
                            Text(
                                text = src,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!rhythmHint.isNullOrBlank() && !isSelectionMode) {
                        Text(
                            text = rhythmHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clickable(enabled = onRhythmClick != null) { onRhythmClick?.invoke() }
                                .padding(top = 2.dp)
                        )
                    }
                }

                if (!hasLocalFile) {
                    OutlinedButton(onClick = {}, enabled = false) {
                        Text("Not stored on this device")
                    }
                }
            }
        }
    }
}
