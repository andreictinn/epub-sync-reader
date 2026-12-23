package com.andrei.epubsync.sync

import com.andrei.epubsync.data.model.SyncBundlePayload
import com.andrei.epubsync.diagnostics.DiagnosticsLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

class GitHubGistSyncAdapter(
    private val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
    }
) : SyncAdapter {

    companion object {
        const val GIST_FILENAME = "epub_sync_bundle.json"
        private const val TAG = "GitHubGistSync"
        private const val CONNECT_TIMEOUT_MS = 10_000
        private const val READ_TIMEOUT_MS = 20_000
    }

    @Volatile
    private var cachedEtag: String? = null

    @Volatile
    private var cachedBundle: SyncBundlePayload? = null

    @Volatile
    private var cachedGistId: String? = null

    override suspend fun fetchRemoteBundle(
        gistId: String,
        token: String
    ): Result<SyncBundlePayload?> = withContext(Dispatchers.IO) {
        val cleanId = gistId.trim()
        val cleanToken = token.trim()
        if (cleanId.isBlank() || cleanToken.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Gist ID or token is blank"))
        }

        val canUseEtag = cachedGistId == cleanId && !cachedEtag.isNullOrBlank() && cachedBundle != null

        var conn: HttpURLConnection? = null
        return@withContext try {
            conn = (URL("https://api.github.com/gists/$cleanId").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("Authorization", "Bearer $cleanToken")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("User-Agent", "epub-sync-reader-android")
                if (canUseEtag) {
                    setRequestProperty("If-None-Match", cachedEtag)
                }
            }

            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED && canUseEtag) {
                DiagnosticsLogger.log("DEBUG", TAG, "Gist unchanged (HTTP 304); reused cached bundle")
                return@withContext Result.success(cachedBundle)
            }
            if (code !in 200..299) {
                val errText = runCatching {
                    conn.errorStream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } }
                }.getOrNull()?.take(180) ?: ""
                return@withContext Result.failure(
                    IllegalStateException("GitHub Gist GET failed (HTTP $code) $errText".trim())
                )
            }

            val responseEtag = conn.getHeaderField("ETag")?.takeIf { it.isNotBlank() }
            val rawResponse = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val root = json.parseToJsonElement(rawResponse).jsonObject
            val filesObj = root["files"]?.jsonObject
            val fileObj = filesObj?.get(GIST_FILENAME)?.jsonObject
            val isTruncated = fileObj?.get("truncated")?.jsonPrimitive?.booleanOrNull == true
            val rawUrl = fileObj?.get("raw_url")?.jsonPrimitive?.content
            val content = if (isTruncated && !rawUrl.isNullOrBlank()) {
                DiagnosticsLogger.log("INFO", TAG, "Gist payload truncated (>1 MB); fetching full raw_url")
                fetchRawUrl(rawUrl, cleanToken)
            } else {
                fileObj?.get("content")?.jsonPrimitive?.content
            }

            if (content.isNullOrBlank()) {
                cachedEtag = null
                cachedBundle = null
                cachedGistId = null
                DiagnosticsLogger.log("INFO", TAG, "Remote Gist has no $GIST_FILENAME yet; will initialize on push")
                Result.success(null)
            } else {
                val bundle = json.decodeFromString<SyncBundlePayload>(content)
                cachedGistId = cleanId
                cachedEtag = responseEtag
                cachedBundle = bundle
                DiagnosticsLogger.log(
                    "INFO",
                    TAG,
                    "Pulled Gist bundle: ${bundle.books.size} books, ${bundle.positions.size} positions, ${bundle.sessions.size} sessions"
                )
                Result.success(bundle)
            }
        } catch (e: Exception) {
            DiagnosticsLogger.log("ERROR", TAG, "Fetch failed: ${e.message}")
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun fetchRawUrl(rawUrl: String, token: String): String {
        var rawConn: HttpURLConnection? = null
        return try {
            rawConn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("User-Agent", "epub-sync-reader-android")
            }
            val code = rawConn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("GitHub Gist raw_url GET failed (HTTP $code)")
            }
            BufferedReader(InputStreamReader(rawConn.inputStream)).use { it.readText() }
        } finally {
            rawConn?.disconnect()
        }
    }

    override suspend fun pushRemoteBundle(
        gistId: String,
        token: String,
        bundle: SyncBundlePayload
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val cleanId = gistId.trim()
        val cleanToken = token.trim()
        if (cleanId.isBlank() || cleanToken.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Gist ID or token is blank"))
        }

        var conn: HttpURLConnection? = null
        return@withContext try {
            val encodedBundle = json.encodeToString(bundle)
            val patchBody = buildJsonObject {
                put("description", "Vellum — Cross-Device State & Reading Analytics")
                putJsonObject("files") {
                    putJsonObject(GIST_FILENAME) {
                        put("content", encodedBundle)
                    }
                }
            }.toString()

            conn = (URL("https://api.github.com/gists/$cleanId").openConnection() as HttpURLConnection).apply {
                // HttpURLConnection in older JVMs blocks "PATCH" directly unless X-HTTP-Method-Override or POST/PATCH;
                // Android's OkHttp-backed HttpURLConnection natively supports "PATCH".
                requestMethod = "PATCH"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                doOutput = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("Authorization", "Bearer $cleanToken")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("User-Agent", "epub-sync-reader-android")
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(patchBody)
                writer.flush()
            }

            val code = conn.responseCode
            if (code in 200..299) {
                val responseEtag = conn.getHeaderField("ETag")?.takeIf { it.isNotBlank() }
                cachedGistId = cleanId
                cachedEtag = responseEtag
                cachedBundle = bundle
                DiagnosticsLogger.log(
                    "INFO",
                    TAG,
                    "Pushed Gist bundle (${encodedBundle.length} chars): ${bundle.positions.size} pos, ${bundle.sessions.size} sessions"
                )
                Result.success(Unit)
            } else {
                val errText = runCatching {
                    conn.errorStream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } }
                }.getOrNull()?.take(180) ?: ""
                Result.failure(IllegalStateException("GitHub Gist PATCH failed (HTTP $code) $errText".trim()))
            }
        } catch (e: Exception) {
            DiagnosticsLogger.log("ERROR", TAG, "Push failed: ${e.message}")
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }
}
