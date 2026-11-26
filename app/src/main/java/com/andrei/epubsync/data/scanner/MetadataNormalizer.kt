package com.andrei.epubsync.data.scanner

data class NormalizedMetadata(
    val title: String,
    val author: String?
)

object MetadataNormalizer {

    private val JUNK_TITLES = setOf("book", "untitled", "untitled document", "unknown", "ebook")

    private val CANONICAL_AUTHORS = mapOf(
        "ursula k le guin" to "Ursula K. Le Guin",
        "ursula k. le guin" to "Ursula K. Le Guin",
        "raymond feist" to "Raymond E. Feist",
        "raymond e feist" to "Raymond E. Feist",
        "raymond e. feist" to "Raymond E. Feist",
        "fyodor dostoevsky" to "Fyodor Dostoyevsky",
        "fyodor dostoyevsky" to "Fyodor Dostoyevsky",
        "arkadi strugatsky & boris strugatsky" to "Arkady & Boris Strugatsky",
        "arkady strugatsky" to "Arkady & Boris Strugatsky",
        "boris arkady" to "Arkady & Boris Strugatsky",
        "deverell, travis" to "Shirtaloon",
        "travis deverell" to "Shirtaloon",
        "n. k jemisin" to "N. K. Jemisin",
        "n k jemisin" to "N. K. Jemisin",
        "n. k. jemisin" to "N. K. Jemisin",
        "b s johnson" to "B. S. Johnson",
        "b. s johnson" to "B. S. Johnson",
        "robert a heinlein" to "Robert A. Heinlein"
    )

