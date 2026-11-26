package com.andrei.epubsync

import com.andrei.epubsync.analytics.InsightsEngine
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class InsightsEngineUnitTest {

    @Test
    fun `streak and multi-device split calculate accurately`() {
        val zone = ZoneOffset.UTC
        val day3 = LocalDate.of(2026, 11, 26)
        val day2 = day3.minusDays(1)
        val day1 = day3.minusDays(2)

        val books = listOf(
            BookEntity(
                bookHash = "b1",
                title = "The Dispossessed",
                author = "Ursula K. Le Guin",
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
                deviceLabel = "Pixel 11 Pro",
                startedAtEpochMs = day1.atTime(8, 30).toInstant(zone).toEpochMilli(),
                endedAtEpochMs = day1.atTime(9, 0).toInstant(zone).toEpochMilli(),
                activeDurationMs = 1_800_000L, // 30m
                startProgression = 0.0,
                endProgression = 0.2
            ),
            ReadingSessionEntity(
                sessionId = "s2",
                bookHash = "b1",
                deviceId = "fire",
                deviceLabel = "Fire Max 11",
                startedAtEpochMs = day2.atTime(21, 0).toInstant(zone).toEpochMilli(),
                endedAtEpochMs = day2.atTime(21, 30).toInstant(zone).toEpochMilli(),
                activeDurationMs = 1_800_000L, // 30m
                startProgression = 0.2,
                endProgression = 0.5
            ),
            ReadingSessionEntity(
                sessionId = "s3",
                bookHash = "b1",
                deviceId = "pixel",
                deviceLabel = "Pixel 11 Pro",
                startedAtEpochMs = day3.atTime(12, 0).toInstant(zone).toEpochMilli(),
                endedAtEpochMs = day3.atTime(12, 30).toInstant(zone).toEpochMilli(),
                activeDurationMs = 1_800_000L, // 30m
                startProgression = 0.5,
                endProgression = 1.0
            )
        )

        val nowMs = day3.atTime(18, 0).toInstant(zone).toEpochMilli()
        val summary = InsightsEngine.computeSummaryMetrics(books, sessions, nowEpochMs = nowMs, zoneId = zone)

        assertEquals(90L, summary.totalActiveMinutes)
        assertEquals(3, summary.currentStreakDays)
        assertEquals(1, summary.currentYearFinishedBooks)
        assertEquals(2, summary.deviceSplits.size)

        val badges = InsightsEngine.computeAchievements(books, sessions, zoneId = zone)
        assertTrue(badges.first { it.id == "cross_screen" }.unlocked)
        assertTrue(badges.first { it.id == "first_finish" }.unlocked)
    }
}
