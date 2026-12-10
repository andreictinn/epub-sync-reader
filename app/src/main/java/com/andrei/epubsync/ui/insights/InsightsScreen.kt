package com.andrei.epubsync.ui.insights

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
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
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.andrei.epubsync.analytics.AchievementPillar
import com.andrei.epubsync.analytics.BookPaceForecast
import com.andrei.epubsync.analytics.GamificationEngine
import com.andrei.epubsync.analytics.GamificationPrefsState
import com.andrei.epubsync.analytics.GamificationSnapshot
import com.andrei.epubsync.analytics.GenreMasteryItem
import com.andrei.epubsync.analytics.GenreStat
import com.andrei.epubsync.analytics.InsightsEngine
import com.andrei.epubsync.analytics.PaceDisplayStyle
import com.andrei.epubsync.analytics.PacePlannerPrefsState
import com.andrei.epubsync.analytics.ReadingLabSnapshot
import com.andrei.epubsync.analytics.ReadingRhythmProfile
import com.andrei.epubsync.analytics.ReadingSummaryMetrics
import com.andrei.epubsync.analytics.TasteProfileMetrics
import com.andrei.epubsync.analytics.TieredAchievement
import com.andrei.epubsync.analytics.YearlyReadGroup
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.BookGenres
import com.andrei.epubsync.data.model.genreList
import com.andrei.epubsync.data.model.ratingTagList
import com.andrei.epubsync.reader.ReaderTheme
import com.andrei.epubsync.ui.library.BookOrganizationSave
import com.andrei.epubsync.ui.library.BookOrganizeSheet
import com.andrei.epubsync.ui.theme.MetallicGoldBorderBrush
import com.andrei.epubsync.ui.theme.MetallicGoldBrush
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun formatDurationMinutes(totalMinutes: Long): String {
    val h = totalMinutes / 60L
    val m = totalMinutes % 60L
    return if (h > 0L) "${h}h ${m}m" else "${m}m"
}

