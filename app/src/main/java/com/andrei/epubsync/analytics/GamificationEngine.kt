package com.andrei.epubsync.analytics

import com.andrei.epubsync.data.db.AnnotationEntity
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.genreList
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

enum class AchievementPillar(val label: String) {
    VOLUME("Volume"),
    CONSISTENCY("Habit"),
    BREADTH("Discovery"),
    REFLECTION("Reflection"),
    SIGNATURE("Vellum"),
    COMBO("Combos")
}

data class XpBreakdown(
    val activeReadingXp: Long,
    val wordsReadXp: Long,
    val finishedBooksXp: Long,
    val reflectionXp: Long,
    val achievementXp: Long,
    val mindfulSessionsXp: Long = 0L
) {
    val totalXp: Long
        get() = activeReadingXp + wordsReadXp + finishedBooksXp + reflectionXp + achievementXp + mindfulSessionsXp
}

data class ReaderProfile(
    val totalXp: Long,
    val level: Int,
    val rankTitle: String,
    val currentLevelBaseXp: Long,
    val nextLevelXp: Long,
    val xpIntoCurrentLevel: Long,
    val xpNeededForNextLevel: Long,
    val progressFraction: Float,
    val breakdown: XpBreakdown
)

data class GenreRankStep(
    val level: Int,
    val title: String,
    val quip: String
)

data class GenreMasteryItem(
    val genre: String,
    val genreXp: Long,
    val level: Int,
    val maxLevel: Int = 10,
    val currentRankTitle: String,
    val currentQuip: String,
    val nextRankTitle: String?,
    val currentLevelBaseXp: Long,
    val nextLevelXp: Long?,
    val progressFraction: Float,
    val finishedCount: Int,
    val activeMinutes: Long
) {
    val isMaxLevel: Boolean get() = level >= maxLevel
}

data class TieredAchievement(
    val id: String,
    val pillar: AchievementPillar,
    val title: String,
    val description: String,
    val flavorQuip: String,
    val currentTier: Int,
    val maxTier: Int,
    val currentValue: Long,
    val nextTargetValue: Long?,
    val progressFraction: Float,
    val progressLabel: String,
    val xpAwarded: Long,
    val isCombo: Boolean = false
) {
    val unlocked: Boolean get() = currentTier > 0
    val isMaxed: Boolean get() = currentTier >= maxTier
}

data class WeeklyRhythmMetrics(
    val daysReadThisWeek: Int,
    val weeklyGoalDays: Int = 4,
    val consecutiveWeeks: Int,
    val graceDaysBanked: Int,
    val forgivingStreakDays: Int
)

data class GamificationSnapshot(
    val profile: ReaderProfile,
    val genreMasteries: List<GenreMasteryItem>,
    val achievements: List<TieredAchievement>,
    val weeklyRhythm: WeeklyRhythmMetrics
) {
    val unlockedAchievementCount: Int
        get() = achievements.count { it.unlocked }

    val unlockedGenreTitles: List<Pair<String, String>>
        get() = genreMasteries
            .filter { it.level > 0 }
            .map { it.genre to it.currentRankTitle }
}

object GamificationEngine {

    val GENRE_LEVEL_THRESHOLDS: List<Long> = listOf(
        100L,   // Lv 1
        250L,   // Lv 2
        500L,   // Lv 3
        900L,   // Lv 4
        1_400L, // Lv 5
        2_100L, // Lv 6
        3_000L, // Lv 7
        4_200L, // Lv 8
        5_800L, // Lv 9
        8_000L  // Lv 10
    )

    private val TIER_XP_VALUES = longArrayOf(0L, 50L, 150L, 350L, 700L) // cumulative: +50, +100, +200, +350
    private const val COMBO_XP_VALUE = 150L

    private val FICTION_GENRES = setOf(
        "fiction", "sci-fi", "fantasy", "mystery & thriller", "historical fiction", "classics"
    )
    private val NON_FICTION_GENRES = setOf(
        "non-fiction", "biography & memoir", "history", "science", "philosophy",
        "psychology", "business & economics", "self-help"
    )

    fun totalXpForLevel(level: Int): Long {
        if (level <= 1) return 0L
        val n = (level - 1).toLong()
        return 200L * n + 45L * n * n
    }

    fun levelForTotalXp(totalXp: Long): Int {
        if (totalXp <= 0L) return 1
        var level = 1
        while (totalXpForLevel(level + 1) <= totalXp) {
            level++
        }
        return level
    }

    fun overallRankTitle(level: Int): String = when {
        level >= 100 -> "Keeper of the Infinite Shelf"
        level >= 80 -> "Grand Librarian"
        level >= 60 -> "Lorekeeper"
        level >= 45 -> "Polymath"
        level >= 35 -> "Archivist"
        level >= 25 -> "Scholar"
        level >= 15 -> "Chronicler"
        level >= 8 -> "Bookworm"
        level >= 3 -> "Page Turner"
        else -> "Curious Reader"
    }

    fun genreLevelForXp(genreXp: Long): Int {
        var lv = 0
        for (i in GENRE_LEVEL_THRESHOLDS.indices) {
            if (genreXp >= GENRE_LEVEL_THRESHOLDS[i]) {
                lv = i + 1
            } else {
                break
            }
        }
        return lv
    }

