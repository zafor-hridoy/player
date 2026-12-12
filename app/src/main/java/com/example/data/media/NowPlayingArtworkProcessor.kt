package com.example.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.FileProvider
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.example.ui.theme.DarkTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Immutable
data class NowPlayingColors(
    val dominant: Color,
    val vibrant: Color,
    val darkMuted: Color,
    val muted: Color,
    val hasCoverArt: Boolean,
    val hasVibrantSwatch: Boolean
)

@Immutable
data class NowPlayingArtworkBundle(
    val trackKey: String,
    val croppedBitmap: ImageBitmap?,
    val blurredBackground: ImageBitmap?,
    val dominant: Color,
    val vibrant: Color,
    val darkMuted: Color,
    val muted: Color,
    val hasCoverArt: Boolean,
    val hasVibrantSwatch: Boolean = false
) {
    fun toColors(): NowPlayingColors = NowPlayingColors(
        dominant = dominant,
        vibrant = vibrant,
        darkMuted = darkMuted,
        muted = muted,
        hasCoverArt = hasCoverArt,
        hasVibrantSwatch = hasVibrantSwatch
    )
}

/**
 * Background processor & persistent cache exclusively for Now Playing artwork:
 * - Uniform-border crop: from each edge, trims rows/columns where >=95% of pixels are within
 *   RGB Euclidean distance 18 of that edge's median color, then center-crops to 1:1 square.
 * - Extracts dominant, vibrant (fallback: dominant @ 70% saturation), and dark-muted colors.
 * - Pre-renders a static blurred background bitmap (radius 100 visual equivalent) ONCE per song.
 */
object NowPlayingArtworkProcessor {

    internal const val CACHE_VERSION = "v4"
    private const val ARTWORK_CACHE_ROOT = "artwork_cache"
    private const val CROPPED_CACHE_FOLDER = "np_cropped_$CACHE_VERSION"
    private const val BLURRED_CACHE_FOLDER = "np_blurred_$CACHE_VERSION"
    private const val NOTIF_CACHE_FOLDER = "covers_notif_$CACHE_VERSION"
    private const val GENERATED_CACHE_FOLDER = "covers_gen_$CACHE_VERSION"
    internal const val MAX_CROPPED_DIM = 1440
    internal const val NOTIFICATION_ART_DIM = 1024
    internal const val SMALL_SOURCE_THRESHOLD = 500
    private const val BLUR_WORK_DIM = 144
    // Radius 28 on a 144px image matches the visual spread of radius ~100 on 512px artwork
    private const val STACK_BLUR_RADIUS = 28
    private const val BORDER_COLOR_DIST_SQ = 40 * 40 // Euclidean distance <= 40 in 0..255 RGB space
    private const val BORDER_MATCH_PERCENT = 90
    private const val BORDER_EXTRA_TRIM_PX = 3

    private val memoryCache = object : LruCache<String, NowPlayingArtworkBundle>(16) {}
    private val colorCache = object : LruCache<String, NowPlayingColors>(128) {}
    private val rawBitmapCache = object : LruCache<String, Bitmap>(12) {}
    private val origMinDimCache = object : LruCache<String, Int>(64) {}

    @Volatile
    private var lastOpenedTrackKey: String? = null

    @Volatile
    private var lastOpenedColors: NowPlayingColors? = null

    @Volatile
    private var cachedGlowMask: ImageBitmap? = null

    @Volatile
    private var cachedPlayheadGlowMask: ImageBitmap? = null

    fun getCachedGlowBitmap(): ImageBitmap? = cachedGlowMask

    fun getCachedPlayheadGlowBitmap(): ImageBitmap? = cachedPlayheadGlowMask

    private val croppedUriMemoryCache = object : LruCache<String, String>(256) {}
    private val notifUriMemoryCache = object : LruCache<String, String>(256) {}

    fun getCached(trackKey: String): NowPlayingArtworkBundle? = memoryCache.get(normalizeKey(trackKey))

    fun getCachedColors(trackKey: String): NowPlayingColors? {
        if (trackKey.isBlank()) return null
        val norm = normalizeKey(trackKey)
        memoryCache.get(norm)?.let { return it.toColors() }
        colorCache.get(norm)?.let { return it }
        if (lastOpenedTrackKey == norm) return lastOpenedColors
        return null
    }

    fun rememberLastOpenedColors(trackKey: String, colors: NowPlayingColors) {
        if (trackKey.isBlank()) return
        val norm = normalizeKey(trackKey)
        colorCache.put(norm, colors)
        lastOpenedTrackKey = norm
        lastOpenedColors = colors
    }

    fun getCroppedCachedFileUriMemoryOnly(trackKey: String): String? {
        if (trackKey.isBlank()) return null
        return croppedUriMemoryCache.get(normalizeKey(trackKey))
    }

    fun getOrigMinDimMemoryOnly(trackKey: String): Int? {
        if (trackKey.isBlank()) return null
        return origMinDimCache.get(normalizeKey(trackKey))
    }

    fun getCroppedCachedFileUri(context: Context, trackKey: String): String? {
        if (trackKey.isBlank()) return null
        val norm = normalizeKey(trackKey)
        val file = losslessCacheFile(context, CROPPED_CACHE_FOLDER, norm)
        return if (file.exists() && file.length() > 0L) {
            Uri.fromFile(file).toString().also { croppedUriMemoryCache.put(norm, it) }
        } else {
            croppedUriMemoryCache.remove(norm)
            null
        }
    }

    fun getCachedCroppedFile(context: Context, trackKey: String): File? {
        if (trackKey.isBlank()) return null
        val file = losslessCacheFile(context, CROPPED_CACHE_FOLDER, normalizeKey(trackKey))
        return if (file.exists() && file.length() > 0L) file else null
    }

    fun getOrigMinDim(context: Context, trackKey: String): Int? {
        if (trackKey.isBlank()) return null
        val norm = normalizeKey(trackKey)
        origMinDimCache.get(norm)?.let { return it }
        val dimFile = dimSidecarFile(context, norm)
        val parsed = runCatching {
            if (dimFile.exists()) dimFile.readText().trim().toIntOrNull() else null
        }.getOrNull()
        if (parsed != null && parsed > 0) {
            origMinDimCache.put(norm, parsed)
        }
        return parsed
    }

    fun toFileProviderUri(context: Context, file: File): String {
        val authority = "${context.packageName}.fileprovider"
        return try {
            FileProvider.getUriForFile(context, authority, file).toString()
        } catch (e: IllegalArgumentException) {
            // Under Robolectric, each test method uses a distinct temp cacheDir while
            // FileProvider.sCache statically caches the first test's PathStrategy.
            // Confine strictly to cacheDir/artwork_cache/ read-only notification & generated covers.
            val canonicalArtworkCacheRoot = File(context.cacheDir, ARTWORK_CACHE_ROOT).canonicalPath
            val canonicalFile = file.canonicalPath
            val relativeFolder = file.parentFile?.name
            val rootAlias = when {
                !canonicalFile.startsWith(canonicalArtworkCacheRoot + File.separator) -> throw e
                relativeFolder == NOTIF_CACHE_FOLDER -> "covers_notif"
                relativeFolder == GENERATED_CACHE_FOLDER -> "covers_generated"
                else -> throw e
            }
            Uri.Builder()
                .scheme("content")
                .authority(authority)
                .appendPath(rootAlias)
                .appendPath(file.name)
                .build()
                .toString()
        }
    }

