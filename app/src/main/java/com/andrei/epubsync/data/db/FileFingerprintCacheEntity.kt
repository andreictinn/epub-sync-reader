package com.andrei.epubsync.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Caches SAF document URI metadata -> SHA-256 bookHash so rescanning a microSD library
 * on 4 GB RAM devices (e.g. Fire Max 11) skips re-hashing unchanged EPUB files.
 */
@Entity(tableName = "file_fingerprint_cache")
data class FileFingerprintCacheEntity(
    @PrimaryKey
    val uriString: String,
    val fileSizeBytes: Long,
    val lastModifiedEpochMs: Long,
    val bookHash: String
)
