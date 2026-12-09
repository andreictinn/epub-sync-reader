package com.andrei.epubsync.analytics

import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.reader.formatCompactMinutes
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PaceDisplayStyle(val label: String, val description: String) {
    MINDFUL("Mindful", "Quiet sessions & calm finish horizon"),
    DETAILED("Detailed", "Exact remaining time & projected date"),
    HIDDEN("Pure Calm", "Hide all pace & finish estimates")
}

enum class ForecastCalibration {
    LEARNING,
    SESSIONS_ONLY,
    FULL_HORIZON
}

data class DevicePaceProfile(
    val deviceLabel: String,
    val isCurrentDevice: Boolean,
    val averageWpm: Int?,
    val medianSessionMinutes: Int,
    val sessionCount: Int,
    val totalActiveMinutes: Long,
    val activeDaysPerWeek: Double
)

data class ReadingRhythmProfile(
    val medianSessionMinutes: Int,
    val activeDaysPerWeek: Double,
    val averageMinutesPerActiveDay: Int,
    val effectiveDailyMinutes: Double,
    val recentActiveDaysCount: Int,
    val isHighVariance: Boolean,
    val deviceProfiles: List<DevicePaceProfile>
)

data class BookPaceForecast(
    val bookHash: String,
    val calibration: ForecastCalibration,
    val effectiveWpm: Int?,
    val bookSpecificWpm: Int?,
    val globalWpm: Int?,
    val currentDeviceWpm: Int?,
    val bookWeightFraction: Double,
    val estimatedMinutesRemaining: Int?,
    val estimatedSessionsRemaining: Int?,
    val typicalSessionMinutes: Int,
    val projectedFinishDate: LocalDate?,
    val projectedFinishWindowEnd: LocalDate?,
    val targetDate: LocalDate?,
    val requiredMinutesPerReadingDay: Int?,
    val requiredMinutesPerCalendarDay: Int?,
    val isTargetPast: Boolean,
    val rhythm: ReadingRhythmProfile
)

data class PaceSimulationResult(
    val minutesPerSession: Int,
    val sessionsRemaining: Int,
    val projectedFinishDate: LocalDate,
    val daysUntilFinish: Int
)

object PaceForecastEngine {

    private const val RHYTHM_WINDOW_DAYS = 28L
    private const val MIN_SESSION_FOR_MEDIAN_MS = 180_000L // 3 minutes
    private const val MIN_DEVICE_PRIOR_MS = 300_000L // 5 minutes on device before overriding global prior
    private const val BOOK_WPM_SATURATION_MINUTES = 30.0
    private const val MAX_BOOK_WPM_WEIGHT = 0.85
    private const val DEFAULT_SESSION_MINUTES = 20

    private val shortDayFormatter = DateTimeFormatter.ofPattern("EEE", Locale.US)
    private val monthDayFormatter = DateTimeFormatter.ofPattern("MMM d", Locale.US)

    /**
     * Resolves words read for a session, preferring stored estimatedWordsRead and falling back
     * to progression delta * bookEstimatedTotalWords.
     */
    internal fun resolveSessionWords(
        session: ReadingSessionEntity,
        booksByHash: Map<String, BookEntity>
    ): Int? {
        val stored = session.estimatedWordsRead
        if (stored != null && stored > 0) return stored
        val totalWords = booksByHash[session.bookHash]?.estimatedTotalWords ?: return null
        if (totalWords <= 0) return null
        val delta = (session.endProgression - session.startProgression).coerceAtLeast(0.0)
        return (delta * totalWords).toInt().takeIf { it > 0 }
    }

    private fun validWordSessions(
        sessions: List<ReadingSessionEntity>,
        booksByHash: Map<String, BookEntity>
    ): List<Pair<ReadingSessionEntity, Int>> {
        return sessions.mapNotNull { s ->
            val words = resolveSessionWords(s, booksByHash) ?: return@mapNotNull null
            if (words < 10 || s.activeDurationMs < 15_000L) return@mapNotNull null
            val wpm = words / (s.activeDurationMs / 60_000.0)
            if (wpm in 50.0..1200.0) s to words else null
        }
    }

