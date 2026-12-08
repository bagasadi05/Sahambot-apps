package com.example.workers

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.SahamBotApplication
import com.example.data.local.UserSettings
import com.example.data.repository.RepoResult
import com.example.data.repository.ScreenerFetchEvent
import com.example.domain.LayakAlarmEvaluator
import com.example.notifications.PriceAlertNotifier
import com.example.security.ProductionDiagnostics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Android 14-16 (targetSdk 36) compliant Foreground Service (foregroundServiceType="dataSync")
 * for live IDX market-hours signal monitoring (Mon-Fri 08:45-16:15 WIB).
 *
 * - Polls screener every 15 minutes ONLY during IDX trading window.
 * - Sleeps with zero network calls outside market hours to protect battery and server credits.
 * - Catches ForegroundServiceStartNotAllowedException / SecurityException / IllegalStateException safely.
 * - Overrides onTimeout(startId, fgsType) for Android 15+ dataSync quota compliance, stopping cleanly
 *   and ensuring WorkManager remains scheduled as fallback.
 */
class LiveSignalMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var monitorJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopMonitorAndSelf()
            return START_NOT_STICKY
        }

        val initialStatus = if (LayakAlarmEvaluator.isIdxLiveMonitorWindowWib()) {
            "Memantau sinyal LAYAK BEI (interval 15 menit)..."
        } else {
            "Siaga di luar jam bursa (aktif otomatis 08:45 WIB)"
        }
        val initialNotification = PriceAlertNotifier.buildLiveMonitorNotification(
            context = this,
            statusText = initialStatus
        )

        val startedForeground = startForegroundSafely(initialNotification)
        if (!startedForeground) {
            running.set(false)
            stopSelf()
            return START_NOT_STICKY
        }

        running.set(true)
        if (monitorJob?.isActive != true) {
            monitorJob = serviceScope.launch {
                runMonitorLoop()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        ProductionDiagnostics.recordNonFatal(
            "LiveSignalMonitorService",
            "dataSync FGS reached OS timeout; handing off to WorkManager",
            null
        )
        runCatching {
            PriceAlertWorkScheduler.schedulePeriodic(applicationContext)
        }
        stopMonitorAndSelf()
    }

    override fun onDestroy() {
        running.set(false)
        monitorJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startForegroundSafely(notification: android.app.Notification): Boolean {
        return try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                PriceAlertNotifier.LIVE_MONITOR_NOTIFICATION_ID,
                notification,
                fgsType
            )
            true
        } catch (e: Throwable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                ProductionDiagnostics.recordNonFatal(
                    "LiveSignalMonitorService",
                    "ForegroundServiceStartNotAllowedException on startForeground",
                    e
                )
            } else if (e is SecurityException || e is IllegalStateException) {
                ProductionDiagnostics.recordNonFatal(
                    "LiveSignalMonitorService",
                    "FGS start blocked: ${e.javaClass.simpleName}",
                    e
                )
            } else {
                ProductionDiagnostics.recordNonFatal(
                    "LiveSignalMonitorService",
                    "Unexpected FGS start failure: ${e.message}",
                    e
                )
            }
            false
        }
    }

    private fun stopMonitorAndSelf() {
        running.set(false)
        monitorJob?.cancel()
        runCatching {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private suspend fun runMonitorLoop() {
        val app = applicationContext as? SahamBotApplication
        if (app == null) {
            stopMonitorAndSelf()
            return
        }

        while (serviceScope.isActive) {
            val settings = try {
                app.settingsDataStore.settingsFlow.first()
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                ProductionDiagnostics.recordNonFatal("LiveSignalMonitorService", "Failed reading settings", t)
                null
            }

            if (settings != null && !settings.liveMonitorServiceEnabled) {
                stopMonitorAndSelf()
                return
            }

            if (LayakAlarmEvaluator.isIdxLiveMonitorWindowWib()) {
                if (settings != null) {
                    runScreenerPollPass(app, settings)
                }
                delay(POLL_INTERVAL_MS)
            } else {
                // Zero network calls outside IDX trading hours (08:45-16:15 WIB, Mon-Fri)
                updateOngoingNotification(
                    statusText = "Siaga di luar jam bursa (lanjut 08:45 WIB)",
                    subText = "Hemat baterai & kuota"
                )
                val waitMs = LayakAlarmEvaluator.millisUntilNextMonitorWindowWib()
                    .coerceIn(MIN_OFF_HOURS_SLEEP_MS, MAX_OFF_HOURS_SLEEP_MS)
                delay(waitMs)
            }
        }
    }

    private suspend fun runScreenerPollPass(
        app: SahamBotApplication,
        settings: UserSettings
    ) {
        updateOngoingNotification(
            statusText = "Memindai sinyal LAYAK BEI...",
            subText = if (settings.syariahOnlyDefault) "Filter Syariah" else "Semua Emiten"
        )
        try {
            var completedResult: RepoResult<com.example.data.remote.ScreenerResponse>? = null
            app.repository.fetchScreenerFlow(
                syariahOnly = settings.syariahOnlyDefault,
                signal = "ALL",
                query = "",
                forceRefresh = true
            ).collect { event ->
                if (event is ScreenerFetchEvent.Completed) {
                    completedResult = event.result
                }
            }

            val regimeResult = runCatching { app.repository.fetchRegime(false) }.getOrNull()
            val regimeData = (regimeResult as? RepoResult.Success)?.data
            val screenerData = (completedResult as? RepoResult.Success)?.data

            if (screenerData != null && settings.layakAlarmEnabled) {
                val previousLedger = app.settingsDataStore.getLayakAlarmLedgerJson()
                val evaluation = LayakAlarmEvaluator.evaluate(
                    items = screenerData.items,
                    regime = regimeData,
                    screenerRegime = screenerData.regime,
                    includeTactical = settings.layakAlarmIncludeTactical,
                    previousLedgerJson = previousLedger
                )
                app.settingsDataStore.saveLayakAlarmLedgerJson(evaluation.updatedLedgerJson)

                if (evaluation.newlyQualified.isNotEmpty()) {
                    val (title, body) = LayakAlarmEvaluator.buildAlarmNotificationContent(evaluation.newlyQualified)
                    val firstTicker = if (evaluation.newlyQualified.size == 1) {
                        evaluation.newlyQualified.first().ticker
                    } else {
                        null
                    }
                    val notificationId = LAYAK_ALARM_NOTIFICATION_BASE_ID +
                        ((System.currentTimeMillis() % 800L).toInt())
                    PriceAlertNotifier.notifyLayakSignalAlarm(
                        context = applicationContext,
                        notificationId = notificationId,
                        title = title,
                        body = body,
                        ticker = firstTicker,
                        insistent = settings.layakAlarmInsistent,
                        targetTab = PriceAlertNotifier.TARGET_TAB_SCREENER
                    )
                }

                updateOngoingNotification(
                    statusText = "Aktif • Cek terakhir ${formatCurrentTimeWib()} (${evaluation.totalQualifyingToday} kandidat)",
                    subText = "Interval 15 menit"
                )
            } else {
                updateOngoingNotification(
                    statusText = "Aktif • Cek terakhir ${formatCurrentTimeWib()}",
                    subText = "Menunggu pembaruan berikutnya"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            ProductionDiagnostics.recordNonFatal(
                "LiveSignalMonitorService",
                t.message ?: "Error saat polling screener live",
                t
            )
            updateOngoingNotification(
                statusText = "Gangguan jaringan • Coba lagi 15 menit",
                subText = "Terakhir ${formatCurrentTimeWib()}"
            )
        }
    }

    private fun updateOngoingNotification(statusText: String, subText: String? = null) {
        if (!PriceAlertNotifier.hasNotificationPermission(this)) return
        val notification = PriceAlertNotifier.buildLiveMonitorNotification(
            context = this,
            statusText = statusText,
            subText = subText
        )
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(PriceAlertNotifier.LIVE_MONITOR_NOTIFICATION_ID, notification)
        }
    }

    private fun formatCurrentTimeWib(): String {
        val sdf = SimpleDateFormat("HH:mm 'WIB'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
        return sdf.format(Date())
    }

    companion object {
        const val ACTION_START = "com.example.workers.LiveSignalMonitorService.ACTION_START"
        const val ACTION_STOP = "com.example.workers.LiveSignalMonitorService.ACTION_STOP"

        private const val POLL_INTERVAL_MS = 15L * 60_000L
        private const val MIN_OFF_HOURS_SLEEP_MS = 60_000L
        private const val MAX_OFF_HOURS_SLEEP_MS = 30L * 60_000L
        private const val LAYAK_ALARM_NOTIFICATION_BASE_ID = 99_200

        private val running = AtomicBoolean(false)

        fun isRunning(): Boolean = running.get()

        fun createStopIntent(context: Context): Intent {
            return Intent(context.applicationContext, LiveSignalMonitorService::class.java).apply {
                action = ACTION_STOP
            }
        }

        fun startSafely(context: Context): Boolean {
            val appContext = context.applicationContext
            val intent = Intent(appContext, LiveSignalMonitorService::class.java).apply {
                action = ACTION_START
            }
            return try {
                ContextCompat.startForegroundService(appContext, intent)
                true
            } catch (e: Throwable) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException
                ) {
                    ProductionDiagnostics.recordNonFatal(
                        "LiveSignalMonitorService",
                        "OS blocked startForegroundService (ForegroundServiceStartNotAllowedException)",
                        e
                    )
                } else if (e is SecurityException || e is IllegalStateException) {
                    ProductionDiagnostics.recordNonFatal(
                        "LiveSignalMonitorService",
                        "OS blocked startForegroundService (${e.javaClass.simpleName})",
                        e
                    )
                } else {
                    ProductionDiagnostics.recordNonFatal(
                        "LiveSignalMonitorService",
                        "Failed to start LiveSignalMonitorService: ${e.message}",
                        e
                    )
                }
                running.set(false)
                false
            }
        }

        fun stopSafely(context: Context) {
            running.set(false)
            val appContext = context.applicationContext
            runCatching {
                appContext.stopService(Intent(appContext, LiveSignalMonitorService::class.java))
            }
        }
    }
}
