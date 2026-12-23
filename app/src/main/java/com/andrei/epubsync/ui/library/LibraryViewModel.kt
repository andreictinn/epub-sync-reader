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
import com.andrei.epubsync.data.model.BookGenres
import com.andrei.epubsync.data.model.BookRatingTags
import com.andrei.epubsync.data.model.genreList
import com.andrei.epubsync.data.model.ratingTagList
import com.andrei.epubsync.data.scanner.EpubCoverCache
import com.andrei.epubsync.data.scanner.EpubMetadataExtractor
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
import java.io.File
import java.time.Instant
import java.time.ZoneId

enum class ShelfFilter(val label: String) {
    ALL("All"),
    READING("Reading"),
    UNREAD("Unread"),
    FINISHED("Finished"),
    DNF("DNF")
}

enum class ShelfSort(val label: String) {
    RECENT("Recent"),
    TITLE("Title"),
    AUTHOR("Author"),
    RATING("Rating")
}

enum class RatingFilter(val label: String) {
    ALL("All ratings"),
    FAVORITES("4–5★"),
    FIVE_STAR("5★ only"),
    RATED("Rated"),
    UNRATED_FINISHED("Unrated finished")
}

data class BookShelfItem(
    val book: BookEntity,
    val position: ReadingPositionEntity?
)

data class FilterCounts(
    val all: Int = 0,
    val reading: Int = 0,
    val unread: Int = 0,
    val finished: Int = 0,
    val dnf: Int = 0
)

const val YEAR_FILTER_UNDATED = 0

