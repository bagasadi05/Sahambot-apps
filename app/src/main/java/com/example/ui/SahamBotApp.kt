package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.CandlestickChart
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.QueryStats
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.CandlestickChart
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.BuyPackageSubTab
import com.example.ui.components.CompareStocksSubTab
import com.example.ui.components.ExperienceModeSwitchStrip
import com.example.ui.components.LocalAnimatedVisibilityScope
import com.example.ui.components.LocalOnOpenTicker
import com.example.ui.components.LocalPrecomputedQuantReport
import com.example.ui.components.LocalPrecomputedRealismReport
import com.example.ui.components.LocalSharedTransitionScope
import com.example.ui.components.PortfolioRiskAndJournalSubTab
import com.example.ui.components.SplashIntroOverlay
import com.example.ui.components.StockHeaderPreview
import com.example.ui.components.TerminalTopBar
import com.example.ui.components.TriggeredAlertInAppBanner
import com.example.ui.components.materialScreenTransition
import com.example.ui.screens.BacktestScreen
import com.example.ui.screens.BiometricLockScreen
import com.example.ui.screens.MarketOverviewScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.PortfolioTrackerScreen
import com.example.ui.screens.ResearchHubScreen
import com.example.ui.screens.ScreenerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StockDetailScreen
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.viewmodel.BacktestViewModel
import com.example.ui.viewmodel.PortfolioSettingsViewModel
import com.example.ui.viewmodel.ScreenerDetailViewModel
import com.example.ui.viewmodel.SevenLayerViewModel
import com.example.ui.viewmodel.UiLoadState
import kotlinx.coroutines.launch

enum class MainTab(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
) {
    PASAR("Pasar", Icons.Rounded.Public, Icons.Outlined.Public, "nav_pasar"),
    SCREENER("Screener", Icons.Rounded.QueryStats, Icons.Outlined.QueryStats, "nav_screener"),
    ANALYSIS("Analisis", Icons.Rounded.CandlestickChart, Icons.Outlined.CandlestickChart, "nav_analysis"),
    PORTFOLIO("Portofolio", Icons.Rounded.AccountBalanceWallet, Icons.Outlined.AccountBalanceWallet, "nav_portfolio"),
    RESEARCH("Riset", Icons.Rounded.Science, Icons.Outlined.Science, "nav_research")
}