    private fun weightedWpm(pairs: List<Pair<ReadingSessionEntity, Int>>, minMs: Long = 30_000L, minWords: Int = 40): Double? {
        val totalMs = pairs.sumOf { it.first.activeDurationMs }
        val totalWords = pairs.sumOf { it.second }
        if (totalMs < minMs || totalWords < minWords) return null
        return (totalWords / (totalMs / 60_000.0)).coerceIn(60.0, 900.0)
    }

    fun computeDeviceProfiles(
        sessions: List<ReadingSessionEntity>,
        booksByHash: Map<String, BookEntity>,
        currentDeviceLabel: String? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<DevicePaceProfile> {
        if (sessions.isEmpty()) return emptyList()
        val windowCutoffMs = nowEpochMs - RHYTHM_WINDOW_DAYS * 24L * 3_600_000L
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()

        return sessions
            .groupBy { it.deviceLabel.ifBlank { it.deviceId } }
            .map { (label, deviceSessions) ->
                val validPairs = validWordSessions(deviceSessions, booksByHash)
                val wpm = weightedWpm(validPairs)?.roundToInt()

                val recent = deviceSessions.filter { it.startedAtEpochMs >= windowCutoffMs }
                val sampleForMedian = recent.ifEmpty { deviceSessions }
                val medianMins = computeRoundedMedianSessionMinutes(sampleForMedian)

                val recentDates = recent.map {
                    Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zoneId).toLocalDate()
                }.toSet()
                val spanWeeks = computeSpanWeeks(recent, today, zoneId)
                val daysPerWeek = if (recentDates.isEmpty()) {
                    0.0
                } else {
                    (recentDates.size / spanWeeks).coerceIn(0.5, 7.0)
                }

                DevicePaceProfile(
                    deviceLabel = label,
                    isCurrentDevice = currentDeviceLabel != null && label.equals(currentDeviceLabel, ignoreCase = true),
                    averageWpm = wpm,
                    medianSessionMinutes = medianMins,
                    sessionCount = deviceSessions.size,
                    totalActiveMinutes = deviceSessions.sumOf { it.activeDurationMs } / 60_000L,
                    activeDaysPerWeek = daysPerWeek
                )
            }
            .sortedWith(
                compareByDescending<DevicePaceProfile> { it.isCurrentDevice }
                    .thenByDescending { it.totalActiveMinutes }
            )
    }

