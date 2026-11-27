package com.andrei.epubsync.ui.insights

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.andrei.epubsync.analytics.GenreStat
import com.andrei.epubsync.analytics.InsightsEngine
import com.andrei.epubsync.analytics.ReadingSummaryMetrics
import com.andrei.epubsync.analytics.YearlyReadGroup
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.BookGenres
import com.andrei.epubsync.data.model.genreList
import com.andrei.epubsync.ui.library.BookOrganizeSheet
import java.time.Instant
import java.time.LocalDate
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
    genreStats: List<GenreStat>,
    yearlyGroups: List<YearlyReadGroup>,
    achievements: List<AchievementItem>,
    onSaveBookOrganization: (book: BookEntity, genres: List<String>, isFinished: Boolean, finishedYear: Int?) -> Unit,
    onEnsureSuggestedGenres: (BookEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var exportNotice by remember { mutableStateOf<String?>(null) }
    var editingBookSnapshot by remember { mutableStateOf<BookEntity?>(null) }
    var addToYearTarget by remember { mutableStateOf<Int?>(null) }

    val booksByHash = remember(books) { books.associateBy { it.bookHash } }
    val customGenres = remember(books) {
        val starterLower = BookGenres.STARTER_GENRES.map { it.lowercase() }.toSet()
        BookGenres.dedupeGenres(books.flatMap { it.genreList() })
            .filter { it.lowercase() !in starterLower }
            .sortedBy { it.lowercase() }
    }
    val activeEditingBook = editingBookSnapshot?.let { snap ->
        booksByHash[snap.bookHash] ?: snap
    }
    LaunchedEffect(activeEditingBook?.bookHash) {
        activeEditingBook?.let(onEnsureSuggestedGenres)
    }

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

            // Genre Breakdown Card
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Reading by Genre", style = MaterialTheme.typography.titleMedium)
                        if (genreStats.isEmpty()) {
                            Text(
                                text = "Assign genres to books in your Library (tap the edit icon on any card) to see your breakdown by genre.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            genreStats.forEach { gs ->
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = gs.genre,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium
                                        )
                                        val detail = buildString {
                                            append("${gs.bookCount} ${if (gs.bookCount == 1) "book" else "books"}")
                                            if (gs.finishedCount > 0) {
                                                append(" • ${gs.finishedCount} fin")
                                            }
                                            if (gs.activeMinutes > 0L) {
                                                append(" • ${formatDurationMinutes(gs.activeMinutes)}")
                                            }
                                        }
                                        Text(
                                            text = detail,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { gs.shareFraction },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            }
                        }
                    }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Completed Books by Year", style = MaterialTheme.typography.titleMedium)
                    if (books.isNotEmpty()) {
                        OutlinedButton(onClick = { addToYearTarget = LocalDate.now().year }) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(" Add to year")
                        }
                    }
                }
            }

            if (yearlyGroups.isEmpty()) {
                item {
                    Text(
                        text = "Tap '+ Add to year' above or mark finished books in Library to build your permanent yearly reading log.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                items(yearlyGroups, key = { it.year }) { group ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (group.year == 0) "Undated (${group.books.size})" else "${group.year} (${group.books.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                if (group.year != 0) {
                                    TextButton(onClick = { addToYearTarget = group.year }) {
                                        Text("+ Add")
                                    }
                                }
                            }
                            group.books.forEach { b ->
                                val bookGenres = remember(b.genresJson) { b.genreList() }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { editingBookSnapshot = b }
                                        .padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "• ${b.title}" + (b.author?.let { " — $it" } ?: ""),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (bookGenres.isNotEmpty()) {
                                            Text(
                                                text = bookGenres.joinToString(" · "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.padding(start = 10.dp)
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = { editingBookSnapshot = b },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Edit,
                                            contentDescription = "Move or Edit ${b.title}",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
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

    activeEditingBook?.let { bookToEdit ->
        BookOrganizeSheet(
            book = bookToEdit,
            customGenres = customGenres,
            onDismiss = { editingBookSnapshot = null },
            onSave = { genres, isFinished, finishedYear ->
                onSaveBookOrganization(bookToEdit, genres, isFinished, finishedYear)
            }
        )
    }

    addToYearTarget?.let { initialYear ->
        AddBookToYearDialog(
            initialYear = initialYear,
            books = books,
            onDismiss = { addToYearTarget = null },
            onAssignBookToYear = { book, targetYear ->
                onSaveBookOrganization(book, book.genreList(), true, targetYear)
                addToYearTarget = null
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddBookToYearDialog(
    initialYear: Int,
    books: List<BookEntity>,
    onDismiss: () -> Unit,
    onAssignBookToYear: (BookEntity, Int) -> Unit
) {
    val currentYear = remember { LocalDate.now().year }
    var selectedYear by remember(initialYear) { mutableStateOf(initialYear) }
    var query by remember { mutableStateOf("") }

    val quickYears = remember(currentYear, selectedYear) {
        val list = (currentYear downTo (currentYear - 5)).toMutableList()
        if (selectedYear !in list) {
            list.add(selectedYear)
            list.sortDescending()
        }
        list
    }

    val filteredBooks = remember(books, query, selectedYear) {
        val q = query.trim().lowercase()
        books
            .filter { !(it.isFinished && it.finishedYear == selectedYear) }
            .filter { b ->
                q.isBlank() ||
                    b.title.lowercase().contains(q) ||
                    (b.author?.lowercase()?.contains(q) == true)
            }
            .sortedBy { it.title.lowercase() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add Book to $selectedYear") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    quickYears.forEach { y ->
                        FilterChip(
                            selected = selectedYear == y,
                            onClick = { selectedYear = y },
                            label = { Text(y.toString()) }
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    placeholder = { Text("Search library...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (filteredBooks.isEmpty()) {
                    Text(
                        text = "No matching books outside $selectedYear.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filteredBooks, key = { it.bookHash }) { book ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onAssignBookToYear(book, selectedYear) }
                                    .padding(vertical = 6.dp)
                            ) {
                                Text(
                                    text = book.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = buildString {
                                    append(book.author ?: "Unknown Author")
                                    if (book.isFinished) {
                                        append(book.finishedYear?.let { " • Currently $it" } ?: " • Currently Undated")
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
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
