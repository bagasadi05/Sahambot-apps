package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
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
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ai.AiUiState
import com.example.data.local.DataSourceMode
import com.example.data.local.UserSettings
import com.example.data.remote.DynamicServerClient
import com.example.domain.AssistantStockDirective
import com.example.domain.BandarOverlayEvaluator
import com.example.domain.BandarOverlayResult
import com.example.domain.BeiPricing
import com.example.domain.EventCalendarRiskEvaluator
import com.example.domain.EventCalendarRiskResult
import com.example.domain.ForensicQualityEvaluator
import com.example.domain.ForensicQualityReport
import com.example.domain.IdxIcSector
import com.example.domain.IdxSyariahUniverse
import com.example.domain.LiquidityGuardResult
import com.example.domain.LiquidityTradeabilityGuard
import com.example.domain.PersonalAssistantEngine
import com.example.domain.PreTradePortfolioGuard
import com.example.domain.PreTradePortfolioGuardResult
import com.example.domain.SectorRegimeEvaluator
import com.example.domain.SectorRegimeSummary
import com.example.domain.SetupCalibrationEngine
import com.example.domain.StockRelativeStrengthResult
import com.example.ui.components.BuyPackageSubTab
import com.example.ui.components.CompareStocksSubTab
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
import com.example.ui.screens.PortfolioSubTab
import com.example.ui.screens.PortfolioTrackerScreen
import com.example.ui.screens.ResearchHubScreen
import com.example.ui.screens.ScreenerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StockDetailScreen
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.BacktestViewModel
import com.example.ui.viewmodel.PortfolioSettingsViewModel
import com.example.ui.viewmodel.PortfolioSummary
import com.example.ui.viewmodel.PriceAlertUiState
import com.example.ui.viewmodel.ScreenerDetailViewModel
import com.example.ui.viewmodel.SevenLayerViewModel
import com.example.ui.viewmodel.TrackerUiState
import com.example.ui.viewmodel.UiLoadState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

