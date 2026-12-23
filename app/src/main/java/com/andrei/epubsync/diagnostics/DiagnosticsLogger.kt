package com.andrei.epubsync.diagnostics

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.Instant
import java.util.ArrayDeque
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

data class LogEntry(
    val id: Long,
    val timestampIso: String,
    val level: String,
    val tag: String,
    val message: String
)

object DiagnosticsLogger {
    private const val MAX_ENTRIES = 300
    private const val MAX_FILE_BYTES = 256 * 1024L
    private const val LOG_FILE_NAME = "diagnostics.log"

    private val nextId = AtomicLong(1L)

    private val buffer = ArrayDeque<LogEntry>(MAX_ENTRIES)
    private val _entries = MutableStateFlow<List<LogEntry>>(emptyList())
    val entries: StateFlow<List<LogEntry>> = _entries.asStateFlow()

    @Volatile
    private var logFile: File? = null
    private val fileExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "diagnostics-log-writer").apply { isDaemon = true }
    }

    fun init(context: Context) {
        val file = File(context.applicationContext.filesDir, LOG_FILE_NAME)
        logFile = file
        fileExecutor.execute {
            runCatching {
                if (!file.exists()) return@runCatching
                val lines = file.readLines().takeLast(MAX_ENTRIES)
                val parsed = lines.mapNotNull(::parseLine)
                if (parsed.isNotEmpty()) {
                    synchronized(this@DiagnosticsLogger) {
                        val existing = buffer.toList()
                        buffer.clear()
                        (parsed + existing).takeLast(MAX_ENTRIES).forEach { buffer.addLast(it) }
                        _entries.value = buffer.toList()
                    }
                }
            }
        }
    }

    @Synchronized
    fun log(level: String, tag: String, message: String) {
        val entry = LogEntry(
            id = nextId.getAndIncrement(),
            timestampIso = Instant.now().toString(),
            level = level,
            tag = tag,
            message = message
        )
        if (buffer.size >= MAX_ENTRIES) {
            buffer.removeFirst()
        }
        buffer.addLast(entry)
        _entries.value = buffer.toList()

        mirrorToLogcat(entry)
        appendToFileAsync(entry)
    }

    @Synchronized
    fun exportText(): String =
        buffer.joinToString("\n") { formatLine(it) }

    fun installCrashHandler() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching {
                val trace = android.util.Log.getStackTraceString(throwable).take(3000)
                val entry = LogEntry(
                    id = nextId.getAndIncrement(),
                    timestampIso = Instant.now().toString(),
                    level = "FATAL",
                    tag = "Uncaught/${thread.name}",
                    message = "${throwable.javaClass.name}: ${throwable.message}\n$trace"
                )
                mirrorToLogcat(entry)
                logFile?.appendText(formatLine(entry) + "\n")
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    private fun formatLine(entry: LogEntry): String =
        "${entry.timestampIso} [${entry.level}] ${entry.tag}: ${entry.message}"

    private fun parseLine(line: String): LogEntry? {
        val levelStart = line.indexOf(" [")
        val levelEnd = line.indexOf("] ", startIndex = levelStart.coerceAtLeast(0))
        if (levelStart <= 0 || levelEnd <= levelStart + 2) return null
        val colonIdx = line.indexOf(": ", startIndex = levelEnd + 2)
        if (colonIdx <= levelEnd + 2) return null
        return LogEntry(
            id = nextId.getAndIncrement(),
            timestampIso = line.substring(0, levelStart),
            level = line.substring(levelStart + 2, levelEnd),
            tag = line.substring(levelEnd + 2, colonIdx),
            message = line.substring(colonIdx + 2)
        )
    }

    private fun mirrorToLogcat(entry: LogEntry) {
        val androidTag = "EpubSync/${entry.tag}".take(23)
        runCatching {
            when (entry.level.uppercase()) {
                "ERROR" -> Log.e(androidTag, entry.message)
                "WARN", "WARNING" -> Log.w(androidTag, entry.message)
                "DEBUG" -> Log.d(androidTag, entry.message)
                else -> Log.i(androidTag, entry.message)
            }
        }
    }

    private fun appendToFileAsync(entry: LogEntry) {
        val target = logFile ?: return
        val formatted = formatLine(entry)
        fileExecutor.execute {
            runCatching {
                if (target.exists() && target.length() > MAX_FILE_BYTES) {
                    val kept = target.readLines().takeLast(MAX_ENTRIES)
                    target.writeText(kept.joinToString("\n", postfix = "\n"))
                }
                target.appendText(formatted + "\n")
            }
        }
    }
}
