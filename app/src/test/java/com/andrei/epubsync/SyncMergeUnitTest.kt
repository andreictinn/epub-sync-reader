package com.andrei.epubsync

import com.andrei.epubsync.data.db.AnnotationEntity
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.FileFingerprintCacheEntity
import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingPositionEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.BookGenres
import com.andrei.epubsync.data.model.BookRatingTags
import com.andrei.epubsync.data.model.BookSyncPayload
import com.andrei.epubsync.data.model.ReadingPositionPayload
import com.andrei.epubsync.data.model.ReadingSessionPayload
import com.andrei.epubsync.data.model.SyncBundlePayload
import com.andrei.epubsync.data.model.SyncResult
import com.andrei.epubsync.data.model.genreList
import com.andrei.epubsync.data.model.ratingTagList
import com.andrei.epubsync.sync.SyncAdapter
import com.andrei.epubsync.sync.SyncConfigState
import com.andrei.epubsync.sync.SyncEngine
import com.andrei.epubsync.sync.SyncStateStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeUnitTest {

    @Test
    fun `syncNow merges newer remote position, finished status, and cross-device sessions while preserving localUri`() = runTest {
        val dao = FakeSyncDao()
        dao.upsertBook(
            BookEntity(
                bookHash = "stormlight-1",
                title = "The Way of Kings",
                author = "Brandon Sanderson",
                localUri = "file:///storage/emulated/0/books/twok.epub",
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
                sourceDeviceLabel = "Google Pixel 11 Pro",
                needsSync = true
            )
        )
        dao.insertSession(
            ReadingSessionEntity(
                sessionId = "sess-pixel-1",
                bookHash = "stormlight-1",
                deviceId = "pixel-11-pro",
                deviceLabel = "Google Pixel 11 Pro",
                startedAtEpochMs = 1_500L,
                endedAtEpochMs = 2_000L,
                activeDurationMs = 300_000L,
                startProgression = 0.10,
                endProgression = 0.20,
                needsSync = true
            )
        )

        val remoteGistBundle = SyncBundlePayload(
            schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = 5_000L,
            exportedByDeviceId = "fire-max-11",
            exportedByDeviceLabel = "Amazon Fire Max 11",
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
                    sourceDeviceLabel = "Amazon Fire Max 11"
                )
            ),
            sessions = listOf(
                ReadingSessionPayload(
                    sessionId = "sess-fire-1",
                    bookHash = "stormlight-1",
                    deviceId = "fire-max-11",
                    deviceLabel = "Amazon Fire Max 11",
                    startedAtEpochMs = 4_000L,
                    endedAtEpochMs = 5_000L,
                    activeDurationMs = 600_000L,
                    startProgression = 0.20,
                    endProgression = 0.48
                )
            )
        )

        val adapter = InMemoryGistAdapter(initial = remoteGistBundle)
        val stateStore = FakeSyncStateStore()
        val engine = SyncEngine(
            libraryDao = dao,
            adapter = adapter,
            prefsStore = stateStore,
            localDeviceId = "pixel-11-pro",
            localDeviceLabel = "Google Pixel 11 Pro"
        )

        val result = engine.syncNow()
        assertTrue(result is SyncResult.Success)

        val mergedBook = dao.getBookByHash("stormlight-1")!!
        assertEquals("file:///storage/emulated/0/books/twok.epub", mergedBook.localUri)
        assertTrue(mergedBook.isFinished)
        assertEquals(2026, mergedBook.finishedYear)

        val mergedPos = dao.getPosition("stormlight-1")!!
        assertEquals(0.48, mergedPos.progression, 0.0001)
        assertEquals("Amazon Fire Max 11", mergedPos.sourceDeviceLabel)

        val allSessions = dao.getAllSessions()
        assertEquals(2, allSessions.size)
        assertEquals(2, adapter.stored!!.sessions.size)
    }

    @Test
    fun `syncNow propagates tombstones and deletes pruned duplicate books without resurrecting`() = runTest {
        val dao = FakeSyncDao()
        dao.upsertBook(
            BookEntity(
                bookHash = "dup-1984",
                title = "1984",
                author = "George Orwell",
                addedAtEpochMs = 1_000L,
                updatedAtEpochMs = 1_000L
            )
        )
        dao.upsertBook(
            BookEntity(
                bookHash = "keep-1984",
                title = "Nineteen Eighty-Four",
                author = "George Orwell",
                addedAtEpochMs = 1_000L,
                updatedAtEpochMs = 1_000L
            )
        )

        val remote = SyncBundlePayload(
            schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = 2_000L,
            exportedByDeviceId = "fire-max-11",
            exportedByDeviceLabel = "Amazon Fire Max 11",
            books = listOf(
                BookSyncPayload(
                    bookHash = "dup-1984",
                    title = "1984",
                    author = "George Orwell",
                    addedAtEpochMs = 1_000L,
                    updatedAtEpochMs = 1_000L
                )
            ),
            deletedBookHashes = listOf("dup-1984")
        )

        val adapter = InMemoryGistAdapter(initial = remote)
        val stateStore = FakeSyncStateStore()
        val engine = SyncEngine(
            libraryDao = dao,
            adapter = adapter,
            prefsStore = stateStore,
            localDeviceId = "pixel-11-pro",
            localDeviceLabel = "Google Pixel 11 Pro"
        )

        val res = engine.syncNow()
        assertTrue(res is SyncResult.Success)
        assertNull(dao.getBookByHash("dup-1984"))
        assertTrue(stateStore.getTombstoneBookHashes().contains("dup-1984"))
        assertFalse(adapter.stored!!.books.any { it.bookHash == "dup-1984" })
        assertTrue(adapter.stored!!.deletedBookHashes.contains("dup-1984"))
    }

    @Test
    fun `syncNow refuses to overwrite remote bundle from newer schemaVersion`() = runTest {
        val dao = FakeSyncDao()
        val futureRemote = SyncBundlePayload(
            schemaVersion = 99,
            exportedAtEpochMs = 10_000L,
            exportedByDeviceId = "future-device",
            exportedByDeviceLabel = "Future App",
            deletedBookHashes = listOf("keep-this-tombstone")
        )
        val adapter = InMemoryGistAdapter(initial = futureRemote)
        val engine = SyncEngine(
            libraryDao = dao,
            adapter = adapter,
            prefsStore = FakeSyncStateStore(),
            localDeviceId = "old-device",
            localDeviceLabel = "Old App"
        )

        val res = engine.syncNow(forcePushEvenIfClean = true)
        assertTrue(res is SyncResult.Error)
        assertEquals(0, adapter.pushCount)
        assertEquals(listOf("keep-this-tombstone"), adapter.stored!!.deletedBookHashes)
    }

    @Test
    fun `syncNow merges cross-device highlights, bookmarks, and soft-deletes while preserving font WPM fields`() = runTest {
        val dao = FakeSyncDao()
        dao.upsertAnnotation(
            AnnotationEntity(
                annotationId = "hl-local-1",
                bookHash = "stormlight-1",
                kind = AnnotationEntity.KIND_HIGHLIGHT,
                locatorJson = """{"href":"ch1.xhtml"}""",
                progression = 0.12,
                selectedText = "Journey before destination.",
                colorHex = "#FFF59D",
                sourceDeviceLabel = "Google Pixel 11 Pro",
                createdAtEpochMs = 1_000L,
                updatedAtEpochMs = 1_000L,
                isDeleted = false,
                needsSync = true
            )
        )
        dao.upsertAnnotation(
            AnnotationEntity(
                annotationId = "bm-deleted-remotely",
                bookHash = "stormlight-1",
                kind = AnnotationEntity.KIND_BOOKMARK,
                locatorJson = """{"href":"ch2.xhtml"}""",
                progression = 0.25,
                sourceDeviceLabel = "Google Pixel 11 Pro",
                createdAtEpochMs = 1_000L,
                updatedAtEpochMs = 1_000L,
                isDeleted = false,
                needsSync = false
            )
        )

        val remote = SyncBundlePayload(
            schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = 4_000L,
            exportedByDeviceId = "fire-max-11",
            exportedByDeviceLabel = "Amazon Fire Max 11",
            sessions = listOf(
                ReadingSessionPayload(
                    sessionId = "sess-font-1",
                    bookHash = "stormlight-1",
                    deviceId = "fire-max-11",
                    deviceLabel = "Amazon Fire Max 11",
                    startedAtEpochMs = 2_000L,
                    endedAtEpochMs = 3_800L,
                    activeDurationMs = 1_800_000L,
                    startProgression = 0.10,
                    endProgression = 0.18,
                    fontFamily = "Literata",
                    estimatedWordsRead = 8_400
                )
            ),
            annotations = listOf(
                com.andrei.epubsync.data.model.AnnotationSyncPayload(
                    annotationId = "bm-deleted-remotely",
                    bookHash = "stormlight-1",
                    kind = AnnotationEntity.KIND_BOOKMARK,
                    locatorJson = """{"href":"ch2.xhtml"}""",
                    progression = 0.25,
                    sourceDeviceLabel = "Google Pixel 11 Pro",
                    createdAtEpochMs = 1_000L,
                    updatedAtEpochMs = 3_500L,
                    isDeleted = true
                ),
                com.andrei.epubsync.data.model.AnnotationSyncPayload(
                    annotationId = "bm-fire-new",
                    bookHash = "stormlight-1",
                    kind = AnnotationEntity.KIND_BOOKMARK,
                    locatorJson = """{"href":"ch5.xhtml"}""",
                    progression = 0.44,
                    sourceDeviceLabel = "Amazon Fire Max 11",
                    createdAtEpochMs = 3_600L,
                    updatedAtEpochMs = 3_600L,
                    isDeleted = false
                )
            )
        )

        val adapter = InMemoryGistAdapter(initial = remote)
        val engine = SyncEngine(
            libraryDao = dao,
            adapter = adapter,
            prefsStore = FakeSyncStateStore(),
            localDeviceId = "pixel-11-pro",
            localDeviceLabel = "Google Pixel 11 Pro"
        )

        val res = engine.syncNow()
        assertTrue(res is SyncResult.Success)

        val allAnnotations = dao.getAllAnnotations().associateBy { it.annotationId }
        assertEquals(3, allAnnotations.size)
        assertFalse(allAnnotations["hl-local-1"]!!.isDeleted)
        assertTrue(allAnnotations["bm-deleted-remotely"]!!.isDeleted)
        assertFalse(allAnnotations["bm-fire-new"]!!.isDeleted)

        val syncedSession = dao.getAllSessions().single()
        assertEquals("Literata", syncedSession.fontFamily)
        assertEquals(8_400, syncedSession.estimatedWordsRead)
        assertEquals(3, adapter.stored!!.annotations.size)
    }

    @Test
    fun `syncNow merges newer remote genres and moved finishedYear cleanly`() = runTest {
        val dao = FakeSyncDao()
        dao.upsertBook(
            BookEntity(
                bookHash = "dune-1",
                title = "Dune",
                author = "Frank Herbert",
                isFinished = true,
                finishedYear = 2024,
                finishedAtEpochMs = 2_000L,
                genresJson = BookGenres.encodeGenres(listOf("Fiction")),
                addedAtEpochMs = 1_000L,
                updatedAtEpochMs = 2_000L,
                needsSync = false
            )
        )

        val remote = SyncBundlePayload(
            schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = 5_000L,
            exportedByDeviceId = "fire-max-11",
            exportedByDeviceLabel = "Amazon Fire Max 11",
            books = listOf(
                BookSyncPayload(
                    bookHash = "dune-1",
                    title = "Dune",
                    author = "Frank Herbert",
                    isFinished = true,
                    finishedYear = 2025,
                    finishedAtEpochMs = 2_000L,
                    genres = listOf("Sci-Fi", "Classics"),
                    addedAtEpochMs = 1_000L,
                    updatedAtEpochMs = 5_000L
                )
            )
        )

        val adapter = InMemoryGistAdapter(initial = remote)
        val engine = SyncEngine(
            libraryDao = dao,
            adapter = adapter,
            prefsStore = FakeSyncStateStore(),
            localDeviceId = "pixel-11-pro",
            localDeviceLabel = "Google Pixel 11 Pro"
        )

        val res = engine.syncNow()
        assertTrue(res is SyncResult.Success)

        val merged = dao.getBookByHash("dune-1")!!
        assertEquals(2025, merged.finishedYear)
        assertEquals(listOf("Sci-Fi", "Classics"), merged.genreList())
    }

    @Test
    fun `syncNow propagates renamed title and author to other devices and removes tombstoned books while preserving sessions`() = runTest {
        val dao = FakeSyncDao()
        dao.upsertBook(
            BookEntity(
                bookHash = "dune-1",
                title = "Dune_v2_final",
                author = "Herbert, Frank",
                localUri = "file:///storage/emulated/0/Books/dune.epub",
                addedAtEpochMs = 1_000L,
                updatedAtEpochMs = 1_000L,
                needsSync = false
            )
        )
        dao.upsertBook(
            BookEntity(
                bookHash = "junk-book",
                title = "Sample PDF Converted",
                localUri = "file:///storage/emulated/0/Books/sample.epub",
                addedAtEpochMs = 1_000L,
                updatedAtEpochMs = 1_000L,
                needsSync = false
            )
        )
        dao.insertSession(
            ReadingSessionEntity(
                sessionId = "sess-junk-1",
                bookHash = "junk-book",
                deviceId = "pixel",
                deviceLabel = "Pixel",
                startedAtEpochMs = 2_000L,
                endedAtEpochMs = 2_600L,
                activeDurationMs = 60_000L,
                startProgression = 0.0,
                endProgression = 0.05,
                needsSync = false
            )
        )

        val remoteBundle = SyncBundlePayload(
            schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = 5_000L,
            exportedByDeviceId = "pixel",
            exportedByDeviceLabel = "Pixel",
            books = listOf(
                BookSyncPayload(
                    bookHash = "dune-1",
                    title = "Dune",
                    author = "Frank Herbert",
                    addedAtEpochMs = 1_000L,
                    updatedAtEpochMs = 5_000L
                )
            ),
            deletedBookHashes = listOf("junk-book")
        )

        val stateStore = FakeSyncStateStore()
        val adapter = InMemoryGistAdapter(initial = remoteBundle)
        val engine = SyncEngine(dao, adapter, stateStore, "tablet", "Fire Max 11")

        val result = engine.syncNow()
        assertTrue(result is SyncResult.Success)

        val renamed = dao.getBookByHash("dune-1")!!
        assertEquals("Dune", renamed.title)
        assertEquals("Frank Herbert", renamed.author)
        assertEquals("file:///storage/emulated/0/Books/dune.epub", renamed.localUri)

        // Tombstoned book is removed locally, while reading session history is preserved
        assertNull(dao.getBookByHash("junk-book"))
        assertTrue("junk-book" in stateStore.getTombstoneBookHashes())
        assertEquals(1, dao.getAllSessions().size)
    }

    private class FakeSyncStateStore : SyncStateStore {
        private val _state = MutableStateFlow(SyncConfigState(gistId = "g1", githubToken = "t1"))
        override val state: StateFlow<SyncConfigState> = _state
        private val tombstones = LinkedHashSet<String>()
        private var pendingReset = false

        override fun recordSyncOutcome(summary: String, syncedAtEpochMs: Long?) {
            _state.value = _state.value.copy(
                lastSyncEpochMs = syncedAtEpochMs ?: _state.value.lastSyncEpochMs,
                lastSyncSummary = summary
            )
        }

        override fun getTombstoneBookHashes(): Set<String> = tombstones.toSet()
        override fun addTombstoneBookHashes(hashes: Collection<String>) { tombstones.addAll(hashes) }
        override fun clearTombstoneBookHashes() {
            tombstones.clear()
            pendingReset = true
        }
        override fun isPendingRemoteTombstoneReset(): Boolean = pendingReset
        override fun clearRemoteTombstoneResetPending() { pendingReset = false }
    }

    private class InMemoryGistAdapter(initial: SyncBundlePayload?) : SyncAdapter {
        var stored: SyncBundlePayload? = initial
        var pushCount: Int = 0
        override suspend fun fetchRemoteBundle(gistId: String, token: String) = Result.success(stored)
        override suspend fun pushRemoteBundle(gistId: String, token: String, bundle: SyncBundlePayload): Result<Unit> {
            stored = bundle
            pushCount++
            return Result.success(Unit)
        }
    }

    @Test
    fun `syncNow merges ratings, canonical rating tags, and enforces finished vs DNF exclusivity`() = runTest {
        val dao = FakeSyncDao()
        dao.upsertBook(
            BookEntity(
                bookHash = "book-rated",
                title = "Project Hail Mary",
                author = "Andy Weir",
                isFinished = false,
                isDnf = true,
                dnfAtEpochMs = 1_500L,
                addedAtEpochMs = 1_000L,
                updatedAtEpochMs = 1_500L,
                needsSync = false
            )
        )
        dao.upsertBook(
            BookEntity(
                bookHash = "book-dnf",
                title = "Dense Treatise",
                author = "A. Author",
                isFinished = false,
                isDnf = true,
                dnfAtEpochMs = 4_000L,
                rating = 2,
                ratedAtEpochMs = 4_000L,
                ratingTagsJson = BookRatingTags.encodeTags(listOf("Slow pace", "Not my vibe")),
                addedAtEpochMs = 1_000L,
                updatedAtEpochMs = 4_000L,
                needsSync = true
            )
        )

        val remote = SyncBundlePayload(
            schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = 5_000L,
            exportedByDeviceId = "fire-max-11",
            exportedByDeviceLabel = "Amazon Fire Max 11",
            books = listOf(
                BookSyncPayload(
                    bookHash = "book-rated",
                    title = "Project Hail Mary",
                    author = "Andy Weir",
                    isFinished = true,
                    finishedAtEpochMs = 5_000L,
                    finishedYear = 2026,
                    // Even if remote payload erroneously sets both, merge enforces mutual exclusivity
                    isDnf = true,
                    dnfAtEpochMs = 1_500L,
                    rating = 5,
                    ratedAtEpochMs = 5_000L,
                    ratingTags = listOf("Page-turner", "Compelling characters", "invalid-freeform-tag"),
                    addedAtEpochMs = 1_000L,
                    updatedAtEpochMs = 5_000L
                )
            )
        )

        val adapter = InMemoryGistAdapter(initial = remote)
        val engine = SyncEngine(
            libraryDao = dao,
            adapter = adapter,
            prefsStore = FakeSyncStateStore(),
            localDeviceId = "pixel-11-pro",
            localDeviceLabel = "Google Pixel 11 Pro"
        )

        val res = engine.syncNow()
        assertTrue(res is SyncResult.Success)

        val mergedRated = dao.getBookByHash("book-rated")!!
        assertTrue(mergedRated.isFinished)
        assertFalse(mergedRated.isDnf)
        assertNull(mergedRated.dnfAtEpochMs)
        assertEquals(5, mergedRated.rating)
        assertEquals(listOf("Page-turner", "Compelling characters"), mergedRated.ratingTagList())

        val pushedDnf = adapter.stored!!.books.first { it.bookHash == "book-dnf" }
        assertFalse(pushedDnf.isFinished)
        assertTrue(pushedDnf.isDnf)
        assertEquals(2, pushedDnf.rating)
        assertEquals(listOf("Slow pace", "Not my vibe"), pushedDnf.ratingTags)
    }

    @Test
    fun `syncNow soft-deletes local annotations for remotely tombstoned books`() = runTest {
        val dao = FakeSyncDao()
        dao.upsertBook(
            BookEntity(
                bookHash = "deleted-book",
                title = "Old Copy",
                addedAtEpochMs = 1_000L,
                updatedAtEpochMs = 1_000L,
                needsSync = false
            )
        )
        dao.upsertAnnotation(
            AnnotationEntity(
                annotationId = "ann-orphan",
                bookHash = "deleted-book",
                kind = AnnotationEntity.KIND_HIGHLIGHT,
                locatorJson = """{"href":"ch1.xhtml"}""",
                progression = 0.2,
                selectedText = "Some quote",
                sourceDeviceLabel = "Pixel",
                createdAtEpochMs = 1_000L,
                updatedAtEpochMs = 1_000L,
                isDeleted = false,
                needsSync = false
            )
        )

        val remote = SyncBundlePayload(
            schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = 5_000L,
            exportedByDeviceId = "fire-max-11",
            exportedByDeviceLabel = "Amazon Fire Max 11",
            deletedBookHashes = listOf("deleted-book")
        )
        val engine = SyncEngine(
            libraryDao = dao,
            adapter = InMemoryGistAdapter(initial = remote),
            prefsStore = FakeSyncStateStore(),
            localDeviceId = "pixel-11-pro",
            localDeviceLabel = "Google Pixel 11 Pro"
        )

        val res = engine.syncNow()
        assertTrue(res is SyncResult.Success)
        assertNull(dao.getBookByHash("deleted-book"))
        assertTrue(dao.getAllAnnotations().single().isDeleted)
    }

    @Test
    fun `syncNow preserves needsSync when a book is edited while push is in flight`() = runTest {
        val dao = FakeSyncDao()
        dao.upsertBook(
            BookEntity(
                bookHash = "book-race",
                title = "Original Title",
                addedAtEpochMs = 1_000L,
                updatedAtEpochMs = 2_000L,
                needsSync = true
            )
        )

        val adapter = object : SyncAdapter {
            override suspend fun fetchRemoteBundle(gistId: String, token: String) =
                Result.success<SyncBundlePayload?>(null)

            override suspend fun pushRemoteBundle(
                gistId: String,
                token: String,
                bundle: SyncBundlePayload
            ): Result<Unit> {
                // Simulate a user editing the book while the HTTPS PATCH is in flight
                dao.upsertBook(
                    dao.getBookByHash("book-race")!!.copy(
                        title = "Edited Mid-Push",
                        updatedAtEpochMs = 9_999L,
                        needsSync = true
                    )
                )
                return Result.success(Unit)
            }
        }

        val engine = SyncEngine(
            libraryDao = dao,
            adapter = adapter,
            prefsStore = FakeSyncStateStore(),
            localDeviceId = "pixel-11-pro",
            localDeviceLabel = "Google Pixel 11 Pro"
        )

        val res = engine.syncNow()
        assertTrue(res is SyncResult.Success)
        val after = dao.getBookByHash("book-race")!!
        assertEquals("Edited Mid-Push", after.title)
        assertTrue(after.needsSync)
    }

    @Test
    fun `fresh device scan never overwrites remote finished status ratings or genres`() = runTest {
        val dao = FakeSyncDao()
        // Fresh device scanned the EPUB today (updatedAtEpochMs == addedAtEpochMs or 0L) with no user edits
        dao.upsertBook(
            BookEntity(
                bookHash = "book-fresh-scan",
                title = "Dune (Raw Filename)",
                author = "Frank Herbert",
                localUri = "file:///Books/dune.epub",
                addedAtEpochMs = 99_000L,
                updatedAtEpochMs = 99_000L,
                needsSync = true
            )
        )

        val remoteBundle = SyncBundlePayload(
            schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = 50_000L,
            exportedByDeviceId = "pixel-11-pro",
            exportedByDeviceLabel = "Pixel",
            books = listOf(
                BookSyncPayload(
                    bookHash = "book-fresh-scan",
                    title = "Dune",
                    author = "Frank Herbert",
                    isFinished = true,
                    finishedAtEpochMs = 45_000L,
                    finishedYear = 2026,
                    genres = listOf("Sci-Fi"),
                    rating = 5,
                    ratedAtEpochMs = 46_000L,
                    ratingTags = listOf("Great worldbuilding"),
                    addedAtEpochMs = 10_000L,
                    updatedAtEpochMs = 46_000L
                )
            )
        )

        var pushedBundle: SyncBundlePayload? = null
        val adapter = object : SyncAdapter {
            override suspend fun fetchRemoteBundle(gistId: String, token: String) =
                Result.success<SyncBundlePayload?>(remoteBundle)

            override suspend fun pushRemoteBundle(
                gistId: String,
                token: String,
                bundle: SyncBundlePayload
            ): Result<Unit> {
                pushedBundle = bundle
                return Result.success(Unit)
            }
        }

        val engine = SyncEngine(
            libraryDao = dao,
            adapter = adapter,
            prefsStore = FakeSyncStateStore(),
            localDeviceId = "honour-tab",
            localDeviceLabel = "Honour"
        )

        val res = engine.syncNow(forcePushEvenIfClean = true)
        assertTrue(res is SyncResult.Success)
        val after = dao.getBookByHash("book-fresh-scan")!!
        assertEquals("Dune", after.title)
        assertTrue(after.isFinished)
        assertEquals(2026, after.finishedYear)
        assertEquals(5, after.rating)
        assertEquals(listOf("Sci-Fi"), after.genreList())
        assertEquals("file:///Books/dune.epub", after.localUri)

        val pushedBook = pushedBundle!!.books.first { it.bookHash == "book-fresh-scan" }
        assertTrue(pushedBook.isFinished)
        assertEquals(5, pushedBook.rating)
        assertEquals(listOf("Sci-Fi"), pushedBook.genres)
    }

    @Test
    fun `opening a freshly scanned book before sync preserves remote curated metadata and merges word count`() = runTest {
        val dao = FakeSyncDao()
        dao.upsertBook(
            BookEntity(
                bookHash = "book-opened-offline",
                title = "Hyperion_raw",
                author = "Simmons, Dan",
                localUri = "file:///Books/hyperion.epub",
                addedAtEpochMs = 90_000L,
                updatedAtEpochMs = 0L,
                needsSync = true
            )
        )
        // Simulate ReaderScreen opening the book & scrolling past 0.5% offline before initial sync
        dao.updateEstimatedTotalWords("book-opened-offline", 185_000)
        dao.markBookStartedIfUnset("book-opened-offline", 91_000L)

        val remoteBundle = SyncBundlePayload(
            schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = 50_000L,
            exportedByDeviceId = "pixel-11-pro",
            exportedByDeviceLabel = "Pixel 11 Pro",
            books = listOf(
                BookSyncPayload(
                    bookHash = "book-opened-offline",
                    title = "Hyperion",
                    author = "Dan Simmons",
                    isFinished = true,
                    finishedAtEpochMs = 40_000L,
                    finishedYear = 2026,
                    genres = listOf("Sci-Fi"),
                    rating = 5,
                    ratedAtEpochMs = 40_000L,
                    addedAtEpochMs = 10_000L,
                    updatedAtEpochMs = 40_000L
                )
            )
        )

        val adapter = InMemoryGistAdapter(initial = remoteBundle)
        val engine = SyncEngine(dao, adapter, FakeSyncStateStore(), "honor-tab", "Honor Tablet")

        val res = engine.syncNow()
        assertTrue(res is SyncResult.Success)
        val merged = dao.getBookByHash("book-opened-offline")!!
        assertEquals("Hyperion", merged.title)
        assertEquals("Dan Simmons", merged.author)
        assertTrue(merged.isFinished)
        assertEquals(5, merged.rating)
        assertEquals(185_000, merged.estimatedTotalWords)
        assertEquals(91_000L, merged.startedAtEpochMs)
    }

    @Test
    fun `clearTombstoneBookHashes clears remote deletedBookHashes on next sync instead of re-importing them`() = runTest {
        val dao = FakeSyncDao()
        dao.upsertBook(
            BookEntity(
                bookHash = "restored-book",
                title = "Restored Classic",
                localUri = "file:///Books/restored.epub",
                addedAtEpochMs = 5_000L,
                updatedAtEpochMs = 5_000L,
                needsSync = true
            )
        )

        val remoteWithOldTombstone = SyncBundlePayload(
            schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
            exportedAtEpochMs = 4_000L,
            exportedByDeviceId = "pixel",
            exportedByDeviceLabel = "Pixel",
            deletedBookHashes = listOf("restored-book")
        )

        val stateStore = FakeSyncStateStore().apply {
            addTombstoneBookHashes(listOf("restored-book"))
            clearTombstoneBookHashes()
        }
        val adapter = InMemoryGistAdapter(initial = remoteWithOldTombstone)
        val engine = SyncEngine(dao, adapter, stateStore, "honor-tab", "Honor Tablet")

        val res = engine.syncNow()
        assertTrue(res is SyncResult.Success)
        assertFalse(stateStore.isPendingRemoteTombstoneReset())
        assertTrue(stateStore.getTombstoneBookHashes().isEmpty())
        assertEquals("Restored Classic", dao.getBookByHash("restored-book")?.title)
        assertTrue(adapter.stored!!.deletedBookHashes.isEmpty())
        assertEquals(1, adapter.stored!!.books.size)
    }

    private class FakeSyncDao : LibraryDao {
        private val books = LinkedHashMap<String, BookEntity>()
        private val positions = LinkedHashMap<String, ReadingPositionEntity>()
        private val sessions = LinkedHashMap<String, ReadingSessionEntity>()

        override fun observeAllBooks(): Flow<List<BookEntity>> = MutableStateFlow(books.values.toList())
        override suspend fun getAllBooks(): List<BookEntity> = books.values.toList()
        override suspend fun getBookByHash(bookHash: String): BookEntity? = books[bookHash]
        override suspend fun upsertBook(book: BookEntity) { books[book.bookHash] = book }
        override suspend fun deleteBooksByHashes(bookHashes: List<String>) { bookHashes.forEach { books.remove(it) } }
        override suspend fun deletePositionsByHashes(bookHashes: List<String>) { bookHashes.forEach { positions.remove(it) } }
        override suspend fun getPendingSyncBooks(): List<BookEntity> = books.values.filter { it.needsSync }
        override suspend fun updateCoverCachePath(bookHash: String, coverCachePath: String) {}
        override suspend fun updateEstimatedTotalWords(bookHash: String, estimatedTotalWords: Int) {
            books[bookHash]?.let {
                books[bookHash] = it.copy(estimatedTotalWords = estimatedTotalWords, needsSync = true)
            }
        }
        override suspend fun markBooksSynced(bookHashes: List<String>) {
            bookHashes.forEach { h -> books[h]?.let { books[h] = it.copy(needsSync = false) } }
        }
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
        ) {
            books[bookHash]?.let {
                books[bookHash] = it.copy(
                    genresJson = genresJson,
                    isFinished = isFinished,
                    finishedAtEpochMs = finishedAtEpochMs,
                    finishedYear = finishedYear,
                    updatedAtEpochMs = updatedAtEpochMs,
                    needsSync = true
                )
            }
        }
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
        ) {
            books[bookHash]?.let {
                books[bookHash] = it.copy(
                    title = title,
                    author = author,
                    genresJson = genresJson,
                    isFinished = isFinished,
                    finishedAtEpochMs = finishedAtEpochMs,
                    finishedYear = finishedYear,
                    isDnf = isDnf,
                    dnfAtEpochMs = dnfAtEpochMs,
                    rating = rating,
                    ratedAtEpochMs = ratedAtEpochMs,
                    ratingTagsJson = ratingTagsJson,
                    updatedAtEpochMs = updatedAtEpochMs,
                    needsSync = true
                )
            }
        }
        override suspend fun updateBookRatingAndFinish(
            bookHash: String,
            isFinished: Boolean,
            finishedAtEpochMs: Long?,
            finishedYear: Int?,
            rating: Int?,
            ratedAtEpochMs: Long?,
            ratingTagsJson: String?,
            updatedAtEpochMs: Long
        ) {
            books[bookHash]?.let {
                books[bookHash] = it.copy(
                    isFinished = isFinished,
                    finishedAtEpochMs = finishedAtEpochMs,
                    finishedYear = finishedYear,
                    isDnf = if (isFinished) false else it.isDnf,
                    dnfAtEpochMs = if (isFinished) null else it.dnfAtEpochMs,
                    rating = rating,
                    ratedAtEpochMs = ratedAtEpochMs,
                    ratingTagsJson = ratingTagsJson,
                    updatedAtEpochMs = updatedAtEpochMs,
                    needsSync = true
                )
            }
        }
        override suspend fun clearLocalFile(bookHash: String) {
            books[bookHash]?.let { books[bookHash] = it.copy(localUri = null) }
        }
        override suspend fun updateSuggestedGenres(bookHash: String, suggestedGenresJson: String?) {
            books[bookHash]?.let { books[bookHash] = it.copy(suggestedGenresJson = suggestedGenresJson) }
        }
        override suspend fun markBookStartedIfUnset(
            bookHash: String,
            startedAtEpochMs: Long
        ) {
            books[bookHash]?.let {
                if (it.startedAtEpochMs == null) {
                    books[bookHash] = it.copy(startedAtEpochMs = startedAtEpochMs, needsSync = true)
                }
            }
        }
        override fun observeAllPositions(): Flow<List<ReadingPositionEntity>> = MutableStateFlow(positions.values.toList())
        override suspend fun getAllPositions(): List<ReadingPositionEntity> = positions.values.toList()
        override suspend fun getPosition(bookHash: String): ReadingPositionEntity? = positions[bookHash]
        override suspend fun upsertPosition(position: ReadingPositionEntity) { positions[position.bookHash] = position }
        override suspend fun updateSessionDeviceLabel(deviceId: String, newLabel: String) {}
        override suspend fun updatePositionDeviceLabel(deviceId: String, newLabel: String) {}
        override suspend fun getPendingSyncPositions(): List<ReadingPositionEntity> = positions.values.filter { it.needsSync }
        override suspend fun insertSession(session: ReadingSessionEntity) { sessions.putIfAbsent(session.sessionId, session) }
        override suspend fun upsertSession(session: ReadingSessionEntity) { sessions[session.sessionId] = session }
        override fun observeAllSessions(): Flow<List<ReadingSessionEntity>> = MutableStateFlow(sessions.values.toList())
        override suspend fun getAllSessions(): List<ReadingSessionEntity> = sessions.values.toList()
        override suspend fun getSessionsForBook(bookHash: String): List<ReadingSessionEntity> =
            sessions.values.filter { it.bookHash == bookHash }
        override suspend fun getPendingSyncSessions(): List<ReadingSessionEntity> = sessions.values.filter { it.needsSync }
        override suspend fun markSessionsSynced(sessionIds: List<String>) {
            sessionIds.forEach { id -> sessions[id]?.let { sessions[id] = it.copy(needsSync = false) } }
        }
        private val annotations = LinkedHashMap<String, AnnotationEntity>()
        override fun observeActiveAnnotationsForBook(bookHash: String): Flow<List<AnnotationEntity>> =
            MutableStateFlow(annotations.values.filter { it.bookHash == bookHash && !it.isDeleted })
        override fun observeAllActiveAnnotations(): Flow<List<AnnotationEntity>> =
            MutableStateFlow(annotations.values.filter { !it.isDeleted })
        override suspend fun getAllAnnotations(): List<AnnotationEntity> = annotations.values.toList()
        override suspend fun upsertAnnotation(annotation: AnnotationEntity) { annotations[annotation.annotationId] = annotation }
        override suspend fun softDeleteAnnotation(annotationId: String, updatedAtEpochMs: Long) {
            annotations[annotationId]?.let { annotations[annotationId] = it.copy(isDeleted = true, updatedAtEpochMs = updatedAtEpochMs) }
        }
        override suspend fun softDeleteAnnotationsForBooks(bookHashes: List<String>, updatedAtEpochMs: Long) {
            annotations.values.filter { it.bookHash in bookHashes }.forEach {
                annotations[it.annotationId] = it.copy(isDeleted = true, updatedAtEpochMs = updatedAtEpochMs, needsSync = true)
            }
        }
        override suspend fun markAnnotationsSynced(annotationIds: List<String>) {
            annotationIds.forEach { id -> annotations[id]?.let { annotations[id] = it.copy(needsSync = false) } }
        }
        override suspend fun getCachedFingerprint(uriString: String): FileFingerprintCacheEntity? = null
        override suspend fun upsertCachedFingerprint(entry: FileFingerprintCacheEntity) {}
        override suspend fun deleteCachedFingerprintsByHashes(bookHashes: List<String>) {}
    }
}
