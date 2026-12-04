package com.example.security

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.BuildConfig
import com.example.ai.AppCheckStatus
import com.example.data.remote.MarketDataHealthSnapshot
import com.example.workers.WorkerHealthSnapshot
import com.google.firebase.crashlytics.FirebaseCrashlytics
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import org.json.JSONArray
import org.json.JSONObject

data class DiagnosticEvent(
    val timestampWib: String,
    val level: String, // "CRASH" or "ERROR" or "WARN"
    val category: String,
    val message: String,
    val stackPreview: String = ""
)

object DiagnosticSanitizer {
    private val bearerRegex = Regex("(?i)(bearer\\s+)[a-zA-Z0-9._\\-+/=]+")
    private val keyParamRegex = Regex("(?i)(api[_-]?key|x-api-key|token|crumb|secret|password|auth)\\s*[:=]\\s*[^\\s&,;\"']+")
    private val urlRegex = Regex("https?://[^\\s\"'<>]+")
    private val emailRegex = Regex("[a-zA-Z0-9._%+\\-]+@[a-zA-Z0-9.\\-]+\\.[a-zA-Z]{2,}")

    fun sanitize(raw: String, maxLen: Int = 420): String {
        if (raw.isBlank()) return ""
        var cleaned = raw.trim()
        cleaned = bearerRegex.replace(cleaned, "$1[REDACTED]")
        cleaned = keyParamRegex.replace(cleaned) { match ->
            val keyName = match.groupValues.getOrNull(1).orEmpty()
            "$keyName=[REDACTED]"
        }
        cleaned = urlRegex.replace(cleaned, "[URL_REDACTED]")
        cleaned = emailRegex.replace(cleaned, "[EMAIL_REDACTED]")
        return if (cleaned.length > maxLen) cleaned.take(maxLen - 3) + "..." else cleaned
    }
}

/**
 * Privacy-safe local crash & non-fatal diagnostic telemetry store with Firebase Crashlytics integration.
 * Captures uncaught exceptions and runtime failures on-device with automatic PII/secret redaction
 * and mirrors sanitized breadcrumbs, custom keys, and non-fatal exceptions to Firebase Crashlytics
 * whenever FirebaseApp is initialized (safely no-oping in Robolectric/JVM unit tests).
 */
object ProductionDiagnostics {
    private const val TAG = "SahamBotDiag"
    private const val MAX_EVENTS = 25
    private const val DIR_NAME = "diagnostics"
    private const val FILE_NAME = "events.json"

    private const val KEY_DATA_SOURCE_MODE = "data_source_mode"
    private const val KEY_EXPERIENCE_MODE = "experience_mode"
    private const val KEY_APP_VERSION = "app_version"

    private val lock = Any()
    private val memoryEvents = ArrayDeque<DiagnosticEvent>(MAX_EVENTS)
    @Volatile
    private var logFile: File? = null
    @Volatile
    private var installed = false
    @Volatile
    private var lastDataSourceMode: String = "UNSET"
    @Volatile
    private var lastExperienceMode: String = "UNSET"