    /**
     * Pure memory lookup for a verified notification cover FileProvider URI.
     * Performs ZERO disk I/O — safe to call on the main thread.
     */
    fun getNotificationFileProviderUriMemoryOnly(trackKey: String): String? {
        if (trackKey.isBlank()) return null
        return notifUriMemoryCache.get(normalizeKey(trackKey))
    }

    /**
     * Computes a deterministic FileProvider content:// URI for this track's notification cover
     * derived solely from [packageName], [trackKey], and the current [CACHE_VERSION] without
     * touching disk. Matches `res/xml/file_paths.xml` (`covers_notif` -> `covers_notif_v4/`).
     */
    fun deterministicNotificationCoverUri(packageName: String, trackKey: String): String {
        val norm = normalizeKey(trackKey.ifBlank { "empty" })
        val hex = hashKey(norm)
        val fileName = "$hex.${AlbumArtCache.losslessFileExtension()}"
        return Uri.Builder()
            .scheme("content")
            .authority("$packageName.fileprovider")
            .appendPath("covers_notif")
            .appendPath(fileName)
            .build()
            .toString()
    }

    fun getNotificationFileProviderUri(context: Context, trackKey: String): String? {
        if (trackKey.isBlank()) return null
        val norm = normalizeKey(trackKey)
        val file = artworkCacheFile(context, NOTIF_CACHE_FOLDER, norm)
        return if (file.exists() && file.length() > 0L) {
            toFileProviderUri(context, file).also { notifUriMemoryCache.put(norm, it) }
        } else {
            notifUriMemoryCache.remove(norm)
            null
        }
    }

    fun getOrCreateGeneratedFileProviderUri(
        context: Context,
        title: String,
        isDark: Boolean
    ): String {
        val glyph = ArtworkPaletteCache.firstTitleGlyph(title)
        val key = "gen_${if (isDark) "dark" else "light"}_$glyph"
        val file = artworkCacheFile(context, GENERATED_CACHE_FOLDER, key)
        if (!file.exists() || file.length() == 0L) {
            val bmp = ArtworkPaletteCache.renderGeneratedCoverBitmap(
                context = context,
                title = title,
                sizePx = NOTIFICATION_ART_DIM,
                isDark = isDark
            )
            saveLosslessAtomic(bmp, file)
        }
        return toFileProviderUri(context, file)
    }

    /**
     * Synchronous immediate cover URI for MediaItem creation: returns this song's own
     * FileProvider URI (either cached processed lossless cover, or this song's generated cover).
     */
    fun getImmediateNotificationCoverUri(
        context: Context,
        trackKey: String,
        title: String,
        isDark: Boolean
    ): String {
        getNotificationFileProviderUri(context, trackKey)?.let { return it }
        return getOrCreateGeneratedFileProviderUri(context, title, isDark)
    }

    /**
     * Resolves and caches this song's lossless 1024px (or source size if >= 500px and < 1024px;
     * bicubic-upscaled + unsharp-masked if shorter side < 500px) notification cover file,
     * exposed via FileProvider content:// URI. Falls back to the song's generated cover if no art exists.
     * All disk stats, decoding, encoding, and atomic writes happen strictly off the main thread.
     */
    suspend fun resolveNotificationCoverUri(
        context: Context,
        trackUri: String?,
        fallbackArtUri: String?,
        title: String,
        isDark: Boolean
    ): String = resolveNotificationCoverUriCheckingRegen(
        context = context,
        trackUri = trackUri,
        fallbackArtUri = fallbackArtUri,
        title = title,
        isDark = isDark
    ).first

    internal suspend fun resolveNotificationCoverUriCheckingRegen(
        context: Context,
        trackUri: String?,
        fallbackArtUri: String?,
        title: String,
        isDark: Boolean
    ): Pair<String, Boolean> {
        val rawKey = trackUri?.ifBlank { null } ?: fallbackArtUri?.ifBlank { null }
        if (rawKey != null) {
            val normKey = normalizeKey(rawKey)
            val existingUri = withContext(Dispatchers.IO) {
                val notifFile = artworkCacheFile(context, NOTIF_CACHE_FOLDER, normKey)
                if (notifFile.exists() && notifFile.length() > 0L) {
                    toFileProviderUri(context, notifFile).also { notifUriMemoryCache.put(normKey, it) }
                } else {
                    notifUriMemoryCache.remove(normKey)
                    null
                }
            }
            if (existingUri != null) return existingUri to false

            val bundle = loadOrProcess(
                context = context,
                trackUri = trackUri,
                fallbackArtUri = fallbackArtUri
            )
            if (bundle.hasCoverArt) {
                val croppedBmp = rawBitmapCache.get(normKey)
                    ?: withContext(Dispatchers.IO) {
                        decodeFileBitmap(losslessCacheFile(context, CROPPED_CACHE_FOLDER, normKey))
                    }
                if (croppedBmp != null && !croppedBmp.isRecycled) {
                    val origMin = withContext(Dispatchers.IO) {
                        getOrigMinDim(context, normKey)
                    } ?: croppedBmp.width
                    val notifBmp = withContext(Dispatchers.Default) {
                        buildNotificationBitmap(croppedBmp, origMin)
                    }
                    val savedUri = withContext(Dispatchers.IO) {
                        val notifFile = artworkCacheFile(context, NOTIF_CACHE_FOLDER, normKey)
                        saveLosslessAtomic(notifBmp, notifFile)
                        if (notifFile.exists() && notifFile.length() > 0L) {
                            toFileProviderUri(context, notifFile).also { notifUriMemoryCache.put(normKey, it) }
                        } else {
                            null
                        }
                    }
                    if (notifBmp !== croppedBmp) notifBmp.recycle()
                    if (savedUri != null) return savedUri to true
                }
            }
        }
        return withContext(Dispatchers.IO) {
            getOrCreateGeneratedFileProviderUri(context, title, isDark) to true
        }
    }

    internal fun buildNotificationBitmap(croppedSquare: Bitmap, origShorterSide: Int): Bitmap {
        val w = croppedSquare.width
        return when {
            w > NOTIFICATION_ART_DIM -> Bitmap.createScaledBitmap(
                croppedSquare,
                NOTIFICATION_ART_DIM,
                NOTIFICATION_ART_DIM,
                true
            )
            origShorterSide < SMALL_SOURCE_THRESHOLD && w < NOTIFICATION_ART_DIM -> {
                upscaleSmallSourceOnce(croppedSquare, origShorterSide, NOTIFICATION_ART_DIM)
            }
            else -> croppedSquare.copy(Bitmap.Config.ARGB_8888, false)
        }
    }

    fun deleteForTrack(context: Context, trackUri: String) {
        if (trackUri.isBlank()) return
        com.example.data.model.contentUriVariants(trackUri).forEach { variant ->
            val norm = normalizeKey(variant)
            memoryCache.remove(norm)
            colorCache.remove(norm)
            rawBitmapCache.remove(norm)
            origMinDimCache.remove(norm)
            croppedUriMemoryCache.remove(norm)
            notifUriMemoryCache.remove(norm)
            if (lastOpenedTrackKey == norm) {
                lastOpenedTrackKey = null
                lastOpenedColors = null
            }
            runCatching {
                val cropped = losslessCacheFile(context, CROPPED_CACHE_FOLDER, norm)
                if (cropped.exists()) cropped.delete()
                val dimFile = dimSidecarFile(context, norm)
                if (dimFile.exists()) dimFile.delete()
            }
            runCatching {
                val blurred = losslessCacheFile(context, BLURRED_CACHE_FOLDER, norm)
                if (blurred.exists()) blurred.delete()
            }
            runCatching {
                val notif = artworkCacheFile(context, NOTIF_CACHE_FOLDER, norm)
                if (notif.exists()) notif.delete()
                val legacyNotif = losslessCacheFile(context, NOTIF_CACHE_FOLDER, norm)
                if (legacyNotif.exists()) legacyNotif.delete()
            }
        }
    }

