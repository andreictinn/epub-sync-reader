package com.andrei.epubsync

import com.andrei.epubsync.data.scanner.MetadataNormalizer
import org.junit.Assert.assertEquals
import org.junit.Test

class MetadataNormalizerUnitTest {

    @Test
    fun `flips Last First and unifies Le Guin and Sanderson variants`() {
        assertEquals("Brandon Sanderson", MetadataNormalizer.normalizeAuthor("Sanderson, Brandon"))
        assertEquals("Brandon Sanderson", MetadataNormalizer.normalizeAuthor("TBD, Brandon Sanderson"))
        assertEquals("Ursula K. Le Guin", MetadataNormalizer.normalizeAuthor("Ursula  K. Le Guin"))
        assertEquals("Ursula K. Le Guin", MetadataNormalizer.normalizeAuthor("Ursula K Le Guin"))
        assertEquals("Ursula K. Le Guin", MetadataNormalizer.normalizeAuthor("Le  Guin, Ursula K"))
        assertEquals("Daniel Keyes", MetadataNormalizer.normalizeAuthor("Daniel Keyes [Keyes, Daniel]"))
        assertEquals("Arthur C. Clarke", MetadataNormalizer.normalizeAuthor("ARTHUR C. CLARKE"))
        assertEquals("Milan Kundera", MetadataNormalizer.normalizeAuthor("MILAN KUNDERA"))
        assertEquals("Shirtaloon", MetadataNormalizer.normalizeAuthor("Deverell, Travis"))
        assertEquals("Erich Fromm", MetadataNormalizer.normalizeAuthor("Erich Fromm, Erich Fromm"))
    }

    @Test
    fun `repairs swapped series title and author tags`() {
        val jemisin = MetadataNormalizer.normalize(
            rawTitle = "(eng) N. K. Jemisin - Broken Earth 02",
            rawAuthor = "The Obelisk Gate"
        )
        assertEquals("The Obelisk Gate", jemisin.title)
        assertEquals("N. K. Jemisin", jemisin.author)

        val pratchett = MetadataNormalizer.normalize(
            rawTitle = "Pratchett, Terry - Discworld 21",
            rawAuthor = "Jingo"
        )
        assertEquals("Jingo", pratchett.title)
        assertEquals("Terry Pratchett", pratchett.author)
    }

    @Test
    fun `repairs junk book title and missing author from Anna Archive filenames`() {
        val brown = MetadataNormalizer.normalize(
            rawTitle = "book",
            rawAuthor = "Unknown",
            fallbackFileName = "The lost symbol Robert Langdon Series, Book 3 -- Brown, Dan -- Penguin Random House.epub"
        )
        assertEquals("The Lost Symbol", brown.title)
        assertEquals("Dan Brown", brown.author)

        val kundera = MetadataNormalizer.normalize(
            rawTitle = "Untitled Document",
            rawAuthor = "Unknown",
            fallbackFileName = "The Unbearable Lightness of Being -- MILAN KUNDERA -- c77b7a.epub"
        )
        assertEquals("The Unbearable Lightness of Being", kundera.title)
        assertEquals("Milan Kundera", kundera.author)

        val harvey = MetadataNormalizer.normalize(
            rawTitle = "Orbital",
            rawAuthor = null,
            fallbackFileName = "Orbital -- Samantha Harvey - undifferentiated, Samantha Harvey -- Winner of the 2024 Booker Prize.epub"
        )
        assertEquals("Orbital", harvey.title)
        assertEquals("Samantha Harvey", harvey.author)
    }
}
