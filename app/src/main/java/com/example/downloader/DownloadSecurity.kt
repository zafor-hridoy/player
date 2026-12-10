package com.example.downloader

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File

/**
 * Security validators and sanitizers for Encorde's URL downloader:
 * - Strict http/https URL validation (max 2,048 chars, rejects file/content/javascript/data/intent)
 * - Redirect target re-validation (max 5 hops)
 * - Path-traversal-safe, Unicode/emoji-preserving filename sanitization (max 120 chars, keeps extension)
 * - Magic-byte audio sniffing (ID3v2, MPEG frame sync, M4A, Ogg, FLAC, WAV, WebM; rejects HTML/JSON/empty)
 */
object DownloadSecurity {

    const val MAX_URL_LENGTH = 2048
    const val MAX_FILENAME_LENGTH = 120
    const val MAX_REDIRECTS = 5
    const val MAX_DOWNLOAD_BYTES = 300L * 1024L * 1024L
    const val CONNECT_TIMEOUT_SECONDS = 15L
    const val READ_TIMEOUT_SECONDS = 30L
    const val WRITE_TIMEOUT_SECONDS = 30L

    private val SCHEME_PREFIX_REGEX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val FORBIDDEN_NAME_CHARS = Regex("[\\\\/:*?\"<>\\u0000-\\u001F\\u007F]")
    private val MULTI_UNDERSCORE = Regex("_+")
    private val MULTI_SPACE = Regex("\\s+")
    private val MULTI_DASH_SEP = Regex("\\s*-\\s*-\\s*")
    private val ALLOWED_AUDIO_EXTENSIONS = setOf("mp3", "m4a", "aac", "ogg", "wav", "flac", "webm")

    sealed class UrlValidationResult {
        data class Valid(val url: HttpUrl) : UrlValidationResult()
        data class Invalid(val reason: String) : UrlValidationResult()
    }

    data class DetectedAudioFormat(val ext: String, val mime: String)