    fun getCandidateArtworkFileUris(context: Context, trackUri: String): List<String> {
        if (trackUri.isBlank()) return emptyList()
        val norm = normalizeKey(trackUri)
        val out = LinkedHashSet<String>()
        out.add(Uri.fromFile(losslessCacheFile(context, CROPPED_CACHE_FOLDER, norm)).toString())
        out.add(Uri.fromFile(losslessCacheFile(context, BLURRED_CACHE_FOLDER, norm)).toString())
        val notif = artworkCacheFile(context, NOTIF_CACHE_FOLDER, norm)
        out.add(Uri.fromFile(notif).toString())
        out.add(deterministicNotificationCoverUri(context.packageName, norm))
        out.add(Uri.fromFile(losslessCacheFile(context, NOTIF_CACHE_FOLDER, norm)).toString())
        return out.toList()
    }

    /**
     * Resolves a cropped square artwork URI from the single [CROPPED_CACHE_FOLDER] cache.
     * Used by Now Playing, Mini Player, and thumbnails so all surfaces share the cropped bitmap.
     */
    suspend fun resolveCroppedCoverUri(
        context: Context,
        trackUri: String?,
        fallbackArtUri: String?,
        ensureProcessed: Boolean = false
    ): String? {
        val rawKey = trackUri?.ifBlank { null } ?: fallbackArtUri?.ifBlank { null } ?: return null
        val normKey = normalizeKey(rawKey)
        getCroppedCachedFileUri(context, normKey)?.let { return it }
        if (ensureProcessed) {
            loadOrProcess(context, trackUri, fallbackArtUri)
            getCroppedCachedFileUri(context, normKey)?.let { return it }
        }
        val rawResolved = AlbumArtCache.resolveCoverForTrack(context, trackUri, fallbackArtUri)
        if (rawResolved != null) {
            loadOrProcess(context, trackUri, fallbackArtUri)
            getCroppedCachedFileUri(context, normKey)?.let { return it }
        }
        return rawResolved
    }

    /**
     * Pre-renders a soft blurred white rounded-rect bitmap ONCE and caches it on disk & memory.
     * Now Playing tints it dynamically with `ColorFilter.tint(animatedAccent)` and animates only
     * transform/alpha so there is zero real-time blurring during playback.
     */
    suspend fun getOrCreateGlowBitmap(context: Context): ImageBitmap {
        cachedGlowMask?.let { return it }
        return withContext(Dispatchers.Default) {
            cachedGlowMask?.let { return@withContext it }
            val glowFile = File(File(context.filesDir, "np_glow"), "glow_rect_v2.png")
            val existing = decodeFileBitmap(glowFile)
            val bmp = existing ?: run {
                val dim = 200
                val pad = 20f
                val corner = 26f
                val target = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(target)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                }
                canvas.drawRoundRect(
                    RectF(pad, pad, dim - pad, dim - pad),
                    corner,
                    corner,
                    paint
                )
                stackBlurWithAlphaInPlace(target, 20)
                runCatching {
                    glowFile.parentFile?.mkdirs()
                    FileOutputStream(glowFile).use { out ->
                        target.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }
                target
            }
            val img = bmp.asImageBitmap()
            cachedGlowMask = img
            img
        }
    }

