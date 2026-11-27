package com.andrei.epubsync

import com.andrei.epubsync.data.scanner.EpubHasher
import com.andrei.epubsync.data.scanner.EpubMetadataExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class EpubScannerUnitTest {

    @Test
    fun `sha256Bytes produces deterministic 64-char hex fingerprint`() {
        val sample = "The Way of Kings - Content Identity Test".toByteArray()
        val first = EpubHasher.sha256Bytes(sample)
        val second = EpubHasher.sha256Bytes(sample)

        assertEquals(64, first.length)
        assertEquals(first, second)
    }

    @Test
    fun `extractFromStream reads OPF title, creator, and normalized dc subjects`() {
        val epubBytes = buildMinimalEpubZip(
            title = "The Left Hand of Darkness",
            author = "Ursula K. Le Guin",
            subjects = listOf("FIC028000", "FICTION / Science Fiction / Space Opera", "Classics")
        )

        val meta = EpubMetadataExtractor.extractFromStream(
            epubStream = epubBytes.inputStream(),
            fallbackTitle = "fallback"
        )

        assertEquals("The Left Hand of Darkness", meta.title)
        assertEquals("Ursula K. Le Guin", meta.author)
        assertEquals(listOf("Sci-Fi", "Classics", "Fiction"), meta.suggestedGenres)
    }

    @Test
    fun `extractFromStream falls back cleanly when OPF missing`() {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("hello.txt"))
            zos.write("not an opf".toByteArray())
            zos.closeEntry()
        }

        val meta = EpubMetadataExtractor.extractFromStream(
            epubStream = out.toByteArray().inputStream(),
            fallbackTitle = "Words of Radiance"
        )

        assertEquals("Words of Radiance", meta.title)
        assertTrue(meta.author == null)
    }

    private fun buildMinimalEpubZip(
        title: String,
        author: String,
        subjects: List<String> = emptyList()
    ): ByteArray {
        val containerXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
              <rootfiles>
                <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
              </rootfiles>
            </container>
        """.trimIndent()

        val subjectXml = subjects.joinToString("\n                ") { "<dc:subject>$it</dc:subject>" }
        val contentOpf = """
            <?xml version="1.0" encoding="UTF-8"?>
            <package xmlns="http://www.idpf.org/2007/opf" version="3.0">
              <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
                <dc:title>$title</dc:title>
                <dc:creator>$author</dc:creator>
                $subjectXml
              </metadata>
            </package>
        """.trimIndent()

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/container.xml"))
            zos.write(containerXml.toByteArray())
            zos.closeEntry()

            zos.putNextEntry(ZipEntry("OEBPS/content.opf"))
            zos.write(contentOpf.toByteArray())
            zos.closeEntry()
        }
        return out.toByteArray()
    }
}
