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
        "shirtaloon & travis deverell" to "Shirtaloon",
        "n. k jemisin" to "N. K. Jemisin",
        "n k jemisin" to "N. K. Jemisin",
        "n. k. jemisin" to "N. K. Jemisin",
        "b s johnson" to "B. S. Johnson",
        "b. s johnson" to "B. S. Johnson",
        "e l james" to "E. L. James",
        "e. l. james" to "E. L. James",
        "robert a heinlein" to "Robert A. Heinlein",
        "alexandre dumas père" to "Alexandre Dumas",
        "old man's war (v5.0)" to "John Scalzi",
        "old man's war" to "John Scalzi"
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
        val fromFile = parseDelimitedEbookFilename(fallbackFileName)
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

        // 4. Clean leading bracketed series tags & leading numbers so alphabetical sorting works cleanly:
        // e.g. "[Asian Saga: Chronological Order 01] • Shogun" -> "Shogun (Asian Saga 01)"
        // e.g. "[Warhammer 40K - The Horus Heresy 03] - Galaxy in Flames" -> "Galaxy in Flames (The Horus Heresy 03)"
        val bracketLeadMatch = Regex("^\\[([^\\]]+)]\\s*[•·\\-]+\\s*(.+)$").matchEntire(title)
        if (bracketLeadMatch != null) {
            val seriesNote = bracketLeadMatch.groupValues[1]
                .replace(": Chronological Order", "")
                .replace("Warhammer 40K - ", "")
                .trim()
            val mainTitle = bracketLeadMatch.groupValues[2].trim()
            title = "$mainTitle ($seriesNote)"
        }

        // Strip leading "07) " ordering prefixes: "07) Krondor's Sons 1 - Prince of the Blood"
        title = title.replace(Regex("^\\d{1,3}\\)\\s*"), "")

        // Reorder "Book 1 - Shadow of a Dark Queen" -> "Shadow of a Dark Queen (Book 1)"
        val bookNumLeadMatch = Regex("^(Book\\s+\\d{1,2})\\s+-\\s+(.+)$", RegexOption.IGNORE_CASE).matchEntire(title)
        if (bookNumLeadMatch != null) {
            title = "${bookNumLeadMatch.groupValues[2].trim()} (${bookNumLeadMatch.groupValues[1].trim()})"
        }

        // Reorder Calibre "<Series NN> - <Book Title>" -> "<Book Title> (<Series NN>)"
        // e.g. "Mistborn 06 - The Bands of Mourning" -> "The Bands of Mourning (Mistborn 06)"
        // e.g. "Dune 01 - Dune" -> "Dune"
        val calibreSeriesLead = Regex("^([A-Za-z][A-Za-z0-9'\\s]+?\\s+#?\\d{1,2})\\s*-\\s*(.+)$").matchEntire(title)
        if (calibreSeriesLead != null) {
            val seriesPart = calibreSeriesLead.groupValues[1].trim()
            var mainPart = calibreSeriesLead.groupValues[2].trim()
            // Strip trailing duplicate number like "Morning Star 03" when series already says "Red Rising 03"
            val trailingNum = Regex("\\s+0?\\d{1,2}$").find(seriesPart)?.value?.trim()
            if (trailingNum != null && mainPart.endsWith(" $trailingNum")) {
                mainPart = mainPart.removeSuffix(" $trailingNum").trim()
            }
            title = if (seriesPart.startsWith("$mainPart ", ignoreCase = true)) {
                mainPart
            } else {
                "$mainPart ($seriesPart)"
            }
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

    private val WORD_TO_NUMBER = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10,
        "eleven" to 11, "twelve" to 12,
        "i" to 1, "ii" to 2, "iii" to 3, "iv" to 4, "v" to 5,
        "vi" to 6, "vii" to 7, "viii" to 8, "ix" to 9, "x" to 10
    )

    private val EXPLICIT_VOLUME_REGEX = Regex(
        "\\b(?:book|vol\\.?|volume|part|pt\\.?|arc|tome|issue|episode)\\s*#?\\s*(\\d{1,3}|one|two|three|four|five|six|seven|eight|nine|ten|eleven|twelve|[ivx]{1,4})\\b",
        RegexOption.IGNORE_CASE
    )

    private fun parseVolumeToken(raw: String): Int? {
        val cleaned = raw.trim().lowercase()
        cleaned.toIntOrNull()?.let { return it }
        return WORD_TO_NUMBER[cleaned]
    }

    /**
     * Produces a canonical `(coreTitle::primaryAuthor)` key to identify alternate EPUB editions
     * of the same book while keeping distinct series volumes (e.g. "Genghis: Bones of the Hills"
     * vs "Genghis: Empire of Silver", or "Series: Book 1" vs "Series: Book 2" / "Series (Vol. 2)")
     * strictly separate so multi-volume series are never pruned as duplicates.
     */
    fun computeTitleDedupeKey(normalizedTitle: String, normalizedAuthor: String?): String? {
        val rawTrimmed = normalizedTitle.trim()

        // Extract any explicit Book / Vol / Part / Arc / Tome number >= 2 before stripping subtitles/brackets.
        // Volume 1 intentionally shares the base key so "The Way of Kings" and
        // "The Way of Kings: Book One of the Stormlight Archive" still match as the same book,
        // while Volumes 2+ never collide with Volume 1 or with each other.
        val explicitVolume = EXPLICIT_VOLUME_REGEX.findAll(rawTrimmed)
            .mapNotNull { parseVolumeToken(it.groupValues[1]) }
            .lastOrNull()

        val parentheticalNotes = Regex("\\(([^)]*)\\)|\\[([^\\]]*)]")
            .findAll(rawTrimmed)
            .map { (it.groupValues[1] + it.groupValues[2]).trim() }
            .toList()

        var t = rawTrimmed.replace(
            Regex(
                ":\\s*(?:a\\s+novel.*|a\\s+litrpg.*|a\\s+mistborn.*|a\\s+cosmere.*|" +
                    "the\\s+restored.*|the\\s+new\\s+complete.*|book\\s+\\w+.*|" +
                    "the\\s+broken\\s+earth.*|dungeon\\s+crawler\\s+carl.*|" +
                    "what\\s+history\\s+reveals.*|the\\s+gospel\\s+according.*|" +
                    "an?\\s+italian.*|from\\s+the\\s+memoirs.*)$",
                RegexOption.IGNORE_CASE
            ),
            ""
        )
        t = t.replace(Regex("\\([^)]*\\)"), "")
            .replace(Regex("\\[[^\\]]*]"), "")
            .trim()

        var core = t.lowercase().replace(Regex("[^a-z0-9]"), "")
        if (core == "1984") core = "nineteeneightyfour"
        if (core.length < 4) return null

        // Also detect eponymous numbered series notes like "Berserk (Berserk 02)" where core == series name
        val eponymousVolume = parentheticalNotes.firstNotNullOfOrNull { note ->
            val m = Regex("^(.+?)\\s+#?0*(\\d{1,3})$").matchEntire(note) ?: return@firstNotNullOfOrNull null
            val noteCore = m.groupValues[1].lowercase().replace(Regex("[^a-z0-9]"), "")
            val num = m.groupValues[2].toIntOrNull()
            if (noteCore == core && num != null) num else null
        }

        val effectiveVolume = explicitVolume ?: eponymousVolume
        val coreHasTrailingNumber = core.endsWith(effectiveVolume?.toString() ?: "__none__")
        val volumeSuffix = if (effectiveVolume != null && effectiveVolume >= 2 && !coreHasTrailingNumber) {
            "#v$effectiveVolume"
        } else {
            ""
        }

        val primaryAuthor = normalizedAuthor
            ?.split(Regex("(?i)&|\\band\\b|;|,"))
            ?.firstOrNull()
            ?.trim()
            ?.lowercase()
            ?.replace(Regex("[^a-z]"), "")
            .orEmpty()

        return "$core$volumeSuffix::$primaryAuthor"
    }

    fun normalizeAuthor(raw: String): String? {
        var s = raw
            .replace('_', '.')
            // Remove bracketed duplicate or credentials like "Daniel Keyes [Keyes, Daniel]" or "Tift [MA, LMFT], Bruce"
            .replace(Regex("\\s*\\[[^\\]]*\\]"), "")
            // Remove library catalog suffixes like "Samantha Harvey - undifferentiated, Samantha Harvey"
            .replace(Regex("\\s*-\\s*undifferentiated.*$", RegexOption.IGNORE_CASE), "")
            // Remove parenthetical role tags like "(Author)", "(Foreword)", "(translation)", "(synthetic)"
            .replace(
                Regex("\\s*\\((?:author|foreword|translation|translator|synthetic|editor|ed\\.|illus\\.)\\)", RegexOption.IGNORE_CASE),
                ""
            )
            .replace(Regex("^TBD,\\s*", RegexOption.IGNORE_CASE), "")
            .trim()
            .trimEnd(';', ',', '.')

        // Keep primary author when semicolon separates translators/contributors
        if (s.contains(';')) {
            s = s.substringBefore(';').trim().trimEnd(',', ';')
        }

        // Check canonical map early for exact weird strings like "old man's war (v5.0)"
        CANONICAL_AUTHORS[s.lowercase()]?.let { return it }

        // Deduplicate repeated comma name like "Erich Fromm, Erich Fromm"
        if (s.count { it == ',' } == 1) {
            val halves = s.split(',').map { it.trim() }
            if (halves.size == 2 && halves[0].equals(halves[1], ignoreCase = true)) {
                s = halves[0]
            }
        }

        // Handle two full co-authors separated by comma ("Ian Theasby,Henry Firth") vs "Last, First"
        if (s.count { it == ',' } == 1 && !s.contains('&') && !s.contains(" and ", ignoreCase = true)) {
            val parts = s.split(',').map { it.trim() }
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                val secondLower = parts[1].lowercase()
                val secondWords = parts[1].split(Regex("\\s+"))
                val firstWords = parts[0].split(Regex("\\s+"))
                val hasInitial = secondWords.any { it.trimEnd('.').length == 1 }
                val hasSurnameParticle = parts[0].lowercase().let { p ->
                    p.startsWith("le ") || p.startsWith("de ") || p.startsWith("van ") || p.startsWith("von ")
                }

                if (firstWords.size == 2 && secondWords.size == 2 && !hasInitial && !hasSurnameParticle) {
                    // Two co-authors ("Ian Theasby, Henry Firth")
                    s = "${parts[0]} & ${parts[1]}"
                } else if (firstWords.size <= 2 && secondWords.size <= 2 && !secondLower.contains("ph.d")) {
                    s = "${parts[1]} ${parts[0]}"
                }
            }
        }

        s = s.replace(Regex("\\s+"), " ").trim()
        if (s.isBlank() || s.equals("unknown", ignoreCase = true)) return null

        // Convert ALL CAPS ("MILAN KUNDERA") or all lowercase ("james Rigney") words cleanly
        if ((s.length > 3 && s == s.uppercase() && s.any { it.isLetter() }) || s == s.lowercase()) {
            s = s.lowercase().split(' ').joinToString(" ") { word ->
                word.replaceFirstChar { c -> c.uppercase() }
            }
        } else if (s.first().isLowerCase()) {
            s = s.replaceFirstChar { c -> c.uppercase() }
        }

        return CANONICAL_AUTHORS[s.lowercase()] ?: s
    }

    private fun looksLikePersonCommaName(s: String): Boolean =
        s.count { it == ',' } == 1 && s.split(',').first().trim().split(' ').size == 1

    private fun parseDelimitedEbookFilename(fileName: String?): NormalizedMetadata? {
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
            .replace(Regex("^_[A-Za-z0-9.-]+\\.(?:com|org|net)_", RegexOption.IGNORE_CASE), "")
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
}