    /**
     * Pre-renders a soft 12dp-blur white circular glow bitmap ONCE for the WavyTimeline playhead
     * so DARK mode tints it dynamically with zero real-time blur cost per frame.
     */
    suspend fun getOrCreatePlayheadGlowBitmap(context: Context): ImageBitmap {
        cachedPlayheadGlowMask?.let { return it }
        return withContext(Dispatchers.Default) {
            cachedPlayheadGlowMask?.let { return@withContext it }
            val glowFile = File(File(context.filesDir, "np_glow"), "glow_playhead_v1.png")
            val existing = decodeFileBitmap(glowFile)
            val bmp = existing ?: run {
                val dim = 96
                val radius = 22f
                val target = Bitmap.createBitmap(dim, dim, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(target)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.WHITE
                }
                canvas.drawCircle(dim / 2f, dim / 2f, radius, paint)
                stackBlurWithAlphaInPlace(target, 14)
                runCatching {
                    glowFile.parentFile?.mkdirs()
                    FileOutputStream(glowFile).use { out ->
                        target.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }
                target
            }
            val img = bmp.asImageBitmap()
            cachedPlayheadGlowMask = img
            img
        }
    }

    suspend fun loadOrProcess(
        context: Context,
        trackUri: String?,
        fallbackArtUri: String?,
        fallbackAccent: Color = DarkTokens.noArtFallbackAccent,
        targetDisplayPx: Int? = null
    ): NowPlayingArtworkBundle {
        val rawKey = trackUri?.ifBlank { null } ?: fallbackArtUri?.ifBlank { null }
            ?: return fallbackBundle("empty", fallbackAccent)
        val normKey = normalizeKey(rawKey)

        memoryCache.get(normKey)?.let { cached ->
            return maybeUpscaleBundleForDisplay(context, normKey, cached, targetDisplayPx)
        }

        // Fast disk-cache check: never wait behind TrackAnalysisCoordinator or re-run border crop
        // if v4 lossless cropped & blurred bitmaps are already cached on disk.
        val fastCached = withContext(Dispatchers.IO) {
            val croppedFile = losslessCacheFile(context, CROPPED_CACHE_FOLDER, normKey)
            val blurredFile = losslessCacheFile(context, BLURRED_CACHE_FOLDER, normKey)
            if (croppedFile.exists() && croppedFile.length() > 0L && blurredFile.exists() && blurredFile.length() > 0L) {
                val croppedBmp = decodeFileBitmap(croppedFile)
                val blurredBmp = decodeFileBitmap(blurredFile)
                if (croppedBmp != null && blurredBmp != null) {
                    return@withContext buildAndCacheBundle(
                        normKey = normKey,
                        croppedBmp = croppedBmp,
                        blurredBmp = blurredBmp,
                        fallbackAccent = fallbackAccent
                    )
                }
            }
            null
        }
        if (fastCached != null) {
            return maybeUpscaleBundleForDisplay(context, normKey, fastCached, targetDisplayPx)
        }

        val processed = TrackAnalysisCoordinator.runBackgroundSerialized(normKey) {
            memoryCache.get(normKey)?.let { return@runBackgroundSerialized it }

            val croppedFile = losslessCacheFile(context, CROPPED_CACHE_FOLDER, normKey)
            val blurredFile = losslessCacheFile(context, BLURRED_CACHE_FOLDER, normKey)

            coroutineContext.ensureActive()
            TrackAnalysisCoordinator.checkpoint()
            val croppedBmp: Bitmap? = decodeFileBitmap(croppedFile) ?: run {
                val resolvedUri = AlbumArtCache.resolveCoverForTrack(context, trackUri, fallbackArtUri)
                if (resolvedUri.isNullOrBlank()) {
                    null
                } else {
                    val rawBmp = decodeBoundedSource(context, Uri.parse(resolvedUri), MAX_CROPPED_DIM)
                    if (rawBmp != null) {
                        val origMin = min(rawBmp.width, rawBmp.height)
                        saveOrigMinDim(context, normKey, origMin)
                        val stripped = stripLetterboxAndCenterSquare(rawBmp)
                        if (stripped !== rawBmp) rawBmp.recycle()
                        saveLosslessAtomic(stripped, croppedFile)
                        stripped
                    } else {
                        null
                    }
                }
            }

            if (croppedBmp == null) {
                val empty = fallbackBundle(normKey, fallbackAccent)
                memoryCache.put(normKey, empty)
                return@runBackgroundSerialized empty
            }

            coroutineContext.ensureActive()
            TrackAnalysisCoordinator.checkpoint()
            val blurredBmp: Bitmap = decodeFileBitmap(blurredFile) ?: run {
                val generated = renderStaticBlurredBitmap(croppedBmp)
                saveLosslessAtomic(generated, blurredFile)
                generated
            }

            buildAndCacheBundle(
                normKey = normKey,
                croppedBmp = croppedBmp,
                blurredBmp = blurredBmp,
                fallbackAccent = fallbackAccent
            )
        }

        val resolvedBundle = processed ?: fallbackBundle(normKey, fallbackAccent)
        return maybeUpscaleBundleForDisplay(context, normKey, resolvedBundle, targetDisplayPx)
    }

    /**
     * Low-priority background preload for the NEXT song while [expectedCurrentTrackUri] is playing.
     * Prepares cropped cover, blurred backdrop, extracted colors, and notification cover so skipping
     * to the next song feels instant. Runs serialized via [TrackAnalysisCoordinator.runPreloadSerialized].
     */
    suspend fun preloadTrack(
        context: Context,
        expectedCurrentTrackUri: String,
        nextTrackUri: String?,
        nextFallbackArtUri: String?,
        fallbackAccent: Color = DarkTokens.noArtFallbackAccent,
        isStillNeeded: () -> Boolean = { true }
    ) {
        val rawKey = nextTrackUri?.ifBlank { null } ?: nextFallbackArtUri?.ifBlank { null } ?: return
        val normKey = normalizeKey(rawKey)
        val alreadyReady = memoryCache.get(normKey) != null && notifUriMemoryCache.get(normKey) != null
        if (alreadyReady) return

        TrackAnalysisCoordinator.runPreloadSerialized(
            expectedCurrentTrackUri = expectedCurrentTrackUri,
            isStillNeeded = isStillNeeded
        ) {
            coroutineContext.ensureActive()
            TrackAnalysisCoordinator.checkpoint()
            var bundle = memoryCache.get(normKey)
            if (bundle == null) {
                val croppedFile = losslessCacheFile(context, CROPPED_CACHE_FOLDER, normKey)
                val blurredFile = losslessCacheFile(context, BLURRED_CACHE_FOLDER, normKey)
                val croppedBmp: Bitmap? = decodeFileBitmap(croppedFile) ?: run {
                    val resolvedUri = AlbumArtCache.resolveCoverForTrack(context, nextTrackUri, nextFallbackArtUri)
                    if (resolvedUri.isNullOrBlank()) {
                        null
                    } else {
                        val rawBmp = decodeBoundedSource(context, Uri.parse(resolvedUri), MAX_CROPPED_DIM)
                        if (rawBmp != null) {
                            val origMin = min(rawBmp.width, rawBmp.height)
                            saveOrigMinDim(context, normKey, origMin)
                            val stripped = stripLetterboxAndCenterSquare(rawBmp)
                            if (stripped !== rawBmp) rawBmp.recycle()
                            saveLosslessAtomic(stripped, croppedFile)
                            stripped
                        } else {
                            null
                        }
                    }
                }
                coroutineContext.ensureActive()
                TrackAnalysisCoordinator.checkpoint()
                if (croppedBmp == null) {
                    val empty = fallbackBundle(normKey, fallbackAccent)
                    memoryCache.put(normKey, empty)
                    colorCache.put(normKey, empty.toColors())
                    bundle = empty
                } else {
                    val blurredBmp = decodeFileBitmap(blurredFile) ?: run {
                        val generated = renderStaticBlurredBitmap(croppedBmp)
                        saveLosslessAtomic(generated, blurredFile)
                        generated
                    }
                    bundle = buildAndCacheBundle(
                        normKey = normKey,
                        croppedBmp = croppedBmp,
                        blurredBmp = blurredBmp,
                        fallbackAccent = fallbackAccent
                    )
                }
            }

            if (bundle?.hasCoverArt == true && notifUriMemoryCache.get(normKey) == null) {
                coroutineContext.ensureActive()
                TrackAnalysisCoordinator.checkpoint()
                val notifFile = artworkCacheFile(context, NOTIF_CACHE_FOLDER, normKey)
                if (notifFile.exists() && notifFile.length() > 0L) {
                    notifUriMemoryCache.put(normKey, toFileProviderUri(context, notifFile))
                } else {
                    val croppedBmp = rawBitmapCache.get(normKey)
                        ?: decodeFileBitmap(losslessCacheFile(context, CROPPED_CACHE_FOLDER, normKey))
                    if (croppedBmp != null && !croppedBmp.isRecycled) {
                        val origMin = getOrigMinDim(context, normKey) ?: croppedBmp.width
                        val notifBmp = buildNotificationBitmap(croppedBmp, origMin)
                        saveLosslessAtomic(notifBmp, notifFile)
                        if (notifBmp !== croppedBmp) notifBmp.recycle()
                        if (notifFile.exists() && notifFile.length() > 0L) {
                            notifUriMemoryCache.put(normKey, toFileProviderUri(context, notifFile))
                        }
                    }
                }
            }
        }
    }

    private suspend fun maybeUpscaleBundleForDisplay(
        context: Context,
        normKey: String,
        bundle: NowPlayingArtworkBundle,
        targetDisplayPx: Int?
    ): NowPlayingArtworkBundle {
        if (!bundle.hasCoverArt || targetDisplayPx == null || targetDisplayPx <= 0) return bundle
        val croppedBmp = rawBitmapCache.get(normKey) ?: return bundle
        val origMin = getOrigMinDim(context, normKey) ?: croppedBmp.width
        if (origMin >= SMALL_SOURCE_THRESHOLD || targetDisplayPx <= croppedBmp.width) {
            return bundle
        }
        val upscaled = withContext(Dispatchers.Default) {
            upscaleSmallSourceOnce(croppedBmp, origMin, targetDisplayPx)
        }
        return bundle.copy(croppedBitmap = upscaled.asImageBitmap())
    }

    private fun buildAndCacheBundle(
        normKey: String,
        croppedBmp: Bitmap,
        blurredBmp: Bitmap,
        fallbackAccent: Color
    ): NowPlayingArtworkBundle {
        val paletteBmp = if (croppedBmp.width > 128) {
            Bitmap.createScaledBitmap(croppedBmp, 128, 128, true)
        } else {
            croppedBmp
        }
        val palette = Palette.from(paletteBmp).maximumColorCount(16).generate()
        val dominantInt = palette.dominantSwatch?.rgb
            ?: palette.vibrantSwatch?.rgb
            ?: palette.mutedSwatch?.rgb
            ?: palette.darkMutedSwatch?.rgb
            ?: fallbackAccent.toArgb()

        val rawVibrantInt = palette.vibrantSwatch?.rgb ?: palette.lightVibrantSwatch?.rgb
        val vibrantInt = rawVibrantInt ?: DarkTokens.noArtFallbackAccent.toArgb()

        val darkMutedInt = palette.darkMutedSwatch?.rgb
            ?: palette.mutedSwatch?.rgb
            ?: darkenArgb(dominantInt, factor = 0.24f)

        val mutedInt = palette.mutedSwatch?.rgb ?: darkMutedInt
        if (paletteBmp !== croppedBmp) paletteBmp.recycle()

        rawBitmapCache.put(normKey, croppedBmp)
        val bundle = NowPlayingArtworkBundle(
            trackKey = normKey,
            croppedBitmap = croppedBmp.asImageBitmap(),
            blurredBackground = blurredBmp.asImageBitmap(),
            dominant = Color(dominantInt),
            vibrant = Color(vibrantInt),
            darkMuted = Color(darkMutedInt),
            muted = Color(mutedInt),
            hasCoverArt = true,
            hasVibrantSwatch = rawVibrantInt != null
        )
        memoryCache.put(normKey, bundle)
        colorCache.put(normKey, bundle.toColors())
        return bundle
    }

    /**
     * Darkens `darkMuted` until pure white (#FFFFFF) achieves >= 4.5:1 contrast ratio
     * (targeting >= 5.2:1 so 70% white secondary labels also read crisply over the 45% blur).
     */
    fun contrastSafeDarkMuted(darkMuted: Color): Color {
        var candidate = darkMuted.copy(alpha = 1f)
        repeat(16) {
            if (contrastRatio(DarkTokens.textPrimary, candidate) >= 5.2f && candidate.luminance() <= 0.14f) {
                return candidate
            }
            candidate = Color(
                red = candidate.red * 0.80f,
                green = candidate.green * 0.80f,
                blue = candidate.blue * 0.80f,
                alpha = 1f
            )
        }
        return if (contrastRatio(DarkTokens.textPrimary, candidate) >= 4.5f) {
            candidate
        } else {
            DarkTokens.canvas
        }
    }

    /**
     * Adjusts the vibrant color (preserving hue/vividness) so it maintains >= 3.0:1 contrast
     * against the dark-muted background for play button, waveform, and active controls.
     */
    fun contrastSafeAccent(vibrantOrDominant: Color, safeDarkBg: Color): Color {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(vibrantOrDominant.toArgb(), hsl)
        // Keep accent lively on dark canvas while avoiding neon washout
        if (hsl[1] < 0.28f) hsl[1] = 0.35f
        hsl[2] = hsl[2].coerceIn(0.42f, 0.72f)

        var candidate = Color(ColorUtils.HSLToColor(hsl))
        if (contrastRatio(candidate, safeDarkBg) >= 3.2f) {
            return candidate
        }
        repeat(14) {
            hsl[2] = (hsl[2] + 0.045f).coerceAtMost(0.86f)
            candidate = Color(ColorUtils.HSLToColor(hsl))
            if (contrastRatio(candidate, safeDarkBg) >= 3.2f) {
                return candidate
            }
        }
        return if (contrastRatio(candidate, safeDarkBg) >= 3.0f) candidate else DarkTokens.accent
    }

    /** Produces a color blended 20% toward white for the waveform played gradient end. */
    fun lightenColor(color: Color, amount: Float = 0.20f): Color = Color(
        red = (color.red + (1f - color.red) * amount).coerceIn(0f, 1f),
        green = (color.green + (1f - color.green) * amount).coerceIn(0f, 1f),
        blue = (color.blue + (1f - color.blue) * amount).coerceIn(0f, 1f),
        alpha = 1f
    )

    fun bestTextOnColor(background: Color, preferredDark: Color): Color {
        val whiteC = contrastRatio(DarkTokens.textPrimary, background)
        val darkC = contrastRatio(preferredDark, background)
        return if (whiteC >= darkC && whiteC >= 4.5f) DarkTokens.textPrimary else preferredDark
    }

    fun contrastRatio(fg: Color, bg: Color): Float {
        val l1 = fg.luminance() + 0.05f
        val l2 = bg.luminance() + 0.05f
        return max(l1, l2) / min(l1, l2)
    }

    private fun deriveColorAtSaturation(argb: Int, targetSaturation: Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        hsl[1] = targetSaturation.coerceIn(0f, 1f)
        hsl[2] = hsl[2].coerceIn(0.32f, 0.68f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun darkenArgb(argb: Int, factor: Float): Int {
        val r = (((argb shr 16) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val g = (((argb shr 8) and 0xFF) * factor).toInt().coerceIn(0, 255)
        val b = ((argb and 0xFF) * factor).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Detects uniform borders of ANY color from all 4 edges:
     * From each edge, a row/column is considered a border if >=90% of its pixels fall within
     * Euclidean RGB distance 40 of that edge's median color. Crops all border rows/columns,
     * trims 3 extra pixels on every cropped side, then center-crops to a strict 1:1 square.
     */
    internal fun stripLetterboxAndCenterSquare(source: Bitmap): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 4 || h <= 4) return source

        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val maxRowCrop = (h * 0.42f).toInt()
        val maxColCrop = (w * 0.42f).toInt()

        val histR = IntArray(256)
        val histG = IntArray(256)
        val histB = IntArray(256)

        val topMed = computeRowMedianRgb(pixels, w, 0, histR, histG, histB)
        var top = 0
        while (top < maxRowCrop && isUniformRow(pixels, w, top, topMed)) {
            top++
        }

        val bottomMed = computeRowMedianRgb(pixels, w, h - 1, histR, histG, histB)
        var bottom = h - 1
        while (bottom > h - 1 - maxRowCrop && bottom > top + 32 && isUniformRow(pixels, w, bottom, bottomMed)) {
            bottom--
        }

        val leftMed = computeColMedianRgb(pixels, w, 0, top, bottom, histR, histG, histB)
        var left = 0
        while (left < maxColCrop && isUniformColumn(pixels, w, left, top, bottom, leftMed)) {
            left++
        }

        val rightMed = computeColMedianRgb(pixels, w, w - 1, top, bottom, histR, histG, histB)
        var right = w - 1
        while (right > w - 1 - maxColCrop && right > left + 32 && isUniformColumn(pixels, w, right, top, bottom, rightMed)) {
            right--
        }

        // Crop 3 extra pixels on every side where a border was detected
        val trimmedTop = if (top > 0) (top + BORDER_EXTRA_TRIM_PX).coerceAtMost(bottom - 1) else top
        val trimmedBottom = if (bottom < h - 1) (bottom - BORDER_EXTRA_TRIM_PX).coerceAtLeast(trimmedTop + 1) else bottom
        val trimmedLeft = if (left > 0) (left + BORDER_EXTRA_TRIM_PX).coerceAtMost(right - 1) else left
        val trimmedRight = if (right < w - 1) (right - BORDER_EXTRA_TRIM_PX).coerceAtLeast(trimmedLeft + 1) else right

        val activeWidth = (trimmedRight - trimmedLeft + 1).coerceAtLeast(1)
        val activeHeight = (trimmedBottom - trimmedTop + 1).coerceAtLeast(1)

        // Guard against cropping intentional solid-color minimalist covers
        val hitAllFourMaxLimits = top >= maxRowCrop &&
            bottom <= h - 1 - maxRowCrop &&
            left >= maxColCrop &&
            right <= w - 1 - maxColCrop

        val cropLeft: Int
        val cropTop: Int
        val cropW: Int
        val cropH: Int
        if (hitAllFourMaxLimits || activeWidth < min(32, w / 4) || activeHeight < min(32, h / 4)) {
            cropLeft = 0
            cropTop = 0
            cropW = w
            cropH = h
        } else {
            cropLeft = trimmedLeft
            cropTop = trimmedTop
            cropW = activeWidth
            cropH = activeHeight
        }

        // Center-crop remaining region into a strict 1:1 square
        val side = min(cropW, cropH)
        val sqX = cropLeft + (cropW - side) / 2
        val sqY = cropTop + (cropH - side) / 2

        val square = if (sqX == 0 && sqY == 0 && side == w && side == h) {
            source.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            Bitmap.createBitmap(source, sqX, sqY, side, side)
        }

        return if (square.width > MAX_CROPPED_DIM) {
            val scaled = Bitmap.createScaledBitmap(square, MAX_CROPPED_DIM, MAX_CROPPED_DIM, true)
            if (scaled !== square) square.recycle()
            scaled
        } else {
            square
        }
    }

    private fun computeRowMedianRgb(
        pixels: IntArray,
        width: Int,
        row: Int,
        histR: IntArray,
        histG: IntArray,
        histB: IntArray
    ): Int {
        histR.fill(0)
        histG.fill(0)
        histB.fill(0)
        val rowOffset = row * width
        for (x in 0 until width) {
            val c = pixels[rowOffset + x]
            histR[(c ushr 16) and 0xFF]++
            histG[(c ushr 8) and 0xFF]++
            histB[c and 0xFF]++
        }
        val mid = width / 2
        return (medianFromHistogram(histR, mid) shl 16) or
            (medianFromHistogram(histG, mid) shl 8) or
            medianFromHistogram(histB, mid)
    }

    private fun computeColMedianRgb(
        pixels: IntArray,
        width: Int,
        col: Int,
        top: Int,
        bottom: Int,
        histR: IntArray,
        histG: IntArray,
        histB: IntArray
    ): Int {
        histR.fill(0)
        histG.fill(0)
        histB.fill(0)
        var count = 0
        for (y in top..bottom) {
            val c = pixels[y * width + col]
            histR[(c ushr 16) and 0xFF]++
            histG[(c ushr 8) and 0xFF]++
            histB[c and 0xFF]++
            count++
        }
        val mid = (count / 2).coerceAtLeast(0)
        return (medianFromHistogram(histR, mid) shl 16) or
            (medianFromHistogram(histG, mid) shl 8) or
            medianFromHistogram(histB, mid)
    }

    private fun medianFromHistogram(hist: IntArray, targetIndex: Int): Int {
        var acc = 0
        for (v in 0..255) {
            acc += hist[v]
            if (acc > targetIndex) return v
        }
        return 0
    }

    private fun isUniformRow(
        pixels: IntArray,
        width: Int,
        row: Int,
        edgeMedRgb: Int
    ): Boolean {
        val medR = (edgeMedRgb ushr 16) and 0xFF
        val medG = (edgeMedRgb ushr 8) and 0xFF
        val medB = edgeMedRgb and 0xFF
        val rowOffset = row * width
        var matchCount = 0
        for (x in 0 until width) {
            val c = pixels[rowOffset + x]
            val dr = ((c ushr 16) and 0xFF) - medR
            val dg = ((c ushr 8) and 0xFF) - medG
            val db = (c and 0xFF) - medB
            if (dr * dr + dg * dg + db * db <= BORDER_COLOR_DIST_SQ) {
                matchCount++
            }
        }
        return matchCount * 100 >= width * BORDER_MATCH_PERCENT
    }

    private fun isUniformColumn(
        pixels: IntArray,
        width: Int,
        col: Int,
        top: Int,
        bottom: Int,
        edgeMedRgb: Int
    ): Boolean {
        val count = bottom - top + 1
        if (count <= 0) return false
        val medR = (edgeMedRgb ushr 16) and 0xFF
        val medG = (edgeMedRgb ushr 8) and 0xFF
        val medB = edgeMedRgb and 0xFF
        var matchCount = 0
        for (y in top..bottom) {
            val c = pixels[y * width + col]
            val dr = ((c ushr 16) and 0xFF) - medR
            val dg = ((c ushr 8) and 0xFF) - medG
            val db = (c and 0xFF) - medB
            if (dr * dr + dg * dg + db * db <= BORDER_COLOR_DIST_SQ) {
                matchCount++
            }
        }
        return matchCount * 100 >= count * BORDER_MATCH_PERCENT
    }

    /**
     * Pre-renders the heavily blurred artwork ONCE as a static bitmap (StackBlur, radius 100 visual
     * equivalent). Never blurs in real time during Compose drawing.
     */
    private fun renderStaticBlurredBitmap(squareSource: Bitmap): Bitmap {
        val scaled = Bitmap.createScaledBitmap(squareSource, BLUR_WORK_DIM, BLUR_WORK_DIM, true)
        val mutable = if (scaled.config == Bitmap.Config.ARGB_8888 && scaled.isMutable) {
            scaled
        } else {
            val copy = scaled.copy(Bitmap.Config.ARGB_8888, true)
            if (scaled !== squareSource) scaled.recycle()
            copy
        }
        stackBlurInPlace(mutable, STACK_BLUR_RADIUS)
        return mutable
    }

    /**
     * Mario Klingemann's O(N) StackBlur on ARGB_8888 bitmap pixels — runs in <5ms on 144x144
     * offscreen bitmap on mid-range Android CPUs and works uniformly on all API levels.
     */
    private fun stackBlurInPlace(bitmap: Bitmap, radius: Int) {
        if (radius < 1) return
        val w = bitmap.width
        val h = bitmap.height
        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)

        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1

        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        val vmin = IntArray(max(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (i in dv.indices) {
            dv[i] = i / divsum
        }

        val stack = Array(div) { IntArray(3) }
        val r1 = radius + 1
        var yw = 0
        var yi = 0

        for (y in 0 until h) {
            var rinsum = 0
            var ginsum = 0
            var binsum = 0
            var routsum = 0
            var goutsum = 0
            var boutsum = 0
            var rsum = 0
            var gsum = 0
            var bsum = 0

            for (i in -radius..radius) {
                val p = pix[yi + min(wm, max(i, 0))]
                val sir = stack[i + radius]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                val rbs = r1 - abs(i)
                rsum += sir[0] * rbs
                gsum += sir[1] * rbs
                bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]
                    ginsum += sir[1]
                    binsum += sir[2]
                } else {
                    routsum += sir[0]
                    goutsum += sir[1]
                    boutsum += sir[2]
                }
            }

            var stackpointer = radius
            for (x in 0 until w) {
                r[yi] = dv[rsum]
                g[yi] = dv[gsum]
                b[yi] = dv[bsum]

                rsum -= routsum
                gsum -= goutsum
                bsum -= boutsum

                val stackstart = stackpointer - radius + div
                var sir = stack[stackstart % div]
                routsum -= sir[0]
                goutsum -= sir[1]
                boutsum -= sir[2]

                if (y == 0) {
                    vmin[x] = min(x + radius + 1, wm)
                }
                val p = pix[yw + vmin[x]]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff

                rinsum += sir[0]
                ginsum += sir[1]
                binsum += sir[2]

                rsum += rinsum
                gsum += ginsum
                bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]

                routsum += sir[0]
                goutsum += sir[1]
                boutsum += sir[2]

                rinsum -= sir[0]
                ginsum -= sir[1]
                binsum -= sir[2]
                yi++
            }
            yw += w
        }

        for (x in 0 until w) {
            var rinsum = 0
            var ginsum = 0
            var binsum = 0
            var routsum = 0
            var goutsum = 0
            var boutsum = 0
            var rsum = 0
            var gsum = 0
            var bsum = 0

            var yp = -radius * w
            for (i in -radius..radius) {
                yi = max(0, yp) + x
                val sir = stack[i + radius]
                sir[0] = r[yi]
                sir[1] = g[yi]
                sir[2] = b[yi]
                val rbs = r1 - abs(i)
                rsum += r[yi] * rbs
                gsum += g[yi] * rbs
                bsum += b[yi] * rbs
                if (i > 0) {
                    rinsum += sir[0]
                    ginsum += sir[1]
                    binsum += sir[2]
                } else {
                    routsum += sir[0]
                    goutsum += sir[1]
                    boutsum += sir[2]
                }
                if (i < hm) {
                    yp += w
                }
            }

            yi = x
            var stackpointer = radius
            for (y in 0 until h) {
                pix[yi] = (0xff shl 24) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]

                rsum -= routsum
                gsum -= goutsum
                bsum -= boutsum

                val stackstart = stackpointer - radius + div
                var sir = stack[stackstart % div]
                routsum -= sir[0]
                goutsum -= sir[1]
                boutsum -= sir[2]

                if (x == 0) {
                    vmin[y] = min(y + r1, hm) * w
                }
                val p = x + vmin[y]
                sir[0] = r[p]
                sir[1] = g[p]
                sir[2] = b[p]

                rinsum += sir[0]
                ginsum += sir[1]
                binsum += sir[2]

                rsum += rinsum
                gsum += ginsum
                bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]

                routsum += sir[0]
                goutsum += sir[1]
                boutsum += sir[2]

                rinsum -= sir[0]
                ginsum -= sir[1]
                binsum -= sir[2]
                yi += w
            }
        }
        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
    }