private val SCREENER_SUB_TABS = listOf("Kandidat", "Paket Beli", "Bandingkan")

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
    // Only 2 root-level collections: gate lock/onboarding & top-bar/mode shell.
    // All tab-specific Flow collections live in dedicated tab/slot wrappers below.
    val userSettings by screenerDetailViewModel.defaultSettings.collectAsStateWithLifecycle()
    val loadedSettings by portfolioSettingsViewModel.loadedSettingsFlow.collectAsStateWithLifecycle()

    val haptic = LocalHapticFeedback.current
    var currentTab by rememberSaveable {
        mutableStateOf(
            if (!initialAlertTicker.isNullOrBlank()) MainTab.ANALYSIS
            else resolveTargetTab(initialTargetTab) ?: MainTab.PASAR
        )
    }
    var previousTabBeforeAnalysis by rememberSaveable { mutableStateOf<MainTab?>(null) }
    var screenerSubTab by rememberSaveable { mutableIntStateOf(0) }
    var portfolioSubTab by rememberSaveable { mutableStateOf(PortfolioSubTab.POSITIONS) }
    var showSettingsScreen by rememberSaveable { mutableStateOf(false) }
    var expandServerStockbitOnSettingsOpen by rememberSaveable { mutableStateOf(false) }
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
                },
                experienceMode = userSettings.experienceMode,
                onExperienceModeSelected = sevenLayerViewModel::setExperienceMode,
                syariahOnlyDefault = userSettings.syariahOnlyDefault,
                onSyariahDefaultChanged = portfolioSettingsViewModel::onSyariahDefaultChanged
            )
        } else {
            val resolveHeaderPreview: (String) -> StockHeaderPreview = { rawTicker ->
                val clean = rawTicker.trim().uppercase()
                val currentScreener = screenerDetailViewModel.screenerState.value
                val currentScreenerItems = (currentScreener.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty()
                val currentWatchlist = portfolioSettingsViewModel.watchlist.value
                val currentPortfolio = portfolioSettingsViewModel.portfolioSummary.value
                val fromScreener = currentScreener.sortedItems.firstOrNull { it.ticker.equals(clean, ignoreCase = true) }
                    ?: currentScreenerItems.firstOrNull { it.ticker.equals(clean, ignoreCase = true) }
                val fromWatchlist = currentWatchlist.firstOrNull { it.ticker.equals(clean, ignoreCase = true) }
                val fromPortfolio = (currentPortfolio.matchedPositions +
                    currentPortfolio.activeOpenOrders +
                    currentPortfolio.expiredDayOrders)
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

            // Headless side-effect bridge isolated from the visual Scaffold tree
            SahamBotSideEffectsSlot(
                canRunColdStartFetches = canRunColdStartFetches,
                defaultCapitalIdr = userSettings.defaultCapitalIdr,
                screenerDetailViewModel = screenerDetailViewModel,
                portfolioSettingsViewModel = portfolioSettingsViewModel,
                backtestViewModel = backtestViewModel,
                sevenLayerViewModel = sevenLayerViewModel,
                onShowSnackbar = showFeedbackSnackbar
            )

            if (showSettingsScreen) {
                BackHandler { showSettingsScreen = false }
            }

            var wasSettingsOpen by remember { mutableStateOf(false) }
            LaunchedEffect(showSettingsScreen) {
                if (!showSettingsScreen) {
                    expandServerStockbitOnSettingsOpen = false
                }
                if (wasSettingsOpen && !showSettingsScreen) {
                    val currentDetail = screenerDetailViewModel.detailState.value
                    val activeTicker = currentDetail.selectedTicker
                    if (!activeTicker.isNullOrBlank() && currentDetail.stockbitEnrichment?.available != true) {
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
                    expandServerStockbitOnSettingsOpen = false
                    showSettingsScreen = true
                }
                val navigateToServerStockbitSettings: () -> Unit = {
                    expandServerStockbitOnSettingsOpen = true
                    showSettingsScreen = true
                }

                val navigateByTabIndex: (Int) -> Unit = { idx ->
                    showSettingsScreen = false
                    currentTab = MainTab.entries.getOrElse(idx) { MainTab.PASAR }
                }

                val savePositionWithStatusHandler: (Int, Double, Double, Double, String, String) -> Unit = { lots, entry, sl, tp1, validity, status ->
                    val d = (screenerDetailViewModel.detailState.value.detailState as? UiLoadState.Ready)?.data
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

                val triggerPortfolioAiAudit: () -> Unit = {
                    val snap = screenerDetailViewModel.screenerState.value
                    val regimeData = (snap.regimeState as? UiLoadState.Ready)?.data
                    val screenerItems = (snap.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty()
                    portfolioSettingsViewModel.analyzePortfolioWithAi(regime = regimeData, screenerItems = screenerItems)
                }

                val refreshMarketOverview: () -> Unit = {
                    screenerDetailViewModel.refreshAllMarketData(forceRefresh = true)
                    sevenLayerViewModel.refreshMacroNews(forceRefresh = true)
                    sevenLayerViewModel.refreshIntermarketMacro(forceRefresh = true)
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
                                            indicatorColor = CyanMuted,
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
                                SahamBotTopBarSlot(
                                    currentTab = currentTab,
                                    showSettingsScreen = showSettingsScreen,
                                    showBackButton = showSettingsScreen,
                                    onBackClick = { showSettingsScreen = false },
                                    dataSourceMode = userSettings.dataSourceMode,
                                    defaultCapitalIdr = userSettings.defaultCapitalIdr,
                                    experienceMode = if (!showSettingsScreen) userSettings.experienceMode else null,
                                    onExperienceModeChange = sevenLayerViewModel::setExperienceMode,
                                    screenerDetailViewModel = screenerDetailViewModel,
                                    portfolioSettingsViewModel = portfolioSettingsViewModel,
                                    sevenLayerViewModel = sevenLayerViewModel,
                                    refreshMarketOverview = refreshMarketOverview,
                                    onSettingsClick = navigateToSettings
                                )

                                if (!showSettingsScreen) {
                                    ServerWarmingStatusChipSlot(
                                        currentTab = currentTab,
                                        screenerDetailViewModel = screenerDetailViewModel
                                    )
                                }

                                TriggeredAlertBannerSlot(
                                    portfolioSettingsViewModel = portfolioSettingsViewModel,
                                    onOpenTicker = openTickerAndNavigate
                                )

                                AnimatedContent(
                                    targetState = showSettingsScreen to currentTab,
                                    transitionSpec = {
                                        val (wasSettings, prevTab) = initialState
                                        val (isSettings, nextTab) = targetState
                                        materialScreenTransition(
                                            enteringDetail = !isSettings && nextTab == MainTab.ANALYSIS && prevTab != MainTab.ANALYSIS,
                                            exitingDetail = !wasSettings && prevTab == MainTab.ANALYSIS && nextTab != MainTab.ANALYSIS,
                                            enteringSettings = isSettings && !wasSettings,
                                            exitingSettings = !isSettings && wasSettings,
                                            tabDirection = nextTab.ordinal.compareTo(prevTab.ordinal)
                                        )
                                    },
                                    label = "expanded_content_transition",
                                    modifier = Modifier.weight(1f).fillMaxWidth()
                                ) { (settingsOpen, activeTab) ->
                                    if (settingsOpen) {
                                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                            SettingsTabSlot(
                                                portfolioSettingsViewModel = portfolioSettingsViewModel,
                                                expandServerStockbitOnSettingsOpen = expandServerStockbitOnSettingsOpen,
                                                onOpenOnboarding = { showOnboardingManual = true },
                                                modifier = Modifier.fillMaxWidth().widthIn(max = 680.dp)
                                            )
                                        }
                                    } else {
                                        when (activeTab) {
                                            MainTab.PASAR -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                                MarketTabSlot(
                                                    canRunColdStartFetches = canRunColdStartFetches,
                                                    userSettings = userSettings,
                                                    screenerDetailViewModel = screenerDetailViewModel,
                                                    portfolioSettingsViewModel = portfolioSettingsViewModel,
                                                    sevenLayerViewModel = sevenLayerViewModel,
                                                    refreshMarketOverview = refreshMarketOverview,
                                                    openTickerAndNavigate = openTickerAndNavigate,
                                                    navigateByTabIndex = navigateByTabIndex,
                                                    modifier = Modifier.fillMaxWidth().widthIn(max = 760.dp)
                                                )
                                            }
                                            MainTab.SCREENER, MainTab.PORTFOLIO -> {
                                                Row(modifier = Modifier.fillMaxSize()) {
                                                    Box(modifier = Modifier.weight(0.46f).fillMaxHeight()) {
                                                        if (activeTab == MainTab.SCREENER) {
                                                            ScreenerTabSlot(
                                                                screenerSubTab = screenerSubTab,
                                                                onSelectSubTab = { screenerSubTab = it },
                                                                userSettings = userSettings,
                                                                screenerDetailViewModel = screenerDetailViewModel,
                                                                sevenLayerViewModel = sevenLayerViewModel,
                                                                openTickerAndNavigate = openTickerAndNavigate,
                                                                navigateToSettings = navigateToSettings
                                                            )
                                                        } else {
                                                            PortfolioTabSlot(
                                                                canRunColdStartFetches = canRunColdStartFetches,
                                                                portfolioSubTab = portfolioSubTab,
                                                                onSelectSubTab = { portfolioSubTab = it },
                                                                userSettings = userSettings,
                                                                screenerDetailViewModel = screenerDetailViewModel,
                                                                portfolioSettingsViewModel = portfolioSettingsViewModel,
                                                                sevenLayerViewModel = sevenLayerViewModel,
                                                                triggerPortfolioAiAudit = triggerPortfolioAiAudit,
                                                                openTickerAndNavigate = openTickerAndNavigate,
                                                                navigateToSettings = navigateToSettings,
                                                                onNavigateToScreener = { currentTab = MainTab.SCREENER }
                                                            )
                                                        }
                                                    }
                                                    VerticalDivider(color = HairlineBorder, modifier = Modifier.width(1.dp))
                                                    Box(modifier = Modifier.weight(0.54f).fillMaxHeight()) {
                                                        AnalysisTabSlot(
                                                            userSettings = userSettings,
                                                            activeStockPreview = activeStockPreview,
                                                            screenerDetailViewModel = screenerDetailViewModel,
                                                            portfolioSettingsViewModel = portfolioSettingsViewModel,
                                                            sevenLayerViewModel = sevenLayerViewModel,
                                                            searchTickerInDetail = searchTickerInDetail,
                                                            saveOrderHandler = saveOrderHandler,
                                                            savePositionWithStatusHandler = savePositionWithStatusHandler,
                                                            navigateToSettings = navigateToSettings,
                                                            navigateToServerStockbitSettings = navigateToServerStockbitSettings
                                                        )
                                                    }
                                                }
                                            }
                                            MainTab.ANALYSIS -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                                AnalysisTabSlot(
                                                    userSettings = userSettings,
                                                    activeStockPreview = activeStockPreview,
                                                    screenerDetailViewModel = screenerDetailViewModel,
                                                    portfolioSettingsViewModel = portfolioSettingsViewModel,
                                                    sevenLayerViewModel = sevenLayerViewModel,
                                                    searchTickerInDetail = searchTickerInDetail,
                                                    saveOrderHandler = saveOrderHandler,
                                                    savePositionWithStatusHandler = savePositionWithStatusHandler,
                                                    navigateToSettings = navigateToSettings,
                                                    navigateToServerStockbitSettings = navigateToServerStockbitSettings,
                                                    modifier = Modifier.fillMaxWidth().widthIn(max = 720.dp)
                                                )
                                            }
                                            MainTab.RESEARCH -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                                                ResearchTabSlot(
                                                    canRunColdStartFetches = canRunColdStartFetches,
                                                    userSettings = userSettings,
                                                    backtestViewModel = backtestViewModel,
                                                    sevenLayerViewModel = sevenLayerViewModel,
                                                    openTickerAndNavigate = openTickerAndNavigate,
                                                    navigateByTabIndex = navigateByTabIndex,
                                                    modifier = Modifier.fillMaxWidth().widthIn(max = 760.dp)
                                                )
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
                            Column {
                            SahamBotTopBarSlot(
                                currentTab = currentTab,
                                showSettingsScreen = showSettingsScreen,
                                showBackButton = showSettingsScreen || canPopDetailToPreviousTab,
                                onBackClick = {
                                    if (showSettingsScreen) {
                                        showSettingsScreen = false
                                    } else if (canPopDetailToPreviousTab) {
                                        currentTab = previousTabBeforeAnalysis ?: MainTab.SCREENER
                                        previousTabBeforeAnalysis = null
                                    }
                                },
                                dataSourceMode = userSettings.dataSourceMode,
                                defaultCapitalIdr = userSettings.defaultCapitalIdr,
                                experienceMode = if (!showSettingsScreen && currentTab != MainTab.ANALYSIS) userSettings.experienceMode else null,
                                onExperienceModeChange = sevenLayerViewModel::setExperienceMode,
                                screenerDetailViewModel = screenerDetailViewModel,
                                portfolioSettingsViewModel = portfolioSettingsViewModel,
                                sevenLayerViewModel = sevenLayerViewModel,
                                refreshMarketOverview = refreshMarketOverview,
                                onSettingsClick = navigateToSettings
                            )
                            OhlcvFallbackBannerSlot()
                            }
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
                                            val iconScale by animateFloatAsState(
                                                targetValue = if (selected) 1.12f else 1f,
                                                animationSpec = spring(dampingRatio = 0.65f, stiffness = 520f),
                                                label = "nav_icon_scale_${tab.name}"
                                            )
                                            val iconLiftPx by animateFloatAsState(
                                                targetValue = if (selected) -2.5f else 0f,
                                                animationSpec = spring(dampingRatio = 0.72f, stiffness = 520f),
                                                label = "nav_icon_lift_${tab.name}"
                                            )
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
                                                        modifier = Modifier
                                                            .size(22.dp)
                                                            .graphicsLayer {
                                                                scaleX = iconScale
                                                                scaleY = iconScale
                                                                translationY = iconLiftPx
                                                            }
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
                                                    indicatorColor = CyanMuted,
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
                            if (!showSettingsScreen) {
                                ServerWarmingStatusChipSlot(
                                    currentTab = currentTab,
                                    screenerDetailViewModel = screenerDetailViewModel
                                )
                            }
                            TriggeredAlertBannerSlot(
                                portfolioSettingsViewModel = portfolioSettingsViewModel,
                                onOpenTicker = openTickerAndNavigate
                            )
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
                                                exitingSettings = !isSettings && wasSettings,
                                                tabDirection = nextTab.ordinal.compareTo(prevTab.ordinal)
                                            )
                                        },
                                        label = "compact_content_transition",
                                        modifier = Modifier.fillMaxSize()
                                    ) { (settingsOpen, activeTab) ->
                                        CompositionLocalProvider(LocalAnimatedVisibilityScope provides this@AnimatedContent) {
                                            if (settingsOpen) {
                                                SettingsTabSlot(
                                                    portfolioSettingsViewModel = portfolioSettingsViewModel,
                                                    expandServerStockbitOnSettingsOpen = expandServerStockbitOnSettingsOpen,
                                                    onOpenOnboarding = { showOnboardingManual = true }
                                                )
                                            } else {
                                                when (activeTab) {
                                                    MainTab.PASAR -> MarketTabSlot(
                                                        canRunColdStartFetches = canRunColdStartFetches,
                                                        userSettings = userSettings,
                                                        screenerDetailViewModel = screenerDetailViewModel,
                                                        portfolioSettingsViewModel = portfolioSettingsViewModel,
                                                        sevenLayerViewModel = sevenLayerViewModel,
                                                        refreshMarketOverview = refreshMarketOverview,
                                                        openTickerAndNavigate = openTickerAndNavigate,
                                                        navigateByTabIndex = navigateByTabIndex
                                                    )
                                                    MainTab.SCREENER -> ScreenerTabSlot(
                                                        screenerSubTab = screenerSubTab,
                                                        onSelectSubTab = { screenerSubTab = it },
                                                        userSettings = userSettings,
                                                        screenerDetailViewModel = screenerDetailViewModel,
                                                        sevenLayerViewModel = sevenLayerViewModel,
                                                        openTickerAndNavigate = openTickerAndNavigate,
                                                        navigateToSettings = navigateToSettings
                                                    )
                                                    MainTab.ANALYSIS -> AnalysisTabSlot(
                                                        userSettings = userSettings,
                                                        activeStockPreview = activeStockPreview,
                                                        screenerDetailViewModel = screenerDetailViewModel,
                                                        portfolioSettingsViewModel = portfolioSettingsViewModel,
                                                        sevenLayerViewModel = sevenLayerViewModel,
                                                        searchTickerInDetail = searchTickerInDetail,
                                                        saveOrderHandler = saveOrderHandler,
                                                        savePositionWithStatusHandler = savePositionWithStatusHandler,
                                                        navigateToSettings = navigateToSettings,
                                                        navigateToServerStockbitSettings = navigateToServerStockbitSettings
                                                    )
                                                    MainTab.PORTFOLIO -> PortfolioTabSlot(
                                                        canRunColdStartFetches = canRunColdStartFetches,
                                                        portfolioSubTab = portfolioSubTab,
                                                        onSelectSubTab = { portfolioSubTab = it },
                                                        userSettings = userSettings,
                                                        screenerDetailViewModel = screenerDetailViewModel,
                                                        portfolioSettingsViewModel = portfolioSettingsViewModel,
                                                        sevenLayerViewModel = sevenLayerViewModel,
                                                        triggerPortfolioAiAudit = triggerPortfolioAiAudit,
                                                        openTickerAndNavigate = openTickerAndNavigate,
                                                        navigateToSettings = navigateToSettings,
                                                        onNavigateToScreener = { currentTab = MainTab.SCREENER }
                                                    )
                                                    MainTab.RESEARCH -> ResearchTabSlot(
                                                        canRunColdStartFetches = canRunColdStartFetches,
                                                        userSettings = userSettings,
                                                        backtestViewModel = backtestViewModel,
                                                        sevenLayerViewModel = sevenLayerViewModel,
                                                        openTickerAndNavigate = openTickerAndNavigate,
                                                        navigateByTabIndex = navigateByTabIndex
                                                    )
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

@Composable
private fun SahamBotSideEffectsSlot(
    canRunColdStartFetches: Boolean,
    defaultCapitalIdr: Double,
    screenerDetailViewModel: ScreenerDetailViewModel,
    portfolioSettingsViewModel: PortfolioSettingsViewModel,
    backtestViewModel: BacktestViewModel,
    sevenLayerViewModel: SevenLayerViewModel,
    onShowSnackbar: (String) -> Unit
) {
    val marketSnapshotFlow = remember(screenerDetailViewModel) {
        screenerDetailViewModel.screenerState
            .map { state ->
                val regime = (state.regimeState as? UiLoadState.Ready)?.data
                val items = (state.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty()
                regime to items
            }
            .distinctUntilChanged()
    }
    val detailDataFlow = remember(screenerDetailViewModel) {
        screenerDetailViewModel.detailState
            .map { (it.detailState as? UiLoadState.Ready)?.data }
            .distinctUntilChanged()
    }
    val detailActionFeedbackFlow = remember(screenerDetailViewModel) {
        screenerDetailViewModel.detailState
            .map { it.actionFeedback }
            .distinctUntilChanged()
    }
    val settingsSavedBannerFlow = remember(portfolioSettingsViewModel) {
        portfolioSettingsViewModel.settingsState
            .map { it.savedBanner }
            .distinctUntilChanged()
    }
    val backtestFeedbackFlow = remember(backtestViewModel) {
        backtestViewModel.uiState
            .map { it.feedbackMessage }
            .distinctUntilChanged()
    }
    val sevenLayerFeedbackFlow = remember(sevenLayerViewModel) {
        sevenLayerViewModel.uiState
            .map { it.feedbackBanner }
            .distinctUntilChanged()
    }

    val marketSnapshot by marketSnapshotFlow.collectAsStateWithLifecycle(initialValue = null to emptyList())
    val regimeData = marketSnapshot.first
    val screenerItems = marketSnapshot.second
    val detailData by detailDataFlow.collectAsStateWithLifecycle(initialValue = null)
    val detailActionFeedback by detailActionFeedbackFlow.collectAsStateWithLifecycle(initialValue = null)
    val settingsSavedBanner by settingsSavedBannerFlow.collectAsStateWithLifecycle(initialValue = null)
    val backtestFeedback by backtestFeedbackFlow.collectAsStateWithLifecycle(initialValue = null)
    val sevenLayerFeedback by sevenLayerFeedbackFlow.collectAsStateWithLifecycle(initialValue = null)

    // Automatically run 12-Factor Z-Score, Market Breadth, 11-Sector Rotation, Buy Package & Signal Logging
    LaunchedEffect(canRunColdStartFetches, screenerItems, regimeData, defaultCapitalIdr) {
        if (canRunColdStartFetches && screenerItems.isNotEmpty()) {
            sevenLayerViewModel.onMarketSnapshotUpdated(
                items = screenerItems,
                regime = regimeData,
                capitalIdr = defaultCapitalIdr
            )
        }
    }

    // Automatically build 7-Layer Stock Report + Precomputed Institutional Quant & Empirical Realism Reports off Main Thread
    LaunchedEffect(canRunColdStartFetches, detailData?.ticker, detailData?.asOf, regimeData?.status, defaultCapitalIdr, screenerItems.size) {
        val currentDetail = detailData
        if (canRunColdStartFetches && currentDetail != null) {
            sevenLayerViewModel.loadSevenLayerReportForDetail(
                detail = currentDetail,
                regime = regimeData,
                forceRefreshNews = false,
                capitalIdr = defaultCapitalIdr,
                universeItems = screenerItems
            )
        }
    }

    LaunchedEffect(detailActionFeedback) {
        detailActionFeedback?.takeIf { it.isNotBlank() }?.let(onShowSnackbar)
    }
    LaunchedEffect(settingsSavedBanner) {
        settingsSavedBanner?.takeIf { it.isNotBlank() }?.let(onShowSnackbar)
    }
    LaunchedEffect(backtestFeedback) {
        backtestFeedback?.takeIf { it.isNotBlank() }?.let(onShowSnackbar)
    }
    LaunchedEffect(sevenLayerFeedback) {
        val msg = sevenLayerFeedback?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
        sevenLayerViewModel.clearFeedback()
        onShowSnackbar(msg)
    }
}

@Composable
private fun SahamBotTopBarSlot(
    currentTab: MainTab,
    showSettingsScreen: Boolean,
    showBackButton: Boolean,
    onBackClick: () -> Unit,
    dataSourceMode: DataSourceMode,
    defaultCapitalIdr: Double,
    experienceMode: com.example.data.local.ExperienceMode? = null,
    onExperienceModeChange: ((com.example.data.local.ExperienceMode) -> Unit)? = null,
    screenerDetailViewModel: ScreenerDetailViewModel,
    portfolioSettingsViewModel: PortfolioSettingsViewModel,
    sevenLayerViewModel: SevenLayerViewModel,
    refreshMarketOverview: () -> Unit,
    onSettingsClick: () -> Unit
) {
    val selectedTickerFlow = remember(screenerDetailViewModel) {
        screenerDetailViewModel.detailState
            .map { it.selectedTicker }
            .distinctUntilChanged()
    }
    val selectedTicker = if (!showSettingsScreen && currentTab == MainTab.ANALYSIS) {
        selectedTickerFlow.collectAsStateWithLifecycle(initialValue = null).value
    } else {
        null
    }

    val topBarTitle = when {
        showSettingsScreen -> "Pengaturan"
        currentTab == MainTab.PASAR -> "Pasar BEI"
        currentTab == MainTab.SCREENER -> "Screener"
        currentTab == MainTab.ANALYSIS -> {
            if (!selectedTicker.isNullOrBlank()) selectedTicker else "Analisis"
        }
        currentTab == MainTab.PORTFOLIO -> "Portofolio"
        else -> "Riset"
    }

    val topBarRefresh: (() -> Unit)? = when {
        showSettingsScreen -> null
        currentTab == MainTab.PASAR -> refreshMarketOverview
        currentTab == MainTab.SCREENER -> {
            { screenerDetailViewModel.refreshAllMarketData(forceRefresh = true) }
        }
        currentTab == MainTab.ANALYSIS && !selectedTicker.isNullOrBlank() -> {
            { screenerDetailViewModel.refreshCurrentDetail() }
        }
        currentTab == MainTab.PORTFOLIO -> {
            {
                screenerDetailViewModel.refreshAllMarketData(forceRefresh = true)
                portfolioSettingsViewModel.refreshTrackerReport()
                val matched = portfolioSettingsViewModel.portfolioSummary.value.matchedPositions
                if (matched.isNotEmpty()) {
                    sevenLayerViewModel.refreshPortfolioRisk(
                        positions = matched,
                        totalCapitalIdr = defaultCapitalIdr
                    )
                }
            }
        }
        currentTab == MainTab.RESEARCH -> {
            { sevenLayerViewModel.refreshLiveScorecard() }
        }
        else -> null
    }

    TerminalTopBar(
        title = topBarTitle,
        dataSourceMode = dataSourceMode,
        showBackButton = showBackButton,
        onBackClick = onBackClick,
        onRefreshClick = topBarRefresh,
        showSettingsAction = !showSettingsScreen,
        onSettingsClick = onSettingsClick,
        experienceMode = experienceMode,
        onExperienceModeChange = onExperienceModeChange
    )
}

@Composable
private fun TriggeredAlertBannerSlot(
    portfolioSettingsViewModel: PortfolioSettingsViewModel,
    onOpenTicker: (String) -> Unit
) {
    val priceAlertUiState by portfolioSettingsViewModel.priceAlertUiState.collectAsStateWithLifecycle()
    priceAlertUiState.latestTriggeredBanner?.let { triggered ->
        TriggeredAlertInAppBanner(
            alert = triggered,
            onViewTicker = { ticker ->
                portfolioSettingsViewModel.dismissTriggeredAlertBanner()
                onOpenTicker(ticker)
            },
            onDismiss = portfolioSettingsViewModel::dismissTriggeredAlertBanner
        )
    }
}

@Composable
private fun ServerWarmingStatusChipSlot(
    currentTab: MainTab,
    screenerDetailViewModel: ScreenerDetailViewModel
) {
    val screenerState by screenerDetailViewModel.screenerState.collectAsStateWithLifecycle()
    val detailState by screenerDetailViewModel.detailState.collectAsStateWithLifecycle()

    val isDetailRevalidating = currentTab == MainTab.ANALYSIS && detailState.isStaleWhileRevalidate
    val isScreenerRevalidating = screenerState.isStaleWhileRevalidate
    val visible = isScreenerRevalidating || isDetailRevalidating
    val isWarming = (isScreenerRevalidating && screenerState.isServerWarming) ||
        (isDetailRevalidating && detailState.isServerWarming)
    val isServerMode = screenerState.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER

    AnimatedVisibility(
        visible = visible,
        enter = expandVertically() + fadeIn(animationSpec = tween(180)),
        exit = shrinkVertically() + fadeOut(animationSpec = tween(180)),
        label = "server_warming_chip_visibility"
    ) {
        val accent = if (isWarming && isServerMode) WarmAmber else ElectricCyan
        val bg = if (isWarming && isServerMode) AmberSurface else CyanMuted.copy(alpha = 0.22f)
        val label = if (isWarming && isServerMode) {
            "Server menyala (cold-start) • menampilkan cache"
        } else {
            "Menyegarkan data terbaru • menampilkan cache"
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                color = bg,
                shape = CircleShape,
                border = BorderStroke(0.75.dp, accent.copy(alpha = 0.45f)),
                modifier = Modifier.testTag("server_warming_chip")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.5.dp,
                        color = accent
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MarketTabSlot(
    canRunColdStartFetches: Boolean,
    userSettings: UserSettings,
    screenerDetailViewModel: ScreenerDetailViewModel,
    portfolioSettingsViewModel: PortfolioSettingsViewModel,
    sevenLayerViewModel: SevenLayerViewModel,
    refreshMarketOverview: () -> Unit,
    openTickerAndNavigate: (String) -> Unit,
    navigateByTabIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val screenerState by screenerDetailViewModel.screenerState.collectAsStateWithLifecycle()
    val portfolioSummary by portfolioSettingsViewModel.portfolioSummary.collectAsStateWithLifecycle()
    val sevenLayerState by sevenLayerViewModel.uiState.collectAsStateWithLifecycle()
    val dividends by sevenLayerViewModel.dividends.collectAsStateWithLifecycle()
    val regimeData = (screenerState.regimeState as? UiLoadState.Ready)?.data
    val screenerItems = (screenerState.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty()
    val dailyActionPlan = remember(
        portfolioSummary.matchedPositions,
        screenerItems,
        screenerState.tacticalSummary,
        regimeData
    ) {
        PersonalAssistantEngine.buildDailyActionPlan(
            openPositions = portfolioSummary.matchedPositions,
            screenerItems = screenerItems,
            tacticalSummary = screenerState.tacticalSummary,
            regime = regimeData
        )
    }

    val signalCounts = remember(screenerItems) {
        if (screenerItems.isEmpty()) {
            null
        } else {
            var buy = 0
            var wait = 0
            var avoid = 0
            screenerItems.forEach { item ->
                val v = item.verdict?.uppercase().orEmpty()
                when {
                    v.contains("BUY") || v.contains("ACCUM") || v.contains("LAYAK") -> buy++
                    v.contains("AVOID") || v.contains("HINDARI") || v.contains("SELL") -> avoid++
                    else -> wait++
                }
            }
            Triple(buy, wait, avoid)
        }
    }

    LaunchedEffect(canRunColdStartFetches) {
        if (canRunColdStartFetches && sevenLayerState.intermarketMacro == null && !sevenLayerState.isLoadingIntermarket) {
            sevenLayerViewModel.refreshIntermarketMacro(forceRefresh = false)
        }
    }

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
        onDeleteDividend = portfolioSettingsViewModel::deleteDividend,
        dailyActionPlan = dailyActionPlan,
        sectorRegimeList = screenerState.sectorRegimeList,
        showSectorRegime = userSettings.overlaySectorRegimeEnabled,
        signalCounts = signalCounts
    )
}

@Composable
private fun ScreenerTabSlot(
    screenerSubTab: Int,
    onSelectSubTab: (Int) -> Unit,
    userSettings: UserSettings,
    screenerDetailViewModel: ScreenerDetailViewModel,
    sevenLayerViewModel: SevenLayerViewModel,
    openTickerAndNavigate: (String) -> Unit,
    navigateToSettings: () -> Unit
) {
    val screenerState by screenerDetailViewModel.screenerState.collectAsStateWithLifecycle()
    val detailState by screenerDetailViewModel.detailState.collectAsStateWithLifecycle()
    val watchlistedTickers by screenerDetailViewModel.watchlistedTickers.collectAsStateWithLifecycle()
    val sevenLayerState by sevenLayerViewModel.uiState.collectAsStateWithLifecycle()
    val screenerItems = (screenerState.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty()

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
            SCREENER_SUB_TABS.forEachIndexed { idx, label ->
                val selected = screenerSubTab == idx
                Tab(
                    selected = selected,
                    onClick = { onSelectSubTab(idx) },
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

private data class DetailComputedOverlays(
    val bandarOverlay: BandarOverlayResult? = null,
    val forensicReport: ForensicQualityReport? = null,
    val liquidityGuard: LiquidityGuardResult? = null,
    val sectorRegime: SectorRegimeSummary? = null,
    val eventCalendarRisk: EventCalendarRiskResult? = null,
    val stockRelativeStrength: StockRelativeStrengthResult? = null,
    val preTradePortfolioGuard: PreTradePortfolioGuardResult? = null,
    val assistantDirective: AssistantStockDirective? = null
)

@Composable
private fun AnalysisTabSlot(
    userSettings: UserSettings,
    activeStockPreview: StockHeaderPreview?,
    screenerDetailViewModel: ScreenerDetailViewModel,
    portfolioSettingsViewModel: PortfolioSettingsViewModel,
    sevenLayerViewModel: SevenLayerViewModel,
    searchTickerInDetail: (String) -> Unit,
    saveOrderHandler: (Int, Double, Double, Double, String) -> Unit,
    savePositionWithStatusHandler: (Int, Double, Double, Double, String, String) -> Unit,
    navigateToSettings: () -> Unit,
    navigateToServerStockbitSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val detailState by screenerDetailViewModel.detailState.collectAsStateWithLifecycle()
    val screenerUiState by screenerDetailViewModel.screenerState.collectAsStateWithLifecycle()
    val portfolioSummary by portfolioSettingsViewModel.portfolioSummary.collectAsStateWithLifecycle()
    val isSelectedWatchlisted by screenerDetailViewModel.isSelectedWatchlisted.collectAsStateWithLifecycle()
    val selectedTickerAlerts by screenerDetailViewModel.selectedTickerAlerts.collectAsStateWithLifecycle()
    val sevenLayerState by sevenLayerViewModel.uiState.collectAsStateWithLifecycle()
    val detailData = (detailState.detailState as? UiLoadState.Ready)?.data
    val activeDetailTicker = (detailData?.ticker ?: detailState.selectedTicker)
        ?.trim()
        ?.uppercase()
        ?.removeSuffix(".JK")
        ?.takeIf { it.isNotBlank() }
    val matchedTacticalCandidate = remember(activeDetailTicker, screenerUiState.tacticalSummary.candidates) {
        if (activeDetailTicker == null) {
            null
        } else {
            screenerUiState.tacticalSummary.candidates.firstOrNull { candidate ->
                candidate.item.ticker
                    .trim()
                    .uppercase()
                    .removeSuffix(".JK") == activeDetailTicker
            }
        }
    }
    val regimeData = (screenerUiState.regimeState as? UiLoadState.Ready)?.data
    val screenerItems = (screenerUiState.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty()
    val overlayKey = remember(
        detailData,
        detailState.brokerTrend,
        detailState.stockbitEnrichment,
        detailState.forensicFundamental,
        detailState.calendarEvents,
        screenerItems,
        screenerUiState.sectorRegimeByName,
        regimeData,
        matchedTacticalCandidate,
        portfolioSummary.matchedPositions,
        portfolioSummary.realizedTrades,
        sevenLayerState.activeStockReport,
        sevenLayerState.portfolioRisk,
        userSettings
    ) {
        Any()
    }
    val computedOverlays by produceState(
        initialValue = DetailComputedOverlays(),
        key1 = overlayKey
    ) {
        val detail = detailData
        if (detail == null) {
            value = DetailComputedOverlays()
            return@produceState
        }
        value = withContext(Dispatchers.Default) {
            val bandarOverlay = if (userSettings.overlayBandarEnabled) {
                BandarOverlayEvaluator.evaluate(
                    trendDto = detailState.brokerTrend,
                    latestBandar = detailState.stockbitEnrichment?.takeIf { it.available }?.bandar,
                    currentPrice = detail.price
                )
            } else {
                null
            }
            val forensicReport = if (userSettings.overlayForensicEnabled) {
                ForensicQualityEvaluator.evaluate(
                    ticker = detail.ticker,
                    forensicDto = detailState.forensicFundamental,
                    fundamentalDto = detail.fundamental,
                    sectorFallback = detail.sector
                )
            } else {
                null
            }
            val liquidityGuard = if (userSettings.overlayLiquidityEnabled) {
                LiquidityTradeabilityGuard.evaluate(
                    candles = detail.candles,
                    board = detail.board,
                    orderbook = detailState.stockbitEnrichment?.takeIf { it.available }?.orderbook,
                    warnings = detail.cek?.warnings.orEmpty(),
                    vetoReasons = detail.powerScore?.vetoReasons.orEmpty(),
                    arbGapRisk = detail.levels?.arbGapRisk == true
                )
            } else {
                null
            }
            val detailSector = IdxSyariahUniverse.findMeta(detail.ticker)?.sector
                ?.let { IdxIcSector.fromRawSector(it) }
                ?: IdxIcSector.fromRawSector(detail.sector)
            val sectorRegime = if (userSettings.overlaySectorRegimeEnabled) {
                screenerUiState.sectorRegimeByName[detailSector.name]
            } else {
                null
            }
            val eventCalendarRisk = if (userSettings.overlayCalendarEnabled) {
                EventCalendarRiskEvaluator.evaluate(
                    calendarEvents = detailState.calendarEvents,
                    newsTitles = sevenLayerState.activeStockReport?.newsSummary?.articles?.map { it.title }.orEmpty(),
                    warnings = detail.cek?.warnings.orEmpty(),
                    vetoReasons = detail.powerScore?.vetoReasons.orEmpty()
                )
            } else {
                null
            }
            val matchedItem = screenerItems.firstOrNull { it.ticker.equals(detail.ticker, ignoreCase = true) }
            val sectorPeerRs20d = screenerItems
                .filter { item ->
                    val itemSector = IdxSyariahUniverse.findMeta(item.ticker)?.sector
                        ?.let { IdxIcSector.fromRawSector(it) }
                        ?: IdxIcSector.fromRawSector(item.sector)
                    itemSector == detailSector
                }
                .mapNotNull { it.rsIhsg20d?.takeIf { v -> v.isFinite() } }
            val stockRelativeStrength = SectorRegimeEvaluator.computeRelativeStrength(
                candles = detail.candles,
                sectorPeerRs20dList = sectorPeerRs20d,
                fallbackRs20dVsIhsgPct = matchedItem?.rsIhsg20d
            )
            val setupCalibrationReport = SetupCalibrationEngine.evaluate(portfolioSummary.realizedTrades)
            val setupType = when {
                matchedTacticalCandidate != null -> SetupCalibrationEngine.SETUP_TAKTIS
                else -> SetupCalibrationEngine.normalizeSetupType(detail.cek?.verdict)
            }
            val activeSetupCalibration = setupCalibrationReport.bucketFor(
                setupType = setupType,
                regime = regimeData?.status
            )
            val preTradePortfolioGuard = if (userSettings.overlayPortfolioRiskEnabled) {
                val entry = detail.price?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
                val sl = detail.levels?.sl1xAtr?.takeIf { it.isFinite() && it > 0.0 && it < entry }
                val freeCap = userSettings.effectiveFreeBalanceIdr.coerceAtLeast(1.0)
                val estOrderValueIdr = if (entry > 0.0 && sl != null) {
                    val riskPerShare = (entry - sl).coerceAtLeast(1.0)
                    val riskBudget = freeCap * (userSettings.defaultRiskPct.coerceIn(0.25, 5.0) / 100.0)
                    val lots = (riskBudget / (riskPerShare * BeiPricing.SHARES_PER_LOT)).toInt().coerceAtLeast(1)
                    (lots * BeiPricing.SHARES_PER_LOT * entry).coerceAtMost(freeCap)
                } else {
                    (freeCap * 0.15).coerceAtLeast(0.0)
                }
                PreTradePortfolioGuard.evaluate(
                    candidateTicker = detail.ticker,
                    candidateSectorRaw = detailSector.name,
                    candidateOrderValueIdr = estOrderValueIdr,
                    openPositions = portfolioSummary.matchedPositions,
                    totalCapitalIdr = userSettings.defaultCapitalIdr,
                    regime = regimeData,
                    portfolioRisk = sevenLayerState.portfolioRisk
                )
            } else {
                null
            }
            val openPosition = PersonalAssistantEngine.aggregatePositionsForTicker(
                positions = portfolioSummary.matchedPositions,
                ticker = detail.ticker
            )
            val assistantDirective = PersonalAssistantEngine.evaluateStockDirective(
                detail = detail,
                openPosition = openPosition,
                tacticalCandidate = matchedTacticalCandidate,
                capitalIdr = userSettings.effectiveFreeBalanceIdr,
                riskPerTradePct = userSettings.defaultRiskPct,
                regime = regimeData,
                bandarOverlay = bandarOverlay,
                forensicReport = forensicReport,
                liquidityGuard = liquidityGuard,
                shadowMode = userSettings.overlayShadowMode,
                sectorRegime = sectorRegime,
                eventCalendarRisk = eventCalendarRisk,
                stockRelativeStrength = stockRelativeStrength,
                portfolioGuard = preTradePortfolioGuard,
                setupCalibration = activeSetupCalibration,
                isEnforcementUnlocked = setupCalibrationReport.isEnforcementReady
            )
            DetailComputedOverlays(
                bandarOverlay = bandarOverlay,
                forensicReport = forensicReport,
                liquidityGuard = liquidityGuard,
                sectorRegime = sectorRegime,
                eventCalendarRisk = eventCalendarRisk,
                stockRelativeStrength = stockRelativeStrength,
                preTradePortfolioGuard = preTradePortfolioGuard,
                assistantDirective = assistantDirective
            )
        }
    }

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
            onSendToMuse = screenerDetailViewModel::sendCurrentDetailToMuse,
            onSaveOrderToPortfolio = saveOrderHandler,
            onSavePositionWithStatus = savePositionWithStatusHandler,
            onAnalyzeWithAi = screenerDetailViewModel::analyzeCurrentStockWithAi,
            onRunCatalystAudit = screenerDetailViewModel::runCatalystAuditForCurrent,
            onSendAiChat = screenerDetailViewModel::sendAiChatQuestion,
            onSelectTradingProfile = screenerDetailViewModel::setTradingProfile,
            onOpenSettings = navigateToSettings,
            onOpenServerStockbitSettings = navigateToServerStockbitSettings,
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
                    val snap = screenerDetailViewModel.screenerState.value
                    val regimeData = (snap.regimeState as? UiLoadState.Ready)?.data
                    val screenerItems = (snap.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty()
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
                    if (userSettings.overlayBandarEnabled) {
                        screenerDetailViewModel.refreshBrokerTrend(it, forceRefresh = true)
                    }
                }
            },
            tacticalCandidate = matchedTacticalCandidate,
            assistantDirective = computedOverlays.assistantDirective,
            bandarOverlay = computedOverlays.bandarOverlay,
            forensicReport = computedOverlays.forensicReport,
            eventCalendarRisk = computedOverlays.eventCalendarRisk,
            portfolioGuard = computedOverlays.preTradePortfolioGuard
        )
    }
}

@Composable
private fun PortfolioTabSlot(
    canRunColdStartFetches: Boolean,
    portfolioSubTab: PortfolioSubTab,
    onSelectSubTab: (PortfolioSubTab) -> Unit,
    userSettings: UserSettings,
    screenerDetailViewModel: ScreenerDetailViewModel,
    portfolioSettingsViewModel: PortfolioSettingsViewModel,
    sevenLayerViewModel: SevenLayerViewModel,
    triggerPortfolioAiAudit: () -> Unit,
    openTickerAndNavigate: (String) -> Unit,
    navigateToSettings: () -> Unit,
    onNavigateToScreener: () -> Unit
) {
    // Shared badge/header collections across PortfolioSubTab
    val watchlist by portfolioSettingsViewModel.watchlist.collectAsStateWithLifecycle()
    val portfolioSummary by portfolioSettingsViewModel.portfolioSummary.collectAsStateWithLifecycle()
    val priceAlerts by portfolioSettingsViewModel.priceAlerts.collectAsStateWithLifecycle()
    val hideBalanceFlow = remember(portfolioSettingsViewModel) {
        portfolioSettingsViewModel.settingsState
            .map { it.hidePortfolioBalance }
            .distinctUntilChanged()
    }
    val hideBalance by hideBalanceFlow.collectAsStateWithLifecycle(initialValue = userSettings.hidePortfolioBalance)
    val ihsgChangePctFlow = remember(screenerDetailViewModel) {
        screenerDetailViewModel.screenerState
            .map { (it.regimeState as? UiLoadState.Ready)?.data?.gapPct }
            .distinctUntilChanged()
    }
    val ihsgChangePct by ihsgChangePctFlow.collectAsStateWithLifecycle(initialValue = null)

    // Sub-tab isolated StateFlow collections so inactive tabs never trigger recompositions
    val aiAuditState = if (portfolioSubTab == PortfolioSubTab.POSITIONS) {
        portfolioSettingsViewModel.aiAuditState.collectAsStateWithLifecycle().value
    } else {
        AiUiState.Idle
    }
    val priceAlertUiState = if (portfolioSubTab == PortfolioSubTab.ALERTS) {
        portfolioSettingsViewModel.priceAlertUiState.collectAsStateWithLifecycle().value
    } else {
        PriceAlertUiState()
    }
    val trackerState = if (portfolioSubTab == PortfolioSubTab.TRACKER) {
        portfolioSettingsViewModel.trackerState.collectAsStateWithLifecycle().value
    } else {
        TrackerUiState()
    }
    val setupCalibrationReport = if (portfolioSubTab == PortfolioSubTab.POSITIONS) {
        remember(portfolioSummary.realizedTrades) {
            SetupCalibrationEngine.evaluate(portfolioSummary.realizedTrades)
        }
    } else {
        null
    }

    // Compute Portfolio Risk (VaR95/ES95/Beta/Correlation/Inv-Vol) only on Portfolio tab when positions exist
    LaunchedEffect(canRunColdStartFetches, portfolioSummary.matchedPositions, userSettings.defaultCapitalIdr) {
        if (canRunColdStartFetches && portfolioSummary.matchedPositions.isNotEmpty()) {
            sevenLayerViewModel.refreshPortfolioRisk(
                positions = portfolioSummary.matchedPositions,
                totalCapitalIdr = userSettings.defaultCapitalIdr
            )
        }
    }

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
        hideBalance = hideBalance,
        onToggleHideBalance = portfolioSettingsViewModel::toggleHidePortfolioBalance,
        onEditPosition = portfolioSettingsViewModel::updatePosition,
        onAveragePosition = portfolioSettingsViewModel::averageDownPosition,
        onClosePosition = portfolioSettingsViewModel::closePosition,
        onDeleteRealizedTrade = portfolioSettingsViewModel::deleteRealizedTrade,
        onNavigateToScreener = onNavigateToScreener,
        selectedSubTab = portfolioSubTab,
        onSelectSubTab = onSelectSubTab,
        setupCalibrationReport = setupCalibrationReport,
        experienceMode = userSettings.experienceMode,
        ihsgChangePct = ihsgChangePct,
        riskAndJournalContent = {
            PortfolioRiskJournalSlot(
                portfolioSummary = portfolioSummary,
                defaultCapitalIdr = userSettings.defaultCapitalIdr,
                hideBalance = hideBalance,
                screenerDetailViewModel = screenerDetailViewModel,
                sevenLayerViewModel = sevenLayerViewModel,
                openTickerAndNavigate = openTickerAndNavigate
            )
        }
    )
}

@Composable
private fun PortfolioRiskJournalSlot(
    portfolioSummary: PortfolioSummary,
    defaultCapitalIdr: Double,
    hideBalance: Boolean,
    screenerDetailViewModel: ScreenerDetailViewModel,
    sevenLayerViewModel: SevenLayerViewModel,
    openTickerAndNavigate: (String) -> Unit
) {
    val riskSliceFlow = remember(sevenLayerViewModel) {
        sevenLayerViewModel.uiState
            .map { it.portfolioRisk to it.isLoadingPortfolioRisk }
            .distinctUntilChanged()
    }
    val screenerItemsFlow = remember(screenerDetailViewModel) {
        screenerDetailViewModel.screenerState
            .map { (it.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty() }
            .distinctUntilChanged()
    }
    val riskSlice by riskSliceFlow.collectAsStateWithLifecycle(initialValue = null to false)
    val screenerItems by screenerItemsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    val alertStatusLogs by sevenLayerViewModel.alertStatusLogs.collectAsStateWithLifecycle()

    PortfolioRiskAndJournalSubTab(
        positions = portfolioSummary.matchedPositions,
        screenerItems = screenerItems,
        realizedTrades = portfolioSummary.realizedTrades,
        riskAnalytics = riskSlice.first,
        alertStatusLogs = alertStatusLogs,
        isLoadingRisk = riskSlice.second,
        onRefreshRisk = {
            sevenLayerViewModel.refreshPortfolioRisk(
                portfolioSummary.matchedPositions,
                defaultCapitalIdr
            )
        },
        onOpenTicker = openTickerAndNavigate,
        onCopiedCsv = sevenLayerViewModel::emitFeedback,
        hideBalance = hideBalance
    )
}

@Composable
private fun ResearchTabSlot(
    canRunColdStartFetches: Boolean,
    userSettings: UserSettings,
    backtestViewModel: BacktestViewModel,
    sevenLayerViewModel: SevenLayerViewModel,
    openTickerAndNavigate: (String) -> Unit,
    navigateByTabIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val sevenLayerState by sevenLayerViewModel.uiState.collectAsStateWithLifecycle()
    val signalHistory by sevenLayerViewModel.signalHistory.collectAsStateWithLifecycle()

    LaunchedEffect(canRunColdStartFetches) {
        if (canRunColdStartFetches && sevenLayerState.liveScorecard == null && !sevenLayerState.isLoadingScorecard) {
            sevenLayerViewModel.refreshLiveScorecard()
        }
    }

    ResearchHubScreen(
        experienceMode = userSettings.experienceMode,
        liveScorecard = sevenLayerState.liveScorecard,
        signalHistory = signalHistory,
        isLoadingScorecard = sevenLayerState.isLoadingScorecard,
        onRefreshScorecard = sevenLayerViewModel::refreshLiveScorecard,
        onNavigateTab = navigateByTabIndex,
        backtestContent = {
            BacktestTabSlot(
                backtestViewModel = backtestViewModel,
                openTickerAndNavigate = openTickerAndNavigate
            )
        },
        modifier = modifier,
        walkForwardResult = sevenLayerState.walkForwardResult,
        isRunningWalkForward = sevenLayerState.isRunningWalkForward,
        walkForwardError = sevenLayerState.walkForwardError,
        activeCapitalIdr = userSettings.defaultCapitalIdr,
        onRunWalkForward = {
            sevenLayerViewModel.runWalkForwardPortfolioBacktest(userSettings.defaultCapitalIdr)
        }
    )
}

@Composable
private fun BacktestTabSlot(
    backtestViewModel: BacktestViewModel,
    openTickerAndNavigate: (String) -> Unit
) {
    val backtestState by backtestViewModel.uiState.collectAsStateWithLifecycle()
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
}

@Composable
private fun SettingsTabSlot(
    portfolioSettingsViewModel: PortfolioSettingsViewModel,
    expandServerStockbitOnSettingsOpen: Boolean,
    onOpenOnboarding: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settingsState by portfolioSettingsViewModel.settingsState.collectAsStateWithLifecycle()
    val portfolioSummary by portfolioSettingsViewModel.portfolioSummary.collectAsStateWithLifecycle()
    val stockbitStatus by portfolioSettingsViewModel.stockbitStatus.collectAsStateWithLifecycle()
    val isCheckingStockbit by portfolioSettingsViewModel.isCheckingStockbit.collectAsStateWithLifecycle()
    val setupCalibrationReport = remember(portfolioSummary.realizedTrades) {
        SetupCalibrationEngine.evaluate(portfolioSummary.realizedTrades)
    }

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
        onOpenOnboarding = onOpenOnboarding,
        onExperienceModeSelected = { portfolioSettingsViewModel.setExperienceMode(it) },
        onAutoMorningReportChanged = { portfolioSettingsViewModel.setAutoMorningReportEnabled(it) },
        onAutoClosingReportChanged = { portfolioSettingsViewModel.setAutoClosingReportEnabled(it) },
        onDividendExDateReminderChanged = { portfolioSettingsViewModel.setDividendExDateReminderEnabled(it) },
        onLayakAlarmEnabledChanged = { portfolioSettingsViewModel.setLayakAlarmEnabled(it, context) },
        onLayakAlarmInsistentChanged = { portfolioSettingsViewModel.setLayakAlarmInsistent(it, context) },
        onLayakAlarmIncludeTacticalChanged = { portfolioSettingsViewModel.setLayakAlarmIncludeTactical(it, context) },
        onLiveMonitorServiceEnabledChanged = { portfolioSettingsViewModel.setLiveMonitorServiceEnabled(it, context) },
        onTestLayakAlarm = { portfolioSettingsViewModel.triggerTestLayakAlarm(context) },
        onOverlayBandarChanged = portfolioSettingsViewModel::setOverlayBandarEnabled,
        onOverlayForensicChanged = portfolioSettingsViewModel::setOverlayForensicEnabled,
        onOverlayLiquidityChanged = portfolioSettingsViewModel::setOverlayLiquidityEnabled,
        onOverlayShadowModeChanged = portfolioSettingsViewModel::setOverlayShadowMode,
        onOverlaySectorRegimeChanged = portfolioSettingsViewModel::setOverlaySectorRegimeEnabled,
        onOverlayCalendarChanged = portfolioSettingsViewModel::setOverlayCalendarEnabled,
        onOverlayPortfolioRiskChanged = portfolioSettingsViewModel::setOverlayPortfolioRiskEnabled,
        counterfactualObservedN = setupCalibrationReport.counterfactualObservedN,
        counterfactualMinN = setupCalibrationReport.minCounterfactualN,
        stockbitStatus = stockbitStatus,
        isCheckingStockbit = isCheckingStockbit,
        onSaveStockbitToken = portfolioSettingsViewModel::updateStockbitAccessToken,
        onSaveStockbitRefreshToken = portfolioSettingsViewModel::updateStockbitRefreshToken,
        onClearStockbitToken = portfolioSettingsViewModel::clearStockbitTokens,
        onCheckStockbitStatus = portfolioSettingsViewModel::checkStockbitStatus,
        onRefreshStockbitSession = portfolioSettingsViewModel::refreshStockbitSessionNow,
        initialExpandServerStockbit = expandServerStockbitOnSettingsOpen,
        modifier = modifier
    )
}

@Composable
private fun OhlcvFallbackBannerSlot() {
    val notice by DynamicServerClient.ohlcvFallbackNotice.collectAsState()
    val text = notice ?: return
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { DynamicServerClient.clearOhlcvFallbackNotice() },
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text(
                    text = "Tutup",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
