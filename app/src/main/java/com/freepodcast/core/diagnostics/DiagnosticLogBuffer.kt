package com.freepodcast.core.diagnostics

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.freepodcast.core.device.DeviceMemoryProfile
import com.freepodcast.core.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class DiagnosticEvent(
    val timestampMs: Long,
    val category: String,
    val code: String,
    val detail: String,
)

/**
 * Zero-telemetry, 100% local opt-in diagnostic ring buffer.
 * Keeps up to [MAX_ENTRIES] sanitized events in memory and lazily flushes them to
 * `cacheDir/freepodcast_diag.log` capped at [MAX_FILE_BYTES] (32 KiB).
 */
class DiagnosticLogBuffer private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val logFile = File(appContext.cacheDir, LOG_FILE_NAME)
    private val lock = Any()
    private val events = ArrayDeque<DiagnosticEvent>(MAX_ENTRIES)
    private var diskLoaded = false
    private val flushScheduled = AtomicBoolean(false)

    private val ioExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "FreePodcast-DiagLog").apply { isDaemon = true }
    }

    init {
        ioExecutor.execute {
            ensureLoadedFromDisk()
        }
    }

    fun record(category: String, code: String, detail: String = "") {
        val event = DiagnosticEvent(
            timestampMs = System.currentTimeMillis(),
            category = sanitizeOneLine(category),
            code = sanitizeOneLine(code),
            detail = sanitizeOneLine(detail),
        )
        synchronized(lock) {
            if (events.size >= MAX_ENTRIES) {
                events.removeFirst()
            }
            events.addLast(event)
        }
        scheduleFlush()
    }

    fun getEvents(): List<DiagnosticEvent> {
        return synchronized(lock) {
            events.toList()
        }
    }

    fun clear() {
        synchronized(lock) {
            events.clear()
            diskLoaded = true
        }
        flushScheduled.set(false)
        ioExecutor.execute {
            runCatching {
                if (logFile.exists()) {
                    logFile.delete()
                }
            }
        }
    }

    suspend fun buildAnonymousReportAsync(context: Context, settings: AppSettings): String =
        withContext(Dispatchers.IO) { buildAnonymousReport(context, settings) }

    fun buildAnonymousReport(context: Context, settings: AppSettings): String {
        val targetContext = context.applicationContext
        ensureLoadedFromDisk()
        val snapshot = getEvents()
        val appVersion = readAppVersion(targetContext)
        val (memoryTier, _) = DeviceMemoryProfile.detect(targetContext)

        return formatReportInternal(
            appVersion = appVersion,
            sdkInt = Build.VERSION.SDK_INT,
            manufacturer = Build.MANUFACTURER.orEmpty(),
            model = Build.MODEL.orEmpty(),
            memoryTier = memoryTier.name,
            bufferProfile = settings.bufferProfile.name,
            wifiOnly = settings.wifiOnlyDownloadsAndSync,
            hardwareOffload = settings.hardwareOffloadEnabled,
            blockStreamingOnMobileData = settings.blockStreamingOnMobileData,
            themeMode = settings.themeMode.name,
            events = snapshot,
        )
    }

    private fun scheduleFlush() {
        if (flushScheduled.compareAndSet(false, true)) {
            ioExecutor.execute {
                flushScheduled.set(false)
                ensureLoadedFromDisk()
                flushToDisk()
            }
        }
    }

    private fun ensureLoadedFromDisk() {
        synchronized(lock) {
            if (diskLoaded) return
        }
        val loaded = runCatching {
            if (!logFile.exists() || !logFile.isFile) {
                emptyList()
            } else {
                logFile.readLines(Charsets.UTF_8).mapNotNull(::parseLogLine)
            }
        }.getOrDefault(emptyList())

        synchronized(lock) {
            if (!diskLoaded) {
                if (loaded.isNotEmpty()) {
                    val combined = ArrayDeque<DiagnosticEvent>(MAX_ENTRIES)
                    val total = loaded.size + events.size
                    val skipFromDisk = (total - MAX_ENTRIES).coerceAtLeast(0)
                    for (i in skipFromDisk until loaded.size) {
                        combined.addLast(loaded[i])
                    }
                    for (event in events) {
                        if (combined.size >= MAX_ENTRIES) {
                            combined.removeFirst()
                        }
                        combined.addLast(event)
                    }
                    events.clear()
                    events.addAll(combined)
                }
                diskLoaded = true
            }
        }
    }

    private fun flushToDisk() {
        val snapshot = getEvents()
        runCatching {
            if (snapshot.isEmpty()) {
                if (logFile.exists()) {
                    logFile.delete()
                }
                return
            }

            val selectedLines = ArrayDeque<String>()
            var totalBytes = 0

            for (i in snapshot.indices.reversed()) {
                val event = snapshot[i]
                var line = serializeLogLine(event)
                var lineBytes = line.toByteArray(Charsets.UTF_8).size + 1
                if (lineBytes > MAX_FILE_BYTES) {
                    if (selectedLines.isNotEmpty()) break
                    line = truncateUtf8(line, MAX_FILE_BYTES - 1)
                    lineBytes = line.toByteArray(Charsets.UTF_8).size + 1
                }
                if (totalBytes + lineBytes > MAX_FILE_BYTES) {
                    break
                }
                selectedLines.addFirst(line)
                totalBytes += lineBytes
            }

            val content = selectedLines.joinToString(separator = "\n", postfix = "\n")
            logFile.writeText(content, Charsets.UTF_8)
        }
    }

    private fun readAppVersion(context: Context): String {
        return try {
            val pm = context.packageManager
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            "${pkgInfo.versionName ?: "unknown"} ($code)"
        } catch (_: Exception) {
            "unknown"
        }
    }

    companion object {
        const val MAX_ENTRIES = 100
        const val MAX_FILE_BYTES = 32 * 1024
        private const val LOG_FILE_NAME = "freepodcast_diag.log"
        private const val MIN_LONG_TOKEN_LEN = 24

        @Volatile
        private var instance: DiagnosticLogBuffer? = null

        private val HTTP_URL_REGEX =
            Regex("""(?i)https?://[^\s"'<>]+""")

        private val URL_USERINFO_REGEX =
            Regex("""([a-zA-Z][a-zA-Z0-9+.-]*://)([^\s/@"']+)@""")

        private val AUTH_HEADER_REGEX =
            Regex("""(?i)\bAuthorization\s*:\s*(?:Basic|Bearer)\s+[^\s"',;]+""")

        private val BEARER_TOKEN_REGEX =
            Regex("""(?i)\bBearer\s+[^\s"',;]+""")

        private val SENSITIVE_QUERY_PARAM_REGEX = Regex(
            """(?i)([?&](?:access_token|api_key|apikey|password|signature|secret|session|token|auth|pass|key|sig|jwt)=)([^&#\s"']*)""",
        )

        private val LOCAL_PATH_REGEX =
            Regex("""(?:file://)?(?:/storage/|/data/user/)[^\s"'\])},;]+""")

        private val EMAIL_REGEX =
            Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")

        private val LONG_TOKEN_REGEX =
            Regex("""(?<![A-Za-z0-9_-])[A-Za-z0-9_-]{$MIN_LONG_TOKEN_LEN,}(?![A-Za-z0-9_-])""")

        fun getInstance(context: Context): DiagnosticLogBuffer {
            return instance ?: synchronized(this) {
                instance ?: DiagnosticLogBuffer(context.applicationContext).also { instance = it }
            }
        }

        fun sanitize(raw: String): String {
            if (raw.isEmpty()) return ""

            var sanitized = raw
            sanitized = HTTP_URL_REGEX.replace(sanitized) { match ->
                redactHttpUrlToHost(match.value)
            }
            sanitized = URL_USERINFO_REGEX.replace(sanitized) { match ->
                "${match.groupValues[1]}[REDACTED]@"
            }
            sanitized = AUTH_HEADER_REGEX.replace(sanitized, "Authorization: [REDACTED]")
            sanitized = BEARER_TOKEN_REGEX.replace(sanitized, "Bearer [REDACTED]")
            sanitized = SENSITIVE_QUERY_PARAM_REGEX.replace(sanitized) { match ->
                "${match.groupValues[1]}[REDACTED]"
            }
            sanitized = LOCAL_PATH_REGEX.replace(sanitized, "[LOCAL_PATH]")
            sanitized = EMAIL_REGEX.replace(sanitized, "[EMAIL]")
            sanitized = LONG_TOKEN_REGEX.replace(sanitized) { match ->
                val value = match.value
                val hasLetter = value.any { it in 'a'..'z' || it in 'A'..'Z' }
                val hasDigit = value.any { it in '0'..'9' }
                if (hasLetter && hasDigit) "[TOKEN]" else value
            }
            return sanitized
        }

        fun formatReport(
            appVersion: String,
            sdkInt: Int,
            manufacturer: String,
            model: String,
            memoryTier: String,
            bufferProfile: String,
            wifiOnly: Boolean,
            hardwareOffload: Boolean,
            events: List<DiagnosticEvent>,
        ): String {
            return formatReportInternal(
                appVersion = appVersion,
                sdkInt = sdkInt,
                manufacturer = manufacturer,
                model = model,
                memoryTier = memoryTier,
                bufferProfile = bufferProfile,
                wifiOnly = wifiOnly,
                hardwareOffload = hardwareOffload,
                blockStreamingOnMobileData = null,
                themeMode = null,
                events = events,
            )
        }

        private fun formatReportInternal(
            appVersion: String,
            sdkInt: Int,
            manufacturer: String,
            model: String,
            memoryTier: String,
            bufferProfile: String,
            wifiOnly: Boolean,
            hardwareOffload: Boolean,
            blockStreamingOnMobileData: Boolean?,
            themeMode: String?,
            events: List<DiagnosticEvent>,
        ): String {
            val sb = StringBuilder(512)
            sb.appendLine("FreePodcast Anonymous Diagnostic Report")
            sb.appendLine("AppVersion: ${sanitizeOneLine(appVersion)}")
            sb.appendLine("AndroidSDK: $sdkInt")
            sb.appendLine("Device: ${sanitizeOneLine(manufacturer)} ${sanitizeOneLine(model)}".trimEnd())
            sb.appendLine("MemoryTier: ${sanitizeOneLine(memoryTier)}")
            sb.appendLine("BufferProfile: ${sanitizeOneLine(bufferProfile)}")
            sb.appendLine("WifiOnly: $wifiOnly")
            sb.appendLine("HardwareOffload: $hardwareOffload")
            if (blockStreamingOnMobileData != null) {
                sb.appendLine("BlockMobileStreaming: $blockStreamingOnMobileData")
            }
            if (themeMode != null) {
                sb.appendLine("ThemeMode: ${sanitizeOneLine(themeMode)}")
            }
            sb.appendLine("Events (${events.size}):")
            if (events.isEmpty()) {
                sb.appendLine("  (none)")
            } else {
                for (event in events) {
                    val timestamp = Instant.ofEpochMilli(event.timestampMs)
                    val category = sanitizeOneLine(event.category)
                    val code = sanitizeOneLine(event.code)
                    val detail = sanitizeOneLine(event.detail)
                    if (detail.isNotEmpty()) {
                        sb.appendLine("  [$timestamp] $category/$code: $detail")
                    } else {
                        sb.appendLine("  [$timestamp] $category/$code")
                    }
                }
            }
            return sb.toString().trimEnd()
        }

        private fun redactHttpUrlToHost(rawUrl: String): String {
            val schemeEnd = rawUrl.indexOf("://")
            if (schemeEnd <= 0) return "[REDACTED_URL]"
            val scheme = rawUrl.substring(0, schemeEnd).lowercase(Locale.ROOT)
            val authorityStart = schemeEnd + 3
            var authorityEnd = rawUrl.length
            for (i in authorityStart until rawUrl.length) {
                val c = rawUrl[i]
                if (c == '/' || c == '?' || c == '#') {
                    authorityEnd = i
                    break
                }
            }
            val authority = rawUrl.substring(authorityStart, authorityEnd)
            val atIndex = authority.lastIndexOf('@')
            val hostPort = if (atIndex >= 0) authority.substring(atIndex + 1) else authority
            val host = if (hostPort.startsWith("[")) {
                val close = hostPort.indexOf(']')
                if (close > 0) hostPort.substring(0, close + 1) else hostPort
            } else {
                val colon = hostPort.indexOf(':')
                if (colon >= 0) hostPort.substring(0, colon) else hostPort
            }.trim()
            return if (host.isEmpty()) "$scheme://[redacted]" else "$scheme://$host/[redacted]"
        }

        private fun sanitizeOneLine(value: String): String {
            return sanitize(value)
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replace('\t', ' ')
                .trim()
        }

        private fun serializeLogLine(event: DiagnosticEvent): String {
            val cat = sanitizeOneLine(event.category)
            val code = sanitizeOneLine(event.code)
            val detail = sanitizeOneLine(event.detail)
            return "${event.timestampMs}\t$cat\t$code\t$detail"
        }

        private fun parseLogLine(line: String): DiagnosticEvent? {
            if (line.isBlank()) return null
            val parts = line.split('\t', limit = 4)
            if (parts.size < 3) return null
            val ts = parts[0].toLongOrNull() ?: return null
            val category = sanitizeOneLine(parts[1])
            val code = sanitizeOneLine(parts[2])
            val detail = if (parts.size >= 4) sanitizeOneLine(parts[3]) else ""
            return DiagnosticEvent(
                timestampMs = ts,
                category = category,
                code = code,
                detail = detail,
            )
        }

        private fun truncateUtf8(input: String, maxBytes: Int): String {
            if (maxBytes <= 0) return ""
            var end = input.length
            while (end > 0 && input.substring(0, end).toByteArray(Charsets.UTF_8).size > maxBytes) {
                end--
            }
            return input.substring(0, end)
        }
    }
}