    /** Separable box-blur passes including alpha channel for soft pre-blurred rounded-rect glow bitmaps. */
    private fun stackBlurWithAlphaInPlace(bitmap: Bitmap, radius: Int) {
        if (radius < 1) return
        val w = bitmap.width
        val h = bitmap.height
        val pix = IntArray(w * h)
        val tmp = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)

        repeat(3) {
            val div = radius * 2 + 1
            // Horizontal pass
            for (y in 0 until h) {
                val rowOff = y * w
                var aSum = 0
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dx in -radius..radius) {
                    val p = pix[rowOff + dx.coerceIn(0, w - 1)]
                    aSum += (p ushr 24) and 0xFF
                    rSum += (p ushr 16) and 0xFF
                    gSum += (p ushr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (x in 0 until w) {
                    tmp[rowOff + x] = ((aSum / div) shl 24) or
                        ((rSum / div) shl 16) or
                        ((gSum / div) shl 8) or
                        (bSum / div)
                    val outP = pix[rowOff + (x - radius).coerceIn(0, w - 1)]
                    val inP = pix[rowOff + (x + radius + 1).coerceIn(0, w - 1)]
                    aSum += ((inP ushr 24) and 0xFF) - ((outP ushr 24) and 0xFF)
                    rSum += ((inP ushr 16) and 0xFF) - ((outP ushr 16) and 0xFF)
                    gSum += ((inP ushr 8) and 0xFF) - ((outP ushr 8) and 0xFF)
                    bSum += (inP and 0xFF) - (outP and 0xFF)
                }
            }
            // Vertical pass
            for (x in 0 until w) {
                var aSum = 0
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dy in -radius..radius) {
                    val p = tmp[dy.coerceIn(0, h - 1) * w + x]
                    aSum += (p ushr 24) and 0xFF
                    rSum += (p ushr 16) and 0xFF
                    gSum += (p ushr 8) and 0xFF
                    bSum += p and 0xFF
                }
                for (y in 0 until h) {
                    pix[y * w + x] = ((aSum / div) shl 24) or
                        ((rSum / div) shl 16) or
                        ((gSum / div) shl 8) or
                        (bSum / div)
                    val outP = tmp[(y - radius).coerceIn(0, h - 1) * w + x]
                    val inP = tmp[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                    aSum += ((inP ushr 24) and 0xFF) - ((outP ushr 24) and 0xFF)
                    rSum += ((inP ushr 16) and 0xFF) - ((outP ushr 16) and 0xFF)
                    gSum += ((inP ushr 8) and 0xFF) - ((outP ushr 8) and 0xFF)
                    bSum += (inP and 0xFF) - (outP and 0xFF)
                }
            }
        }
        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
    }