    fun computeSnapshot(
        books: List<BookEntity>,
        sessions: List<ReadingSessionEntity>,
        annotations: List<AnnotationEntity> = emptyList(),
        mindfulSessionsCompleted: Int = 0,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): GamificationSnapshot {
        val booksByHash = books.associateBy { it.bookHash }
        val activeAnnotations = annotations.filter { !it.isDeleted }

        // 1. Genre Mastery (computed first so Cross-Genre Combos can inspect Genre Levels!)
        val genreMasteries = computeGenreMasteries(books, sessions)
        val genreLevelByLower = genreMasteries.associate { it.genre.lowercase() to it.level }

        // 2. Weekly Rhythm & Forgiving Streak
        val weeklyRhythm = computeWeeklyRhythm(sessions, nowEpochMs, zoneId)

        // 3. Tiered Achievements + Cross-Genre Combos
        val achievements = computeAchievements(
            books = books,
            sessions = sessions,
            activeAnnotations = activeAnnotations,
            genreLevelByLower = genreLevelByLower,
            weeklyRhythm = weeklyRhythm,
            mindfulSessionsCompleted = mindfulSessionsCompleted,
            zoneId = zoneId
        )

        // 4. Overall XP Breakdown
        val activeMinutesTotal = sessions.sumOf { it.activeDurationMs } / 60_000L
        val activeReadingXp = activeMinutesTotal * 2L

        val wordsReadXp = sessions.sumOf { s ->
            val rawWords = resolveWordsForSession(s, booksByHash) ?: 0
            val minutes = (s.activeDurationMs / 60_000.0).coerceAtLeast(0.0)
            // Cap effective words per session at 400 WPM equivalent so fast flipping cannot farm XP
            val cappedWords = min(rawWords, (minutes * 400.0).roundToInt())
            (cappedWords / 250).toLong()
        }

        val finishedBooksXp = books.filter { it.isFinished }.sumOf { b ->
            val extraWords = (b.estimatedTotalWords ?: 0).coerceAtLeast(0)
            val wordBonus = min(200L, (extraWords / 50_000L) * 25L)
            150L + wordBonus
        }

        val reflectionXp = activeAnnotations
            .groupBy { it.bookHash }
            .values
            .sumOf { list ->
                val raw = list.sumOf { ann ->
                    when (ann.kind) {
                        AnnotationEntity.KIND_HIGHLIGHT -> 10L
                        AnnotationEntity.KIND_BOOKMARK -> 5L
                        else -> 5L
                    }
                }
                min(100L, raw)
            }

        val achievementXp = achievements.sumOf { it.xpAwarded }
        val mindfulSessionsXp = mindfulSessionsCompleted.coerceAtLeast(0).toLong() * 25L

        val breakdown = XpBreakdown(
            activeReadingXp = activeReadingXp,
            wordsReadXp = wordsReadXp,
            finishedBooksXp = finishedBooksXp,
            reflectionXp = reflectionXp,
            achievementXp = achievementXp,
            mindfulSessionsXp = mindfulSessionsXp
        )

        val totalXp = breakdown.totalXp
        val level = levelForTotalXp(totalXp)
        val baseXp = totalXpForLevel(level)
        val nextXp = totalXpForLevel(level + 1)
        val intoLevel = (totalXp - baseXp).coerceAtLeast(0L)
        val needed = (nextXp - baseXp).coerceAtLeast(1L)
        val fraction = (intoLevel.toFloat() / needed.toFloat()).coerceIn(0f, 1f)

        val profile = ReaderProfile(
            totalXp = totalXp,
            level = level,
            rankTitle = overallRankTitle(level),
            currentLevelBaseXp = baseXp,
            nextLevelXp = nextXp,
            xpIntoCurrentLevel = intoLevel,
            xpNeededForNextLevel = needed,
            progressFraction = fraction,
            breakdown = breakdown
        )

        return GamificationSnapshot(
            profile = profile,
            genreMasteries = genreMasteries,
            achievements = achievements,
            weeklyRhythm = weeklyRhythm
        )
    }

    private fun resolveWordsForSession(
        s: ReadingSessionEntity,
        booksByHash: Map<String, BookEntity>
    ): Int? {
        if (s.estimatedWordsRead != null && s.estimatedWordsRead > 0) return s.estimatedWordsRead
        val bookWords = booksByHash[s.bookHash]?.estimatedTotalWords ?: return null
        val delta = (s.endProgression - s.startProgression).coerceAtLeast(0.0)
        return (delta * bookWords).toInt().takeIf { it > 0 }
    }

    fun computeGenreMasteries(
        books: List<BookEntity>,
        sessions: List<ReadingSessionEntity>
    ): List<GenreMasteryItem> {
        val activeMsByBook = sessions
            .groupBy { it.bookHash }
            .mapValues { (_, list) -> list.sumOf { it.activeDurationMs } }

        data class Acc(
            val label: String,
            var finishedCount: Int = 0,
            var activeMs: Long = 0L,
            var bookBonusGxp: Long = 0L
        )

        val byKey = LinkedHashMap<String, Acc>()
        for (book in books) {
            val genres = book.genreList()
            if (genres.isEmpty()) continue
            val bookMs = activeMsByBook[book.bookHash] ?: 0L
            val wordExtraGxp = if (book.isFinished) {
                val words = (book.estimatedTotalWords ?: 0).coerceAtLeast(0)
                val over100k = (words - 100_000).coerceAtLeast(0)
                min(100L, (over100k / 100_000L) * 25L)
            } else {
                0L
            }

            for (g in genres) {
                val key = g.lowercase()
                val acc = byKey.getOrPut(key) { Acc(label = g) }
                acc.activeMs += bookMs
                if (book.isFinished) {
                    acc.finishedCount++
                    acc.bookBonusGxp += 100L + wordExtraGxp
                }
            }
        }

        return byKey.values
            .map { acc ->
                val activeMinutes = acc.activeMs / 60_000L
                val activeHoursGxp = (activeMinutes * 10L) / 60L
                val genreXp = acc.bookBonusGxp + activeHoursGxp
                val level = genreLevelForXp(genreXp)
                val ladder = ladderForGenre(acc.label)

                val currentStep = if (level > 0) ladder[level - 1] else null
                val nextStep = if (level < ladder.size) ladder[level] else null
                val baseXp = if (level > 0) GENRE_LEVEL_THRESHOLDS[level - 1] else 0L
                val nextXp = if (level < GENRE_LEVEL_THRESHOLDS.size) GENRE_LEVEL_THRESHOLDS[level] else null
                val fraction = if (nextXp == null) {
                    1f
                } else {
                    val span = (nextXp - baseXp).coerceAtLeast(1L)
                    ((genreXp - baseXp).coerceAtLeast(0L).toFloat() / span.toFloat()).coerceIn(0f, 1f)
                }

                GenreMasteryItem(
                    genre = acc.label,
                    genreXp = genreXp,
                    level = level,
                    currentRankTitle = currentStep?.title ?: "Unranked",
                    currentQuip = currentStep?.quip ?: "Finish 1 book or log 10h to begin the ${acc.label} ladder.",
                    nextRankTitle = nextStep?.title,
                    currentLevelBaseXp = baseXp,
                    nextLevelXp = nextXp,
                    progressFraction = fraction,
                    finishedCount = acc.finishedCount,
                    activeMinutes = activeMinutes
                )
            }
            .sortedWith(
                compareByDescending<GenreMasteryItem> { it.level }
                    .thenByDescending { it.genreXp }
                    .thenBy { it.genre.lowercase() }
            )
    }

