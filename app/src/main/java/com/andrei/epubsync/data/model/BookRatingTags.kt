package com.andrei.epubsync.data.model

import com.andrei.epubsync.data.db.BookEntity
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Curated, fixed-category "why" tags for book ratings and DNF impressions.
 * Free-form text is intentionally disallowed to keep future recommendation signals consistent.
 */
object BookRatingTags {

    val POSITIVE_TAGS: List<String> = listOf(
        "Page-turner",
        "Great prose",
        "Rich worldbuilding",
        "Compelling characters",
        "Thought-provoking",
        "Emotional",
        "Re-readable"
    )

    val FRICTION_TAGS: List<String> = listOf(
        "Slow pace",
        "Predictable",
        "Hard to follow",
        "Weak ending",
        "Not my vibe"
    )

    val ALL_TAGS: List<String> = POSITIVE_TAGS + FRICTION_TAGS

    private val canonicalByLower: Map<String, String> = ALL_TAGS.associateBy { it.lowercase() }
    private val positiveLower: Set<String> = POSITIVE_TAGS.map { it.lowercase() }.toSet()
    private val frictionLower: Set<String> = FRICTION_TAGS.map { it.lowercase() }.toSet()

    private val json = Json { ignoreUnknownKeys = true }

    fun normalizeRating(rating: Int?): Int? = rating?.takeIf { it in 1..5 }

    fun isPositive(tag: String): Boolean = tag.trim().lowercase() in positiveLower

    fun isFriction(tag: String): Boolean = tag.trim().lowercase() in frictionLower

    /**
     * Filters and deduplicates [tags] strictly against the canonical [ALL_TAGS] catalog,
     * preserving canonical casing and order.
     */
    fun sanitizeTags(tags: Collection<String>): List<String> {
        if (tags.isEmpty()) return emptyList()
        val seen = LinkedHashSet<String>()
        val result = ArrayList<String>()
        for (raw in tags) {
            val canonical = canonicalByLower[raw.trim().lowercase()] ?: continue
            if (seen.add(canonical.lowercase())) {
                result.add(canonical)
            }
        }
        return result
    }

    fun encodeTags(tags: Collection<String>): String? {
        val cleaned = sanitizeTags(tags)
        return if (cleaned.isEmpty()) null else json.encodeToString(cleaned)
    }

    fun decodeTags(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            sanitizeTags(json.decodeFromString<List<String>>(raw))
        }.getOrDefault(emptyList())
    }
}

fun BookEntity.ratingTagList(): List<String> = BookRatingTags.decodeTags(ratingTagsJson)
