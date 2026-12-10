package com.andrei.epubsync

import com.andrei.epubsync.analytics.ReadingPaceTracker
import com.andrei.epubsync.data.db.AnnotationEntity
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.FileFingerprintCacheEntity
import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingPositionEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class PaceTrackerUnitTest {

    @Test
    fun `idle gaps above 150s are excluded from active reading duration`() = runTest {
        val fakeDao = InMemoryLibraryDao()
        val tracker = ReadingPaceTracker(
            libraryDao = fakeDao,
            deviceId = "pixel-11-pro",
            deviceLabel = "Pixel 11 Pro",
            idleCutoffMs = 150_000L
        )

        val t0 = 1_000_000L
        tracker.startSession(bookHash = "abc123456789", currentProgression = 0.10, nowMs = t0)
        // 60s of active reading
        tracker.onUserInteraction(newProgression = 0.12, nowMs = t0 + 60_000L)
        // 10 minutes idle (e.g. kettle boils) -> ignored!
        tracker.onUserInteraction(newProgression = 0.13, nowMs = t0 + 660_000L)
        // 40s more active reading + 20s trailing before closing
        tracker.onUserInteraction(newProgression = 0.15, nowMs = t0 + 700_000L)
        tracker.finishAndPersistSession(nowMs = t0 + 720_000L)

        assertEquals(1, fakeDao.sessions.size)
        val saved = fakeDao.sessions.first()
        // Expected active time = 60s + 40s + 20s = 120_000 ms (2 minutes, NOT 12 minutes!)
        assertEquals(120_000L, saved.activeDurationMs)

        val estimate = tracker.estimatePace(fakeDao.sessions, currentProgression = 0.15)
        assertEquals(2L, estimate.totalActiveMinutes)
        assertNotNull(estimate.estimatedMinutesRemaining)
    }

    @Test
    fun `long uninterrupted sessions over 25k words count toward WPM while fast flipping outliers are excluded`() {
        val fakeDao = InMemoryLibraryDao()
        val tracker = ReadingPaceTracker(
            libraryDao = fakeDao,
            deviceId = "pixel-11-pro",
            deviceLabel = "Pixel 11 Pro"
        )

        val longMarathonSession = ReadingSessionEntity(
            sessionId = "marathon-1",
            bookHash = "epic-book",
            deviceId = "pixel-11-pro",
            deviceLabel = "Pixel 11 Pro",
            startedAtEpochMs = 1_000L,
            endedAtEpochMs = 7_201_000L,
            activeDurationMs = 7_200_000L, // 120 minutes
            startProgression = 0.0,
            endProgression = 0.36,
            estimatedWordsRead = 36_000 // 300 WPM over 2 hours
        )
        val fastFlipOutlier = ReadingSessionEntity(
            sessionId = "flip-1",
            bookHash = "epic-book",
            deviceId = "pixel-11-pro",
            deviceLabel = "Pixel 11 Pro",
            startedAtEpochMs = 8_000_000L,
            endedAtEpochMs = 8_060_000L,
            activeDurationMs = 60_000L, // 1 minute
            startProgression = 0.36,
            endProgression = 0.56,
            estimatedWordsRead = 20_000 // 20,000 WPM — clearly flipping pages
        )

        val estimate = tracker.estimatePace(
            bookSessions = listOf(longMarathonSession, fastFlipOutlier),
            currentProgression = 0.50,
            allSessions = listOf(longMarathonSession, fastFlipOutlier),
            bookEstimatedTotalWords = 100_000
        )

        assertEquals(300, estimate.estimatedWordsPerMinute)
        assertEquals(166, estimate.estimatedMinutesRemaining)
    }

    private class InMemoryLibraryDao : LibraryDao {
        val sessions = mutableListOf<ReadingSessionEntity>()
        private val booksFlow = MutableStateFlow<List<BookEntity>>(emptyList())
        private val posFlow = MutableStateFlow<List<ReadingPositionEntity>>(emptyList())
        private val sessionsFlow = MutableStateFlow<List<ReadingSessionEntity>>(emptyList())

        override fun observeAllBooks(): Flow<List<BookEntity>> = booksFlow
        override suspend fun getAllBooks(): List<BookEntity> = emptyList()
        override suspend fun getBookByHash(bookHash: String): BookEntity? = null
        override suspend fun upsertBook(book: BookEntity) {}
        override suspend fun deleteBooksByHashes(bookHashes: List<String>) {}
        override suspend fun deletePositionsByHashes(bookHashes: List<String>) {}
        override suspend fun getPendingSyncBooks(): List<BookEntity> = emptyList()
        override suspend fun updateCoverCachePath(bookHash: String, coverCachePath: String) {}
        override suspend fun updateEstimatedTotalWords(bookHash: String, estimatedTotalWords: Int, updatedAtEpochMs: Long) {}
        override suspend fun markBooksSynced(bookHashes: List<String>) {}
        override suspend fun updateFinishedStatus(
            bookHash: String,
            isFinished: Boolean,
            finishedAtEpochMs: Long?,
            finishedYear: Int?,
            updatedAtEpochMs: Long
        ) {}
        override suspend fun updateBookOrganization(
            bookHash: String,
            genresJson: String?,
            isFinished: Boolean,
            finishedAtEpochMs: Long?,
            finishedYear: Int?,
            updatedAtEpochMs: Long
        ) {}
        override suspend fun updateBookDetailsAndOrganization(
            bookHash: String,
            title: String,
            author: String?,
            genresJson: String?,
            isFinished: Boolean,
            finishedAtEpochMs: Long?,
            finishedYear: Int?,
            isDnf: Boolean,
            dnfAtEpochMs: Long?,
            rating: Int?,
            ratedAtEpochMs: Long?,
            ratingTagsJson: String?,
            updatedAtEpochMs: Long
        ) {}
        override suspend fun updateBookRatingAndFinish(
            bookHash: String,
            isFinished: Boolean,
            finishedAtEpochMs: Long?,
            finishedYear: Int?,
            rating: Int?,
            ratedAtEpochMs: Long?,
            ratingTagsJson: String?,
            updatedAtEpochMs: Long
        ) {}
        override suspend fun clearLocalFile(bookHash: String) {}
        override suspend fun updateSuggestedGenres(bookHash: String, suggestedGenresJson: String?) {}
        override suspend fun markBookStartedIfUnset(
            bookHash: String,
            startedAtEpochMs: Long,
            updatedAtEpochMs: Long
        ) {}
        override fun observeAllPositions(): Flow<List<ReadingPositionEntity>> = posFlow
        override suspend fun getAllPositions(): List<ReadingPositionEntity> = emptyList()
        override suspend fun getPosition(bookHash: String): ReadingPositionEntity? = null
        override suspend fun upsertPosition(position: ReadingPositionEntity) {}
        override suspend fun getPendingSyncPositions(): List<ReadingPositionEntity> = emptyList()
        override suspend fun insertSession(session: ReadingSessionEntity) {
            sessions.add(session)
        }
        override suspend fun upsertSession(session: ReadingSessionEntity) {
            sessions.add(session)
        }
        override fun observeAllSessions(): Flow<List<ReadingSessionEntity>> = sessionsFlow
        override suspend fun getAllSessions(): List<ReadingSessionEntity> = sessions
        override suspend fun getSessionsForBook(bookHash: String): List<ReadingSessionEntity> = sessions
        override suspend fun getPendingSyncSessions(): List<ReadingSessionEntity> = sessions
        override suspend fun markSessionsSynced(sessionIds: List<String>) {}
        override suspend fun updateSessionDeviceLabel(deviceId: String, newLabel: String) {}
        override suspend fun updatePositionDeviceLabel(deviceId: String, newLabel: String) {}
        override fun observeActiveAnnotationsForBook(bookHash: String): Flow<List<AnnotationEntity>> = MutableStateFlow(emptyList())
        override fun observeAllActiveAnnotations(): Flow<List<AnnotationEntity>> = MutableStateFlow(emptyList())
        override suspend fun getAllAnnotations(): List<AnnotationEntity> = emptyList()
        override suspend fun upsertAnnotation(annotation: AnnotationEntity) {}
        override suspend fun softDeleteAnnotation(annotationId: String, updatedAtEpochMs: Long) {}
        override suspend fun softDeleteAnnotationsForBooks(bookHashes: List<String>, updatedAtEpochMs: Long) {}
        override suspend fun markAnnotationsSynced(annotationIds: List<String>) {}
        override suspend fun getCachedFingerprint(uriString: String): FileFingerprintCacheEntity? = null
        override suspend fun upsertCachedFingerprint(entry: FileFingerprintCacheEntity) {}
        override suspend fun deleteCachedFingerprintsByHashes(bookHashes: List<String>) {}
    }
}
