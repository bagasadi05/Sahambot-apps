package com.example.workers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.SahamBotApplication
import com.example.data.local.SettingsDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Android 14-16 (API 34-36) compliant boot receiver.
 *
 * IMPORTANT: NEVER starts LiveSignalMonitorService (foregroundServiceType="dataSync") from
 * BOOT_COMPLETED / MY_PACKAGE_REPLACED, as Android 15+ strictly restricts starting dataSync
 * foreground services from boot broadcasts. Instead, it safely re-enqueues WorkManager jobs
 * (PriceAlertWorkScheduler & MarketAutomationScheduler) based on persisted user preferences.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val dataStore = (appContext as? SahamBotApplication)?.settingsDataStore
                    ?: SettingsDataStore(appContext)
                val settings = withTimeoutOrNull(5_000L) {
                    runCatching { dataStore.settingsFlow.first() }.getOrNull()
                }

                runCatching {
                    PriceAlertWorkScheduler.syncSchedule(
                        context = appContext,
                        enabled = settings?.backgroundAlertsEnabled ?: true
                    )
                }
                runCatching {
                    MarketAutomationScheduler.syncAll(
                        context = appContext,
                        morningEnabled = settings?.autoMorningReportEnabled ?: true,
                        closingEnabled = settings?.autoClosingReportEnabled ?: true,
                        dividendReminderEnabled = settings?.dividendExDateReminderEnabled ?: true
                    )
                }
                runCatching {
                    StockbitKeepAliveScheduler.syncSchedule(
                        context = appContext,
                        settings = settings
                    )
                }
            } finally {
                runCatching { pendingResult.finish() }
            }
        }
    }
}
