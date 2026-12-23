package com.andrei.epubsync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.andrei.epubsync.sync.SecretCipher
import com.andrei.epubsync.sync.SyncPrefsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SyncPrefsStoreUnitTest {

    private lateinit var context: Context

    private val fakeCipher = object : SecretCipher {
        override fun encrypt(plaintext: String): String = "enc:${plaintext.reversed()}"
        override fun decrypt(encoded: String): String? =
            if (encoded.startsWith("enc:")) encoded.removePrefix("enc:").reversed() else null
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(SyncPrefsStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun updateCredentials_persistsEncryptedTokenAndNeverPlaintext() {
        val store = SyncPrefsStore(context, cipher = fakeCipher)
        store.updateCredentials("gist-123", "ghp_secretTokenValue")

        val rawPrefs = context.getSharedPreferences(SyncPrefsStore.PREFS_NAME, Context.MODE_PRIVATE)
        assertNull(rawPrefs.getString(SyncPrefsStore.KEY_TOKEN_LEGACY_PLAINTEXT, null))
        assertEquals("enc:${"ghp_secretTokenValue".reversed()}", rawPrefs.getString(SyncPrefsStore.KEY_TOKEN_ENCRYPTED, null))

        val reloaded = SyncPrefsStore(context, cipher = fakeCipher)
        assertTrue(reloaded.state.value.isConfigured)
        assertEquals("gist-123", reloaded.state.value.gistId)
        assertEquals("ghp_secretTokenValue", reloaded.state.value.githubToken)
    }

    @Test
    fun loadFromDisk_migratesLegacyPlaintextTokenSilently() {
        val rawPrefs = context.getSharedPreferences(SyncPrefsStore.PREFS_NAME, Context.MODE_PRIVATE)
        rawPrefs.edit()
            .putString(SyncPrefsStore.KEY_GIST_ID, "gist-legacy")
            .putString(SyncPrefsStore.KEY_TOKEN_LEGACY_PLAINTEXT, "ghp_legacyPlaintext")
            .commit()

        val store = SyncPrefsStore(context, cipher = fakeCipher)
        assertTrue(store.state.value.isConfigured)
        assertEquals("ghp_legacyPlaintext", store.state.value.githubToken)

        assertNull(rawPrefs.getString(SyncPrefsStore.KEY_TOKEN_LEGACY_PLAINTEXT, null))
        assertEquals("enc:${"ghp_legacyPlaintext".reversed()}", rawPrefs.getString(SyncPrefsStore.KEY_TOKEN_ENCRYPTED, null))
    }

    @Test
    fun loadFromDisk_corruptedCiphertextFailsSafelyToUnconfigured() {
        val rawPrefs = context.getSharedPreferences(SyncPrefsStore.PREFS_NAME, Context.MODE_PRIVATE)
        rawPrefs.edit()
            .putString(SyncPrefsStore.KEY_GIST_ID, "gist-corrupt")
            .putString(SyncPrefsStore.KEY_TOKEN_ENCRYPTED, "not-valid-ciphertext")
            .commit()

        val store = SyncPrefsStore(context, cipher = fakeCipher)
        assertFalse(store.state.value.isConfigured)
        assertEquals("", store.state.value.githubToken)
    }

    @Test
    fun clearingCredentials_removesEncryptedToken() {
        val store = SyncPrefsStore(context, cipher = fakeCipher)
        store.updateCredentials("gist-123", "ghp_secret")
        store.updateCredentials("", "")

        val rawPrefs = context.getSharedPreferences(SyncPrefsStore.PREFS_NAME, Context.MODE_PRIVATE)
        assertNull(rawPrefs.getString(SyncPrefsStore.KEY_TOKEN_ENCRYPTED, null))
        assertNull(rawPrefs.getString(SyncPrefsStore.KEY_TOKEN_LEGACY_PLAINTEXT, null))
        assertFalse(store.state.value.isConfigured)
    }

    @Test
    fun clearTombstoneBookHashes_marksPendingRemoteResetUntilAcknowledged() {
        val store = SyncPrefsStore(context, cipher = fakeCipher)
        store.addTombstoneBookHashes(listOf("hash-a", "hash-b"))
        assertEquals(setOf("hash-a", "hash-b"), store.getTombstoneBookHashes())
        assertFalse(store.isPendingRemoteTombstoneReset())

        store.clearTombstoneBookHashes()
        assertTrue(store.getTombstoneBookHashes().isEmpty())
        assertTrue(store.isPendingRemoteTombstoneReset())

        val reloaded = SyncPrefsStore(context, cipher = fakeCipher)
        assertTrue(reloaded.isPendingRemoteTombstoneReset())

        reloaded.clearRemoteTombstoneResetPending()
        assertFalse(reloaded.isPendingRemoteTombstoneReset())
    }
}
