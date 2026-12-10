package com.andrei.epubsync.analytics

import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

enum class DayPart(val label: String, val hoursHint: String) {
    MORNING("Morning", "5–11 AM"),
    AFTERNOON("Afternoon", "12–4 PM"),
    EVENING("Evening", "5–9 PM"),
    LATE_NIGHT("Late Night", "10 PM–4 AM");

    companion object {
        fun fromHour(hour: Int): DayPart = when (hour) {
            in 5..11 -> MORNING
            in 12..16 -> AFTERNOON
            in 17..21 -> EVENING
            else -> LATE_NIGHT
        }
    }
}

data class DayPartPaceStat(
    val dayPart: DayPart,
    val averageWpm: Int?,
    val activeMinutes: Long,
    val medianSessionMinutes: Int,
    val sessionCount: Int,
    val shareFraction: Float
)

data class FontLabStat(
    val fontLabel: String,
    val wordsPerMinute: Int,
    val activeMinutes: Long,
    val medianSessionMinutes: Int,
    val sessionCount: Int,
    val liftPercentVsBaseline: Int?
)

data class ReadingLabSnapshot(
    val optimalSummary: String?,
    val nextExperimentHint: String?,
    val topFont: FontLabStat?,
    val topDayPart: DayPartPaceStat?,
    val topDevice: DevicePaceProfile?,
    val fontStats: List<FontLabStat>,
    val dayPartStats: List<DayPartPaceStat>,
    val deviceStats: List<DevicePaceProfile>
) {
    val hasAnyData: Boolean
        get() = fontStats.isNotEmpty() || dayPartStats.isNotEmpty() || deviceStats.isNotEmpty()
}

object ReadingLabEngine {

    private const val MIN_VALID_BUCKET_MS = 60_000L // 1 minute minimum to qualify for WPM comparison