    fun computeReadingRhythm(
        sessions: List<ReadingSessionEntity>,
        booksByHash: Map<String, BookEntity> = emptyMap(),
        currentDeviceLabel: String? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReadingRhythmProfile {
        val deviceProfiles = computeDeviceProfiles(
            sessions = sessions,
            booksByHash = booksByHash,
            currentDeviceLabel = currentDeviceLabel,
            nowEpochMs = nowEpochMs,
            zoneId = zoneId
        )

        if (sessions.isEmpty()) {
            return ReadingRhythmProfile(
                medianSessionMinutes = DEFAULT_SESSION_MINUTES,
                activeDaysPerWeek = 0.0,
                averageMinutesPerActiveDay = DEFAULT_SESSION_MINUTES,
                effectiveDailyMinutes = 0.0,
                recentActiveDaysCount = 0,
                isHighVariance = false,
                deviceProfiles = deviceProfiles
            )
        }

        val windowCutoffMs = nowEpochMs - RHYTHM_WINDOW_DAYS * 24L * 3_600_000L
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val recentSessions = sessions.filter { it.startedAtEpochMs >= windowCutoffMs }
        val effectiveSessions = recentSessions.ifEmpty { sessions }

        val medianSessionMinutes = computeRoundedMedianSessionMinutes(effectiveSessions)

        val minutesByDate = effectiveSessions
            .groupBy { Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zoneId).toLocalDate() }
            .mapValues { (_, daySessions) ->
                (daySessions.sumOf { it.activeDurationMs } / 60_000.0).coerceAtLeast(1.0)
            }

        val recentActiveDays = minutesByDate.size
        val spanWeeks = computeSpanWeeks(effectiveSessions, today, zoneId)
        val activeDaysPerWeek = (recentActiveDays / spanWeeks).coerceIn(1.0, 7.0)

        // Use trimmed/median-blended daily minutes so one 4-hour binge doesn't wildly skew the calm forecast
        val dailyValues = minutesByDate.values.sorted()
        val medianDaily = percentile(dailyValues, 0.5)
        val meanDaily = dailyValues.average()
        val calmDailyOnActiveDay = (0.65 * medianDaily + 0.35 * meanDaily).roundToInt().coerceAtLeast(5)
        val effectiveDailyMinutes = (calmDailyOnActiveDay * (activeDaysPerWeek / 7.0)).coerceAtLeast(2.0)

        val isHighVariance = if (dailyValues.size >= 4) {
            val q1 = percentile(dailyValues, 0.25)
            val q3 = percentile(dailyValues, 0.75)
            medianDaily > 0.0 && ((q3 - q1) / medianDaily) > 0.85
        } else {
            dailyValues.size < 5
        }

        return ReadingRhythmProfile(
            medianSessionMinutes = medianSessionMinutes,
            activeDaysPerWeek = activeDaysPerWeek,
            averageMinutesPerActiveDay = calmDailyOnActiveDay,
            effectiveDailyMinutes = effectiveDailyMinutes,
            recentActiveDaysCount = recentActiveDays,
            isHighVariance = isHighVariance,
            deviceProfiles = deviceProfiles
        )
    }

