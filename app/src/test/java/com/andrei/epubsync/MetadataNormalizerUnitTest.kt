package com.andrei.epubsync

import com.andrei.epubsync.data.scanner.MetadataNormalizer
import org.junit.Assert.assertEquals
import org.junit.Test

class MetadataNormalizerUnitTest {

    @Test
    fun `flips Last First and unifies author variants across 299-book library`() {
        assertEquals("Brandon Sanderson", MetadataNormalizer.normalizeAuthor("Sanderson, Brandon"))
        assertEquals("Brandon Sanderson", MetadataNormalizer.normalizeAuthor("TBD, Brandon Sanderson"))
        assertEquals("Ursula K. Le Guin", MetadataNormalizer.normalizeAuthor("Ursula  K. Le Guin"))
        assertEquals("Ursula K. Le Guin", MetadataNormalizer.normalizeAuthor("Ursula K Le Guin"))
        assertEquals("Ursula K. Le Guin", MetadataNormalizer.normalizeAuthor("Le  Guin, Ursula K"))
        assertEquals("Daniel Keyes", MetadataNormalizer.normalizeAuthor("Daniel Keyes [Keyes, Daniel]"))
        assertEquals("Arthur C. Clarke", MetadataNormalizer.normalizeAuthor("ARTHUR C. CLARKE"))
        assertEquals("Milan Kundera", MetadataNormalizer.normalizeAuthor("MILAN KUNDERA"))
        assertEquals("Shirtaloon", MetadataNormalizer.normalizeAuthor("Deverell, Travis"))
        assertEquals("Shirtaloon", MetadataNormalizer.normalizeAuthor("Shirtaloon & Travis Deverell"))
        assertEquals("Erich Fromm", MetadataNormalizer.normalizeAuthor("Erich Fromm, Erich Fromm"))
        assertEquals("John Scalzi", MetadataNormalizer.normalizeAuthor("Old Man's War (v5.0)"))
        assertEquals("Bruce Tift", MetadataNormalizer.normalizeAuthor("Tift [MA, LMFT], Bruce"))
        assertEquals("Ian Theasby & Henry Firth", MetadataNormalizer.normalizeAuthor("Ian Theasby,Henry Firth"))
        assertEquals("James Rigney", MetadataNormalizer.normalizeAuthor("Rigney, james;"))
    }

    @Test
    fun `repairs swapped series title, bracket prefixes, and Calibre series prefixes`() {
        val jemisin = MetadataNormalizer.normalize(
            rawTitle = "(eng) N. K. Jemisin - Broken Earth 02",
            rawAuthor = "The Obelisk Gate"
        )
        assertEquals("The Obelisk Gate", jemisin.title)
        assertEquals("N. K. Jemisin", jemisin.author)

        val shogun = MetadataNormalizer.normalize(
            rawTitle = "[Asian Saga: Chronological Order 01] • Shogun",
            rawAuthor = "Clavell, James"
        )
        assertEquals("Shogun (Asian Saga 01)", shogun.title)
        assertEquals("James Clavell", shogun.author)

        val mistborn6 = MetadataNormalizer.normalize(
            rawTitle = "Sanderson, Brandon - Mistborn 06 - The Bands of Mourning",
            rawAuthor = "Sanderson, Brandon"
        )
        assertEquals("The Bands of Mourning (Mistborn 06)", mistborn6.title)
        assertEquals("Brandon Sanderson", mistborn6.author)

        val dune = MetadataNormalizer.normalize(
            rawTitle = "Herbert, Frank - Dune 01 - Dune",
            rawAuthor = "Herbert, Frank"
        )
        assertEquals("Dune", dune.title)
        assertEquals("Frank Herbert", dune.author)

        val morningStar = MetadataNormalizer.normalize(
            rawTitle = "Brown, Pierce - Red Rising 03 - Morning Star 03",
            rawAuthor = "Brown, Pierce"
        )
        assertEquals("Morning Star (Red Rising 03)", morningStar.title)
        assertEquals("Pierce Brown", morningStar.author)
    }

    @Test
    fun `repairs junk book title and missing author from delimited filenames`() {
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

    @Test
    fun `computeTitleDedupeKey matches alternate editions without colliding distinct series books`() {
        val orwellA = MetadataNormalizer.computeTitleDedupeKey("1984", "George Orwell")
        val orwellB = MetadataNormalizer.computeTitleDedupeKey("Nineteen Eighty-Four", "George Orwell")
        assertEquals(orwellA, orwellB)

        val demA = MetadataNormalizer.computeTitleDedupeKey("How Democracies Die", "Steven Levitsky")
        val demB = MetadataNormalizer.computeTitleDedupeKey(
            "How Democracies Die: What History Reveals About Our Future",
            "Steven Levitsky and Daniel Ziblatt"
        )
        assertEquals(demA, demB)

        val genghis1 = MetadataNormalizer.computeTitleDedupeKey("Genghis: Empire of Silver", "Conn Iggulden")
        val genghis3 = MetadataNormalizer.computeTitleDedupeKey("Genghis: Bones of the Hills", "Conn Iggulden")
        org.junit.Assert.assertNotEquals(genghis1, genghis3)

        // Book 1 alternate edition with ": Book One of..." still matches plain title
        val twokPlain = MetadataNormalizer.computeTitleDedupeKey("The Way of Kings", "Brandon Sanderson")
        val twokSub = MetadataNormalizer.computeTitleDedupeKey(
            "The Way of Kings: Book One of the Stormlight Archive",
            "Brandon Sanderson"
        )
        assertEquals(twokPlain, twokSub)

        // Multi-volume series sharing the same main title must never collide across volumes
        val hwfwm1 = MetadataNormalizer.computeTitleDedupeKey("He Who Fights with Monsters: Book 1", "Shirtaloon")
        val hwfwm2 = MetadataNormalizer.computeTitleDedupeKey("He Who Fights with Monsters: Book 2", "Shirtaloon")
        val hwfwm3 = MetadataNormalizer.computeTitleDedupeKey("He Who Fights with Monsters: Book Three", "Shirtaloon")
        org.junit.Assert.assertNotEquals(hwfwm1, hwfwm2)
        org.junit.Assert.assertNotEquals(hwfwm2, hwfwm3)

        val solo1 = MetadataNormalizer.computeTitleDedupeKey("Solo Leveling (Vol. 1)", "Chugong")
        val solo2 = MetadataNormalizer.computeTitleDedupeKey("Solo Leveling (Vol. 2)", "Chugong")
        org.junit.Assert.assertNotEquals(solo1, solo2)

        val berserk1 = MetadataNormalizer.computeTitleDedupeKey("Berserk (Berserk 01)", "Kentaro Miura")
        val berserk2 = MetadataNormalizer.computeTitleDedupeKey("Berserk (Berserk 02)", "Kentaro Miura")
        org.junit.Assert.assertNotEquals(berserk1, berserk2)
    }
}
