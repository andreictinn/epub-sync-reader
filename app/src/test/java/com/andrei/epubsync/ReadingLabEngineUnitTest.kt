package com.andrei.epubsync

import com.andrei.epubsync.analytics.DayPart
import com.andrei.epubsync.analytics.ReadingLabEngine
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class ReadingLabEngineUnitTest {

    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 9)
    private val nowMs = today.atTime(21, 0).toInstant(zone).toEpochMilli()

    private fun sessionAt(
        id: String,
        hour: Int,
        durationMinutes: Long,
        wordsRead: Int,
        font: String,
        device: String = "Honor Pad"
    ): ReadingSessionEntity {
        val start = today.minusDays(1).atTime(hour, 0).toInstant(zone).toEpochMilli()
        val durMs = durationMinutes * 60_000L
        return ReadingSessionEntity(
            sessionId = id,
            bookHash = "b1",
            deviceId = "d1",
            deviceLabel = device,
            startedAtEpochMs = start,
            endedAtEpochMs = start + durMs,
            activeDurationMs = durMs,
            startProgression = 0.0,
            endProgression = 0.1,
            fontFamily = font,
            estimatedWordsRead = wordsRead
        )
    }

    @Test
    fun `identifies optimal font lift and time-of-day sweet spot`() {
        val book = BookEntity(bookHash = "b1", title = "Dune", estimatedTotalWords = 100_000, addedAtEpochMs = nowMs)
        val sessions = listOf(
            // Evening in Atkinson: 300 WPM, 30 min
            sessionAt("s1", hour = 20, durationMinutes = 30, wordsRead = 9000, font = "Atkinson Hyperlegible"),
            // Morning in Literata: 200 WPM, 15 min
            sessionAt("s2", hour = 8, durationMinutes = 15, wordsRead = 3000, font = "Literata")
        )

        val lab = ReadingLabEngine.analyze(
            books = listOf(book),
            sessions = sessions,
            currentDeviceLabel = "Honor Pad",
            nowEpochMs = nowMs,
            zoneId = zone
        )

        assertEquals("Atkinson Hyperlegible", lab.topFont?.fontLabel)
        assertEquals(50, lab.topFont?.liftPercentVsBaseline) // 300 vs 200 = +50%
        assertEquals(DayPart.EVENING, lab.topDayPart?.dayPart)
        assertNotNull(lab.optimalSummary)
        assertTrue(lab.optimalSummary!!.contains("Atkinson Hyperlegible"))
        assertTrue(lab.optimalSummary!!.contains("evening"))
        assertTrue(lab.optimalSummary!!.contains("Honor Pad"))
    }

    @Test
    fun `suggests trying a second font when only one font has been used`() {
        val book = BookEntity(bookHash = "b1", title = "Dune", estimatedTotalWords = 100_000, addedAtEpochMs = nowMs)
        val sessions = listOf(
            sessionAt("s1", hour = 20, durationMinutes = 20, wordsRead = 5000, font = "Literata")
        )
        val lab = ReadingLabEngine.analyze(
            books = listOf(book),
            sessions = sessions,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertNotNull(lab.nextExperimentHint)
        assertTrue(lab.nextExperimentHint!!.contains("Atkinson Hyperlegible"))
    }
}
