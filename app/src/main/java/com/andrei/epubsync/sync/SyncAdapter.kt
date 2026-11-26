package com.andrei.epubsync.sync

import com.andrei.epubsync.data.model.SyncBundlePayload

interface SyncAdapter {
    suspend fun fetchRemoteBundle(gistId: String, token: String): Result<SyncBundlePayload?>
    suspend fun pushRemoteBundle(gistId: String, token: String, bundle: SyncBundlePayload): Result<Unit>
}
