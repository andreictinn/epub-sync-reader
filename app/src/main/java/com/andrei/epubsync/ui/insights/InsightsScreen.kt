package com.andrei.epubsync.ui.insights

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.andrei.epubsync.analytics.AchievementItem
import com.andrei.epubsync.analytics.InsightsEngine
import com.andrei.epubsync.analytics.ReadingSummaryMetrics
import com.andrei.epubsync.analytics.YearlyReadGroup
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun formatDurationMinutes(totalMinutes: Long): String {
    val h = totalMinutes / 60L
    val m = totalMinutes % 60L
    return if (h > 0L) "${h}h ${m}m" else "${m}m"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(
    books: List<BookEntity>,
    sessions: List<ReadingSessionEntity>,
    metrics: ReadingSummaryMetrics,
    yearlyGroups: List<YearlyReadGroup>,
    achievements: List<AchievementItem>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var exportNotice by remember { mutableStateOf<String?>(null) }

    val booksByHash = remember(books) { books.associateBy { it.bookHash } }
    val dateFormatter = remember {
        DateTimeFormatter.ofPattern("dd MMM HH:mm").withZone(ZoneId.systemDefault())
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reading Analytics") },
                navigationIcon = {
                    OutlinedButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp)) {
                        Text("Back")
                    }
                },
                actions = {
                    if (sessions.isNotEmpty()) {
                        OutlinedButton(
                            onClick = {
                                val csv = InsightsEngine.buildSessionsCsv(books, sessions)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("reading_sessions_csv", csv))
                                exportNotice = "Copied ${sessions.size} session rows as CSV"
                            },
                            modifier = Modifier.padding(end = 8.dp)
                        ) {
                            Text("Copy CSV")
                        }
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
            contentPadding = PaddingValues(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            exportNotice?.let { msg ->
                item {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // KPI Grid Row 1
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KpiCard(
                        title = "Active Time",
                        value = formatDurationMinutes(metrics.totalActiveMinutes),
                        subtitle = "Last 7d: ${formatDurationMinutes(metrics.last7DaysActiveMinutes)}",
                        modifier = Modifier.weight(1f)
                    )
                    KpiCard(
                        title = "Reading Pace",
                        value = metrics.globalAverageWpm?.let { "$it WPM" } ?: "—",
                        subtitle = "Finished: ${metrics.totalFinishedBooks} (${metrics.currentYearFinishedBooks} this yr)",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // KPI Grid Row 2
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    KpiCard(
                        title = "Current Streak",
                        value = "${metrics.currentStreakDays}d",
                        subtitle = "${metrics.distinctActiveDays} active day(s) total",
                        modifier = Modifier.weight(1f)
                    )
                    KpiCard(
                        title = "Logged Sessions",
                        value = "${sessions.size}",
                        subtitle = "${metrics.deviceSplits.size} synced device(s)",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Font Speed Experiment Card (Wallace et al. Individuated Typography)
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Font Speed Experiment (WPM)", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "Aim for ~3 sessions of 15+ min per font at the same font size & scroll mode to spot your fastest typeface.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (metrics.fontStats.isEmpty()) {
                            Text(
                                text = "Read for 30+ active seconds in Literata, Atkinson, Serif, or Sans to populate WPM benchmarks.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            val topWpm = metrics.fontStats.maxOf { it.wordsPerMinute }.coerceAtLeast(1)
                            metrics.fontStats.forEach { fs ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "${fs.fontLabel} (${fs.sessionCount} sess, ${fs.activeMinutes}m)",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "${fs.wordsPerMinute} WPM",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { (fs.wordsPerMinute.toFloat() / topWpm.toFloat()).coerceIn(0f, 1f) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Cross-device reading split
            if (metrics.deviceSplits.isNotEmpty()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Time by Device", style = MaterialTheme.typography.titleMedium)
                            metrics.deviceSplits.forEach { split ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = split.deviceLabel,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "${formatDurationMinutes(split.activeMinutes)} (${(split.shareFraction * 100).toInt()}%)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { split.shareFraction },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Recent Sessions Feed
            item {
                Text("Recent Reading Sessions", style = MaterialTheme.typography.titleMedium)
            }

            if (sessions.isEmpty()) {
                item {
                    Text(
                        text = "Read any book for at least 10 active seconds to log your first session.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(sessions.take(8), key = { it.sessionId }) { session ->
                    val bookTitle = booksByHash[session.bookHash]?.title ?: "Book ${session.bookHash.take(8)}"
                    val durationSec = session.activeDurationMs / 1000L
                    val durationText = if (durationSec >= 60L) {
                        "${durationSec / 60L}m ${durationSec % 60L}s"
                    } else {
                        "${durationSec}s"
                    }
                    val fontBadge = session.fontFamily?.let { " • $it" } ?: ""
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = bookTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${dateFormatter.format(Instant.ofEpochMilli(session.startedAtEpochMs))} • ${session.deviceLabel}$fontBadge",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = durationText,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "${"%.1f".format(session.startProgression * 100)}% → ${"%.1f".format(session.endProgression * 100)}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            // Yearly Completed Log
            item {
                Spacer(Modifier.height(4.dp))
                Text("Completed Books by Year", style = MaterialTheme.typography.titleMedium)
            }

            if (yearlyGroups.isEmpty()) {
                item {
                    Text(
                        text = "Tap the checkmark on any finished book card in Library to build your permanent yearly reading log.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(yearlyGroups, key = { it.year }) { group ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = if (group.year == 0) "Undated (${group.books.size})" else "${group.year} (${group.books.size})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            group.books.forEach { b ->
                                Text(
                                    text = "• ${b.title}" + (b.author?.let { " — $it" } ?: ""),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }

            // Habit Milestones
            item {
                Spacer(Modifier.height(4.dp))
                Text("Habit Milestones", style = MaterialTheme.typography.titleMedium)
            }

            items(achievements, key = { it.id }) { badge ->
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (badge.unlocked) {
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
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${if (badge.unlocked) "✓ " else ""}${badge.title}",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = badge.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = badge.progressLabel,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
