package com.andrei.epubsync.data.scanner

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.FileFingerprintCacheEntity
import com.andrei.epubsync.data.db.LibraryDao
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

class LibraryScanner(
    private val context: Context,
    private val libraryDao: LibraryDao,
    private val getTombstoneHashes: () -> Set<String> = { emptySet() }
) {
    private val tag = "LibraryScanner"

    companion object {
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

    /**
     * Scans all shared storage volumes (internal + external microSD), automatically moves
     * stray EPUBs (from /Download, /Documents, WhatsApp media, etc.) into the canonical
     * /Books folder while deduplicating by SHA-256, and indexes everything cleanly.
     */
    suspend fun scanWholeDeviceAndConsolidate(): ScanSummary = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        if (!hasAllFilesAccess()) {
            DiagnosticsLogger.log("WARN", tag, "All Files Access not granted; skipping whole-device scan")
            return@withContext ScanSummary(0, 0, 0, 0, 0, System.currentTimeMillis() - startMs)
        }

        val tombstones = getTombstoneHashes()
        val roots = discoverStorageRoots()
        val primaryRoot = Environment.getExternalStorageDirectory()
        val canonicalBooksDir = resolveCanonicalBooksDir(primaryRoot)

        val rawFound = mutableListOf<File>()
        for (root in roots) {
            walkForEpubs(root = root, current = root, sink = rawFound, depth = 0, maxDepth = 9)
        }

        // Partition into files already inside a /Books (or /books) folder vs stray files elsewhere
        val (inBooksDirs, strayFiles) = rawFound.partition { isInsideAnyBooksFolder(it) }

        var indexed = 0
        var skipped = 0
        var consolidated = 0
        var prunedDups = 0
        var failed = 0

        val activeHashes = HashSet<String>()

        suspend fun indexSingleFile(file: File): String? {
            val fileUri = Uri.fromFile(file)
            val uriStr = fileUri.toString()
            val size = file.length()
            val lastMod = file.lastModified()

            val cached = libraryDao.getCachedFingerprint(uriStr)
            if (cached != null &&
                cached.fileSizeBytes == size &&
                cached.lastModifiedEpochMs == lastMod
            ) {
                if (cached.bookHash in tombstones) {
                    runCatching { file.delete() }
                    prunedDups++
                    return null
                }
                val existing = libraryDao.getBookByHash(cached.bookHash)
                if (existing != null && EpubCoverCache.hasValidCachedEntry(existing.coverCachePath)) {
                    if (existing.localUri != uriStr) {
                        libraryDao.upsertBook(existing.copy(localUri = uriStr))
                    }
                    skipped++
                    return cached.bookHash
                }
            }

            val hash = EpubHasher.sha256File(file)
            if (hash in tombstones || hash in activeHashes) {
                // Exact duplicate file inside /Books or tombstoned duplicate edition -> prune cleanly
                runCatching { file.delete() }
                prunedDups++
                return null
            }

            val meta = EpubMetadataExtractor.extractFromFile(file)
            val existing = libraryDao.getBookByHash(hash)
            val coverPath = if (EpubCoverCache.hasValidCachedEntry(existing?.coverCachePath)) {
                existing?.coverCachePath
            } else {
                EpubCoverCache.extractAndCacheCover(context, hash, fileUri)
            }
            val now = System.currentTimeMillis()

            val entity = if (existing != null) {
                existing.copy(
                    title = meta.title,
                    author = meta.author ?: existing.author,
                    localUri = uriStr,
                    coverCachePath = coverPath,
                    fileSizeBytes = size
                )
            } else {
                BookEntity(
                    bookHash = hash,
                    title = meta.title,
                    author = meta.author,
                    localUri = uriStr,
                    coverCachePath = coverPath,
                    fileSizeBytes = size,
                    addedAtEpochMs = now,
                    updatedAtEpochMs = now,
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
            indexed++
            return hash
        }

        // 1. Index canonical /Books folders first
        for (file in inBooksDirs) {
            try {
                val h = indexSingleFile(file)
                if (h != null) activeHashes.add(h)
            } catch (e: Exception) {
                failed++
                DiagnosticsLogger.log("WARN", tag, "Failed indexing '${file.name}': ${e.message}")
            }
        }

        // 2. Process stray EPUBs (/Download, /Documents, WhatsApp media, etc.) -> deduplicate & move into /Books
        for (stray in strayFiles) {
            try {
                val hash = EpubHasher.sha256File(stray)
                if (hash in tombstones || hash in activeHashes) {
                    if (runCatching { stray.delete() }.getOrDefault(false)) {
                        prunedDups++
                    }
                    continue
                }

                val movedFile = moveFileSafelyIntoBooks(stray, canonicalBooksDir, hash)
                val indexedHash = indexSingleFile(movedFile)
                if (indexedHash != null) {
                    activeHashes.add(indexedHash)
                    if (movedFile.absolutePath != stray.absolutePath) {
                        consolidated++
                    }
                }
            } catch (e: Exception) {
                failed++
                DiagnosticsLogger.log("WARN", tag, "Failed consolidating '${stray.name}': ${e.message}")
            }
        }

        val elapsed = System.currentTimeMillis() - startMs
        DiagnosticsLogger.log(
            "INFO",
            tag,
            "Whole-device scan in ${elapsed}ms: indexed=$indexed, cached=$skipped, consolidated=$consolidated, prunedDups=$prunedDups"
        )
        ScanSummary(
            indexedCount = indexed,
            skippedUnchangedCount = skipped,
            consolidatedMovedCount = consolidated,
            prunedDuplicatesCount = prunedDups,
            failedCount = failed,
            elapsedMs = elapsed
        )
    }

    private fun discoverStorageRoots(): List<File> {
        val roots = LinkedHashSet<String>()
        runCatching {
            val primary = Environment.getExternalStorageDirectory()
            if (primary != null && primary.exists()) {
                roots.add(primary.canonicalPath)
            }
        }
        // Discover removable microSD volumes (e.g. /storage/1BD1-1821 on Fire Max 11)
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
        // Fallback across storage mount boundaries (e.g. microSD Download -> internal /Books)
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
                // Skip /Android/data and /Android/obb, but ALLOW /Android/media (WhatsApp Documents!)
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

                val entity = if (existing != null) {
                    existing.copy(
                        title = meta.title,
                        author = meta.author ?: existing.author,
                        localUri = uriStr,
                        coverCachePath = coverPath,
                        fileSizeBytes = doc.sizeBytes
                    )
                } else {
                    BookEntity(
                        bookHash = hash,
                        title = meta.title,
                        author = meta.author,
                        localUri = uriStr,
                        coverCachePath = coverPath,
                        fileSizeBytes = doc.sizeBytes,
                        addedAtEpochMs = now,
                        updatedAtEpochMs = now,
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
                indexed++
            } catch (e: Exception) {
                failed++
                DiagnosticsLogger.log("WARN", tag, "Failed indexing '${doc.displayName}': ${e.message}")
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
