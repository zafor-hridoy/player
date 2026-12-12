package com.example.data.media

import android.content.Context
import coil.Coil
import coil.memory.MemoryCache
import com.example.data.model.contentUriVariants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Central cache cleaner for permanently deleted or orphaned tracks.
 * Clears all custom artwork, waveform/envelope, FFT spectrum/beat, bitrate,
 * and Coil memory/disk caches across all URI variants.
 */
object TrackCacheCleaner {

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun purgeTracks(
        context: Context,
        trackUris: Collection<String>,
        extraAlbumArtUris: Collection<String> = emptyList(),
        songIdsByUri: Map<String, Long> = emptyMap()
    ) {
        if (trackUris.isEmpty()) return
        val appContext = context.applicationContext ?: context
        withContext(Dispatchers.IO) {
            val coilKeysToEvict = LinkedHashSet<String>()
            extraAlbumArtUris.forEach { art ->
                if (art.isNotBlank()) coilKeysToEvict.add(art)
            }

            for (rawUri in trackUris) {
                if (rawUri.isBlank()) continue
                val variants = contentUriVariants(rawUri)
                coilKeysToEvict.addAll(variants)
                variants.forEach { variant ->
                    coilKeysToEvict.addAll(AlbumArtCache.getCandidateCoverFileUris(appContext, variant))
                    coilKeysToEvict.addAll(NowPlayingArtworkProcessor.getCandidateArtworkFileUris(appContext, variant))
                }

                val explicitSongId = songIdsByUri[rawUri]?.takeIf { it > 0L }?.toString()
                    ?: variants.firstNotNullOfOrNull { songIdsByUri[it]?.takeIf { id -> id > 0L }?.toString() }

                AlbumArtCache.deleteForTrack(appContext, rawUri)
                NowPlayingArtworkProcessor.deleteForTrack(appContext, rawUri)
                WaveformAnalyzer.deleteForTrack(appContext, rawUri, songId = explicitSongId)
                TrackBitrateCache.deleteForTrack(rawUri)
            }

            runCatching {
                val loader = Coil.imageLoader(appContext)
                val memCache = loader.memoryCache
                val diskCache = loader.diskCache
                for (key in coilKeysToEvict) {
                    if (key.isBlank()) continue
                    runCatching { memCache?.remove(MemoryCache.Key(key)) }
                    runCatching { diskCache?.remove(key) }
                }
            }
        }
    }
}
