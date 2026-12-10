package com.andrei.epubsync.analytics

import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PaceEstimate(
    val progressionPerMinute: Double,
    val estimatedWordsPerMinute: Int?,
    val estimatedMinutesRemaining: Int?,
    val totalActiveMinutes: Long
)

class ReadingPaceTracker(
    private val libraryDao: LibraryDao,
    private val deviceId: String,
    @Volatile var deviceLabel: String,
    private val idleCutoffMs: Long = 150_000L
) {
    private val tag = "ReadingPaceTracker"

    private var activeBookHash: String? = null
    private var activeFontLabel: String? = null
    private var activeBookTotalWords: Int? = null
    private var sessionStartMs: Long = 0L
    private var lastActivityMs: Long = 0L
    private var accumulatedActiveMs: Long = 0L
    private var startProgression: Double = 0.0
    private var latestProgression: Double = 0.0

    @Synchronized
    fun startSession(
        bookHash: String,
        currentProgression: Double,
        fontLabel: String? = null,
        bookEstimatedTotalWords: Int? = null,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (activeBookHash == bookHash) {
            if (bookEstimatedTotalWords != null) activeBookTotalWords = bookEstimatedTotalWords
            if (fontLabel != null && activeFontLabel == null) activeFontLabel = fontLabel
            return
        }
        activeBookHash = bookHash
        activeFontLabel = fontLabel
        activeBookTotalWords = bookEstimatedTotalWords
        sessionStartMs = nowMs
        lastActivityMs = nowMs
        accumulatedActiveMs = 0L
        startProgression = currentProgression.coerceIn(0.0, 1.0)
        latestProgression = startProgression
    }

    @Synchronized
    fun updateBookTotalWords(totalWords: Int) {
        activeBookTotalWords = totalWords
    }

    /**
     * When the user switches fonts mid-session, cleanly flushes the prior segment under the old
     * font and starts a fresh segment under the new font so font WPM experiment logs stay pure.
     */
    suspend fun switchFontMidSession(
        newFontLabel: String,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val currentHash = synchronized(this) {
            if (activeBookHash == null || activeFontLabel == newFontLabel) return
            activeBookHash
        } ?: return

        val progSnapshot = synchronized(this) { latestProgression }
        val wordsSnapshot = synchronized(this) { activeBookTotalWords }
        finishAndPersistSession(nowMs = nowMs)
        startSession(
            bookHash = currentHash,
            currentProgression = progSnapshot,
            fontLabel = newFontLabel,
            bookEstimatedTotalWords = wordsSnapshot,
            nowMs = nowMs
        )
    }

    @Synchronized
    fun onUserInteraction(
        newProgression: Double,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (activeBookHash == null) return
        val deltaMs = nowMs - lastActivityMs
        if (deltaMs in 1..idleCutoffMs) {
            accumulatedActiveMs += deltaMs
        }
        lastActivityMs = nowMs
        latestProgression = newProgression.coerceIn(0.0, 1.0)
    }

    suspend fun finishAndPersistSession(nowMs: Long = System.currentTimeMillis()) =
        withContext(Dispatchers.IO) {
            val snapshot: ReadingSessionEntity? = synchronized(this@ReadingPaceTracker) {
                val bookHash = activeBookHash ?: return@synchronized null
                val trailingMs = nowMs - lastActivityMs
                if (trailingMs in 1..idleCutoffMs) {
                    accumulatedActiveMs += trailingMs
                }
                val duration = accumulatedActiveMs
                val startMs = sessionStartMs
                val startProg = startProgression
                val endProg = latestProgression
                val font = activeFontLabel
                val totalWords = activeBookTotalWords
                activeBookHash = null

                if (duration >= 10_000L) {
                    val deltaProg = (endProg - startProg).coerceAtLeast(0.0)
                    val wordsRead = if (totalWords != null && totalWords > 0 && deltaProg > 0.0) {
                        (deltaProg * totalWords).toInt().takeIf { it > 0 }
                    } else {
                        null
                    }
                    ReadingSessionEntity(
                        bookHash = bookHash,
                        deviceId = deviceId,
                        deviceLabel = deviceLabel,
                        startedAtEpochMs = startMs,
                        endedAtEpochMs = nowMs,
                        activeDurationMs = duration,
                        startProgression = startProg,
                        endProgression = endProg,
                        fontFamily = font,
                        estimatedWordsRead = wordsRead,
                        needsSync = true
                    )
                } else {
                    null
                }
            }

            if (snapshot != null) {
                libraryDao.insertSession(snapshot)
                DiagnosticsLogger.log(
                    "INFO",
                    tag,
                    "Logged session ${snapshot.activeDurationMs / 1000}s [${snapshot.fontFamily ?: "default"}] " +
                        "words=${snapshot.estimatedWordsRead ?: 0} for ${snapshot.bookHash.take(8)}"
                )
            }
        }

    /**
     * Estimates remaining reading time using cross-book Global WPM (normalised by book word length)
     * whenever available, falling back to single-book progression rate.
     */
    fun estimatePace(
        bookSessions: List<ReadingSessionEntity>,
        currentProgression: Double,
        allSessions: List<ReadingSessionEntity> = bookSessions,
        bookEstimatedTotalWords: Int? = null
    ): PaceEstimate {
        val bookActiveMs = bookSessions.sumOf { it.activeDurationMs }
        val remainingFraction = (1.0 - currentProgression).coerceIn(0.0, 1.0)

        // 1. Cross-book WPM model (works from page 1 of any book once you have >= 30s of reading history!)
        val wordBearingSessions = allSessions.filter { s ->
            val words = s.estimatedWordsRead ?: 0
            if (words < 10 || s.activeDurationMs < 15_000L) return@filter false
            val sessionWpm = words / (s.activeDurationMs / 60_000.0)
            sessionWpm in 50.0..1200.0
        }
        val globalWordMs = wordBearingSessions.sumOf { it.activeDurationMs }
        val globalWords = wordBearingSessions.sumOf { it.estimatedWordsRead ?: 0 }
        val globalWpm = if (globalWordMs >= 30_000L && globalWords >= 40) {
            (globalWords / (globalWordMs / 60_000.0)).coerceIn(60.0, 900.0)
        } else {
            null
        }

        if (globalWpm != null && bookEstimatedTotalWords != null && bookEstimatedTotalWords > 0) {
            val remainingWords = remainingFraction * bookEstimatedTotalWords
            val minsLeft = if (remainingWords > 1.0) {
                (remainingWords / globalWpm).toInt().coerceAtLeast(1)
            } else {
                0
            }
            return PaceEstimate(
                progressionPerMinute = globalWpm / bookEstimatedTotalWords.toDouble(),
                estimatedWordsPerMinute = globalWpm.toInt(),
                estimatedMinutesRemaining = if (remainingFraction > 0.0) minsLeft else null,
                totalActiveMinutes = bookActiveMs / 60_000L
            )
        }

        // 2. Fallback: single-book progression rate
        val totalMinutes = (bookActiveMs / 60_000.0).coerceAtLeast(0.001)
        val totalDeltaProg = bookSessions.sumOf { s ->
            (s.endProgression - s.startProgression).coerceAtLeast(0.0)
        }
        val ratePerMin = if (bookActiveMs >= 30_000L && totalDeltaProg > 0.001) {
            totalDeltaProg / totalMinutes
        } else {
            0.0
        }
        val minutesRemaining = if (ratePerMin > 0.00001 && remainingFraction > 0.0) {
            (remainingFraction / ratePerMin).toInt().coerceAtLeast(1)
        } else {
            null
        }
        return PaceEstimate(
            progressionPerMinute = ratePerMin,
            estimatedWordsPerMinute = globalWpm?.toInt(),
            estimatedMinutesRemaining = minutesRemaining,
            totalActiveMinutes = bookActiveMs / 60_000L
        )
    }
}