    fun forecastBook(
        book: BookEntity,
        currentProgression: Double,
        allSessions: List<ReadingSessionEntity>,
        booksByHash: Map<String, BookEntity> = mapOf(book.bookHash to book),
        currentDeviceLabel: String? = null,
        useDeviceSpecificPace: Boolean = true,
        targetDate: LocalDate? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): BookPaceForecast {
        val today = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        val rhythm = computeReadingRhythm(
            sessions = allSessions,
            booksByHash = booksByHash,
            currentDeviceLabel = currentDeviceLabel,
            nowEpochMs = nowEpochMs,
            zoneId = zoneId
        )

        val validAll = validWordSessions(allSessions, booksByHash)
        val globalWpm = weightedWpm(validAll)

        val currentDevicePairs = if (!currentDeviceLabel.isNullOrBlank()) {
            validAll.filter { it.first.deviceLabel.equals(currentDeviceLabel, ignoreCase = true) }
        } else {
            emptyList()
        }
        val currentDeviceWpm = weightedWpm(currentDevicePairs, minMs = MIN_DEVICE_PRIOR_MS, minWords = 100)

        val bookSessions = allSessions.filter { it.bookHash == book.bookHash }
        val validBookPairs = validAll.filter { it.first.bookHash == book.bookHash }
        val bookValidMs = validBookPairs.sumOf { it.first.activeDurationMs }
        val bookSpecificWpm = weightedWpm(validBookPairs)

        // Prior WPM prefers current device if enabled & calibrated, else global WPM
        val priorWpm = if (useDeviceSpecificPace && currentDeviceWpm != null) {
            currentDeviceWpm
        } else {
            globalWpm
        }

        // Bayesian shrinkage: smoothly adapt from priorWpm to bookSpecificWpm as you read this book
        val bookWeight = if (bookSpecificWpm != null && priorWpm != null) {
            min((bookValidMs / 60_000.0) / BOOK_WPM_SATURATION_MINUTES, MAX_BOOK_WPM_WEIGHT)
        } else if (bookSpecificWpm != null) {
            1.0
        } else {
            0.0
        }

        val effectiveWpmDouble: Double? = when {
            bookSpecificWpm != null && priorWpm != null ->
                bookWeight * bookSpecificWpm + (1.0 - bookWeight) * priorWpm
            bookSpecificWpm != null -> bookSpecificWpm
            priorWpm != null -> priorWpm
            else -> null
        }

        val remainingFraction = (1.0 - currentProgression.coerceIn(0.0, 1.0)).coerceIn(0.0, 1.0)
        val estimatedMinutesRemaining: Int? = when {
            book.isFinished || remainingFraction <= 0.001 -> 0
            effectiveWpmDouble != null && book.estimatedTotalWords != null && book.estimatedTotalWords > 0 -> {
                val remainingWords = remainingFraction * book.estimatedTotalWords
                if (remainingWords > 1.0) {
                    (remainingWords / effectiveWpmDouble).roundToInt().coerceAtLeast(1)
                } else {
                    0
                }
            }
            else -> {
                // Fallback to single-book progression rate
                val bookMs = bookSessions.sumOf { it.activeDurationMs }
                val totalDelta = bookSessions.sumOf { (it.endProgression - it.startProgression).coerceAtLeast(0.0) }
                if (bookMs >= 30_000L && totalDelta > 0.001) {
                    val ratePerMin = totalDelta / (bookMs / 60_000.0)
                    (remainingFraction / ratePerMin).roundToInt().coerceAtLeast(1)
                } else {
                    null
                }
            }
        }

        // Choose typical session length: current device median if device-specific enabled & >= 2 sessions
        val currentDeviceProfile = rhythm.deviceProfiles.firstOrNull { it.isCurrentDevice }
        val typicalSessionMinutes = if (
            useDeviceSpecificPace &&
            currentDeviceProfile != null &&
            currentDeviceProfile.sessionCount >= 2
        ) {
            currentDeviceProfile.medianSessionMinutes
        } else {
            rhythm.medianSessionMinutes
        }

        val calibration = when {
            estimatedMinutesRemaining == null || allSessions.size < 2 -> ForecastCalibration.LEARNING
            rhythm.recentActiveDaysCount < 3 -> ForecastCalibration.SESSIONS_ONLY
            else -> ForecastCalibration.FULL_HORIZON
        }

        val estimatedSessionsRemaining = estimatedMinutesRemaining?.let { mins ->
            if (mins <= 0) 0 else ceil(mins / typicalSessionMinutes.toDouble()).toInt().coerceAtLeast(1)
        }

        var projectedFinishDate: LocalDate? = null
        var projectedFinishWindowEnd: LocalDate? = null
        if (calibration == ForecastCalibration.FULL_HORIZON && estimatedMinutesRemaining != null) {
            if (estimatedMinutesRemaining <= 0) {
                projectedFinishDate = today
            } else {
                val daysNeeded = ceil(estimatedMinutesRemaining / rhythm.effectiveDailyMinutes).toLong().coerceAtLeast(0L)
                // If remaining fits comfortably within one typical session, could finish today
                val adjustedDays = if (estimatedMinutesRemaining <= typicalSessionMinutes) 0L else daysNeeded
                projectedFinishDate = today.plusDays(adjustedDays)
                if (rhythm.isHighVariance && adjustedDays >= 2L) {
                    val bufferDays = max(1L, (adjustedDays * 0.25).roundToInt().toLong()).coerceAtMost(4L)
                    projectedFinishWindowEnd = projectedFinishDate.plusDays(bufferDays)
                }
            }
        }

        // Optional gentle target date math (rest-day aware!)
        var requiredPerReadingDay: Int? = null
        var requiredPerCalendarDay: Int? = null
        var isTargetPast = false
        if (targetDate != null && estimatedMinutesRemaining != null && estimatedMinutesRemaining > 0) {
            val daysUntilTarget = ChronoUnit.DAYS.between(today, targetDate)
            if (daysUntilTarget < 0L) {
                isTargetPast = true
            } else {
                val inclusiveDays = (daysUntilTarget + 1L).coerceAtLeast(1L)
                requiredPerCalendarDay = ceil(estimatedMinutesRemaining / inclusiveDays.toDouble()).toInt().coerceAtLeast(1)
                val readingRatio = if (rhythm.activeDaysPerWeek >= 1.0) {
                    (rhythm.activeDaysPerWeek / 7.0).coerceIn(0.2, 1.0)
                } else {
                    1.0
                }
                val expectedReadingDays = max(1.0, inclusiveDays * readingRatio)
                requiredPerReadingDay = ceil(estimatedMinutesRemaining / expectedReadingDays).toInt().coerceAtLeast(1)
            }
        }

        return BookPaceForecast(
            bookHash = book.bookHash,
            calibration = calibration,
            effectiveWpm = effectiveWpmDouble?.roundToInt(),
            bookSpecificWpm = bookSpecificWpm?.roundToInt(),
            globalWpm = globalWpm?.roundToInt(),
            currentDeviceWpm = currentDeviceWpm?.roundToInt(),
            bookWeightFraction = bookWeight,
            estimatedMinutesRemaining = estimatedMinutesRemaining,
            estimatedSessionsRemaining = estimatedSessionsRemaining,
            typicalSessionMinutes = typicalSessionMinutes,
            projectedFinishDate = projectedFinishDate,
            projectedFinishWindowEnd = projectedFinishWindowEnd,
            targetDate = targetDate,
            requiredMinutesPerReadingDay = requiredPerReadingDay,
            requiredMinutesPerCalendarDay = requiredPerCalendarDay,
            isTargetPast = isTargetPast,
            rhythm = rhythm
        )
    }

