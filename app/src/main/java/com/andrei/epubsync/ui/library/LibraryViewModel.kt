package com.andrei.epubsync.ui.library

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.andrei.epubsync.data.db.BookEntity
import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingPositionEntity
import com.andrei.epubsync.data.scanner.EpubCoverCache
import com.andrei.epubsync.data.scanner.LibraryScanner
import com.andrei.epubsync.data.scanner.MetadataNormalizer
import com.andrei.epubsync.data.scanner.ScanSummary
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId

data class BookShelfItem(
    val book: BookEntity,
    val position: ReadingPositionEntity?
)

data class LibraryUiState(
    val items: List<BookShelfItem> = emptyList(),
    val searchQuery: String = "",
    val isScanning: Boolean = false,
    val lastScanSummary: ScanSummary? = null,
    val folderUriString: String? = null
)

class LibraryViewModel(
    application: Application,
    private val libraryDao: LibraryDao,
    private val scanner: LibraryScanner,
    private val onRequestBackgroundSync: () -> Unit = {}
) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("epub_sync_prefs", Application.MODE_PRIVATE)
    private val searchQuery = MutableStateFlow("")
    private val isScanning = MutableStateFlow(false)
    private val lastScanSummary = MutableStateFlow<ScanSummary?>(null)
    private val folderUriString = MutableStateFlow(prefs.getString("library_tree_uri", null))

    init {
        normalizeExistingMetadataAndCovers()
    }

    private fun normalizeExistingMetadataAndCovers() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val appContext = getApplication<Application>()
                val existing = libraryDao.getAllBooks()
                var cleanedCount = 0
                val now = System.currentTimeMillis()

                for (book in existing) {
                    val decodedLeaf = book.localUri?.let { raw ->
                        Uri.decode(raw).substringAfterLast('/').substringAfterLast(':')
                    }
                    val cleaned = MetadataNormalizer.normalize(
                        rawTitle = book.title,
                        rawAuthor = book.author,
                        fallbackFileName = decodedLeaf
                    )
                    if (cleaned.title != book.title || cleaned.author != book.author) {
                        libraryDao.upsertBook(
                            book.copy(
                                title = cleaned.title,
                                author = cleaned.author,
                                updatedAtEpochMs = now,
                                needsSync = true
                            )
                        )
                        cleanedCount++
                    }

                    val rawUri = book.localUri
                    if (!rawUri.isNullOrBlank() && !EpubCoverCache.hasValidCachedEntry(book.coverCachePath)) {
                        val path = EpubCoverCache.extractAndCacheCover(
                            context = appContext,
                            bookHash = book.bookHash,
                            epubUri = Uri.parse(rawUri)
                        )
                        libraryDao.updateCoverCachePath(book.bookHash, path)
                    }
                }

                if (cleanedCount > 0) {
                    DiagnosticsLogger.log(
                        "INFO",
                        "LibraryViewModel",
                        "Normalized titles/authors on $cleanedCount existing books"
                    )
                    onRequestBackgroundSync()
                }
            }
        }
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        libraryDao.observeAllBooks(),
        libraryDao.observeAllPositions(),
        searchQuery,
        isScanning,
        combine(lastScanSummary, folderUriString) { s, u -> s to u }
    ) { books, positions, query, scanning, (summary, uriStr) ->
        val posByHash = positions.associateBy { it.bookHash }
        val filtered = if (query.isBlank()) {
            books
        } else {
            val q = query.trim().lowercase()
            books.filter {
                it.title.lowercase().contains(q) ||
                    (it.author?.lowercase()?.contains(q) == true)
            }
        }
        val sorted = filtered.sortedWith(
            compareByDescending<BookEntity> { posByHash[it.bookHash]?.updatedAtEpochMs ?: 0L }
                .thenBy { it.title.lowercase() }
        )
        LibraryUiState(
            items = sorted.map { BookShelfItem(book = it, position = posByHash[it.bookHash]) },
            searchQuery = query,
            isScanning = scanning,
            lastScanSummary = summary,
            folderUriString = uriStr
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun onFolderSelected(uri: Uri) {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        try {
            getApplication<Application>().contentResolver.takePersistableUriPermission(uri, flags)
        } catch (e: SecurityException) {
            DiagnosticsLogger.log("WARN", "LibraryViewModel", "Persistable URI warning: ${e.message}")
        }
        prefs.edit().putString("library_tree_uri", uri.toString()).apply()
        folderUriString.value = uri.toString()
        rescanFolder()
    }

    fun rescanFolder() {
        val uriStr = folderUriString.value ?: return
        if (isScanning.value) return
        viewModelScope.launch {
            isScanning.value = true
            try {
                val summary = scanner.scanTreeUri(Uri.parse(uriStr))
                lastScanSummary.value = summary
            } finally {
                isScanning.value = false
            }
        }
    }

    fun toggleBookFinished(book: BookEntity) {
        viewModelScope.launch {
            val nextFinished = !book.isFinished
            val nowMs = System.currentTimeMillis()
            val finishedMs = if (nextFinished) nowMs else null
            val year = finishedMs?.let {
                Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).year
            }
            libraryDao.updateFinishedStatus(
                bookHash = book.bookHash,
                isFinished = nextFinished,
                finishedAtEpochMs = finishedMs,
                finishedYear = year,
                updatedAtEpochMs = nowMs
            )
            DiagnosticsLogger.log(
                "INFO",
                "LibraryViewModel",
                "Book '${book.title}' marked finished=$nextFinished (year=${year ?: "none"})"
            )
            onRequestBackgroundSync()
        }
    }

    class Factory(
        private val application: Application,
        private val libraryDao: LibraryDao,
        private val scanner: LibraryScanner,
        private val onRequestBackgroundSync: () -> Unit = {}
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(LibraryViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return LibraryViewModel(application, libraryDao, scanner, onRequestBackgroundSync) as T
        }
    }
}
