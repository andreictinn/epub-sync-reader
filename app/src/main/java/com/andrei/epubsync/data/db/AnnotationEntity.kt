package com.andrei.epubsync.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "reader_annotations",
    indices = [Index(value = ["bookHash"])]
)
data class AnnotationEntity(
    @PrimaryKey
    val annotationId: String = UUID.randomUUID().toString(),
    val bookHash: String,
    val kind: String, // "BOOKMARK" or "HIGHLIGHT"
    val locatorJson: String,
    val progression: Double,
    val chapterTitle: String? = null,
    val selectedText: String? = null,
    val note: String? = null,
    val colorHex: String = "#FFE082",
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long = createdAtEpochMs,
    val sourceDeviceLabel: String,
    val isDeleted: Boolean = false,
    val needsSync: Boolean = true
) {
    companion object {
        const val KIND_BOOKMARK = "BOOKMARK"
        const val KIND_HIGHLIGHT = "HIGHLIGHT"
    }
}