private fun resolveTargetTab(rawTab: String?): MainTab? {
    return when (rawTab?.trim()?.uppercase()) {
        "MARKET", "PASAR", "MORNING_BRIEF" -> MainTab.PASAR
        "SCREENER" -> MainTab.SCREENER
        "ANALYSIS", "ANALISIS" -> MainTab.ANALYSIS
        "PORTFOLIO", "PORTOFOLIO" -> MainTab.PORTFOLIO
        "RESEARCH", "RISET", "CLOSING_BRIEF" -> MainTab.RESEARCH
        else -> null
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SahamBotApp(
    screenerDetailViewModel: ScreenerDetailViewModel,
    portfolioSettingsViewModel: PortfolioSettingsViewModel,
    backtestViewModel: BacktestViewModel,
    sevenLayerViewModel: SevenLayerViewModel,
    initialAlertTicker: String? = null,
    onInitialAlertTickerConsumed: () -> Unit = {},
    onStatusBarOnColoredHeader: (Boolean) -> Unit = {},
    initialTargetTab: String? = null,
    onInitialTargetTabConsumed: () -> Unit = {}
) {
    val screenerState by screenerDetailViewModel.screenerState.collectAsStateWithLifecycle()
    val detailState by screenerDetailViewModel.detailState.collectAsStateWithLifecycle()
    val watchlistedTickers by screenerDetailViewModel.watchlistedTickers.collectAsStateWithLifecycle()
    val isSelectedWatchlisted by screenerDetailViewModel.isSelectedWatchlisted.collectAsStateWithLifecycle()
    val selectedTickerAlerts by screenerDetailViewModel.selectedTickerAlerts.collectAsStateWithLifecycle()
    val userSettings by screenerDetailViewModel.defaultSettings.collectAsStateWithLifecycle()

    val watchlist by portfolioSettingsViewModel.watchlist.collectAsStateWithLifecycle()
    val portfolioSummary by portfolioSettingsViewModel.portfolioSummary.collectAsStateWithLifecycle()
    val priceAlerts by portfolioSettingsViewModel.priceAlerts.collectAsStateWithLifecycle()
    val priceAlertUiState by portfolioSettingsViewModel.priceAlertUiState.collectAsStateWithLifecycle()
    val trackerState by portfolioSettingsViewModel.trackerState.collectAsStateWithLifecycle()
    val settingsState by portfolioSettingsViewModel.settingsState.collectAsStateWithLifecycle()
    val loadedSettings by portfolioSettingsViewModel.loadedSettingsFlow.collectAsStateWithLifecycle()
    val aiAuditState by portfolioSettingsViewModel.aiAuditState.collectAsStateWithLifecycle()
    val stockbitStatus by portfolioSettingsViewModel.stockbitStatus.collectAsStateWithLifecycle()
    val isCheckingStockbit by portfolioSettingsViewModel.isCheckingStockbit.collectAsStateWithLifecycle()
    val backtestState by backtestViewModel.uiState.collectAsStateWithLifecycle()

    val sevenLayerState by sevenLayerViewModel.uiState.collectAsStateWithLifecycle()
    val signalHistory by sevenLayerViewModel.signalHistory.collectAsStateWithLifecycle()
    val alertStatusLogs by sevenLayerViewModel.alertStatusLogs.collectAsStateWithLifecycle()
    val dividends by sevenLayerViewModel.dividends.collectAsStateWithLifecycle()

    val regimeData = (screenerState.regimeState as? UiLoadState.Ready)?.data
    val screenerItems = (screenerState.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty()
    val detailData = (detailState.detailState as? UiLoadState.Ready)?.data

    val triggerPortfolioAiAudit: () -> Unit = {
        portfolioSettingsViewModel.analyzePortfolioWithAi(regime = regimeData, screenerItems = screenerItems)
    }

    val haptic = LocalHapticFeedback.current
    var currentTab by rememberSaveable {
        mutableStateOf(
            if (!initialAlertTicker.isNullOrBlank()) MainTab.ANALYSIS
            else resolveTargetTab(initialTargetTab) ?: MainTab.PASAR
        )
    }
    var previousTabBeforeAnalysis by rememberSaveable { mutableStateOf<MainTab?>(null) }
    var screenerSubTab by rememberSaveable { mutableIntStateOf(0) }
    var portfolioSubTab by rememberSaveable { mutableIntStateOf(0) }
    var showSettingsScreen by rememberSaveable { mutableStateOf(false) }
    var showOnboardingManual by rememberSaveable { mutableStateOf(false) }
    var isSessionUnlocked by remember { mutableStateOf(false) }
    var initializedLockCheck by remember { mutableStateOf(false) }
    var showSplashIntro by rememberSaveable { mutableStateOf(true) }
    var activeStockPreview by remember { mutableStateOf<StockHeaderPreview?>(null) }

    val appLockEnabled = loadedSettings?.appLockEnabled == true
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, appLockEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && appLockEnabled) {
                isSessionUnlocked = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(loadedSettings) {
        val loaded = loadedSettings ?: return@LaunchedEffect
        if (!initializedLockCheck) {
            initializedLockCheck = true
            if (!loaded.appLockEnabled) {
                isSessionUnlocked = true
            }
        } else if (!loaded.appLockEnabled) {
            isSessionUnlocked = true
        }
    }

    val canRunColdStartFetches = loadedSettings?.let { !it.appLockEnabled || isSessionUnlocked } == true

    LaunchedEffect(canRunColdStartFetches) {
        if (canRunColdStartFetches) {
            screenerDetailViewModel.ensureInitialDataLoaded()
            sevenLayerViewModel.ensureInitialMacroNewsLoaded()
        }
    }

    // Automatically run 12-Factor Z-Score, Market Breadth, 11-Sector Rotation, Buy Package & Signal Logging
    LaunchedEffect(canRunColdStartFetches, screenerItems, regimeData, userSettings.defaultCapitalIdr) {
        if (canRunColdStartFetches && screenerItems.isNotEmpty()) {
            sevenLayerViewModel.onMarketSnapshotUpdated(
                items = screenerItems,
                regime = regimeData,
                capitalIdr = userSettings.defaultCapitalIdr
            )
        }
    }

    // Automatically build 7-Layer Stock Report + Precomputed Institutional Quant & Empirical Realism Reports off Main Thread
    LaunchedEffect(canRunColdStartFetches, detailData?.ticker, detailData?.asOf, regimeData?.status, userSettings.defaultCapitalIdr, screenerItems.size) {
        if (canRunColdStartFetches && detailData != null) {
            sevenLayerViewModel.loadSevenLayerReportForDetail(
                detail = detailData,
                regime = regimeData,
                forceRefreshNews = false,
                capitalIdr = userSettings.defaultCapitalIdr,
                universeItems = screenerItems
            )
        }
    }

    // Lazy-load Intermarket Macro on Tab 1 (Pasar) & Live Scorecard on Tab 5 (Research)
    LaunchedEffect(canRunColdStartFetches, currentTab) {
        if (!canRunColdStartFetches) return@LaunchedEffect
        if (currentTab == MainTab.PASAR && sevenLayerState.intermarketMacro == null && !sevenLayerState.isLoadingIntermarket) {
            sevenLayerViewModel.refreshIntermarketMacro(forceRefresh = false)
        }
        if (currentTab == MainTab.RESEARCH && sevenLayerState.liveScorecard == null && !sevenLayerState.isLoadingScorecard) {
            sevenLayerViewModel.refreshLiveScorecard()
        }
    }

    // Compute Portfolio Risk (VaR95/ES95/Beta/Correlation/Inv-Vol) only on Portfolio tab when positions exist
    LaunchedEffect(canRunColdStartFetches, currentTab, portfolioSummary.matchedPositions, userSettings.defaultCapitalIdr) {
        if (canRunColdStartFetches && currentTab == MainTab.PORTFOLIO && portfolioSummary.matchedPositions.isNotEmpty()) {
            sevenLayerViewModel.refreshPortfolioRisk(
                positions = portfolioSummary.matchedPositions,
                totalCapitalIdr = userSettings.defaultCapitalIdr
            )
        }
    }

    val isShowingLightOverlay = showSplashIntro ||
        (loadedSettings?.appLockEnabled == true && !isSessionUnlocked) ||
        showOnboardingManual ||
        loadedSettings?.hasCompletedOnboarding == false

    LaunchedEffect(isShowingLightOverlay) {
        onStatusBarOnColoredHeader(!isShowingLightOverlay)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        if (loadedSettings?.appLockEnabled == true && !isSessionUnlocked) {
            BiometricLockScreen(
                onUnlocked = { isSessionUnlocked = true },
                autoPrompt = !showSplashIntro
            )
        } else if (showOnboardingManual || loadedSettings?.hasCompletedOnboarding == false) {
            if (showOnboardingManual) {
                BackHandler { showOnboardingManual = false }
            }
            OnboardingScreen(
                onFinish = {
                    showOnboardingManual = false
                    portfolioSettingsViewModel.setOnboardingCompleted()
                }
            )
        } else {

            val resolveHeaderPreview: (String) -> StockHeaderPreview = { rawTicker ->
                val clean = rawTicker.trim().uppercase()
                val fromScreener = screenerState.sortedItems.firstOrNull { it.ticker.equals(clean, ignoreCase = true) }
                    ?: screenerItems.firstOrNull { it.ticker.equals(clean, ignoreCase = true) }
                val fromWatchlist = watchlist.firstOrNull { it.ticker.equals(clean, ignoreCase = true) }
                val fromPortfolio = (portfolioSummary.matchedPositions +
                    portfolioSummary.activeOpenOrders +
                    portfolioSummary.expiredDayOrders)
                    .firstOrNull { it.ticker.equals(clean, ignoreCase = true) }
                when {
                    fromScreener != null -> StockHeaderPreview(
                        ticker = fromScreener.ticker,
                        name = fromScreener.name,
                        sector = fromScreener.sector,
                        board = fromScreener.board,
                        isSyariah = fromScreener.isSyariah,
                        price = fromScreener.price,
                        changePercent = fromScreener.changePercent,
                        asOf = fromScreener.asOf
                    )
                    fromWatchlist != null -> StockHeaderPreview(
                        ticker = fromWatchlist.ticker,
                        name = fromWatchlist.name,
                        isSyariah = fromWatchlist.isSyariah,
                        price = fromWatchlist.lastPrice,
                        changePercent = fromWatchlist.changePercent,
                        asOf = fromWatchlist.asOf
                    )
                    fromPortfolio != null -> StockHeaderPreview(
                        ticker = fromPortfolio.ticker,
                        name = fromPortfolio.name,
                        isSyariah = fromPortfolio.isSyariah,
                        price = fromPortfolio.lastPrice
                    )
                    else -> StockHeaderPreview(ticker = clean)
                }
            }

            val snackbarHostState = remember { SnackbarHostState() }
            val snackbarScope = rememberCoroutineScope()
            val showFeedbackSnackbar: (String) -> Unit = { msg ->
                snackbarScope.launch {
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar(message = msg, duration = SnackbarDuration.Short)
                }
            }

            LaunchedEffect(detailState.actionFeedback) {
                detailState.actionFeedback?.takeIf { it.isNotBlank() }?.let(showFeedbackSnackbar)
            }
            LaunchedEffect(settingsState.savedBanner) {
                settingsState.savedBanner?.takeIf { it.isNotBlank() }?.let(showFeedbackSnackbar)
            }
            LaunchedEffect(backtestState.feedbackMessage) {
                backtestState.feedbackMessage?.takeIf { it.isNotBlank() }?.let(showFeedbackSnackbar)
            }
            LaunchedEffect(sevenLayerState.feedbackBanner) {
                val msg = sevenLayerState.feedbackBanner?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
                sevenLayerViewModel.clearFeedback()
                showFeedbackSnackbar(msg)
            }

            if (showSettingsScreen) {
                BackHandler { showSettingsScreen = false }
            }

            var wasSettingsOpen by remember { mutableStateOf(false) }
            LaunchedEffect(showSettingsScreen) {
                if (wasSettingsOpen && !showSettingsScreen) {
                    val activeTicker = detailState.selectedTicker
                    if (!activeTicker.isNullOrBlank() && detailState.stockbitEnrichment?.available != true) {
                        screenerDetailViewModel.refreshStockbitEnrichment(activeTicker)
                    }
                }
                wasSettingsOpen = showSettingsScreen
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ObsidianBg)
            ) {
                val isExpandedLayout = maxWidth >= 600.dp

                if (!showSettingsScreen && currentTab != MainTab.PASAR) {
                    BackHandler {
                        if (currentTab == MainTab.ANALYSIS && previousTabBeforeAnalysis != null) {
                            currentTab = previousTabBeforeAnalysis ?: MainTab.SCREENER
                            previousTabBeforeAnalysis = null
                        } else {
                            previousTabBeforeAnalysis = null
                            currentTab = MainTab.PASAR
                        }
                    }
                }

                val openTickerAndNavigate: (String) -> Unit = { ticker ->
                    activeStockPreview = resolveHeaderPreview(ticker)
                    screenerDetailViewModel.openTickerDetail(ticker)
                    if (!isExpandedLayout || (currentTab != MainTab.SCREENER && currentTab != MainTab.PORTFOLIO)) {
                        if (currentTab != MainTab.ANALYSIS) {
                            previousTabBeforeAnalysis = currentTab
                        }
                        currentTab = MainTab.ANALYSIS
                    }
                    showSettingsScreen = false
                }

                val searchTickerInDetail: (String) -> Unit = { ticker ->
                    activeStockPreview = resolveHeaderPreview(ticker)
                    screenerDetailViewModel.openTickerDetail(ticker)
                }

                LaunchedEffect(initialAlertTicker, initialTargetTab) {
                    if (!initialAlertTicker.isNullOrBlank()) {
                        openTickerAndNavigate(initialAlertTicker)
                        onInitialAlertTickerConsumed()
                        if (!initialTargetTab.isNullOrBlank()) {
                            onInitialTargetTabConsumed()
                        }
                    } else {
                        val target = resolveTargetTab(initialTargetTab)
                        if (target != null) {
                            previousTabBeforeAnalysis = null
                            currentTab = target
                            showSettingsScreen = false
                            onInitialTargetTabConsumed()
                        }
                    }
                }

                val navigateToSettings: () -> Unit = {
                    showSettingsScreen = true
                }

                val navigateByTabIndex: (Int) -> Unit = { idx ->
                    showSettingsScreen = false
                    currentTab = MainTab.entries.getOrElse(idx) { MainTab.PASAR }
                }

                val savePositionWithStatusHandler: (Int, Double, Double, Double, String, String) -> Unit = { lots, entry, sl, tp1, validity, status ->
                    val d = (detailState.detailState as? UiLoadState.Ready)?.data
                    if (d != null) {
                        val verdictUp = d.cek?.verdict?.uppercase().orEmpty()
                        val isBuyVerdict = verdictUp.contains("BUY") || verdictUp.contains("ACCUM") || verdictUp.contains("LAYAK")
                        val signalEntry = d.levels?.entryPullbackMa20 ?: d.price ?: entry
                        val chasedEntry = signalEntry > 0.0 && entry > signalEntry * 1.015
                        val disciplineTag = if (isBuyVerdict && !chasedEntry) "[PATUH]" else "[OVERRIDE]"
                        val autoNotes = "$disciplineTag Sinyal:${d.cek?.verdict ?: "WAIT"}"
                        screenerDetailViewModel.saveOrderToPortfolio(
                            ticker = d.ticker,
                            name = d.name ?: d.ticker,
                            isSyariah = d.isSyariah,
                            lots = lots,
                            entryPrice = entry,
                            stopLoss = sl,
                            tp1 = tp1,
                            validity = validity,
                            lastPrice = d.price,
                            notes = autoNotes,
                            status = status
                        )
                    }
                }

                val saveOrderHandler: (Int, Double, Double, Double, String) -> Unit = { lots, entry, sl, tp1, validity ->
                    savePositionWithStatusHandler(lots, entry, sl, tp1, validity, "OPEN")
                }

                val topBarTitle = when {
                    showSettingsScreen -> "Pengaturan"
                    currentTab == MainTab.PASAR -> "Pasar BEI"
                    currentTab == MainTab.SCREENER -> "Screener"
                    currentTab == MainTab.ANALYSIS -> {
                        val ticker = detailState.selectedTicker
                        if (!ticker.isNullOrBlank()) ticker else "Analisis"
                    }
                    currentTab == MainTab.PORTFOLIO -> "Portofolio"
                    else -> "Riset"
                }

                val refreshMarketOverview: () -> Unit = {
                    screenerDetailViewModel.refreshAllMarketData(forceRefresh = true)
                    sevenLayerViewModel.refreshMacroNews(forceRefresh = true)
                    sevenLayerViewModel.refreshIntermarketMacro(forceRefresh = true)
                }

                val topBarRefresh: (() -> Unit)? = when {
                    showSettingsScreen -> null
                    currentTab == MainTab.PASAR -> refreshMarketOverview
                    currentTab == MainTab.SCREENER -> {
                        { screenerDetailViewModel.refreshAllMarketData(forceRefresh = true) }
                    }
                    currentTab == MainTab.ANALYSIS && !detailState.selectedTicker.isNullOrBlank() -> {
                        { screenerDetailViewModel.refreshCurrentDetail() }
                    }
                    currentTab == MainTab.PORTFOLIO -> {
                        {
                            screenerDetailViewModel.refreshAllMarketData(forceRefresh = true)
                            portfolioSettingsViewModel.refreshTrackerReport()
                            if (portfolioSummary.matchedPositions.isNotEmpty()) {
                                sevenLayerViewModel.refreshPortfolioRisk(
                                    positions = portfolioSummary.matchedPositions,
                                    totalCapitalIdr = userSettings.defaultCapitalIdr
                                )
                            }
                        }
                    }
                    currentTab == MainTab.RESEARCH -> {
                        { sevenLayerViewModel.refreshLiveScorecard() }
                    }
                    else -> null
                }

                @Composable
                fun renderScreenerWithSubTabs() {
                    Column(modifier = Modifier.fillMaxSize()) {
                        TabRow(
                            selectedTabIndex = screenerSubTab,
                            containerColor = SlateSurface,
                            contentColor = ElectricCyan,
                            indicator = { tabPositions ->
                                if (screenerSubTab < tabPositions.size) {
                                    TabRowDefaults.SecondaryIndicator(
                                        modifier = Modifier.tabIndicatorOffset(tabPositions[screenerSubTab]),
                                        height = 2.5.dp,
                                        color = ElectricCyan
                                    )
                                }
                            },
                            divider = { HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.8f)) }
                        ) {
                            listOf("Kandidat", "Paket Beli", "Bandingkan").forEachIndexed { idx, label ->
                                val selected = screenerSubTab == idx
                                Tab(
                                    selected = selected,
                                    onClick = { screenerSubTab = idx },
                                    selectedContentColor = ElectricCyan,
                                    unselectedContentColor = TextMuted,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    text = {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                        when (screenerSubTab) {
                            0 -> ScreenerScreen(
                                uiState = screenerState,
                                selectedTicker = detailState.selectedTicker,
                                watchlistedTickers = watchlistedTickers,
                                onRefreshAll = { screenerDetailViewModel.refreshAllMarketData(forceRefresh = true) },
                                onToggleSyariah = screenerDetailViewModel::setSyariahOnly,
                                onSelectVerdict = screenerDetailViewModel::setVerdictFilter,
                                onQueryChanged = screenerDetailViewModel::setSearchQuery,
                                onSelectSort = screenerDetailViewModel::setSort,
                                onOpenTicker = openTickerAndNavigate,
                                onToggleWatchlist = screenerDetailViewModel::toggleWatchlist,
                                selectedTradingProfile = userSettings.tradingProfile,
                                onSelectTradingProfile = screenerDetailViewModel::setTradingProfile,
                                onAnalyzeScreenerWithAi = screenerDetailViewModel::analyzeScreenerWithAi,
                                onOpenSettings = navigateToSettings,
                                relativeRanks = sevenLayerState.relativeRanks,
                                compareTickers = sevenLayerState.compareTickers,
                                onToggleCompare = sevenLayerViewModel::toggleCompareTicker,
                                experienceMode = userSettings.experienceMode
                            )
                            1 -> BuyPackageSubTab(
                                allocations = sevenLayerState.buyPackage,
                                capitalIdr = userSettings.defaultCapitalIdr,
                                onOpenTicker = openTickerAndNavigate,
                                onCopiedTicket = sevenLayerViewModel::emitFeedback
                            )
                            else -> CompareStocksSubTab(
                                allItems = screenerItems,
                                ranks = sevenLayerState.relativeRanks,
                                selectedTickers = sevenLayerState.compareTickers,
                                onToggleTicker = sevenLayerViewModel::toggleCompareTicker,
                                onOpenTicker = openTickerAndNavigate
                            )
                        }
                    }
                }

                @Composable
                fun renderAnalysisWithSubTabs(modifier: Modifier = Modifier) {
                    CompositionLocalProvider(
                        LocalPrecomputedQuantReport provides sevenLayerState.activeQuantReport,
                        LocalPrecomputedRealismReport provides sevenLayerState.activeRealismReport,
                        LocalOnOpenTicker provides searchTickerInDetail
                    ) {
                        StockDetailScreen(
                            uiState = detailState,
                            userSettings = userSettings,
                            isWatchlisted = isSelectedWatchlisted,
                            showBackButton = false,
                            onBack = {},
                            onSearchTicker = searchTickerInDetail,
                            onSelectTimeframe = screenerDetailViewModel::setTimeframe,
                            onUpdateOverlays = screenerDetailViewModel::updateOverlays,
                            onRefresh = screenerDetailViewModel::refreshCurrentDetail,
                            onToggleWatchlist = screenerDetailViewModel::toggleCurrentDetailWatchlist,
                            onRecordToTracker = screenerDetailViewModel::recordCurrentToTracker,
                            onSaveOrderToPortfolio = saveOrderHandler,
                            onSavePositionWithStatus = savePositionWithStatusHandler,
                            onAnalyzeWithAi = screenerDetailViewModel::analyzeCurrentStockWithAi,
                            onSendAiChat = screenerDetailViewModel::sendAiChatQuestion,
                            onSelectTradingProfile = screenerDetailViewModel::setTradingProfile,
                            onOpenSettings = navigateToSettings,
                            modifier = modifier,
                            previewHeader = activeStockPreview,
                            tickerAlerts = selectedTickerAlerts,
                            onCreatePriceAlert = screenerDetailViewModel::createPriceAlertForCurrent,
                            onDeletePriceAlert = screenerDetailViewModel::deletePriceAlert,
                            onRetryAiChat = screenerDetailViewModel::retryLastAiChatQuestion,
                            sevenLayerReport = sevenLayerState.activeStockReport,
                            isLoadingSevenLayer = sevenLayerState.isLoadingStockReport,
                            onRefreshSevenLayerNews = {
                                detailData?.let {
                                    sevenLayerViewModel.loadSevenLayerReportForDetail(
                                        detail = it,
                                        regime = regimeData,
                                        forceRefreshNews = true,
                                        capitalIdr = userSettings.defaultCapitalIdr,
                                        universeItems = screenerItems
                                    )
                                }
                            },
                            onCopiedStockbitTicket = sevenLayerViewModel::emitFeedback,
                            onRefreshStockbit = {
                                (detailData?.ticker ?: detailState.selectedTicker)?.let {
                                    screenerDetailViewModel.refreshStockbitEnrichment(it)
                                }
                            }
                        )
                    }
                }

                @Composable
                fun renderPortfolioWithSubTabs() {
                    Column(modifier = Modifier.fillMaxSize()) {
                        TabRow(
                            selectedTabIndex = portfolioSubTab,
                            containerColor = SlateSurface,
                            contentColor = ElectricCyan,
                            indicator = { tabPositions ->
                                if (portfolioSubTab < tabPositions.size) {
                                    TabRowDefaults.SecondaryIndicator(
                                        modifier = Modifier.tabIndicatorOffset(tabPositions[portfolioSubTab]),
                                        height = 2.5.dp,
                                        color = ElectricCyan
                                    )
                                }
                            },
                            divider = { HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.8f)) }
                        ) {
                            listOf("Posisi & Alert", "Risiko & Jurnal").forEachIndexed { idx, label ->
                                val selected = portfolioSubTab == idx
                                Tab(
                                    selected = selected,
                                    onClick = { portfolioSubTab = idx },
                                    selectedContentColor = ElectricCyan,
                                    unselectedContentColor = TextMuted,
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    text = {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                )
                            }
                        }
                        if (portfolioSubTab == 0) {
                            PortfolioTrackerScreen(
                                watchlist = watchlist,
                                portfolioSummary = portfolioSummary,
                                trackerState = trackerState,
                                aiAuditState = aiAuditState,
                                selectedTradingProfile = userSettings.tradingProfile,
                                onSelectTradingProfile = screenerDetailViewModel::setTradingProfile,
                                onAnalyzePortfolioWithAi = triggerPortfolioAiAudit,
                                onOpenTicker = openTickerAndNavigate,
                                onRemoveWatchlist = portfolioSettingsViewModel::removeFromWatchlist,
                                onAddManualPosition = portfolioSettingsViewModel::addManualPosition,
                                onMarkMatched = portfolioSettingsViewModel::markOrderMatched,
                                onDeletePosition = portfolioSettingsViewModel::deletePosition,
                                onRefreshTracker = portfolioSettingsViewModel::refreshTrackerReport,
                                onEvaluateTracker = portfolioSettingsViewModel::evaluateTracker,
                                onOpenSettings = navigateToSettings,
                                priceAlerts = priceAlerts,
                                priceAlertUiState = priceAlertUiState,
                                onCheckAlertsNow = portfolioSettingsViewModel::checkPriceAlertsNow,
                                onCreatePriceAlert = portfolioSettingsViewModel::createPriceAlert,
                                onTogglePriceAlert = portfolioSettingsViewModel::togglePriceAlert,
                                onDeletePriceAlert = portfolioSettingsViewModel::deletePriceAlert,
                                hideBalance = settingsState.hidePortfolioBalance,
                                onToggleHideBalance = portfolioSettingsViewModel::toggleHidePortfolioBalance,
                                onEditPosition = portfolioSettingsViewModel::updatePosition,
                                onAveragePosition = portfolioSettingsViewModel::averageDownPosition,
                                onClosePosition = portfolioSettingsViewModel::closePosition,
                                onDeleteRealizedTrade = portfolioSettingsViewModel::deleteRealizedTrade,
                                onNavigateToScreener = { currentTab = MainTab.SCREENER }
                            )
                        } else {
                            PortfolioRiskAndJournalSubTab(
                                positions = portfolioSummary.matchedPositions,
                                screenerItems = screenerItems,
                                realizedTrades = portfolioSummary.realizedTrades,
                                riskAnalytics = sevenLayerState.portfolioRisk,
                                alertStatusLogs = alertStatusLogs,
                                isLoadingRisk = sevenLayerState.isLoadingPortfolioRisk,
                                onRefreshRisk = {
                                    sevenLayerViewModel.refreshPortfolioRisk(
                                        portfolioSummary.matchedPositions,
                                        userSettings.defaultCapitalIdr
                                    )
                                },
                                onOpenTicker = openTickerAndNavigate,
                                onCopiedCsv = sevenLayerViewModel::emitFeedback,
                                hideBalance = userSettings.hidePortfolioBalance
                            )
                        }
                    }
                }

                @Composable
                fun renderResearchHub(modifier: Modifier = Modifier) {
                    ResearchHubScreen(
                        experienceMode = userSettings.experienceMode,
                        liveScorecard = sevenLayerState.liveScorecard,
                        signalHistory = signalHistory,
                        isLoadingScorecard = sevenLayerState.isLoadingScorecard,
                        onRefreshScorecard = sevenLayerViewModel::refreshLiveScorecard,
                        onNavigateTab = navigateByTabIndex,
                        backtestContent = {
                            BacktestScreen(
                                uiState = backtestState,
                                onSelectStrategy = backtestViewModel::selectStrategy,
                                onRunBacktest = backtestViewModel::runBacktestForTicker,
                                onRunPresetBatch = { backtestViewModel.runPresetBatch() },
                                onCompareAllProfiles = backtestViewModel::compareAllProfiles,
                                onDeleteRun = backtestViewModel::deleteRun,
                                onClearStrategyHistory = backtestViewModel::clearSelectedStrategyHistory,
                                onOpenTicker = openTickerAndNavigate
                            )
                        },
                        modifier = modifier,
                        walkForwardResult = sevenLayerState.walkForwardResult,
                        isRunningWalkForward = sevenLayerState.isRunningWalkForward,
                        activeCapitalIdr = userSettings.defaultCapitalIdr,
                        onRunWalkForward = {
                            sevenLayerViewModel.runWalkForwardPortfolioBacktest(userSettings.defaultCapitalIdr)
                        }
                    )
                }

                @Composable
                fun renderMarketOverview(modifier: Modifier = Modifier) {
                    MarketOverviewScreen(
                        experienceMode = userSettings.experienceMode,
                        activeCapitalIdr = userSettings.defaultCapitalIdr,
                        regime = regimeData,
                        breadth = sevenLayerState.marketBreadth,
                        sectorRotation = sevenLayerState.sectorRotation,
                        macroNews = sevenLayerState.macroNews,
                        isLoadingMacroNews = sevenLayerState.isLoadingMacroNews,
                        dividends = dividends,
                        onSelectCapitalPreset = sevenLayerViewModel::selectCapitalPreset,
                        onRefreshMarket = refreshMarketOverview,
                        onRefreshMacroNews = { sevenLayerViewModel.refreshMacroNews(forceRefresh = true) },
                        onOpenTicker = openTickerAndNavigate,
                        onNavigateTab = navigateByTabIndex,
                        modifier = modifier,
                        intermarketMacro = sevenLayerState.intermarketMacro,
                        isLoadingIntermarket = sevenLayerState.isLoadingIntermarket,
                        onRefreshIntermarket = { sevenLayerViewModel.refreshIntermarketMacro(forceRefresh = true) },
                        defaultRiskPct = userSettings.defaultRiskPct,
                        onAddDividend = portfolioSettingsViewModel::addDividend,
                        onDeleteDividend = portfolioSettingsViewModel::deleteDividend
                    )
                }

                if (isExpandedLayout) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .windowInsetsPadding(
                                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                                )
                        ) {
                            NavigationRail(
                                containerColor = SlateSurface,
                                contentColor = TextPrimary,
                                windowInsets = WindowInsets.safeDrawing.only(
                                    WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.Start
                                )
                            ) {
                                MainTab.entries.forEach { tab ->
                                    val selected = !showSettingsScreen && currentTab == tab
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            showSettingsScreen = false
                                            currentTab = tab
                                        },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = tab.label,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        colors = NavigationRailItemDefaults.colors(
                                            selectedIconColor = ElectricCyan,
                                            selectedTextColor = ElectricCyan,
                                            indicatorColor = Color.Transparent,
                                            unselectedIconColor = TextMuted,
                                            unselectedTextColor = TextMuted
                                        ),
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag(tab.testTag)
                                    )
                                }

                                Spacer(modifier = Modifier.weight(1f))

                                IconButton(
                                    onClick = { showSettingsScreen = !showSettingsScreen },
                                    modifier = Modifier
                                        .padding(bottom = 12.dp)
                                        .size(48.dp)
                                        .testTag("nav_settings_rail")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Settings,
                                        contentDescription = "Pengaturan",
                                        tint = if (showSettingsScreen) ElectricCyan else TextSecondary
                                    )
                                }
                            }

                            VerticalDivider(color = HairlineBorder.copy(alpha = 0.7f))

                            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                TerminalTopBar(
                                    title = topBarTitle,
                                    dataSourceMode = userSettings.dataSourceMode,
                                    showBackButton = showSettingsScreen,
                                    onBackClick = { showSettingsScreen = false },
                                    onRefreshClick = topBarRefresh,
                                    showSettingsAction = !showSettingsScreen,
                                    onSettingsClick = navigateToSettings
                                )

                                if (!showSettingsScreen) {
                                    ExperienceModeSwitchStrip(
                                        mode = userSettings.experienceMode,
                                        onModeChange = sevenLayerViewModel::setExperienceMode
                                    )
                                    HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.65f))
                                }

                                priceAlertUiState.latestTriggeredBanner?.let { triggered ->
                                    TriggeredAlertInAppBanner(
                                        alert = triggered,
                                        onViewTicker = { ticker ->
                                            portfolioSettingsViewModel.dismissTriggeredAlertBanner()
                                            openTickerAndNavigate(ticker)
                                        },
                                        onDismiss = portfolioSettingsViewModel::dismissTriggeredAlertBanner
                                    )
                                }

                                AnimatedContent(
                                    targetState = showSettingsScreen to currentTab,
                                    transitionSpec = {
                                        val (wasSettings, prevTab) = initialState
                                        val (isSettings, nextTab) = targetState
                                        materialScreenTransition(
                                            enteringDetail = !isSettings && nextTab == MainTab.ANALYSIS && prevTab != MainTab.ANALYSIS,
                                            exitingDetail = !wasSettings && prevTab == MainTab.ANALYSIS && nextTab != MainTab.ANALYSIS,
                                            enteringSettings = isSettings && !wasSettings,
                                            exitingSettings = !isSettings && wasSettings
                                        )
                                    },
                                    label = "expanded_content_transition",
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                ) { (settingsOpen, activeTab) ->
                                    if (settingsOpen) {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                            SettingsScreen(
                                                uiState = settingsState,
                                                onThemeModeSelected = portfolioSettingsViewModel::onThemeModeSelected,
                                                onDataSourceModeSelected = portfolioSettingsViewModel::onDataSourceModeSelected,
                                                onBaseUrlChanged = portfolioSettingsViewModel::onBaseUrlChanged,
                                                onApiKeyChanged = portfolioSettingsViewModel::onApiKeyChanged,
                                                onBackupBaseUrlChanged = portfolioSettingsViewModel::onBackupBaseUrlChanged,
                                                onBackupApiKeyChanged = portfolioSettingsViewModel::onBackupApiKeyChanged,
                                                onCapitalChanged = portfolioSettingsViewModel::onCapitalChanged,
                                                onRiskPctChanged = portfolioSettingsViewModel::onRiskPctChanged,
                                                onFreeBalanceChanged = portfolioSettingsViewModel::onFreeBalanceChanged,
                                                onSyariahDefaultChanged = portfolioSettingsViewModel::onSyariahDefaultChanged,
                                                onTradingProfileSelected = portfolioSettingsViewModel::onTradingProfileSelected,
                                                onTestConnection = portfolioSettingsViewModel::testServerConnection,
                                                onSaveSettings = portfolioSettingsViewModel::saveSettings,
                                                onClearCaches = portfolioSettingsViewModel::clearCaches,
                                                onHideBalanceChanged = portfolioSettingsViewModel::setHidePortfolioBalance,
                                                onAppLockChanged = portfolioSettingsViewModel::setAppLockEnabled,
                                                onBackgroundAlertsChanged = portfolioSettingsViewModel::setBackgroundAlertsEnabled,
                                                onBackgroundAlertsMarketHoursChanged = portfolioSettingsViewModel::setBackgroundAlertsMarketHoursOnly,
                                                onExportBackupJson = portfolioSettingsViewModel::exportBackupJson,
                                                onImportBackupJson = portfolioSettingsViewModel::importBackupJson,
                                                onExportPortfolioCsv = portfolioSettingsViewModel::exportPortfolioCsv,
                                                onOpenOnboarding = { showOnboardingManual = true },
                                                onExperienceModeSelected = { portfolioSettingsViewModel.setExperienceMode(it) },
                                                onAutoMorningReportChanged = { portfolioSettingsViewModel.setAutoMorningReportEnabled(it) },
                                                onAutoClosingReportChanged = { portfolioSettingsViewModel.setAutoClosingReportEnabled(it) },
                                                onDividendExDateReminderChanged = { portfolioSettingsViewModel.setDividendExDateReminderEnabled(it) },
                                                stockbitStatus = stockbitStatus,
                                                isCheckingStockbit = isCheckingStockbit,
                                                onSaveStockbitToken = portfolioSettingsViewModel::updateStockbitAccessToken,
                                                onSaveStockbitRefreshToken = portfolioSettingsViewModel::updateStockbitRefreshToken,
                                                onClearStockbitToken = portfolioSettingsViewModel::clearStockbitTokens,
                                                onCheckStockbitStatus = portfolioSettingsViewModel::checkStockbitStatus,
                                                onRefreshStockbitSession = portfolioSettingsViewModel::refreshStockbitSessionNow,
                                                modifier = Modifier.fillMaxWidth().widthIn(max = 680.dp)
                                            )
                                        }
                                    } else {
                                        when (activeTab) {
                                            MainTab.PASAR -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                                renderMarketOverview(Modifier.fillMaxWidth().widthIn(max = 760.dp))
                                            }
                                            MainTab.SCREENER, MainTab.PORTFOLIO -> {
                                                Row(modifier = Modifier.fillMaxSize()) {
                                                    Box(modifier = Modifier.weight(0.46f).fillMaxHeight()) {
                                                        if (activeTab == MainTab.SCREENER) renderScreenerWithSubTabs()
                                                        else renderPortfolioWithSubTabs()
                                                    }
                                                    VerticalDivider(color = HairlineBorder, modifier = Modifier.width(1.dp))
                                                    Box(modifier = Modifier.weight(0.54f).fillMaxHeight()) {
                                                        renderAnalysisWithSubTabs()
                                                    }
                                                }
                                            }
                                            MainTab.ANALYSIS -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                                renderAnalysisWithSubTabs(Modifier.fillMaxWidth().widthIn(max = 720.dp))
                                            }
                                            MainTab.RESEARCH -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                                renderResearchHub(Modifier.fillMaxWidth().widthIn(max = 760.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .windowInsetsPadding(WindowInsets.navigationBars)
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) { data ->
                            Snackbar(
                                snackbarData = data,
                                shape = RoundedCornerShape(14.dp),
                                containerColor = SlateSurface,
                                contentColor = TextPrimary,
                                actionColor = ElectricCyan
                            )
                        }
                    }
                } else {
                    val canPopDetailToPreviousTab = !showSettingsScreen &&
                        currentTab == MainTab.ANALYSIS &&
                        previousTabBeforeAnalysis != null
                    Scaffold(
                        containerColor = ObsidianBg,
                        snackbarHost = {
                            SnackbarHost(hostState = snackbarHostState) { data ->
                                Snackbar(
                                    snackbarData = data,
                                    shape = RoundedCornerShape(14.dp),
                                    containerColor = SlateSurface,
                                    contentColor = TextPrimary,
                                    actionColor = ElectricCyan
                                )
                            }
                        },
                        contentWindowInsets = WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
                        ),
                        topBar = {
                            TerminalTopBar(
                                title = topBarTitle,
                                dataSourceMode = userSettings.dataSourceMode,
                                showBackButton = showSettingsScreen || canPopDetailToPreviousTab,
                                onBackClick = {
                                    if (showSettingsScreen) {
                                        showSettingsScreen = false
                                    } else if (canPopDetailToPreviousTab) {
                                        currentTab = previousTabBeforeAnalysis ?: MainTab.SCREENER
                                        previousTabBeforeAnalysis = null
                                    }
                                },
                                onRefreshClick = topBarRefresh,
                                showSettingsAction = !showSettingsScreen,
                                onSettingsClick = navigateToSettings
                            )
                        },
                        bottomBar = {
                            if (!showSettingsScreen) {
                                Column {
                                    HorizontalDivider(
                                        thickness = 0.5.dp,
                                        color = HairlineBorder.copy(alpha = 0.65f)
                                    )
                                    NavigationBar(
                                        containerColor = SlateSurface,
                                        tonalElevation = 0.dp,
                                        windowInsets = WindowInsets.navigationBars
                                    ) {
                                        MainTab.entries.forEach { tab ->
                                            val selected = currentTab == tab
                                            NavigationBarItem(
                                                selected = selected,
                                                onClick = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    previousTabBeforeAnalysis = null
                                                    currentTab = tab
                                                },
                                                alwaysShowLabel = true,
                                                icon = {
                                                    Icon(
                                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                        contentDescription = tab.label,
                                                        modifier = Modifier.size(22.dp)
                                                    )
                                                },
                                                label = {
                                                    Text(
                                                        text = tab.label,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                },
                                                colors = NavigationBarItemDefaults.colors(
                                                    selectedIconColor = ElectricCyan,
                                                    selectedTextColor = ElectricCyan,
                                                    indicatorColor = Color.Transparent,
                                                    unselectedIconColor = TextMuted,
                                                    unselectedTextColor = TextMuted
                                                ),
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag(tab.testTag)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (!showSettingsScreen && currentTab != MainTab.ANALYSIS) {
                                ExperienceModeSwitchStrip(
                                    mode = userSettings.experienceMode,
                                    onModeChange = sevenLayerViewModel::setExperienceMode
                                )
                                HorizontalDivider(thickness = 0.5.dp, color = HairlineBorder.copy(alpha = 0.45f))
                            }
                            priceAlertUiState.latestTriggeredBanner?.let { triggered ->
                                TriggeredAlertInAppBanner(
                                    alert = triggered,
                                    onViewTicker = { ticker ->
                                        portfolioSettingsViewModel.dismissTriggeredAlertBanner()
                                        openTickerAndNavigate(ticker)
                                    },
                                    onDismiss = portfolioSettingsViewModel::dismissTriggeredAlertBanner
                                )
                            }
                            SharedTransitionLayout(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                            ) {
                                CompositionLocalProvider(LocalSharedTransitionScope provides this@SharedTransitionLayout) {
                                    AnimatedContent(
                                        targetState = showSettingsScreen to currentTab,
                                        transitionSpec = {
                                            val (wasSettings, prevTab) = initialState
                                            val (isSettings, nextTab) = targetState
                                            materialScreenTransition(
                                                enteringDetail = !isSettings && nextTab == MainTab.ANALYSIS && prevTab != MainTab.ANALYSIS,
                                                exitingDetail = !wasSettings && prevTab == MainTab.ANALYSIS && nextTab != MainTab.ANALYSIS,
                                                enteringSettings = isSettings && !wasSettings,
                                                exitingSettings = !isSettings && wasSettings
                                            )
                                        },
                                        label = "compact_content_transition",
                                        modifier = Modifier.fillMaxSize()
                                    ) { (settingsOpen, activeTab) ->
                                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@AnimatedContent) {
                                            if (settingsOpen) {
                                                SettingsScreen(
                                                    uiState = settingsState,
                                                    onThemeModeSelected = portfolioSettingsViewModel::onThemeModeSelected,
                                                    onDataSourceModeSelected = portfolioSettingsViewModel::onDataSourceModeSelected,
                                                    onBaseUrlChanged = portfolioSettingsViewModel::onBaseUrlChanged,
                                                    onApiKeyChanged = portfolioSettingsViewModel::onApiKeyChanged,
                                                onBackupBaseUrlChanged = portfolioSettingsViewModel::onBackupBaseUrlChanged,
                                                onBackupApiKeyChanged = portfolioSettingsViewModel::onBackupApiKeyChanged,
                                                    onCapitalChanged = portfolioSettingsViewModel::onCapitalChanged,
                                                    onRiskPctChanged = portfolioSettingsViewModel::onRiskPctChanged,
                                                    onFreeBalanceChanged = portfolioSettingsViewModel::onFreeBalanceChanged,
                                                    onSyariahDefaultChanged = portfolioSettingsViewModel::onSyariahDefaultChanged,
                                                    onTradingProfileSelected = portfolioSettingsViewModel::onTradingProfileSelected,
                                                    onTestConnection = portfolioSettingsViewModel::testServerConnection,
                                                    onSaveSettings = portfolioSettingsViewModel::saveSettings,
                                                    onClearCaches = portfolioSettingsViewModel::clearCaches,
                                                    onHideBalanceChanged = portfolioSettingsViewModel::setHidePortfolioBalance,
                                                    onAppLockChanged = portfolioSettingsViewModel::setAppLockEnabled,
                                                    onBackgroundAlertsChanged = portfolioSettingsViewModel::setBackgroundAlertsEnabled,
                                                    onBackgroundAlertsMarketHoursChanged = portfolioSettingsViewModel::setBackgroundAlertsMarketHoursOnly,
                                                    onExportBackupJson = portfolioSettingsViewModel::exportBackupJson,
                                                    onImportBackupJson = portfolioSettingsViewModel::importBackupJson,
                                                    onExportPortfolioCsv = portfolioSettingsViewModel::exportPortfolioCsv,
                                                    onOpenOnboarding = { showOnboardingManual = true },
                                                    onExperienceModeSelected = { portfolioSettingsViewModel.setExperienceMode(it) },
                                                    onAutoMorningReportChanged = { portfolioSettingsViewModel.setAutoMorningReportEnabled(it) },
                                                    onAutoClosingReportChanged = { portfolioSettingsViewModel.setAutoClosingReportEnabled(it) },
                                                    onDividendExDateReminderChanged = { portfolioSettingsViewModel.setDividendExDateReminderEnabled(it) },
                                                    stockbitStatus = stockbitStatus,
                                                    isCheckingStockbit = isCheckingStockbit,
                                                    onSaveStockbitToken = portfolioSettingsViewModel::updateStockbitAccessToken,
                                                    onSaveStockbitRefreshToken = portfolioSettingsViewModel::updateStockbitRefreshToken,
                                                    onClearStockbitToken = portfolioSettingsViewModel::clearStockbitTokens,
                                                    onCheckStockbitStatus = portfolioSettingsViewModel::checkStockbitStatus,
                                                    onRefreshStockbitSession = portfolioSettingsViewModel::refreshStockbitSessionNow
                                                )
                                            } else {
                                                when (activeTab) {
                                                    MainTab.PASAR -> renderMarketOverview()
                                                    MainTab.SCREENER -> renderScreenerWithSubTabs()
                                                    MainTab.ANALYSIS -> renderAnalysisWithSubTabs()
                                                    MainTab.PORTFOLIO -> renderPortfolioWithSubTabs()
                                                    MainTab.RESEARCH -> renderResearchHub()
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = showSplashIntro,
            exit = fadeOut(animationSpec = tween(420)) + scaleOut(targetScale = 1.04f, animationSpec = tween(420)),
            label = "splash_intro_visibility"
        ) {
            SplashIntroOverlay(
                onFinished = { showSplashIntro = false }
            )
        }
    }
}