    private fun nowWib(): String {
        val sdf = SimpleDateFormat("dd MMM HH:mm:ss 'WIB'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        return sdf.format(Date())
    }

    private fun crashlyticsOrNull(): FirebaseCrashlytics? =
        runCatching { FirebaseCrashlytics.getInstance() }.getOrNull()

    fun isCrashlyticsActive(): Boolean = crashlyticsOrNull() != null

    fun install(context: Context) {
        if (installed) return
        synchronized(lock) {
            if (installed) return
            val dir = File(context.applicationContext.filesDir, DIR_NAME).apply { mkdirs() }
            val file = File(dir, FILE_NAME)
            logFile = file
            loadFromDiskLocked(file)

            runCatching {
                crashlyticsOrNull()?.let { crashlytics ->
                    crashlytics.setCustomKey(KEY_APP_VERSION, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    crashlytics.setCustomKey(KEY_DATA_SOURCE_MODE, lastDataSourceMode)
                    crashlytics.setCustomKey(KEY_EXPERIENCE_MODE, lastExperienceMode)
                    crashlytics.log("[App] ProductionDiagnostics installed v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                }
            }

            val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                runCatching {
                    recordInternal(
                        level = "CRASH",
                        category = "Uncaught/${thread.name}",
                        message = throwable.message ?: throwable.javaClass.simpleName,
                        throwable = throwable,
                        persistSynchronously = true
                    )
                }
                previousHandler?.uncaughtException(thread, throwable)
            }
            installed = true
        }
    }

    fun setCustomKeys(
        dataSourceMode: String? = null,
        experienceMode: String? = null,
        appVersion: String = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})"
    ) {
        val safeVersion = DiagnosticSanitizer.sanitize(appVersion, 64)
        val safeDataSource = dataSourceMode?.let { DiagnosticSanitizer.sanitize(it, 64) }
        val safeExperience = experienceMode?.let { DiagnosticSanitizer.sanitize(it, 64) }

        if (safeDataSource != null) lastDataSourceMode = safeDataSource
        if (safeExperience != null) lastExperienceMode = safeExperience

        runCatching {
            crashlyticsOrNull()?.let { crashlytics ->
                crashlytics.setCustomKey(KEY_APP_VERSION, safeVersion)
                if (safeDataSource != null) {
                    crashlytics.setCustomKey(KEY_DATA_SOURCE_MODE, safeDataSource)
                }
                if (safeExperience != null) {
                    crashlytics.setCustomKey(KEY_EXPERIENCE_MODE, safeExperience)
                }
            }
        }
    }

    fun logBreadcrumb(category: String, message: String) {
        val safeCategory = DiagnosticSanitizer.sanitize(category, 48)
        val safeMessage = DiagnosticSanitizer.sanitize(message, 260)
        runCatching {
            crashlyticsOrNull()?.log("[$safeCategory] $safeMessage")
        }
    }

    fun recordNonFatal(
        category: String,
        message: String,
        throwable: Throwable? = null,
        level: String = "ERROR"
    ) {
        if (BuildConfig.DEBUG) {
            if (throwable != null) {
                Log.w(TAG, "[$category] $message", throwable)
            } else {
                Log.w(TAG, "[$category] $message")
            }
        }
        recordInternal(
            level = level,
            category = category,
            message = message,
            throwable = throwable,
            persistSynchronously = true
        )
    }

    private fun recordInternal(
        level: String,
        category: String,
        message: String,
        throwable: Throwable?,
        persistSynchronously: Boolean
    ) {
        val stack = throwable?.stackTrace?.take(4)?.joinToString(" <- ") { frame ->
            "${frame.className.substringAfterLast('.')}.${frame.methodName}:${frame.lineNumber}"
        }.orEmpty()

        val event = DiagnosticEvent(
            timestampWib = nowWib(),
            level = level,
            category = DiagnosticSanitizer.sanitize(category, 48),
            message = DiagnosticSanitizer.sanitize(message, 260),
            stackPreview = DiagnosticSanitizer.sanitize(stack, 220)
        )

        synchronized(lock) {
            if (memoryEvents.size >= MAX_EVENTS) {
                memoryEvents.removeFirst()
            }
            memoryEvents.addLast(event)
            if (persistSynchronously) {
                logFile?.let { saveToDiskLocked(it) }
            }
        }

        runCatching {
            crashlyticsOrNull()?.let { crashlytics ->
                crashlytics.log("[${event.level}/${event.category}] ${event.message}")
                if (level != "CRASH") {
                    crashlytics.setCustomKey("last_non_fatal_category", event.category)
                    val recordedThrowable = if (throwable != null) {
                        sanitizeThrowable(throwable, event.category, event.message)
                    } else {
                        RuntimeException("[${event.category}] ${event.message}")
                    }
                    crashlytics.recordException(recordedThrowable)
                }
            }
        }
    }

    private fun sanitizeThrowable(
        throwable: Throwable,
        fallbackCategory: String,
        fallbackMessage: String
    ): Throwable {
        val typeName = throwable.javaClass.simpleName.ifBlank { "Exception" }
        val safeMsg = DiagnosticSanitizer.sanitize(throwable.message.orEmpty(), 420)
        val summary = if (safeMsg.isNotBlank()) {
            "[$fallbackCategory] $typeName: $safeMsg"
        } else {
            "[$fallbackCategory] $typeName: $fallbackMessage"
        }
        val sanitizedCause = throwable.cause?.let { cause ->
            val causeType = cause.javaClass.simpleName.ifBlank { "Throwable" }
            val causeMsg = DiagnosticSanitizer.sanitize(cause.message.orEmpty(), 260)
            RuntimeException(if (causeMsg.isNotBlank()) "$causeType: $causeMsg" else causeType).apply {
                stackTrace = cause.stackTrace
            }
        }
        return RuntimeException(summary, sanitizedCause).apply {
            stackTrace = throwable.stackTrace
        }
    }

    fun getRecentEvents(): List<DiagnosticEvent> = synchronized(lock) {
        memoryEvents.toList().reversed()
    }

    fun crashCount(): Int = synchronized(lock) {
        memoryEvents.count { it.level == "CRASH" }
    }

    fun clearLogs() = synchronized(lock) {
        memoryEvents.clear()
        runCatching { logFile?.delete() }
    }

    internal fun serializeEvents(events: List<DiagnosticEvent>): String {
        val arr = JSONArray()
        events.forEach { ev ->
            arr.put(
                JSONObject().apply {
                    put("ts", ev.timestampWib)
                    put("lvl", ev.level)
                    put("cat", ev.category)
                    put("msg", ev.message)
                    put("stk", ev.stackPreview)
                }
            )
        }
        return arr.toString()
    }

    internal fun deserializeEvents(rawJson: String): List<DiagnosticEvent> {
        if (rawJson.isBlank()) return emptyList()
        val arr = runCatching { JSONArray(rawJson) }.getOrNull() ?: return emptyList()
        val list = mutableListOf<DiagnosticEvent>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(
                DiagnosticEvent(
                    timestampWib = obj.optString("ts", ""),
                    level = obj.optString("lvl", "ERROR"),
                    category = obj.optString("cat", "App"),
                    message = obj.optString("msg", ""),
                    stackPreview = obj.optString("stk", "")
                )
            )
        }
        return list.takeLast(MAX_EVENTS)
    }