    fun computeWeeklyRhythm(
        sessions: List<ReadingSessionEntity>,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        weeklyGoalDays: Int = 4
    ): WeeklyRhythmMetrics {
        if (sessions.isEmpty()) {
            return WeeklyRhythmMetrics(
                daysReadThisWeek = 0,
                weeklyGoalDays = weeklyGoalDays,
                consecutiveWeeks = 0,
                graceDaysBanked = 0,
                forgivingStreakDays = 0
            )
        }

        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val activeDates = sessions.map {
            Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zoneId).toLocalDate()
        }.toSet()

        val thisWeekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val daysThisWeek = activeDates.count { !it.isBefore(thisWeekStart) && !it.isAfter(today) }

        // Count consecutive weeks meeting weeklyGoalDays (starting from this week if already met, else last week)
        var weekCursor = if (daysThisWeek >= weeklyGoalDays) thisWeekStart else thisWeekStart.minusWeeks(1)
        var consecutiveWeeks = 0
        while (true) {
            val weekEnd = weekCursor.plusDays(6)
            val count = activeDates.count { !it.isBefore(weekCursor) && !it.isAfter(weekEnd) }
            if (count >= weeklyGoalDays) {
                consecutiveWeeks++
                weekCursor = weekCursor.minusWeeks(1)
            } else {
                break
            }
        }

        // Forgiving streak: every 7 active days earns 1 grace day (max 2 banked) that can bridge single missed days
        val graceBanked = min(2, activeDates.size / 7)
        var remainingGrace = graceBanked
        var streak = 0
        var cursor = when {
            today in activeDates -> today
            today.minusDays(1) in activeDates -> today.minusDays(1)
            else -> null
        }

        while (cursor != null) {
            if (cursor in activeDates) {
                streak++
                cursor = cursor.minusDays(1)
            } else if (remainingGrace > 0 && cursor.minusDays(1) in activeDates) {
                remainingGrace--
                cursor = cursor.minusDays(1)
            } else {
                break
            }
        }

