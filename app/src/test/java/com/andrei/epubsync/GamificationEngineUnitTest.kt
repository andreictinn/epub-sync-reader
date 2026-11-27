package com.andrei.epubsync

import com.andrei.epubsync.analytics.GamificationEngine
import com.andrei.epubsync.data.db.AnnotationEntity
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.BookGenres
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class GamificationEngineUnitTest {

    @Test
    fun `270 backfilled books land in veteran range with plenty of runway to Level 100`() {
        val genresCycle = listOf(
            "Fantasy", "Fantasy", "Fantasy", // ~81 Fantasy books -> Lv 9-10 check
            "Sci-Fi", "Sci-Fi",              // ~54 Sci-Fi books
            "History",
            "Philosophy",
            "Psychology",
            "Business & Economics",
            "Classics"
        )
        val books = (1..270).map { i ->
            BookEntity(
                bookHash = "book_$i",
                title = "Book $i",
                author = "Author ${i % 40}",
                estimatedTotalWords = 100_000,
                isFinished = true,
                finishedYear = 2020 + (i % 6),
                genresJson = BookGenres.encodeGenres(listOf(genresCycle[i % genresCycle.size])),
                addedAtEpochMs = i * 1_000L
            )
        }

        val snap = GamificationEngine.computeSnapshot(books = books, sessions = emptyList())

        // 270 books * 200 XP (~54,000) + retroactive badges (~2,500) -> ~Level 34 (right on the cusp of Archivist!)
        assertTrue("Expected veteran level 30..42, got ${snap.profile.level}", snap.profile.level in 30..42)
        assertTrue(
            "Expected Scholar or Archivist rank, got ${snap.profile.rankTitle}",
            snap.profile.rankTitle in setOf("Scholar", "Archivist")
        )

        // Fantasy (~81 books * 100 GXP = 8100 GXP) reaches Lv 10 ("Herald of the Valar")
        val fantasy = snap.genreMasteries.first { it.genre == "Fantasy" }
        assertEquals(10, fantasy.level)
        assertEquals("Herald of the Valar", fantasy.currentRankTitle)

        // Sci-Fi (~54 books * 100 GXP = 5400 GXP) lands at Lv 8 ("Holocron Scholar") with 2 levels left
        val sciFi = snap.genreMasteries.first { it.genre == "Sci-Fi" }
        assertEquals(8, sciFi.level)
        assertEquals("Holocron Scholar", sciFi.currentRankTitle)

        // Combos should unlock retroactively!
        assertTrue(snap.achievements.first { it.id == "combo_journey_before_destination" }.unlocked)
        assertTrue(snap.achievements.first { it.id == "combo_galaxy_far_away" }.unlocked)
        assertTrue(snap.achievements.first { it.id == "combo_renaissance_soul" }.unlocked)
    }

    @Test
    fun `live reading sessions, highlights, cross-screen relays, and custom genre ladder work accurately`() {
        val zone = ZoneOffset.UTC
        val day = LocalDate.of(2026, 11, 26)

        val books = listOf(
            BookEntity(
                bookHash = "oathbringer",
                title = "Oathbringer",
                author = "Brandon Sanderson",
                estimatedTotalWords = 454_000,
                isFinished = true,
                finishedYear = 2026,
                genresJson = BookGenres.encodeGenres(listOf("Fantasy", "Cooking")),
                addedAtEpochMs = 1_000L
            )
        )

        val sessions = listOf(
            ReadingSessionEntity(
                sessionId = "s1",
                bookHash = "oathbringer",
                deviceId = "pixel",
                deviceLabel = "Pixel 11 Pro",
                startedAtEpochMs = day.atTime(23, 0).toInstant(zone).toEpochMilli(),
                endedAtEpochMs = day.atTime(23, 45).toInstant(zone).toEpochMilli(),
                activeDurationMs = 45 * 60_000L, // 45m -> 90 active XP
                startProgression = 0.0,
                endProgression = 0.05,
                fontFamily = "Literata",
                estimatedWordsRead = 12_000 // <= 400 WPM cap (18,000 max) -> 12,000 / 250 = 48 word XP
            ),
            ReadingSessionEntity(
                sessionId = "s2",
                bookHash = "oathbringer",
                deviceId = "fire",
                deviceLabel = "Fire Max 11",
                startedAtEpochMs = day.plusDays(1).atTime(7, 30).toInstant(zone).toEpochMilli(),
                endedAtEpochMs = day.plusDays(1).atTime(8, 30).toInstant(zone).toEpochMilli(),
                activeDurationMs = 60 * 60_000L, // 60m -> 120 active XP
                startProgression = 0.05,
                endProgression = 0.10,
                fontFamily = "Atkinson",
                estimatedWordsRead = 15_000 // 60 word XP
            )
        )

        val annotations = listOf(
            AnnotationEntity(
                annotationId = "a1",
                bookHash = "oathbringer",
                kind = AnnotationEntity.KIND_HIGHLIGHT,
                locatorJson = "{}",
                progression = 0.02,
                selectedText = "Journey before destination.",
                note = "First Ideal!",
                createdAtEpochMs = 2_000L,
                sourceDeviceLabel = "Pixel 11 Pro"
            )
        )

        val snap = GamificationEngine.computeSnapshot(
            books = books,
            sessions = sessions,
            annotations = annotations,
            nowEpochMs = day.plusDays(1).atTime(12, 0).toInstant(zone).toEpochMilli(),
            zoneId = zone
        )

        // Brick Slayer Tier IV (450k+ words) should unlock for Oathbringer!
        val brickSlayer = snap.achievements.first { it.id == "brick_slayer" }
        assertEquals(4, brickSlayer.currentTier)

        // Two-Screen Relay Tier I (Pixel -> Fire within 24h)
        val relay = snap.achievements.first { it.id == "two_screen_relay" }
        assertEquals(1, relay.currentTier)

        // Thoughtful Reader Tier I (1 note)
        assertEquals(1, snap.achievements.first { it.id == "thoughtful_reader" }.currentTier)

        // Custom genre fallback ("Cooking") works cleanly!
        val cooking = snap.genreMasteries.first { it.genre == "Cooking" }
        assertEquals(1, cooking.level)
        assertEquals("Cooking Tourist", cooking.currentRankTitle)

        // Active XP = (45 + 60) * 2 = 210
        assertEquals(210L, snap.profile.breakdown.activeReadingXp)
        assertEquals(108L, snap.profile.breakdown.wordsReadXp)
        assertEquals(10L, snap.profile.breakdown.reflectionXp)
    }

    @Test
    fun `forgiving streak bridges a single missed day when grace day is banked`() {
        val zone = ZoneOffset.UTC
        val today = LocalDate.of(2026, 11, 26)
        // 7 active days earlier + today, with yesterday missed (bridged by 1 banked grace day)
        val dates = listOf(
            today,
            // today.minusDays(1) intentionally missed!
            today.minusDays(2),
            today.minusDays(3),
            today.minusDays(4),
            today.minusDays(5),
            today.minusDays(6),
            today.minusDays(7),
            today.minusDays(8)
        )
        val sessions = dates.mapIndexed { idx, d ->
            ReadingSessionEntity(
                sessionId = "s_$idx",
                bookHash = "b1",
                deviceId = "pixel",
                deviceLabel = "Pixel",
                startedAtEpochMs = d.atTime(10, 0).toInstant(zone).toEpochMilli(),
                endedAtEpochMs = d.atTime(10, 15).toInstant(zone).toEpochMilli(),
                activeDurationMs = 15 * 60_000L,
                startProgression = 0.0,
                endProgression = 0.02
            )
        }

        val rhythm = GamificationEngine.computeWeeklyRhythm(
            sessions = sessions,
            nowEpochMs = today.atTime(18, 0).toInstant(zone).toEpochMilli(),
            zoneId = zone
        )

        assertEquals(1, rhythm.graceDaysBanked)
        assertEquals(8, rhythm.forgivingStreakDays)
        assertFalse(rhythm.daysReadThisWeek == 0)
    }
}
