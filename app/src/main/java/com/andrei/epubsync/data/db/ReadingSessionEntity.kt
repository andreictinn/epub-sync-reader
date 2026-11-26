package com.andrei.epubsync.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "reading_sessions",
    indices = [
        Index(value = ["bookHash"]),
        Index(value = ["startedAtEpochMs"])
    ]
)
data class ReadingSessionEntity(
    @PrimaryKey
    val sessionId: String = UUID.randomUUID().toString(),
    val bookHash: String,
    val deviceId: String,
    val deviceLabel: String,
    val startedAtEpochMs: Long,
    val endedAtEpochMs: Long,
    val activeDurationMs: Long,
    val startProgression: Double,
    val endProgression: Double,
    val fontFamily: String? = null,
    val estimatedWordsRead: Int? = null,
    val needsSync: Boolean = true
)
