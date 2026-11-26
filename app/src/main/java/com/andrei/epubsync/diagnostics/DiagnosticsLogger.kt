package com.andrei.epubsync.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.util.ArrayDeque

data class LogEntry(
    val timestampIso: String,
    val level: String,
    val tag: String,
    val message: String
)

object DiagnosticsLogger {
    private const val MAX_ENTRIES = 300
    private val buffer = ArrayDeque<LogEntry>(MAX_ENTRIES)
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    @Synchronized
    fun log(level: String, tag: String, message: String) {
        if (buffer.size >= MAX_ENTRIES) {
            buffer.removeFirst()
        }
        buffer.addLast(
            LogEntry(
                timestampIso = Instant.now().toString(),
                level = level,
                tag = tag,
                message = message
            )
        )
        _entries.value = buffer.toList()
    }

    @Synchronized
    fun exportText(): String =
        buffer.joinToString("\n") { "${it.timestampIso} [${it.level}] ${it.tag}: ${it.message}" }
}
