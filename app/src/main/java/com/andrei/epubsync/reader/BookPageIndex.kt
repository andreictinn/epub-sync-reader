package com.andrei.epubsync.reader

import android.content.Context
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator
import java.io.File
import kotlin.math.roundToInt

/**
 * Lightweight, immutable page index built from Readium's deterministic positions
 * (`Publication.positionsByReadingOrder()`).
 *
 * Positions are stable across font sizes, screen sizes, and Scroll vs. Paged modes.
 */
data class BookPageIndex(
    val totalPages: Int,
    private val resourcePageRanges: Map<String, IntRange>
) {
    val isAvailable: Boolean get() = totalPages > 0

    /**
     * Resolves the 1-indexed current page number.
     * During slider scrubbing, derives the preview page from [progression] so the label updates live.
     */
    fun resolveCurrentPage(
        locator: Locator?,
        progression: Double,
        isScrubbing: Boolean = false
    ): Int? = resolveCurrentPage(
        locatorPosition = locator?.locations?.position,
        progression = progression,
        isScrubbing = isScrubbing
    )

    fun resolveCurrentPage(
        locatorPosition: Int?,
        progression: Double,
        isScrubbing: Boolean = false
    ): Int? {
        if (totalPages <= 0) return null
        if (!isScrubbing && locatorPosition != null && locatorPosition > 0) {
            return locatorPosition.coerceIn(1, totalPages)
        }
        return estimatePageFromProgression(progression)
    }

    /**
     * Estimates a 1-indexed page from a [0.0, 1.0] book progression.
     */
    fun estimatePageFromProgression(progression: Double): Int? {
        if (totalPages <= 0) return null
        val clamped = progression.coerceIn(0.0, 1.0)
        if (clamped <= 0.0) return 1
        if (clamped >= 1.0) return totalPages
        return (clamped * totalPages).roundToInt().coerceIn(1, totalPages)
    }

    /**
     * Returns the starting page number for a chapter/resource href (e.g. from the TOC).
     */
    fun startPageForHref(rawHref: String?): Int? {
        val range = findRangeForHref(rawHref) ?: return null
        return range.first
    }

    /**
     * Returns how many pages remain in the current spine resource/chapter after [currentPage],
     * or null if the resource cannot be matched or is a single-page resource.
     */
    fun pagesRemainingInResource(rawHref: String?, currentPage: Int?): Int? {
        if (currentPage == null || totalPages <= 0) return null
        val range = findRangeForHref(rawHref) ?: return null
        // Single-page resource (e.g. cover or title page): skip "left in chapter" noise
        if (range.first == range.last) return null
        return (range.last - currentPage).coerceAtLeast(0)
    }

    private fun findRangeForHref(rawHref: String?): IntRange? {
        val clean = normalizeHref(rawHref) ?: return null
        resourcePageRanges[clean]?.let { return it }
        return resourcePageRanges.entries.firstOrNull { (key, _) ->
            clean.endsWith(key) || key.endsWith(clean)
        }?.value
    }

    companion object {
        val EMPTY = BookPageIndex(totalPages = 0, resourcePageRanges = emptyMap())

        fun normalizeHref(rawHref: String?): String? =
            rawHref?.substringBefore('#')?.trimStart('/')?.takeIf { it.isNotBlank() }

        /**
         * Builds a [BookPageIndex] from Readium's `Publication.positionsByReadingOrder()`.
         */
        fun fromPositionsByReadingOrder(positionsByResource: List<List<Locator>>): BookPageIndex =
            fromPositionRefs(
                positionsByResource.map { resourcePositions ->
                    resourcePositions.map { loc ->
                        PagePositionRef(
                            href = loc.href.toString(),
                            position = loc.locations.position
                        )
                    }
                }
            )

        fun loadCached(context: Context, bookHash: String, fileSizeBytes: Long?): BookPageIndex? {
            if (fileSizeBytes == null || fileSizeBytes <= 0L) return null
            val cacheFile = cacheFileFor(context, bookHash)
            if (!cacheFile.exists()) return null
            return runCatching {
                val root = JSONObject(cacheFile.readText())
                if (root.optLong("fileSize", -1L) != fileSizeBytes) return null
                val total = root.optInt("totalPages", 0)
                if (total <= 0) return null
                val rangesObj = root.optJSONObject("ranges") ?: return null
                val map = LinkedHashMap<String, IntRange>(rangesObj.length())
                val keys = rangesObj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val arr = rangesObj.optJSONArray(key) ?: continue
                    if (arr.length() == 2) {
                        val start = arr.optInt(0, 0)
                        val end = arr.optInt(1, 0)
                        if (start in 1..end) {
                            map[key] = start..end
                        }
                    }
                }
                BookPageIndex(totalPages = total, resourcePageRanges = map)
            }.getOrNull()
        }

        fun saveCached(context: Context, bookHash: String, fileSizeBytes: Long?, index: BookPageIndex) {
            if (fileSizeBytes == null || fileSizeBytes <= 0L || index.totalPages <= 0) return
            runCatching {
                val cacheFile = cacheFileFor(context, bookHash)
                cacheFile.parentFile?.mkdirs()
                val rangesObj = JSONObject()
                for ((href, range) in index.resourcePageRanges) {
                    rangesObj.put(href, org.json.JSONArray().put(range.first).put(range.last))
                }
                val root = JSONObject()
                    .put("fileSize", fileSizeBytes)
                    .put("totalPages", index.totalPages)
                    .put("ranges", rangesObj)
                cacheFile.writeText(root.toString())
            }
        }

        private fun cacheFileFor(context: Context, bookHash: String): File =
            File(File(context.applicationContext.filesDir, "page_index_cache"), "$bookHash.json")

        /**
         * Pure-Kotlin builder from grouped resource position references (unit-testable without Android Uri).
         */
        fun fromPositionRefs(positionsByResource: List<List<PagePositionRef>>): BookPageIndex {
            if (positionsByResource.isEmpty()) return EMPTY
            val ranges = LinkedHashMap<String, IntRange>(positionsByResource.size)
            var runningCount = 0

            for (resourcePositions in positionsByResource) {
                if (resourcePositions.isEmpty()) continue
                val firstPos = resourcePositions.first().position ?: (runningCount + 1)
                val lastPos = resourcePositions.last().position
                    ?: (runningCount + resourcePositions.size)
                runningCount = maxOf(runningCount + resourcePositions.size, lastPos)

                val cleanHref = normalizeHref(resourcePositions.first().href)
                if (cleanHref != null) {
                    val existing = ranges[cleanHref]
                    ranges[cleanHref] = if (existing == null) {
                        firstPos..lastPos
                    } else {
                        minOf(existing.first, firstPos)..maxOf(existing.last, lastPos)
                    }
                }
            }

            return BookPageIndex(
                totalPages = runningCount,
                resourcePageRanges = ranges
            )
        }
    }
}

