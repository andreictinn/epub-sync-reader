package com.andrei.epubsync

import com.andrei.epubsync.reader.BookCompletionDetector
import com.andrei.epubsync.reader.BookPageIndex
import com.andrei.epubsync.reader.PagePositionRef
import com.andrei.epubsync.reader.ReaderFooterMode
import com.andrei.epubsync.reader.formatChapterPagesRemaining
import com.andrei.epubsync.reader.formatFooterStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookPageIndexUnitTest {

    @Test
    fun `builds total pages, chapter start pages, and pages remaining in chapter`() {
        val cover = listOf(PagePositionRef("OEBPS/cover.xhtml", position = 1))
        val ch1 = (2..11).map { PagePositionRef("OEBPS/ch1.xhtml", position = it) }
        val ch2 = (12..25).map { PagePositionRef("OEBPS/ch2.xhtml", position = it) }

        val index = BookPageIndex.fromPositionRefs(listOf(cover, ch1, ch2))

        assertEquals(25, index.totalPages)
        assertEquals(1, index.startPageForHref("OEBPS/cover.xhtml"))
        assertEquals(2, index.startPageForHref("ch1.xhtml#section1"))
        assertEquals(12, index.startPageForHref("/OEBPS/ch2.xhtml"))

        // Single-page resource omits "pages left in chapter"
        assertNull(index.pagesRemainingInResource("OEBPS/cover.xhtml", currentPage = 1))
        // Mid-chapter and last page of chapter
        assertEquals(6, index.pagesRemainingInResource("OEBPS/ch1.xhtml", currentPage = 5))
        assertEquals(0, index.pagesRemainingInResource("OEBPS/ch1.xhtml", currentPage = 11))
    }

    @Test
    fun `resolves current page from locator and switches to progression during scrubbing`() {
        val ch1 = (1..100).map { PagePositionRef("ch1.xhtml", position = it) }
        val index = BookPageIndex.fromPositionRefs(listOf(ch1))

        assertEquals(42, index.resolveCurrentPage(locatorPosition = 42, progression = 0.80, isScrubbing = false))
        assertEquals(80, index.resolveCurrentPage(locatorPosition = 42, progression = 0.80, isScrubbing = true))
        // Fallback when locator has no position
        assertEquals(1, index.resolveCurrentPage(locatorPosition = null, progression = 0.0, isScrubbing = false))
        assertEquals(100, index.resolveCurrentPage(locatorPosition = null, progression = 1.0, isScrubbing = false))
    }

    @Test
    fun `formats footer stats across all display modes`() {
        assertEquals(
            "p. 142/384  •  42.5%  •  ~1h 20m",
            formatFooterStats(
                mode = ReaderFooterMode.ALL,
                currentPage = 142,
                totalPages = 384,
                progression = 0.425,
                estimatedMinutesRemaining = 80
            )
        )
        assertEquals(
            "Page 142 / 384",
            formatFooterStats(
                mode = ReaderFooterMode.PAGE_ONLY,
                currentPage = 142,
                totalPages = 384,
                progression = 0.425,
                estimatedMinutesRemaining = 80
            )
        )
        assertEquals(
            "42.5%  •  ~1h 20m left",
            formatFooterStats(
                mode = ReaderFooterMode.PERCENT_AND_TIME,
                currentPage = 142,
                totalPages = 384,
                progression = 0.425,
                estimatedMinutesRemaining = 80
            )
        )
        assertEquals("Last p. in ch.", formatChapterPagesRemaining(0))
        assertEquals("1 p. left in ch.", formatChapterPagesRemaining(1))
        assertEquals("6 p. left in ch.", formatChapterPagesRemaining(6))
    }

    @Test
    fun `BookCompletionDetector handles scroll-mode penultimate page, back matter on exit, and suppresses finished or scrubbing`() {
        // Mid-book: neither pill nor exit prompt
        assertFalse(
            BookCompletionDetector.shouldShowFinishPill(
                isFinished = false,
                isScrubbing = false,
                currentPage = 150,
                totalPages = 300,
                progression = 0.50,
                isOnLastSpineItem = false
            )
        )
        assertFalse(
            BookCompletionDetector.shouldPromptOnExit(
                isFinished = false,
                currentPage = 150,
                totalPages = 300,
                progression = 0.50,
                isOnLastSpineItem = false
            )
        )

        // Scroll mode: top of viewport on totalPages - 1 still shows pill & prompts on exit
        assertTrue(
            BookCompletionDetector.shouldShowFinishPill(
                isFinished = false,
                isScrubbing = false,
                currentPage = 299,
                totalPages = 300,
                progression = 0.97,
                isOnLastSpineItem = true
            )
        )
        assertTrue(
            BookCompletionDetector.shouldPromptOnExit(
                isFinished = false,
                currentPage = 299,
                totalPages = 300,
                progression = 0.97,
                isOnLastSpineItem = true
            )
        )

        // Back matter: exiting at 95% prompts even if still a few pages before acknowledgments end
        assertFalse(
            BookCompletionDetector.shouldShowFinishPill(
                isFinished = false,
                isScrubbing = false,
                currentPage = 285,
                totalPages = 300,
                progression = 0.95,
                isOnLastSpineItem = false
            )
        )
        assertTrue(
            BookCompletionDetector.shouldPromptOnExit(
                isFinished = false,
                currentPage = 285,
                totalPages = 300,
                progression = 0.95,
                isOnLastSpineItem = false
            )
        )

        // Suppressed while scrubbing slider or when already finished
        assertFalse(
            BookCompletionDetector.shouldShowFinishPill(
                isFinished = false,
                isScrubbing = true,
                currentPage = 300,
                totalPages = 300,
                progression = 1.0,
                isOnLastSpineItem = true
            )
        )
        assertFalse(
            BookCompletionDetector.shouldPromptOnExit(
                isFinished = true,
                currentPage = 300,
                totalPages = 300,
                progression = 1.0,
                isOnLastSpineItem = true
            )
        )
    }
}
