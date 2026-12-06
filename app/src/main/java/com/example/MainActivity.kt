package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ai.configureAppCheck
import com.example.notifications.PriceAlertNotifier
import com.example.ui.SahamBotApp
import com.example.ui.theme.SahamBotTheme
import com.example.ui.theme.resolveDarkTheme
import com.example.ui.viewmodel.BacktestViewModel
import com.example.ui.viewmodel.PortfolioSettingsViewModel
import com.example.ui.viewmodel.SahamBotViewModelFactory
import com.example.ui.viewmodel.ScreenerDetailViewModel
import com.example.ui.viewmodel.SevenLayerViewModel

class MainActivity : ComponentActivity() {
    private val alertTickerState = mutableStateOf<String?>(null)
    private val targetTabState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        parseNotificationIntent(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        val app = application as SahamBotApplication
        val factory = SahamBotViewModelFactory(
            repository = app.repository,
            geminiAnalyzer = app.geminiAnalyzer,
            sevenLayerCoordinator = app.sevenLayerCoordinator,
            settingsDataStore = app.settingsDataStore,
            appContext = app.applicationContext
        )

        setContent {
            val screenerDetailVm: ScreenerDetailViewModel = viewModel(factory = factory)
            val portfolioSettingsVm: PortfolioSettingsViewModel = viewModel(factory = factory)
            val backtestVm: BacktestViewModel = viewModel(factory = factory)
            val sevenLayerVm: SevenLayerViewModel = viewModel(factory = factory)

            val userSettings by portfolioSettingsVm.settingsFlow.collectAsStateWithLifecycle()
            val isDark = resolveDarkTheme(userSettings.themeMode)
            val useDarkStatusBarBackground = androidx.compose.runtime.remember { mutableStateOf(true) }

            DisposableEffect(isDark, useDarkStatusBarBackground.value) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark || useDarkStatusBarBackground.value) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
                onDispose {}
            }

            SahamBotTheme(themeMode = userSettings.themeMode) {
                SahamBotApp(
                    screenerDetailViewModel = screenerDetailVm,
                    portfolioSettingsViewModel = portfolioSettingsVm,
                    backtestViewModel = backtestVm,
                    sevenLayerViewModel = sevenLayerVm,
                    initialAlertTicker = alertTickerState.value,
                    onInitialAlertTickerConsumed = { alertTickerState.value = null },
                    onStatusBarOnColoredHeader = { onColored ->
                        useDarkStatusBarBackground.value = onColored
                    },
                    initialTargetTab = targetTabState.value,
                    onInitialTargetTabConsumed = { targetTabState.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        parseNotificationIntent(intent)
    }

    private fun parseNotificationIntent(intent: Intent?) {
        if (intent == null) return
        val rawTicker = intent.getStringExtra(PriceAlertNotifier.EXTRA_ALERT_TICKER)
            ?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra("ticker")?.takeIf { it.isNotBlank() }
        if (!rawTicker.isNullOrBlank()) {
            alertTickerState.value = rawTicker.trim().uppercase().removeSuffix(".JK")
        }

        val explicitTab = intent.getStringExtra(PriceAlertNotifier.EXTRA_TARGET_TAB)
            ?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra("target_tab")?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra("targetTab")?.takeIf { it.isNotBlank() }
        val fcmType = intent.getStringExtra("type")?.trim()?.lowercase()
        val resolvedTab = explicitTab ?: when (fcmType) {
            "morning_brief" -> PriceAlertNotifier.TARGET_TAB_MARKET
            "closing_brief", "report" -> PriceAlertNotifier.TARGET_TAB_RESEARCH
            "portfolio", "sl_tp_breach" -> PriceAlertNotifier.TARGET_TAB_PORTFOLIO
            else -> null
        }
        if (!resolvedTab.isNullOrBlank()) {
            targetTabState.value = resolvedTab.trim().uppercase()
        }
    }
}
