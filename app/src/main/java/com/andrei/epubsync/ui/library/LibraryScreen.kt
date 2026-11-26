package com.andrei.epubsync.ui.library

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.scanner.EpubCoverCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private fun launchAllFilesAccessSettings(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val perAppIntent = Intent(
            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        runCatching { context.startActivity(perAppIntent) }.onFailure {
            val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(fallback) }
        }
    }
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
    viewModel: LibraryViewModel
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()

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
        topBar = {
            TopAppBar(
                title = {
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
                },
                actions = {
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
                                MaterialTheme.colorScheme.primary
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
                    if (!state.hasAllFilesAccess) {
                        IconButton(onClick = { folderPicker.launch(null) }) {
                            Icon(Icons.Default.FolderOpen, contentDescription = "Choose EPUB Folder")
                        }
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
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            if (state.isScanning || isSyncing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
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
                        Button(onClick = { launchAllFilesAccessSettings(context) }) {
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
                placeholder = { Text("Search by title or author...") },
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
                ShelfFilter.entries.forEach { filter ->
                    val count = when (filter) {
                        ShelfFilter.ALL -> state.counts.all
                        ShelfFilter.READING -> state.counts.reading
                        ShelfFilter.UNREAD -> state.counts.unread
                        ShelfFilter.FINISHED -> state.counts.finished
                    }
                    FilterChip(
                        selected = state.activeFilter == filter,
                        onClick = { viewModel.onFilterSelected(filter) },
                        label = { Text("${filter.label} ($count)") }
                    )
                }

                Spacer(Modifier.width(6.dp))

                val nextSort = when (state.activeSort) {
                    ShelfSort.RECENT -> ShelfSort.TITLE
                    ShelfSort.TITLE -> ShelfSort.AUTHOR
                    ShelfSort.AUTHOR -> ShelfSort.RECENT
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
                        if (state.counts.all == 0 && !state.hasAllFilesAccess) {
                            Button(onClick = { launchAllFilesAccessSettings(context) }) {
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
                        BookCard(
                            item = item,
                            onOpen = { onOpenBook(item.book) },
                            onToggleFinished = { viewModel.toggleBookFinished(item.book) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BookCard(
    item: BookShelfItem,
    onOpen: () -> Unit,
    onToggleFinished: () -> Unit
) {
    val book = item.book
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
        onClick = { if (hasLocalFile) onOpen() },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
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
                    Text(
                        text = book.title.take(2).uppercase(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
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
                    IconButton(
                        onClick = onToggleFinished,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (book.isFinished) Icons.Filled.CheckCircle else Icons.Outlined.CheckCircle,
                            contentDescription = "Toggle Finished",
                            tint = if (book.isFinished) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                        )
                    }
                }

                if (progress > 0.0 || book.isFinished) {
                    val barValue = if (book.isFinished) 1f else progress.toFloat()
                    LinearProgressIndicator(
                        progress = { barValue },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = when {
                                book.isFinished -> "Finished" + (book.finishedYear?.let { " ($it)" } ?: "")
                                else -> "${"%.1f".format(progress * 100)}% read"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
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
