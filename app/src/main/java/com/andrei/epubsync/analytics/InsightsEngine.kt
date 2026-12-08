package com.andrei.epubsync.analytics

import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.BookRatingTags
import com.andrei.epubsync.data.model.genreList
import com.andrei.epubsync.data.model.ratingTagList
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

data class YearlyReadGroup(
    val year: Int,
    val books: List<BookEntity>
)

data class GenreStat(
    val genre: String,
    val bookCount: Int,
    val finishedCount: Int,
    val activeMinutes: Long,
    val shareFraction: Float
)

data class DeviceUsageSplit(
    val deviceLabel: String,
    val activeMinutes: Long,
    val sessionCount: Int,
    val shareFraction: Float
)

data class FontSpeedStat(
    val fontLabel: String,
    val wordsPerMinute: Int,
    val activeMinutes: Long,
    val sessionCount: Int,
    val totalWordsRead: Int
)

data class ReadingSummaryMetrics(
    val totalActiveMinutes: Long,
    val last7DaysActiveMinutes: Long,
    val globalAverageWpm: Int?,
    val totalFinishedBooks: Int,
    val currentYearFinishedBooks: Int,
    val distinctActiveDays: Int,
    val currentStreakDays: Int,
    val deviceSplits: List<DeviceUsageSplit>,
    val fontStats: List<FontSpeedStat>
)

data class AchievementItem(
    val id: String,
    val title: String,
    val description: String,
    val unlocked: Boolean,
    val progressLabel: String
)

data class RatingBucket(
    val stars: Int,
    val count: Int,
    val shareFraction: Float
)

data class TagSignalStat(
    val tag: String,
    val isPositive: Boolean,
    val count: Int,
    val averageRating: Double?,
    val dnfCount: Int
)

data class GenreTasteStat(
    val genre: String,
    val ratedCount: Int,
    val averageRating: Double?,
    val finishedCount: Int,
    val dnfCount: Int,
    val completionRate: Float?
)

data class AuthorTasteStat(
    val author: String,
    val ratedCount: Int,
    val averageRating: Double,
    val finishedCount: Int,
    val dnfCount: Int
)

data class TasteProfileMetrics(
    val ratedCount: Int,
    val averageRating: Double?,
    val favoritesCount: Int,
    val fiveStarCount: Int,
    val finishedCount: Int,
    val dnfCount: Int,
    val unratedFinishedCount: Int,
    val completionRate: Float?,
    val ratingDistribution: List<RatingBucket>,
    val topPositiveTags: List<TagSignalStat>,
    val topFrictionTags: List<TagSignalStat>,
    val topRatedGenres: List<GenreTasteStat>,
    val topRatedAuthors: List<AuthorTasteStat>,
    val dnfBooks: List<BookEntity>
) {
    val hasAnySignal: Boolean
        get() = ratedCount > 0 || dnfCount > 0 || topPositiveTags.isNotEmpty() || topFrictionTags.isNotEmpty()
}

object InsightsEngine {

