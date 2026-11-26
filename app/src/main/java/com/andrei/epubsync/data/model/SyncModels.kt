package com.andrei.epubsync.data.model

import kotlinx.serialization.Serializable

@Serializable
data class BookSyncPayload(
    val bookHash: String,
    val title: String,
    val author: String? = null,
    val fileSizeBytes: Long? = null,
    val isFinished: Boolean = false,
    val startedAtEpochMs: Long? = null,
    val finishedAtEpochMs: Long? = null,
    val finishedYear: Int? = null,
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
    val endProgression: Double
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
    val deletedBookHashes: List<String> = emptyList()
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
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