    fun analyze(
        books: List<BookEntity>,
        sessions: List<ReadingSessionEntity>,
        currentDeviceLabel: String? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ReadingLabSnapshot {
        val booksByHash = books.associateBy { it.bookHash }
        val deviceStats = PaceForecastEngine.computeDeviceProfiles(
            sessions = sessions,
            booksByHash = booksByHash,
            currentDeviceLabel = currentDeviceLabel,
            nowEpochMs = nowEpochMs,
            zoneId = zoneId
        )

        if (sessions.isEmpty()) {
            return ReadingLabSnapshot(
                optimalSummary = null,
                nextExperimentHint = "Log a couple of reading sessions to unlock your personal Reading Lab.",
                topFont = null,
                topDayPart = null,
                topDevice = null,
                fontStats = emptyList(),
                dayPartStats = emptyList(),
                deviceStats = deviceStats
            )
        }

        val validPairs = sessions.mapNotNull { s ->
            val words = PaceForecastEngine.resolveSessionWords(s, booksByHash) ?: return@mapNotNull null
            if (words < 10 || s.activeDurationMs < 15_000L) return@mapNotNull null
            val wpm = words / (s.activeDurationMs / 60_000.0)
            if (wpm in 50.0..1200.0) s to words else null
        }

        // 1. Font Lab stats
        val rawFontGroups = validPairs
            .filter { !it.first.fontFamily.isNullOrBlank() }
            .groupBy { it.first.fontFamily!! }
            .mapNotNull { (font, pairs) ->
                val durMs = pairs.sumOf { it.first.activeDurationMs }
                val words = pairs.sumOf { it.second }
                if (durMs < MIN_VALID_BUCKET_MS || words < 30) return@mapNotNull null
                val wpm = (words / (durMs / 60_000.0)).roundToInt().coerceIn(60, 900)
                val medMins = medianMinutes(pairs.map { it.first.activeDurationMs })
                FontLabStat(
                    fontLabel = font,
                    wordsPerMinute = wpm,
                    activeMinutes = durMs / 60_000L,
                    medianSessionMinutes = medMins,
                    sessionCount = pairs.size,
                    liftPercentVsBaseline = null
                )
            }
            .sortedByDescending { it.wordsPerMinute }

        val baselineFontWpm = if (rawFontGroups.size >= 2) {
            rawFontGroups.last().wordsPerMinute.coerceAtLeast(1)
        } else {
            null
        }
        val fontStats = rawFontGroups.map { stat ->
            val lift = if (baselineFontWpm != null && stat.wordsPerMinute > baselineFontWpm) {
                (((stat.wordsPerMinute - baselineFontWpm) * 100.0) / baselineFontWpm).roundToInt()
            } else {
                null
            }
            stat.copy(liftPercentVsBaseline = lift)
        }

        // 2. Time-of-Day stats
        val totalMs = sessions.sumOf { it.activeDurationMs }.coerceAtLeast(1L)
        val validByDayPart = validPairs.groupBy { (s, _) ->
            val hour = Instant.ofEpochMilli(s.startedAtEpochMs).atZone(zoneId).hour
            DayPart.fromHour(hour)
        }
        val dayPartStats = sessions
            .groupBy { s ->
                val hour = Instant.ofEpochMilli(s.startedAtEpochMs).atZone(zoneId).hour
                DayPart.fromHour(hour)
            }
            .map { (part, partSessions) ->
                val partMs = partSessions.sumOf { it.activeDurationMs }
                val wPairs = validByDayPart[part].orEmpty()
                val wMs = wPairs.sumOf { it.first.activeDurationMs }
                val wWords = wPairs.sumOf { it.second }
                val wpm = if (wMs >= MIN_VALID_BUCKET_MS && wWords >= 30) {
                    (wWords / (wMs / 60_000.0)).roundToInt().coerceIn(60, 900)
                } else {
                    null
                }
                DayPartPaceStat(
                    dayPart = part,
                    averageWpm = wpm,
                    activeMinutes = partMs / 60_000L,
                    medianSessionMinutes = medianMinutes(partSessions.map { it.activeDurationMs }),
                    sessionCount = partSessions.size,
                    shareFraction = (partMs.toDouble() / totalMs.toDouble()).toFloat().coerceIn(0f, 1f)
                )
            }
            .sortedWith(
                compareByDescending<DayPartPaceStat> { it.activeMinutes }
                    .thenByDescending { it.averageWpm ?: 0 }
            )

        val topFont = fontStats.firstOrNull()
        val topDayPart = dayPartStats
            .filter { it.averageWpm != null && it.activeMinutes >= 5L }
            .maxByOrNull { it.averageWpm!! }
            ?: dayPartStats.firstOrNull()
        val topDevice = deviceStats
            .filter { it.averageWpm != null }
            .maxByOrNull { it.averageWpm!! }
            ?: deviceStats.firstOrNull()

        // 3. Plain-language optimal setup summary
        val optimalSummary = buildOptimalSummary(topFont, topDayPart, topDevice, fontStats.size)

        // 4. Gentle next experiment suggestion
        val nextExperimentHint = when {
            fontStats.isEmpty() ->
                "Read a quiet session with Literata or Atkinson Hyperlegible to start comparing font comfort."
            fontStats.size == 1 -> {
                val tried = fontStats.first().fontLabel
                val alt = if (tried.contains("Atkinson", ignoreCase = true)) "Literata" else "Atkinson Hyperlegible"
                "Try one relaxed session in $alt to compare against $tried."
            }
            dayPartStats.size == 1 ->
                "Try a short session at a different time of day to discover your natural focus window."
            else -> null
        }

        return ReadingLabSnapshot(
            optimalSummary = optimalSummary,
            nextExperimentHint = nextExperimentHint,
            topFont = topFont,
            topDayPart = topDayPart,
            topDevice = topDevice,
            fontStats = fontStats,
            dayPartStats = dayPartStats,
            deviceStats = deviceStats
        )
    }

    private fun buildOptimalSummary(
        topFont: FontLabStat?,
        topDayPart: DayPartPaceStat?,
        topDevice: DevicePaceProfile?,
        fontCount: Int
    ): String? {
        if (topFont == null && topDayPart == null) return null
        val parts = mutableListOf<String>()
        if (topFont != null) {
            val liftStr = if (fontCount >= 2 && (topFont.liftPercentVsBaseline ?: 0) >= 5) {
                " (${topFont.liftPercentVsBaseline}% faster)"
            } else {
                ""
            }
            parts.add("in ${topFont.fontLabel}$liftStr")
        }
        if (topDayPart != null) {
            parts.add("during the ${topDayPart.dayPart.label.lowercase()} (~${topDayPart.medianSessionMinutes}m sessions)")
        }
        if (topDevice != null && topDevice.averageWpm != null) {
            parts.add("on ${topDevice.deviceLabel}")
        }
        if (parts.isEmpty()) return null
        return "Your smoothest reading flow is ${parts.joinToString(" ")}."
    }

    private fun medianMinutes(durationsMs: List<Long>): Int {
        if (durationsMs.isEmpty()) return 15
        val sorted = durationsMs.map { (it / 60_000.0).coerceAtLeast(1.0) }.sorted()
        val mid = sorted.size / 2
        val med = if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
        return med.roundToInt().coerceAtLeast(1)
    }
}