    /**
     * Upscales small sources ([origShorterSide] < 500px) once using 4x4 Catmull-Rom bicubic
     * filtering and applies a mild unsharp mask (radius = 1px, amount = 0.4).
     * Never upscales or sharpens sources >= 500px.
     */
    internal fun upscaleSmallSourceOnce(
        source: Bitmap,
        origShorterSide: Int,
        targetSizePx: Int
    ): Bitmap {
        if (origShorterSide >= SMALL_SOURCE_THRESHOLD || targetSizePx <= source.width) {
            return source
        }
        val bicubic = upscaleBicubic(source, targetSizePx, targetSizePx)
        val sharpened = applyUnsharpMask(bicubic, radius = 1f, amount = 0.4f)
        if (sharpened !== bicubic) bicubic.recycle()
        return sharpened
    }

    internal fun upscaleBicubic(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
        val dstW = targetWidth.coerceAtLeast(1)
        val dstH = targetHeight.coerceAtLeast(1)
        val srcW = source.width
        val srcH = source.height
        if (srcW == dstW && srcH == dstH) {
            return source.copy(Bitmap.Config.ARGB_8888, false)
        }
        val srcPixels = IntArray(srcW * srcH)
        source.getPixels(srcPixels, 0, srcW, 0, 0, srcW, srcH)
        val dstPixels = IntArray(dstW * dstH)

        val xRatio = srcW.toFloat() / dstW.toFloat()
        val yRatio = srcH.toFloat() / dstH.toFloat()

        // Precompute horizontal weights for each dstX
        val ixArr = IntArray(dstW * 4)
        val wxArr = FloatArray(dstW * 4)
        for (dx in 0 until dstW) {
            val gx = (dx + 0.5f) * xRatio - 0.5f
            val x0 = kotlin.math.floor(gx).toInt()
            val fx = gx - x0
            val base = dx * 4
            for (k in 0..3) {
                ixArr[base + k] = (x0 + (k - 1)).coerceIn(0, srcW - 1)
                wxArr[base + k] = catmullRomWeight((k - 1) - fx)
            }
        }

        for (dy in 0 until dstH) {
            val gy = (dy + 0.5f) * yRatio - 0.5f
            val y0 = kotlin.math.floor(gy).toInt()
            val fy = gy - y0
            val rowOff = dy * dstW

            val iy0 = (y0 - 1).coerceIn(0, srcH - 1) * srcW
            val iy1 = y0.coerceIn(0, srcH - 1) * srcW
            val iy2 = (y0 + 1).coerceIn(0, srcH - 1) * srcW
            val iy3 = (y0 + 2).coerceIn(0, srcH - 1) * srcW

            val wy0 = catmullRomWeight(-1f - fy)
            val wy1 = catmullRomWeight(0f - fy)
            val wy2 = catmullRomWeight(1f - fy)
            val wy3 = catmullRomWeight(2f - fy)

            for (dx in 0 until dstW) {
                val base = dx * 4
                var a = 0f
                var r = 0f
                var g = 0f
                var b = 0f

                for (kx in 0..3) {
                    val ix = ixArr[base + kx]
                    val wx = wxArr[base + kx]

                    val p0 = srcPixels[iy0 + ix]
                    val p1 = srcPixels[iy1 + ix]
                    val p2 = srcPixels[iy2 + ix]
                    val p3 = srcPixels[iy3 + ix]

                    val w0 = wx * wy0
                    val w1 = wx * wy1
                    val w2 = wx * wy2
                    val w3 = wx * wy3

                    a += ((p0 ushr 24) and 0xFF) * w0 + ((p1 ushr 24) and 0xFF) * w1 +
                        ((p2 ushr 24) and 0xFF) * w2 + ((p3 ushr 24) and 0xFF) * w3
                    r += ((p0 ushr 16) and 0xFF) * w0 + ((p1 ushr 16) and 0xFF) * w1 +
                        ((p2 ushr 16) and 0xFF) * w2 + ((p3 ushr 16) and 0xFF) * w3
                    g += ((p0 ushr 8) and 0xFF) * w0 + ((p1 ushr 8) and 0xFF) * w1 +
                        ((p2 ushr 8) and 0xFF) * w2 + ((p3 ushr 8) and 0xFF) * w3
                    b += (p0 and 0xFF) * w0 + (p1 and 0xFF) * w1 +
                        (p2 and 0xFF) * w2 + (p3 and 0xFF) * w3
                }

                dstPixels[rowOff + dx] = (a.toInt().coerceIn(0, 255) shl 24) or
                    (r.toInt().coerceIn(0, 255) shl 16) or
                    (g.toInt().coerceIn(0, 255) shl 8) or
                    b.toInt().coerceIn(0, 255)
            }
        }

        return Bitmap.createBitmap(dstPixels, dstW, dstH, Bitmap.Config.ARGB_8888)
    }

