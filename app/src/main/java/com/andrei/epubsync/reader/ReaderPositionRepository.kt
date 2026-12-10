package com.andrei.epubsync.reader

import com.andrei.epubsync.data.db.LibraryDao
import com.andrei.epubsync.data.db.ReadingPositionEntity
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.shared.publication.Locator

class ReaderPositionRepository(
    private val libraryDao: LibraryDao,
    private val deviceId: String,
    @Volatile var deviceLabel: String
) {
    private val tag = "ReaderPositionRepo"

    suspend fun loadSavedLocator(bookHash: String): Locator? = withContext(Dispatchers.IO) {
        val row = libraryDao.getPosition(bookHash) ?: return@withContext null
        runCatching {
            Locator.fromJSON(JSONObject(row.locatorJson))
        }.getOrNull()
    }

    suspend fun savePosition(
        bookHash: String,
        locator: Locator,
        markDirtyForSync: Boolean = true
    ) = withContext(Dispatchers.IO) {
        val progression = (locator.locations.totalProgression ?: locator.locations.progression ?: 0.0)
            .coerceIn(0.0, 1.0)
        val snippet = locator.text.highlight?.take(120) ?: locator.text.before?.takeLast(80)
        val existing = libraryDao.getPosition(bookHash)
        val now = System.currentTimeMillis()

        val entity = ReadingPositionEntity(
            bookHash = bookHash,
            locatorJson = locator.toJSON().toString(),
            progression = progression,
            quoteSnippet = snippet,
            updatedAtEpochMs = now,
            sourceDeviceId = deviceId,
            sourceDeviceLabel = deviceLabel,
            needsSync = if (markDirtyForSync) true else (existing?.needsSync ?: false),
            lastSyncedAtEpochMs = existing?.lastSyncedAtEpochMs
        )
        libraryDao.upsertPosition(entity)
        if (progression > 0.005) {
            libraryDao.markBookStartedIfUnset(
                bookHash = bookHash,
                startedAtEpochMs = now,
                updatedAtEpochMs = now
            )
        }
        DiagnosticsLogger.log(
            "DEBUG",
            tag,
            "Saved ${bookHash.take(8)} at ${"%.1f".format(progression * 100)}% (${locator.href})"
        )
    }
}
