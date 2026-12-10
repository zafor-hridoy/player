package com.example.diagnostics

import android.content.Context
import com.example.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

enum class DiagCategory {
    DOWNLOAD,
    SEEK,
    METADATA
}

data class DiagEvent(
    val id: Long,
    val timestampMs: Long,
    val category: DiagCategory,
    val message: String
) {
    fun formatLine(): String {
        val timeStr = formatTime(timestampMs)
        return "$timeStr [${category.name}] $message"
    }

    companion object {
        fun formatTime(timestampMs: Long): String {
            val fmt = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
            return fmt.format(Date(timestampMs))
        }
    }
}

/**
 * Privacy-preserving diagnostics ring buffer (last 100 events, newest first) with
 * lightweight cacheDir file backup.
 *
 * Privacy rules:
 * - Never logs full URLs (only domains via [safeDomain]), cookies, or device file paths.
 * - Logs HTTP status codes, exception class + sanitized message, and positions in ms.
 */
object AppDiagnosticsLog {
    const val MAX_EVENTS = 100
    private const val LOG_FILE_NAME = "encorde_diagnostics.log"

    private val lock = Any()
    private val nextId = AtomicLong(1L)
    private val buffer = ArrayDeque<DiagEvent>(MAX_EVENTS)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _events = MutableStateFlow<List<DiagEvent>>(emptyList())
    val events: StateFlow<List<DiagEvent>> = _events.asStateFlow()

    @Volatile
    private var logFile: File? = null

    @Volatile
    private var loadedFromDisk = false

    private val urlRegex = Regex("""https?://[^\s"'<>]+""", RegexOption.IGNORE_CASE)
    private val cookieHeaderRegex = Regex("""(?i)(cookie|set-cookie|authorization)\s*[:=]\s*[^\s,;]+""")
    private val filePathRegex = Regex("""/(?:storage|data|sdcard|mnt|emulated|proc|system|vendor)/[^\s"'<>]+""")

    /**
     * Attaches the app cache directory without doing any synchronous disk I/O.
     */
    fun attach(context: Context) {
        val target = File(context.applicationContext.cacheDir, LOG_FILE_NAME)
        logFile = target
    }

    /**
     * Lazily loads previously saved diagnostic lines from cacheDir off the main thread.
     */
    fun loadFromCacheIfNeeded() {
        val file = logFile ?: return
        if (loadedFromDisk) return
        loadedFromDisk = true
        ioScope.launch {
            runCatching {
                if (!file.exists()) return@runCatching
                val lines = file.readLines().takeLast(MAX_EVENTS)
                if (lines.isEmpty()) return@runCatching
                val parsed = lines.mapNotNull { parsePersistedLine(it) }
                if (parsed.isEmpty()) return@runCatching
                val snapshot = synchronized(lock) {
                    val existing = buffer.toList()
                    buffer.clear()
                    val merged = (parsed + existing).takeLast(MAX_EVENTS)
                    merged.forEach { buffer.addLast(it) }
                    buffer.asReversed().toList()
                }
                _events.value = snapshot
            }
        }
    }

    fun log(category: DiagCategory, message: String) {
        val cleanMsg = sanitizeMessage(message)
        val event = DiagEvent(
            id = nextId.getAndIncrement(),
            timestampMs = System.currentTimeMillis(),
            category = category,
            message = cleanMsg
        )
        val newestFirst: List<DiagEvent>
        val oldestFirstForDisk: List<DiagEvent>
        synchronized(lock) {
            if (buffer.size >= MAX_EVENTS) {
                buffer.removeFirst()
            }
            buffer.addLast(event)
            oldestFirstForDisk = buffer.toList()
            newestFirst = oldestFirstForDisk.asReversed()
        }
        _events.value = newestFirst
        persistAsync(oldestFirstForDisk)
    }

    fun formatAllForCopy(): String {
        val header = "Encorde v${BuildConfig.VERSION_NAME} · built ${BuildConfig.BUILD_TIME}"
        val items = _events.value
        if (items.isEmpty()) {
            return "$header\n(no diagnostic events recorded)"
        }
        return buildString {
            appendLine(header)
            items.forEach { appendLine(it.formatLine()) }
        }.trimEnd()
    }

    /**
     * Extracts ONLY the domain/scheme label from a URL so full URLs/paths/tokens never appear in logs.
     */
    fun safeDomain(rawUrl: String?): String {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return "none"
        val lower = trimmed.lowercase(Locale.US)
        if (lower.startsWith("blob:")) {
            val inner = trimmed.substringAfter("blob:")
            val host = runCatching { URI(inner).host }.getOrNull()?.lowercase(Locale.US)
            return if (!host.isNullOrBlank()) "blob:$host" else "blob"
        }
        if (lower.startsWith("data:")) return "data"
        if (lower.startsWith("content:")) return "content"
        if (lower.startsWith("file:")) return "file"
        return runCatching {
            val uri = URI(trimmed)
            val host = uri.host?.lowercase(Locale.US)
            if (!host.isNullOrBlank()) host else uri.scheme?.lowercase(Locale.US) ?: "unknown"
        }.getOrElse { "invalid" }
    }

    fun sanitizeMessage(raw: String): String {
        var text = raw.replace('\n', ' ').replace('\r', ' ').trim()
        text = urlRegex.replace(text) { match ->
            safeDomain(match.value)
        }
        text = cookieHeaderRegex.replace(text, "$1=[redacted]")
        text = filePathRegex.replace(text, "[path]")
        return if (text.length > 220) text.take(217) + "..." else text
    }

    fun clearForTesting() {
        synchronized(lock) {
            buffer.clear()
        }
        loadedFromDisk = false
        _events.value = emptyList()
        runCatching { logFile?.delete() }
    }

    private fun persistAsync(oldestFirst: List<DiagEvent>) {
        val file = logFile ?: return
        ioScope.launch {
            runCatching {
                file.parentFile?.mkdirs()
                val content = buildString {
                    oldestFirst.forEach { ev ->
                        append(ev.timestampMs)
                        append('\t')
                        append(ev.category.name)
                        append('\t')
                        appendLine(ev.message)
                    }
                }
                file.writeText(content)
            }
        }
    }

    private fun parsePersistedLine(line: String): DiagEvent? {
        val parts = line.split('\t', limit = 3)
        if (parts.size != 3) return null
        val ts = parts[0].toLongOrNull() ?: return null
        val cat = runCatching { DiagCategory.valueOf(parts[1]) }.getOrNull() ?: return null
        return DiagEvent(
            id = nextId.getAndIncrement(),
            timestampMs = ts,
            category = cat,
            message = sanitizeMessage(parts[2])
        )
    }
}
