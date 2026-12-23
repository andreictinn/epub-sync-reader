package com.andrei.epubsync.ui.diagnostics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andrei.epubsync.data.model.SyncSetupClipboardPayload
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import com.andrei.epubsync.sync.SyncEngine
import com.andrei.epubsync.sync.SyncPrefsStore
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    deviceLabel: String,
    defaultDeviceLabel: String = deviceLabel,
    deviceId: String,
    bookCount: Int,
    sessionCount: Int,
    syncPrefsStore: SyncPrefsStore,
    syncEngine: SyncEngine,
    onUpdateDeviceLabel: (String) -> Unit = {},
    onRestoreTrashedAndRescan: ((onRestored: (Int) -> Unit) -> Unit)? = null,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logs by DiagnosticsLogger.entries.collectAsStateWithLifecycle()
    val syncConfig by syncPrefsStore.state.collectAsStateWithLifecycle()
    val isSyncing by syncEngine.isSyncing.collectAsStateWithLifecycle()

    var gistIdDraft by remember(syncConfig.gistId) { mutableStateOf(syncConfig.gistId) }
    var tokenDraft by remember(syncConfig.githubToken) { mutableStateOf(syncConfig.githubToken) }
    var deviceNameDraft by remember(deviceLabel) { mutableStateOf(deviceLabel) }
    var bannerText by remember { mutableStateOf<String?>(null) }
    var tombstoneCount by remember { mutableStateOf(syncPrefsStore.getTombstoneBookHashes().size) }

    val clipboardJson = remember { Json { ignoreUnknownKeys = true } }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Sync & Diagnostics") },
                navigationIcon = {
                    OutlinedButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp)) {
                        Text("Back")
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
            contentPadding = PaddingValues(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Private GitHub Gist Sync", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Syncs bookmarks, finished books, and reading sessions across devices over HTTPS without needing your laptop awake.",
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

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                            bannerText = "Loaded sync credentials from clipboard"
                                            scope.launch { syncEngine.syncNow(forcePushEvenIfClean = true) }
                                        }.onFailure {
                                            bannerText = "Clipboard does not contain a valid {gistId, token} JSON snippet"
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

            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Device & Runtime", style = MaterialTheme.typography.titleMedium)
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
                                    bannerText = "Device renamed to \"$saved\""
                                }
                            ) {
                                Text("Save Name")
                            }
                            if (deviceLabel != defaultDeviceLabel) {
                                OutlinedButton(
                                    onClick = {
                                        deviceNameDraft = defaultDeviceLabel
                                        onUpdateDeviceLabel(defaultDeviceLabel)
                                        bannerText = "Reset device name to \"$defaultDeviceLabel\""
                                    }
                                ) {
                                    Text("Reset")
                                }
                            }
                        }
                        Text(
                            text = "Model: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Device ID: ${deviceId.take(12)}...",
                            style = MaterialTheme.typography.bodySmall
                        )
                        val maxMb = Runtime.getRuntime().maxMemory() / (1024 * 1024)
                        val usedMb = (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / (1024 * 1024)
                        Text(
                            text = "JVM Heap: ${usedMb} MB used / ${maxMb} MB max",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Text(
                            text = "Local DB: $bookCount books indexed, $sessionCount reading sessions logged",
                            style = MaterialTheme.typography.bodySmall
                        )
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(
                            enabled = !isSyncing,
                            onClick = {
                                syncPrefsStore.clearTombstoneBookHashes()
                                tombstoneCount = 0
                                DiagnosticsLogger.log("INFO", "Diagnostics", "Cleared deleted-book tombstones and queued remote reset")
                                if (onRestoreTrashedAndRescan != null) {
                                    onRestoreTrashedAndRescan { restoredFiles ->
                                        bannerText = if (restoredFiles > 0) {
                                            "Restored $restoredFiles EPUB(s) from /Books/.trash and reset deleted-book history"
                                        } else {
                                            "Cleared deleted-book history across local & synced state"
                                        }
                                        if (syncConfig.isConfigured) {
                                            scope.launch { syncEngine.syncNow(forcePushEvenIfClean = true) }
                                        }
                                    }
                                } else {
                                    bannerText = "Cleared deleted-book history (previously deleted EPUBs can be re-imported)"
                                    if (syncConfig.isConfigured) {
                                        scope.launch { syncEngine.syncNow(forcePushEvenIfClean = true) }
                                    }
                                }
                            }
                        ) {
                            Text(
                                if (tombstoneCount > 0) {
                                    "Reset Deleted-Book History & Restore Trash ($tombstoneCount)"
                                } else {
                                    "Restore Books from /Books/.trash"
                                }
                            )
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Event Logs (${logs.size})", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("epub_sync_logs", DiagnosticsLogger.exportText()))
                            bannerText = "Copied ${logs.size} lines to clipboard"
                        }
                    ) {
                        Text("Copy Logs")
                    }
                }
                bannerText?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            items(logs.reversed(), key = { it.id }) { entry ->
                Text(
                    text = "${entry.timestampIso.takeLast(12)} [${entry.level}] ${entry.tag}: ${entry.message}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(vertical = 2.dp)
                )
            }
        }
    }
}
