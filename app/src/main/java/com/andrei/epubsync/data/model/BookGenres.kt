package com.andrei.epubsync.data.model

import com.andrei.epubsync.data.db.BookEntity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

object BookGenres {

    val STARTER_GENRES: List<String> = listOf(
        "Fiction",
        "Non-Fiction",
        "Sci-Fi",
        "Fantasy",
        "Mystery & Thriller",
        "Historical Fiction",
        "Classics",
        "Biography & Memoir",
        "History",
        "Science",
        "Philosophy",
        "Psychology",
        "Business & Economics",
        "Self-Help"
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val starterByLower: Map<String, String> = STARTER_GENRES.associateBy { it.lowercase() }

    private val aliasToStarter: Map<String, String> = mapOf(
        "sci-fi" to "Sci-Fi",
        "scifi" to "Sci-Fi",
        "science fiction" to "Sci-Fi",
        "space opera" to "Sci-Fi",
        "cyberpunk" to "Sci-Fi",
        "dystopian" to "Sci-Fi",
        "dystopia" to "Sci-Fi",
        "fantasy" to "Fantasy",
        "epic fantasy" to "Fantasy",
        "urban fantasy" to "Fantasy",
        "high fantasy" to "Fantasy",
        "mystery" to "Mystery & Thriller",
        "thriller" to "Mystery & Thriller",
        "thrillers" to "Mystery & Thriller",
        "detective" to "Mystery & Thriller",
        "crime" to "Mystery & Thriller",
        "suspense" to "Mystery & Thriller",
        "espionage" to "Mystery & Thriller",
        "historical fiction" to "Historical Fiction",
        "classics" to "Classics",
        "classic" to "Classics",
        "classic literature" to "Classics",
        "biography" to "Biography & Memoir",
        "biographies" to "Biography & Memoir",
        "autobiography" to "Biography & Memoir",
        "memoir" to "Biography & Memoir",
        "memoirs" to "Biography & Memoir",
        "biography & autobiography" to "Biography & Memoir",
        "history" to "History",
        "world history" to "History",
        "military history" to "History",
        "ancient history" to "History",
        "science" to "Science",
        "popular science" to "Science",
        "physics" to "Science",
        "biology" to "Science",
        "astronomy" to "Science",
        "mathematics" to "Science",
        "technology" to "Science",
        "computer science" to "Science",
        "philosophy" to "Philosophy",
        "ethics" to "Philosophy",
        "stoicism" to "Philosophy",
        "psychology" to "Psychology",
        "cognitive science" to "Psychology",
        "neuroscience" to "Psychology",
        "mental health" to "Psychology",
        "business" to "Business & Economics",
        "economics" to "Business & Economics",
        "business & economics" to "Business & Economics",
        "finance" to "Business & Economics",
        "investing" to "Business & Economics",
        "management" to "Business & Economics",
        "entrepreneurship" to "Business & Economics",
        "self-help" to "Self-Help",
        "self help" to "Self-Help",
        "personal growth" to "Self-Help",
        "personal development" to "Self-Help",
        "productivity" to "Self-Help",
        "non-fiction" to "Non-Fiction",
        "nonfiction" to "Non-Fiction",
        "fiction" to "Fiction",
        "literary fiction" to "Fiction"
    )

    private val bisacCodeRegex = Regex("^[A-Z]{3}\\d{6}$")

    fun encodeGenres(genres: List<String>): String? {
        val cleaned = dedupeGenres(genres)
        return if (cleaned.isEmpty()) null else json.encodeToString(cleaned)
    }

    fun decodeGenres(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            dedupeGenres(json.decodeFromString<List<String>>(raw))
        }.getOrDefault(emptyList())
    }

    fun normalizeGenreInput(raw: String, existingCatalog: Collection<String> = emptyList()): String? {
        val trimmed = raw.trim().replace(Regex("\\s+"), " ")
        if (trimmed.isBlank()) return null
        val lower = trimmed.lowercase()
        starterByLower[lower]?.let { return it }
        aliasToStarter[lower]?.let { return it }
        existingCatalog.firstOrNull { it.equals(trimmed, ignoreCase = true) }?.let { return it }
        return trimmed
    }

    fun dedupeGenres(genres: Collection<String>): List<String> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<String>()
        for (raw in genres) {
            val cleaned = raw.trim().replace(Regex("\\s+"), " ")
            if (cleaned.isBlank()) continue
            val canonical = starterByLower[cleaned.lowercase()] ?: cleaned
            if (seen.add(canonical.lowercase())) {
                result.add(canonical)
            }
        }
        return result
    }

    /**
     * Extracts up to [maxSuggestions] clean canonical genres from raw EPUB <dc:subject> tags.
     * Filters out noisy BISAC codes and generic filler when more specific genres are present.
     */
    fun normalizeEpubSubjects(rawSubjects: Collection<String>, maxSuggestions: Int = 3): List<String> {
        if (rawSubjects.isEmpty()) return emptyList()
        val specific = LinkedHashSet<String>()
        val broad = LinkedHashSet<String>()

        for (subject in rawSubjects) {
            val parts = subject.split(Regex("[/;|]|--|\u2014"))
            for (part in parts) {
                val cleaned = part.trim().replace(Regex("\\s+"), " ")
                if (cleaned.length < 3) continue
                if (bisacCodeRegex.matches(cleaned.uppercase())) continue
                val lower = cleaned.lowercase()
                if (lower == "general" || lower == "books" || lower == "ebooks" || lower == "epub") continue

                val mapped = aliasToStarter[lower] ?: matchKeywordToStarter(lower) ?: continue
                if (mapped == "Fiction" || mapped == "Non-Fiction") {
                    broad.add(mapped)
                } else {
                    specific.add(mapped)
                }
            }
        }

        val combined = LinkedHashSet<String>()
        combined.addAll(specific)
        if (combined.size < maxSuggestions) {
            combined.addAll(broad)
        }
        return combined.take(maxSuggestions)
    }

    private fun matchKeywordToStarter(lower: String): String? = when {
        "science fiction" in lower || "sci-fi" in lower || "space opera" in lower || "cyberpunk" in lower || "dystop" in lower -> "Sci-Fi"
        "historical fiction" in lower -> "Historical Fiction"
        "fantasy" in lower -> "Fantasy"
        "mystery" in lower || "thriller" in lower || "detective" in lower || "suspense" in lower || "crime" in lower -> "Mystery & Thriller"
        "classic" in lower -> "Classics"
        "biograph" in lower || "memoir" in lower -> "Biography & Memoir"
        "history" in lower -> "History"
        "philosoph" in lower || "stoic" in lower -> "Philosophy"
        "psycholog" in lower || "neurosci" in lower -> "Psychology"
        "business" in lower || "economic" in lower || "financ" in lower || "invest" in lower -> "Business & Economics"
        "self-help" in lower || "self help" in lower || "personal growth" in lower || "productiv" in lower -> "Self-Help"
        "science" in lower || "physics" in lower || "biology" in lower || "astronomy" in lower -> "Science"
        "non-fiction" in lower || "nonfiction" in lower -> "Non-Fiction"
        lower == "fiction" || "literary fiction" in lower -> "Fiction"
        else -> null
    }
}

fun BookEntity.genreList(): List<String> = BookGenres.decodeGenres(genresJson)

fun BookEntity.suggestedGenreList(): List<String> = BookGenres.decodeGenres(suggestedGenresJson)