    fun computeSummaryMetrics(
        books: List<BookEntity>,
        sessions: List<ReadingSessionEntity>,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReadingSummaryMetrics {
        val booksByHash = books.associateBy { it.bookHash }
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val currentYear = today.year
        val sevenDaysCutoffMs = nowEpochMs - 7L * 24L * 3_600_000L

        val totalMs = sessions.sumOf { it.activeDurationMs }
        val last7Ms = sessions.filter { it.startedAtEpochMs >= sevenDaysCutoffMs }.sumOf { it.activeDurationMs }

        val finishedBooks = books.filter { it.isFinished }
        val currentYearFinished = finishedBooks.count { book ->
            val y = book.finishedYear ?: book.finishedAtEpochMs?.let {
                Instant.ofEpochMilli(it).atZone(zoneId).year
            }
            y == currentYear
        }

        val activeDates = sessions.map {
            Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zoneId).toLocalDate()
        }.toSet()

        val streak = computeCurrentStreak(activeDates, today)

        val splits = sessions
            .groupBy { it.deviceLabel.ifBlank { it.deviceId } }
            .map { (label, list) ->
                val mins = list.sumOf { it.activeDurationMs } / 60_000L
                DeviceUsageSplit(
                    deviceLabel = label,
                    activeMinutes = mins,
                    sessionCount = list.size,
                    shareFraction = (list.sumOf { it.activeDurationMs }.toDouble() / totalMs.coerceAtLeast(1L).toDouble())
                        .toFloat()
                        .coerceIn(0f, 1f)
                )
            }
            .sortedByDescending { it.activeMinutes }

        // Resolve words read per session (using session.estimatedWordsRead, or deriving from book.estimatedTotalWords)
        fun wordsForSession(s: ReadingSessionEntity): Int? {
            if (s.estimatedWordsRead != null && s.estimatedWordsRead > 0) return s.estimatedWordsRead
            val bookWords = booksByHash[s.bookHash]?.estimatedTotalWords ?: return null
            val delta = (s.endProgression - s.startProgression).coerceAtLeast(0.0)
            return (delta * bookWords).toInt().takeIf { it > 0 }
        }

        val validWpmSessions = sessions.mapNotNull { s ->
            val w = wordsForSession(s)
            if (w != null && w >= 10 && s.activeDurationMs >= 15_000L) {
                val sessionWpm = w / (s.activeDurationMs / 60_000.0)
                if (sessionWpm in 50.0..1200.0) s to w else null
            } else {
                null
            }
        }

        val globalWpm = if (validWpmSessions.sumOf { it.first.activeDurationMs } >= 30_000L) {
            val wSum = validWpmSessions.sumOf { it.second }
            val mSum = validWpmSessions.sumOf { it.first.activeDurationMs } / 60_000.0
            (wSum / mSum).toInt().coerceIn(60, 900)
        } else {
            null
        }

        val fontStats = validWpmSessions
            .filter { !it.first.fontFamily.isNullOrBlank() }
            .groupBy { it.first.fontFamily!! }
            .mapNotNull { (font, pairs) ->
                val durMs = pairs.sumOf { it.first.activeDurationMs }
                val words = pairs.sumOf { it.second }
                if (durMs < 15_000L || words < 15) null
                else FontSpeedStat(
                    fontLabel = font,
                    wordsPerMinute = (words / (durMs / 60_000.0)).toInt().coerceIn(60, 900),
                    activeMinutes = durMs / 60_000L,
                    sessionCount = pairs.size,
                    totalWordsRead = words
                )
            }
            .sortedByDescending { it.wordsPerMinute }

        return ReadingSummaryMetrics(
            totalActiveMinutes = totalMs / 60_000L,
            last7DaysActiveMinutes = last7Ms / 60_000L,
            globalAverageWpm = globalWpm,
            totalFinishedBooks = finishedBooks.size,
            currentYearFinishedBooks = currentYearFinished,
            distinctActiveDays = activeDates.size,
            currentStreakDays = streak,
            deviceSplits = if (sessions.isEmpty()) emptyList() else splits,
            fontStats = fontStats
        )
    }

    internal fun computeCurrentStreak(activeDates: Set<LocalDate>, today: LocalDate): Int {
        if (activeDates.isEmpty()) return 0
        var cursor = when {
            today in activeDates -> today
            today.minusDays(1) in activeDates -> today.minusDays(1)
            else -> return 0
        }
        var count = 0
        while (cursor in activeDates) {
            count++
            cursor = cursor.minusDays(1)
        }
        return count
    }

