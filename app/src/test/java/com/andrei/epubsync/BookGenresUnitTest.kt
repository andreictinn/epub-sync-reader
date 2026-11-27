package com.andrei.epubsync

import com.andrei.epubsync.data.model.BookGenres
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookGenresUnitTest {

    @Test
    fun `encode and decode genres round-trip with case-insensitive deduplication`() {
        val encoded = BookGenres.encodeGenres(listOf("sci-fi", "Sci-Fi", "  Fantasy  ", "Space Noir", "space noir"))
        val decoded = BookGenres.decodeGenres(encoded)

        assertEquals(listOf("Sci-Fi", "Fantasy", "Space Noir"), decoded)
        assertNull(BookGenres.encodeGenres(emptyList()))
        assertEquals(emptyList<String>(), BookGenres.decodeGenres("[]"))
    }

    @Test
    fun `normalizeGenreInput maps aliases and reuses existing custom genre casing`() {
        assertEquals("Sci-Fi", BookGenres.normalizeGenreInput("science fiction"))
        assertEquals("Mystery & Thriller", BookGenres.normalizeGenreInput("thriller"))
        assertEquals(
            "Cyberpunk Noir",
            BookGenres.normalizeGenreInput("cyberpunk noir", existingCatalog = listOf("Cyberpunk Noir"))
        )
        assertNull(BookGenres.normalizeGenreInput("   "))
    }

    @Test
    fun `normalizeEpubSubjects cleans BISAC noise and prefers specific genres`() {
        val raw = listOf(
            "FIC028000",
            "FICTION / Science Fiction / Space Opera",
            "General",
            "Philosophy -- Ethics",
            "Fiction"
        )

        val suggestions = BookGenres.normalizeEpubSubjects(raw, maxSuggestions = 3)

        assertEquals(listOf("Sci-Fi", "Philosophy", "Fiction"), suggestions)
    }

    @Test
    fun `normalizeEpubSubjects caps suggestions at maxSuggestions`() {
        val raw = listOf(
            "Science Fiction",
            "Fantasy",
            "Mystery",
            "History",
            "Philosophy"
        )

        val suggestions = BookGenres.normalizeEpubSubjects(raw, maxSuggestions = 3)

        assertEquals(listOf("Sci-Fi", "Fantasy", "Mystery & Thriller"), suggestions)
    }
}
