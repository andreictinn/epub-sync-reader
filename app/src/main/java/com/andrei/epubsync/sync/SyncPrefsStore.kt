package com.andrei.epubsync.sync

import android.content.Context
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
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
    fun removeTombstoneBookHashes(hashes: Collection<String>) {}
    fun getPendingRemoteTombstoneRemovals(): Set<String> = emptySet()
    fun clearPendingRemoteTombstoneRemovals() {}
    fun clearTombstoneBookHashes()
    fun isPendingRemoteTombstoneReset(): Boolean = false
    fun clearRemoteTombstoneResetPending() {}
}

class SyncPrefsStore(
    context: Context,
    private val cipher: SecretCipher = AndroidKeystoreCipher()
) : SyncStateStore {
    companion object {
        private const val TAG = "SyncPrefsStore"
        internal const val PREFS_NAME = "epub_sync_prefs"
        internal const val KEY_GIST_ID = "gist_id"
        internal const val KEY_TOKEN_ENCRYPTED = "github_token_enc"
        internal const val KEY_TOKEN_LEGACY_PLAINTEXT = "github_token"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(loadFromDisk())
    override val state: StateFlow<SyncConfigState> = _state.asStateFlow()

    private fun loadTokenFromDisk(): String {
        val encrypted = prefs.getString(KEY_TOKEN_ENCRYPTED, null)
        if (!encrypted.isNullOrBlank()) {
            val decrypted = cipher.decrypt(encrypted)
            if (decrypted != null) {
                if (prefs.contains(KEY_TOKEN_LEGACY_PLAINTEXT)) {
                    prefs.edit().remove(KEY_TOKEN_LEGACY_PLAINTEXT).apply()
                }
                return decrypted
            }
            DiagnosticsLogger.log("WARN", TAG, "Stored encrypted sync token could not be decrypted; re-provisioning required")
            return ""
        }

        // One-time silent migration from legacy plaintext storage
        val legacyPlain = prefs.getString(KEY_TOKEN_LEGACY_PLAINTEXT, null)?.trim().orEmpty()
        if (legacyPlain.isNotBlank()) {
            val migrated = cipher.encrypt(legacyPlain)
            if (!migrated.isNullOrBlank()) {
                prefs.edit()
                    .putString(KEY_TOKEN_ENCRYPTED, migrated)
                    .remove(KEY_TOKEN_LEGACY_PLAINTEXT)
                    .apply()
                DiagnosticsLogger.log("INFO", TAG, "Migrated legacy plaintext sync token to Keystore-encrypted storage")
            }
            return legacyPlain
        }

        return ""
    }

    private fun loadFromDisk(): SyncConfigState {
        val gistId = prefs.getString(KEY_GIST_ID, "") ?: ""
        val token = loadTokenFromDisk()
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
        val editor = prefs.edit().putString(KEY_GIST_ID, cleanId)
        if (cleanToken.isBlank()) {
            editor.remove(KEY_TOKEN_ENCRYPTED).remove(KEY_TOKEN_LEGACY_PLAINTEXT)
        } else {
            val encrypted = cipher.encrypt(cleanToken)
            if (!encrypted.isNullOrBlank()) {
                editor.putString(KEY_TOKEN_ENCRYPTED, encrypted)
                    .remove(KEY_TOKEN_LEGACY_PLAINTEXT)
            } else {
                DiagnosticsLogger.log("ERROR", TAG, "Keystore encryption unavailable; sync token was not persisted in plaintext")
                editor.remove(KEY_TOKEN_ENCRYPTED).remove(KEY_TOKEN_LEGACY_PLAINTEXT)
            }
        }
        editor.apply()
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
        val pendingRemovals = getPendingRemoteTombstoneRemovals().toMutableSet().apply { removeAll(hashes.toSet()) }
        prefs.edit()
            .putStringSet("deleted_book_hashes", updated)
            .putStringSet("pending_tombstone_removals", pendingRemovals)
            .apply()
    }

    override fun removeTombstoneBookHashes(hashes: Collection<String>) {
        if (hashes.isEmpty()) return
        val toRemove = hashes.toSet()
        val updated = getTombstoneBookHashes().toMutableSet().apply { removeAll(toRemove) }
        val pendingRemovals = getPendingRemoteTombstoneRemovals().toMutableSet().apply { addAll(toRemove) }
        prefs.edit()
            .putStringSet("deleted_book_hashes", updated)
            .putStringSet("pending_tombstone_removals", pendingRemovals)
            .apply()
    }

    override fun getPendingRemoteTombstoneRemovals(): Set<String> =
        prefs.getStringSet("pending_tombstone_removals", emptySet())?.toSet().orEmpty()

    override fun clearPendingRemoteTombstoneRemovals() {
        prefs.edit().remove("pending_tombstone_removals").apply()
    }

    override fun clearTombstoneBookHashes() {
        prefs.edit()
            .remove("deleted_book_hashes")
            .remove("pending_tombstone_removals")
            .putBoolean("pending_tombstone_reset", true)
            .apply()
    }

    override fun isPendingRemoteTombstoneReset(): Boolean =
        prefs.getBoolean("pending_tombstone_reset", false)

    override fun clearRemoteTombstoneResetPending() {
        prefs.edit().remove("pending_tombstone_reset").apply()
    }
}
