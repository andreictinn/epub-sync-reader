package com.andrei.epubsync.data.scanner

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.services.coverFitting
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.toAbsoluteUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser
import java.io.File
import java.io.FileOutputStream

object EpubCoverCache {
    const val NO_COVER_SENTINEL = "NONE"
    private const val TAG = "EpubCoverCache"

    fun hasValidCachedEntry(coverCachePath: String?): Boolean {
        if (coverCachePath.isNullOrBlank()) return false
        if (coverCachePath == NO_COVER_SENTINEL) return true
        return File(coverCachePath).exists()
    }

    @OptIn(ExperimentalReadiumApi::class)
    suspend fun extractAndCacheCover(
        context: Context,
        bookHash: String,
        epubUri: Uri
    ): String {
        val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
        val targetFile = File(coversDir, "$bookHash.jpg")
        if (targetFile.exists() && targetFile.length() > 0L) {
            return targetFile.absolutePath
        }

        val url = epubUri.toAbsoluteUrl() ?: return NO_COVER_SENTINEL
        val httpClient = DefaultHttpClient()
        val assetRetriever = AssetRetriever(context.contentResolver, httpClient)

        val asset = assetRetriever.retrieve(url).getOrElse {
            return NO_COVER_SENTINEL
        }

        val parser = DefaultPublicationParser(
            context = context,
            httpClient = httpClient,
            assetRetriever = assetRetriever,
            pdfFactory = null
        )
        val opener = PublicationOpener(publicationParser = parser)
        val publication = opener.open(asset, allowUserInteraction = false).getOrElse {
            runCatching { asset.close() }
            return NO_COVER_SENTINEL
        }

        return try {
            val bitmap = publication.coverFitting(Size(260, 390))
            if (bitmap != null) {
                FileOutputStream(targetFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
                }
                targetFile.absolutePath
            } else {
                NO_COVER_SENTINEL
            }
        } catch (e: Exception) {
            DiagnosticsLogger.log("WARN", TAG, "Cover extraction skipped for ${bookHash.take(8)}: ${e.message}")
            NO_COVER_SENTINEL
        } finally {
            runCatching { publication.close() }
        }
    }
}