data class LibraryUiState(
    val items: List<BookShelfItem> = emptyList(),
    val counts: FilterCounts = FilterCounts(),
    val activeFilter: ShelfFilter = ShelfFilter.ALL,
    val activeSort: ShelfSort = ShelfSort.RECENT,
    val selectedGenre: String? = null,
    val selectedYear: Int? = null,
    val selectedRatingFilter: RatingFilter = RatingFilter.ALL,
    val hasRatedBooks: Boolean = false,
    val availableGenres: List<String> = emptyList(),
    val customGenres: List<String> = emptyList(),
    val availableYears: List<Int> = emptyList(),
    val hasUndatedFinished: Boolean = false,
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
    private val addTombstoneBookHashes: (Collection<String>) -> Unit = {},
    private val onRequestBackgroundSync: () -> Unit = {}
) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("epub_sync_prefs", Application.MODE_PRIVATE)
    private val searchQuery = MutableStateFlow("")
    private val activeFilter = MutableStateFlow(ShelfFilter.ALL)
    private val activeSort = MutableStateFlow(ShelfSort.RECENT)
    private val selectedGenre = MutableStateFlow<String?>(null)
    private val selectedYear = MutableStateFlow<Int?>(null)
    private val selectedRatingFilter = MutableStateFlow(RatingFilter.ALL)
    private val isScanning = MutableStateFlow(false)
    private val hasAllFilesAccess = MutableStateFlow(LibraryScanner.hasAllFilesAccess())
    private val lastScanSummary = MutableStateFlow<ScanSummary?>(null)
    private val folderUriString = MutableStateFlow(prefs.getString("library_tree_uri", null))

    private data class ControlsTuple(
        val query: String,
        val filter: ShelfFilter,
        val sort: ShelfSort,
        val genre: String?,
        val year: Int?,
        val ratingFilter: RatingFilter,
        val scanning: Boolean,
        val allFiles: Boolean,
        val summary: ScanSummary?,
        val uriStr: String?
    )

    private val categoryFilterFlow = combine(
        selectedGenre,
        selectedYear,
        selectedRatingFilter
    ) { g, y, r -> Triple(g, y, r) }

    private val controlsFlow = combine(
        searchQuery,
        activeFilter,
        activeSort,
        categoryFilterFlow,
        combine(isScanning, hasAllFilesAccess, lastScanSummary, folderUriString) { scan, allFiles, sum, uriStr ->
            listOf(scan, allFiles, sum, uriStr)
        }
    ) { q, f, srt, (genre, year, ratingFilter), misc ->
        ControlsTuple(
            query = q,
            filter = f,
            sort = srt,
            genre = genre,
            year = year,
            ratingFilter = ratingFilter,
            scanning = misc[0] as Boolean,
            allFiles = misc[1] as Boolean,
            summary = misc[2] as ScanSummary?,
            uriStr = misc[3] as String?
        )
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        libraryDao.observeAllBooks(),
        libraryDao.observeAllPositions(),
        controlsFlow
    ) { books, positions, ctrl ->
        val posByHash = positions.associateBy { it.bookHash }
        val genresByHash = books.associate { it.bookHash to it.genreList() }
        val ratingTagsByHash = books.associate { it.bookHash to it.ratingTagList() }

        fun isActivelyReading(b: BookEntity): Boolean {
            if (b.isFinished || b.isDnf) return false
            val prog = posByHash[b.bookHash]?.progression ?: 0.0
            return prog > 0.005 || b.startedAtEpochMs != null
        }

        val counts = FilterCounts(
            all = books.size,
            reading = books.count { isActivelyReading(it) },
            unread = books.count { !it.isFinished && !it.isDnf && !isActivelyReading(it) },
            finished = books.count { it.isFinished },
            dnf = books.count { !it.isFinished && it.isDnf }
        )

        val starterLower = BookGenres.STARTER_GENRES.map { it.lowercase() }.toSet()
        val availableGenres = genresByHash.values
            .flatten()
            .let { BookGenres.dedupeGenres(it) }
            .sortedBy { it.lowercase() }
        val customGenres = availableGenres.filter { it.lowercase() !in starterLower }

        val finishedBooks = books.filter { it.isFinished }
        val availableYears = finishedBooks
            .mapNotNull { it.finishedYear }
            .distinct()
            .sortedDescending()
        val hasUndatedFinished = finishedBooks.any { it.finishedYear == null }
        val hasRatedBooks = books.any { it.rating != null }

        val statusFiltered = when (ctrl.filter) {
            ShelfFilter.ALL -> books
            ShelfFilter.READING -> books.filter { isActivelyReading(it) }
            ShelfFilter.UNREAD -> books.filter { !it.isFinished && !it.isDnf && !isActivelyReading(it) }
            ShelfFilter.FINISHED -> books.filter { it.isFinished }
            ShelfFilter.DNF -> books.filter { !it.isFinished && it.isDnf }
        }

        val genreFiltered = if (ctrl.genre == null) {
            statusFiltered
        } else {
            statusFiltered.filter { book ->
                genresByHash[book.bookHash].orEmpty().any { it.equals(ctrl.genre, ignoreCase = true) }
            }
        }

        val yearFiltered = when (val y = ctrl.year) {
            null -> genreFiltered
            YEAR_FILTER_UNDATED -> genreFiltered.filter { it.isFinished && it.finishedYear == null }
            else -> genreFiltered.filter { it.isFinished && it.finishedYear == y }
        }

        val ratingFiltered = when (ctrl.ratingFilter) {
            RatingFilter.ALL -> yearFiltered
            RatingFilter.FAVORITES -> yearFiltered.filter { (it.rating ?: 0) >= 4 }
            RatingFilter.FIVE_STAR -> yearFiltered.filter { it.rating == 5 }
            RatingFilter.RATED -> yearFiltered.filter { it.rating != null }
            RatingFilter.UNRATED_FINISHED -> yearFiltered.filter { it.isFinished && it.rating == null }
        }

        val searchFiltered = if (ctrl.query.isBlank()) {
            ratingFiltered
        } else {
            val q = ctrl.query.trim().lowercase()
            ratingFiltered.filter { book ->
                book.title.lowercase().contains(q) ||
                    (book.author?.lowercase()?.contains(q) == true) ||
                    genresByHash[book.bookHash].orEmpty().any { it.lowercase().contains(q) } ||
                    ratingTagsByHash[book.bookHash].orEmpty().any { it.lowercase().contains(q) }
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
            ShelfSort.RATING -> searchFiltered.sortedWith(
                compareByDescending<BookEntity> { it.rating ?: 0 }
                    .thenBy { it.title.lowercase() }
            )
        }

        LibraryUiState(
            items = sorted.map { BookShelfItem(book = it, position = posByHash[it.bookHash]) },
            counts = counts,
            activeFilter = ctrl.filter,
            activeSort = ctrl.sort,
            selectedGenre = ctrl.genre,
            selectedYear = ctrl.year,
            selectedRatingFilter = ctrl.ratingFilter,
            hasRatedBooks = hasRatedBooks,
            availableGenres = availableGenres,
            customGenres = customGenres,
            availableYears = availableYears,
            hasUndatedFinished = hasUndatedFinished,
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
            if (prefs.getInt("metadata_norm_migration_version", 0) < 1) {
                withContext(Dispatchers.IO) {
                    normalizeExistingBooksInPlace()
                }
                prefs.edit().putInt("metadata_norm_migration_version", 1).apply()
            }
            if (LibraryScanner.hasAllFilesAccess() || !folderUriString.value.isNullOrBlank()) {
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

    fun onGenreFilterSelected(genre: String?) {
        selectedGenre.value = genre
    }

    fun onYearFilterSelected(year: Int?) {
        selectedYear.value = year
    }

    fun onRatingFilterSelected(filter: RatingFilter) {
        selectedRatingFilter.value = filter
    }

    fun clearCategoryFilters() {
        selectedGenre.value = null
        selectedYear.value = null
        selectedRatingFilter.value = RatingFilter.ALL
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
        if (!isScanning.compareAndSet(expect = false, update = true)) return
        viewModelScope.launch {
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

    fun saveBookOrganization(
        book: BookEntity,
        update: BookOrganizationSave
    ) {
        viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            val resolvedTitle = update.title.trim().ifBlank { book.title }
            val resolvedAuthor = update.author?.trim()?.takeIf { it.isNotBlank() }
            val resolvedFinished = update.isFinished || update.finishedYear != null
            val resolvedYear = if (resolvedFinished) update.finishedYear else null
            val resolvedFinishedMs = when {
                !resolvedFinished -> null
                book.finishedAtEpochMs != null -> book.finishedAtEpochMs
                else -> nowMs
            }
            val resolvedDnf = !resolvedFinished && update.isDnf
            val resolvedDnfMs = when {
                !resolvedDnf -> null
                book.dnfAtEpochMs != null -> book.dnfAtEpochMs
                else -> nowMs
            }
            val resolvedRating = BookRatingTags.normalizeRating(update.rating)
            val resolvedRatedAtMs = when {
                resolvedRating == null -> null
                resolvedRating == book.rating && book.ratedAtEpochMs != null -> book.ratedAtEpochMs
                else -> nowMs
            }
            val encodedGenres = BookGenres.encodeGenres(update.genres)
            val encodedRatingTags = BookRatingTags.encodeTags(update.ratingTags)

            libraryDao.updateBookDetailsAndOrganization(
                bookHash = book.bookHash,
                title = resolvedTitle,
                author = resolvedAuthor,
                genresJson = encodedGenres,
                isFinished = resolvedFinished,
                finishedAtEpochMs = resolvedFinishedMs,
                finishedYear = resolvedYear,
                isDnf = resolvedDnf,
                dnfAtEpochMs = resolvedDnfMs,
                rating = resolvedRating,
                ratedAtEpochMs = resolvedRatedAtMs,
                ratingTagsJson = encodedRatingTags,
                updatedAtEpochMs = nowMs
            )
            DiagnosticsLogger.log(
                "INFO",
                "LibraryViewModel",
                "Updated '$resolvedTitle': finished=$resolvedFinished, dnf=$resolvedDnf, rating=${resolvedRating ?: "none"}, tags=${BookRatingTags.sanitizeTags(update.ratingTags)}"
            )
            onRequestBackgroundSync()
        }
    }

    fun saveQuickRatingAndFinish(
        book: BookEntity,
        rating: Int?,
        ratingTags: List<String>,
        markFinished: Boolean = true
    ) {
        viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            val resolvedFinished = markFinished || book.isFinished
            val resolvedFinishedMs = when {
                !resolvedFinished -> null
                book.finishedAtEpochMs != null -> book.finishedAtEpochMs
                else -> nowMs
            }
            val resolvedYear = when {
                !resolvedFinished -> null
                book.finishedYear != null -> book.finishedYear
                else -> Instant.ofEpochMilli(resolvedFinishedMs ?: nowMs)
                    .atZone(ZoneId.systemDefault())
                    .year
            }
            val resolvedRating = BookRatingTags.normalizeRating(rating)
            val resolvedRatedAtMs = when {
                resolvedRating == null -> null
                resolvedRating == book.rating && book.ratedAtEpochMs != null -> book.ratedAtEpochMs
                else -> nowMs
            }
            val encodedTags = BookRatingTags.encodeTags(ratingTags)

            libraryDao.updateBookRatingAndFinish(
                bookHash = book.bookHash,
                isFinished = resolvedFinished,
                finishedAtEpochMs = resolvedFinishedMs,
                finishedYear = resolvedYear,
                rating = resolvedRating,
                ratedAtEpochMs = resolvedRatedAtMs,
                ratingTagsJson = encodedTags,
                updatedAtEpochMs = nowMs
            )
            DiagnosticsLogger.log(
                "INFO",
                "LibraryViewModel",
                "Quick-rated '${book.title}': finished=$resolvedFinished, rating=${resolvedRating ?: "none"}, tags=${BookRatingTags.sanitizeTags(ratingTags)}"
            )
            onRequestBackgroundSync()
        }
    }

    fun deleteBooksFromLibrary(
        books: List<BookEntity>,
        onCompleted: (movedFilesCount: Int) -> Unit = {}
    ) {
        if (books.isEmpty()) return
        viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            val hashes = books.map { it.bookHash }.distinct()
            var movedFiles = 0

            withContext(Dispatchers.IO) {
                for (book in books) {
                    if (scanner.moveLocalBookFileToTrash(book)) {
                        movedFiles++
                    }
                    val coverPath = book.coverCachePath
                    if (!coverPath.isNullOrBlank() && coverPath != EpubCoverCache.NO_COVER_SENTINEL) {
                        runCatching { File(coverPath).delete() }
                    }
                }
                addTombstoneBookHashes(hashes)
                hashes.chunked(500).forEach { chunk ->
                    libraryDao.softDeleteAnnotationsForBooks(chunk, nowMs)
                    libraryDao.deletePositionsByHashes(chunk)
                    libraryDao.deleteCachedFingerprintsByHashes(chunk)
                    libraryDao.deleteBooksByHashes(chunk)
                }
            }

            DiagnosticsLogger.log(
                "INFO",
                "LibraryViewModel",
                "Deleted ${hashes.size} book(s) from library (moved $movedFiles file(s) to /Books/.trash)"
            )
            onCompleted(movedFiles)
            onRequestBackgroundSync()
        }
    }

    fun restoreTrashedAndRescan(onCompleted: (restoredFiles: Int) -> Unit = {}) {
        viewModelScope.launch {
            val restored = scanner.restoreTrashedBooks()
            onCompleted(restored)
            if (LibraryScanner.hasAllFilesAccess() || !folderUriString.value.isNullOrBlank()) {
                rescanLibrary()
            }
        }
    }

    fun removeLocalFileOnly(book: BookEntity) {
        viewModelScope.launch {
            val moved = withContext(Dispatchers.IO) {
                val movedFile = scanner.moveLocalBookFileToTrash(book)
                libraryDao.clearLocalFile(book.bookHash)
                libraryDao.deleteCachedFingerprintsByHashes(listOf(book.bookHash))
                movedFile
            }
            DiagnosticsLogger.log(
                "INFO",
                "LibraryViewModel",
                "Removed local file for '${book.title}' (movedToTrash=$moved, kept in Finished history)"
            )
        }
    }

    fun ensureSuggestedGenresLoaded(book: BookEntity) {
        if (book.suggestedGenresJson != null) return
        val rawUri = book.localUri ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val appContext = getApplication<Application>()
            val uri = Uri.parse(rawUri)
            val fallbackName = Uri.decode(rawUri).substringAfterLast('/').substringAfterLast(':')
            val meta = EpubMetadataExtractor.extractFromUri(
                contentResolver = appContext.contentResolver,
                uri = uri,
                fallbackFileName = fallbackName.ifBlank { book.title }
            )
            val encoded = BookGenres.encodeGenres(meta.suggestedGenres) ?: "[]"
            libraryDao.updateSuggestedGenres(book.bookHash, encoded)
        }
    }

    fun bulkOrganizeBooks(
        bookHashes: Set<String>,
        addGenres: List<String>,
        removeGenres: List<String>,
        yearAction: BulkYearAction,
        targetYear: Int?
    ) {
        if (bookHashes.isEmpty()) return
        viewModelScope.launch {
            val nowMs = System.currentTimeMillis()
            val removeLower = removeGenres.map { it.lowercase() }.toSet()
            var updatedCount = 0

            for (hash in bookHashes) {
                val book = libraryDao.getBookByHash(hash) ?: continue
                val nextGenres = BookGenres.dedupeGenres(
                    book.genreList().filterNot { it.lowercase() in removeLower } + addGenres
                )
                val (nextFinished, nextYear, nextFinishedMs) = when (yearAction) {
                    BulkYearAction.UNCHANGED -> Triple(book.isFinished, book.finishedYear, book.finishedAtEpochMs)
                    BulkYearAction.SET_YEAR -> Triple(true, targetYear, book.finishedAtEpochMs ?: nowMs)
                    BulkYearAction.SET_UNDATED -> Triple(true, null, book.finishedAtEpochMs ?: nowMs)
                    BulkYearAction.MARK_UNFINISHED -> Triple(false, null, null)
                }
                libraryDao.updateBookOrganization(
                    bookHash = hash,
                    genresJson = BookGenres.encodeGenres(nextGenres),
                    isFinished = nextFinished,
                    finishedAtEpochMs = nextFinishedMs,
                    finishedYear = nextYear,
                    updatedAtEpochMs = nowMs
                )
                updatedCount++
            }

            if (updatedCount > 0) {
                DiagnosticsLogger.log(
                    "INFO",
                    "LibraryViewModel",
                    "Bulk organized $updatedCount books (addGenres=$addGenres, removeGenres=$removeGenres, yearAction=$yearAction, year=$targetYear)"
                )
                onRequestBackgroundSync()
            }
        }
    }

    class Factory(
        private val application: Application,
        private val libraryDao: LibraryDao,
        private val scanner: LibraryScanner,
        private val addTombstoneBookHashes: (Collection<String>) -> Unit = {},
        private val onRequestBackgroundSync: () -> Unit = {}
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            require(modelClass.isAssignableFrom(LibraryViewModel::class.java)) {
                "Unknown ViewModel class: ${modelClass.name}"
            }
            return LibraryViewModel(
                application = application,
                libraryDao = libraryDao,
                scanner = scanner,
                addTombstoneBookHashes = addTombstoneBookHashes,
                onRequestBackgroundSync = onRequestBackgroundSync
            ) as T
        }
    }
}
