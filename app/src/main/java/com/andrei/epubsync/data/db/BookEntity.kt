package com.andrei.epubsync.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "books",
    indices = [
        Index(value = ["title"]),
        Index(value = ["author"]),
        Index(value = ["finishedAtEpochMs"]),
        Index(value = ["finishedYear"])
    ]
)
data class BookEntity(
    @PrimaryKey
    val bookHash: String,
    val title: String,
    val author: String? = null,
    val localUri: String? = null,
    val coverCachePath: String? = null,
    val fileSizeBytes: Long? = null,
    val estimatedTotalWords: Int? = null,
    val isFinished: Boolean = false,
    val startedAtEpochMs: Long? = null,
    val finishedAtEpochMs: Long? = null,
    val finishedYear: Int? = null,
    val genresJson: String? = null,
    val suggestedGenresJson: String? = null,
    val rating: Int? = null,
    val ratedAtEpochMs: Long? = null,
    val ratingTagsJson: String? = null,
    val isDnf: Boolean = false,
    val dnfAtEpochMs: Long? = null,
    val addedAtEpochMs: Long,
    val updatedAtEpochMs: Long = addedAtEpochMs,
    val needsSync: Boolean = true
)
