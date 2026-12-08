package com.andrei.epubsync

import com.andrei.epubsync.analytics.InsightsEngine
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.BookGenres
import com.andrei.epubsync.data.model.BookRatingTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class InsightsEngineUnitTest {

    @Test
    fun `streak, multi-device split, and font WPM experiment calculate accurately`() {
        val zone = ZoneOffset.UTC
        val day3 = LocalDate.of(2026, 11, 26)
        val day2 = day3.minusDays(1)
        val day1 = day3.minusDays(2)

        val books = listOf(
            BookEntity(
                bookHash = "b1",
                title = "The Dispossessed",
                author = "Ursula K. Le Guin",
                estimatedTotalWords = 120_000,
                isFinished = true,
                finishedYear = 2026,
                finishedAtEpochMs = day3.atStartOfDay(zone).toInstant().toEpochMilli(),
                addedAtEpochMs = 1_000L
            )
        )

        val sessions = listOf(
            ReadingSessionEntity(
                sessionId = "s1",
                bookHash = "b1",
                deviceId = "pixel",
                deviceLabel = "Google Pixel 11 Pro",
                startedAtEpochMs = day1.atTime(8, 30).toInstant(zone).toEpochMilli(),
                endedAtEpochMs = day1.atTime(9, 0).toInstant(zone).toEpochMilli(),
                activeDurationMs = 1_800_000L, // 30m
                startProgression = 0.0,
                endProgression = 0.075, // 9,000 words in 30m = 300 WPM
                fontFamily = "Literata",
                estimatedWordsRead = 9_000
            ),
            ReadingSessionEntity(
                sessionId = "s2",
                bookHash = "b1",
                deviceId = "fire",
                deviceLabel = "Amazon Fire Max 11",
                startedAtEpochMs = day2.atTime(21, 0).toInstant(zone).toEpochMilli(),
                endedAtEpochMs = day2.atTime(21, 30).toInstant(zone).toEpochMilli(),
                activeDurationMs = 1_800_000L, // 30m
                startProgression = 0.075,
                endProgression = 0.135, // 7,200 words in 30m = 240 WPM
                fontFamily = "Roboto Sans",
                estimatedWordsRead = 7_200
            ),
            ReadingSessionEntity(
                sessionId = "s3",
                bookHash = "b1",
                deviceId = "pixel",
                deviceLabel = "Google Pixel 11 Pro",
                startedAtEpochMs = day3.atTime(12, 0).toInstant(zone).toEpochMilli(),
                endedAtEpochMs = day3.atTime(12, 30).toInstant(zone).toEpochMilli(),
                activeDurationMs = 1_800_000L, // 30m
                startProgression = 0.135,
                endProgression = 0.210, // 9,000 words in 30m = 300 WPM
                fontFamily = "Literata",
                estimatedWordsRead = 9_000
            )
        )

        val nowMs = day3.atTime(18, 0).toInstant(zone).toEpochMilli()
        val summary = InsightsEngine.computeSummaryMetrics(books, sessions, nowEpochMs = nowMs, zoneId = zone)

        assertEquals(90L, summary.totalActiveMinutes)
        assertEquals(3, summary.currentStreakDays)
        assertEquals(1, summary.currentYearFinishedBooks)
        assertEquals(2, summary.deviceSplits.size)
        assertEquals(280, summary.globalAverageWpm)

        // Literata (300 WPM) should rank ahead of Roboto Sans (240 WPM)
        assertEquals(2, summary.fontStats.size)
        assertEquals("Literata", summary.fontStats[0].fontLabel)
        assertEquals(300, summary.fontStats[0].wordsPerMinute)
        assertEquals("Roboto Sans", summary.fontStats[1].fontLabel)
        assertEquals(240, summary.fontStats[1].wordsPerMinute)

        val badges = InsightsEngine.computeAchievements(books, sessions, zoneId = zone)
        assertTrue(badges.first { it.id == "cross_screen" }.unlocked)
        assertTrue(badges.first { it.id == "first_finish" }.unlocked)
    }

    @Test
    fun `computeGenreStats aggregates counts, finished books, and active minutes per genre`() {
        val books = listOf(
            BookEntity(
                bookHash = "b1",
                title = "Dune",
                isFinished = true,
                finishedYear = 2025,
                genresJson = BookGenres.encodeGenres(listOf("Sci-Fi", "Classics")),
                addedAtEpochMs = 1_000L
            ),
            BookEntity(
                bookHash = "b2",
                title = "Hyperion",
                isFinished = false,
                genresJson = BookGenres.encodeGenres(listOf("Sci-Fi")),
                addedAtEpochMs = 1_000L
            ),
            BookEntity(
                bookHash = "b3",
                title = "Meditations",
                isFinished = true,
                finishedYear = 2024,
                genresJson = BookGenres.encodeGenres(listOf("Philosophy")),
                addedAtEpochMs = 1_000L
            )
        )
        val sessions = listOf(
            ReadingSessionEntity(
                sessionId = "s1",
                bookHash = "b1",
                deviceId = "pixel",
                deviceLabel = "Pixel",
                startedAtEpochMs = 10_000L,
                endedAtEpochMs = 20_000L,
                activeDurationMs = 1_200_000L, // 20m
                startProgression = 0.0,
                endProgression = 0.1
            ),
            ReadingSessionEntity(
                sessionId = "s2",
                bookHash = "b2",
                deviceId = "pixel",
                deviceLabel = "Pixel",
                startedAtEpochMs = 30_000L,
                endedAtEpochMs = 40_000L,
                activeDurationMs = 600_000L, // 10m
                startProgression = 0.0,
                endProgression = 0.05
            )
        )

        val stats = InsightsEngine.computeGenreStats(books, sessions)
        assertEquals(3, stats.size)
        assertEquals("Sci-Fi", stats[0].genre)
        assertEquals(2, stats[0].bookCount)
        assertEquals(1, stats[0].finishedCount)
        assertEquals(30L, stats[0].activeMinutes)
        assertEquals(1.0f, stats[0].shareFraction, 0.001f)

        val csv = InsightsEngine.buildSessionsCsv(books, sessions)
        assertTrue(csv.lines().first().contains(",genres,rating,is_dnf,rating_tags,"))
        assertTrue(csv.contains("Sci-Fi; Classics"))
    }

    @Test
    fun `computeTasteProfile aggregates star distribution, positive vs friction tags, top genres, authors, and DNF rate`() {
        val books = listOf(
            BookEntity(
                bookHash = "b1",
                title = "Dune",
                author = "Frank Herbert",
                isFinished = true,
                finishedYear = 2025,
                genresJson = BookGenres.encodeGenres(listOf("Sci-Fi", "Classics")),
                rating = 5,
                ratedAtEpochMs = 2_000L,
                ratingTagsJson = BookRatingTags.encodeTags(listOf("Rich worldbuilding", "Page-turner")),
                addedAtEpochMs = 1_000L
            ),
            BookEntity(
                bookHash = "b2",
                title = "Dune Messiah",
                author = "Frank Herbert",
                isFinished = true,
                finishedYear = 2026,
                genresJson = BookGenres.encodeGenres(listOf("Sci-Fi")),
                rating = 4,
                ratedAtEpochMs = 3_000L,
                ratingTagsJson = BookRatingTags.encodeTags(listOf("Rich worldbuilding", "Thought-provoking")),
                addedAtEpochMs = 1_000L
            ),
            BookEntity(
                bookHash = "b3",
                title = "Unfinished Slog",
                author = "Slow Writer",
                isFinished = false,
                isDnf = true,
                dnfAtEpochMs = 4_000L,
                genresJson = BookGenres.encodeGenres(listOf("Fantasy")),
                rating = 2,
                ratedAtEpochMs = 4_000L,
                ratingTagsJson = BookRatingTags.encodeTags(listOf("Slow pace", "Not my vibe")),
                addedAtEpochMs = 1_000L
            ),
            BookEntity(
                bookHash = "b4",
                title = "Unrated Finished Book",
                author = "Unknown",
                isFinished = true,
                finishedYear = 2026,
                genresJson = BookGenres.encodeGenres(listOf("Fantasy")),
                addedAtEpochMs = 1_000L
            )
        )

        val taste = InsightsEngine.computeTasteProfile(books)
        assertTrue(taste.hasAnySignal)
        assertEquals(3, taste.ratedCount)
        assertEquals(11.0 / 3.0, taste.averageRating!!, 0.001)
        assertEquals(2, taste.favoritesCount)
        assertEquals(1, taste.fiveStarCount)
        assertEquals(3, taste.finishedCount)
        assertEquals(1, taste.dnfCount)
        assertEquals(1, taste.unratedFinishedCount)
        assertEquals(0.75f, taste.completionRate!!, 0.001f)

        // Histogram is ordered 5 down to 1
        assertEquals(listOf(5, 4, 3, 2, 1), taste.ratingDistribution.map { it.stars })
        assertEquals(1, taste.ratingDistribution.first { it.stars == 5 }.count)
        assertEquals(0, taste.ratingDistribution.first { it.stars == 3 }.count)

        // Positive vs friction tags separated and counted accurately
        assertEquals("Rich worldbuilding", taste.topPositiveTags.first().tag)
        assertEquals(2, taste.topPositiveTags.first().count)
        assertEquals(4.5, taste.topPositiveTags.first().averageRating!!, 0.001)
        assertEquals(2, taste.topFrictionTags.size)
        assertTrue(taste.topFrictionTags.all { it.dnfCount == 1 })

        // Top genres & authors
        assertEquals("Classics", taste.topRatedGenres[0].genre)
        assertEquals(5.0, taste.topRatedGenres[0].averageRating!!, 0.001)
        assertEquals("Sci-Fi", taste.topRatedGenres[1].genre)
        assertEquals(4.5, taste.topRatedGenres[1].averageRating!!, 0.001)
        assertEquals("Frank Herbert", taste.topRatedAuthors[0].author)
        assertEquals(4.5, taste.topRatedAuthors[0].averageRating, 0.001)
        assertEquals(2, taste.topRatedAuthors[0].ratedCount)

        // DNF list
        assertEquals(listOf("b3"), taste.dnfBooks.map { it.bookHash })
        assertFalse(taste.topRatedAuthors.any { it.author.equals("Unknown", ignoreCase = true) })
    }
}
