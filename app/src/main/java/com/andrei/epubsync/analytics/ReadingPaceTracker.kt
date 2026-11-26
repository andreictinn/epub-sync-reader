package com.andrei.epubsync.analytics

import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PaceEstimate(
    val progressionPerMinute: Double,
    val estimatedMinutesRemaining: Int?,
    val totalActiveMinutes: Long
)

class ReadingPaceTracker(
    private val libraryDao: LibraryDao,
    private val deviceId: String,
    private val deviceLabel: String,
    private val idleCutoffMs: Long = 150_000L
) {
    private val tag = "ReadingPaceTracker"

    private var activeBookHash: String? = null
    private var sessionStartMs: Long = 0L
    private var lastActivityMs: Long = 0L
    private var accumulatedActiveMs: Long = 0L
    private var startProgression: Double = 0.0
    private var latestProgression: Double = 0.0

    @Synchronized
    fun startSession(
        bookHash: String,
        currentProgression: Double,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (activeBookHash == bookHash) return
        activeBookHash = bookHash
        sessionStartMs = nowMs
        lastActivityMs = nowMs
        accumulatedActiveMs = 0L
        startProgression = currentProgression.coerceIn(0.0, 1.0)
        latestProgression = startProgression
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
                activeBookHash = null

                if (duration >= 10_000L) {
                    ReadingSessionEntity(
                        bookHash = bookHash,
                        deviceId = deviceId,
                        deviceLabel = deviceLabel,
                        startedAtEpochMs = startMs,
                        endedAtEpochMs = nowMs,
                        activeDurationMs = duration,
                        startProgression = startProg,
                        endProgression = endProg,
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
                    "Logged session ${snapshot.activeDurationMs / 1000}s for ${snapshot.bookHash.take(8)} " +
                        "(${"%.1f".format(snapshot.startProgression * 100)}% -> ${"%.1f".format(snapshot.endProgression * 100)}%)"
                )
            }
        }

    fun estimatePace(
        sessions: List<ReadingSessionEntity>,
        currentProgression: Double
    ): PaceEstimate {
        val totalActiveMs = sessions.sumOf { it.activeDurationMs }
        val totalMinutes = (totalActiveMs / 60_000.0).coerceAtLeast(0.001)
        val totalDeltaProg = sessions.sumOf { s ->
            (s.endProgression - s.startProgression).coerceAtLeast(0.0)
        }
        val ratePerMin = if (totalActiveMs >= 30_000L && totalDeltaProg > 0.001) {
            totalDeltaProg / totalMinutes
        } else {
            0.0
        }
        val remainingFraction = (1.0 - currentProgression).coerceIn(0.0, 1.0)
        val minutesRemaining = if (ratePerMin > 0.00001 && remainingFraction > 0.0) {
            (remainingFraction / ratePerMin).toInt().coerceAtLeast(1)
        } else {
            null
        }
        return PaceEstimate(
            progressionPerMinute = ratePerMin,
            estimatedMinutesRemaining = minutesRemaining,
            totalActiveMinutes = totalActiveMs / 60_000L
        )
    }
}