    private fun catmullRomWeight(t: Float): Float {
        val x = abs(t)
        return when {
            x <= 1f -> (1.5f * x - 2.5f) * x * x + 1f
            x < 2f -> ((-0.5f * x + 2.5f) * x - 4f) * x + 2f
            else -> 0f
        }
    }

    /** Mild unsharp mask: out = orig + amount * (orig - gaussianBlur(radius)). */
    internal fun applyUnsharpMask(
        source: Bitmap,
        radius: Float = 1f,
        amount: Float = 0.4f
    ): Bitmap {
        val w = source.width
        val h = source.height
        if (w <= 2 || h <= 2 || amount <= 0f || radius <= 0f) return source

        val src = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        val horiz = IntArray(w * h)
        val out = IntArray(w * h)

        // Separable [0.25, 0.5, 0.25] Gaussian approximation for radius ~ 1px
        for (y in 0 until h) {
            val rowOff = y * w
            for (x in 0 until w) {
                val p0 = src[rowOff + (x - 1).coerceAtLeast(0)]
                val p1 = src[rowOff + x]
                val p2 = src[rowOff + (x + 1).coerceAtMost(w - 1)]
                val r = (((p0 ushr 16) and 0xFF) + 2 * ((p1 ushr 16) and 0xFF) + ((p2 ushr 16) and 0xFF)) shr 2
                val g = (((p0 ushr 8) and 0xFF) + 2 * ((p1 ushr 8) and 0xFF) + ((p2 ushr 8) and 0xFF)) shr 2
                val b = ((p0 and 0xFF) + 2 * (p1 and 0xFF) + (p2 and 0xFF)) shr 2
                horiz[rowOff + x] = (r shl 16) or (g shl 8) or b
            }
        }

        for (y in 0 until h) {
            val ym = (y - 1).coerceAtLeast(0) * w
            val y0 = y * w
            val yp = (y + 1).coerceAtMost(h - 1) * w
            for (x in 0 until w) {
                val q0 = horiz[ym + x]
                val q1 = horiz[y0 + x]
                val q2 = horiz[yp + x]
                val br = (((q0 ushr 16) and 0xFF) + 2 * ((q1 ushr 16) and 0xFF) + ((q2 ushr 16) and 0xFF)) shr 2
                val bg = (((q0 ushr 8) and 0xFF) + 2 * ((q1 ushr 8) and 0xFF) + ((q2 ushr 8) and 0xFF)) shr 2
                val bb = ((q0 and 0xFF) + 2 * (q1 and 0xFF) + (q2 and 0xFF)) shr 2

                val orig = src[y0 + x]
                val oa = (orig ushr 24) and 0xFF
                val or = (orig ushr 16) and 0xFF
                val og = (orig ushr 8) and 0xFF
                val ob = orig and 0xFF

                val nr = (or + amount * (or - br)).toInt().coerceIn(0, 255)
                val ng = (og + amount * (og - bg)).toInt().coerceIn(0, 255)
                val nb = (ob + amount * (ob - bb)).toInt().coerceIn(0, 255)
                out[y0 + x] = (oa shl 24) or (nr shl 16) or (ng shl 8) or nb
            }
        }

        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun decodeBoundedSource(context: Context, uri: Uri, maxDim: Int): Bitmap? {
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream(context, uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sampleSize = 1
            while (max(bounds.outWidth, bounds.outHeight) / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            openStream(context, uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        }.getOrNull()
    }

    private fun openStream(context: Context, uri: Uri): java.io.InputStream? {
        return when (uri.scheme) {
            null, "file" -> {
                val path = uri.path ?: return null
                val f = File(path)
                if (f.exists() && f.isFile) java.io.FileInputStream(f) else null
            }
            else -> context.contentResolver.openInputStream(uri)
        }
    }

    private fun decodeFileBitmap(file: File): Bitmap? {
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            BitmapFactory.decodeFile(
                file.absolutePath,
                BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            )
        }.getOrNull()
    }

    private fun saveLosslessAtomic(bitmap: Bitmap, target: File) {
        runCatching {
            target.parentFile?.mkdirs()
            val tmp = File(target.parentFile, "${target.name}.tmp")
            FileOutputStream(tmp).use { out ->
                bitmap.compress(AlbumArtCache.losslessCompressFormat(), 100, out)
            }
            if (target.exists()) target.delete()
            tmp.renameTo(target)
        }
    }

    private fun saveOrigMinDim(context: Context, normKey: String, origMinDim: Int) {
        origMinDimCache.put(normKey, origMinDim)
        runCatching {
            val f = dimSidecarFile(context, normKey)
            f.parentFile?.mkdirs()
            f.writeText(origMinDim.toString())
        }
    }

    private fun fallbackBundle(key: String, accent: Color): NowPlayingArtworkBundle =
        NowPlayingArtworkBundle(
            trackKey = key,
            croppedBitmap = null,
            blurredBackground = null,
            dominant = accent,
            vibrant = accent,
            darkMuted = DarkTokens.glowDeep,
            muted = accent,
            hasCoverArt = false
        )

    private fun normalizeKey(key: String): String =
        com.example.data.model.canonicalTrackUri(key)

    private fun hashKey(key: String): String {
        val md = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return md.take(16).joinToString("") { "%02x".format(it) }
    }

    private fun dimSidecarFile(context: Context, key: String): File {
        val hex = hashKey(key)
        return File(File(context.filesDir, CROPPED_CACHE_FOLDER), "$hex.dim")
    }

    private fun losslessCacheFile(context: Context, folder: String, key: String): File {
        val hex = hashKey(key)
        return File(File(context.filesDir, folder), "$hex.${AlbumArtCache.losslessFileExtension()}")
    }

    private fun artworkCacheFile(context: Context, folder: String, key: String): File {
        val hex = hashKey(key)
        return File(
            File(File(context.cacheDir, ARTWORK_CACHE_ROOT), folder),
            "$hex.${AlbumArtCache.losslessFileExtension()}"
        )
    }
}
