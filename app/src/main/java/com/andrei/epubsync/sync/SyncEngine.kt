package com.andrei.epubsync.sync

import com.andrei.epubsync.data.db.AnnotationEntity
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingPositionEntity
import com.andrei.epubsync.data.db.ReadingSessionEntity
import com.andrei.epubsync.data.model.AnnotationSyncPayload
import com.andrei.epubsync.data.model.BookGenres
import com.andrei.epubsync.data.model.BookRatingTags
import com.andrei.epubsync.data.model.BookSyncPayload
import com.andrei.epubsync.data.model.ReadingPositionPayload
import com.andrei.epubsync.data.model.ReadingSessionPayload
import com.andrei.epubsync.data.model.SyncBundlePayload
import com.andrei.epubsync.data.model.SyncResult
import com.andrei.epubsync.data.model.genreList
import com.andrei.epubsync.data.model.ratingTagList
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

class SyncEngine(
    private val libraryDao: LibraryDao,
    private val adapter: SyncAdapter,
    private val prefsStore: SyncStateStore,
    private val localDeviceId: String,
    @Volatile var localDeviceLabel: String
) {
    private val tag = "SyncEngine"
    private val syncMutex = Mutex()
    private val sqlInChunkSize = 500

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    fun shouldAcceptRemotePosition(
        local: ReadingPositionEntity?,
        remote: ReadingPositionPayload
    ): Boolean {
        if (local == null) return true
        val timeDelta = remote.updatedAtEpochMs - local.updatedAtEpochMs
        if (abs(timeDelta) <= 5_000L && remote.sourceDeviceId != local.sourceDeviceId) {
            return remote.progression > local.progression
        }
        return remote.updatedAtEpochMs > local.updatedAtEpochMs
    }

    suspend fun syncNow(forcePushEvenIfClean: Boolean = false): SyncResult = syncMutex.withLock {
        val cfg = prefsStore.state.value
        if (!cfg.isConfigured) {
            return@withLock SyncResult.NotConfigured
        }

        _isSyncing.value = true
        try {
            val remoteRes = adapter.fetchRemoteBundle(cfg.gistId, cfg.githubToken)
            if (remoteRes.isFailure) {
                val msg = remoteRes.exceptionOrNull()?.message ?: "Unable to reach GitHub Gist"
                prefsStore.recordSyncOutcome("Sync error: $msg")
                return@withLock SyncResult.Error(msg)
            }

            val remoteBundle = remoteRes.getOrNull()

            // Schema version guard: never let an older client clobber fields written by a newer schema
            if (remoteBundle != null && remoteBundle.schemaVersion > SyncBundlePayload.CURRENT_SCHEMA_VERSION) {
                val warn = "Update app: remote sync schema v${remoteBundle.schemaVersion} > local v${SyncBundlePayload.CURRENT_SCHEMA_VERSION}"
                DiagnosticsLogger.log("WARN", tag, warn)
                prefsStore.recordSyncOutcome(warn)
                return@withLock SyncResult.Error(warn)
            }

            val now = System.currentTimeMillis()

            // 0. Union deleted-book tombstones (unless user explicitly requested a tombstone reset or per-book restore)
            val pendingTombstoneReset = prefsStore.isPendingRemoteTombstoneReset()
            val pendingTombstoneRemovals = prefsStore.getPendingRemoteTombstoneRemovals()
            val localTombstones = prefsStore.getTombstoneBookHashes()
            val rawRemoteTombstones = remoteBundle?.deletedBookHashes.orEmpty().toSet()
            val remoteTombstones = if (pendingTombstoneReset) {
                emptySet()
            } else {
                rawRemoteTombstones - pendingTombstoneRemovals
            }
            val allTombstones = LinkedHashSet<String>().apply {
                addAll(localTombstones)
                addAll(remoteTombstones)
            }
            if (remoteTombstones.isNotEmpty()) {
                prefsStore.addTombstoneBookHashes(remoteTombstones)
            }
            if (allTombstones.isNotEmpty()) {
                allTombstones.toList().chunked(sqlInChunkSize).forEach { chunk ->
                    libraryDao.softDeleteAnnotationsForBooks(chunk, now)
                    libraryDao.deleteBooksByHashes(chunk)
                    libraryDao.deletePositionsByHashes(chunk)
                }
            }

            var pulledBooks = 0
            var pulledPositions = 0
            var pulledSessions = 0

            // 1. Merge Books
            val localBooksByHash = libraryDao.getAllBooks().associateBy { it.bookHash }.toMutableMap()
            for (rBook in remoteBundle?.books.orEmpty()) {
                if (rBook.bookHash in allTombstones) continue
                val local = localBooksByHash[rBook.bookHash]
                if (local == null) {
                    val sanitizedFinished = rBook.isFinished
                    val sanitizedDnf = !sanitizedFinished && rBook.isDnf
                    val sanitizedRating = BookRatingTags.normalizeRating(rBook.rating)
                    val inserted = BookEntity(
                        bookHash = rBook.bookHash,
                        title = rBook.title,
                        author = rBook.author,
                        localUri = null,
                        coverCachePath = null,
                        fileSizeBytes = rBook.fileSizeBytes,
                        estimatedTotalWords = rBook.estimatedTotalWords,
                        isFinished = sanitizedFinished,
                        startedAtEpochMs = rBook.startedAtEpochMs,
                        finishedAtEpochMs = if (sanitizedFinished) rBook.finishedAtEpochMs else null,
                        finishedYear = if (sanitizedFinished) rBook.finishedYear else null,
                        genresJson = BookGenres.encodeGenres(rBook.genres),
                        rating = sanitizedRating,
                        ratedAtEpochMs = if (sanitizedRating != null) rBook.ratedAtEpochMs else null,
                        ratingTagsJson = BookRatingTags.encodeTags(rBook.ratingTags),
                        isDnf = sanitizedDnf,
                        dnfAtEpochMs = if (sanitizedDnf) rBook.dnfAtEpochMs else null,
                        addedAtEpochMs = rBook.addedAtEpochMs,
                        updatedAtEpochMs = rBook.updatedAtEpochMs,
                        needsSync = false
                    )
                    libraryDao.upsertBook(inserted)
                    localBooksByHash[rBook.bookHash] = inserted
                    pulledBooks++
                } else {
                    val earliestStart = listOfNotNull(local.startedAtEpochMs, rBook.startedAtEpochMs).minOrNull()
                    val localIsUneditedScan = local.updatedAtEpochMs <= 0L || (
                        local.updatedAtEpochMs == local.addedAtEpochMs &&
                            !local.isFinished &&
                            !local.isDnf &&
                            local.rating == null &&
                            local.genresJson.isNullOrBlank() &&
                            local.ratingTagsJson.isNullOrBlank()
                        )
                    val remoteHasCuratedMetadata = rBook.isFinished ||
                        rBook.isDnf ||
                        rBook.rating != null ||
                        rBook.genres.isNotEmpty() ||
                        rBook.ratingTags.isNotEmpty()
                    val remoteNewer = rBook.updatedAtEpochMs > local.updatedAtEpochMs ||
                        (localIsUneditedScan && remoteHasCuratedMetadata)
                    val nextTitle = if (remoteNewer && rBook.title.isNotBlank()) {
                        rBook.title
                    } else {
                        local.title.ifBlank { rBook.title }
                    }
                    val nextAuthor = if (remoteNewer) {
                        rBook.author ?: if (rBook.updatedAtEpochMs <= 0L) local.author else null
                    } else {
                        local.author ?: rBook.author
                    }
                    val nextFinished = if (remoteNewer) rBook.isFinished else local.isFinished
                    val nextDnf = if (nextFinished) {
                        false
                    } else if (remoteNewer) {
                        rBook.isDnf
                    } else {
                        local.isDnf
                    }
                    val nextRating = if (remoteNewer) {
                        BookRatingTags.normalizeRating(rBook.rating)
                    } else {
                        BookRatingTags.normalizeRating(local.rating)
                    }
                    val nextRatedAt = if (nextRating == null) {
                        null
                    } else if (remoteNewer) {
                        rBook.ratedAtEpochMs
                    } else {
                        local.ratedAtEpochMs
                    }
                    val nextRatingTagsJson = if (remoteNewer) {
                        BookRatingTags.encodeTags(rBook.ratingTags)
                    } else {
                        local.ratingTagsJson
                    }
                    val merged = local.copy(
                        title = nextTitle,
                        author = nextAuthor,
                        estimatedTotalWords = local.estimatedTotalWords ?: rBook.estimatedTotalWords,
                        startedAtEpochMs = earliestStart,
                        isFinished = nextFinished,
                        finishedAtEpochMs = if (!nextFinished) null else if (remoteNewer) rBook.finishedAtEpochMs else local.finishedAtEpochMs,
                        finishedYear = if (!nextFinished) null else if (remoteNewer) rBook.finishedYear else local.finishedYear,
                        genresJson = if (remoteNewer) BookGenres.encodeGenres(rBook.genres) else local.genresJson,
                        rating = nextRating,
                        ratedAtEpochMs = nextRatedAt,
                        ratingTagsJson = nextRatingTagsJson,
                        isDnf = nextDnf,
                        dnfAtEpochMs = if (!nextDnf) null else if (remoteNewer) rBook.dnfAtEpochMs else local.dnfAtEpochMs,
                        updatedAtEpochMs = maxOf(local.updatedAtEpochMs, rBook.updatedAtEpochMs),
                        needsSync = if (remoteNewer) false else local.needsSync
                    )
                    if (merged != local) {
                        libraryDao.upsertBook(merged)
                        localBooksByHash[rBook.bookHash] = merged
                        if (remoteNewer) pulledBooks++
                    }
                }
            }

            // 2. Merge Reading Positions
            val localPosByHash = libraryDao.getAllPositions().associateBy { it.bookHash }.toMutableMap()
            for (rPos in remoteBundle?.positions.orEmpty()) {
                if (rPos.bookHash in allTombstones) continue
                val local = localPosByHash[rPos.bookHash]
                if (shouldAcceptRemotePosition(local, rPos)) {
                    val updated = ReadingPositionEntity(
                        bookHash = rPos.bookHash,
                        locatorJson = rPos.locatorJson,
                        progression = rPos.progression.coerceIn(0.0, 1.0),
                        quoteSnippet = rPos.quoteSnippet,
                        updatedAtEpochMs = rPos.updatedAtEpochMs,
                        sourceDeviceId = rPos.sourceDeviceId,
                        sourceDeviceLabel = rPos.sourceDeviceLabel,
                        needsSync = false,
                        lastSyncedAtEpochMs = now
                    )
                    libraryDao.upsertPosition(updated)
                    localPosByHash[rPos.bookHash] = updated
                    pulledPositions++
                }
            }

            // 3. Merge Reading Sessions (lossless append-only union by UUID sessionId)
            val localSessionsById = libraryDao.getAllSessions().associateBy { it.sessionId }.toMutableMap()
            for (rSess in remoteBundle?.sessions.orEmpty()) {
                if (!localSessionsById.containsKey(rSess.sessionId)) {
                    val entity = ReadingSessionEntity(
                        sessionId = rSess.sessionId,
                        bookHash = rSess.bookHash,
                        deviceId = rSess.deviceId,
                        deviceLabel = rSess.deviceLabel,
                        startedAtEpochMs = rSess.startedAtEpochMs,
                        endedAtEpochMs = rSess.endedAtEpochMs,
                        activeDurationMs = rSess.activeDurationMs,
                        startProgression = rSess.startProgression,
                        endProgression = rSess.endProgression,
                        fontFamily = rSess.fontFamily,
                        estimatedWordsRead = rSess.estimatedWordsRead,
                        needsSync = false
                    )
                    libraryDao.insertSession(entity)
                    localSessionsById[rSess.sessionId] = entity
                    pulledSessions++
                }
            }

            // 4. Merge Bookmarks & Highlights (last-write-wins per annotationId, honoring soft-deletes)
            val localAnnsById = libraryDao.getAllAnnotations().associateBy { it.annotationId }.toMutableMap()
            for (rAnn in remoteBundle?.annotations.orEmpty()) {
                if (rAnn.bookHash in allTombstones) continue
                val local = localAnnsById[rAnn.annotationId]
                if (local == null || rAnn.updatedAtEpochMs > local.updatedAtEpochMs) {
                    val entity = AnnotationEntity(
                        annotationId = rAnn.annotationId,
                        bookHash = rAnn.bookHash,
                        kind = rAnn.kind,
                        locatorJson = rAnn.locatorJson,
                        progression = rAnn.progression.coerceIn(0.0, 1.0),
                        chapterTitle = rAnn.chapterTitle,
                        selectedText = rAnn.selectedText,
                        note = rAnn.note,
                        colorHex = rAnn.colorHex,
                        createdAtEpochMs = rAnn.createdAtEpochMs,
                        updatedAtEpochMs = rAnn.updatedAtEpochMs,
                        sourceDeviceLabel = rAnn.sourceDeviceLabel,
                        isDeleted = rAnn.isDeleted,
                        needsSync = false
                    )
                    libraryDao.upsertAnnotation(entity)
                    localAnnsById[rAnn.annotationId] = entity
                }
            }

            // 5. Determine whether remote Gist needs an updated push
            val allBooks = libraryDao.getAllBooks()
            val allPositions = libraryDao.getAllPositions()
            val allSessions = libraryDao.getAllSessions()
            val allAnnotations = libraryDao.getAllAnnotations()

            val hasLocalDirty = allBooks.any { it.needsSync } ||
                allPositions.any { it.needsSync } ||
                allSessions.any { it.needsSync } ||
                allAnnotations.any { it.needsSync }

            val remoteBookCount = remoteBundle?.books?.size ?: 0
            val remotePosCount = remoteBundle?.positions?.size ?: 0
            val remoteSessCount = remoteBundle?.sessions?.size ?: 0
            val remoteAnnCount = remoteBundle?.annotations?.size ?: 0
            val remoteSchemaOlder = (remoteBundle?.schemaVersion ?: 0) < SyncBundlePayload.CURRENT_SCHEMA_VERSION
            val remoteHadRemovedTombstone = pendingTombstoneRemovals.any { it in rawRemoteTombstones }
            val remoteHadTombstonedActive = remoteBundle?.books.orEmpty().any { it.bookHash in allTombstones } ||
                (allTombstones.size > remoteTombstones.size) ||
                remoteHadRemovedTombstone ||
                (pendingTombstoneReset && rawRemoteTombstones.isNotEmpty())

            val shouldPush = forcePushEvenIfClean ||
                remoteBundle == null ||
                remoteSchemaOlder ||
                hasLocalDirty ||
                remoteHadTombstonedActive ||
                allBooks.size > remoteBookCount ||
                allPositions.size > remotePosCount ||
                allSessions.size > remoteSessCount ||
                allAnnotations.size > remoteAnnCount

            var pushed = false
            if (shouldPush) {
                allTombstones.addAll(prefsStore.getTombstoneBookHashes())
                val filteredBooks = allBooks.filter { it.bookHash !in allTombstones }
                val filteredPositions = allPositions.filter { it.bookHash !in allTombstones }
                val filteredAnnotations = allAnnotations.filter { it.bookHash !in allTombstones }

                val mergedBundle = SyncBundlePayload(
                    schemaVersion = SyncBundlePayload.CURRENT_SCHEMA_VERSION,
                    exportedAtEpochMs = now,
                    exportedByDeviceId = localDeviceId,
                    exportedByDeviceLabel = localDeviceLabel,
                    books = filteredBooks
                        .sortedBy { it.title.lowercase() }
                        .map { b ->
                            BookSyncPayload(
                                bookHash = b.bookHash,
                                title = b.title,
                                author = b.author,
                                fileSizeBytes = b.fileSizeBytes,
                                estimatedTotalWords = b.estimatedTotalWords,
                                isFinished = b.isFinished,
                                startedAtEpochMs = b.startedAtEpochMs,
                                finishedAtEpochMs = b.finishedAtEpochMs,
                                finishedYear = b.finishedYear,
                                genres = b.genreList(),
                                rating = BookRatingTags.normalizeRating(b.rating),
                                ratedAtEpochMs = b.ratedAtEpochMs,
                                ratingTags = b.ratingTagList(),
                                isDnf = !b.isFinished && b.isDnf,
                                dnfAtEpochMs = if (!b.isFinished && b.isDnf) b.dnfAtEpochMs else null,
                                addedAtEpochMs = b.addedAtEpochMs,
                                updatedAtEpochMs = b.updatedAtEpochMs
                            )
                        },
                    positions = filteredPositions
                        .sortedByDescending { it.updatedAtEpochMs }
                        .map { p ->
                            ReadingPositionPayload(
                                bookHash = p.bookHash,
                                locatorJson = p.locatorJson,
                                progression = p.progression,
                                quoteSnippet = p.quoteSnippet,
                                updatedAtEpochMs = p.updatedAtEpochMs,
                                sourceDeviceId = p.sourceDeviceId,
                                sourceDeviceLabel = p.sourceDeviceLabel
                            )
                        },
                    sessions = allSessions
                        .sortedByDescending { it.startedAtEpochMs }
                        .map { s ->
                            ReadingSessionPayload(
                                sessionId = s.sessionId,
                                bookHash = s.bookHash,
                                deviceId = s.deviceId,
                                deviceLabel = s.deviceLabel,
                                startedAtEpochMs = s.startedAtEpochMs,
                                endedAtEpochMs = s.endedAtEpochMs,
                                activeDurationMs = s.activeDurationMs,
                                startProgression = s.startProgression,
                                endProgression = s.endProgression,
                                fontFamily = s.fontFamily,
                                estimatedWordsRead = s.estimatedWordsRead
                            )
                        },
                    annotations = filteredAnnotations
                        .sortedByDescending { it.updatedAtEpochMs }
                        .map { a ->
                            AnnotationSyncPayload(
                                annotationId = a.annotationId,
                                bookHash = a.bookHash,
                                kind = a.kind,
                                locatorJson = a.locatorJson,
                                progression = a.progression,
                                chapterTitle = a.chapterTitle,
                                selectedText = a.selectedText,
                                note = a.note,
                                colorHex = a.colorHex,
                                createdAtEpochMs = a.createdAtEpochMs,
                                updatedAtEpochMs = a.updatedAtEpochMs,
                                sourceDeviceLabel = a.sourceDeviceLabel,
                                isDeleted = a.isDeleted
                            )
                        },
                    deletedBookHashes = allTombstones.sorted()
                )

                val pushedBookUpdatedAt = filteredBooks.associate { it.bookHash to it.updatedAtEpochMs }
                val pushedPosUpdatedAt = filteredPositions.associate { it.bookHash to it.updatedAtEpochMs }
                val pushedAnnUpdatedAt = filteredAnnotations.associate { it.annotationId to it.updatedAtEpochMs }
                val pushedSessionIds = allSessions.filter { it.needsSync }.map { it.sessionId }

                val pushRes = adapter.pushRemoteBundle(cfg.gistId, cfg.githubToken, mergedBundle)
                if (pushRes.isFailure) {
                    val msg = pushRes.exceptionOrNull()?.message ?: "Failed pushing Gist bundle"
                    prefsStore.recordSyncOutcome("Push error: $msg")
                    return@withLock SyncResult.Error(msg)
                }

                pushed = true
                if (pendingTombstoneReset) {
                    prefsStore.clearRemoteTombstoneResetPending()
                }
                if (pendingTombstoneRemovals.isNotEmpty()) {
                    prefsStore.clearPendingRemoteTombstoneRemovals()
                }
                // Only clear needsSync for records that were not modified again while the push was in flight
                val booksToMarkSynced = libraryDao.getPendingSyncBooks()
                    .filter { b ->
                        val pushedAt = pushedBookUpdatedAt[b.bookHash]
                        pushedAt != null && b.updatedAtEpochMs <= pushedAt
                    }
                    .map { it.bookHash }
                booksToMarkSynced.chunked(sqlInChunkSize).forEach { chunk ->
                    libraryDao.markBooksSynced(chunk)
                }
                for (p in libraryDao.getPendingSyncPositions()) {
                    val pushedAt = pushedPosUpdatedAt[p.bookHash]
                    if (pushedAt != null && p.updatedAtEpochMs <= pushedAt) {
                        libraryDao.upsertPosition(p.copy(needsSync = false, lastSyncedAtEpochMs = now))
                    }
                }
                pushedSessionIds.chunked(sqlInChunkSize).forEach { chunk ->
                    libraryDao.markSessionsSynced(chunk)
                }
                val annsToMarkSynced = libraryDao.getAllAnnotations()
                    .filter { a ->
                        a.needsSync &&
                            pushedAnnUpdatedAt[a.annotationId]?.let { pushedAt -> a.updatedAtEpochMs <= pushedAt } == true
                    }
                    .map { it.annotationId }
                annsToMarkSynced.chunked(sqlInChunkSize).forEach { chunk ->
                    libraryDao.markAnnotationsSynced(chunk)
                }
            }

            if (pendingTombstoneReset && !shouldPush) {
                prefsStore.clearRemoteTombstoneResetPending()
            }
            if (pendingTombstoneRemovals.isNotEmpty() && !shouldPush) {
                prefsStore.clearPendingRemoteTombstoneRemovals()
            }
            val summary = buildString {
                append("Synced")
                val pulledTotal = pulledPositions + pulledBooks + pulledSessions
                if (pulledTotal > 0) {
                    append(" (pulled $pulledPositions pos, $pulledBooks books, $pulledSessions sessions)")
                } else if (pushed) {
                    append(" (pushed latest changes)")
                } else {
                    append(" (up to date)")
                }
            }
            prefsStore.recordSyncOutcome(summary = summary, syncedAtEpochMs = now)
            DiagnosticsLogger.log("INFO", tag, summary)

            SyncResult.Success(
                pulledPositions = pulledPositions,
                pulledBooks = pulledBooks,
                pulledSessions = pulledSessions,
                pushedBundle = pushed,
                syncedAtEpochMs = now
            )
        } finally {
            _isSyncing.value = false
        }
    }
}
