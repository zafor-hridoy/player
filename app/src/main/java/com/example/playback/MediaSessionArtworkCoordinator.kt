package com.example.playback

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Coordinates asynchronous artwork loading for MediaSession keyed strictly by `mediaId`.
 * Cancels any in-flight preparation on every `onMediaItemTransition`, and discards stale
 * results if `currentMediaIdProvider()` no longer equals `mediaId`.
 */
class MediaSessionArtworkCoordinator(
    private val scope: CoroutineScope
) {
    private var activeJob: Job? = null
    private var activeMediaId: String? = null

    fun onTransition() {
        activeJob?.cancel()
        activeJob = null
        activeMediaId = null
    }

    fun prepareArtwork(
        mediaId: String,
        currentMediaIdProvider: () -> String?,
        loader: suspend () -> String?,
        onApply: (mediaId: String, uri: String) -> Unit
    ) {
        onTransition()
        if (mediaId.isBlank()) return
        activeMediaId = mediaId
        activeJob = scope.launch {
            val resolvedUri = runCatching { loader() }.getOrNull()
            if (!isActive || resolvedUri.isNullOrBlank()) return@launch
            if (activeMediaId == mediaId && currentMediaIdProvider() == mediaId) {
                onApply(mediaId, resolvedUri)
            }
        }
    }
}
