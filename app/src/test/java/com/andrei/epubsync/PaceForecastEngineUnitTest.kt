package com.andrei.epubsync

import com.andrei.epubsync.analytics.ForecastCalibration
import com.andrei.epubsync.analytics.PaceDisplayStyle
import com.andrei.epubsync.analytics.PaceForecastEngine
import com.andrei.epubsync.analytics.PacePlannerPrefsStore
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class PaceForecastEngineUnitTest {

    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 9)
    private val nowMs = today.atTime(20, 0).toInstant(zone).toEpochMilli()

    private fun book(hash: String, words: Int = 60_000, isFinished: Boolean = false) = BookEntity(
        bookHash = hash,
        title = "Book $hash",
        author = "Author",
        estimatedTotalWords = words,
        isFinished = isFinished,
        addedAtEpochMs = nowMs - 30L * 86_400_000L
    )

    private fun session(
        id: String,
        bookHash: String,
        daysAgo: Long,
        durationMinutes: Long,
        wordsRead: Int,
        deviceLabel: String = "Google Pixel 11 Pro"
    ): ReadingSessionEntity {
        val start = today.minusDays(daysAgo).atTime(20, 0).toInstant(zone).toEpochMilli()
        val durMs = durationMinutes * 60_000L
        return ReadingSessionEntity(
            sessionId = id,
            bookHash = bookHash,
            deviceId = deviceLabel.lowercase().replace(" ", "_"),
            deviceLabel = deviceLabel,
            startedAtEpochMs = start,
            endedAtEpochMs = start + durMs,
            activeDurationMs = durMs,
            startProgression = 0.0,
            endProgression = 0.05,
            estimatedWordsRead = wordsRead
        )
    }

    @Test
    fun `blends book-specific WPM with global WPM as reader logs time in dense book`() {
        val thriller = book("thriller", words = 60_000)
        val denseBook = book("dense", words = 60_000)
        val booksMap = mapOf(thriller.bookHash to thriller, denseBook.bookHash to denseBook)

        // Global prior from thriller: 300 WPM (60 min -> 18,000 words)
        val priorSessions = listOf(
            session("s1", "thriller", daysAgo = 5, durationMinutes = 20, wordsRead = 6000),
            session("s2", "thriller", daysAgo = 4, durationMinutes = 20, wordsRead = 6000),
            session("s3", "thriller", daysAgo = 3, durationMinutes = 20, wordsRead = 6000)
        )

        // Page 1 of denseBook (no denseBook sessions yet) -> uses prior 300 WPM
        val page1 = PaceForecastEngine.forecastBook(
            book = denseBook,
            currentProgression = 0.0,
            allSessions = priorSessions,
            booksByHash = booksMap,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertEquals(300, page1.effectiveWpm)
        assertEquals(200, page1.estimatedMinutesRemaining) // 60,000 / 300 = 200 min
        assertEquals(0.0, page1.bookWeightFraction, 0.001)

        // After 30 minutes of reading denseBook at 150 WPM (4,500 words) -> 85% weight on denseBook!
        val withDenseSessions = priorSessions + listOf(
            session("d1", "dense", daysAgo = 2, durationMinutes = 15, wordsRead = 2250),
            session("d2", "dense", daysAgo = 1, durationMinutes = 15, wordsRead = 2250)
        )
        val adapted = PaceForecastEngine.forecastBook(
            book = denseBook,
            currentProgression = 0.5,
            allSessions = withDenseSessions,
            booksByHash = booksMap,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertEquals(150, adapted.bookSpecificWpm)
        assertEquals(0.85, adapted.bookWeightFraction, 0.001)
        // Effective WPM should be much closer to 150 than 300 (~165)
        assertNotNull(adapted.effectiveWpm)
        assertTrue("Expected adapted WPM < 190, was ${adapted.effectiveWpm}", adapted.effectiveWpm!! < 190)
    }

    @Test
    fun `tracks reading pace separately per device and uses current device prior when enabled`() {
        val b = book("b1", words = 50_000)
        val booksMap = mapOf(b.bookHash to b)

        // Phone: slower 200 WPM, shorter 15m sessions
        // Tablet: faster 300 WPM, longer 30m sessions
        val sessions = listOf(
            session("p1", "other", daysAgo = 6, durationMinutes = 15, wordsRead = 3000, deviceLabel = "Google Pixel 11 Pro"),
            session("p2", "other", daysAgo = 4, durationMinutes = 15, wordsRead = 3000, deviceLabel = "Google Pixel 11 Pro"),
            session("t1", "other", daysAgo = 5, durationMinutes = 30, wordsRead = 9000, deviceLabel = "Amazon Fire Max 11"),
            session("t2", "other", daysAgo = 2, durationMinutes = 30, wordsRead = 9000, deviceLabel = "Amazon Fire Max 11")
        )

        val phoneForecast = PaceForecastEngine.forecastBook(
            book = b,
            currentProgression = 0.0,
            allSessions = sessions,
            booksByHash = booksMap,
            currentDeviceLabel = "Google Pixel 11 Pro",
            useDeviceSpecificPace = true,
            nowEpochMs = nowMs,
            zoneId = zone
        )
        val tabletForecast = PaceForecastEngine.forecastBook(
            book = b,
            currentProgression = 0.0,
            allSessions = sessions,
            booksByHash = booksMap,
            currentDeviceLabel = "Amazon Fire Max 11",
            useDeviceSpecificPace = true,
            nowEpochMs = nowMs,
            zoneId = zone
        )

        assertEquals(200, phoneForecast.effectiveWpm)
        assertEquals(15, phoneForecast.typicalSessionMinutes)
        assertEquals(300, tabletForecast.effectiveWpm)
        assertEquals(30, tabletForecast.typicalSessionMinutes)
        assertEquals(2, phoneForecast.rhythm.deviceProfiles.size)
        assertTrue(phoneForecast.rhythm.deviceProfiles.first().isCurrentDevice)
        assertEquals("Google Pixel 11 Pro", phoneForecast.rhythm.deviceProfiles.first().deviceLabel)
    }

    @Test
    fun `rest-day aware target date computes minutes per reading day without penalizing rest days`() {
        val b = book("b1", words = 30_000)
        val booksMap = mapOf(b.bookHash to b)
        // 4 active days in last 7 days (~4 days/week), 25 min/session, 200 WPM
        val sessions = listOf(
            session("s1", "b1", daysAgo = 6, durationMinutes = 25, wordsRead = 5000),
            session("s2", "b1", daysAgo = 4, durationMinutes = 25, wordsRead = 5000),
            session("s3", "b1", daysAgo = 2, durationMinutes = 25, wordsRead = 5000),
            session("s4", "b1", daysAgo = 1, durationMinutes = 25, wordsRead = 5000)
        )

        // 50% remaining = 15,000 words @ 200 WPM = 75 min left; target is 6 days from today (7 inclusive days)
        val target = today.plusDays(6)
        val forecast = PaceForecastEngine.forecastBook(
            book = b,
            currentProgression = 0.5,
            allSessions = sessions,
            booksByHash = booksMap,
            targetDate = target,
            nowEpochMs = nowMs,
            zoneId = zone
        )

        assertEquals(ForecastCalibration.FULL_HORIZON, forecast.calibration)
        assertEquals(75, forecast.estimatedMinutesRemaining)
        assertEquals(3, forecast.estimatedSessionsRemaining)
        assertEquals(11, forecast.requiredMinutesPerCalendarDay) // ceil(75 / 7)
        assertEquals(19, forecast.requiredMinutesPerReadingDay) // ceil(75 / 4)
        assertEquals(false, forecast.isTargetPast)

        val mindfulHint = PaceForecastEngine.formatCardHint(forecast, PaceDisplayStyle.MINDFUL, today)
        assertTrue(mindfulHint!!.contains("19m/reading day"))
        assertNull(PaceForecastEngine.formatCardHint(forecast, PaceDisplayStyle.HIDDEN, today))
    }

    @Test
    fun `cold start stays honest with LEARNING calibration`() {
        val b = book("b1", words = 50_000)
        val forecast = PaceForecastEngine.forecastBook(
            book = b,
            currentProgression = 0.1,
            allSessions = emptyList(),
            nowEpochMs = nowMs,
            zoneId = zone
        )
        assertEquals(ForecastCalibration.LEARNING, forecast.calibration)
        assertNull(forecast.projectedFinishDate)
        assertNull(PaceForecastEngine.formatCardHint(forecast, PaceDisplayStyle.MINDFUL, today))
    }

    @Test
    fun `simulatePace calculates calm sessions and finish date`() {
        val sim = PaceForecastEngine.simulatePace(
            remainingMinutes = 100,
            minutesPerSession = 20,
            readingDaysPerWeek = 5.0,
            today = today
        )
        assertEquals(5, sim.sessionsRemaining)
        assertTrue(sim.projectedFinishDate.isAfter(today))
    }

    @Test
    fun `target date map encoding round-trips cleanly`() {
        val original = mapOf("abc123" to 20450L, "def456" to 20460L)
        val encoded = PacePlannerPrefsStore.encodeTargets(original)
        assertEquals(original, PacePlannerPrefsStore.decodeTargets(encoded))
    }
}
