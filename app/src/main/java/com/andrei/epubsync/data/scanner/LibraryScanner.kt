package com.andrei.epubsync.data.scanner

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.FileFingerprintCacheEntity
import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ScanSummary(
    val indexedCount: Int,
    val skippedUnchangedCount: Int,
    val failedCount: Int,
    val elapsedMs: Long
)

class LibraryScanner(
    private val context: Context,
    private val libraryDao: LibraryDao
) {
    private val tag = "LibraryScanner"

    private data class DiscoveredDocument(
        val uri: Uri,
        val displayName: String,
        val sizeBytes: Long,
        val lastModifiedMs: Long
    )

    suspend fun scanTreeUri(treeUri: Uri): ScanSummary = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val resolver = context.contentResolver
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
            return@withContext ScanSummary(0, 0, 1, System.currentTimeMillis() - startMs)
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
                        title = existing.title.ifBlank { meta.title },
                        author = existing.author ?: meta.author,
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