    fun groupFinishedBooksByYear(
        books: List<BookEntity>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<YearlyReadGroup> {
        val finished = books.filter { it.isFinished }
        val byYear = finished.groupBy { book ->
            book.finishedYear ?: book.finishedAtEpochMs?.let {
                Instant.ofEpochMilli(it).atZone(zoneId).year
            } ?: 0
        }
        return byYear.entries
            .sortedByDescending { it.key }
            .map { (year, items) ->
                YearlyReadGroup(
                    year = year,
                    books = items.sortedByDescending { it.finishedAtEpochMs ?: 0L }
                )
            }
    }

    fun computeGenreStats(
        books: List<BookEntity>,
        sessions: List<ReadingSessionEntity>
    ): List<GenreStat> {
        val activeMsByBook = sessions
            .groupBy { it.bookHash }
            .mapValues { (_, list) -> list.sumOf { it.activeDurationMs } }

        data class Acc(
            val label: String,
            var books: Int = 0,
            var finished: Int = 0,
            var activeMs: Long = 0L
        )

        val byKey = LinkedHashMap<String, Acc>()
        for (book in books) {
            val genres = book.genreList()
            if (genres.isEmpty()) continue
            val bookMs = activeMsByBook[book.bookHash] ?: 0L
            for (g in genres) {
                val key = g.lowercase()
                val acc = byKey.getOrPut(key) { Acc(label = g) }
                acc.books++
                if (book.isFinished) acc.finished++
                acc.activeMs += bookMs
            }
        }

        if (byKey.isEmpty()) return emptyList()
        val maxBooks = byKey.values.maxOf { it.books }.coerceAtLeast(1)

        return byKey.values
            .sortedWith(
                compareByDescending<Acc> { it.books }
                    .thenByDescending { it.finished }
                    .thenByDescending { it.activeMs }
                    .thenBy { it.label.lowercase() }
            )
            .map { acc ->
                GenreStat(
                    genre = acc.label,
                    bookCount = acc.books,
                    finishedCount = acc.finished,
                    activeMinutes = acc.activeMs / 60_000L,
                    shareFraction = (acc.books.toFloat() / maxBooks.toFloat()).coerceIn(0f, 1f)
                )
            }
    }

    fun computeAchievements(
        books: List<BookEntity>,
        sessions: List<ReadingSessionEntity>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<AchievementItem> {
        val finishedCount = books.count { it.isFinished }
        val distinctDevices = sessions.map { it.deviceId }.distinct().size
        val activeDays = sessions.map {
            Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zoneId).toLocalDate()
        }.distinct().size
        val totalMinutes = sessions.sumOf { it.activeDurationMs } / 60_000L

        return listOf(
            AchievementItem(
                id = "first_finish",
                title = "Cover to Cover",
                description = "Finish your first book in the library.",
                unlocked = finishedCount >= 1,
                progressLabel = "${finishedCount.coerceAtMost(1)} / 1"
            ),
            AchievementItem(
                id = "cross_screen",
                title = "Two-Screen Reader",
                description = "Log synced reading sessions across 2+ devices.",
                unlocked = distinctDevices >= 2,
                progressLabel = "${distinctDevices.coerceAtMost(2)} / 2 devices"
            ),
            AchievementItem(
                id = "steady_habit",
                title = "Steady Habit",
                description = "Read on 14 distinct days.",
                unlocked = activeDays >= 14,
                progressLabel = "${activeDays.coerceAtMost(14)} / 14 days"
            ),
            AchievementItem(
                id = "deep_focus",
                title = "Deep Focus",
                description = "Accumulate 10 hours (600 min) of active reading.",
                unlocked = totalMinutes >= 600L,
                progressLabel = "$totalMinutes / 600 min"
            ),
            AchievementItem(
                id = "ten_books",
                title = "Shelf Momentum",
                description = "Complete 10 books across your reading log.",
                unlocked = finishedCount >= 10,
                progressLabel = "$finishedCount / 10"
            )
        )
    }

    fun computeTasteProfile(books: List<BookEntity>): TasteProfileMetrics {
        val finishedBooks = books.filter { it.isFinished }
        val dnfBooks = books
            .filter { !it.isFinished && it.isDnf }
            .sortedByDescending { it.dnfAtEpochMs ?: it.updatedAtEpochMs }

        val ratedBooks = books.mapNotNull { b ->
            val r = BookRatingTags.normalizeRating(b.rating) ?: return@mapNotNull null
            b to r
        }

        val ratedCount = ratedBooks.size
        val averageRating = if (ratedCount > 0) {
            ratedBooks.sumOf { it.second }.toDouble() / ratedCount.toDouble()
        } else {
            null
        }
        val favoritesCount = ratedBooks.count { it.second >= 4 }
        val fiveStarCount = ratedBooks.count { it.second == 5 }
        val unratedFinishedCount = finishedBooks.count { BookRatingTags.normalizeRating(it.rating) == null }

        val decidedCount = finishedBooks.size + dnfBooks.size
        val completionRate = if (decidedCount > 0) {
            (finishedBooks.size.toFloat() / decidedCount.toFloat()).coerceIn(0f, 1f)
        } else {
            null
        }

        val countByStar = ratedBooks.groupingBy { it.second }.eachCount()
        val maxStarCount = (1..5).maxOfOrNull { countByStar[it] ?: 0 }?.coerceAtLeast(1) ?: 1
        val ratingDistribution = (5 downTo 1).map { star ->
            val c = countByStar[star] ?: 0
            RatingBucket(
                stars = star,
                count = c,
                shareFraction = (c.toFloat() / maxStarCount.toFloat()).coerceIn(0f, 1f)
            )
        }

        data class TagAcc(
            val tag: String,
            val isPositive: Boolean,
            var count: Int = 0,
            var ratingSum: Int = 0,
            var ratingCount: Int = 0,
            var dnfCount: Int = 0
        )

        val tagAccByLower = LinkedHashMap<String, TagAcc>()
        for (book in books) {
            val tags = book.ratingTagList()
            if (tags.isEmpty()) continue
            val rating = BookRatingTags.normalizeRating(book.rating)
            val isDnf = !book.isFinished && book.isDnf
            for (tag in tags) {
                val key = tag.lowercase()
                val acc = tagAccByLower.getOrPut(key) {
                    TagAcc(tag = tag, isPositive = BookRatingTags.isPositive(tag))
                }
                acc.count++
                if (rating != null) {
                    acc.ratingSum += rating
                    acc.ratingCount++
                }
                if (isDnf) acc.dnfCount++
            }
        }

        val allTagStats = tagAccByLower.values
            .map { acc ->
                TagSignalStat(
                    tag = acc.tag,
                    isPositive = acc.isPositive,
                    count = acc.count,
                    averageRating = if (acc.ratingCount > 0) acc.ratingSum.toDouble() / acc.ratingCount else null,
                    dnfCount = acc.dnfCount
                )
            }
            .sortedWith(
                compareByDescending<TagSignalStat> { it.count }
                    .thenByDescending { it.averageRating ?: 0.0 }
                    .thenBy { it.tag.lowercase() }
            )

        val topPositiveTags = allTagStats.filter { it.isPositive }
        val topFrictionTags = allTagStats.filter { !it.isPositive }

        data class GenreAcc(
            val label: String,
            var ratingSum: Int = 0,
            var ratedCount: Int = 0,
            var finishedCount: Int = 0,
            var dnfCount: Int = 0
        )

        val genreAccByLower = LinkedHashMap<String, GenreAcc>()
        for (book in books) {
            val genres = book.genreList()
            if (genres.isEmpty()) continue
            val rating = BookRatingTags.normalizeRating(book.rating)
            val isDnf = !book.isFinished && book.isDnf
            for (g in genres) {
                val key = g.lowercase()
                val acc = genreAccByLower.getOrPut(key) { GenreAcc(label = g) }
                if (rating != null) {
                    acc.ratingSum += rating
                    acc.ratedCount++
                }
                if (book.isFinished) acc.finishedCount++
                if (isDnf) acc.dnfCount++
            }
        }

        val topRatedGenres = genreAccByLower.values
            .filter { it.ratedCount > 0 || it.dnfCount > 0 }
            .map { acc ->
                val decided = acc.finishedCount + acc.dnfCount
                GenreTasteStat(
                    genre = acc.label,
                    ratedCount = acc.ratedCount,
                    averageRating = if (acc.ratedCount > 0) acc.ratingSum.toDouble() / acc.ratedCount else null,
                    finishedCount = acc.finishedCount,
                    dnfCount = acc.dnfCount,
                    completionRate = if (decided > 0) acc.finishedCount.toFloat() / decided.toFloat() else null
                )
            }
            .sortedWith(
                compareByDescending<GenreTasteStat> { it.averageRating ?: -1.0 }
                    .thenByDescending { it.ratedCount }
                    .thenByDescending { it.finishedCount }
                    .thenBy { it.genre.lowercase() }
            )

        data class AuthorAcc(
            val label: String,
            var ratingSum: Int = 0,
            var ratedCount: Int = 0,
            var finishedCount: Int = 0,
            var dnfCount: Int = 0
        )

        val authorAccByLower = LinkedHashMap<String, AuthorAcc>()
        for (book in books) {
            val author = book.author?.trim()?.takeIf {
                it.isNotBlank() && !it.equals("unknown", ignoreCase = true) && !it.equals("unknown author", ignoreCase = true)
            } ?: continue
            val rating = BookRatingTags.normalizeRating(book.rating)
            val isDnf = !book.isFinished && book.isDnf
            val key = author.lowercase()
            val acc = authorAccByLower.getOrPut(key) { AuthorAcc(label = author) }
            if (rating != null) {
                acc.ratingSum += rating
                acc.ratedCount++
            }
            if (book.isFinished) acc.finishedCount++
            if (isDnf) acc.dnfCount++
        }

        val topRatedAuthors = authorAccByLower.values
            .filter { it.ratedCount > 0 }
            .map { acc ->
                AuthorTasteStat(
                    author = acc.label,
                    ratedCount = acc.ratedCount,
                    averageRating = acc.ratingSum.toDouble() / acc.ratedCount,
                    finishedCount = acc.finishedCount,
                    dnfCount = acc.dnfCount
                )
            }
            .sortedWith(
                compareByDescending<AuthorTasteStat> { it.averageRating }
                    .thenByDescending { it.ratedCount }
                    .thenByDescending { it.finishedCount }
                    .thenBy { it.author.lowercase() }
            )

        return TasteProfileMetrics(
            ratedCount = ratedCount,
            averageRating = averageRating,
            favoritesCount = favoritesCount,
            fiveStarCount = fiveStarCount,
            finishedCount = finishedBooks.size,
            dnfCount = dnfBooks.size,
            unratedFinishedCount = unratedFinishedCount,
            completionRate = completionRate,
            ratingDistribution = ratingDistribution,
            topPositiveTags = topPositiveTags,
            topFrictionTags = topFrictionTags,
            topRatedGenres = topRatedGenres,
            topRatedAuthors = topRatedAuthors,
            dnfBooks = dnfBooks
        )
    }

    fun buildSessionsCsv(
        books: List<BookEntity>,
        sessions: List<ReadingSessionEntity>
    ): String {
        val booksByHash = books.associateBy { it.bookHash }
        val header = "session_id,book_title,author,genres,rating,is_dnf,rating_tags,device,font_family,started_iso,active_seconds,estimated_words,start_pct,end_pct"
        val rows = sessions.sortedByDescending { it.startedAtEpochMs }.map { s ->
            val book = booksByHash[s.bookHash]
            val title = csvEscape(book?.title ?: s.bookHash.take(10))
            val author = csvEscape(book?.author ?: "")
            val genres = csvEscape(book?.genreList()?.joinToString("; ") ?: "")
            val rating = book?.rating?.let { BookRatingTags.normalizeRating(it)?.toString() } ?: ""
            val isDnf = if (book != null && !book.isFinished && book.isDnf) "true" else "false"
            val ratingTags = csvEscape(book?.ratingTagList()?.joinToString("; ") ?: "")
            val device = csvEscape(s.deviceLabel)
            val font = csvEscape(s.fontFamily ?: "")
            val iso = Instant.ofEpochMilli(s.startedAtEpochMs).toString()
            val secs = s.activeDurationMs / 1000L
            val words = s.estimatedWordsRead?.toString() ?: ""
            val startPct = "%.2f".format(s.startProgression * 100.0)
            val endPct = "%.2f".format(s.endProgression * 100.0)
            "${s.sessionId},$title,$author,$genres,$rating,$isDnf,$ratingTags,$device,$font,$iso,$secs,$words,$startPct,$endPct"
        }
        return (listOf(header) + rows).joinToString("\n")
    }

    private fun csvEscape(raw: String): String {
        val cleaned = raw.replace("\"", "\"\"")
        return if (cleaned.contains(',') || cleaned.contains('"') || cleaned.contains('\n')) {
            "\"$cleaned\""
        } else {
            cleaned
        }
    }
}
