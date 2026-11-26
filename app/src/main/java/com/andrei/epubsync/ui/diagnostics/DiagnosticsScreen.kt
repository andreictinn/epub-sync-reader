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
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.andrei.epubsync.diagnostics.DiagnosticsLogger

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    deviceLabel: String,
    deviceId: String,
    bookCount: Int,
    sessionCount: Int,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val logs by DiagnosticsLogger.entries.collectAsStateWithLifecycle()
    var copyBanner by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Diagnostics") },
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
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Device & Runtime", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Device: $deviceLabel (SDK ${Build.VERSION.SDK_INT})",
                            style = MaterialTheme.typography.bodySmall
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
                            copyBanner = "Copied ${logs.size} lines to clipboard"
                        }
                    ) {
                        Text("Copy Logs")
                    }
                }
                copyBanner?.let {
                    Spacer(Modifier.height(4.dp))
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
            }

            items(logs.reversed(), key = { "${it.timestampIso}-${it.tag}-${it.message.hashCode()}" }) { entry ->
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
