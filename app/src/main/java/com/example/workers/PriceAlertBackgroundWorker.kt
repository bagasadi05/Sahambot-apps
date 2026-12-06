package com.example.workers

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.SahamBotApplication
import com.example.domain.IdxMarketHours
import com.example.security.ProductionDiagnostics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

data class WorkerHealthSnapshot(
    val lastRunMillis: Long?,
    val lastRunLabel: String,
    val lastOutcomeLabel: String,
    val isBatteryOptimized: Boolean
)

class PriceAlertBackgroundWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private inline fun <T> runSuspendCatching(block: () -> T): kotlin.Result<T> =
        try {
            kotlin.Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            kotlin.Result.failure(t)
        }

    override suspend fun doWork(): Result {
        val app = applicationContext as? SahamBotApplication ?: return Result.success()
        val forceCheck = inputData.getBoolean(KEY_FORCE_CHECK, false)

        val settings = runSuspendCatching { app.settingsDataStore.settingsFlow.first() }.getOrNull()
        if (!forceCheck && settings?.backgroundAlertsEnabled == false) {
            PriceAlertWorkScheduler.recordRun(applicationContext, "Nonaktif")
            return Result.success()
        }

        val onlyMarketHours = settings?.backgroundAlertsMarketHoursOnly ?: true
        if (!forceCheck && onlyMarketHours && !IdxMarketHours.isAlertMonitoringWindowWib()) {
            // Outside BEI trading hours (Mon-Fri 09:00-16:15 WIB): skip network call to save battery
            PriceAlertWorkScheduler.recordRun(applicationContext, "Di luar jam bursa")
            return Result.success()
        }

        val checkResult = runSuspendCatching { app.repository.checkAllActivePriceAlertsNow() }
            .getOrElse { err -> kotlin.Result.failure(err) }

        return if (checkResult.isSuccess) {
            PriceAlertWorkScheduler.recordRun(applicationContext, "Aktif & Normal")
            Result.success()
        } else {
            val err = checkResult.exceptionOrNull()
            if (err is CancellationException) throw err
            if (err != null) {
                ProductionDiagnostics.recordNonFatal("PriceAlertWorker", err.message ?: "Error jaringan saat cek alert", err)
            }
            // Retry with exponential backoff only on transient network errors
            if (runAttemptCount < 2) {
                PriceAlertWorkScheduler.recordRun(applicationContext, "Menjadwalkan Ulang")
                Result.retry()
            } else {
                PriceAlertWorkScheduler.recordRun(applicationContext, "Gagal Sementara")
                Result.success()
            }
        }
    }

    companion object {
        const val KEY_FORCE_CHECK = "force_check"
    }
}

object PriceAlertWorkScheduler {
    private const val UNIQUE_PERIODIC_WORK = "sahambot_idx_price_alert_monitor"
    private const val UNIQUE_IMMEDIATE_WORK = "sahambot_immediate_alert_check"
    private const val PREFS_HEALTH = "sahambot_worker_health"
    private const val KEY_LAST_RUN_MS = "last_run_ms"
    private const val KEY_LAST_OUTCOME = "last_outcome"

    fun syncSchedule(context: Context, enabled: Boolean) {
        if (enabled) {
            schedulePeriodic(context)
        } else {
            cancel(context)
        }
    }

    fun schedulePeriodic(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<PriceAlertBackgroundWorker>(
            repeatInterval = 15L,
            repeatIntervalTimeUnit = TimeUnit.MINUTES
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    fun triggerImmediateCheck(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<PriceAlertBackgroundWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1L, TimeUnit.MINUTES)
            .setInputData(workDataOf(PriceAlertBackgroundWorker.KEY_FORCE_CHECK to true))
            .build()

        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            UNIQUE_IMMEDIATE_WORK,
            ExistingWorkPolicy.REPLACE,
            request
        )
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_PERIODIC_WORK)
    }

    internal fun recordRun(context: Context, outcome: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_HEALTH, Context.MODE_PRIVATE)
        prefs.edit()
            .putLong(KEY_LAST_RUN_MS, System.currentTimeMillis())
            .putString(KEY_LAST_OUTCOME, outcome)
            .apply()
    }

    /**
     * Read-only battery optimization check (requires ZERO special permissions).
     */
    fun isBatteryOptimizationActive(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        return !pm.isIgnoringBatteryOptimizations(context.packageName)
    }

    /**
     * Play-Policy-compliant intent opening standard Android App Info settings where the user
     * can voluntarily adjust battery usage without requesting REQUEST_IGNORE_BATTERY_OPTIMIZATIONS.
     */
    fun openAppBatterySettingsIntent(context: Context): Intent {
        return Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    fun getWorkerHealth(context: Context): WorkerHealthSnapshot {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_HEALTH, Context.MODE_PRIVATE)
        val lastMs = prefs.getLong(KEY_LAST_RUN_MS, 0L).takeIf { it > 0L }
        val outcome = prefs.getString(KEY_LAST_OUTCOME, null) ?: "Terjadwal"
        val lastRunLabel = if (lastMs != null) {
            val sdf = SimpleDateFormat("dd MMM HH:mm 'WIB'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Jakarta")
            }
            sdf.format(Date(lastMs))
        } else {
            "Belum pernah berjalan"
        }
        return WorkerHealthSnapshot(
            lastRunMillis = lastMs,
            lastRunLabel = lastRunLabel,
            lastOutcomeLabel = outcome,
            isBatteryOptimized = isBatteryOptimizationActive(context)
        )
    }
}