    /**
     * Interactive "Gentle Pace Explorer" simulator: given a chosen session length and reading days/week,
     * returns calm sessions remaining and projected finish date.
     */
    fun simulatePace(
        remainingMinutes: Int,
        minutesPerSession: Int,
        readingDaysPerWeek: Double = 5.0,
        today: LocalDate = LocalDate.now()
    ): PaceSimulationResult {
        val safeMinutes = remainingMinutes.coerceAtLeast(0)
        val safeSession = minutesPerSession.coerceIn(5, 180)
        if (safeMinutes == 0) {
            return PaceSimulationResult(
                minutesPerSession = safeSession,
                sessionsRemaining = 0,
                projectedFinishDate = today,
                daysUntilFinish = 0
            )
        }
        val sessions = ceil(safeMinutes / safeSession.toDouble()).toInt().coerceAtLeast(1)
        val safeDaysPerWeek = readingDaysPerWeek.coerceIn(1.0, 7.0)
        val calendarDays = if (sessions <= 1) {
            0
        } else {
            ceil((sessions - 1) * (7.0 / safeDaysPerWeek)).toInt().coerceAtLeast(1)
        }
        return PaceSimulationResult(
            minutesPerSession = safeSession,
            sessionsRemaining = sessions,
            projectedFinishDate = today.plusDays(calendarDays.toLong()),
            daysUntilFinish = calendarDays
        )
    }

