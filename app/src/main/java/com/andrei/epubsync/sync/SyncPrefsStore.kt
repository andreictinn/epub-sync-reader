package com.andrei.epubsync.sync

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SyncConfigState(
    val gistId: String = "",
    val githubToken: String = "",
    val lastSyncEpochMs: Long? = null,
    val lastSyncSummary: String = "Not configured"
) {
    val isConfigured: Boolean
        get() = gistId.isNotBlank() && githubToken.isNotBlank()
}

class SyncPrefsStore(context: Context) {
    private val prefs = context.getSharedPreferences("epub_sync_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadFromDisk())
    val state: StateFlow<SyncConfigState> = _state.asStateFlow()

    private fun loadFromDisk(): SyncConfigState {
        val gistId = prefs.getString("gist_id", "") ?: ""
        val token = prefs.getString("github_token", "") ?: ""
        val lastMs = if (prefs.contains("last_sync_ms")) prefs.getLong("last_sync_ms", 0L) else null
        val summary = prefs.getString(
            "last_sync_summary",
            if (gistId.isNotBlank() && token.isNotBlank()) "Ready to sync" else "Not configured"
        ) ?: "Not configured"

        return SyncConfigState(
            gistId = gistId,
            githubToken = token,
            lastSyncEpochMs = lastMs,
            lastSyncSummary = summary
        )
    }

    fun reloadFromDisk() {
        _state.value = loadFromDisk()
    }

    fun updateCredentials(gistId: String, githubToken: String) {
        val cleanId = gistId.trim()
        val cleanToken = githubToken.trim()
        prefs.edit()
            .putString("gist_id", cleanId)
            .putString("github_token", cleanToken)
            .apply()
        _state.value = _state.value.copy(
            gistId = cleanId,
            githubToken = cleanToken,
            lastSyncSummary = if (cleanId.isNotBlank() && cleanToken.isNotBlank()) {
                "Credentials saved"
            } else {
                "Not configured"
            }
        )
    }

    fun recordSyncOutcome(summary: String, syncedAtEpochMs: Long? = null) {
        val editor = prefs.edit().putString("last_sync_summary", summary)
        if (syncedAtEpochMs != null) {
            editor.putLong("last_sync_ms", syncedAtEpochMs)
        }
        editor.apply()
        _state.value = _state.value.copy(
            lastSyncEpochMs = syncedAtEpochMs ?: _state.value.lastSyncEpochMs,
            lastSyncSummary = summary
        )
    }

    fun getTombstoneBookHashes(): Set<String> =
        prefs.getStringSet("deleted_book_hashes", emptySet())?.toSet().orEmpty()

    fun addTombstoneBookHashes(hashes: Collection<String>) {
        if (hashes.isEmpty()) return
        val updated = getTombstoneBookHashes().toMutableSet().apply { addAll(hashes) }
        prefs.edit().putStringSet("deleted_book_hashes", updated).apply()
    }
}
