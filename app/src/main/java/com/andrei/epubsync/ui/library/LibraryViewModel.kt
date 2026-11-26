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

enum class ShelfFilter(val label: String) {
    ALL("All"),
    READING("Reading"),
    UNREAD("Unread"),
    FINISHED("Finished")
}

enum class ShelfSort(val label: String) {
    RECENT("Recent"),
    TITLE("Title"),
    AUTHOR("Author")
}

data class BookShelfItem(
    val book: BookEntity,
    val position: ReadingPositionEntity?
)

data class FilterCounts(
    val all: Int = 0,
    val reading: Int = 0,
    val unread: Int = 0,
    val finished: Int = 0
)

data class LibraryUiState(
    val items: List<BookShelfItem> = emptyList(),
    val counts: FilterCounts = FilterCounts(),
    val activeFilter: ShelfFilter = ShelfFilter.ALL,
    val activeSort: ShelfSort = ShelfSort.RECENT,
    val searchQuery: String = "",
    val isScanning: Boolean = false,
    val hasAllFilesAccess: Boolean = false,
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
    private val activeFilter = MutableStateFlow(ShelfFilter.ALL)
    private val activeSort = MutableStateFlow(ShelfSort.RECENT)
    private val isScanning = MutableStateFlow(false)
    private val hasAllFilesAccess = MutableStateFlow(LibraryScanner.hasAllFilesAccess())
    private val lastScanSummary = MutableStateFlow<ScanSummary?>(null)
    private val folderUriString = MutableStateFlow(prefs.getString("library_tree_uri", null))

    private data class ControlsTuple(
        val query: String,
        val filter: ShelfFilter,
        val sort: ShelfSort,
        val scanning: Boolean,
        val allFiles: Boolean,
        val summary: ScanSummary?,
        val uriStr: String?
    )

    private val controlsFlow = combine(
        searchQuery,
        activeFilter,
        activeSort,
        isScanning,
        combine(hasAllFilesAccess, lastScanSummary, folderUriString) { a, s, u -> Triple(a, s, u) }
    ) { q, f, srt, scan, (allFiles, sum, uriStr) ->
        ControlsTuple(q, f, srt, scan, allFiles, sum, uriStr)
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        libraryDao.observeAllBooks(),
        libraryDao.observeAllPositions(),
        controlsFlow
    ) { books, positions, ctrl ->
        val posByHash = positions.associateBy { it.bookHash }

        fun isActivelyReading(b: BookEntity): Boolean {
            if (b.isFinished) return false
            val prog = posByHash[b.bookHash]?.progression ?: 0.0
            return prog > 0.005 || b.startedAtEpochMs != null
        }

        val counts = FilterCounts(
            all = books.size,
            reading = books.count { isActivelyReading(it) },
            unread = books.count { !it.isFinished && !isActivelyReading(it) },
            finished = books.count { it.isFinished }
        )

        val statusFiltered = when (ctrl.filter) {
            ShelfFilter.ALL -> books
            ShelfFilter.READING -> books.filter { isActivelyReading(it) }
            ShelfFilter.UNREAD -> books.filter { !it.isFinished && !isActivelyReading(it) }
            ShelfFilter.FINISHED -> books.filter { it.isFinished }
        }

        val searchFiltered = if (ctrl.query.isBlank()) {
            statusFiltered
        } else {
            val q = ctrl.query.trim().lowercase()
            statusFiltered.filter {
                it.title.lowercase().contains(q) ||
                    (it.author?.lowercase()?.contains(q) == true)
            }
        }

        val sorted = when (ctrl.sort) {
            ShelfSort.RECENT -> searchFiltered.sortedWith(
                compareByDescending<BookEntity> { posByHash[it.bookHash]?.updatedAtEpochMs ?: 0L }
                    .thenBy { it.title.lowercase() }
            )
            ShelfSort.TITLE -> searchFiltered.sortedBy { it.title.lowercase() }
            ShelfSort.AUTHOR -> searchFiltered.sortedWith(
                compareBy<BookEntity> { it.author?.lowercase() ?: "\uFFFF" }
                    .thenBy { it.title.lowercase() }
            )
        }

        LibraryUiState(
            items = sorted.map { BookShelfItem(book = it, position = posByHash[it.bookHash]) },
            counts = counts,
            activeFilter = ctrl.filter,
            activeSort = ctrl.sort,
            searchQuery = ctrl.query,
            isScanning = ctrl.scanning,
            hasAllFilesAccess = ctrl.allFiles,
            lastScanSummary = ctrl.summary,
            folderUriString = ctrl.uriStr
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    init {
        startupNormalizeAndAutoScan()
    }

    private fun startupNormalizeAndAutoScan() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                normalizeExistingBooksInPlace()
            }
            if (LibraryScanner.hasAllFilesAccess()) {
                rescanLibrary()
            } else {
                backfillMissingCoversOnly()
            }
        }
    }

    private suspend fun normalizeExistingBooksInPlace() {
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

    private fun backfillMissingCoversOnly() {
        viewModelScope.launch(Dispatchers.IO) {
            val appContext = getApplication<Application>()
            for (book in libraryDao.getAllBooks()) {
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
        }
    }

    fun refreshPermissionStateAndMaybeScan() {
        val granted = LibraryScanner.hasAllFilesAccess()
        val wasGranted = hasAllFilesAccess.value
        hasAllFilesAccess.value = granted
        if (granted && !wasGranted) {
            rescanLibrary()
        }
    }

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun onFilterSelected(filter: ShelfFilter) {
        activeFilter.value = filter
    }

    fun onSortSelected(sort: ShelfSort) {
        activeSort.value = sort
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
        rescanLibrary()
    }

    fun rescanLibrary() {
        if (isScanning.value) return
        viewModelScope.launch {
            isScanning.value = true
            try {
                val summary = if (LibraryScanner.hasAllFilesAccess()) {
                    hasAllFilesAccess.value = true
                    scanner.scanWholeDeviceAndConsolidate()
                } else {
                    val uriStr = folderUriString.value ?: return@launch
                    scanner.scanTreeUri(Uri.parse(uriStr))
                }
                lastScanSummary.value = summary
                if (summary.indexedCount > 0 || summary.consolidatedMovedCount > 0) {
                    onRequestBackgroundSync()
                }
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
