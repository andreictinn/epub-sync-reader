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

interface SyncStateStore {
    val state: StateFlow<SyncConfigState>
    fun recordSyncOutcome(summary: String, syncedAtEpochMs: Long? = null)
    fun getTombstoneBookHashes(): Set<String>
    fun addTombstoneBookHashes(hashes: Collection<String>)
    fun clearTombstoneBookHashes()
}

class SyncPrefsStore(context: Context) : SyncStateStore {
    private val prefs = context.getSharedPreferences("epub_sync_prefs", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadFromDisk())
    override val state: StateFlow<SyncConfigState> = _state.asStateFlow()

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

    override fun recordSyncOutcome(summary: String, syncedAtEpochMs: Long?) {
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

    override fun getTombstoneBookHashes(): Set<String> =
        prefs.getStringSet("deleted_book_hashes", emptySet())?.toSet().orEmpty()

    override fun addTombstoneBookHashes(hashes: Collection<String>) {
        if (hashes.isEmpty()) return
        val updated = getTombstoneBookHashes().toMutableSet().apply { addAll(hashes) }
        prefs.edit().putStringSet("deleted_book_hashes", updated).apply()
    }

    override fun clearTombstoneBookHashes() {
        prefs.edit().remove("deleted_book_hashes").apply()
    }
}
