package com.andrei.epubsync.data.model

import kotlinx.serialization.Serializable

@Serializable
data class BookSyncPayload(
    val bookHash: String,
    val title: String,
    val author: String? = null,
    val fileSizeBytes: Long? = null,
    val estimatedTotalWords: Int? = null,
    val isFinished: Boolean = false,
    val startedAtEpochMs: Long? = null,
    val finishedAtEpochMs: Long? = null,
    val finishedYear: Int? = null,
    val genres: List<String> = emptyList(),
    val rating: Int? = null,
    val ratedAtEpochMs: Long? = null,
    val ratingTags: List<String> = emptyList(),
    val isDnf: Boolean = false,
    val dnfAtEpochMs: Long? = null,
    val addedAtEpochMs: Long,
    val updatedAtEpochMs: Long
)

@Serializable
data class ReadingPositionPayload(
    val bookHash: String,
    val locatorJson: String,
    val progression: Double,
    val quoteSnippet: String? = null,
    val updatedAtEpochMs: Long,
    val sourceDeviceId: String,
    val sourceDeviceLabel: String
)

@Serializable
data class ReadingSessionPayload(
    val sessionId: String,
    val bookHash: String,
    val deviceId: String,
    val deviceLabel: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val activeDurationMs: Long,
    val startProgression: Double,
    val endProgression: Double,
    val fontFamily: String? = null,
    val estimatedWordsRead: Int? = null
)

@Serializable
data class AnnotationSyncPayload(
    val annotationId: String,
    val bookHash: String,
    val kind: String,
    val locatorJson: String,
    val progression: Double,
    val chapterTitle: String? = null,
    val selectedText: String? = null,
    val note: String? = null,
    val colorHex: String = "#FFE082",
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val sourceDeviceLabel: String,
    val isDeleted: Boolean = false
)

@Serializable
data class SyncBundlePayload(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAtEpochMs: Long,
    val exportedByDeviceId: String,
    val exportedByDeviceLabel: String,
    val books: List<BookSyncPayload> = emptyList(),
    val positions: List<ReadingPositionPayload> = emptyList(),
    val sessions: List<ReadingSessionPayload> = emptyList(),
    val annotations: List<AnnotationSyncPayload> = emptyList(),
    val deletedBookHashes: List<String> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 5
    }
}

@Serializable
data class SyncSetupClipboardPayload(
    val gistId: String,
    val token: String
)

sealed interface SyncResult {
    data class Success(
        val pulledPositions: Int,
        val pulledBooks: Int,
        val pulledSessions: Int,
        val pushedBundle: Boolean,
        val syncedAtEpochMs: Long
    ) : SyncResult

    data object NotConfigured : SyncResult

    data class Error(val message: String) : SyncResult
}