    /**
     * Validates an explicit download/navigation URL:
     * - Must be non-blank and <= 2,048 chars
     * - Must contain no control characters or internal whitespace
     * - Scheme must be strictly `http` or `https` (rejects `file:`, `content:`, `javascript:`, `data:`, `intent:`, etc.)
     * - Must parse cleanly with a non-empty host
     */
    fun validateDownloadUrl(rawUrl: String): UrlValidationResult {
        if (rawUrl.length > MAX_URL_LENGTH) {
            return UrlValidationResult.Invalid("URL exceeds maximum length of $MAX_URL_LENGTH characters")
        }
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return UrlValidationResult.Invalid("URL cannot be empty")
        }
        if (trimmed.length > MAX_URL_LENGTH) {
            return UrlValidationResult.Invalid("URL exceeds maximum length of $MAX_URL_LENGTH characters")
        }
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) {
            return UrlValidationResult.Invalid("URL contains invalid whitespace or control characters")
        }

        val lower = trimmed.lowercase()
        val hasHttpScheme = lower.startsWith("http://") || lower.startsWith("https://")
        if (!hasHttpScheme) {
            return UrlValidationResult.Invalid("Only http:// and https:// URLs are supported")
        }

        val parsed = trimmed.toHttpUrlOrNull()
            ?: return UrlValidationResult.Invalid("Invalid URL format")
        if (parsed.scheme != "http" && parsed.scheme != "https") {
            return UrlValidationResult.Invalid("Only http:// and https:// URLs are supported")
        }
        if (parsed.host.isBlank()) {
            return UrlValidationResult.Invalid("URL must specify a valid host")
        }
        if (parsed.toString().length > MAX_URL_LENGTH) {
            return UrlValidationResult.Invalid("URL exceeds maximum length of $MAX_URL_LENGTH characters")
        }
        return UrlValidationResult.Valid(parsed)
    }

    fun isSafeHttpUrl(rawUrl: String?): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        return validateDownloadUrl(rawUrl) is UrlValidationResult.Valid
    }

    /**
     * Validates URLs intercepted by the converter WebView's `shouldInterceptRequest`.
     * - Main-frame navigations MUST strictly be safe `http://` or `https://` URLs.
     * - In-page subresources (`isForMainFrame == false`) additionally permit `blob:http(s)://...`
     *   and `data:...` URIs needed by converter pages (never permitted as user input or navigation).
     */
    fun isAllowedWebViewSubresourceUrl(rawUrl: String?, isForMainFrame: Boolean): Boolean {
        if (rawUrl.isNullOrBlank()) return false
        if (isSafeHttpUrl(rawUrl)) return true
        if (isForMainFrame) return false

        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty() || trimmed.any { it.code < 0x20 || it.code == 0x7F }) {
            return false
        }
        val lower = trimmed.lowercase()
        if (lower.startsWith("blob:")) {
            val inner = trimmed.substring(5)
            return isSafeHttpUrl(inner)
        }
        if (lower.startsWith("data:")) {
            // Allow in-page subresource data URIs (fonts, styles, images, media) while rejecting HTML documents
            if (lower.startsWith("data:text/html")) return false
            return trimmed.length <= 512 * 1024
        }
        return false
    }

    /**
     * Normalizes user-entered link text from the downloader text field.
     * Explicit non-http(s) schemes (`file:`, `content:`, `javascript:`, `data:`, `intent:`, etc.)
     * are NEVER rewritten with `https://` and are rejected immediately.
     */
    fun normalizeUserDownloadInput(rawInput: String): UrlValidationResult {
        if (rawInput.length > MAX_URL_LENGTH) {
            return UrlValidationResult.Invalid("URL exceeds maximum length of $MAX_URL_LENGTH characters")
        }
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return UrlValidationResult.Invalid("Paste an http:// or https:// audio URL first.")
        }
        if (SCHEME_PREFIX_REGEX.containsMatchIn(trimmed)) {
            return validateDownloadUrl(trimmed)
        }
        if (trimmed.startsWith("//")) {
            return UrlValidationResult.Invalid("Only http:// and https:// URLs are supported")
        }
        return validateDownloadUrl("https://$trimmed")
    }

    /**
     * Resolves a redirect `Location` header against [currentUrl] and re-validates that the target
     * remains a safe http/https URL within length limits.
     */
    fun resolveAndValidateRedirect(currentUrl: HttpUrl, locationHeader: String?): UrlValidationResult {
        if (locationHeader.isNullOrBlank()) {
            return UrlValidationResult.Invalid("Redirect missing Location header")
        }
        val trimmed = locationHeader.trim()
        if (trimmed.length > MAX_URL_LENGTH) {
            return UrlValidationResult.Invalid("Redirect URL exceeds maximum length")
        }
        // Reject explicit non-http(s) schemes before resolution
        if (SCHEME_PREFIX_REGEX.containsMatchIn(trimmed)) {
            val lower = trimmed.lowercase()
            if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
                return UrlValidationResult.Invalid("Blocked redirect to unsafe scheme")
            }
        }
        val resolved = currentUrl.resolve(trimmed)
            ?: return UrlValidationResult.Invalid("Malformed redirect URL")
        return validateDownloadUrl(resolved.toString())
    }

    /**
     * Extracts a safe `Origin` header (`scheme://host[:port]`) from a validated http/https referer URL.
     */
    fun extractOriginHeader(refererUrl: String?): String? {
        if (refererUrl.isNullOrBlank()) return null
        val valid = validateDownloadUrl(refererUrl) as? UrlValidationResult.Valid ?: return null
        val url = valid.url
        val isDefaultPort = (url.scheme == "https" && url.port == 443) || (url.scheme == "http" && url.port == 80)
        return if (isDefaultPort) "${url.scheme}://${url.host}" else "${url.scheme}://${url.host}:${url.port}"
    }

    /**
     * Formats a clean audio filename from parsed artist and title:
     * `"{Artist} - {Title}.{ext}"` when artist is known, or `"{Title}.{ext}"` when unknown,
     * replacing `|` with `" - "` and sanitizing all unsafe characters.
     */
    fun formatDownloadFileName(
        parsedTitle: String,
        parsedArtist: String?,
        ext: String,
        mimeType: String? = null
    ): String {
        val cleanTitle = parsedTitle.trim().ifBlank { "Encorde_track" }
        val cleanArtist = parsedArtist?.trim().orEmpty()
        val hasKnownArtist = cleanArtist.isNotBlank() &&
            !cleanArtist.equals("Unknown artist", ignoreCase = true) &&
            !cleanArtist.equals("<unknown>", ignoreCase = true)
        val raw = if (hasKnownArtist) "$cleanArtist - $cleanTitle.$ext" else "$cleanTitle.$ext"
        return sanitizeFileName(rawName = raw, mimeType = mimeType, forcedExt = ext)
    }

    /**
     * Sanitizes a downloaded audio filename:
     * - Replaces `|` with `" - "` instead of deleting or collapsing into underscores
     * - Removes path separators, traversal sequences (`..`), control chars, and reserved chars (`/ \ : * ? " < >`)
     * - Preserves Unicode scripts (e.g. Bangla) and emoji
     * - Caps total length at 120 characters while preserving the audio extension
     */
    fun sanitizeFileName(
        rawName: String,
        mimeType: String? = null,
        forcedExt: String? = null
    ): String {
        var cleaned = rawName
            .replace("|", " - ")
            .replace(File.separatorChar, '_')
            .replace(FORBIDDEN_NAME_CHARS, "_")
            .replace(MULTI_SPACE, " ")
            .trim()

        while (cleaned.contains("..")) {
            cleaned = cleaned.replace("..", "_")
        }

        val normalizedForcedExt = forcedExt?.lowercase()?.takeIf { it in ALLOWED_AUDIO_EXTENSIONS }
        val existingExt = cleaned.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase()
            .takeIf { it in ALLOWED_AUDIO_EXTENSIONS && cleaned.contains('.') }

        val finalExt = normalizedForcedExt ?: existingExt ?: extensionFromMime(mimeType)

        var base = if (existingExt != null) {
            cleaned.substringBeforeLast('.')
        } else {
            cleaned
        }

        while (base.contains("..")) {
            base = base.replace("..", "_")
        }
        base = base
            .replace(MULTI_UNDERSCORE, "_")
            .replace(MULTI_DASH_SEP, " - ")
            .replace(MULTI_SPACE, " ")
            .trim { it.isWhitespace() || it == '.' || it == '_' || it == '-' }

        if (base.isEmpty()) {
            base = "Encorde_track"
        }

        val suffix = ".$finalExt"
        val maxBaseLen = (MAX_FILENAME_LENGTH - suffix.length).coerceAtLeast(1)
        if (base.length > maxBaseLen) {
            base = truncateUtf16Safely(base, maxBaseLen)
                .trimEnd { it.isWhitespace() || it == '.' || it == '_' || it == '-' }
                .ifEmpty { "Encorde_track" }
        }

        return "$base$suffix"
    }

    private fun truncateUtf16Safely(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        var end = maxChars
        if (end > 0 && Character.isHighSurrogate(text[end - 1])) {
            end--
        }
        return text.substring(0, end.coerceAtLeast(0))
    }

    fun extensionFromMime(mimeType: String?): String {
        return when {
            mimeType?.contains("mp4", true) == true ||
                mimeType?.contains("m4a", true) == true ||
                mimeType?.contains("aac", true) == true -> "m4a"
            mimeType?.contains("webm", true) == true -> "webm"
            mimeType?.contains("ogg", true) == true ||
                mimeType?.contains("opus", true) == true -> "ogg"
            mimeType?.contains("wav", true) == true -> "wav"
            mimeType?.contains("flac", true) == true -> "flac"
            else -> "mp3"
        }
    }

    fun looksLikeTextOrHtmlHeader(bytes: ByteArray, length: Int = bytes.size): Boolean {
        val len = minOf(length, bytes.size)
        if (len <= 0) return false
        val snippet = String(bytes, 0, len.coerceAtMost(64), Charsets.US_ASCII)
            .trimStart()
            .lowercase()
        return snippet.startsWith("<!doctype") ||
            snippet.startsWith("<html") ||
            snippet.startsWith("<head") ||
            snippet.startsWith("<body") ||
            snippet.startsWith("<script") ||
            snippet.startsWith("<?xml") ||
            snippet.startsWith("<svg") ||
            snippet.startsWith("{") ||
            snippet.startsWith("[")
    }

    /**
     * Verifies audio magic bytes before saving:
     * - Accepts ID3v2 MP3 (`ID3`) and valid MPEG audio frame sync (`0xFF 0xE0..0xFF` with valid header bits)
     * - Also accepts M4A/MP4 (`ftyp`), Ogg (`OggS`), FLAC (`fLaC`), WAV (`RIFF....WAVE`), WebM/Matroska
     * - Rejects empty payloads, HTML, JSON, XML, and unrecognized non-audio data
     */
    fun sniffAudioFormat(bytes: ByteArray, length: Int = bytes.size): DetectedAudioFormat? {
        val len = minOf(length, bytes.size)
        if (len < 4) return null
        if (looksLikeTextOrHtmlHeader(bytes, len)) return null

        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        val b2 = bytes[2].toInt() and 0xFF
        val b3 = bytes[3].toInt() and 0xFF

        // ID3v2 tag header ("ID3" + valid major version byte < 0xFF)
        if (b0 == 0x49 && b1 == 0x44 && b2 == 0x33 && b3 < 0xFF) {
            return DetectedAudioFormat("mp3", "audio/mpeg")
        }

        // Raw MPEG audio frame sync: 11 sync bits (0xFFE0), non-reserved version/layer/bitrate/sample-rate
        if (b0 == 0xFF &&
            (b1 and 0xE0) == 0xE0 &&
            (b1 and 0x18) != 0x08 &&
            (b1 and 0x06) != 0x00 &&
            (b2 and 0xF0) != 0xF0 &&
            (b2 and 0x0C) != 0x0C
        ) {
            return DetectedAudioFormat("mp3", "audio/mpeg")
        }

        // ISO BMFF / MP4 / M4A ("....ftyp")
        if (len >= 8 &&
            bytes[4] == 'f'.code.toByte() &&
            bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() &&
            bytes[7] == 'p'.code.toByte()
        ) {
            return DetectedAudioFormat("m4a", "audio/mp4")
        }

        // Ogg ("OggS")
        if (b0 == 0x4F && b1 == 0x67 && b2 == 0x67 && b3 == 0x53) {
            return DetectedAudioFormat("ogg", "audio/ogg")
        }

        // FLAC ("fLaC")
        if (b0 == 0x66 && b1 == 0x4C && b2 == 0x61 && b3 == 0x43) {
            return DetectedAudioFormat("flac", "audio/flac")
        }

        // WAV ("RIFF....WAVE")
        if (len >= 12 &&
            b0 == 0x52 && b1 == 0x49 && b2 == 0x46 && b3 == 0x46 &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'A'.code.toByte() &&
            bytes[10] == 'V'.code.toByte() &&
            bytes[11] == 'E'.code.toByte()
        ) {
            return DetectedAudioFormat("wav", "audio/wav")
        }

        // Matroska / WebM EBML header (0x1A 0x45 0xDF 0xA3)
        if (b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3) {
            return DetectedAudioFormat("webm", "audio/webm")
        }

        return null
    }

    fun isValidAudioBytes(bytes: ByteArray, length: Int = bytes.size): Boolean =
        sniffAudioFormat(bytes, length) != null
}
