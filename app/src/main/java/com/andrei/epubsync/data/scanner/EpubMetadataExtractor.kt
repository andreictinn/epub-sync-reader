package com.andrei.epubsync.data.scanner

import android.content.ContentResolver
import android.net.Uri
import com.andrei.epubsync.data.model.BookGenres
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory

data class ExtractedEpubMetadata(
    val title: String,
    val author: String?,
    val suggestedGenres: List<String> = emptyList()
)

object EpubMetadataExtractor {

    fun extractFromFile(file: File): ExtractedEpubMetadata {
        val fallbackTitle = file.name
            .removeSuffix(".epub")
            .removeSuffix(".EPUB")
            .replace('_', ' ')
            .trim()
            .ifBlank { "Untitled Book" }

        return runCatching {
            val raw = FileInputStream(file).use { stream ->
                extractFromStream(stream, fallbackTitle)
            }
            val cleaned = MetadataNormalizer.normalize(
                rawTitle = raw.title,
                rawAuthor = raw.author,
                fallbackFileName = file.name
            )
            ExtractedEpubMetadata(
                title = cleaned.title,
                author = cleaned.author,
                suggestedGenres = raw.suggestedGenres
            )
        }.getOrElse {
            val cleaned = MetadataNormalizer.normalize(fallbackTitle, null, file.name)
            ExtractedEpubMetadata(title = cleaned.title, author = cleaned.author)
        }
    }

    fun extractFromUri(
        contentResolver: ContentResolver,
        uri: Uri,
        fallbackFileName: String
    ): ExtractedEpubMetadata {
        if (uri.scheme == "file") {
            val p = uri.path
            if (!p.isNullOrBlank()) return extractFromFile(File(p))
        }
        val fallbackTitle = fallbackFileName
            .removeSuffix(".epub")
            .removeSuffix(".EPUB")
            .replace('_', ' ')
            .trim()
            .ifBlank { "Untitled Book" }

        return runCatching {
            val raw = contentResolver.openInputStream(uri)?.use { stream ->
                extractFromStream(stream, fallbackTitle)
            } ?: ExtractedEpubMetadata(title = fallbackTitle, author = null)
            val cleaned = MetadataNormalizer.normalize(
                rawTitle = raw.title,
                rawAuthor = raw.author,
                fallbackFileName = fallbackFileName
            )
            ExtractedEpubMetadata(
                title = cleaned.title,
                author = cleaned.author,
                suggestedGenres = raw.suggestedGenres
            )
        }.getOrElse {
            val cleaned = MetadataNormalizer.normalize(fallbackTitle, null, fallbackFileName)
            ExtractedEpubMetadata(title = cleaned.title, author = cleaned.author)
        }
    }

    fun extractFromStream(
        epubStream: InputStream,
        fallbackTitle: String
    ): ExtractedEpubMetadata {
        var containerXmlBytes: ByteArray? = null
        val opfCandidates = LinkedHashMap<String, ByteArray>()

        ZipInputStream(epubStream).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val normalizedName = entry.name.replace('\\', '/')
                    when {
                        normalizedName.equals("META-INF/container.xml", ignoreCase = true) -> {
                            containerXmlBytes = zis.readBytesLimited(256 * 1024)
                        }
                        normalizedName.endsWith(".opf", ignoreCase = true) -> {
                            opfCandidates[normalizedName] = zis.readBytesLimited(2 * 1024 * 1024)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val preferredOpfPath = containerXmlBytes?.let { parseRootfilePath(it) }
        val opfBytes = when {
            preferredOpfPath != null && opfCandidates.containsKey(preferredOpfPath) ->
                opfCandidates[preferredOpfPath]
            preferredOpfPath != null ->
                opfCandidates.entries.firstOrNull { it.key.equals(preferredOpfPath, ignoreCase = true) }?.value
            else -> opfCandidates.values.firstOrNull()
        } ?: opfCandidates.values.firstOrNull()

        if (opfBytes == null) {
            return ExtractedEpubMetadata(title = fallbackTitle, author = null)
        }

        return parseOpfMetadata(opfBytes, fallbackTitle)
    }

    private fun ZipInputStream.readBytesLimited(maxBytes: Int): ByteArray {
        val buffer = ByteArray(8 * 1024)
        val out = java.io.ByteArrayOutputStream()
        var total = 0
        var n = read(buffer)
        while (n > 0 && total < maxBytes) {
            val toWrite = minOf(n, maxBytes - total)
            out.write(buffer, 0, toWrite)
            total += toWrite
            n = read(buffer)
        }
        return out.toByteArray()
    }

    private fun parseRootfilePath(containerBytes: ByteArray): String? = runCatching {
        val doc = safeDocumentBuilder().parse(ByteArrayInputStream(containerBytes))
        val nodes = doc.getElementsByTagName("rootfile")
        if (nodes.length > 0) {
            nodes.item(0)?.attributes?.getNamedItem("full-path")?.nodeValue?.trim()
        } else {
            null
        }
    }.getOrNull()

    private fun parseOpfMetadata(opfBytes: ByteArray, fallbackTitle: String): ExtractedEpubMetadata =
        runCatching {
            val doc = safeDocumentBuilder().parse(ByteArrayInputStream(opfBytes))
            val title = firstTagText(doc, "dc:title")
                ?: firstTagText(doc, "title")
                ?: fallbackTitle
            val author = firstTagText(doc, "dc:creator")
                ?: firstTagText(doc, "creator")
            val rawSubjects = allTagTexts(doc, "dc:subject") + allTagTexts(doc, "subject")
            val suggestedGenres = BookGenres.normalizeEpubSubjects(rawSubjects)

            ExtractedEpubMetadata(
                title = title.trim().ifBlank { fallbackTitle },
                author = author?.trim()?.takeIf { it.isNotBlank() },
                suggestedGenres = suggestedGenres
            )
        }.getOrDefault(ExtractedEpubMetadata(title = fallbackTitle, author = null))

    private fun firstTagText(doc: org.w3c.dom.Document, tagName: String): String? {
        val list = doc.getElementsByTagName(tagName)
        for (i in 0 until list.length) {
            val text = list.item(i)?.textContent?.trim()
            if (!text.isNullOrBlank()) return text
        }
        return null
    }

    private fun allTagTexts(doc: org.w3c.dom.Document, tagName: String): List<String> {
        val list = doc.getElementsByTagName(tagName)
        val out = ArrayList<String>(list.length)
        for (i in 0 until list.length) {
            val text = list.item(i)?.textContent?.trim()
            if (!text.isNullOrBlank()) out.add(text)
        }
        return out
    }

    private fun safeDocumentBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        isExpandEntityReferences = false
    }.newDocumentBuilder()
}
