package com.andrei.epubsync.data.scanner

import android.content.ContentResolver
import android.net.Uri
import java.io.InputStream
import java.security.MessageDigest

object EpubHasher {
    private const val BUFFER_SIZE = 64 * 1024

    fun sha256Uri(contentResolver: ContentResolver, uri: Uri): String {
        val stream = contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to open stream for URI: $uri")
        return stream.use { sha256Stream(it) }
    }

    fun sha256Stream(inputStream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(BUFFER_SIZE)
        var read = inputStream.read(buffer)
        while (read > 0) {
            digest.update(buffer, 0, read)
            read = inputStream.read(buffer)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256Bytes(bytes: ByteArray): String =
        sha256Stream(bytes.inputStream())
}
