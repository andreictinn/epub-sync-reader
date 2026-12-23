package com.andrei.epubsync.ui.settings

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.RestoreFromTrash
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andrei.epubsync.analytics.GamificationPrefsState
import com.andrei.epubsync.analytics.PaceDisplayStyle
import com.andrei.epubsync.analytics.PacePlannerPrefsState
import com.andrei.epubsync.data.model.SyncSetupClipboardPayload
import com.andrei.epubsync.data.scanner.LibraryScanner
import com.andrei.epubsync.data.scanner.TrashedBookFile
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import com.andrei.epubsync.sync.SyncEngine
import com.andrei.epubsync.sync.SyncPrefsStore
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    deviceLabel: String,
    defaultDeviceLabel: String,
    deviceId: String,
    bookCount: Int,
    sessionCount: Int,
    isScanning: Boolean,
    folderUriString: String?,
    syncPrefsStore: SyncPrefsStore,
    syncEngine: SyncEngine,
    libraryScanner: LibraryScanner,
    gamificationPrefs: GamificationPrefsState,
    pacePlannerPrefs: PacePlannerPrefsState,
    onUpdateDeviceLabel: (String) -> Unit,
    onRescanLibrary: () -> Unit,
    onFolderSelected: (Uri) -> Unit,
    onRestoreTrashedAndRescan: ((onRestored: (Int) -> Unit) -> Unit),
    onToggleGamification: (Boolean) -> Unit,
    onSetPaceDisplayStyle: (PaceDisplayStyle) -> Unit,
    onSetUseDevicePace: (Boolean) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val syncConfig by syncPrefsStore.state.collectAsStateWithLifecycle()
    val isSyncing by syncEngine.isSyncing.collectAsStateWithLifecycle()

    var gistIdDraft by remember(syncConfig.gistId) { mutableStateOf(syncConfig.gistId) }
    var tokenDraft by remember(syncConfig.githubToken) { mutableStateOf(syncConfig.githubToken) }
    var deviceNameDraft by remember(deviceLabel) { mutableStateOf(deviceLabel) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    var trashedFiles by remember { mutableStateOf<List<TrashedBookFile>>(emptyList()) }
    var tombstoneCount by remember { mutableStateOf(syncPrefsStore.getTombstoneBookHashes().size) }
    var showResetAllDialog by remember { mutableStateOf(false) }

    val hasAllFiles = remember { LibraryScanner.hasAllFilesAccess() }
    val clipboardJson = remember { Json { ignoreUnknownKeys = true } }
    val dateFormatter = remember { DateFormat.getDateInstance(DateFormat.MEDIUM, Locale.getDefault()) }

    val appVersion = remember {
        runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            info.versionName ?: "unknown"
        }.getOrDefault("unknown")
    }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            onFolderSelected(uri)
            statusBanner = "Custom EPUB folder updated"
        }
    }

    fun refreshTrashState() {
        scope.launch {
            trashedFiles = libraryScanner.listTrashedBooks()
            tombstoneCount = syncPrefsStore.getTombstoneBookHashes().size
        }
    }

    LaunchedEffect(Unit) {
        refreshTrashState()
    }

    if (showResetAllDialog) {
        AlertDialog(
            onDismissRequest = { showResetAllDialog = false },
            title = { Text("Reset Deleted-Book History?") },
            text = {
                Text(
                    "This clears all $tombstoneCount deleted-book tombstones across local & synced state and restores all ${trashedFiles.size} file(s) from /Books/.trash."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetAllDialog = false
                        syncPrefsStore.clearTombstoneBookHashes()
                        DiagnosticsLogger.log("INFO", "Settings", "Cleared deleted-book tombstones and queued remote reset")
                        onRestoreTrashedAndRescan { restored ->
                            statusBanner = if (restored > 0) {
                                "Restored $restored EPUB(s) and cleared deleted-book history"
                            } else {
                                "Cleared deleted-book history across local & synced state"
                            }
                            refreshTrashState()
                            if (syncConfig.isConfigured) {
                                scope.launch { syncEngine.syncNow(forcePushEvenIfClean = true) }
                            }
                        }
                    }
                ) {
                    Text("Reset & Restore All")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetAllDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            statusBanner?.let { message ->
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { statusBanner = null }) {
                                Text("Dismiss")
                            }
                        }
                    }
                }
            }

            // 1. Library & Storage
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Library & Storage", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (hasAllFiles) {
                                "All Files Access enabled — Vellum scans and consolidates EPUBs into /Books automatically."
                            } else if (!folderUriString.isNullOrBlank()) {
                                "Using custom folder (All Files Access not enabled)."
                            } else {
                                "Grant All Files Access or choose a folder so Vellum can find your EPUBs."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                enabled = !isScanning && (hasAllFiles || !folderUriString.isNullOrBlank()),
                                onClick = {
                                    onRescanLibrary()
                                    statusBanner = "Scanning library for EPUBs..."
                                }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.size(6.dp))
                                Text(if (isScanning) "Scanning..." else "Scan Device")
                            }

                            OutlinedButton(
                                onClick = { folderPicker.launch(null) }
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.size(6.dp))
                                Text("Choose Folder")
                            }

                            if (!hasAllFiles && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                OutlinedButton(
                                    onClick = {
                                        val intent = Intent(
                                            Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        runCatching { context.startActivity(intent) }.onFailure {
                                            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                        }
                                    }
                                ) {
                                    Text("Grant All Files Access")
                                }
                            }
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Trash & Deleted Books (${trashedFiles.size})",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = "$tombstoneCount deleted-book tombstone(s) synced",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { refreshTrashState() }) {
                                Text("Refresh")
                            }
                        }

                        if (trashedFiles.isEmpty()) {
                            Text(
                                text = "/Books/.trash is empty.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            trashedFiles.forEach { file ->
                                val cleanTitle = file.fileName
                                    .removeSuffix(".epub")
                                    .removeSuffix(".EPUB")
                                    .replace(Regex("_[0-9a-fA-F]{8}$"), "")
                                val sizeLabel = formatBytes(file.sizeBytes)
                                val dateLabel = dateFormatter.format(Date(file.lastModifiedMs))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = cleanTitle,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "$sizeLabel • $dateLabel",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                val restoredHash = libraryScanner.restoreSingleTrashedBook(file.filePath)
                                                if (restoredHash != null) {
                                                    statusBanner = "Restored \"$cleanTitle\" to /Books"
                                                    refreshTrashState()
                                                    onRescanLibrary()
                                                    if (syncConfig.isConfigured) {
                                                        syncEngine.syncNow(forcePushEvenIfClean = true)
                                                    }
                                                } else {
                                                    statusBanner = "Could not restore \"$cleanTitle\""
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.RestoreFromTrash,
                                            contentDescription = "Restore book",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                val deleted = libraryScanner.deleteTrashedBookPermanently(file.filePath)
                                                statusBanner = if (deleted) {
                                                    "Permanently deleted \"$cleanTitle\""
                                                } else {
                                                    "Could not delete \"$cleanTitle\""
                                                }
                                                refreshTrashState()
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteForever,
                                            contentDescription = "Delete permanently",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }

                        if (tombstoneCount > 0 || trashedFiles.isNotEmpty()) {
                            OutlinedButton(
                                enabled = !isSyncing,
                                onClick = { showResetAllDialog = true }
                            ) {
                                Text("Reset Deleted-Book History & Restore All")
                            }
                        }
                    }
                }
            }

            // 2. Sync & Device
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Sync & Device", style = MaterialTheme.typography.titleMedium)

                        OutlinedTextField(
                            value = deviceNameDraft,
                            onValueChange = { deviceNameDraft = it.take(40) },
                            label = { Text("Device Name (shown in Sync & Pace by Device)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                enabled = deviceNameDraft.trim().isNotEmpty() && deviceNameDraft.trim() != deviceLabel,
                                onClick = {
                                    val saved = deviceNameDraft.trim()
                                    onUpdateDeviceLabel(saved)
                                    statusBanner = "Device renamed to \"$saved\""
                                }
                            ) {
                                Text("Save Name")
                            }
                            if (deviceLabel != defaultDeviceLabel) {
                                OutlinedButton(
                                    onClick = {
                                        deviceNameDraft = defaultDeviceLabel
                                        onUpdateDeviceLabel(defaultDeviceLabel)
                                        statusBanner = "Reset device name to \"$defaultDeviceLabel\""
                                    }
                                ) {
                                    Text("Reset")
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

                        Text("Private GitHub Gist Sync", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Syncs bookmarks, finished books, and reading sessions across devices over HTTPS.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = gistIdDraft,
                            onValueChange = { gistIdDraft = it },
                            label = { Text("Secret Gist ID") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = tokenDraft,
                            onValueChange = { tokenDraft = it },
                            label = { Text("GitHub Token (Gist scope)") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                enabled = !isSyncing,
                                onClick = {
                                    syncPrefsStore.updateCredentials(gistIdDraft, tokenDraft)
                                    scope.launch {
                                        syncEngine.syncNow(forcePushEvenIfClean = true)
                                    }
                                }
                            ) {
                                Text(if (isSyncing) "Syncing..." else "Save & Sync Now")
                            }

                            OutlinedButton(
                                enabled = !isSyncing,
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    val clipText = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim()
                                    if (!clipText.isNullOrBlank()) {
                                        runCatching {
                                            clipboardJson.decodeFromString<SyncSetupClipboardPayload>(clipText)
                                        }.onSuccess { parsed ->
                                            gistIdDraft = parsed.gistId
                                            tokenDraft = parsed.token
                                            syncPrefsStore.updateCredentials(parsed.gistId, parsed.token)
                                            statusBanner = "Loaded sync credentials from clipboard"
                                            scope.launch { syncEngine.syncNow(forcePushEvenIfClean = true) }
                                        }.onFailure {
                                            statusBanner = "Clipboard does not contain a valid {gistId, token} JSON snippet"
                                        }
                                    }
                                }
                            ) {
                                Text("Paste Setup JSON")
                            }
                        }

                        Text(
                            text = "Status: ${syncConfig.lastSyncSummary}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // 3. Reading & Analytics Defaults
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Reading & Analytics Defaults", style = MaterialTheme.typography.titleMedium)

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("Reading Gamification", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "Show levels, streaks, genre mastery, and achievement badges.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = gamificationPrefs.gamificationEnabled,
                                onCheckedChange = onToggleGamification
                            )
                        }

                        HorizontalDivider()

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Pace Display Style", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = pacePlannerPrefs.displayStyle.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                PaceDisplayStyle.entries.forEach { style ->
                                    FilterChip(
                                        selected = pacePlannerPrefs.displayStyle == style,
                                        onClick = { onSetPaceDisplayStyle(style) },
                                        label = { Text(style.label) }
                                    )
                                }
                            }
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Text("Use Device-Specific Pace", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "Estimate finish times using reading speed measured on this device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = pacePlannerPrefs.useDeviceSpecificPace,
                                onCheckedChange = onSetUseDevicePace
                            )
                        }
                    }
                }
            }

            // 4. System Integration
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("System Integration", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Make Vellum your default EPUB reader in Android settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                val pkgUri = Uri.parse("package:${context.packageName}")
                                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                    Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, pkgUri)
                                } else {
                                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                                }
                                runCatching { context.startActivity(intent) }.onFailure {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
                                        )
                                    }
                                }
                            }
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text("Open by Default Settings")
                        }
                        Text(
                            text = "Vellum v$appVersion",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // 5. Advanced & Diagnostics
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Advanced & Diagnostics", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "$bookCount books • $sessionCount sessions • Device ${deviceId.take(8)}...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = onOpenDiagnostics) {
                            Icon(
                                imageVector = Icons.Outlined.BugReport,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.size(6.dp))
                            Text("Open Logs & Diagnostics")
                        }
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.getDefault(), "%.0f KB", kb)
    val mb = kb / 1024.0
    return String.format(Locale.getDefault(), "%.2f MB", mb)
}