        return WeeklyRhythmMetrics(
            daysReadThisWeek = daysThisWeek,
            weeklyGoalDays = weeklyGoalDays,
            consecutiveWeeks = consecutiveWeeks,
            graceDaysBanked = graceBanked,
            forgivingStreakDays = streak
        )
    }

    private fun computeAchievements(
        books: List<BookEntity>,
        sessions: List<ReadingSessionEntity>,
        activeAnnotations: List<AnnotationEntity>,
        genreLevelByLower: Map<String, Int>,
        weeklyRhythm: WeeklyRhythmMetrics,
        mindfulSessionsCompleted: Int = 0,
        zoneId: ZoneId
    ): List<TieredAchievement> {
        val booksByHash = books.associateBy { it.bookHash }
        val finishedBooks = books.filter { it.isFinished }
        val finishedCount = finishedBooks.size.toLong()
        val totalHours = sessions.sumOf { it.activeDurationMs } / 3_600_000L
        val totalLiveWords = sessions.sumOf { (resolveWordsForSession(it, booksByHash) ?: 0).toLong() }
        val longestFinishedWords = finishedBooks.maxOfOrNull { (it.estimatedTotalWords ?: 0).toLong() } ?: 0L

        val distinctActiveDays = sessions.map {
            Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zoneId).toLocalDate()
        }.distinct().size.toLong()

        val longestSessionMinutes = sessions.maxOfOrNull { it.activeDurationMs / 60_000L } ?: 0L

        val nightOwlSessions = sessions.count { s ->
            val hour = Instant.ofEpochMilli(s.startedAtEpochMs).atZone(zoneId).hour
            hour >= 22 || hour < 4
        }.toLong()

        val earlyBirdSessions = sessions.count { s ->
            val hour = Instant.ofEpochMilli(s.startedAtEpochMs).atZone(zoneId).hour
            hour in 5..8
        }.toLong()

        val distinctFinishedGenres = finishedBooks
            .flatMap { it.genreList() }
            .map { it.lowercase() }
            .distinct()
            .size
            .toLong()

        val maxBooksBySameAuthor = finishedBooks
            .mapNotNull { it.author?.trim()?.lowercase()?.takeIf { a -> a.isNotBlank() && a != "unknown" && a != "unknown author" } }
            .groupingBy { it }
            .eachCount()
            .values
            .maxOrNull()
            ?.toLong()
            ?: 0L

        val highlightsCount = activeAnnotations.count { it.kind == AnnotationEntity.KIND_HIGHLIGHT }.toLong()
        val notesCount = activeAnnotations.count { !it.note.isNullOrBlank() }.toLong()
        val taggedBooksCount = books.count { it.genreList().isNotEmpty() }.toLong()

        val crossScreenRelays = countCrossScreenRelays(sessions)
        val qualifiedFontsCount = sessions
            .filter { !it.fontFamily.isNullOrBlank() && it.activeDurationMs >= 600_000L }
            .groupBy { it.fontFamily!! }
            .count { (_, list) -> list.size >= 3 }
            .toLong()
        val archivedFinishedCount = finishedBooks.count { it.localUri.isNullOrBlank() }.toLong()

        val tiered = listOf(
            // Volume
            buildTiered(
                id = "cover_to_cover",
                pillar = AchievementPillar.VOLUME,
                title = "Cover to Cover",
                description = "Finish books across your permanent reading log.",
                flavorQuip = "The TBR pile trembles slightly.",
                value = finishedCount,
                targets = listOf(5L, 25L, 100L, 300L),
                unit = "books"
            ),
            buildTiered(
                id = "deep_focus",
                pillar = AchievementPillar.VOLUME,
                title = "Deep Focus",
                description = "Accumulate hours of active, idle-filtered reading.",
                flavorQuip = "Phone notifications? Never heard of them.",
                value = totalHours,
                targets = listOf(5L, 25L, 100L, 300L),
                unit = "hrs"
            ),
            buildTiered(
                id = "million_word_voyager",
                pillar = AchievementPillar.VOLUME,
                title = "Million-Word Voyager",
                description = "Read live tracked words across your sessions.",
                flavorQuip = "One page at a time, all the way to Roshar and back.",
                value = totalLiveWords,
                targets = listOf(50_000L, 250_000L, 1_000_000L, 3_000_000L),
                unit = "words",
                formatter = ::formatCompactCount
            ),
            buildTiered(
                id = "brick_slayer",
                pillar = AchievementPillar.VOLUME,
                title = "Brick Slayer",
                description = "Finish a massive doorstopper novel.",
                flavorQuip = "Oathbringer-class tome conquered.",
                value = longestFinishedWords,
                targets = listOf(150_000L, 250_000L, 350_000L, 450_000L),
                unit = "words",
                formatter = ::formatCompactCount
            ),

            // Consistency & Ritual
            buildTiered(
                id = "steady_habit",
                pillar = AchievementPillar.CONSISTENCY,
                title = "Steady Habit",
                description = "Read on distinct calendar days.",
                flavorQuip = "Small daily chapters compound into whole worlds.",
                value = distinctActiveDays,
                targets = listOf(7L, 30L, 100L, 365L),
                unit = "days"
            ),
            buildTiered(
                id = "weekly_rhythm",
                pillar = AchievementPillar.CONSISTENCY,
                title = "Weekly Rhythm",
                description = "Maintain consecutive weeks with 4+ reading days.",
                flavorQuip = "Consistency without the guilt-streak stress.",
                value = weeklyRhythm.consecutiveWeeks.toLong(),
                targets = listOf(2L, 6L, 12L, 26L),
                unit = "wks"
            ),
            buildTiered(
                id = "long_immersion",
                pillar = AchievementPillar.CONSISTENCY,
                title = "Long Immersion",
                description = "Complete an uninterrupted single reading session.",
                flavorQuip = "Just one more chapter… famous last words.",
                value = longestSessionMinutes,
                targets = listOf(30L, 60L, 90L, 120L),
                unit = "min"
            ),
            buildTiered(
                id = "night_owl",
                pillar = AchievementPillar.CONSISTENCY,
                title = "Night Owl",
                description = "Log reading sessions between 10 PM and 4 AM.",
                flavorQuip = "Sleep is temporary; cliffhangers are urgent.",
                value = nightOwlSessions,
                targets = listOf(3L, 10L, 25L, 60L),
                unit = "sessions"
            ),
            buildTiered(
                id = "early_bird",
                pillar = AchievementPillar.CONSISTENCY,
                title = "Early Bird",
                description = "Log reading sessions between 5 AM and 9 AM.",
                flavorQuip = "Coffee in one hand, chapter in the other.",
                value = earlyBirdSessions,
                targets = listOf(3L, 10L, 25L, 60L),
                unit = "sessions"
            ),
            buildTiered(
                id = "mindful_presence",
                pillar = AchievementPillar.CONSISTENCY,
                title = "Mindful Presence",
                description = "Complete quiet Mindful Session Anchors without rushing.",
                flavorQuip = "Unplugged, unhurried, completely in the page.",
                value = mindfulSessionsCompleted.coerceAtLeast(0).toLong(),
                targets = listOf(1L, 5L, 15L, 40L),
                unit = "sessions"
            ),

            // Breadth & Discovery
            buildTiered(
                id = "genre_explorer",
                pillar = AchievementPillar.BREADTH,
                title = "Genre Explorer",
                description = "Finish books across distinct genres.",
                flavorQuip = "Refuses to be put in a single bookstore aisle.",
                value = distinctFinishedGenres,
                targets = listOf(3L, 6L, 10L, 14L),
                unit = "genres"
            ),
            buildTiered(
                id = "author_devotee",
                pillar = AchievementPillar.BREADTH,
                title = "Author Devotee",
                description = "Finish multiple books by the same author.",
                flavorQuip = "Will read their grocery list if it gets published.",
                value = maxBooksBySameAuthor,
                targets = listOf(3L, 5L, 8L, 12L),
                unit = "books"
            ),

            // Reflection & Curation
            buildTiered(
                id = "marginalia",
                pillar = AchievementPillar.REFLECTION,
                title = "Marginalia",
                description = "Save highlights while reading.",
                flavorQuip = "Collecting lines too good to forget.",
                value = highlightsCount,
                targets = listOf(5L, 25L, 100L, 300L),
                unit = "highlights"
            ),
            buildTiered(
                id = "thoughtful_reader",
                pillar = AchievementPillar.REFLECTION,
                title = "Thoughtful Reader",
                description = "Attach personal notes to bookmarks or highlights.",
                flavorQuip = "Arguing politely with the author in the margins.",
                value = notesCount,
                targets = listOf(1L, 10L, 30L, 100L),
                unit = "notes"
            ),
            buildTiered(
                id = "shelf_curator",
                pillar = AchievementPillar.REFLECTION,
                title = "Shelf Curator",
                description = "Organize your library with genre tags.",
                flavorQuip = "A tidy shelf is a happy mind.",
                value = taggedBooksCount,
                targets = listOf(10L, 50L, 150L, 250L),
                unit = "books"
            ),

            // App Signature
            buildTiered(
                id = "two_screen_relay",
                pillar = AchievementPillar.SIGNATURE,
                title = "Two-Screen Relay",
                description = "Continue the same book across 2+ devices within 24 hours.",
                flavorQuip = "Pixel on the go, Fire Max 11 on the couch.",
                value = crossScreenRelays,
                targets = listOf(1L, 5L, 15L, 40L),
                unit = "relays"
            ),
            buildTiered(
                id = "type_scientist",
                pillar = AchievementPillar.SIGNATURE,
                title = "Type Scientist",
                description = "Log 3+ sessions (10m+) across multiple fonts for WPM testing.",
                flavorQuip = "Empirical typography: may the fastest font win.",
                value = qualifiedFontsCount,
                targets = listOf(1L, 2L, 3L, 4L),
                unit = "fonts"
            ),
            buildTiered(
                id = "library_preservationist",
                pillar = AchievementPillar.SIGNATURE,
                title = "Library Preservationist",
                description = "Keep finished book history even after freeing local EPUB storage.",
                flavorQuip = "SHA-256 remembers what storage forgets.",
                value = archivedFinishedCount,
                targets = listOf(1L, 5L, 20L, 50L),
                unit = "archived"
            )
        )

        // Playful Cross-Genre Combos
        val fantasyLv = genreLevelByLower["fantasy"] ?: 0
        val philosophyLv = genreLevelByLower["philosophy"] ?: 0
        val sciFiLv = genreLevelByLower["sci-fi"] ?: 0
        val historyLv = genreLevelByLower["history"] ?: 0
        val mysteryLv = genreLevelByLower["mystery & thriller"] ?: 0
        val psychologyLv = genreLevelByLower["psychology"] ?: 0
        val scienceLv = genreLevelByLower["science"] ?: 0

        val maxFictionLv = genreLevelByLower.filterKeys { it in FICTION_GENRES }.values.maxOrNull() ?: 0
        val maxNonFictionLv = genreLevelByLower.filterKeys { it in NON_FICTION_GENRES }.values.maxOrNull() ?: 0

        val combos = listOf(
            buildCombo(
                id = "combo_journey_before_destination",
                title = "Journey Before Destination",
                description = "Reach Level 3+ in both Fantasy and Philosophy.",
                flavorQuip = "These words are accepted.",
                unlocked = fantasyLv >= 3 && philosophyLv >= 3,
                progressLabel = "Fantasy Lv $fantasyLv/3 • Philosophy Lv $philosophyLv/3",
                progressFraction = ((min(fantasyLv, 3) + min(philosophyLv, 3)) / 6f)
            ),
            buildCombo(
                id = "combo_galaxy_far_away",
                title = "A Galaxy Far, Far Away…",
                description = "Reach Level 3+ in both Sci-Fi and History.",
                flavorQuip = "From the Fall of Rome to the Fall of the Republic.",
                unlocked = sciFiLv >= 3 && historyLv >= 3,
                progressLabel = "Sci-Fi Lv $sciFiLv/3 • History Lv $historyLv/3",
                progressFraction = ((min(sciFiLv, 3) + min(historyLv, 3)) / 6f)
            ),
            buildCombo(
                id = "combo_renaissance_soul",
                title = "Renaissance Soul",
                description = "Reach Level 3+ in any Fiction genre and any Non-Fiction genre.",
                flavorQuip = "Dragons by night, economics by morning.",
                unlocked = maxFictionLv >= 3 && maxNonFictionLv >= 3,
                progressLabel = "Fic Lv $maxFictionLv/3 • Non-Fic Lv $maxNonFictionLv/3",
                progressFraction = ((min(maxFictionLv, 3) + min(maxNonFictionLv, 3)) / 6f)
            ),
            buildCombo(
                id = "combo_overthinkers_trio",
                title = "The Overthinker's Trio",
                description = "Reach Level 1+ in Philosophy, Psychology, and Science.",
                flavorQuip = "Now questioning consciousness over morning coffee.",
                unlocked = philosophyLv >= 1 && psychologyLv >= 1 && scienceLv >= 1,
                progressLabel = "${listOf(philosophyLv, psychologyLv, scienceLv).count { it >= 1 }} / 3 genres",
                progressFraction = listOf(philosophyLv, psychologyLv, scienceLv).count { it >= 1 } / 3f
            ),
            buildCombo(
                id = "combo_trust_nobody",
                title = "Trust Nobody",
                description = "Reach Level 3+ in Mystery & Thriller and Fantasy.",
                flavorQuip = "Especially not a wizard with a convenient alibi.",
                unlocked = mysteryLv >= 3 && fantasyLv >= 3,
                progressLabel = "Mystery Lv $mysteryLv/3 • Fantasy Lv $fantasyLv/3",
                progressFraction = ((min(mysteryLv, 3) + min(fantasyLv, 3)) / 6f)
            )
        )

        return tiered + combos
    }

    private fun countCrossScreenRelays(sessions: List<ReadingSessionEntity>): Long {
        val windowMs = 24L * 3_600_000L
        var relays = 0L
        val byBook = sessions.groupBy { it.bookHash }
        for ((_, list) in byBook) {
            val sorted = list.sortedBy { it.startedAtEpochMs }
            for (i in 1 until sorted.size) {
                val prev = sorted[i - 1]
                val curr = sorted[i]
                if (prev.deviceId != curr.deviceId &&
                    abs(curr.startedAtEpochMs - prev.endedAtEpochMs) <= windowMs
                ) {
                    relays++
                }
            }
        }
        return relays
    }

    private fun buildTiered(
        id: String,
        pillar: AchievementPillar,
        title: String,
        description: String,
        flavorQuip: String,
        value: Long,
        targets: List<Long>,
        unit: String,
        formatter: (Long) -> String = { it.toString() }
    ): TieredAchievement {
        var tier = 0
        for (i in targets.indices) {
            if (value >= targets[i]) tier = i + 1 else break
        }
        val maxTier = targets.size
        val nextTarget = if (tier < maxTier) targets[tier] else null
        val prevTarget = if (tier > 0) targets[tier - 1] else 0L
        val fraction = if (nextTarget == null) {
            1f
        } else {
            val span = (nextTarget - prevTarget).coerceAtLeast(1L)
            ((value - prevTarget).coerceAtLeast(0L).toFloat() / span.toFloat()).coerceIn(0f, 1f)
        }
        val label = if (nextTarget == null) {
            "${formatter(value)} $unit (Max)"
        } else {
            "${formatter(value)} / ${formatter(nextTarget)} $unit"
        }

        return TieredAchievement(
            id = id,
            pillar = pillar,
            title = title,
            description = description,
            flavorQuip = flavorQuip,
            currentTier = tier,
            maxTier = maxTier,
            currentValue = value,
            nextTargetValue = nextTarget,
            progressFraction = fraction,
            progressLabel = label,
            xpAwarded = TIER_XP_VALUES[tier.coerceIn(0, TIER_XP_VALUES.lastIndex)]
        )
    }

    private fun buildCombo(
        id: String,
        title: String,
        description: String,
        flavorQuip: String,
        unlocked: Boolean,
        progressLabel: String,
        progressFraction: Float
    ): TieredAchievement = TieredAchievement(
        id = id,
        pillar = AchievementPillar.COMBO,
        title = title,
        description = description,
        flavorQuip = flavorQuip,
        currentTier = if (unlocked) 1 else 0,
        maxTier = 1,
        currentValue = if (unlocked) 1L else 0L,
        nextTargetValue = if (unlocked) null else 1L,
        progressFraction = if (unlocked) 1f else progressFraction.coerceIn(0f, 1f),
        progressLabel = if (unlocked) "Unlocked" else progressLabel,
        xpAwarded = if (unlocked) COMBO_XP_VALUE else 0L,
        isCombo = true
    )

    private fun formatCompactCount(v: Long): String = when {
        v >= 1_000_000L -> String.format("%.1fM", v / 1_000_000.0)
        v >= 1_000L -> "${v / 1_000L}k"
        else -> v.toString()
    }

    fun ladderForGenre(genre: String): List<GenreRankStep> =
        GENRE_LADDERS[genre.lowercase()] ?: buildCustomGenreLadder(genre)

    private fun buildCustomGenreLadder(genre: String): List<GenreRankStep> = listOf(
        GenreRankStep(1, "$genre Tourist", "Just testing the waters."),
        GenreRankStep(2, "$genre Browser", "Lingering longer in this aisle."),
        GenreRankStep(3, "$genre Regular", "The librarian knows your usual spot."),
        GenreRankStep(4, "$genre Enthusiast", "Recommending favorites unprompted."),
        GenreRankStep(5, "$genre Connoisseur", "Can spot a hidden gem by chapter two."),
        GenreRankStep(6, "$genre Devotee", "Half your shelf leans this way."),
        GenreRankStep(7, "$genre Aficionado", "Has strong, well-researched opinions."),
        GenreRankStep(8, "$genre Sage", "Friends ask you where to start."),
        GenreRankStep(9, "$genre Virtuoso", "Practically fluent in every sub-trope."),
        GenreRankStep(10, "$genre Grandmaster", "You practically wrote the syllabus.")
    )

    private val GENRE_LADDERS: Map<String, List<GenreRankStep>> = mapOf(
        "fantasy" to listOf(
            GenreRankStep(1, "Shire Homebody", "Never misses second breakfast; adventures make you late for dinner."),
            GenreRankStep(2, "Tavern Rumor-Hearer", "A hooded ranger named Strider just sat in the corner."),
            GenreRankStep(3, "Bridge Four Recruit", "Carrying a 1,200-page hardcover counts as bridge duty."),
            GenreRankStep(4, "Reluctant Chosen One", "Didn't ask for the prophecy; got a glowing sword anyway."),
            GenreRankStep(5, "Map-Flipping Scribe", "Checks the Roshar and Middle-earth maps every three pages."),
            GenreRankStep(6, "Knight Radiant", "Life before death. Strength before weakness. Just one more chapter."),
            GenreRankStep(7, "Fellowship Loremaster", "Knows all 13 dwarves and half the Silmarillion by heart."),
            GenreRankStep(8, "Shardbearer", "Casually finishes a 450,000-word doorstopper in a week."),
            GenreRankStep(9, "White Wizard", "Arrives precisely when the plot twist means to."),
            GenreRankStep(10, "Herald of the Valar", "Bonds a spren, speaks fluent Quenya, and refuses to be tempted by the Ring.")
        ),
        "sci-fi" to listOf(
            GenreRankStep(1, "Moisture Farmer", "Staring at twin suns, dreaming of a bigger TBR pile."),
            GenreRankStep(2, "Redshirt Recruit", "Just happy to survive the away mission."),
            GenreRankStep(3, "Cantina Smuggler", "Made the Kessel Run in less than twelve chapters."),
            GenreRankStep(4, "Padawan Learner", "Still learning not to skim the technobabble."),
            GenreRankStep(5, "Warp-Drive Tinkerer", "Have you tried reversing the polarity of the hyperdrive?"),
            GenreRankStep(6, "Jedi Archivist", "If a book isn't in your library, it does not exist."),
            GenreRankStep(7, "Rogue AI Negotiator", "Politely arguing with the ship's computer and a snarky droid."),
            GenreRankStep(8, "Holocron Scholar", "Did you ever hear the tragedy of Darth TBR the Unread?"),
            GenreRankStep(9, "Galactic Tactician", "Always has the high ground—and three backup starships."),
            GenreRankStep(10, "Grand Master of the Cosmos", "Folds spacetime before breakfast; one with the Force.")
        ),
        "mystery & thriller" to listOf(
            GenreRankStep(1, "Suspicious Bystander", "Already suspects the butler on page 4."),
            GenreRankStep(2, "Alibi Checker", "Nobody is really 'just out for a walk' at 11 PM."),
            GenreRankStep(3, "Red-Herring Magnet", "100% certain it was the wrong twin."),
            GenreRankStep(4, "Locked-Room Enthusiast", "Inspects air vents in every hotel room now."),
            GenreRankStep(5, "Rain-Soaked Gumshoe", "Narrates own grocery trips in noir monologue."),
            GenreRankStep(6, "Corkboard & Red String", "Sleep is optional; the timeline doesn't add up."),
            GenreRankStep(7, "Cold-Case Hound", "Spotted the clue buried in Chapter 2."),
            GenreRankStep(8, "Double-Agent Whisperer", "Trusts nobody—not even the narrator."),
            GenreRankStep(9, "Consulting Detective", "Dismisses the obvious suspect with a raised eyebrow."),
            GenreRankStep(10, "Mastermind Nemesis", "Solves the murder before the detective even arrives.")
        ),
        "historical fiction" to listOf(
            GenreRankStep(1, "Time-Slip Tourist", "Packed zero period-accurate shoes."),
            GenreRankStep(2, "Tavern Ballad-Listener", "Here for the drama, staying for the plague survival tips."),
            GenreRankStep(3, "Squire of the Realm", "Polishing armor while dodging feudal politics."),
            GenreRankStep(4, "Courtroom Whisperer", "Knows who poisoned the chalice at the banquet."),
            GenreRankStep(5, "Silk-Road Stowaway", "Traveled three empires just for decent spices."),
            GenreRankStep(6, "Candlelit Chronicler", "Deeply invested in 16th-century succession crises."),
            GenreRankStep(7, "Steward of the Citadel", "Keeps the beacons lit—just in case."),
            GenreRankStep(8, "Royal Confidant", "Survives four monarchs by knowing when to stay quiet."),
            GenreRankStep(9, "Epoch Weaver", "Can spot an anachronism from three centuries away."),
            GenreRankStep(10, "Immortal Bystander", "Was definitely there for the fall of at least three empires.")
        ),
        "classics" to listOf(
            GenreRankStep(1, "Footnote Survivor", "Only looked up four archaic words per page."),
            GenreRankStep(2, "Penguin-Spine Collector", "Looks very distinguished on the nightstand."),
            GenreRankStep(3, "Drawing-Room Gossip", "Judging Victorian marriage prospects from afar."),
            GenreRankStep(4, "Byronic Brooder", "Stares dramatically out of rainy windows."),
            GenreRankStep(5, "Bespoke Monocle Wearer", "Casually drops 'Kafkaesque' in daily conversation."),
            GenreRankStep(6, "Russian-Name Juggler", "Tracks four nicknames per character without a spreadsheet."),
            GenreRankStep(7, "Unabridged Purist", "Read all the whale-anatomy chapters on purpose."),
            GenreRankStep(8, "Tolkien's Philologist", "Appreciates a good invented etymology."),
            GenreRankStep(9, "Canon Connoisseur", "Knows which classics actually hold up (and which don't)."),
            GenreRankStep(10, "Public Domain Deity", "Finished the 1,200-page masterpiece and wanted a sequel.")
        ),
        "fiction" to listOf(
            GenreRankStep(1, "Chapter-One Sniffer", "Judges a book strictly by its opening sentence."),
            GenreRankStep(2, "Unreliable Witness", "Wait—was the narrator lying the whole time?"),
            GenreRankStep(3, "Plot-Twist Collector", "No longer trusts any likable side character."),
            GenreRankStep(4, "Dialogue Connoisseur", "Highlights one-liners just to re-read them later."),
            GenreRankStep(5, "Slow-Burn Patient", "Happily waits 200 pages for the emotional payoff."),
            GenreRankStep(6, "Subtext Whisperer", "Knows the blue curtains are definitely a metaphor."),
            GenreRankStep(7, "Foreshadowing Radar", "Spotted Chekhov's gun before it was even loaded."),
            GenreRankStep(8, "World-Weary Critic", "Mentally edits pacing while still crying at the ending."),
            GenreRankStep(9, "Keeper of Imaginary Lives", "Still mourning fictional people from three books ago."),
            GenreRankStep(10, "Architect of Stories", "Lives a thousand lives before breakfast.")
        ),
        "non-fiction" to listOf(
            GenreRankStep(1, "Curious Dabbler", "Starts sentences with 'Actually, I just read…'"),
            GenreRankStep(2, "Margin-Note Scribbler", "Can't read a chapter without highlighting a stat."),
            GenreRankStep(3, "Cocktail-Party Fact Dropper", "Has a surprising anecdote for every topic."),
            GenreRankStep(4, "Myth Buster", "Politely ruins urban legends at dinner."),
            GenreRankStep(5, "Deep-Dive Researcher", "One book turned into a six-book rabbit hole."),
            GenreRankStep(6, "Bibliography Diver", "Reads the endnotes and appendices for fun."),
            GenreRankStep(7, "Cross-Reference Ninja", "Connects three unrelated books into one thesis."),
            GenreRankStep(8, "Synthesis Sage", "Turns 400 pages into three crystal-clear takeaways."),
            GenreRankStep(9, "Human Citation Engine", "Remembers the exact study and which chapter it was in."),
            GenreRankStep(10, "Walking Encyclopedia", "Friends stopped Googling and just ask you.")
        ),
        "biography & memoir" to listOf(
            GenreRankStep(1, "Polite Eavesdropper", "Just peeking into someone else's diary."),
            GenreRankStep(2, "Origin-Story Fan", "Always checks what they were doing at age 22."),
            GenreRankStep(3, "Backstage Regular", "Knows the messy first draft behind every legend."),
            GenreRankStep(4, "Letter-Archive Snooper", "Lives for passive-aggressive historical correspondence."),
            GenreRankStep(5, "Hindsight Critic", "Shouting 'Don't sign that deal!' at a 1920s mogul."),
            GenreRankStep(6, "Life-Story Confidant", "On a first-name basis with people you've never met."),
            GenreRankStep(7, "Context Collector", "Reads two rival biographies just to compare notes."),
            GenreRankStep(8, "Human-Nature Student", "Spots the exact turning point in anyone's career."),
            GenreRankStep(9, "Portrait Painter", "Sees the quirks, flaws, and genius all at once."),
            GenreRankStep(10, "Grand Biographer", "Has lived a dozen lifetimes from the comfort of an armchair.")
        ),
        "history" to listOf(
            GenreRankStep(1, "Timeline Tourist", "Wait, those two events happened at the SAME time?!"),
            GenreRankStep(2, "Map-Border Watcher", "Fascinated by empires that lasted twelve minutes."),
            GenreRankStep(3, "Armchair General", "Would definitely not have invaded in winter."),
            GenreRankStep(4, "A Long Time Ago…", "Treats ancient treaties like galactic senate drama."),
            GenreRankStep(5, "Primary-Source Detective", "Suspicious of any chronicler paid by the king."),
            GenreRankStep(6, "Empire-Fall Analyst", "Spots a doomed dynasty from two centuries away."),
            GenreRankStep(7, "Trade-Route Cartographer", "Knows it was always really about grain, salt, or spice."),
            GenreRankStep(8, "Siege & Logistics Nerd", "Amateurs talk tactics; you talk supply wagons."),
            GenreRankStep(9, "Grand Chronicler", "Connects the Bronze Age collapse to modern headlines."),
            GenreRankStep(10, "Keeper of the Archives", "Doomed to watch everyone else repeat it.")
        ),
        "science" to listOf(
            GenreRankStep(1, "Lab-Coat Enthusiast", "Nods confidently at quantum diagrams."),
            GenreRankStep(2, "Control-Group Stickler", "Immediately asks: 'What was the sample size?'"),
            GenreRankStep(3, "Peer-Reviewed Skeptic", "Correlation is not causation, thank you very much."),
            GenreRankStep(4, "Cosmic Gazer", "Casually experiencing existential awe before bed."),
            GenreRankStep(5, "Evolutionary Explainer", "Blames every modern quirk on the Pleistocene."),
            GenreRankStep(6, "Entropy Tamer", "Explains black holes using a napkin and a coffee mug."),
            GenreRankStep(7, "Particle Wrangler", "Comfortable with cats being both alive and dead."),
            GenreRankStep(8, "Systems Thinker", "Sees feedback loops in ecosystems, cells, and traffic."),
            GenreRankStep(9, "Paradigm Shifter", "Reads the methods section before trusting the headline."),
            GenreRankStep(10, "Mad-Genius Laureate", "Casually bends the laws of thermodynamics.")
        ),
        "philosophy" to listOf(
            GenreRankStep(1, "Cave-Wall Watcher", "Wait… are those just shadows?"),
            GenreRankStep(2, "Socratic Pest", "Answers simple questions with 'Define what you mean by…'"),
            GenreRankStep(3, "Trolley-Problem Overthinker", "Can't buy groceries without an ethical framework."),
            GenreRankStep(4, "Do or Do Not", "There is no skim—only mindful contemplation."),
            GenreRankStep(5, "Stoic in Traffic", "Accepts what cannot be controlled (mostly)."),
            GenreRankStep(6, "Journey Before Destination", "Spoken like a true Knight Radiant—and Aristotle."),
            GenreRankStep(7, "Existential Espresso Sipper", "Stares into the abyss; the abyss asks for a book rec."),
            GenreRankStep(8, "Dialectic Duelist", "Argues both sides of a debate before breakfast."),
            GenreRankStep(9, "First-Principles Sage", "Deconstructs assumptions down to bedrock."),
            GenreRankStep(10, "Bearded Oracle", "Answers every question with a much deeper question.")
        ),
        "psychology" to listOf(
            GenreRankStep(1, "Bias Spotter", "Just diagnosed yourself with three cognitive fallacies."),
            GenreRankStep(2, "Spren Observer", "Practically sees angerspren and gloryspren floating around people."),
            GenreRankStep(3, "Armchair Analyst", "Silently nodding: 'And how does that make you feel?'"),
            GenreRankStep(4, "Heuristics Hunter", "Catches System 1 jumping to conclusions in real time."),
            GenreRankStep(5, "Habit Whisperer", "Sees the cue-routine-reward loop behind every app."),
            GenreRankStep(6, "Memory Skeptic", "Knows eyewitness testimony is basically fan-fiction."),
            GenreRankStep(7, "Empathy Decoder", "Reads tone, subtext, and micro-expressions effortlessly."),
            GenreRankStep(8, "Cognitive Architect", "Designs own environment so willpower isn't even needed."),
            GenreRankStep(9, "Behaviorist Master", "Understands why people do the exact opposite of what they say."),
            GenreRankStep(10, "Mind-Palace Architect", "Reads the whole room before anyone speaks.")
        ),
        "business & economics" to listOf(
            GenreRankStep(1, "Lemonade-Stand Mogul", "Just discovered supply and demand."),
            GenreRankStep(2, "Sunk-Cost Dodger", "Finally stopped finishing terrible movies out of stubbornness."),
            GenreRankStep(3, "Moat Inspector", "Evaluates local coffee shops by unit economics."),
            GenreRankStep(4, "Trade-Federation Auditor", "Suspicious of any blockade's 'taxation' excuse."),
            GenreRankStep(5, "Incentive Detective", "Show me the incentive and I'll show you the outcome."),
            GenreRankStep(6, "Invisible-Hand Wrangler", "Dreams in compound interest and network effects."),
            GenreRankStep(7, "Highprince of Logistics", "Turns chaos into a clean Lean value stream."),
            GenreRankStep(8, "Strategy Architect", "Spots a commoditized business model from three slides away."),
            GenreRankStep(9, "Macro Forecaster", "Reads central-bank minutes like a thriller."),
            GenreRankStep(10, "Boardroom Oracle", "Spots a bubble three quarters before Wall Street.")
        ),
        "self-help" to listOf(
            GenreRankStep(1, "5-AM-Club Aspirant", "Bought the journal; starts Monday for real."),
            GenreRankStep(2, "Atomic Tweaker", "Aiming for 1% better (and 100% more reading)."),
            GenreRankStep(3, "Habit-Stacking Ninja", "Meditates while brushing teeth and making espresso."),
            GenreRankStep(4, "Deep-Work Defender", "Phone on Do Not Disturb; boundaries enforced."),
            GenreRankStep(5, "Friction Eliminator", "Moved the e-reader to the pillow and the remote away."),
            GenreRankStep(6, "Pomodoro Tactician", "Respects the 25-minute sprint—and the guilt-free break."),
            GenreRankStep(7, "Zen Productivity Monk", "Inbox zero, calendar calm, mind unbothered."),
            GenreRankStep(8, "Essentialist Editor", "Politely says 'no' to anything that isn't a 'hell yes.'"),
            GenreRankStep(9, "Systems Over Goals", "Stopped chasing hacks; built a life that runs smoothly."),
            GenreRankStep(10, "Enlightened Optimizer", "No longer needs self-help books (reads them anyway).")
        )
    )
}