data class PagePositionRef(
    val href: String,
    val position: Int?
)

fun formatFooterStats(
    mode: ReaderFooterMode,
    currentPage: Int?,
    totalPages: Int,
    progression: Double,
    estimatedMinutesRemaining: Int?
): String {
    val pct = "${"%.1f".format(progression.coerceIn(0.0, 1.0) * 100)}%"
    val pageCompact = if (currentPage != null && totalPages > 0) "p. $currentPage/$totalPages" else null
    val pageFull = if (currentPage != null && totalPages > 0) "Page $currentPage / $totalPages" else null
    val timeCompact = estimatedMinutesRemaining?.let { formatCompactMinutes(it) }
    val timeFull = estimatedMinutesRemaining?.let { formatVerboseMinutesRemaining(it) }

    return when (mode) {
        ReaderFooterMode.ALL -> buildList {
            pageCompact?.let { add(it) }
            add(pct)
            timeCompact?.let { add(it) }
        }.joinToString("  •  ")

        ReaderFooterMode.PAGE_ONLY -> pageFull ?: pct

        ReaderFooterMode.PERCENT_AND_TIME -> buildList {
            add(pct)
            timeFull?.let { add(it) }
        }.joinToString("  •  ")
    }
}

fun formatCompactMinutes(mins: Int): String =
    if (mins >= 60) {
        val h = mins / 60
        val m = mins % 60
        if (m == 0) "~${h}h" else "~${h}h ${m}m"
    } else {
        "~${mins}m"
    }

fun formatVerboseMinutesRemaining(mins: Int): String =
    if (mins >= 60) {
        val h = mins / 60
        val m = mins % 60
        if (m == 0) "~${h}h left" else "~${h}h ${m}m left"
    } else {
        "~${mins}m left"
    }

fun formatChapterPagesRemaining(pagesLeft: Int): String =
    when (pagesLeft) {
        0 -> "Last p. in ch."
        1 -> "1 p. left in ch."
        else -> "$pagesLeft p. left in ch."
    }

object BookCompletionDetector {
    const val PILL_PROGRESSION_THRESHOLD = 0.98
    const val EXIT_PROMPT_PROGRESSION_THRESHOLD = 0.95
    const val LAST_SPINE_EXIT_THRESHOLD = 0.90

    /**
     * True when the reader is on the final stretch of the book where a subtle,
     * non-blocking "Finish & Rate" pill should appear without interrupting reading.
     */
    fun shouldShowFinishPill(
        isFinished: Boolean,
        isScrubbing: Boolean,
        currentPage: Int?,
        totalPages: Int,
        progression: Double,
        isOnLastSpineItem: Boolean
    ): Boolean {
        if (isFinished || isScrubbing) return false
        if (progression >= PILL_PROGRESSION_THRESHOLD) return true
        if (totalPages > 1 && currentPage != null && currentPage >= totalPages - 1) return true
        if (isOnLastSpineItem && progression >= EXIT_PROMPT_PROGRESSION_THRESHOLD) return true
        return false
    }

    /**
     * True when exiting the reader should ask "Finished this book?" before closing
     * (handles Scroll mode top-of-viewport offset and EPUB back-matter like previews/acknowledgments).
     */
    fun shouldPromptOnExit(
        isFinished: Boolean,
        currentPage: Int?,
        totalPages: Int,
        progression: Double,
        isOnLastSpineItem: Boolean
    ): Boolean {
        if (isFinished) return false
        if (progression >= EXIT_PROMPT_PROGRESSION_THRESHOLD) return true
        if (totalPages > 1 && currentPage != null && currentPage >= totalPages - 1) return true
        if (isOnLastSpineItem && progression >= LAST_SPINE_EXIT_THRESHOLD) return true
        return false
    }
}