    /**
     * Formats a single calm secondary hint line for Library cards or Reader overlay.
     */
    fun formatCardHint(
        forecast: BookPaceForecast,
        style: PaceDisplayStyle,
        today: LocalDate = LocalDate.now()
    ): String? {
        if (style == PaceDisplayStyle.HIDDEN) return null
        val mins = forecast.estimatedMinutesRemaining ?: return null
        if (mins <= 0) return null

        // If user set an active gentle target date, honor it calmly
        val target = forecast.targetDate
        if (target != null && !forecast.isTargetPast && forecast.requiredMinutesPerReadingDay != null) {
            val targetLabel = formatSingleDate(target, today)
            return when (style) {
                PaceDisplayStyle.MINDFUL -> "~${forecast.requiredMinutesPerReadingDay}m/reading day · target $targetLabel"
                PaceDisplayStyle.DETAILED -> "${formatCompactMinutes(mins)} left · ${forecast.requiredMinutesPerCalendarDay}m/day to $targetLabel"
                PaceDisplayStyle.HIDDEN -> null
            }
        }

        return when (style) {
            PaceDisplayStyle.MINDFUL -> {
                val sessions = forecast.estimatedSessionsRemaining
                val sessionLabel = when {
                    sessions == null -> null
                    sessions == 1 -> "~1 quiet session left"
                    else -> "~$sessions sessions left"
                }
                val dateLabel = forecast.projectedFinishDate?.let {
                    formatCalmHorizon(it, forecast.projectedFinishWindowEnd, today)
                }
                when {
                    sessionLabel != null && dateLabel != null -> "$sessionLabel · $dateLabel"
                    sessionLabel != null -> sessionLabel
                    else -> "${formatCompactMinutes(mins)} left"
                }
            }
            PaceDisplayStyle.DETAILED -> {
                val compact = "${formatCompactMinutes(mins)} left"
                val dateLabel = forecast.projectedFinishDate?.let {
                    "Est. ${formatSingleDate(it, today)}"
                }
                if (dateLabel != null) "$compact · $dateLabel" else compact
            }
            PaceDisplayStyle.HIDDEN -> null
        }
    }

    fun formatCalmHorizon(
        start: LocalDate,
        windowEnd: LocalDate?,
        today: LocalDate
    ): String {
        val daysAway = ChronoUnit.DAYS.between(today, start)
        if (daysAway <= 0L) return "could finish today"
        if (daysAway == 1L && windowEnd == null) return "around tomorrow"
        val startStr = formatSingleDate(start, today)
        return if (windowEnd != null && windowEnd.isAfter(start)) {
            val endStr = formatSingleDate(windowEnd, today)
            "around $startStr–$endStr"
        } else {
            "around $startStr"
        }
    }

    fun formatSingleDate(date: LocalDate, today: LocalDate): String {
        val daysAway = ChronoUnit.DAYS.between(today, date)
        return when {
            daysAway <= 0L -> "today"
            daysAway == 1L -> "tomorrow"
            daysAway in 2L..6L -> date.format(shortDayFormatter)
            else -> date.format(monthDayFormatter)
        }
    }

    private fun computeRoundedMedianSessionMinutes(sessions: List<ReadingSessionEntity>): Int {
        val qualifying = sessions
            .filter { it.activeDurationMs >= MIN_SESSION_FOR_MEDIAN_MS }
            .map { it.activeDurationMs / 60_000.0 }
            .sorted()
        val source = if (qualifying.isNotEmpty()) {
            qualifying
        } else {
            sessions.map { (it.activeDurationMs / 60_000.0).coerceAtLeast(1.0) }.sorted()
        }
        if (source.isEmpty()) return DEFAULT_SESSION_MINUTES
        val median = percentile(source, 0.5)
        val roundedTo5 = ((median / 5.0).roundToInt() * 5).coerceIn(5, 120)
        return roundedTo5
    }

    private fun computeSpanWeeks(
        sessions: List<ReadingSessionEntity>,
        today: LocalDate,
        zoneId: ZoneId
    ): Double {
        if (sessions.isEmpty()) return 1.0
        val earliest = sessions.minOf {
            Instant.ofEpochMilli(it.startedAtEpochMs).atZone(zoneId).toLocalDate()
        }
        val spanDays = (ChronoUnit.DAYS.between(earliest, today) + 1L)
            .coerceIn(7L, RHYTHM_WINDOW_DAYS)
        return spanDays / 7.0
    }

    private fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        if (sorted.size == 1) return sorted[0]
        val index = p.coerceIn(0.0, 1.0) * (sorted.size - 1)
        val lower = index.toInt()
        val upper = min(lower + 1, sorted.size - 1)
        val frac = index - lower
        return sorted[lower] * (1.0 - frac) + sorted[upper] * frac
    }
}