    fun normalize(
        rawTitle: String?,
        rawAuthor: String?,
        fallbackFileName: String? = null
    ): NormalizedMetadata {
        var title = rawTitle?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        var author = rawAuthor?.replace(Regex("\\s+"), " ")?.trim()?.takeIf {
            it.isNotBlank() && !it.equals("unknown", ignoreCase = true)
        }

        // 1. Detect swapped Title/Author tags common in converted series EPUBs:
        // e.g. Title="(eng) N. K. Jemisin - Broken Earth 02", Author="The Obelisk Gate"
        // e.g. Title="Pratchett, Terry - Discworld 21", Author="Jingo"
        val cleanedPrefixTitle = title.replace(Regex("^\\([a-zA-Z]{2,4}\\)\\s*"), "")
        val swappedSeriesMatch = Regex("^(.+?)\\s+-\\s+(.+?\\s+\\d{1,3})$").matchEntire(cleanedPrefixTitle)
        if (swappedSeriesMatch != null && author != null && !looksLikePersonCommaName(author)) {
            val extractedAuthor = swappedSeriesMatch.groupValues[1].trim()
            val realBookTitle = author
            title = realBookTitle
            author = extractedAuthor
        }

        // 2. Repair junk/placeholder OPF titles ("book", "Untitled Document") or missing author from filename
        val fromFile = parseAnnaOrCalibreFilename(fallbackFileName)
        if (title.isBlank() || title.lowercase() in JUNK_TITLES) {
            if (fromFile != null) {
                title = fromFile.title
                if (author == null && fromFile.author != null) {
                    author = fromFile.author
                }
            } else if (!fallbackFileName.isNullOrBlank()) {
                title = cleanRawFilenameStem(fallbackFileName)
            }
        } else if (author == null && fromFile?.author != null) {
            author = fromFile.author
        }

        val cleanAuthor = author?.let { normalizeAuthor(it) }

        // 3. Strip redundant leading author prefix inside title:
        // e.g. "Sanderson, Brandon - Mistborn 06 - The Bands of Mourning"
        if (rawAuthor != null && title.startsWith("$rawAuthor - ", ignoreCase = true)) {
            title = title.substring(rawAuthor.length + 3).trim()
        }
        if (cleanAuthor != null && title.startsWith("$cleanAuthor - ", ignoreCase = true)) {
            title = title.substring(cleanAuthor.length + 3).trim()
        }

        title = title
            .replace(Regex("\\s*\\(978\\d{10}\\)\\s*$"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "Untitled Book" }

        return NormalizedMetadata(
            title = title,
            author = cleanAuthor
        )
    }

    fun normalizeAuthor(raw: String): String? {
        var s = raw
            .replace('_', '.')
            // Remove bracketed duplicate like "Daniel Keyes [Keyes, Daniel]"
            .replace(Regex("\\s*\\[[^\\]]*\\]"), "")
            // Remove library catalog suffixes like "Samantha Harvey - undifferentiated, Samantha Harvey"
            .replace(Regex("\\s*-\\s*undifferentiated.*$", RegexOption.IGNORE_CASE), "")
            // Remove parenthetical role tags like "(translation)" or "(synthetic)"
            .replace(Regex("\\s*\\((?:translation|translator|synthetic|editor|ed\\.|illus\\.)\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^TBD,\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
            .trimEnd(';', ',')

        // Keep primary author when semicolon separates translators/contributors
        if (s.contains(';')) {
            s = s.substringBefore(';').trim()
        }

        // Deduplicate repeated comma name like "Erich Fromm, Erich Fromm"
        if (s.count { it == ',' } == 1) {
            val halves = s.split(',').map { it.trim() }
            if (halves.size == 2 && halves[0].equals(halves[1], ignoreCase = true)) {
                s = halves[0]
            }
        }

        // Flip "Last, First" -> "First Last" when there is a single comma and no "&" / "and"
        if (s.count { it == ',' } == 1 && !s.contains('&') && !s.contains(" and ", ignoreCase = true)) {
            val parts = s.split(',').map { it.trim() }
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                val secondLower = parts[1].lowercase()
                val secondWordCount = parts[1].split(Regex("\\s+")).size
                val firstWordCount = parts[0].split(Regex("\\s+")).size
                val hasInitial = parts[1].split(Regex("\\s+")).any { it.trimEnd('.').length == 1 }
                val hasSurnameParticle = parts[0].lowercase().let { p ->
                    p.startsWith("le ") || p.startsWith("de ") || p.startsWith("van ") || p.startsWith("von ")
                }
                if (firstWordCount <= 2 && secondWordCount <= 2 && !secondLower.contains("ph.d") &&
                    (!(firstWordCount == 2 && secondWordCount == 2) || hasInitial || hasSurnameParticle)
                ) {
                    s = "${parts[1]} ${parts[0]}"
                }
            }
        }

        s = s.replace(Regex("\\s+"), " ").trim()
        if (s.isBlank() || s.equals("unknown", ignoreCase = true)) return null

        // Convert ALL CAPS author ("MILAN KUNDERA", "ARTHUR C. CLARKE") to Title Case
        if (s.length > 3 && s == s.uppercase() && s.any { it.isLetter() }) {
            s = s.lowercase().split(' ').joinToString(" ") { word ->
                word.replaceFirstChar { c -> c.uppercase() }
            }
        }

        val canonical = CANONICAL_AUTHORS[s.lowercase()]
        return canonical ?: s
    }

    private fun looksLikePersonCommaName(s: String): Boolean =
        s.count { it == ',' } == 1 && s.split(',').first().trim().split(' ').size == 1

    private fun parseAnnaOrCalibreFilename(fileName: String?): NormalizedMetadata? {
        if (fileName.isNullOrBlank()) return null
        val stem = cleanRawFilenameStem(fileName)
        if (stem.contains(" -- ")) {
            val parts = stem.split(" -- ").map { it.trim() }.filter { it.isNotBlank() }
            if (parts.size >= 2) {
                var rawT = parts[0]
                rawT = rawT.replace(
                    Regex("\\s+(?:\\S+\\s+){1,2}Series,\\s*Book\\s*\\d+.*$", RegexOption.IGNORE_CASE),
                    ""
                )
                if (rawT.equals("the lost symbol", ignoreCase = true)) {
                    rawT = "The Lost Symbol"
                }
                return NormalizedMetadata(
                    title = rawT.trim(),
                    author = normalizeAuthor(parts[1])
                )
            }
        }
        return null
    }

    private fun cleanRawFilenameStem(fileName: String): String =
        fileName
            .removeSuffix(".epub")
            .removeSuffix(".EPUB")
            .replace(Regex("^_OceanofPDF\\.com_", RegexOption.IGNORE_CASE), "")
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
}
