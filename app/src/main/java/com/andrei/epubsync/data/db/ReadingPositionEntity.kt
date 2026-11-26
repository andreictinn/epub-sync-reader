package com.andrei.epubsync.data.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "reading_positions")
data class ReadingPositionEntity(
    @PrimaryKey
    val bookHash: String,
    val locatorJson: String,
    val progression: Double,
    val quoteSnippet: String? = null,
    val updatedAtEpochMs: Long,
    val sourceDeviceId: String,
    val sourceDeviceLabel: String,
    val needsSync: Boolean = true,
    val lastSyncedAtEpochMs: Long? = null
)
