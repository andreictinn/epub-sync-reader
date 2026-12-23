package com.andrei.epubsync.data.scanner

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.FileFingerprintCacheEntity
import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.model.BookGenres
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ScanSummary(
    val indexedCount: Int,
    val skippedUnchangedCount: Int,
    val consolidatedMovedCount: Int = 0,
    val prunedDuplicatesCount: Int = 0,
    val failedCount: Int,
    val elapsedMs: Long
)

data class TrashedBookFile(
    val filePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val hashPrefix: String?
)

class LibraryScanner(
    private val context: Context,
    private val libraryDao: LibraryDao,
    private val getTombstoneHashes: () -> Set<String> = { emptySet() },
    private val addTombstoneHashes: (Collection<String>) -> Unit = {},
    private val removeTombstoneHashes: (Collection<String>) -> Unit = {}
) {
    private val tag = "LibraryScanner"

    companion object {
        private const val TRASH_RETENTION_MS = 30L * 24L * 3_600_000L

        private val SKIPPED_DIR_NAMES = setOf(
            "dcim", "pictures", "movies", "music", "alarms",
            "ringtones", "notifications", "podcasts", "audiobooks",
            "thumbnails", ".thumbnails", ".trash", "trash"
        )

        fun hasAllFilesAccess(): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                true
            }
    }

    private data class DiscoveredDocument(
        val uri: Uri,
        val displayName: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long
    )

    private data class ActiveIndexedBook(
        val bookHash: String,
        val file: File,
        val hasProgressOrFinished: Boolean,
        val sizeBytes: Long
    )

    /**
     * Moves a book's local EPUB file (when stored as a direct file:// URI) safely into
     * /Books/.trash (30-day retention). Returns true if a local file was moved.
     */
    suspend fun moveLocalBookFileToTrash(book: BookEntity): Boolean = withContext(Dispatchers.IO) {
        val rawUri = book.localUri ?: return@withContext false
        val parsed = runCatching { Uri.parse(rawUri) }.getOrNull() ?: return@withContext false
        if (parsed.scheme != "file") return@withContext false
        val path = parsed.path ?: return@withContext false
        val file = File(path)
        if (!file.exists()) return@withContext false
        val primaryRoot = Environment.getExternalStorageDirectory()
        val canonicalBooksDir = resolveCanonicalBooksDir(primaryRoot)
        val trashDir = File(canonicalBooksDir, ".trash").apply { mkdirs() }
        moveFileToTrash(file, trashDir, book.bookHash)
    }

    /**
     * Restores any EPUB files currently held in /Books/.trash back into /Books so resetting
     * deleted-book history can immediately re-index them.
     */
    suspend fun restoreTrashedBooks(): Int = withContext(Dispatchers.IO) {
        if (!hasAllFilesAccess()) return@withContext 0
        val primaryRoot = Environment.getExternalStorageDirectory() ?: return@withContext 0
        val canonicalBooksDir = resolveCanonicalBooksDir(primaryRoot)
        val trashDir = File(canonicalBooksDir, ".trash")
        if (!trashDir.exists() || !trashDir.isDirectory) return@withContext 0

        var restored = 0
        val suffixRegex = Regex("_[0-9a-fA-F]{8}$")
        trashDir.listFiles()?.forEach { trashed ->
            if (!trashed.isFile || !trashed.name.endsWith(".epub", ignoreCase = true)) return@forEach
            val cleanStem = trashed.nameWithoutExtension.replace(suffixRegex, "").ifBlank {
                trashed.nameWithoutExtension
            }
            var dest = File(canonicalBooksDir, "$cleanStem.epub")
            if (dest.exists()) {
                dest = File(canonicalBooksDir, trashed.name)
            }
            val moved = if (trashed.renameTo(dest)) {
                true
            } else {
                runCatching {
                    trashed.copyTo(dest, overwrite = false)
                    trashed.delete()
                }.getOrDefault(false)
            }
            if (moved) restored++
        }
        if (restored > 0) {
            DiagnosticsLogger.log("INFO", tag, "Restored $restored EPUB file(s) from /Books/.trash to /Books")
        }
        restored
    }

    /**
     * Lists EPUB files currently held in /Books/.trash so Settings can show per-book
     * Restore / Delete Permanently actions.
     */
    suspend fun listTrashedBooks(): List<TrashedBookFile> = withContext(Dispatchers.IO) {
        if (!hasAllFilesAccess()) return@withContext emptyList()
        val primaryRoot = Environment.getExternalStorageDirectory() ?: return@withContext emptyList()
        val trashDir = File(resolveCanonicalBooksDir(primaryRoot), ".trash")
        if (!trashDir.exists() || !trashDir.isDirectory) return@withContext emptyList()

        val suffixRegex = Regex("_([0-9a-fA-F]{8})$")
        trashDir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".epub", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                val hashPrefix = suffixRegex.find(file.nameWithoutExtension)?.groupValues?.getOrNull(1)?.lowercase()
                TrashedBookFile(
                    filePath = file.absolutePath,
                    fileName = file.name,
                    sizeBytes = file.length(),
                    lastModifiedMs = file.lastModified(),
                    hashPrefix = hashPrefix
                )
            }
            .orEmpty()
    }

    /**
     * Restores a single EPUB file from /Books/.trash back into /Books, removes its hash from
     * deleted-book tombstones (locally & queued for remote sync), and returns its full SHA-256 hash.
     */
    suspend fun restoreSingleTrashedBook(filePath: String): String? = withContext(Dispatchers.IO) {
        if (!hasAllFilesAccess()) return@withContext null
        val trashed = File(filePath)
        if (!trashed.exists() || !trashed.isFile) return@withContext null
        val primaryRoot = Environment.getExternalStorageDirectory() ?: return@withContext null
        val canonicalBooksDir = resolveCanonicalBooksDir(primaryRoot)
        val suffixRegex = Regex("_[0-9a-fA-F]{8}$")
        val cleanStem = trashed.nameWithoutExtension.replace(suffixRegex, "").ifBlank {
            trashed.nameWithoutExtension
        }
        var dest = File(canonicalBooksDir, "$cleanStem.epub")
        if (dest.exists()) {
            dest = File(canonicalBooksDir, trashed.name)
        }
        val hash = runCatching { EpubHasher.sha256File(trashed) }.getOrNull() ?: return@withContext null
        val moved = if (trashed.renameTo(dest)) {
            true
        } else {
            runCatching {
                trashed.copyTo(dest, overwrite = false)
                trashed.delete()
            }.getOrDefault(false)
        }
        if (!moved) return@withContext null

        removeTombstoneHashes(listOf(hash))
        DiagnosticsLogger.log("INFO", tag, "Restored '${dest.name}' from /Books/.trash and cleared tombstone ${hash.take(8)}")
        hash
    }

    /**
     * Permanently deletes a single EPUB file from /Books/.trash.
     */
    suspend fun deleteTrashedBookPermanently(filePath: String): Boolean = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists()) return@withContext false
        val deleted = runCatching { file.delete() }.getOrDefault(false)
        if (deleted) {
            DiagnosticsLogger.log("INFO", tag, "Permanently deleted '${file.name}' from /Books/.trash")
        }
        deleted
    }

    /**
     * Fast on-demand self-heal when opening a book whose localUri is null or stale:
     * searches /Books across storage roots (checking matching fileSizeBytes first to avoid hashing
     * unrelated files) for an EPUB matching [book.bookHash], updates Room, and returns its URI.
     */
    suspend fun tryRelinkBookFile(book: BookEntity): String? = withContext(Dispatchers.IO) {
        if (!hasAllFilesAccess()) return@withContext null
        val candidates = mutableListOf<File>()
        for (root in discoverStorageRoots()) {
            val booksDir = listOf(File(root, "Books"), File(root, "books")).firstOrNull { it.exists() && it.isDirectory }
            if (booksDir != null) {
                walkForEpubs(root = booksDir, current = booksDir, sink = candidates, depth = 0, maxDepth = 4)
            }
        }
        if (candidates.isEmpty()) return@withContext null

        val expectedSize = book.fileSizeBytes?.takeIf { it > 0L }
        val ordered = if (expectedSize != null) {
            val (exactSize, others) = candidates.partition { it.length() == expectedSize }
            exactSize + others
        } else {
            candidates
        }

        for (file in ordered) {
            val hash = runCatching { EpubHasher.sha256File(file) }.getOrNull() ?: continue
            if (hash == book.bookHash) {
                val fileUri = Uri.fromFile(file)
                val uriStr = fileUri.toString()
                val latest = libraryDao.getBookByHash(book.bookHash) ?: book
                val coverPath = if (EpubCoverCache.hasValidCachedEntry(latest.coverCachePath)) {
                    latest.coverCachePath
                } else {
                    EpubCoverCache.extractAndCacheCover(context, hash, fileUri)
                }
                libraryDao.upsertBook(
                    latest.copy(
                        localUri = uriStr,
                        coverCachePath = coverPath,
                        fileSizeBytes = file.length()
                    )
                )
                libraryDao.upsertCachedFingerprint(
                    FileFingerprintCacheEntity(
                        uriString = uriStr,
                        fileSizeBytes = file.length(),
                        lastModifiedEpochMs = file.lastModified(),
                        bookHash = hash
                    )
                )
                DiagnosticsLogger.log("INFO", tag, "Auto-relinked '${book.title}' to ${file.absolutePath}")
                return@withContext uriStr
            }
        }
        null
    }

    /**
     * Imports an EPUB opened via an external ACTION_VIEW intent, moving it into /Books
     * (matching whole-device scanner consolidation behavior), indexing it into Room, and
     * returning the resulting [BookEntity] so the caller can open it directly.
     */
    suspend fun importAndMoveEpub(uri: Uri): BookEntity? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val displayName = resolveDisplayName(uri)
        val hasAllFiles = hasAllFilesAccess()

        val hash = runCatching {
            EpubHasher.sha256Uri(resolver, uri)
        }.onFailure { e ->
            DiagnosticsLogger.log("ERROR", tag, "Failed hashing incoming EPUB $uri: ${e.message}")
        }.getOrNull() ?: return@withContext null

        // Explicit user open clears any tombstone so the book isn't re-trashed on the next scan/sync
        if (hash in getTombstoneHashes()) {
            removeTombstoneHashes(listOf(hash))
            DiagnosticsLogger.log("INFO", tag, "Cleared tombstone for explicitly opened EPUB (${hash.take(8)})")
        }

        val existing = libraryDao.getBookByHash(hash)
        if (existing != null) {
            val existingFile = existing.localUri
                ?.let { runCatching { Uri.parse(it) }.getOrNull() }
                ?.takeIf { it.scheme == "file" }
                ?.path
                ?.let { File(it) }

            if (existingFile != null && existingFile.exists() && isInsideAnyBooksFolder(existingFile)) {
                // If the user opened a stray file:// duplicate outside /Books, move it to .trash
                if (hasAllFiles && uri.scheme == "file") {
                    val incomingPath = uri.path
                    if (!incomingPath.isNullOrBlank()) {
                        val incomingFile = File(incomingPath)
                        if (incomingFile.exists() &&
                            incomingFile.canonicalPath != existingFile.canonicalPath &&
                            !isInsideAnyBooksFolder(incomingFile)
                        ) {
                            val trashDir = File(resolveCanonicalBooksDir(Environment.getExternalStorageDirectory()), ".trash")
                            moveFileToTrash(incomingFile, trashDir, hash)
                        }
                    }
                }
                val coverPath = if (EpubCoverCache.hasValidCachedEntry(existing.coverCachePath)) {
                    existing.coverCachePath
                } else {
                    EpubCoverCache.extractAndCacheCover(context, hash, Uri.fromFile(existingFile))
                }
                val updated = if (coverPath != existing.coverCachePath) {
                    existing.copy(coverCachePath = coverPath).also { libraryDao.upsertBook(it) }
                } else {
                    existing
                }
                return@withContext updated
            }
        }

        val targetFile: File = if (hasAllFiles) {
            val canonicalBooksDir = resolveCanonicalBooksDir(Environment.getExternalStorageDirectory())
            if (uri.scheme == "file") {
                val path = uri.path ?: return@withContext null
                val sourceFile = File(path)
                if (!sourceFile.exists()) return@withContext null
                if (isInsideAnyBooksFolder(sourceFile)) {
                    sourceFile
                } else {
                    moveFileSafelyIntoBooks(sourceFile, canonicalBooksDir, hash)
                }
            } else {
                copyAndBestEffortDeleteContentUri(uri, displayName, canonicalBooksDir, hash)
                    ?: return@withContext null
            }
        } else {
            val fallbackDir = File(context.filesDir, "imported_books").apply { mkdirs() }
            copyUriToDir(uri, displayName, fallbackDir, hash) ?: return@withContext null
        }

        val fileUri = Uri.fromFile(targetFile)
        val uriStr = fileUri.toString()
        val size = targetFile.length()
        val lastMod = targetFile.lastModified()
        val meta = EpubMetadataExtractor.extractFromFile(targetFile)
        val title = existing?.title?.takeIf { it.isNotBlank() } ?: meta.title
        val author = existing?.author?.takeIf { it.isNotBlank() } ?: meta.author
        val coverPath = if (EpubCoverCache.hasValidCachedEntry(existing?.coverCachePath)) {
            existing?.coverCachePath
        } else {
            EpubCoverCache.extractAndCacheCover(context, hash, fileUri)
        }
        val now = System.currentTimeMillis()
        val suggestedJson = BookGenres.encodeGenres(meta.suggestedGenres)

        val entity = if (existing != null) {
            existing.copy(
                title = title,
                author = author,
                localUri = uriStr,
                coverCachePath = coverPath,
                fileSizeBytes = size,
                suggestedGenresJson = existing.suggestedGenresJson ?: suggestedJson
            )
        } else {
            BookEntity(
                bookHash = hash,
                title = title,
                author = author,
                localUri = uriStr,
                coverCachePath = coverPath,
                fileSizeBytes = size,
                suggestedGenresJson = suggestedJson,
                addedAtEpochMs = now,
                updatedAtEpochMs = 0L,
                needsSync = true
            )
        }

        libraryDao.upsertBook(entity)
        libraryDao.upsertCachedFingerprint(
            FileFingerprintCacheEntity(
                uriString = uriStr,
                fileSizeBytes = size,
                lastModifiedEpochMs = lastMod,
                bookHash = hash
            )
        )
        DiagnosticsLogger.log("INFO", tag, "Imported external EPUB '${entity.title}' to ${targetFile.absolutePath}")
        entity
    }

    private fun resolveDisplayName(uri: Uri): String {
        val raw = when (uri.scheme) {
            "file" -> uri.path?.let { File(it).name }
            "content" -> runCatching {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                }
            }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
            else -> uri.lastPathSegment?.substringAfterLast('/')
        }
        val cleaned = (raw ?: "book.epub")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .trim()
            .ifBlank { "book.epub" }
        return if (cleaned.endsWith(".epub", ignoreCase = true)) cleaned else "$cleaned.epub"
    }

    private fun copyAndBestEffortDeleteContentUri(
        uri: Uri,
        displayName: String,
        targetDir: File,
        hash: String
    ): File? {
        targetDir.mkdirs()
        val sameNameCandidate = File(targetDir, displayName)
        if (sameNameCandidate.exists()) {
            val candidateHash = runCatching { EpubHasher.sha256File(sameNameCandidate) }.getOrNull()
            if (candidateHash == hash) {
                return sameNameCandidate
            }
        }
        val dest = copyUriToDir(uri, displayName, targetDir, hash) ?: return null
        if (dest.exists() && dest.length() > 0L) {
            runCatching {
                if (DocumentsContract.isDocumentUri(context, uri)) {
                    DocumentsContract.deleteDocument(context.contentResolver, uri)
                }
            }
        }
        return dest
    }

    private fun copyUriToDir(
        uri: Uri,
        displayName: String,
        targetDir: File,
        hash: String
    ): File? {
        targetDir.mkdirs()
        var dest = File(targetDir, displayName)
        if (dest.exists()) {
            val existingHash = runCatching { EpubHasher.sha256File(dest) }.getOrNull()
            if (existingHash == hash) return dest
            val stem = dest.nameWithoutExtension.take(140)
            dest = File(targetDir, "${stem}_${hash.take(8)}.epub")
        }
        val tempFile = File(targetDir, ".${dest.name}.part")
        return runCatching {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("Unable to open stream for URI: $uri")
            input.use { src ->
                tempFile.outputStream().use { out ->
                    src.copyTo(out, bufferSize = 64 * 1024)
                }
            }
            if (tempFile.length() == 0L) {
                tempFile.delete()
                return@runCatching null
            }
            if (!tempFile.renameTo(dest)) {
                tempFile.copyTo(dest, overwrite = true)
                tempFile.delete()
            }
            dest
        }.onFailure { e ->
            runCatching { tempFile.delete() }
            DiagnosticsLogger.log("ERROR", tag, "Failed copying incoming EPUB $uri: ${e.message}")
        }.getOrNull()
    }

    /**
     * Scans all shared storage volumes (internal + external microSD), moves stray EPUBs into
     * /Books, moves exact or alternate-edition duplicates safely into /Books/.trash (30-day
     * retention, never hard-deleting immediately), and tombstones duplicate hashes across sync.
     */
    suspend fun scanWholeDeviceAndConsolidate(): ScanSummary = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        if (!hasAllFilesAccess()) {
            DiagnosticsLogger.log("WARN", tag, "All Files Access not granted; skipping whole-device scan")
            return@withContext ScanSummary(0, 0, 0, 0, 0, System.currentTimeMillis() - startMs)
        }

        val primaryRoot = Environment.getExternalStorageDirectory()
        val canonicalBooksDir = resolveCanonicalBooksDir(primaryRoot)
        val trashDir = File(canonicalBooksDir, ".trash").apply { mkdirs() }
        purgeExpiredTrash(trashDir)

        val tombstones = getTombstoneHashes().toMutableSet()
        val newlyTombstoned = LinkedHashSet<String>()
        val roots = discoverStorageRoots()

        val positionsByHash = libraryDao.getAllPositions().associateBy { it.bookHash }
        val existingBooksByHash = libraryDao.getAllBooks().associateBy { it.bookHash }.toMutableMap()

        val rawFound = mutableListOf<File>()
        for (root in roots) {
            walkForEpubs(root = root, current = root, sink = rawFound, depth = 0, maxDepth = 9)
        }

        val (inBooksDirs, strayFiles) = rawFound.partition { isInsideAnyBooksFolder(it) }

        var indexed = 0
        var skipped = 0
        var consolidated = 0
        var movedToTrash = 0
        var failed = 0

        val activeHashes = HashSet<String>()
        val activeByTitleKey = HashMap<String, ActiveIndexedBook>()

        fun hasEngagement(hash: String): Boolean {
            val b = existingBooksByHash[hash]
            val p = positionsByHash[hash]
            return (b?.isFinished == true) ||
                (b?.isDnf == true) ||
                (b?.rating != null) ||
                ((p?.progression ?: 0.0) > 0.005)
        }

        suspend fun trashLoserEdition(loserHash: String, loserFile: File, addTombstone: Boolean) {
            if (moveFileToTrash(loserFile, trashDir, loserHash)) {
                movedToTrash++
            }
            activeHashes.remove(loserHash)
            existingBooksByHash.remove(loserHash)
            libraryDao.deleteBooksByHashes(listOf(loserHash))
            if (addTombstone) {
                tombstones.add(loserHash)
                newlyTombstoned.add(loserHash)
            }
        }

        suspend fun indexSingleFile(file: File): String? {
            val fileUri = Uri.fromFile(file)
            val uriStr = fileUri.toString()
            val size = file.length()
            val lastMod = file.lastModified()

            val cached = libraryDao.getCachedFingerprint(uriStr)
            val hash: String
            val title: String
            val author: String?

            if (cached != null &&
                cached.fileSizeBytes == size &&
                cached.lastModifiedEpochMs == lastMod &&
                existingBooksByHash[cached.bookHash] != null &&
                EpubCoverCache.hasValidCachedEntry(existingBooksByHash[cached.bookHash]?.coverCachePath)
            ) {
                hash = cached.bookHash
                if (hash in tombstones || hash in activeHashes) {
                    if (moveFileToTrash(file, trashDir, hash)) movedToTrash++
                    return null
                }
                val existing = existingBooksByHash[hash]!!
                title = existing.title
                author = existing.author
                if (existing.localUri != uriStr) {
                    val updated = existing.copy(localUri = uriStr)
                    libraryDao.upsertBook(updated)
                    existingBooksByHash[hash] = updated
                }
                skipped++
            } else {
                hash = EpubHasher.sha256File(file)
                if (hash in tombstones || hash in activeHashes) {
                    if (moveFileToTrash(file, trashDir, hash)) movedToTrash++
                    return null
                }
                val meta = EpubMetadataExtractor.extractFromFile(file)
                val existing = existingBooksByHash[hash]
                title = existing?.title?.takeIf { it.isNotBlank() } ?: meta.title
                author = existing?.author?.takeIf { it.isNotBlank() } ?: meta.author
                val coverPath = if (EpubCoverCache.hasValidCachedEntry(existing?.coverCachePath)) {
                    existing?.coverCachePath
                } else {
                    EpubCoverCache.extractAndCacheCover(context, hash, fileUri)
                }
                val now = System.currentTimeMillis()
                val suggestedJson = BookGenres.encodeGenres(meta.suggestedGenres)
                val entity = if (existing != null) {
                    existing.copy(
                        title = title,
                        author = author,
                        localUri = uriStr,
                        coverCachePath = coverPath,
                        fileSizeBytes = size,
                        suggestedGenresJson = existing.suggestedGenresJson ?: suggestedJson
                    )
                } else {
                    BookEntity(
                        bookHash = hash,
                        title = title,
                        author = author,
                        localUri = uriStr,
                        coverCachePath = coverPath,
                        fileSizeBytes = size,
                        suggestedGenresJson = suggestedJson,
                        addedAtEpochMs = now,
                        updatedAtEpochMs = 0L,
                        needsSync = true
                    )
                }
                libraryDao.upsertBook(entity)
                existingBooksByHash[hash] = entity
                libraryDao.upsertCachedFingerprint(
                    FileFingerprintCacheEntity(
                        uriString = uriStr,
                        fileSizeBytes = size,
                        lastModifiedEpochMs = lastMod,
                        bookHash = hash
                    )
                )
                indexed++
            }

            // One-edition-per-title automatic deduplication (prefers bookmarked/finished edition, then larger file)
            val titleKey = MetadataNormalizer.computeTitleDedupeKey(title, author)
            val candidate = ActiveIndexedBook(
                bookHash = hash,
                file = file,
                hasProgressOrFinished = hasEngagement(hash),
                sizeBytes = size
            )

            if (titleKey != null) {
                val incumbent = activeByTitleKey[titleKey]
                if (incumbent != null && incumbent.bookHash != hash) {
                    val candidateWins = when {
                        candidate.hasProgressOrFinished && !incumbent.hasProgressOrFinished -> true
                        !candidate.hasProgressOrFinished && incumbent.hasProgressOrFinished -> false
                        else -> candidate.sizeBytes > incumbent.sizeBytes
                    }
                    if (candidateWins) {
                        trashLoserEdition(
                            loserHash = incumbent.bookHash,
                            loserFile = incumbent.file,
                            addTombstone = !incumbent.hasProgressOrFinished
                        )
                        activeByTitleKey[titleKey] = candidate
                        activeHashes.add(hash)
                        return hash
                    } else {
                        trashLoserEdition(
                            loserHash = hash,
                            loserFile = file,
                            addTombstone = !candidate.hasProgressOrFinished
                        )
                        return null
                    }
                } else {
                    activeByTitleKey[titleKey] = candidate
                }
            }

            activeHashes.add(hash)
            return hash
        }

        // 1. Index canonical /Books folders first
        for (file in inBooksDirs) {
            try {
                indexSingleFile(file)
            } catch (e: Exception) {
                failed++
                DiagnosticsLogger.log("WARN", tag, "Failed indexing '${file.name}': ${e.message}")
            }
        }

        // 2. Process stray EPUBs (/Download, /Documents, WhatsApp media) -> deduplicate & move into /Books
        for (stray in strayFiles) {
            try {
                val hash = EpubHasher.sha256File(stray)
                if (hash in tombstones || hash in activeHashes) {
                    if (moveFileToTrash(stray, trashDir, hash)) {
                        movedToTrash++
                    }
                    continue
                }

                val movedFile = moveFileSafelyIntoBooks(stray, canonicalBooksDir, hash)
                val wasMoved = movedFile.absolutePath != stray.absolutePath
                val keptHash = indexSingleFile(movedFile)
                if (keptHash != null && wasMoved) {
                    consolidated++
                }
            } catch (e: Exception) {
                failed++
                DiagnosticsLogger.log("WARN", tag, "Failed consolidating '${stray.name}': ${e.message}")
            }
        }

        if (newlyTombstoned.isNotEmpty()) {
            addTombstoneHashes(newlyTombstoned)
        }

        // 3. Reconcile stale file:// localUris whose underlying file was removed or renamed outside Vellum
        var clearedStale = 0
        for ((hash, existing) in existingBooksByHash) {
            if (hash in activeHashes) continue
            val rawUri = existing.localUri ?: continue
            val parsed = runCatching { Uri.parse(rawUri) }.getOrNull() ?: continue
            if (parsed.scheme == "file") {
                val path = parsed.path
                if (path.isNullOrBlank() || !File(path).exists()) {
                    libraryDao.clearLocalFile(hash)
                    libraryDao.deleteCachedFingerprintsByHashes(listOf(hash))
                    clearedStale++
                }
            }
        }

        val elapsed = System.currentTimeMillis() - startMs
        DiagnosticsLogger.log(
            "INFO",
            tag,
            "Whole-device scan in ${elapsed}ms: indexed=$indexed, cached=$skipped, consolidated=$consolidated, trashedDups=$movedToTrash, clearedStale=$clearedStale"
        )
        ScanSummary(
            indexedCount = indexed,
            skippedUnchangedCount = skipped,
            consolidatedMovedCount = consolidated,
            prunedDuplicatesCount = movedToTrash,
            failedCount = failed,
            elapsedMs = elapsed
        )
    }

    private fun purgeExpiredTrash(trashDir: File) {
        val cutoff = System.currentTimeMillis() - TRASH_RETENTION_MS
        trashDir.listFiles()?.forEach { f ->
            if (f.isFile && f.lastModified() in 1 until cutoff) {
                runCatching { f.delete() }
            }
        }
    }

    private fun moveFileToTrash(source: File, trashDir: File, hash: String): Boolean {
        if (!source.exists()) return false
        trashDir.mkdirs()
        val stem = source.nameWithoutExtension.take(120)
        val dest = File(trashDir, "${stem}_${hash.take(8)}.epub")
        if (source.renameTo(dest)) {
            dest.setLastModified(System.currentTimeMillis())
            return true
        }
        return runCatching {
            source.copyTo(dest, overwrite = true)
            dest.setLastModified(System.currentTimeMillis())
            source.delete()
        }.getOrDefault(false)
    }

    private fun discoverStorageRoots(): List<File> {
        val roots = LinkedHashSet<String>()
        runCatching {
            val primary = Environment.getExternalStorageDirectory()
            if (primary != null && primary.exists()) {
                roots.add(primary.canonicalPath)
            }
        }
        runCatching {
            for (appDir in context.getExternalFilesDirs(null)) {
                if (appDir == null) continue
                val rawPath = appDir.absolutePath
                val rootPath = rawPath.substringBefore("/Android/")
                if (rootPath.isNotBlank() && rootPath != rawPath) {
                    val rootFile = File(rootPath)
                    if (rootFile.exists() && rootFile.canRead()) {
                        roots.add(rootFile.canonicalPath)
                    }
                }
            }
        }
        return roots.map { File(it) }
    }

    private fun resolveCanonicalBooksDir(primaryRoot: File): File {
        val existingCap = File(primaryRoot, "Books")
        if (existingCap.exists() && existingCap.isDirectory) return existingCap
        val existingLow = File(primaryRoot, "books")
        if (existingLow.exists() && existingLow.isDirectory) return existingLow
        return existingCap.apply { mkdirs() }
    }

    private fun isInsideAnyBooksFolder(file: File): Boolean {
        var parent = file.parentFile
        while (parent != null) {
            if (parent.name.equals("books", ignoreCase = true)) return true
            parent = parent.parentFile
        }
        return false
    }

    private fun moveFileSafelyIntoBooks(source: File, targetDir: File, hash: String): File {
        targetDir.mkdirs()
        var dest = File(targetDir, source.name)
        if (dest.exists()) {
            val stem = source.nameWithoutExtension.take(140)
            dest = File(targetDir, "${stem}_${hash.take(8)}.epub")
        }
        if (source.renameTo(dest)) {
            return dest
        }
        return runCatching {
            source.copyTo(dest, overwrite = true)
            source.delete()
            dest
        }.getOrDefault(source)
    }

    private fun walkForEpubs(
        root: File,
        current: File,
        sink: MutableList<File>,
        depth: Int,
        maxDepth: Int
    ) {
        if (depth > maxDepth) return
        val children = current.listFiles() ?: return
        for (child in children) {
            val name = child.name
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                val lower = name.lowercase()
                if (lower in SKIPPED_DIR_NAMES) continue
                if (current.name.equals("Android", ignoreCase = true) &&
                    (lower == "data" || lower == "obb")
                ) {
                    continue
                }
                walkForEpubs(root, child, sink, depth + 1, maxDepth)
            } else if (child.isFile && name.endsWith(".epub", ignoreCase = true) && child.length() > 0L) {
                sink.add(child)
            }
        }
    }

    suspend fun scanTreeUri(treeUri: Uri): ScanSummary = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val resolver = context.contentResolver
        val tombstones = getTombstoneHashes()
        val discovered = mutableListOf<DiscoveredDocument>()

        try {
            val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
            collectEpubDocumentsRecursive(
                treeUri = treeUri,
                parentDocId = rootDocId,
                sink = discovered,
                maxDepth = 8
            )
        } catch (e: Exception) {
            DiagnosticsLogger.log("ERROR", tag, "Failed enumerating folder $treeUri: ${e.message}")
            return@withContext ScanSummary(0, 0, 0, 0, 1, System.currentTimeMillis() - startMs)
        }

        var indexed = 0
        var skipped = 0
        var failed = 0
        val discoveredUriStrings = discovered.mapTo(HashSet()) { it.uri.toString() }
        val activeHashes = HashSet<String>()

        for (doc in discovered) {
            try {
                val uriStr = doc.uri.toString()
                val cached = libraryDao.getCachedFingerprint(uriStr)
                if (cached != null &&
                    cached.fileSizeBytes == doc.sizeBytes &&
                    cached.lastModifiedEpochMs == doc.lastModifiedMs
                ) {
                    if (cached.bookHash in tombstones) continue
                    val existing = libraryDao.getBookByHash(cached.bookHash)
                    if (existing != null) {
                        if (existing.localUri != uriStr) {
                            libraryDao.upsertBook(existing.copy(localUri = uriStr))
                        }
                        activeHashes.add(cached.bookHash)
                        skipped++
                        continue
                    }
                }

                val hash = EpubHasher.sha256Uri(resolver, doc.uri)
                if (hash in tombstones) continue

                val meta = EpubMetadataExtractor.extractFromUri(resolver, doc.uri, doc.displayName)
                val existing = libraryDao.getBookByHash(hash)
                val coverPath = if (EpubCoverCache.hasValidCachedEntry(existing?.coverCachePath)) {
                    existing?.coverCachePath
                } else {
                    EpubCoverCache.extractAndCacheCover(context, hash, doc.uri)
                }
                val now = System.currentTimeMillis()
                val suggestedJson = BookGenres.encodeGenres(meta.suggestedGenres)

                val entity = if (existing != null) {
                    existing.copy(
                        title = existing.title.ifBlank { meta.title },
                        author = existing.author?.takeIf { it.isNotBlank() } ?: meta.author,
                        localUri = uriStr,
                        coverCachePath = coverPath,
                        fileSizeBytes = doc.sizeBytes,
                        suggestedGenresJson = existing.suggestedGenresJson ?: suggestedJson
                    )
                } else {
                    BookEntity(
                        bookHash = hash,
                        title = meta.title,
                        author = meta.author,
                        localUri = uriStr,
                        coverCachePath = coverPath,
                        fileSizeBytes = doc.sizeBytes,
                        suggestedGenresJson = suggestedJson,
                        addedAtEpochMs = now,
                        updatedAtEpochMs = 0L,
                        needsSync = true
                    )
                }

                libraryDao.upsertBook(entity)
                libraryDao.upsertCachedFingerprint(
                    FileFingerprintCacheEntity(
                        uriString = uriStr,
                        fileSizeBytes = doc.sizeBytes,
                        lastModifiedEpochMs = doc.lastModifiedMs,
                        bookHash = hash
                    )
                )
                activeHashes.add(hash)
                indexed++
            } catch (e: Exception) {
                failed++
                DiagnosticsLogger.log("WARN", tag, "Failed indexing '${doc.displayName}': ${e.message}")
            }
        }

        // Reconcile stale SAF content:// URIs whose files are no longer readable
        for (book in libraryDao.getAllBooks()) {
            if (book.bookHash in activeHashes) continue
            val rawUri = book.localUri ?: continue
            if (rawUri in discoveredUriStrings) continue
            val parsed = runCatching { Uri.parse(rawUri) }.getOrNull() ?: continue
            val unreadable = when (parsed.scheme) {
                "file" -> parsed.path.isNullOrBlank() || !File(parsed.path!!).exists()
                "content" -> runCatching {
                    resolver.openAssetFileDescriptor(parsed, "r")?.use { } == null
                }.getOrDefault(true)
                else -> false
            }
            if (unreadable) {
                libraryDao.clearLocalFile(book.bookHash)
                libraryDao.deleteCachedFingerprintsByHashes(listOf(book.bookHash))
            }
        }

        val elapsed = System.currentTimeMillis() - startMs
        DiagnosticsLogger.log(
            "INFO",
            tag,
            "Scan finished in ${elapsed}ms: indexed=$indexed, unchanged=$skipped, failed=$failed"
        )
        ScanSummary(
            indexedCount = indexed,
            skippedUnchangedCount = skipped,
            failedCount = failed,
            elapsedMs = elapsed
        )
    }

    private fun collectEpubDocumentsRecursive(
        treeUri: Uri,
        parentDocId: String,
        sink: MutableList<DiscoveredDocument>,
        maxDepth: Int,
        currentDepth: Int = 0
    ) {
        if (currentDepth > maxDepth) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (cursor.moveToNext()) {
                val docId = cursor.getString(idIdx) ?: continue
                val name = cursor.getString(nameIdx) ?: ""
                val mime = cursor.getString(mimeIdx) ?: ""

                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (!name.startsWith(".")) {
                        collectEpubDocumentsRecursive(
                            treeUri = treeUri,
                            parentDocId = docId,
                            sink = sink,
                            maxDepth = maxDepth,
                            currentDepth = currentDepth + 1
                        )
                    }
                } else if (
                    mime.equals("application/epub+zip", ignoreCase = true) ||
                    name.endsWith(".epub", ignoreCase = true)
                ) {
                    val size = if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) cursor.getLong(sizeIdx) else 0L
                    val lastMod = if (modIdx >= 0 && !cursor.isNull(modIdx)) cursor.getLong(modIdx) else 0L
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    sink.add(
                        DiscoveredDocument(
                            uri = docUri,
                            displayName = name,
                            sizeBytes = size,
                            lastModifiedMs = lastMod
                        )
                    )
                }
            }
        }
    }
}
