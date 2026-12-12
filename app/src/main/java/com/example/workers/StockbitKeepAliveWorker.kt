package com.example.workers

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.SahamBotApplication
import com.example.data.local.DataSourceMode
import com.example.data.local.StockbitJwtHelper
import com.example.data.local.UserSettings
import com.example.data.repository.StockbitKeepAliveOutcome
import com.example.notifications.PriceAlertNotifier
import com.example.security.ProductionDiagnostics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

enum class StockbitKeepAliveAction {
    SKIP_NOT_CONFIGURED,
    SKIP_COOLDOWN,
    SKIP_FRESH,
    NOTIFY_REFRESH_EXPIRED,
    REFRESH_NOW
}

data class StockbitKeepAliveEvaluation(
    val action: StockbitKeepAliveAction,
    val reason: String,
    val accessRemainingMinutes: Long? = null,
    val refreshRemainingMinutes: Long? = null
)

data class StockbitKeepAliveSnapshot(
    val lastRunMillis: Long?,
    val lastRunLabel: String,
    val lastOutcomeLabel: String
)

/**
 * Pure decision policy for background Stockbit JWT keep-alive.
 *
 * Refreshes proactively when:
 * - Access token is missing, unreadable, expired, or has <= 6 hours left; OR
 * - Refresh token has <= 48 hours left (to rotate/extend before the 7-day expiry).
 *
 * Enforces cooldowns (6h normal, 12h after terminal TOKEN_EXPIRED) to prevent
 * unnecessary wake-ups on Fly.io or Stockbit rate-limit pressure when Stockbit
 * returns a fixed-expiry refresh token.
 */
object StockbitKeepAlivePolicy {
    const val ACCESS_REFRESH_THRESHOLD_MIN = 6L * 60L
    const val REFRESH_PROACTIVE_THRESHOLD_MIN = 48L * 60L
    const val NORMAL_COOLDOWN_MS = 6L * 60L * 60L * 1000L
    const val TERMINAL_ERROR_COOLDOWN_MS = 12L * 60L * 60L * 1000L

    fun evaluate(
        dataSourceMode: DataSourceMode,
        baseUrl: String,
        accessToken: String,
        refreshToken: String,
        lastAttemptMs: Long = 0L,
        lastWasTerminalError: Boolean = false,
        forceCheck: Boolean = false,
        nowMillis: Long = System.currentTimeMillis()
    ): StockbitKeepAliveEvaluation {
        if (dataSourceMode != DataSourceMode.SAHAM_BOT_SERVER ||
            baseUrl.isBlank() ||
            refreshToken.isBlank()
        ) {
            return StockbitKeepAliveEvaluation(
                action = StockbitKeepAliveAction.SKIP_NOT_CONFIGURED,
                reason = "not_configured"
            )
        }

        val nowEpochSec = nowMillis / 1000L
        val refreshRem = StockbitJwtHelper.remainingMinutes(refreshToken, nowEpochSec)
        val accessRem = StockbitJwtHelper.remainingMinutes(accessToken, nowEpochSec)

        if (refreshRem != null && refreshRem <= 0L) {
            return StockbitKeepAliveEvaluation(
                action = StockbitKeepAliveAction.NOTIFY_REFRESH_EXPIRED,
                reason = "refresh_expired_locally",
                accessRemainingMinutes = accessRem,
                refreshRemainingMinutes = refreshRem
            )
        }

        if (!forceCheck && lastAttemptMs > 0L) {
            val elapsedMs = (nowMillis - lastAttemptMs).coerceAtLeast(0L)
            val cooldownMs = if (lastWasTerminalError) {
                TERMINAL_ERROR_COOLDOWN_MS
            } else {
                NORMAL_COOLDOWN_MS
            }
            if (elapsedMs < cooldownMs) {
                return StockbitKeepAliveEvaluation(
                    action = StockbitKeepAliveAction.SKIP_COOLDOWN,
                    reason = if (lastWasTerminalError) "terminal_error_cooldown" else "recent_attempt_cooldown",
                    accessRemainingMinutes = accessRem,
                    refreshRemainingMinutes = refreshRem
                )
            }
        }

        if (accessToken.isBlank() || accessRem == null || accessRem <= ACCESS_REFRESH_THRESHOLD_MIN) {
            return StockbitKeepAliveEvaluation(
                action = StockbitKeepAliveAction.REFRESH_NOW,
                reason = "access_expiring_or_missing",
                accessRemainingMinutes = accessRem,
                refreshRemainingMinutes = refreshRem
            )
        }

        if (refreshRem != null && refreshRem <= REFRESH_PROACTIVE_THRESHOLD_MIN) {
            return StockbitKeepAliveEvaluation(
                action = StockbitKeepAliveAction.REFRESH_NOW,
                reason = "refresh_expiring_soon",
                accessRemainingMinutes = accessRem,
                refreshRemainingMinutes = refreshRem
            )
        }

        return StockbitKeepAliveEvaluation(
            action = StockbitKeepAliveAction.SKIP_FRESH,
            reason = "tokens_fresh",
            accessRemainingMinutes = accessRem,
            refreshRemainingMinutes = refreshRem
        )
    }
}

/**
 * Play-Policy-compliant periodic background worker (runs every 6 hours with NetworkType.CONNECTED)
 * that keeps the user's Stockbit session alive even on weekends/holidays or when stock details
 * are not opened for several days.
 */
class StockbitKeepAliveWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SahamBotApplication ?: return Result.success()
        return try {
            when (app.repository.keepAliveStockbitSessionIfNeeded(forceCheck = false)) {
                StockbitKeepAliveOutcome.TRANSIENT_ERROR -> {
                    if (runAttemptCount < 2) Result.retry() else Result.success()
                }
                else -> Result.success()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            ProductionDiagnostics.recordNonFatal(
                "StockbitKeepAliveWorker",
                t.message ?: "Error tak terduga saat keep-alive Stockbit",
                t
            )
            if (runAttemptCount < 2) Result.retry() else Result.success()
        }
    }
}

object StockbitKeepAliveScheduler {
    private const val UNIQUE_PERIODIC_WORK = "sahambot_stockbit_session_keepalive"
    private const val PREFS_NAME = "sahambot_stockbit_keepalive"
    private const val KEY_LAST_ATTEMPT_MS = "last_attempt_ms"
    private const val KEY_LAST_TERMINAL_ERROR = "last_terminal_error"
    private const val KEY_LAST_OUTCOME = "last_outcome"
    private const val KEY_LAST_EXPIRY_NOTIFIED_DAY = "last_expiry_notified_day_wib"
    private const val NOTIFICATION_ID_STOCKBIT_EXPIRED = 99_610

    fun syncSchedule(context: Context, settings: UserSettings?) {
        val enabled = settings != null &&
            settings.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER &&
            settings.baseUrl.isNotBlank() &&
            settings.stockbitRefreshToken.isNotBlank()
        syncSchedule(context, enabled)
    }

    fun syncSchedule(context: Context, enabled: Boolean) {
        runCatching {
            val wm = WorkManager.getInstance(context.applicationContext)
            if (enabled) {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val request = PeriodicWorkRequestBuilder<StockbitKeepAliveWorker>(
                    repeatInterval = 6L,
                    repeatIntervalTimeUnit = TimeUnit.HOURS
                )
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.MINUTES)
                    .build()
                wm.enqueueUniquePeriodicWork(
                    UNIQUE_PERIODIC_WORK,
                    ExistingPeriodicWorkPolicy.KEEP,
                    request
                )
            } else {
                wm.cancelUniqueWork(UNIQUE_PERIODIC_WORK)
            }
        }
    }

    internal fun getLastAttemptState(context: Context): Pair<Long, Boolean> = runCatching {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ts = prefs.getLong(KEY_LAST_ATTEMPT_MS, 0L)
        val term = prefs.getBoolean(KEY_LAST_TERMINAL_ERROR, false)
        ts to term
    }.getOrDefault(0L to false)

    internal fun recordAttempt(
        context: Context,
        outcomeLabel: String,
        isTerminalError: Boolean,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putLong(KEY_LAST_ATTEMPT_MS, nowMillis)
                .putBoolean(KEY_LAST_TERMINAL_ERROR, isTerminalError)
                .putString(KEY_LAST_OUTCOME, outcomeLabel)
                .apply()
        }
    }

    fun resetCooldown(context: Context) {
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .remove(KEY_LAST_ATTEMPT_MS)
                .remove(KEY_LAST_TERMINAL_ERROR)
                .remove(KEY_LAST_EXPIRY_NOTIFIED_DAY)
                .apply()
        }
    }

    internal fun maybeNotifySessionExpiredOncePerDay(
        context: Context,
        title: String,
        body: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        runCatching {
            val dayWib = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Jakarta")
            }.format(Date(nowMillis))
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            if (prefs.getString(KEY_LAST_EXPIRY_NOTIFIED_DAY, null) == dayWib) {
                return@runCatching
            }
            PriceAlertNotifier.ensureChannel(context)
            if (PriceAlertNotifier.hasNotificationPermission(context)) {
                PriceAlertNotifier.notifyScheduledReport(
                    context = context,
                    notificationId = NOTIFICATION_ID_STOCKBIT_EXPIRED,
                    title = title,
                    body = body,
                    targetTab = PriceAlertNotifier.TARGET_TAB_RESEARCH
                )
                prefs.edit().putString(KEY_LAST_EXPIRY_NOTIFIED_DAY, dayWib).apply()
            }
        }
    }

    fun getSnapshot(context: Context): StockbitKeepAliveSnapshot = runCatching {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val ts = prefs.getLong(KEY_LAST_ATTEMPT_MS, 0L).takeIf { it > 0L }
        val outcome = prefs.getString(KEY_LAST_OUTCOME, null) ?: "Belum pernah refresh otomatis"
        val label = if (ts != null) {
            val fmt = SimpleDateFormat("dd MMM HH:mm 'WIB'", Locale.forLanguageTag("id-ID")).apply {
                timeZone = TimeZone.getTimeZone("Asia/Jakarta")
            }
            fmt.format(Date(ts))
        } else {
            "—"
        }
        StockbitKeepAliveSnapshot(
            lastRunMillis = ts,
            lastRunLabel = label,
            lastOutcomeLabel = outcome
        )
    }.getOrDefault(
        StockbitKeepAliveSnapshot(
            lastRunMillis = null,
            lastRunLabel = "—",
            lastOutcomeLabel = "Belum pernah refresh otomatis"
        )
    )
}
