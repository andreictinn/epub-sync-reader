package com.andrei.epubsync

import com.andrei.epubsync.data.model.BookRatingTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BookRatingTagsUnitTest {

    @Test
    fun `sanitizeTags strictly keeps canonical categories and drops free-form text`() {
        val cleaned = BookRatingTags.sanitizeTags(
            listOf(
                "page-turner",
                "PAGE-TURNER",
                "  Great prose  ",
                "my custom freeform tag",
                "slow pace",
                ""
            )
        )
        assertEquals(listOf("Page-turner", "Great prose", "Slow pace"), cleaned)
    }

    @Test
    fun `encode and decode round-trips canonical tags and returns null when empty`() {
        assertNull(BookRatingTags.encodeTags(emptyList()))
        assertNull(BookRatingTags.encodeTags(listOf("Unknown tag")))

        val encoded = BookRatingTags.encodeTags(listOf("Rich worldbuilding", "Weak ending"))
        assertEquals(listOf("Rich worldbuilding", "Weak ending"), BookRatingTags.decodeTags(encoded))
        assertEquals(emptyList<String>(), BookRatingTags.decodeTags("not-valid-json"))
    }

    @Test
    fun `normalizeRating clamps strictly to 1 through 5`() {
        assertNull(BookRatingTags.normalizeRating(null))
        assertNull(BookRatingTags.normalizeRating(0))
        assertNull(BookRatingTags.normalizeRating(-2))
        assertNull(BookRatingTags.normalizeRating(6))
        for (star in 1..5) {
            assertEquals(star, BookRatingTags.normalizeRating(star))
        }
    }

    @Test
    fun `polarity helpers distinguish positive and friction categories`() {
        assertTrue(BookRatingTags.isPositive("Page-turner"))
        assertFalse(BookRatingTags.isFriction("Page-turner"))
        assertTrue(BookRatingTags.isFriction("Not my vibe"))
        assertFalse(BookRatingTags.isPositive("Not my vibe"))
    }
}
