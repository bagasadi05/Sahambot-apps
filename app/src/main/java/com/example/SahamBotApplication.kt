package com.example

import android.app.Application
import com.example.ai.GeminiStockAnalyzer
import com.example.data.cloud.CloudSyncRepository
import com.example.data.local.DataSourceMode
import com.example.data.local.SahamBotDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.remote.DynamicServerClient
import com.example.data.repository.SevenLayerCoordinator
import com.example.data.repository.StockRepository
import com.example.domain.IdxSyariahUniverse
import com.example.notifications.PriceAlertNotifier
import com.example.notifications.SahamBotMessagingService
import com.example.security.ProductionDiagnostics
import com.example.widget.SahamBotWidgetProvider
import com.example.workers.MarketAutomationScheduler
import com.example.workers.PriceAlertWorkScheduler
import com.example.workers.StockbitKeepAliveScheduler
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class SahamBotApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: SahamBotDatabase by lazy { SahamBotDatabase.getInstance(this) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(this) }
    val geminiAnalyzer: GeminiStockAnalyzer by lazy { GeminiStockAnalyzer() }
    val cloudSyncRepository: CloudSyncRepository? by lazy {
        runCatching {
            if (FirebaseApp.getApps(this).isEmpty()) {
                FirebaseApp.initializeApp(this)
            }
            if (FirebaseApp.getApps(this).isNotEmpty()) {
                CloudSyncRepository(this)
            } else {
                null
            }
        }.getOrNull()
    }
    val sevenLayerCoordinator: SevenLayerCoordinator by lazy {
        SevenLayerCoordinator(
            signalHistoryDao = database.signalHistoryDao(),
            alertStatusLogDao = database.alertStatusLogDao(),
            dividendDao = database.dividendDao()
        )
    }
    val repository: StockRepository by lazy {
        StockRepository(
            context = this,
            settingsDataStore = settingsDataStore,
            watchlistDao = database.watchlistDao(),
            portfolioDao = database.portfolioDao(),
            realizedTradeDao = database.realizedTradeDao(),
            dividendDao = database.dividendDao(),
            syariahOverrideDao = database.syariahOverrideDao(),
            cacheDao = database.cacheDao(),
            backtestDao = database.backtestDao(),
            priceAlertDao = database.priceAlertDao(),
            cloudSyncRepository = cloudSyncRepository
        )
    }

    override fun onCreate() {
        super.onCreate()
        ProductionDiagnostics.install(this)
        PriceAlertNotifier.ensureChannel(this)
        DynamicServerClient.configureFirebaseTokenProviders(
            idTokenProvider = {
                runCatching {
                    if (FirebaseApp.getApps(this).isEmpty()) return@runCatching null
                    val user = FirebaseAuth.getInstance().currentUser ?: return@runCatching null
                    Tasks.await(user.getIdToken(false), 1500L, TimeUnit.MILLISECONDS)?.token
                }.getOrNull()
            },
            appCheckTokenProvider = {
                runCatching {
                    if (FirebaseApp.getApps(this).isEmpty()) return@runCatching null
                    Tasks.await(
                        FirebaseAppCheck.getInstance().getAppCheckToken(false),
                        1500L,
                        TimeUnit.MILLISECONDS
                    )?.token
                }.getOrNull()
            }
        )
        appScope.launch {
            runCatching {
                val overrides = database.syariahOverrideDao().getAllOnce()
                IdxSyariahUniverse.applyOverrides(overrides.associate { it.ticker to it.isSyariah })
            }
            runCatching { settingsDataStore.migratePlaintextCredentialsIfNeeded() }
            val settings = runCatching { settingsDataStore.settingsFlow.first() }.getOrNull()
            if (settings != null) {
                DynamicServerClient.configureFailover(settings.backupBaseUrl, settings.backupApiKey)
            }
            PriceAlertWorkScheduler.syncSchedule(
                context = this@SahamBotApplication,
                enabled = settings?.backgroundAlertsEnabled ?: true
            )
            MarketAutomationScheduler.syncAll(
                context = this@SahamBotApplication,
                morningEnabled = settings?.autoMorningReportEnabled ?: true,
                closingEnabled = settings?.autoClosingReportEnabled ?: true,
                dividendReminderEnabled = settings?.dividendExDateReminderEnabled ?: true
            )
            StockbitKeepAliveScheduler.syncSchedule(
                context = this@SahamBotApplication,
                settings = settings
            )
            SahamBotWidgetProvider.requestUpdate(this@SahamBotApplication)
            if (settings?.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER &&
                settings.baseUrl.isNotBlank()
            ) {
                launch(Dispatchers.IO) {
                    runCatching {
                        SahamBotMessagingService.syncCurrentTokenToServer(this@SahamBotApplication)
                    }
                }
                if (settings.stockbitRefreshToken.isNotBlank()) {
                    launch(Dispatchers.IO) {
                        runCatching {
                            repository.keepAliveStockbitSessionIfNeeded(forceCheck = false)
                        }
                    }
                }
            }
        }
    }
}