    private fun loadFromDiskLocked(file: File) {
        if (!file.exists()) return
        runCatching {
            val loaded = deserializeEvents(file.readText())
            memoryEvents.clear()
            loaded.forEach { memoryEvents.addLast(it) }
        }
    }

    private fun saveToDiskLocked(file: File) {
        runCatching {
            file.writeText(serializeEvents(memoryEvents.toList()))
        }
    }

    fun buildShareableReport(
        appCheckStatus: AppCheckStatus,
        marketHealth: MarketDataHealthSnapshot,
        workerHealth: WorkerHealthSnapshot
    ): String {
        val events = getRecentEvents()
        return buildString {
            appendLine("=== SahamBot IDX Diagnostic Report ===")
            appendLine("App Version : ${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})")
            appendLine("Build Type  : ${if (BuildConfig.DEBUG) "DEBUG" else "RELEASE"}")
            appendLine("Android API : ${Build.VERSION.SDK_INT} (${Build.MANUFACTURER} ${Build.MODEL})")
            appendLine("App Check   : ${appCheckStatus.modeLabel} (${if (appCheckStatus.isConfigured) "OK" else "BELUM AKTIF"})")
            appendLine("Crashlytics : ${if (isCrashlyticsActive()) "AKTIF (Firebase Crashlytics)" else "LOKAL SAJA"}")
            appendLine("Market Feed : ${marketHealth.circuitState.label} | Cache Hit ${marketHealth.cacheHitRatePct}% (${marketHealth.cacheHits}/${marketHealth.cacheHits + marketHealth.cacheMisses}) | Stale Fallback ${marketHealth.staleFallbacks}")
            appendLine("Alert Worker: ${workerHealth.lastOutcomeLabel} | Terakhir: ${workerHealth.lastRunLabel} | Hemat Baterai: ${if (workerHealth.isBatteryOptimized) "Dibatasi OS" else "Tidak Dibatasi"}")
            appendLine("Recent Logs : ${events.size} entri (${events.count { it.level == "CRASH" }} crash)")
            if (events.isNotEmpty()) {
                appendLine()
                events.take(10).forEach { ev ->
                    appendLine("[${ev.timestampWib}] ${ev.level}/${ev.category}: ${ev.message}")
                    if (ev.stackPreview.isNotBlank()) {
                        appendLine("  at ${ev.stackPreview}")
                    }
                }
            }
        }.trim()
    }
}