private fun romanTier(tier: Int): String = when (tier) {
    1 -> "I"
    2 -> "II"
    3 -> "III"
    4 -> "IV"
    else -> "—"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InsightsScreen(
    books: List<BookEntity>,
    sessions: List<ReadingSessionEntity>,
    metrics: ReadingSummaryMetrics,
    genreStats: List<GenreStat>,
    yearlyGroups: List<YearlyReadGroup>,
    tasteProfile: TasteProfileMetrics,
    gamification: GamificationSnapshot,
    gamificationPrefs: GamificationPrefsState,
    readingRhythm: ReadingRhythmProfile? = null,
    readingLab: ReadingLabSnapshot? = null,
    activeBookForecasts: List<Pair<BookEntity, BookPaceForecast>> = emptyList(),
    pacePlannerPrefs: PacePlannerPrefsState = PacePlannerPrefsState(),
    onSetPaceDisplayStyle: (PaceDisplayStyle) -> Unit = {},
    onSetUseDevicePace: (Boolean) -> Unit = {},
    onToggleGamification: (Boolean) -> Unit,
    onSetPinnedTitle: (String?) -> Unit,
    onSaveBookOrganization: (book: BookEntity, update: BookOrganizationSave) -> Unit,
    onEnsureSuggestedGenres: (BookEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    var exportNotice by remember { mutableStateOf<String?>(null) }
    var editingBookSnapshot by remember { mutableStateOf<BookEntity?>(null) }
    var addToYearTarget by remember { mutableStateOf<Int?>(null) }
    var selectedTabIndex by remember { mutableIntStateOf(0) }
    var selectedPillar by remember { mutableStateOf<AchievementPillar?>(null) }
    var unlockedOnly by remember { mutableStateOf(false) }
    var inspectingGenre by remember { mutableStateOf<GenreMasteryItem?>(null) }
    var showPinTitleDialog by remember { mutableStateOf(false) }

    val gamificationOn = gamificationPrefs.gamificationEnabled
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

    val unlockedThemesCount = remember(gamification.profile.level, gamificationOn) {
        ReaderTheme.entries.count { it.isUnlockedAt(gamification.profile.level, gamificationOn) }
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // Compact gamification toggle bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (gamificationOn) "Levels, Genre Ladders & Badges" else "Minimalist Analytics Mode",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Switch(
                    checked = gamificationOn,
                    onCheckedChange = onToggleGamification
                )
            }

            if (gamificationOn) {
                val tabs = listOf(
                    "Overview",
                    "Badges (${gamification.unlockedAchievementCount}/${gamification.achievements.size})",
                    "Log"
                )
                TabRow(selectedTabIndex = selectedTabIndex) {
                    tabs.forEachIndexed { idx, label ->
                        Tab(
                            selected = selectedTabIndex == idx,
                            onClick = { selectedTabIndex = idx },
                            text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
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

                // === TAB 0: OVERVIEW (or full minimalist view when gamification is OFF) ===
                if (!gamificationOn || selectedTabIndex == 0) {
                    if (gamificationOn) {
                        item {
                            ReaderProfileCard(
                                gamification = gamification,
                                pinnedTitle = gamificationPrefs.pinnedTitle,
                                unlockedThemesCount = unlockedThemesCount,
                                totalThemesCount = ReaderTheme.entries.size,
                                onPinTitleClick = { showPinTitleDialog = true }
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
                            if (gamificationOn) {
                                val rhythm = gamification.weeklyRhythm
                                KpiCard(
                                    title = "Weekly Rhythm",
                                    value = "${rhythm.daysReadThisWeek}/${rhythm.weeklyGoalDays}d",
                                    subtitle = "${rhythm.forgivingStreakDays}d streak • ${rhythm.graceDaysBanked} grace",
                                    modifier = Modifier.weight(1f)
                                )
                            } else {
                                KpiCard(
                                    title = "Current Streak",
                                    value = "${metrics.currentStreakDays}d",
                                    subtitle = "${metrics.distinctActiveDays} active day(s) total",
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            KpiCard(
                                title = "Logged Sessions",
                                value = "${sessions.size}",
                                subtitle = "${metrics.deviceSplits.size} synced device(s)",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Reading Rhythm & Pace Horizons Card
                    if (readingRhythm != null) {
                        item {
                            ReadingRhythmCard(
                                rhythm = readingRhythm,
                                activeBookForecasts = activeBookForecasts,
                                prefsState = pacePlannerPrefs,
                                onSetDisplayStyle = onSetPaceDisplayStyle,
                                onSetUseDevicePace = onSetUseDevicePace
                            )
                        }
                    }

                    // The Reading Lab (Optimal Font x Time of Day x Device)
                    if (readingLab != null) {
                        item {
                            ReadingLabCard(lab = readingLab)
                        }
                    }

                    // Genre Mastery Ladders (when ON) or plain Genre Breakdown (when OFF)
                    if (gamificationOn) {
                        item {
                            GenreMasterySectionCard(
                                masteries = gamification.genreMasteries,
                                onInspectGenre = { inspectingGenre = it }
                            )
                        }
                    } else {
                        item {
                            PlainGenreBreakdownCard(genreStats = genreStats)
                        }
                    }

                    // Taste & Ratings Profile Card
                    item {
                        TasteProfileCard(taste = tasteProfile)
                    }

                    // Font Speed Experiment Card
                    item {
                        FontSpeedExperimentCard(metrics = metrics)
                    }

                    // Cross-device reading split
                    if (metrics.deviceSplits.isNotEmpty()) {
                        item {
                            DeviceSplitCard(metrics = metrics)
                        }
                    }
                }

                // === TAB 1: ACHIEVEMENTS (when gamification is ON) ===
                if (gamificationOn && selectedTabIndex == 1) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = selectedPillar == null,
                                onClick = { selectedPillar = null },
                                label = { Text("All") }
                            )
                            AchievementPillar.entries.forEach { pillar ->
                                FilterChip(
                                    selected = selectedPillar == pillar,
                                    onClick = {
                                        selectedPillar = if (selectedPillar == pillar) null else pillar
                                    },
                                    label = { Text(pillar.label) }
                                )
                            }
                            FilterChip(
                                selected = unlockedOnly,
                                onClick = { unlockedOnly = !unlockedOnly },
                                label = { Text("Unlocked") }
                            )
                        }
                    }

                    val filteredAchievements = gamification.achievements.filter { ach ->
                        (selectedPillar == null || ach.pillar == selectedPillar) &&
                            (!unlockedOnly || ach.unlocked)
                    }

                    if (filteredAchievements.isEmpty()) {
                        item {
                            Text(
                                text = "No achievements match this filter yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        items(filteredAchievements, key = { it.id }) { badge ->
                            TieredAchievementCard(badge = badge)
                        }
                    }
                }

                // === TAB 2: LOG (or bottom of minimalist view when gamification is OFF) ===
                if (!gamificationOn || selectedTabIndex == 2) {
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
                        items(sessions.take(10), key = { it.sessionId }) { session ->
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
                                                val ratingSuffix = b.rating?.let { " · ${it}★" } ?: ""
                                                Text(
                                                    text = "• ${b.title}" + (b.author?.let { " — $it" } ?: "") + ratingSuffix,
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

                    // DNF Log (if any books marked Did Not Finish)
                    if (tasteProfile.dnfBooks.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(4.dp))
                            DnfLogCard(
                                dnfBooks = tasteProfile.dnfBooks,
                                onEditBook = { editingBookSnapshot = it }
                            )
                        }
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
            onSave = { update ->
                onSaveBookOrganization(bookToEdit, update)
            }
        )
    }

    addToYearTarget?.let { initialYear ->
        AddBookToYearDialog(
            initialYear = initialYear,
            books = books,
            onDismiss = { addToYearTarget = null },
            onAssignBookToYear = { book, targetYear ->
                onSaveBookOrganization(
                    book,
                    BookOrganizationSave(
                        title = book.title,
                        author = book.author,
                        genres = book.genreList(),
                        isFinished = true,
                        finishedYear = targetYear,
                        isDnf = false,
                        rating = book.rating,
                        ratingTags = book.ratingTagList()
                    )
                )
                addToYearTarget = null
            }
        )
    }

    inspectingGenre?.let { item ->
        GenreLadderDialog(
            item = item,
            onDismiss = { inspectingGenre = null }
        )
    }

    if (showPinTitleDialog) {
        PinTitleDialog(
            unlockedTitles = gamification.unlockedGenreTitles,
            currentPinned = gamificationPrefs.pinnedTitle,
            onSelect = {
                onSetPinnedTitle(it)
                showPinTitleDialog = false
            },
            onDismiss = { showPinTitleDialog = false }
        )
    }
}

@Composable
private fun ReaderProfileCard(
    gamification: GamificationSnapshot,
    pinnedTitle: String?,
    unlockedThemesCount: Int,
    totalThemesCount: Int,
    onPinTitleClick: () -> Unit
) {
    val profile = gamification.profile
    val b = profile.breakdown
    Card(
        border = BorderStroke(1.2.dp, MetallicGoldBorderBrush),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Level ${profile.level} • ${profile.rankTitle}",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${profile.totalXp} total XP • $unlockedThemesCount/$totalThemesCount reader themes unlocked",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (gamification.unlockedGenreTitles.isNotEmpty()) {
                    AssistChip(
                        onClick = onPinTitleClick,
                        label = { Text(pinnedTitle ?: "Pin Title") }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(profile.progressFraction.coerceIn(0f, 1f))
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(MetallicGoldBrush)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${profile.xpIntoCurrentLevel} / ${profile.xpNeededForNextLevel} XP to Level ${profile.level + 1}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${(profile.progressFraction * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Text(
                text = "Books ${b.finishedBooksXp} • Active ${b.activeReadingXp} • Words ${b.wordsReadXp} • Notes ${b.reflectionXp} • Badges ${b.achievementXp}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun GenreMasterySectionCard(
    masteries: List<GenreMasteryItem>,
    onInspectGenre: (GenreMasteryItem) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Genre Mastery Ladders", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Tap any genre for all 10 tiers",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (masteries.isEmpty()) {
                Text(
                    text = "Assign genres to books in your Library to unlock 10-level genre ladders.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                masteries.forEachIndexed { idx, gm ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onInspectGenre(gm) }
                            .padding(vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${gm.genre} • Lv ${gm.level}/${gm.maxLevel}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = buildString {
                                    append("${gm.finishedCount} fin")
                                    if (gm.activeMinutes > 0L) append(" • ${formatDurationMinutes(gm.activeMinutes)}")
                                    append(" • ${gm.genreXp} GXP")
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = gm.currentRankTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "\"${gm.currentQuip}\"",
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LinearProgressIndicator(
                            progress = { gm.progressFraction },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = if (gm.nextRankTitle != null && gm.nextLevelXp != null) {
                                "Next (Lv ${gm.level + 1}): ${gm.nextRankTitle} at ${gm.nextLevelXp} GXP"
                            } else {
                                "Max Mastery Reached!"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TieredAchievementCard(badge: TieredAchievement) {
    val hasMetallicBorder = badge.unlocked && (badge.isCombo || badge.currentTier >= 3)
    Card(
        border = if (hasMetallicBorder) {
            BorderStroke(1.dp, MetallicGoldBorderBrush)
        } else {
            null
        },
        colors = CardDefaults.cardColors(
            containerColor = if (badge.unlocked) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.surfaceContainerLow
            }
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AchievementPixelBadge(
                    achievementId = badge.id,
                    tier = badge.currentTier,
                    isCombo = badge.isCombo,
                    unlocked = badge.unlocked,
                    modifier = Modifier.size(52.dp)
                )

                Column(modifier = Modifier.weight(1f)) {
                    val tierSuffix = when {
                        badge.isCombo -> if (badge.unlocked) " ★ Combo" else " • Combo"
                        badge.currentTier > 0 -> " • Tier ${romanTier(badge.currentTier)}/${romanTier(badge.maxTier)}"
                        else -> " • Locked"
                    }
                    Text(
                        text = "${badge.title}$tierSuffix",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = badge.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (badge.xpAwarded > 0L) {
                    Text(
                        text = "+${badge.xpAwarded} XP",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Text(
                text = "\"${badge.flavorQuip}\"",
                style = MaterialTheme.typography.labelSmall,
                fontStyle = FontStyle.Italic,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(badge.progressFraction.coerceIn(0f, 1f))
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
                    text = badge.pillar.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = badge.progressLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (badge.unlocked) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun GenreLadderDialog(
    item: GenreMasteryItem,
    onDismiss: () -> Unit
) {
    val ladder = remember(item.genre) { GamificationEngine.ladderForGenre(item.genre) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${item.genre} Ladder (Lv ${item.level}/10)") },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(ladder, key = { it.level }) { step ->
                    val reached = item.level >= step.level
                    val threshold = GamificationEngine.GENRE_LEVEL_THRESHOLDS[step.level - 1]
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${if (reached) "✓ " else ""}Lv ${step.level} • ${step.title}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (reached) FontWeight.Bold else FontWeight.Normal,
                                color = if (reached) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            Text(
                                text = "$threshold GXP",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "\"${step.quip}\"",
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = FontStyle.Italic,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun PinTitleDialog(
    unlockedTitles: List<Pair<String, String>>,
    currentPinned: String?,
    onSelect: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pin a Genre Title") },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(null) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "None (Use Overall Rank only)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (currentPinned == null) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                    HorizontalDivider()
                }
                items(unlockedTitles) { (genre, title) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(title) }
                            .padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (currentPinned == title) FontWeight.Bold else FontWeight.Medium,
                                color = if (currentPinned == title) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                }
                            )
                            Text(
                                text = genre,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (currentPinned == title) {
                            Text("Pinned", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                    HorizontalDivider()
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun PlainGenreBreakdownCard(genreStats: List<GenreStat>) {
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
                                if (gs.finishedCount > 0) append(" • ${gs.finishedCount} fin")
                                if (gs.activeMinutes > 0L) append(" • ${formatDurationMinutes(gs.activeMinutes)}")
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

@Composable
private fun FontSpeedExperimentCard(metrics: ReadingSummaryMetrics) {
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

@Composable
private fun DeviceSplitCard(metrics: ReadingSummaryMetrics) {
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
