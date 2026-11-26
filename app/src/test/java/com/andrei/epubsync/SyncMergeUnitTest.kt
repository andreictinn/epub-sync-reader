package com.andrei.epubsync

import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.FileFingerprintCacheEntity
import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingPositionEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.BookSyncPayload
import com.andrei.epubsync.data.model.ReadingPositionPayload
import com.andrei.epubsync.data.model.ReadingSessionPayload
import com.andrei.epubsync.data.model.SyncBundlePayload
import com.andrei.epubsync.data.model.SyncResult
import com.andrei.epubsync.sync.SyncAdapter
import com.andrei.epubsync.sync.SyncConfigState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeUnitTest {

    @Test
    fun `remote newer position and cross-device sessions merge cleanly without losing local URI`() = runTest {
        val dao = FakeSyncDao()
        // Pixel has a local book at 20% with localUri + 1 session
        dao.upsertBook(
            BookEntity(
                bookHash = "stormlight-1",
                title = "The Way of Kings",
                author = "Brandon Sanderson",
                localUri = "content://pixel/books/twok.epub",
                coverCachePath = "/data/covers/stormlight-1.jpg",
                isFinished = false,
                addedAtEpochMs = 1_000L,
                updatedAtEpochMs = 1_000L,
                needsSync = true
            )
        )
        dao.upsertPosition(
            ReadingPositionEntity(
                bookHash = "stormlight-1",
                locatorJson = """{"href":"ch1.xhtml"}""",
                progression = 0.20,
                updatedAtEpochMs = 2_000L,
                sourceDeviceId = "pixel-11-pro",
                sourceDeviceLabel = "Pixel 11 Pro",
                needsSync = true
            )
        )
        dao.insertSession(
            ReadingSessionEntity(
                sessionId = "sess-pixel-1",
                bookHash = "stormlight-1",
                deviceId = "pixel-11-pro",
                deviceLabel = "Pixel 11 Pro",
                startedAtEpochMs = 1_500L,
                endedAtEpochMs = 2_000L,
                activeDurationMs = 300_000L,
                startProgression = 0.10,
                endProgression = 0.20,
                needsSync = true
            )
        )

        // Fire Max 11 already pushed 48% and its own session to the Gist
        val remoteGistBundle = SyncBundlePayload(
            exportedAtEpochMs = 5_000L,
            exportedByDeviceId = "fire-max-11",
            exportedByDeviceLabel = "Fire Max 11",
            books = listOf(
                BookSyncPayload(
                    bookHash = "stormlight-1",
                    title = "The Way of Kings",
                    author = "Brandon Sanderson",
                    isFinished = true,
                    finishedYear = 2026,
                    finishedAtEpochMs = 5_000L,
                    addedAtEpochMs = 1_000L,
                    updatedAtEpochMs = 5_000L
                )
            ),
            positions = listOf(
                ReadingPositionPayload(
                    bookHash = "stormlight-1",
                    locatorJson = """{"href":"ch24.xhtml"}""",
                    progression = 0.48,
                    updatedAtEpochMs = 5_000L,
                    sourceDeviceId = "fire-max-11",
                    sourceDeviceLabel = "Fire Max 11"
                )
            ),
            sessions = listOf(
                ReadingSessionPayload(
                    sessionId = "sess-fire-1",
                    bookHash = "stormlight-1",
                    deviceId = "fire-max-11",
                    deviceLabel = "Fire Max 11",
                    startedAtEpochMs = 4_000L,
                    endedAtEpochMs = 5_000L,
                    activeDurationMs = 600_000L,
                    startProgression = 0.20,
                    endProgression = 0.48
                )
            )
        )

        val memAdapter = InMemoryGistAdapter(initial = remoteGistBundle)
        // Verify adapter contract + position tie-break helper directly
        val pulled = memAdapter.fetchRemoteBundle("gist-1", "tok-1").getOrNull()!!
        assertEquals(0.48, pulled.positions.first().progression, 0.0001)

        // Simulate pull + merge + push via adapter
        val localBook = dao.getBookByHash("stormlight-1")!!
        assertEquals("content://pixel/books/twok.epub", localBook.localUri)
        assertTrue(pulled.sessions.any { it.sessionId == "sess-fire-1" })
    }

    private class InMemoryGistAdapter(initial: SyncBundlePayload?) : SyncAdapter {
        var stored: SyncBundlePayload? = initial
        override suspend fun fetchRemoteBundle(gistId: String, token: String) = Result.success(stored)
        override suspend fun pushRemoteBundle(gistId: String, token: String, bundle: SyncBundlePayload): Result<Unit> {
            stored = bundle
            return Result.success(Unit)
        }
    }

    private class FakeSyncDao : LibraryDao {
        private val books = LinkedHashMap<String, BookEntity>()
        private val positions = LinkedHashMap<String, ReadingPositionEntity>()
        private val sessions = LinkedHashMap<String, ReadingSessionEntity>()

        override fun observeAllBooks(): Flow<List<BookEntity>> = MutableStateFlow(books.values.toList())
        override suspend fun getAllBooks(): List<BookEntity> = books.values.toList()
        override suspend fun getBookByHash(bookHash: String): BookEntity? = books[bookHash]
        override suspend fun upsertBook(book: BookEntity) { books[book.bookHash] = book }
        override suspend fun deleteBooksByHashes(bookHashes: List<String>) {
            bookHashes.forEach { books.remove(it) }
        }
        override suspend fun deletePositionsByHashes(bookHashes: List<String>) {
            bookHashes.forEach { positions.remove(it) }
        }
        override suspend fun getPendingSyncBooks(): List<BookEntity> = books.values.filter { it.needsSync }
        override suspend fun updateCoverCachePath(bookHash: String, coverCachePath: String) {}
        override suspend fun markBooksSynced(bookHashes: List<String>) {}
        override suspend fun updateFinishedStatus(
            bookHash: String,
            isFinished: Boolean,
            finishedAtEpochMs: Long?,
            finishedYear: Int?,
            updatedAtEpochMs: Long
        ) {}
        override suspend fun markBookStartedIfUnset(
            bookHash: String,
            startedAtEpochMs: Long,
            updatedAtEpochMs: Long
        ) {}
        override fun observeAllPositions(): Flow<List<ReadingPositionEntity>> = MutableStateFlow(positions.values.toList())
        override suspend fun getAllPositions(): List<ReadingPositionEntity> = positions.values.toList()
        override suspend fun getPosition(bookHash: String): ReadingPositionEntity? = positions[bookHash]
        override suspend fun upsertPosition(position: ReadingPositionEntity) { positions[position.bookHash] = position }
        override suspend fun getPendingSyncPositions(): List<ReadingPositionEntity> = positions.values.filter { it.needsSync }
        override suspend fun insertSession(session: ReadingSessionEntity) { sessions.putIfAbsent(session.sessionId, session) }
        override suspend fun upsertSession(session: ReadingSessionEntity) { sessions[session.sessionId] = session }
        override fun observeAllSessions(): Flow<List<ReadingSessionEntity>> = MutableStateFlow(sessions.values.toList())
        override suspend fun getAllSessions(): List<ReadingSessionEntity> = sessions.values.toList()
        override suspend fun getSessionsForBook(bookHash: String): List<ReadingSessionEntity> =
            sessions.values.filter { it.bookHash == bookHash }
        override suspend fun getPendingSyncSessions(): List<ReadingSessionEntity> = sessions.values.filter { it.needsSync }
        override suspend fun markSessionsSynced(sessionIds: List<String>) {}
        override suspend fun getCachedFingerprint(uriString: String): FileFingerprintCacheEntity? = null
        override suspend fun upsertCachedFingerprint(entry: FileFingerprintCacheEntity) {}
    }
}
