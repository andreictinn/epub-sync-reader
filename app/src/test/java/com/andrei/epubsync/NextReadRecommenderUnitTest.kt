package com.andrei.epubsync

import com.andrei.epubsync.analytics.InsightsEngine
import com.andrei.epubsync.analytics.NextReadRecommender
import com.andrei.epubsync.analytics.ReadLengthPreference
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.BookGenres
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class NextReadRecommenderUnitTest {

    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 9)
    private val nowMs = today.atTime(20, 0).toInstant(zone).toEpochMilli()

    @Test
    fun `prioritizes unread books matching 5-star genre and favorite author over DNF author`() {
        val finishedFav = BookEntity(
            bookHash = "fin1",
            title = "Project Hail Mary",
            author = "Andy Weir",
            localUri = "file:///fin1.epub",
            isFinished = true,
            rating = 5,
            genresJson = BookGenres.encodeGenres(listOf("Sci-Fi")),
            estimatedTotalWords = 100_000,
            addedAtEpochMs = nowMs
        )
        val dnfBook = BookEntity(
            bookHash = "dnf1",
            title = "Slow Slog",
            author = "Dull Author",
            localUri = "file:///dnf1.epub",
            isDnf = true,
            genresJson = BookGenres.encodeGenres(listOf("History")),
            estimatedTotalWords = 90_000,
            addedAtEpochMs = nowMs
        )
        val unreadMatch = BookEntity(
            bookHash = "u1",
            title = "The Martian",
            author = "Andy Weir",
            localUri = "file:///u1.epub",
            genresJson = BookGenres.encodeGenres(listOf("Sci-Fi")),
            estimatedTotalWords = 60_000,
            addedAtEpochMs = nowMs
        )
        val unreadOther = BookEntity(
            bookHash = "u2",
            title = "Another Slog",
            author = "Dull Author",
            localUri = "file:///u2.epub",
            genresJson = BookGenres.encodeGenres(listOf("History")),
            estimatedTotalWords = 60_000,
            addedAtEpochMs = nowMs
        )

        val allBooks = listOf(finishedFav, dnfBook, unreadMatch, unreadOther)
        val sessions = listOf(
            ReadingSessionEntity(
                sessionId = "s1",
                bookHash = "fin1",
                deviceId = "d1",
                deviceLabel = "Honor Pad",
                startedAtEpochMs = nowMs - 86_400_000L,
                endedAtEpochMs = nowMs - 86_400_000L + 1_800_000L,
                activeDurationMs = 1_800_000L,
                startProgression = 0.0,
                endProgression = 0.1,
                estimatedWordsRead = 7500 // 250 WPM
            )
        )

        val taste = InsightsEngine.computeTasteProfile(allBooks)
        val recs = NextReadRecommender.recommend(
            books = allBooks,
            positionsByHash = emptyMap(),
            sessions = sessions,
            tasteProfile = taste,
            lengthPreference = ReadLengthPreference.ANY,
            currentDeviceLabel = "Honor Pad",
            nowEpochMs = nowMs,
            zoneId = zone
        )

        assertEquals(2, recs.size)
        assertEquals("u1", recs.first().book.bookHash)
        assertTrue(recs.first().reasons.any { it.contains("Sci-Fi") })
        assertTrue(recs.first().reasons.any { it.contains("Favorite author") })
    }

    @Test
    fun `filters by short vs epic length preference using personalized pace`() {
        val shortBook = BookEntity(
            bookHash = "short",
            title = "Novella",
            localUri = "file:///short.epub",
            estimatedTotalWords = 30_000, // 120 min @ 250 WPM = 2h (< 4h)
            addedAtEpochMs = nowMs
        )
        val epicBook = BookEntity(
            bookHash = "epic",
            title = "Stormlight Tome",
            localUri = "file:///epic.epub",
            estimatedTotalWords = 200_000, // 800 min @ 250 WPM = 13.3h (8h+)
            addedAtEpochMs = nowMs
        )
        val allBooks = listOf(shortBook, epicBook)
        val sessions = listOf(
            ReadingSessionEntity(
                sessionId = "s1",
                bookHash = "x",
                deviceId = "d1",
                deviceLabel = "Honor Pad",
                startedAtEpochMs = nowMs - 86_400_000L,
                endedAtEpochMs = nowMs - 86_400_000L + 1_200_000L,
                activeDurationMs = 1_200_000L,
                startProgression = 0.0,
                endProgression = 0.1,
                estimatedWordsRead = 5000 // 250 WPM
            )
        )
        val taste = InsightsEngine.computeTasteProfile(allBooks)

        val shortRecs = NextReadRecommender.recommend(
            books = allBooks,
            positionsByHash = emptyMap(),
            sessions = sessions,
            tasteProfile = taste,
            lengthPreference = ReadLengthPreference.SHORT,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertEquals(listOf("short"), shortRecs.map { it.book.bookHash })

        val epicRecs = NextReadRecommender.recommend(
            books = allBooks,
            positionsByHash = emptyMap(),
            sessions = sessions,
            tasteProfile = taste,
            lengthPreference = ReadLengthPreference.EPIC,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertEquals(listOf("epic"), epicRecs.map { it.book.bookHash })
    }
}
