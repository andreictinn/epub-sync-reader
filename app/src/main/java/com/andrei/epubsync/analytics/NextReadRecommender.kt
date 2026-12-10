package com.andrei.epubsync.analytics

import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.ReadingPositionEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.genreList
import com.andrei.epubsync.data.model.suggestedGenreList
import java.time.ZoneId
import kotlin.math.roundToInt

enum class ReadLengthPreference(
    val label: String,
    val minMinutes: Int?,
    val maxMinutes: Int?
) {
    ANY("Any Length", null, null),
    SHORT("Short (< 4h)", null, 240),
    MEDIUM("Medium (4–8h)", 240, 480),
    EPIC("Epic (8h+)", 480, null)
}

data class NextReadSuggestion(
    val book: BookEntity,
    val score: Double,
    val estimatedMinutes: Int?,
    val estimatedSessions: Int?,
    val typicalSessionMinutes: Int,
    val reasons: List<String>
)

object NextReadRecommender {

    fun recommend(
        books: List<BookEntity>,
        positionsByHash: Map<String, ReadingPositionEntity>,
        sessions: List<ReadingSessionEntity>,
        tasteProfile: TasteProfileMetrics,
        lengthPreference: ReadLengthPreference = ReadLengthPreference.ANY,
        currentDeviceLabel: String? = null,
        useDeviceSpecificPace: Boolean = true,
        limit: Int = 5,
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<NextReadSuggestion> {
        val booksByHash = books.associateBy { it.bookHash }

        // Candidate pool: unread (<= 1% progress), not finished, not DNF, stored locally
        val candidates = books.filter { book ->
            val prog = positionsByHash[book.bookHash]?.progression ?: 0.0
            !book.isFinished && !book.isDnf && prog <= 0.01 && !book.localUri.isNullOrBlank()
        }
        if (candidates.isEmpty()) return emptyList()

        val genreTasteByLower = tasteProfile.topRatedGenres.associateBy { it.genre.lowercase() }
        val authorTasteByLower = tasteProfile.topRatedAuthors.associateBy { it.author.lowercase() }
        val dnfAuthorsLower = tasteProfile.dnfBooks
            .mapNotNull { it.author?.trim()?.lowercase()?.takeIf { a -> a.isNotBlank() } }
            .toSet()

        val scored = candidates.mapNotNull { book ->
            val forecast = PaceForecastEngine.forecastBook(
                book = book,
                currentProgression = 0.0,
                allSessions = sessions,
                booksByHash = booksByHash,
                currentDeviceLabel = currentDeviceLabel,
                useDeviceSpecificPace = useDeviceSpecificPace,
                nowEpochMs = nowEpochMs,
                zoneId = zoneId
            )

            val estMins = forecast.estimatedMinutesRemaining
            if (lengthPreference != ReadLengthPreference.ANY) {
                if (estMins == null) return@mapNotNull null
                if (lengthPreference.minMinutes != null && estMins < lengthPreference.minMinutes) return@mapNotNull null
                if (lengthPreference.maxMinutes != null && estMins > lengthPreference.maxMinutes) return@mapNotNull null
            }

            var score = 10.0
            val reasons = mutableListOf<String>()

            // 1. Genre affinity (user genres, or suggested genres fallback)
            val bookGenres = book.genreList().ifEmpty { book.suggestedGenreList() }
            var bestGenreMatch: Pair<String, Double>? = null
            for (g in bookGenres) {
                val stat = genreTasteByLower[g.lowercase()] ?: continue
                val avg = stat.averageRating ?: 3.5
                val completionBonus = (stat.completionRate ?: 0.7f) * 8.0
                val genreDelta = (avg - 3.0) * 10.0 + completionBonus
                score += genreDelta
                if (avg >= 4.0 && (bestGenreMatch == null || avg > bestGenreMatch.second)) {
                    bestGenreMatch = g to avg
                }
            }
            bestGenreMatch?.let { (genre, avg) ->
                val ratingStr = if (avg >= 4.75) "5★" else "${"%.1f".format(avg)}★"
                reasons.add("Matches your $ratingStr $genre taste")
            }

            // 2. Author affinity / DNF signal
            val authorKey = book.author?.trim()?.lowercase()
            if (!authorKey.isNullOrBlank()) {
                val authorStat = authorTasteByLower[authorKey]
                if (authorStat != null && authorStat.averageRating >= 4.0) {
                    score += 22.0 + (authorStat.averageRating - 4.0) * 10.0
                    reasons.add("Favorite author (${"%.1f".format(authorStat.averageRating)}★ avg)")
                } else if (authorKey in dnfAuthorsLower) {
                    score -= 12.0
                }
            }

            // 3. Length / session fit reason
            if (forecast.estimatedSessionsRemaining != null && estMins != null) {
                val hrs = estMins / 60.0
                val deviceSuffix = if (useDeviceSpecificPace && !currentDeviceLabel.isNullOrBlank()) {
                    " on $currentDeviceLabel"
                } else {
                    ""
                }
                val sessionWord = if (forecast.estimatedSessionsRemaining == 1) "session" else "sessions"
                reasons.add("~${forecast.estimatedSessionsRemaining} quiet $sessionWord (~${hrs.roundToInt().coerceAtLeast(1)}h)$deviceSuffix")
                // Slight mindful preference for approachable books when no length preference is set
                if (lengthPreference == ReadLengthPreference.ANY && hrs in 3.0..10.0) {
                    score += 4.0
                }
            } else if (bookGenres.isNotEmpty() && reasons.isEmpty()) {
                reasons.add("Fresh unread ${bookGenres.first()} on your shelf")
            }

            if (reasons.isEmpty()) {
                reasons.add("Ready on your shelf")
            }

            NextReadSuggestion(
                book = book,
                score = score,
                estimatedMinutes = estMins,
                estimatedSessions = forecast.estimatedSessionsRemaining,
                typicalSessionMinutes = forecast.typicalSessionMinutes,
                reasons = reasons
            )
        }

        return scored
            .sortedWith(
                compareByDescending<NextReadSuggestion> { it.score }
                    .thenBy { it.book.title.lowercase() }
            )
            .take(limit)
    }
}
