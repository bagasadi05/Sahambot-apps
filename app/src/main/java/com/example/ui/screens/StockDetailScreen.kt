package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Calculate
import androidx.compose.material.icons.rounded.CandlestickChart
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.TrackChanges
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ai.AiUiState
import com.example.data.local.DataSourceMode
import com.example.data.local.ExperienceMode
import com.example.data.local.PriceAlertEntity
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.remote.StockDetailResponse
import com.example.domain.AssistantAction
import com.example.domain.AssistantOverlayWarning
import com.example.domain.AssistantStockDirective
import com.example.domain.BandarOverlayEvaluator
import com.example.domain.BandarOverlayResult
import com.example.domain.BandarTrendLabel
import com.example.domain.BeiPricing
import com.example.domain.CalendarEventSeverity
import com.example.domain.CalendarRiskFlag
import com.example.domain.DataAvailabilityStatus
import com.example.domain.EventCalendarRiskEvaluator
import com.example.domain.EventCalendarRiskResult
import com.example.domain.ForensicGrade
import com.example.domain.ForensicMetricStatus
import com.example.domain.ForensicQualityEvaluator
import com.example.domain.ForensicQualityReport
import com.example.domain.PreTradePortfolioGuardResult
import com.example.domain.SevenLayerProEngine
import com.example.domain.SevenLayerStockReport
import com.example.domain.TacticalCandidate
import com.example.ui.components.AiStockDecisionCard
import com.example.ui.components.AnalysisSevenLayerDeepPanel
import com.example.ui.components.BacktestSummaryCard
import com.example.ui.components.BandarmologiProxyCard
import com.example.ui.components.BeiLotCalculatorSheet
import com.example.ui.components.BoardBadge
import com.example.ui.components.CircularScoreGauge
import com.example.ui.components.DataSourceInfoCard
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.FivePillarVisualBars
import com.example.ui.components.SignalZoneMeter
import com.example.ui.components.ErrorStateCard
import com.example.ui.components.FivePillarScoreCard
import com.example.ui.components.FourPanelProChart
import com.example.ui.components.IntradayWarningBanner
import com.example.ui.components.MultiTimeframeAndOscillatorsCard
import com.example.ui.components.OfflineCacheBanner
import com.example.ui.components.PriceAlertCreateDialog
import com.example.ui.components.ProFundamentalCard
import com.example.ui.components.ServerSetupPromptCard
import com.example.ui.components.StockDetailSkeleton
import com.example.ui.components.StockbitBandarCard
import com.example.ui.components.StockHeaderPreview
import com.example.ui.components.StockMotionKeys
import com.example.ui.components.SyariahBadge
import com.example.ui.components.TickerActiveAlertsStrip
import com.example.ui.components.VerdictChip
import com.example.ui.components.WarningBanner
import com.example.ui.components.formatVerdictLabel
import com.example.ui.components.materialSharedAxisXTransition
import com.example.ui.components.stockSharedBounds
import com.example.ui.components.stockSharedElement
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PriceHeadlineStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.ChartOverlays
import com.example.ui.viewmodel.ChartTimeframe
import com.example.ui.viewmodel.DetailUiState
import com.example.ui.viewmodel.MuseSendUiState
import com.example.ui.viewmodel.UiLoadState
import java.util.Locale

private val TICKER_SANITIZE_REGEX = Regex("[^A-Z0-9]")

enum class DetailSubTab(val label: String, val testTag: String) {
    SUMMARY_AI("Ringkasan", "detail_tab_summary_ai"),
    CHART_LEVELS("Grafik", "detail_tab_chart_levels"),
    QUANT_PRO("Quant", "detail_tab_quant_pro"),
    NEWS_NLP("Berita", "detail_tab_news_nlp")
}

@Composable
fun StockDetailScreen(
    uiState: DetailUiState,
    userSettings: UserSettings,
    isWatchlisted: Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onSearchTicker: (String) -> Unit,
    onSelectTimeframe: (ChartTimeframe) -> Unit,
    onUpdateOverlays: ((ChartOverlays) -> ChartOverlays) -> Unit,
    onRefresh: () -> Unit,
    onToggleWatchlist: () -> Unit,
    onRecordToTracker: () -> Unit,
    onSaveOrderToPortfolio: (lots: Int, entry: Double, sl: Double, tp1: Double, validity: String) -> Unit,
    onAnalyzeWithAi: (forceRefresh: Boolean) -> Unit,
    onRunCatalystAudit: (forceRefresh: Boolean) -> Unit = {},
    onSendAiChat: (String) -> Unit,
    onSelectTradingProfile: (TradingProfile) -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenServerStockbitSettings: () -> Unit = onOpenSettings,
    previewHeader: StockHeaderPreview? = null,
    tickerAlerts: List<PriceAlertEntity> = emptyList(),
    onCreatePriceAlert: (ticker: String, stockName: String, condition: String, targetPrice: Double, notes: String) -> Unit = { _, _, _, _, _ -> },
    onDeletePriceAlert: (Long) -> Unit = {},
    onRetryAiChat: () -> Unit = {},
    sevenLayerReport: SevenLayerStockReport? = null,
    isLoadingSevenLayer: Boolean = false,
    onRefreshSevenLayerNews: () -> Unit = {},
    onCopiedStockbitTicket: (String) -> Unit = {},
    onRefreshStockbit: (() -> Unit)? = null,
    onSavePositionWithStatus: ((lots: Int, entry: Double, sl: Double, tp1: Double, validity: String, status: String) -> Unit)? = null,
    onSendToMuse: () -> Unit = {},
    tacticalCandidate: TacticalCandidate? = null,
    assistantDirective: AssistantStockDirective? = null,
    bandarOverlay: BandarOverlayResult? = null,
    forensicReport: ForensicQualityReport? = null,
    eventCalendarRisk: EventCalendarRiskResult? = null,
    portfolioGuard: PreTradePortfolioGuardResult? = null,
    initialShowFullAnalysis: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    val context = LocalContext.current
    val activeDetail = (uiState.detailState as? UiLoadState.Ready)?.data
    val activeTickerKey = activeDetail?.ticker ?: uiState.selectedTicker
    var manualTickerInput by remember(uiState.selectedTicker) { mutableStateOf(uiState.selectedTicker.orEmpty()) }
    var showLotCalculator by remember(activeTickerKey) { mutableStateOf(false) }
    var showPriceAlertDialog by remember(activeTickerKey) { mutableStateOf(false) }
    var showQuickSearch by rememberSaveable(uiState.selectedTicker) { mutableStateOf(false) }
    var showFullAnalysis by rememberSaveable(uiState.selectedTicker, initialShowFullAnalysis) {
        mutableStateOf(initialShowFullAnalysis)
    }
    val isBeginnerMode = userSettings.experienceMode == ExperienceMode.PEMULA
    var selectedSubTab by rememberSaveable(uiState.selectedTicker) { mutableStateOf(DetailSubTab.SUMMARY_AI) }
    val effectiveSubTab = if (isBeginnerMode && selectedSubTab == DetailSubTab.QUANT_PRO) {
        DetailSubTab.SUMMARY_AI
    } else {
        selectedSubTab
    }

    LaunchedEffect(isBeginnerMode, selectedSubTab) {
        if (isBeginnerMode && selectedSubTab == DetailSubTab.QUANT_PRO) {
            selectedSubTab = DetailSubTab.SUMMARY_AI
        }
    }

    BackHandler(enabled = showQuickSearch) {
        showQuickSearch = false
    }
    val summaryListState = rememberLazyListState()
    val chartListState = rememberLazyListState()
    val technicalListState = rememberLazyListState()
    val newsListState = rememberLazyListState()
    val shareAnalysisCard: () -> Unit = {
        val readyState = uiState.detailState as? UiLoadState.Ready
        val header = readyState?.data
        if (header != null) {
            val aiSuccess = (uiState.aiDecisionState as? AiUiState.Success)?.data
            val text = buildShareAnalysisText(
                detail = header,
                aiAction = aiSuccess?.verdict?.label,
                aiHeadline = aiSuccess?.executiveSummary,
                dataSourceMode = userSettings.dataSourceMode,
                sourceLabel = readyState.sourceLabel
            )
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "Analisis Saham ${header.ticker} — SahamBot IDX")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            runCatching {
                context.startActivity(Intent.createChooser(sendIntent, "Bagikan Analisis ${header.ticker}"))
            }
        }
    }
    val headerPreview = when {
        activeDetail != null -> StockHeaderPreview(
            ticker = activeDetail.ticker,
            name = activeDetail.name,
            sector = activeDetail.sector,
            board = activeDetail.board,
            isSyariah = activeDetail.isSyariah,
            price = activeDetail.price,
            changePercent = activeDetail.changePercent,
            asOf = activeDetail.asOf
        )
        uiState.detailState is UiLoadState.Loading &&
            previewHeader != null &&
            previewHeader.ticker.equals(uiState.selectedTicker, ignoreCase = true) -> previewHeader
        else -> null
    }

    if (showPriceAlertDialog && headerPreview != null) {
        PriceAlertCreateDialog(
            initialTicker = headerPreview.ticker,
            stockName = headerPreview.name ?: headerPreview.ticker,
            currentPrice = activeDetail?.price ?: headerPreview.price,
            levels = activeDetail?.levels,
            lockTicker = true,
            onDismiss = { showPriceAlertDialog = false },
            onSave = { ticker, name, condition, targetPrice, notes ->
                onCreatePriceAlert(ticker, name, condition, targetPrice, notes)
                showPriceAlertDialog = false
            }
        )
    }

    if (showLotCalculator && activeDetail != null) {
        val levels = activeDetail.levels
        BeiLotCalculatorSheet(
            ticker = activeDetail.ticker,
            defaultCapitalIdr = userSettings.defaultCapitalIdr,
            defaultRiskPct = userSettings.defaultRiskPct,
            initialEntry = levels?.entryPullbackMa20 ?: activeDetail.price ?: 0.0,
            initialStopLoss = levels?.sl1xAtr ?: ((activeDetail.price ?: 0.0) * 0.95),
            initialTp1 = levels?.tp1 ?: ((activeDetail.price ?: 0.0) * 1.06),
            onDismiss = { showLotCalculator = false },
            onSaveOrderToPortfolio = onSaveOrderToPortfolio,
            onSavePositionWithStatus = onSavePositionWithStatus,
            freeBalanceIdr = userSettings.freeBalanceIdr,
            maxPositionCapPct = 0.25,
            isFca = BeiPricing.isFcaBoard(activeDetail.board),
            mlShadowPrediction = uiState.mlShadowTicker?.prediction
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Streamlined Hero Header + Collapsible Ticker Search (maximizes above-the-fold space)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val searchVisible = headerPreview == null || showQuickSearch
                AnimatedVisibility(
                    visible = searchVisible,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (showBackButton) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("detail_back_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                    contentDescription = "Kembali",
                                    tint = TextPrimary
                                )
                            }
                        }
                        OutlinedTextField(
                            value = manualTickerInput,
                            onValueChange = { manualTickerInput = it.uppercase().replace(TICKER_SANITIZE_REGEX, "").take(6) },
                            placeholder = { Text("Cari saham (BBCA, BRIS)", color = TextMuted) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = TextSecondary) },
                            trailingIcon = if (headerPreview != null) {
                                {
                                    IconButton(
                                        onClick = { showQuickSearch = false },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Tutup pencarian",
                                            tint = TextMuted
                                        )
                                    }
                                }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                imeAction = ImeAction.Search
                            ),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    if (manualTickerInput.isNotBlank()) {
                                        showQuickSearch = false
                                        onSearchTicker(manualTickerInput)
                                    }
                                }
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ElectricCyan,
                                unfocusedBorderColor = HairlineBorder,
                                focusedContainerColor = SlateSurface,
                                unfocusedContainerColor = SlateSurface
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("detail_ticker_input")
                        )
                        FilledTonalButton(
                            onClick = {
                                if (manualTickerInput.isNotBlank()) {
                                    showQuickSearch = false
                                    onSearchTicker(manualTickerInput)
                                }
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = CyanMuted,
                                contentColor = ElectricCyan
                            ),
                            modifier = Modifier
                                .heightIn(min = 52.dp)
                                .testTag("detail_lookup_button")
                        ) {
                            Text("Cek", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (uiState.actionFeedback != null) {
                    OfflineCacheBanner(message = uiState.actionFeedback)
                }

                val isReadyState = uiState.detailState is UiLoadState.Ready
                if (!isReadyState && headerPreview != null) {
                    val liveBandarPill = uiState.stockbitEnrichment
                        ?.takeIf { it.available }
                        ?.bandar
                        ?.brokerAccDist
                        ?.takeIf { it.isNotBlank() }
                        ?: activeDetail?.bandarmologi?.phase?.takeIf { it.isNotBlank() }
                    StockDetailHeaderCard(
                        header = headerPreview,
                        isWatchlisted = isWatchlisted,
                        activeAlertCount = tickerAlerts.count { it.isActive },
                        powerScorePct = activeDetail?.powerScore?.pct,
                        hasDecisionData = activeDetail != null,
                        verdict = activeDetail?.cek?.verdict,
                        netRiskReward = activeDetail?.levels?.netRiskRewardRatio,
                        bandarLabel = liveBandarPill,
                        canCalculateLot = activeDetail != null,
                        canShare = activeDetail != null,
                        isSearchOpen = showQuickSearch,
                        onToggleSearch = { showQuickSearch = !showQuickSearch },
                        onOpenLotCalculator = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showLotCalculator = true
                        },
                        onShare = shareAnalysisCard,
                        onToggleWatchlist = onToggleWatchlist,
                        onOpenPriceAlert = { showPriceAlertDialog = true }
                    )
                }
            }

        when (val dState = uiState.detailState) {
            UiLoadState.Idle -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    EmptyStateCard(
                        icon = Icons.Rounded.CandlestickChart,
                        title = "Pilih Saham BEI",
                        subtitle = "Cari kode saham di atas atau pilih emiten populer."
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Emiten Populer",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("BBCA", "BRIS", "TLKM", "INTP").forEach { preset ->
                                FilledTonalButton(
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSearchTicker(preset)
                                    },
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                                    colors = ButtonDefaults.filledTonalButtonColors(
                                        containerColor = SlateSurface,
                                        contentColor = ElectricCyan
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("detail_quick_pick_$preset")
                                ) {
                                    Text(
                                        text = preset,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
            UiLoadState.Loading -> {
                StockDetailSkeleton(showHeaderSkeleton = headerPreview == null)
            }
            is UiLoadState.StandaloneNotice -> {
                Box(modifier = Modifier.padding(16.dp)) {
                    OfflineCacheBanner(message = dState.message)
                }
            }
            is UiLoadState.NeedsConfig -> {
                Box(modifier = Modifier.padding(16.dp)) {
                    ServerSetupPromptCard(
                        message = dState.message,
                        onOpenSettings = onOpenSettings
                    )
                }
            }
            is UiLoadState.Error -> {
                Box(modifier = Modifier.padding(16.dp)) {
                    ErrorStateCard(
                        message = dState.message,
                        onRetry = onRefresh,
                        onOpenSettings = onOpenSettings
                    )
                }
            }
            is UiLoadState.Ready -> {
                val detail = dState.data

                if (!showFullAnalysis) {
                    if (uiState.isRefreshing) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .testTag("detail_refreshing_indicator"),
                            color = ElectricCyan,
                            trackColor = SubtleSurface
                        )
                    }
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .testTag("detail_compact_list"),
                        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 104.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (headerPreview != null) {
                            item(key = "compact_hero_header", contentType = "hero_header") {
                                val liveBandarPill = uiState.stockbitEnrichment
                                    ?.takeIf { it.available }
                                    ?.bandar
                                    ?.brokerAccDist
                                    ?.takeIf { it.isNotBlank() }
                                    ?: detail.bandarmologi?.phase?.takeIf { it.isNotBlank() }
                                StockDetailHeaderCard(
                                    header = headerPreview,
                                    isWatchlisted = isWatchlisted,
                                    activeAlertCount = tickerAlerts.count { it.isActive },
                                    powerScorePct = detail.powerScore?.pct,
                                    hasDecisionData = true,
                                    verdict = detail.cek?.verdict,
                                    netRiskReward = detail.levels?.netRiskRewardRatio,
                                    bandarLabel = liveBandarPill,
                                    canCalculateLot = true,
                                    canShare = true,
                                    isSearchOpen = showQuickSearch,
                                    compactMode = true,
                                    onToggleSearch = { showQuickSearch = !showQuickSearch },
                                    onOpenLotCalculator = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        showLotCalculator = true
                                    },
                                    onShare = shareAnalysisCard,
                                    onToggleWatchlist = onToggleWatchlist,
                                    onOpenPriceAlert = { showPriceAlertDialog = true }
                                )
                            }
                        }
                        item(key = "compact_signal_summary", contentType = "compact_signal") {
                            DetailCompactSignalCard(
                                detail = detail,
                                userSettings = userSettings,
                                assistantDirective = assistantDirective,
                                tacticalCandidate = tacticalCandidate,
                                onExpandFullAnalysis = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    showFullAnalysis = true
                                }
                            )
                        }
                    }
                } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(ObsidianBg)
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Analisis Lengkap",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary
                    )
                    TextButton(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            showFullAnalysis = false
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("detail_collapse_full_analysis_button")
                    ) {
                        Text(
                            text = "Mode Ringkas",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = ElectricCyan
                        )
                    }
                }

                DetailSegmentedBar(
                    selectedSubTab = effectiveSubTab,
                    isBeginnerMode = isBeginnerMode,
                    onSelect = { tab ->
                        if (selectedSubTab != tab) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            selectedSubTab = tab
                        }
                    }
                )

                if (uiState.isRefreshing) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .testTag("detail_refreshing_indicator"),
                        color = ElectricCyan,
                        trackColor = SubtleSurface
                    )
                }

                AnimatedContent(
                    targetState = effectiveSubTab,
                    transitionSpec = {
                        materialSharedAxisXTransition(forward = targetState.ordinal >= initialState.ordinal)
                    },
                    label = "detail_subtab_transition",
                    modifier = Modifier
                        .weight(1f)
                        .clipToBounds()
                ) { currentSubTab ->
                    when (currentSubTab) {
                        DetailSubTab.SUMMARY_AI -> SummaryAndAiSubTab(
                            detail = detail,
                            dState = dState,
                            uiState = uiState,
                            userSettings = userSettings,
                            sevenLayerReport = sevenLayerReport,
                            tacticalCandidate = tacticalCandidate,
                            assistantDirective = assistantDirective,
                            bandarOverlay = bandarOverlay,
                            forensicReport = forensicReport,
                            eventCalendarRisk = eventCalendarRisk,
                            portfolioGuard = portfolioGuard,
                            listState = summaryListState,
                            onRefresh = onRefresh,
                            onSelectTradingProfile = onSelectTradingProfile,
                            onOpenLotCalculator = { showLotCalculator = true },
                            onRecordToTracker = onRecordToTracker,
                            onSendToMuse = onSendToMuse,
                            onAnalyzeWithAi = onAnalyzeWithAi,
                            onRunCatalystAudit = onRunCatalystAudit,
                            onSendAiChat = onSendAiChat,
                            onRetryAiChat = onRetryAiChat,
                            onCopiedStockbitTicket = onCopiedStockbitTicket,
                            onRefreshStockbit = { (onRefreshStockbit ?: onRefresh)() },
                            onOpenSettings = onOpenSettings,
                            onOpenServerStockbitSettings = onOpenServerStockbitSettings,
                            onOpenPriceAlert = { showPriceAlertDialog = true },
                            heroHeaderContent = if (headerPreview != null) {
                                {
                                    val liveBandarPill = uiState.stockbitEnrichment
                                        ?.takeIf { it.available }
                                        ?.bandar
                                        ?.brokerAccDist
                                        ?.takeIf { it.isNotBlank() }
                                        ?: detail.bandarmologi?.phase?.takeIf { it.isNotBlank() }
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        StockDetailHeaderCard(
                                            header = headerPreview,
                                            isWatchlisted = isWatchlisted,
                                            activeAlertCount = tickerAlerts.count { it.isActive },
                                            powerScorePct = detail.powerScore?.pct,
                                            hasDecisionData = true,
                                            verdict = detail.cek?.verdict,
                                            netRiskReward = detail.levels?.netRiskRewardRatio,
                                            bandarLabel = liveBandarPill,
                                            canCalculateLot = true,
                                            canShare = true,
                                            isSearchOpen = showQuickSearch,
                                            onToggleSearch = { showQuickSearch = !showQuickSearch },
                                            onOpenLotCalculator = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                showLotCalculator = true
                                            },
                                            onShare = shareAnalysisCard,
                                            onToggleWatchlist = onToggleWatchlist,
                                            onOpenPriceAlert = { showPriceAlertDialog = true }
                                        )
                                        if (tickerAlerts.isNotEmpty()) {
                                            TickerActiveAlertsStrip(
                                                alerts = tickerAlerts,
                                                onAddAlert = { showPriceAlertDialog = true },
                                                onDeleteAlert = onDeletePriceAlert
                                            )
                                        }
                                    }
                                }
                            } else null
                        )
                        DetailSubTab.CHART_LEVELS -> ChartAndLevelsSubTab(
                            detail = detail,
                            uiState = uiState,
                            listState = chartListState,
                            onSelectTimeframe = onSelectTimeframe,
                            onUpdateOverlays = onUpdateOverlays
                        )
                        DetailSubTab.QUANT_PRO -> QuantAndSevenLayerSubTab(
                            detail = detail,
                            userSettings = userSettings,
                            sevenLayerReport = sevenLayerReport,
                            isLoadingSevenLayer = isLoadingSevenLayer,
                            technicalListState = technicalListState,
                            onRefreshSevenLayerNews = onRefreshSevenLayerNews,
                            onCopiedStockbitTicket = onCopiedStockbitTicket
                        )
                        DetailSubTab.NEWS_NLP -> NewsAndSentimentSubTab(
                            detail = detail,
                            userSettings = userSettings,
                            sevenLayerReport = sevenLayerReport,
                            isLoadingSevenLayer = isLoadingSevenLayer,
                            listState = newsListState,
                            onRefreshNews = onRefreshSevenLayerNews,
                            onCopiedTicket = onCopiedStockbitTicket
                        )
                    }
                }
                }
            }
        }
        }

        if (activeDetail != null) {
            val verdictUpper = activeDetail.cek?.verdict?.uppercase().orEmpty()
            val isBuyVerdict = verdictUpper.contains("BUY") || verdictUpper.contains("ACCUM") || verdictUpper.contains("LAYAK")
            val entryPrice = activeDetail.levels?.entryPullbackMa20 ?: activeDetail.price
            val rrRatio = activeDetail.levels?.netRiskRewardRatio
            Surface(
                color = SlateSurface.copy(alpha = 0.96f),
                tonalElevation = 6.dp,
                shadowElevation = 10.dp,
                border = null,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .testTag("detail_sticky_action_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Beli ${BeiPricing.formatPriceIdr(entryPrice)}",
                            style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                            color = TextPrimary,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (rrRatio != null && rrRatio > 0.0) {
                                "R:R %.1fx".format(rrRatio)
                            } else {
                                formatVerdictLabel(activeDetail.cek?.verdict)
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = if (isBuyVerdict) EmeraldBullish else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = { showPriceAlertDialog = true },
                        shape = CircleShape,
                        contentPadding = PaddingValues(0.dp),
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddAlert,
                            contentDescription = "Pasang alert harga",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Button(
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            showLotCalculator = true
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isBuyVerdict) EmeraldBullish else ElectricCyan,
                            contentColor = if (LocalTerminalColors.current.isDark) ObsidianBg else Color.White
                        ),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(
                            text = "Hitung Lot",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailSegmentedBar(
    selectedSubTab: DetailSubTab,
    isBeginnerMode: Boolean = false,
    onSelect: (DetailSubTab) -> Unit
) {
    val isDark = LocalTerminalColors.current.isDark
    val visibleTabs = remember(isBeginnerMode) {
        if (isBeginnerMode) {
            DetailSubTab.entries.filter { it != DetailSubTab.QUANT_PRO }
        } else {
            DetailSubTab.entries
        }
    }
    Surface(
        color = ObsidianBg,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            visibleTabs.forEach { tab ->
                val isSelected = selectedSubTab == tab
                val pillBg by animateColorAsState(
                    targetValue = if (isSelected) ElectricCyan else ElevatedNavy,
                    animationSpec = spring(),
                    label = "detail_tab_bg_${tab.name}"
                )
                val labelColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        if (isDark) ObsidianBg else Color.White
                    } else {
                        TextSecondary
                    },
                    animationSpec = spring(),
                    label = "detail_tab_fg_${tab.name}"
                )
                Surface(
                    color = pillBg,
                    shape = CircleShape,
                    shadowElevation = 0.dp,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .semantics {
                            role = Role.Tab
                            selected = isSelected
                        }
                        .clickable { onSelect(tab) }
                        .testTag(tab.testTag)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 9.dp)
                    ) {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = labelColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}


@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PersonalAssistantDirectiveCard(
    directive: AssistantStockDirective,
    portfolioGuard: PreTradePortfolioGuardResult? = null,
    modifier: Modifier = Modifier
) {
    val isDark = LocalTerminalColors.current.isDark
    val (accentColor, containerColor, badgeTextColor) = when (directive.action) {
        AssistantAction.BELI,
        AssistantAction.JUAL_AMBIL_PROFIT -> Triple(
            EmeraldBullish,
            EmeraldSurface.copy(alpha = 0.55f),
            if (isDark) ObsidianBg else Color.White
        )
        AssistantAction.BELI_TAKTIS,
        AssistantAction.TAHAN_NAIKKAN_SL,
        AssistantAction.TAHAN_TUNGGU -> Triple(
            WarmAmber,
            AmberSurface.copy(alpha = 0.52f),
            if (isDark) ObsidianBg else TextPrimary
        )
        AssistantAction.JUAL_CUT_LOSS,
        AssistantAction.HINDARI -> Triple(
            CoralBearish,
            CoralSurface.copy(alpha = 0.52f),
            if (isDark) ObsidianBg else Color.White
        )
        AssistantAction.TAHAN_PANTAU -> Triple(
            ElectricCyan,
            CyanMuted.copy(alpha = 0.42f),
            if (isDark) ObsidianBg else Color.White
        )
    }

    val summaryChips = remember(directive) {
        buildList {
            if (directive.hasOpenPosition) {
                directive.positionLots?.takeIf { it > 0 }?.let { add("Posisi $it lot") }
                directive.positionAvgEntryIdr?.takeIf { it.isFinite() && it > 0.0 }?.let {
                    add("Avg ${BeiPricing.formatPriceIdr(it)}")
                }
                directive.unrealizedPnlPct?.takeIf { it.isFinite() }?.let {
                    add("PnL ${BeiPricing.formatPercent(it)}")
                }
                directive.unrealizedPnlIdr?.takeIf { it.isFinite() }?.let {
                    add(BeiPricing.formatIdr(it))
                }
                directive.sellLotsSuggested?.takeIf { it > 0 }?.let {
                    add("Jual $it lot")
                }
                directive.trailingStopIdr?.takeIf { it.isFinite() && it > 0.0 }?.let {
                    add("SL Baru ${BeiPricing.formatPriceIdr(it)}")
                } ?: directive.stopLossIdr?.takeIf { it.isFinite() && it > 0.0 }?.let {
                    add("SL ${BeiPricing.formatPriceIdr(it)}")
                }
                directive.takeProfit1Idr?.takeIf { it.isFinite() && it > 0.0 }?.let {
                    add("TP1 ${BeiPricing.formatPriceIdr(it)}")
                }
            } else {
                directive.recommendedLots?.takeIf { it > 0 }?.let { add("Lot $it") }
                directive.entryPriceIdr?.takeIf { it.isFinite() && it > 0.0 }?.let {
                    add("Entry ${BeiPricing.formatPriceIdr(it)}")
                }
                directive.stopLossIdr?.takeIf { it.isFinite() && it > 0.0 }?.let {
                    add("SL ${BeiPricing.formatPriceIdr(it)}")
                }
                directive.takeProfit1Idr?.takeIf { it.isFinite() && it > 0.0 }?.let {
                    add("TP1 ${BeiPricing.formatPriceIdr(it)}")
                }
            }
        }
    }
    val topReasons = remember(directive.reasons) {
        directive.reasons.map { it.trim() }.filter { it.isNotEmpty() }.take(3)
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("assistant_directive_card"),
        color = containerColor,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Ringkasan Keputusan",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    color = accentColor,
                    shape = CircleShape,
                    modifier = Modifier
                        .semantics(mergeDescendants = true) {}
                        .testTag("assistant_directive_badge")
                ) {
                    Text(
                        text = directive.action.shortBadge,
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.Bold,
                        color = badgeTextColor,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = directive.headline,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary
            )

            if (summaryChips.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    summaryChips.forEach { chip ->
                        Surface(
                            color = SlateSurface.copy(alpha = 0.85f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.75.dp, HairlineBorder)
                        ) {
                            Text(
                                text = chip,
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (directive.actionSteps.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    directive.actionSteps.forEachIndexed { idx, step ->
                        val cleanStep = step.trim()
                        if (cleanStep.isNotEmpty()) {
                            Text(
                                text = "${idx + 1}. $cleanStep",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            if (topReasons.isNotEmpty()) {
                HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.7f))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    topReasons.forEach { reason ->
                        Text(
                            text = "• $reason",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            val hasEntryRefinement = directive.entryZoneLowIdr != null ||
                directive.entryZoneHighIdr != null ||
                directive.structuralInvalidationIdr != null ||
                directive.priceVsVwap20Pct != null ||
                directive.isChasingWarning ||
                directive.rs60dVsIhsgPct != null ||
                directive.rs20dVsSectorPct != null ||
                directive.rs60dVsSectorPct != null
            val hasExtraTechnicalDetails = hasEntryRefinement ||
                directive.overlayWarnings.isNotEmpty() ||
                portfolioGuard != null ||
                !directive.portfolioGuardSummary.isNullOrBlank() ||
                !directive.setupCalibrationSummary.isNullOrBlank() ||
                !directive.shadowModeAdvisoryNote.isNullOrBlank() ||
                !directive.originalVerdict.isNullOrBlank()
            var expandTechnicalDetails by rememberSaveable(directive.ticker) { mutableStateOf(false) }

            if (hasExtraTechnicalDetails) {
                HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.6f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expandTechnicalDetails = !expandTechnicalDetails }
                        .padding(vertical = 4.dp)
                        .testTag("assistant_directive_details_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (expandTechnicalDetails) "Sembunyikan Detail Risiko & Teknis" else "Lihat Detail Risiko & Teknis",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = ElectricCyan
                    )
                    Icon(
                        imageVector = if (expandTechnicalDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expandTechnicalDetails) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (hasEntryRefinement) {
                val entryZoneLow = directive.entryZoneLowIdr?.takeIf { it.isFinite() && it > 0.0 }
                val entryZoneHigh = directive.entryZoneHighIdr?.takeIf { it.isFinite() && it > 0.0 }
                val invIdr = directive.structuralInvalidationIdr?.takeIf { it.isFinite() && it > 0.0 }
                val vwapPct = directive.priceVsVwap20Pct?.takeIf { it.isFinite() }
                val rs60Ihsg = directive.rs60dVsIhsgPct?.takeIf { it.isFinite() }
                val rsSector = (directive.rs20dVsSectorPct ?: directive.rs60dVsSectorPct)?.takeIf { it.isFinite() }
                val refinementChips = buildList {
                    if (entryZoneLow != null && entryZoneHigh != null) {
                        add("Zona Entry (MA20–VWAP20) ${BeiPricing.formatPriceIdr(entryZoneLow)}–${BeiPricing.formatPriceIdr(entryZoneHigh)}")
                    } else if (entryZoneLow != null) {
                        add("Zona Entry ${BeiPricing.formatPriceIdr(entryZoneLow)}")
                    } else if (entryZoneHigh != null) {
                        add("Zona Entry ${BeiPricing.formatPriceIdr(entryZoneHigh)}")
                    }
                    if (invIdr != null) {
                        add("Invalidasi ${BeiPricing.formatPriceIdr(invIdr)}")
                    }
                    if (vwapPct != null) {
                        add("vs VWAP20 ${String.format(Locale.US, "%+.1f%%", vwapPct)}")
                    }
                    if (rs60Ihsg != null) {
                        add("RS 60D vs IHSG ${String.format(Locale.US, "%+.1f%%", rs60Ihsg)}")
                    }
                    if (rsSector != null) {
                        add("RS vs Sektor ${String.format(Locale.US, "%+.1f%%", rsSector)}")
                    }
                }
                HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.7f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assistant_entry_refinement_section"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Zona Entry & Kekuatan Relatif",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (directive.isChasingWarning) {
                            Spacer(modifier = Modifier.width(6.dp))
                            val chasingText = vwapPct?.let {
                                "Chasing ${String.format(Locale.US, "%+.1f%%", it)} VWAP20"
                            } ?: "Chasing >+5% VWAP20"
                            Surface(
                                color = CoralSurface.copy(alpha = 0.85f),
                                shape = CircleShape,
                                border = BorderStroke(0.75.dp, CoralBearish.copy(alpha = 0.65f)),
                                modifier = Modifier
                                    .semantics(mergeDescendants = true) {}
                                    .testTag("assistant_chasing_badge")
                            ) {
                                Text(
                                    text = chasingText,
                                    style = MonoLabelSmallStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = CoralBearish,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    if (refinementChips.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            refinementChips.forEach { chipText ->
                                Surface(
                                    color = SlateSurface.copy(alpha = 0.9f),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(0.75.dp, HairlineBorder)
                                ) {
                                    Text(
                                        text = chipText,
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.SemiBold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }

                    directive.entryRefinementNote?.takeIf { it.isNotBlank() }?.let { note ->
                        Text(
                            text = note,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            if (directive.overlayWarnings.isNotEmpty()) {
                var showAllOverlayWarnings by remember(directive.ticker, directive.overlayWarnings.size) {
                    mutableStateOf(false)
                }
                val visibleWarnings = if (showAllOverlayWarnings) {
                    directive.overlayWarnings
                } else {
                    directive.overlayWarnings.take(3)
                }
                val hiddenCount = (directive.overlayWarnings.size - 3).coerceAtLeast(0)

                HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.7f))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assistant_overlay_warnings_section"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Peringatan Overlay (${directive.overlayWarnings.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (directive.overlayShadowMode) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = AmberSurface.copy(alpha = 0.85f),
                                shape = CircleShape,
                                border = BorderStroke(0.75.dp, WarmAmber.copy(alpha = 0.6f)),
                                modifier = Modifier.semantics(mergeDescendants = true) {}.testTag("assistant_overlay_shadow_badge")
                            ) {
                                Text(
                                    text = "Shadow Mode • Advisory",
                                    style = MonoLabelSmallStyle,
                                    fontWeight = FontWeight.SemiBold,
                                    color = WarmAmber,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    visibleWarnings.forEach { warning ->
                        OverlayWarningItemRow(warning = warning)
                    }

                    if (hiddenCount > 0) {
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showAllOverlayWarnings = !showAllOverlayWarnings }
                                .padding(horizontal = 4.dp)
                        ) {
                            Text(
                                text = if (showAllOverlayWarnings) {
                                    "Sembunyikan peringatan tambahan"
                                } else {
                                    "Lihat $hiddenCount peringatan lainnya"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = ElectricCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            val hasPortfolioGuardSection = portfolioGuard != null ||
                !directive.portfolioGuardSummary.isNullOrBlank() ||
                !directive.setupCalibrationSummary.isNullOrBlank() ||
                !directive.shadowModeAdvisoryNote.isNullOrBlank()
            if (hasPortfolioGuardSection) {
                HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.7f))
                val guardAlert = portfolioGuard?.hasAnyWarning == true
                val guardBadgeColor = if (guardAlert) WarmAmber else EmeraldBullish
                val guardBadgeBg = if (guardAlert) AmberSurface.copy(alpha = 0.72f) else EmeraldSurface.copy(alpha = 0.55f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assistant_portfolio_guard_section"),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Guard Portofolio & Kalibrasi Setup",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (portfolioGuard != null) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Surface(
                                color = guardBadgeBg,
                                shape = CircleShape,
                                border = BorderStroke(0.75.dp, guardBadgeColor.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .semantics(mergeDescendants = true) {}
                                    .testTag("assistant_portfolio_guard_status_badge")
                            ) {
                                Text(
                                    text = if (guardAlert) "Waspada Risiko" else "Portofolio Aman",
                                    style = MonoLabelSmallStyle,
                                    fontWeight = FontWeight.SemiBold,
                                    color = guardBadgeColor,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    if (portfolioGuard != null) {
                        val corrDisplay = portfolioGuard.maxPairwiseCorrelation?.let { c ->
                            val peer = portfolioGuard.correlatedTicker?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""
                            String.format(Locale.US, "%.2f%s", c, peer)
                        } ?: "N/A"
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Surface(
                                color = if (portfolioGuard.isBetaExposureBreached) CoralSurface.copy(alpha = 0.55f) else SubtleSurface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    0.75.dp,
                                    if (portfolioGuard.isBetaExposureBreached) CoralBearish.copy(alpha = 0.6f) else HairlineBorder
                                ),
                                modifier = Modifier.semantics(mergeDescendants = true) {}
                            ) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Beta-Adjusted Exposure: %.2fx / %.1fx",
                                        portfolioGuard.postTradeBetaExposure,
                                        portfolioGuard.betaLimit
                                    ),
                                    style = MonoLabelSmallStyle,
                                    color = if (portfolioGuard.isBetaExposureBreached) CoralBearish else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Surface(
                                color = if (portfolioGuard.isCorrelationWarning) AmberSurface.copy(alpha = 0.55f) else SubtleSurface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    0.75.dp,
                                    if (portfolioGuard.isCorrelationWarning) WarmAmber.copy(alpha = 0.6f) else HairlineBorder
                                ),
                                modifier = Modifier.semantics(mergeDescendants = true) {}
                            ) {
                                Text(
                                    text = "Max Pairwise Correlation: $corrDisplay",
                                    style = MonoLabelSmallStyle,
                                    color = if (portfolioGuard.isCorrelationWarning) WarmAmber else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                            Surface(
                                color = if (portfolioGuard.isSectorCapBreached) CoralSurface.copy(alpha = 0.55f) else SubtleSurface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(
                                    0.75.dp,
                                    if (portfolioGuard.isSectorCapBreached) CoralBearish.copy(alpha = 0.6f) else HairlineBorder
                                ),
                                modifier = Modifier.semantics(mergeDescendants = true) {}
                            ) {
                                Text(
                                    text = String.format(
                                        Locale.US,
                                        "Post-Trade Sector Weight: %.1f%% (%s)",
                                        portfolioGuard.postTradeSectorWeightPct,
                                        portfolioGuard.candidateSector.labelId
                                    ),
                                    style = MonoLabelSmallStyle,
                                    color = if (portfolioGuard.isSectorCapBreached) CoralBearish else TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    directive.portfolioGuardSummary?.takeIf { it.isNotBlank() }?.let { guardSummary ->
                        Text(
                            text = guardSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }

                    directive.setupCalibrationSummary?.takeIf { it.isNotBlank() }?.let { calNote ->
                        Text(
                            text = "Kalibrasi Setup: $calNote",
                            style = MaterialTheme.typography.bodySmall,
                            color = ElectricCyan
                        )
                    }

                    directive.shadowModeAdvisoryNote?.takeIf { it.isNotBlank() }?.let { advisory ->
                        Text(
                            text = advisory,
                            style = MaterialTheme.typography.labelSmall,
                            color = WarmAmber
                        )
                    }
                }
            }

            directive.originalVerdict?.takeIf { it.isNotBlank() }?.let { verdict ->
                Text(
                    text = "Verdict v1: $verdict",
                    style = MonoLabelSmallStyle,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
                }
            }
        }
    }
}

@Composable
private fun OverlayWarningItemRow(
    warning: AssistantOverlayWarning,
    modifier: Modifier = Modifier
) {
    val severityUpper = warning.severity.uppercase(Locale.US)
    val (accent, bg) = when (severityUpper) {
        "CRITICAL" -> CoralBearish to CoralSurface.copy(alpha = 0.55f)
        "HIGH" -> WarmAmber to AmberSurface.copy(alpha = 0.52f)
        else -> ElectricCyan to SlateSurface.copy(alpha = 0.78f)
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = bg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.75.dp, accent.copy(alpha = 0.5f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = accent.copy(alpha = 0.18f),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "L${warning.level} $severityUpper",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                Text(
                    text = warning.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = warning.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailTacticalBanner(
    candidate: TacticalCandidate,
    fallbackVerdict: String?,
    modifier: Modifier = Modifier
) {
    val isDark = LocalTerminalColors.current.isDark
    val originalVerdict = candidate.item.verdict?.takeIf { it.isNotBlank() }
        ?: fallbackVerdict?.takeIf { it.isNotBlank() }
        ?: "WAIT"

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .testTag("detail_tactical_banner"),
        color = AmberSurface.copy(alpha = 0.52f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.48f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Kandidat Taktis (Risk-Off)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = WarmAmber,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Verdict Asli: $originalVerdict",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMuted,
                    maxLines = 1
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    color = WarmAmber,
                    shape = CircleShape
                ) {
                    Text(
                        text = "TAKTIS · ${candidate.lotScaleLabel}",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.Bold,
                        color = if (isDark) ObsidianBg else TextPrimary,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Text(
                    text = "RawPower ${candidate.effectiveRawPower}",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldBullish,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                Text(
                    text = "RS20D ${BeiPricing.formatPercent(candidate.rsIhsg20d)}",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = ElectricCyan,
                    maxLines = 1,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
            }

            if (candidate.tightStopLossNote.isNotBlank()) {
                Text(
                    text = candidate.tightStopLossNote,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = TextPrimary
                )
            }

            Text(
                text = "Bukan sinyal BUY reguler — disiplin ukuran lot defensif (25–50% lot normal) dan Stop Loss ketat selama rezim IHSG Risk-Off.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ForensicQualityCard(
    report: ForensicQualityReport,
    bandarOverlay: BandarOverlayResult? = null,
    isLoadingForensic: Boolean = false,
    modifier: Modifier = Modifier
) {
    val gradeAccent = when (report.grade) {
        ForensicGrade.A, ForensicGrade.B -> EmeraldBullish
        ForensicGrade.C -> WarmAmber
        ForensicGrade.D -> CoralBearish
        ForensicGrade.UNAVAILABLE -> TextMuted
    }
    val gradeSurface = when (report.grade) {
        ForensicGrade.A, ForensicGrade.B -> EmeraldSurface.copy(alpha = 0.65f)
        ForensicGrade.C -> AmberSurface.copy(alpha = 0.65f)
        ForensicGrade.D -> CoralSurface.copy(alpha = 0.65f)
        ForensicGrade.UNAVAILABLE -> ElevatedNavy
    }
    val statusAccent = when (report.dataStatus) {
        DataAvailabilityStatus.COMPLETE -> EmeraldBullish
        DataAvailabilityStatus.PARTIAL -> WarmAmber
        DataAvailabilityStatus.INSUFFICIENT_HISTORY,
        DataAvailabilityStatus.UNAVAILABLE -> TextMuted
    }
    val hasFlagsOrWarnings = report.redFlags.isNotEmpty() ||
        report.checks.any { it.status == ForensicMetricStatus.WARNING }
    val hasCompleteChecklist = report.dataStatus == DataAvailabilityStatus.COMPLETE &&
        report.checks.isNotEmpty()
    var expanded by remember(report.ticker, hasFlagsOrWarnings, hasCompleteChecklist) {
        mutableStateOf(hasFlagsOrWarnings || hasCompleteChecklist)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, gradeAccent.copy(alpha = 0.45f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("detail_forensic_quality_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Kualitas & Forensik Fundamental",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = report.completenessLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = gradeSurface,
                        shape = CircleShape,
                        border = BorderStroke(0.75.dp, gradeAccent.copy(alpha = 0.65f))
                    ) {
                        val gradeText = if (report.grade == ForensicGrade.UNAVAILABLE) {
                            "Grade N/A"
                        } else {
                            val scoreSuffix = report.scorePct?.let { " • $it%" }.orEmpty()
                            "Grade ${report.grade.name}$scoreSuffix"
                        }
                        Text(
                            text = gradeText,
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = gradeAccent,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Tutup detail forensik" else "Buka detail forensik",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(
                    color = ElevatedNavy,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(0.75.dp, statusAccent.copy(alpha = 0.5f))
                ) {
                    Text(
                        text = "Data: ${report.dataStatus.labelId}",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.SemiBold,
                        color = statusAccent,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                if (report.isFinancialSector) {
                    Surface(
                        color = CyanMuted.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(0.75.dp, ElectricCyan.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = "Sektor Keuangan",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.SemiBold,
                            color = ElectricCyan,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                if (isLoadingForensic) {
                    Surface(
                        color = ElevatedNavy,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "Memuat forensik...",
                            style = MonoLabelSmallStyle,
                            color = TextMuted,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                if (bandarOverlay != null) {
                    val bandarAccent = when {
                        bandarOverlay.dataStatus != DataAvailabilityStatus.COMPLETE -> TextMuted
                        bandarOverlay.trendLabel == BandarTrendLabel.AKUMULASI_KONSISTEN ||
                            bandarOverlay.trendLabel == BandarTrendLabel.AKUMULASI_AWAL -> EmeraldBullish
                        bandarOverlay.trendLabel == BandarTrendLabel.DISTRIBUSI_BERAT -> CoralBearish
                        else -> ElectricCyan
                    }
                    Surface(
                        color = ElevatedNavy,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(0.75.dp, bandarAccent.copy(alpha = 0.55f)),
                        modifier = Modifier.testTag("detail_bandar_trend_chip")
                    ) {
                        Text(
                            text = "Bandar 3D/5D: ${bandarOverlay.statusBadgeText}",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.SemiBold,
                            color = bandarAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (report.per != null || report.pbv != null || report.sectorMedianPer != null || report.sectorMedianPbv != null) {
                Surface(
                    color = ElevatedNavy.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.75.dp, HairlineBorder.copy(alpha = 0.65f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "PER vs Median Sektor",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            val perVal = report.per?.let { String.format(Locale.US, "%.1fx", it) } ?: "N/A"
                            val medPerVal = report.sectorMedianPer?.let { String.format(Locale.US, "%.1fx", it) } ?: "N/A"
                            val perDelta = report.relativePerDiscountPct?.let { pct ->
                                val sign = if (pct >= 0.0) "+" else ""
                                " ($sign${String.format(Locale.US, "%.0f%%", pct)})"
                            }.orEmpty()
                            Text(
                                text = "$perVal vs $medPerVal$perDelta",
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "PBV vs Median Sektor",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted
                            )
                            val pbvVal = report.pbv?.let { String.format(Locale.US, "%.2fx", it) } ?: "N/A"
                            val medPbvVal = report.sectorMedianPbv?.let { String.format(Locale.US, "%.2fx", it) } ?: "N/A"
                            val pbvDelta = report.relativePbvDiscountPct?.let { pct ->
                                val sign = if (pct >= 0.0) "+" else ""
                                " ($sign${String.format(Locale.US, "%.0f%%", pct)})"
                            }.orEmpty()
                            Text(
                                text = "$pbvVal vs $medPbvVal$pbvDelta",
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (report.checks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    report.checks.forEach { check ->
                        val checkColor = when (check.status) {
                            ForensicMetricStatus.HEALTHY -> EmeraldBullish
                            ForensicMetricStatus.NEUTRAL -> ElectricCyan
                            ForensicMetricStatus.WARNING -> CoralBearish
                            ForensicMetricStatus.NOT_AVAILABLE -> TextMuted
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(1.dp)
                            ) {
                                Text(
                                    text = check.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = check.note,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = check.valueDisplay,
                                    style = MonoLabelSmallStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    maxLines = 1
                                )
                                Surface(
                                    color = checkColor.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = check.status.labelId,
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.SemiBold,
                                        color = checkColor,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (report.redFlags.isNotEmpty()) {
                Surface(
                    color = CoralSurface.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.75.dp, CoralBearish.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Red Flag Forensik (${report.redFlags.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = CoralBearish
                        )
                        report.redFlags.take(3).forEach { flag ->
                            Text(
                                text = "• $flag",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }

            bandarOverlay?.avgPriceCautionNote?.takeIf { it.isNotBlank() }?.let { caution ->
                Text(
                    text = "Catatan Bandar: $caution",
                    style = MaterialTheme.typography.bodySmall,
                    color = WarmAmber
                )
            }

            Text(
                text = report.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SummaryAndAiSubTab(
    detail: StockDetailResponse,
    dState: UiLoadState.Ready<StockDetailResponse>,
    uiState: DetailUiState,
    userSettings: UserSettings,
    sevenLayerReport: SevenLayerStockReport?,
    tacticalCandidate: TacticalCandidate? = null,
    assistantDirective: AssistantStockDirective? = null,
    bandarOverlay: BandarOverlayResult? = null,
    forensicReport: ForensicQualityReport? = null,
    eventCalendarRisk: EventCalendarRiskResult? = null,
    portfolioGuard: PreTradePortfolioGuardResult? = null,
    listState: LazyListState,
    onRefresh: () -> Unit,
    onSelectTradingProfile: (TradingProfile) -> Unit,
    onOpenLotCalculator: () -> Unit,
    onRecordToTracker: () -> Unit,
    onSendToMuse: () -> Unit = {},
    onAnalyzeWithAi: (forceRefresh: Boolean) -> Unit,
    onRunCatalystAudit: (forceRefresh: Boolean) -> Unit = {},
    onSendAiChat: (String) -> Unit,
    onRetryAiChat: () -> Unit = {},
    onCopiedStockbitTicket: (String) -> Unit = {},
    onRefreshStockbit: () -> Unit = onRefresh,
    onOpenSettings: () -> Unit = {},
    onOpenServerStockbitSettings: () -> Unit = onOpenSettings,
    onOpenPriceAlert: () -> Unit = {},
    heroHeaderContent: (@Composable () -> Unit)? = null
) {
    val clipboard = LocalClipboardManager.current
    val isBeginnerMode = userSettings.experienceMode == ExperienceMode.PEMULA
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("detail_summary_list"),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (heroHeaderContent != null) {
            item(key = "detail_scrollable_hero_header", contentType = "hero_header") {
                heroHeaderContent()
            }
        }
        if (assistantDirective != null) {
            item(key = "assistant_directive_card", contentType = "assistant_directive") {
                PersonalAssistantDirectiveCard(
                    directive = assistantDirective,
                    portfolioGuard = portfolioGuard
                )
            }
        }
        val alreadyShownInDirective = assistantDirective?.action == AssistantAction.BELI_TAKTIS
        if (tacticalCandidate != null && !alreadyShownInDirective) {
            item(key = "detail_tactical_banner", contentType = "tactical_banner") {
                DetailTacticalBanner(
                    candidate = tacticalCandidate,
                    fallbackVerdict = detail.cek?.verdict
                )
            }
        }
        item(key = "detail_compact_status_strip", contentType = "data_source") {
            var expandedStatus by remember(detail.ticker) { mutableStateOf(false) }
            val isNonSyariahWarn = !detail.isSyariah && userSettings.syariahOnlyDefault
            val detailLevels = detail.levels
            val hasArbRisk = detailLevels?.arbGapRisk == true
            val cacheNotice = dState.notice?.takeIf { dState.isFromCache }
            val hasCacheNotice = cacheNotice != null
            val allVetos = detail.powerScore?.vetoReasons.orEmpty()
            val hasHardVeto = hasArbRisk || allVetos.any(::isHardVetoReason)
            val hasSoftVeto = !hasHardVeto && (allVetos.isNotEmpty() || isNonSyariahWarn || hasCacheNotice)
            val statusChips = buildList {
                add(if (userSettings.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER) "Server" else "Standalone")
                if (detail.isIntradayBar) add("Intraday")
                if (hasCacheNotice) add("Cache")
                if (isNonSyariahWarn) add("Non-Syariah")
                if (hasArbRisk) add("Risiko ARB")
            }
            val stripTint = when {
                hasHardVeto -> CoralSurface.copy(alpha = 0.45f)
                hasSoftVeto -> AmberSurface.copy(alpha = 0.35f)
                else -> SlateSurface
            }
            val accentDot = when {
                hasHardVeto -> CoralBearish
                hasSoftVeto -> WarmAmber
                else -> EmeraldBullish
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = { expandedStatus = !expandedStatus },
                    shape = RoundedCornerShape(14.dp),
                    color = stripTint,
                    border = null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(accentDot)
                            )
                            Text(
                                text = statusChips.joinToString(" • "),
                                style = MaterialTheme.typography.labelMedium,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = if (expandedStatus) "Tutup" else "Info",
                            style = MaterialTheme.typography.labelSmall,
                            color = ElectricCyan,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                AnimatedVisibility(visible = expandedStatus) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DataSourceInfoCard(
                            ticker = detail.ticker,
                            dataSourceMode = userSettings.dataSourceMode,
                            sourceLabel = dState.sourceLabel,
                            fetchedAtMillis = dState.fetchedAtMillis,
                            candleAsOf = detail.asOf,
                            isFromCache = dState.isFromCache,
                            isIntradayBar = detail.isIntradayBar,
                            hasFundamentals = detail.fundamental != null,
                            onRefresh = onRefresh
                        )
                        if (cacheNotice != null) {
                            OfflineCacheBanner(message = cacheNotice)
                        }
                        if (isNonSyariahWarn) {
                            WarningBanner(
                                title = "Non-Syariah (Di Luar DES)",
                                message = "Mode Syariah aktif — sinyal beli ditahan.",
                                isCritical = false
                            )
                        }
                        if (detail.isIntradayBar) {
                            IntradayWarningBanner(asOf = detail.asOf)
                        }
                        if (hasArbRisk) {
                            val arbPct = detailLevels.arbLimitPct?.toInt() ?: BeiPricing.arbLimitPctForPrice(
                                detail.price ?: 1000.0,
                                BeiPricing.isFcaBoard(detail.board)
                            ).toInt()
                            val boardLabel = if (BeiPricing.isFcaBoard(detail.board)) "FCA $arbPct%" else "ARB $arbPct%"
                            WarningBanner(
                                title = "Risiko Gap $boardLabel",
                                message = "Jarak SL mendekati batas $boardLabel — kecilkan lot.",
                                isCritical = true
                            )
                        }
                    }
                }
            }
        }

        val waitVetos = detail.powerScore?.vetoReasons.orEmpty()
        val verdictStr = detail.cek?.verdict?.uppercase().orEmpty()
        val isAvoidVerdict = verdictStr.contains("HINDARI") || verdictStr.contains("AVOID")
        val showWhyWaiting = assistantDirective == null && !isAvoidVerdict && (
            waitVetos.isNotEmpty() ||
                verdictStr.contains("WAIT") ||
                verdictStr.contains("TUNGGU") ||
                verdictStr.contains("HOLD")
            )
        if (showWhyWaiting) {
            item(key = "detail_why_waiting", contentType = "why_waiting") {
                WhyWaitingUnlockCard(
                    detail = detail,
                    vetos = waitVetos,
                    onWatchZone = onOpenPriceAlert
                )
            }
        }

        // Core Actionable Plan FIRST: Entry / SL / TP1 & Lot Estimation right below Hero & Status
        item(key = "detail_eligibility_levels", contentType = "eligibility_levels") {
            val ticketSizing = computeOrderTicketSizing(
                detail = detail,
                userSettings = userSettings,
                sevenLayerReport = sevenLayerReport
            )
            EligibilityAndLevelsCard(
                detail = detail,
                isBeginnerMode = isBeginnerMode,
                stockbitBandarLabel = uiState.stockbitEnrichment
                    ?.takeIf { it.available }
                    ?.bandar
                    ?.brokerAccDist,
                estimatedLots = ticketSizing.estLots,
                onCopyOrderTicket = {
                    val ticket = buildStockbitOrderTicketText(
                        detail = detail,
                        userSettings = userSettings,
                        sevenLayerReport = sevenLayerReport
                    )
                    clipboard.setText(AnnotatedString(ticket))
                    onCopiedStockbitTicket("Tiket order ${detail.ticker} siap Stockbit disalin!")
                }
            )
        }

        // Progressive Disclosure: Gemini AI Decision & Chat (compact 1-line header, tap to expand)
        item(key = "detail_ai_decision", contentType = "ai_decision") {
            val aiBadge = when (val st = uiState.aiDecisionState) {
                is AiUiState.Loading -> "Menganalisis..."
                is AiUiState.Success -> st.data.verdict.label
                is AiUiState.Error -> "Perlu Ulang"
                else -> "Ketuk Analisis"
            }
            com.example.ui.components.CollapsibleSectionCard(
                title = "Analisis & Tanya AI",
                subtitle = "Verdict AI, skenario entry & chat interaktif",
                icon = Icons.Rounded.AutoAwesome,
                badgeText = aiBadge,
                badgeColor = ElectricCyan,
                iconTint = ElectricCyan,
                initiallyExpanded = uiState.aiDecisionState is AiUiState.Success || uiState.aiDecisionState is AiUiState.Loading,
                saveKey = "detail_ai_${detail.ticker}",
                headerTestTag = "detail_ai_collapsible_header"
            ) {
                AiStockDecisionCard(
                    ticker = detail.ticker,
                    decisionState = uiState.aiDecisionState,
                    chatMessages = uiState.aiChatMessages,
                    isChatStreaming = uiState.isAiChatStreaming,
                    chatError = uiState.aiChatError,
                    canRetryChat = !uiState.lastFailedChatQuestion.isNullOrBlank(),
                    onRetryChat = onRetryAiChat,
                    selectedProfile = userSettings.tradingProfile,
                    onSelectProfile = onSelectTradingProfile,
                    onAnalyzeClick = onAnalyzeWithAi,
                    onSendChatQuestion = onSendAiChat,
                    onOpenLotCalculator = onOpenLotCalculator
                )
            }
        }

        // Progressive Disclosure: Fase 2/4 ML Shadow v2.1 + Bull-vs-Bear Catalyst Auditor
        val shadowPred = uiState.mlShadowTicker?.prediction
        val shadowAudit = uiState.mlShadowTicker?.catalystAudit
        val showShadowSection = userSettings.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER &&
            (uiState.isLoadingMlShadow || shadowPred != null || shadowAudit != null || uiState.isRunningCatalystAudit)
        if (showShadowSection) {
            item(key = "detail_ml_shadow", contentType = "ml_shadow") {
                val shadowBadge = when {
                    shadowPred != null -> String.format(Locale.US, "P %.0f%% · R %.0f%%", shadowPred.beatIhsgProbPct, shadowPred.csRankPct)
                    uiState.isLoadingMlShadow -> "Memuat..."
                    else -> "SHADOW"
                }
                val shadowSub = shadowAudit?.verdict?.let { "Katalis AI: $it" }
                    ?: "Skor probabilistik 20H & debat Bull vs Bear"
                com.example.ui.components.CollapsibleSectionCard(
                    title = "ML Shadow v2.1 & Katalis",
                    subtitle = shadowSub,
                    icon = Icons.Rounded.AutoAwesome,
                    badgeText = shadowBadge,
                    badgeColor = VioletPoc,
                    iconTint = VioletPoc,
                    initiallyExpanded = false,
                    saveKey = "detail_ml_shadow_${detail.ticker}",
                    headerTestTag = "detail_ml_shadow_collapsible_header"
                ) {
                    com.example.ui.components.MlShadowProbabilisticCard(
                        ticker = detail.ticker,
                        shadowResponse = uiState.mlShadowTicker,
                        isLoading = uiState.isLoadingMlShadow,
                        isRunningCatalystAudit = uiState.isRunningCatalystAudit,
                        catalystAuditError = uiState.catalystAuditError,
                        isServerMode = userSettings.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER,
                        onRunCatalystAudit = onRunCatalystAudit
                    )
                }
            }
        }

        if (!isBeginnerMode && detail.pillarScores != null) {
            item(key = "detail_five_pillars", contentType = "five_pillars") {
                com.example.ui.components.CollapsibleSectionCard(
                    title = "Skor 5 Pilar Teknikal",
                    subtitle = "Tren, momentum, volume, volatilitas & struktur",
                    icon = Icons.Rounded.Insights,
                    badgeText = detail.powerScore?.pct?.let { "$it/100" },
                    badgeColor = EmeraldBullish,
                    iconTint = EmeraldBullish,
                    initiallyExpanded = false,
                    saveKey = "detail_five_pillars_${detail.ticker}",
                    headerTestTag = "detail_five_pillars_collapsible_header"
                ) {
                    FivePillarScoreCard(
                        pillars = detail.pillarScores,
                        oscillators = detail.oscillators,
                        levels = detail.levels,
                        distFrom52wHighPct = detail.distFrom52wHighPct,
                        newsPinScore = sevenLayerReport?.newsSummary?.newsPinScore
                            ?: sevenLayerReport?.powerScore3Pin?.newsPin
                    )
                }
            }
        }

        // Always render Stockbit Bandarmology & Orderbook card (never silently vanish)
        item(key = "detail_stockbit_bandar", contentType = "stockbit_bandar") {
            val sbAvailable = uiState.stockbitEnrichment?.available == true
            val sbBadge = when {
                uiState.isLoadingStockbit -> "Memuat..."
                sbAvailable -> "Aktif"
                uiState.stockbitEnrichment?.reason?.contains("TOKEN", ignoreCase = true) == true -> "Token Expired"
                else -> "Ketuk"
            }
            com.example.ui.components.CollapsibleSectionCard(
                title = "Bandarmology & Orderbook",
                subtitle = "Broker summary, akumulasi bandar & bid/offer",
                icon = Icons.Rounded.Insights,
                badgeText = sbBadge,
                badgeColor = if (sbAvailable) EmeraldBullish else WarmAmber,
                iconTint = if (sbAvailable) EmeraldBullish else WarmAmber,
                initiallyExpanded = sbAvailable,
                saveKey = "detail_stockbit_${detail.ticker}",
                headerTestTag = "detail_stockbit_collapsible_header"
            ) {
                StockbitBandarCard(
                    enrichment = uiState.stockbitEnrichment,
                    isLoading = uiState.isLoadingStockbit,
                    onRefresh = onRefreshStockbit,
                    onOpenSettings = onOpenServerStockbitSettings,
                    fallbackLastPrice = detail.price
                )
            }
        }

        val effectiveBandarOverlay = bandarOverlay ?: if (userSettings.overlayBandarEnabled && uiState.brokerTrend != null) {
            BandarOverlayEvaluator.evaluate(
                trendDto = uiState.brokerTrend,
                latestBandar = uiState.stockbitEnrichment?.takeIf { it.available }?.bandar,
                currentPrice = detail.price
            )
        } else {
            null
        }
        val effectiveForensicReport = forensicReport ?: if (
            userSettings.overlayForensicEnabled &&
            (uiState.forensicFundamental != null || detail.fundamental != null)
        ) {
            ForensicQualityEvaluator.evaluate(
                ticker = detail.ticker,
                forensicDto = uiState.forensicFundamental,
                fundamentalDto = detail.fundamental,
                sectorFallback = detail.sector
            )
        } else {
            null
        }
        if (effectiveForensicReport != null) {
            item(key = "detail_forensic_quality", contentType = "forensic_quality") {
                com.example.ui.components.CollapsibleSectionCard(
                    title = "Kualitas Forensik & Fundamental",
                    subtitle = "Skor kesehatan keuangan & kualitas laba",
                    icon = Icons.Rounded.VerifiedUser,
                    badgeText = if (effectiveForensicReport.grade == com.example.domain.ForensicGrade.UNAVAILABLE) "N/A" else "Grade ${effectiveForensicReport.grade.name}",
                    badgeColor = ElectricCyan,
                    iconTint = ElectricCyan,
                    initiallyExpanded = false,
                    saveKey = "detail_forensic_${detail.ticker}",
                    headerTestTag = "detail_forensic_collapsible_header"
                ) {
                    ForensicQualityCard(
                        report = effectiveForensicReport,
                        bandarOverlay = effectiveBandarOverlay,
                        isLoadingForensic = uiState.isLoadingForensic
                    )
                }
            }
        }

        val effectiveEventCalendarRisk = eventCalendarRisk ?: if (
            userSettings.overlayCalendarEnabled &&
            uiState.calendarEvents != null
        ) {
            EventCalendarRiskEvaluator.evaluate(
                calendarEvents = uiState.calendarEvents,
                newsTitles = sevenLayerReport?.newsSummary?.articles?.map { it.title }.orEmpty(),
                warnings = detail.cek?.warnings.orEmpty(),
                vetoReasons = detail.powerScore?.vetoReasons.orEmpty()
            )
        } else {
            null
        }
        if (effectiveEventCalendarRisk != null) {
            item(key = "detail_event_calendar", contentType = "event_calendar") {
                com.example.ui.components.CollapsibleSectionCard(
                    title = "Kalender Aksi Korporasi (WIB)",
                    subtitle = "Dividen, RUPS & jadwal katalis emiten",
                    icon = Icons.Rounded.Schedule,
                    badgeText = when { effectiveEventCalendarRisk.hasHighRiskEvent -> "RISIKO TINGGI"; effectiveEventCalendarRisk.hasCautionEvent -> "WASPADA"; else -> "AMAN" },
                    badgeColor = WarmAmber,
                    iconTint = WarmAmber,
                    initiallyExpanded = false,
                    saveKey = "detail_calendar_${detail.ticker}",
                    headerTestTag = "detail_calendar_collapsible_header"
                ) {
                    EventCalendarWibCard(
                        risk = effectiveEventCalendarRisk,
                        isLoading = uiState.isLoadingCalendar
                    )
                }
            }
        }

        item(key = "detail_muse_send", contentType = "muse_send") {
            val museBadge = when (uiState.museSendState) {
                is MuseSendUiState.AlreadySent -> "Terkirim"
                MuseSendUiState.Sending -> "Mengirim..."
                MuseSendUiState.Ready -> "Siap"
                else -> "Opsional"
            }
            com.example.ui.components.CollapsibleSectionCard(
                title = "Kirim Sinyal ke Muse",
                subtitle = "Catat sinyal otomatis ke ledger Muse",
                icon = Icons.AutoMirrored.Rounded.Send,
                badgeText = museBadge,
                badgeColor = ElectricCyan,
                iconTint = ElectricCyan,
                initiallyExpanded = false,
                saveKey = "detail_muse_${detail.ticker}",
                headerTestTag = "detail_muse_collapsible_header"
            ) {
                MuseSendSignalCard(
                    ticker = detail.ticker,
                    museSendState = uiState.museSendState,
                    onSendToMuse = onSendToMuse,
                    onOpenSettings = onOpenSettings
                )
            }
        }

        if (userSettings.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER) {
            item(key = "detail_record_tracker", contentType = "action_button") {
                OutlinedButton(
                    onClick = onRecordToTracker,
                    enabled = !uiState.isTrackingSubmitting,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.55f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("record_to_tracker_button")
                ) {
                    Icon(
                        Icons.Rounded.TrackChanges,
                        contentDescription = null,
                        tint = EmeraldBullish,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = if (uiState.isTrackingSubmitting) "Menyimpan ke Rapor..." else "Catat Sinyal ke Rapor",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = EmeraldBullish,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MuseSendSignalCard(
    ticker: String,
    museSendState: MuseSendUiState,
    onSendToMuse: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val isDark = LocalTerminalColors.current.isDark
    val containerColor = when (museSendState) {
        is MuseSendUiState.AlreadySent -> EmeraldSurface.copy(alpha = if (isDark) 0.42f else 0.72f)
        is MuseSendUiState.Unavailable -> AmberSurface.copy(alpha = if (isDark) 0.35f else 0.65f)
        is MuseSendUiState.Error -> CoralSurface.copy(alpha = if (isDark) 0.38f else 0.68f)
        MuseSendUiState.Ready, MuseSendUiState.Sending -> SlateSurface
    }
    val borderColor = when (museSendState) {
        is MuseSendUiState.AlreadySent -> EmeraldBullish.copy(alpha = 0.45f)
        is MuseSendUiState.Unavailable -> WarmAmber.copy(alpha = 0.45f)
        is MuseSendUiState.Error -> CoralBearish.copy(alpha = 0.45f)
        MuseSendUiState.Ready, MuseSendUiState.Sending -> ElectricCyan.copy(alpha = 0.35f)
    }
    val statusColor = when (museSendState) {
        is MuseSendUiState.AlreadySent -> EmeraldBullish
        is MuseSendUiState.Unavailable -> WarmAmber
        is MuseSendUiState.Error -> CoralBearish
        MuseSendUiState.Ready, MuseSendUiState.Sending -> TextSecondary
    }
    val statusText = when (museSendState) {
        MuseSendUiState.Ready -> "Siap kirim sinyal $ticker ke Muse melalui ledger deduplikasi otomatis."
        MuseSendUiState.Sending -> "Menyinkronkan sinyal $ticker ke Muse..."
        is MuseSendUiState.AlreadySent -> {
            val prefix = if (museSendState.justSent) "Terkirim ke Muse" else "Sudah dikirim ke Muse"
            val meta = buildList {
                if (museSendState.verdict.isNotBlank()) add(museSendState.verdict)
                if (museSendState.sentAtWibLabel.isNotBlank()) add(museSendState.sentAtWibLabel)
                if (museSendState.priceDate.isNotBlank()) add("Data ${museSendState.priceDate}")
            }
            if (meta.isNotEmpty()) "$prefix • ${meta.joinToString(" • ")}" else prefix
        }
        is MuseSendUiState.Unavailable -> museSendState.message
        is MuseSendUiState.Error -> museSendState.message
    }
    val buttonEnabled = museSendState is MuseSendUiState.Ready || museSendState is MuseSendUiState.Error
    val buttonLabel = when (museSendState) {
        MuseSendUiState.Sending -> "Mengirim ke Muse..."
        is MuseSendUiState.AlreadySent -> "Sudah Dikirim ke Muse"
        MuseSendUiState.Ready,
        is MuseSendUiState.Unavailable,
        is MuseSendUiState.Error -> "Kirim ke Muse"
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("muse_send_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    val headerIcon = when (museSendState) {
                        is MuseSendUiState.AlreadySent -> Icons.Rounded.CheckCircle
                        is MuseSendUiState.Unavailable -> Icons.Rounded.WarningAmber
                        is MuseSendUiState.Error -> Icons.Rounded.ErrorOutline
                        MuseSendUiState.Ready, MuseSendUiState.Sending -> Icons.AutoMirrored.Rounded.Send
                    }
                    val headerTint = when (museSendState) {
                        is MuseSendUiState.AlreadySent -> EmeraldBullish
                        is MuseSendUiState.Unavailable -> WarmAmber
                        is MuseSendUiState.Error -> CoralBearish
                        MuseSendUiState.Ready, MuseSendUiState.Sending -> ElectricCyan
                    }
                    Icon(
                        imageVector = headerIcon,
                        contentDescription = null,
                        tint = headerTint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Muse Signal Ledger",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (museSendState is MuseSendUiState.Unavailable && museSendState.requiresServerSetup) {
                    OutlinedButton(
                        onClick = onOpenSettings,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.6f)),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("muse_send_settings_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = null,
                            tint = WarmAmber,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Pengaturan",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = WarmAmber
                        )
                    }
                }
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = statusColor,
                modifier = Modifier.testTag("muse_send_status_text")
            )

            Button(
                onClick = onSendToMuse,
                enabled = buttonEnabled,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (museSendState is MuseSendUiState.Error) CoralBearish else ElectricCyan,
                    contentColor = if (isDark) ObsidianBg else Color.White,
                    disabledContainerColor = when (museSendState) {
                        is MuseSendUiState.AlreadySent -> EmeraldBullish.copy(alpha = 0.18f)
                        else -> ElevatedNavy
                    },
                    disabledContentColor = when (museSendState) {
                        is MuseSendUiState.AlreadySent -> EmeraldBullish
                        else -> TextMuted
                    }
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("kirim_ke_muse_button")
            ) {
                when (museSendState) {
                    MuseSendUiState.Sending -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = ElectricCyan
                        )
                    }
                    is MuseSendUiState.AlreadySent -> {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = buttonLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChartAndLevelsSubTab(
    detail: StockDetailResponse,
    uiState: DetailUiState,
    listState: LazyListState,
    onSelectTimeframe: (ChartTimeframe) -> Unit,
    onUpdateOverlays: ((ChartOverlays) -> ChartOverlays) -> Unit
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "chart_timeframes", contentType = "chart_timeframes") {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChartTimeframe.entries.forEach { tf ->
                    val selected = uiState.timeframe == tf
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectTimeframe(tf) },
                        shape = CircleShape,
                        label = {
                            Text(tf.label, style = MaterialTheme.typography.labelSmall)
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = SlateSurface,
                            labelColor = TextSecondary,
                            selectedContainerColor = CyanMuted,
                            selectedLabelColor = ElectricCyan
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = HairlineBorder.copy(alpha = 0.6f),
                            selectedBorderColor = Color.Transparent
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("timeframe_${tf.name}")
                    )
                }
            }
        }

        item(key = "chart_four_panel", contentType = "four_panel_chart") {
            FourPanelProChart(
                candles = detail.candles,
                levels = detail.levels,
                overlays = uiState.overlays,
                onUpdateOverlays = { next -> onUpdateOverlays { next } }
            )
        }
    }
}

@Composable
private fun QuantAndSevenLayerSubTab(
    detail: StockDetailResponse,
    userSettings: UserSettings,
    sevenLayerReport: SevenLayerStockReport?,
    isLoadingSevenLayer: Boolean,
    technicalListState: LazyListState,
    onRefreshSevenLayerNews: () -> Unit,
    onCopiedStockbitTicket: (String) -> Unit
) {
    var selectedSection by rememberSaveable(detail.ticker) { mutableIntStateOf(0) }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            listOf("7-Lapisan & Quant", "Indikator & Backtest").forEachIndexed { idx, label ->
                val selected = selectedSection == idx
                FilterChip(
                    selected = selected,
                    onClick = { selectedSection = idx },
                    shape = CircleShape,
                    label = {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SlateSurface,
                        labelColor = TextSecondary,
                        selectedContainerColor = CyanMuted,
                        selectedLabelColor = ElectricCyan
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = HairlineBorder.copy(alpha = 0.6f),
                        selectedBorderColor = ElectricCyan.copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.minimumInteractiveComponentSize()
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            if (selectedSection == 0) {
                AnalysisSevenLayerDeepPanel(
                    report = sevenLayerReport,
                    isLoading = isLoadingSevenLayer,
                    experienceMode = userSettings.experienceMode,
                    capitalIdr = userSettings.defaultCapitalIdr,
                    onRefreshNews = onRefreshSevenLayerNews,
                    onCopiedTicket = onCopiedStockbitTicket,
                    detail = detail
                )
            } else {
                TechnicalAndProSubTab(
                    detail = detail,
                    listState = technicalListState
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NewsAndSentimentSubTab(
    detail: StockDetailResponse,
    userSettings: UserSettings,
    sevenLayerReport: SevenLayerStockReport?,
    isLoadingSevenLayer: Boolean,
    listState: LazyListState,
    onRefreshNews: () -> Unit,
    onCopiedTicket: (String) -> Unit
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val newsSummary = sevenLayerReport?.newsSummary

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (isLoadingSevenLayer) {
            item(key = "news_loading_indicator", contentType = "loading_indicator") {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = ElectricCyan
                )
            }
        }

        item(key = "news_sentiment_summary", contentType = "news_summary") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = null
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Sentimen Berita NLP",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                text = "Berita RSS • Aksi Korporasi",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onRefreshNews,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("news_tab_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Segarkan Berita",
                                tint = ElectricCyan
                            )
                        }
                    }

                    if (newsSummary == null) {
                        Text(
                            text = if (isLoadingSevenLayer) {
                                "Memuat berita & sentimen ${detail.ticker}..."
                            } else {
                                "Ketuk tombol di bawah untuk memuat berita ${detail.ticker}."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        FilledTonalButton(
                            onClick = onRefreshNews,
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = CyanMuted,
                                contentColor = ElectricCyan
                            ),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Muat Berita ${detail.ticker}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        val (overallFg, overallBg) = sentimentColors(newsSummary.overallLabel)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(color = overallBg, shape = CircleShape) {
                                Text(
                                    text = "Sentimen ${newsSummary.overallLabel.labelId}",
                                    color = overallFg,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                            Text(
                                text = "Skor Berita: ${newsSummary.newsPinScore}/100",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                color = SubtleSurface,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("Positif", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    Text("${newsSummary.positiveCount}", style = MetricValueStyle, color = EmeraldBullish)
                                }
                            }
                            Surface(
                                color = SubtleSurface,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("Netral", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    Text("${newsSummary.neutralCount}", style = MetricValueStyle, color = TextSecondary)
                                }
                            }
                            Surface(
                                color = SubtleSurface,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("Negatif", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    Text("${newsSummary.negativeCount}", style = MetricValueStyle, color = CoralBearish)
                                }
                            }
                        }

                        Text(
                            text = newsSummary.summaryNote,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                            textAlign = TextAlign.Start,
                            color = TextSecondary,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (newsSummary.corporateActionTags.isNotEmpty()) {
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))
                            Text(
                                text = "Aksi Korporasi Terdeteksi",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (newsSummary.hasNegativeCorporateAction) CoralBearish else ElectricCyan
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                newsSummary.corporateActionTags.forEach { tag ->
                                    val fg = if (tag.isWarning) CoralBearish else ElectricCyan
                                    val bg = if (tag.isWarning) CoralSurface else CyanMuted
                                    Surface(color = bg, shape = CircleShape) {
                                        Text(
                                            text = tag.labelId,
                                            color = fg,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (newsSummary != null) {
            if (newsSummary.articles.isEmpty()) {
                item(key = "news_empty_state", contentType = "empty_state") {
                    EmptyStateCard(
                        icon = Icons.Rounded.Newspaper,
                        title = "Belum Ada Berita Terbaru",
                        subtitle = "Belum ada berita terbaru untuk ${detail.ticker}."
                    )
                }
            } else {
                items(
                    items = newsSummary.articles,
                    key = { "${it.url}_${it.publishedAtMillis}" },
                    contentType = { "news_article" }
                ) { art ->
                    val (sCol, sBg) = sentimentColors(art.sentiment)
                    val ageLabel = if (art.ageDays < 1.0) "Hari ini" else "${art.ageDays.toInt()} hari lalu"
                    Card(
                        shape = MaterialTheme.shapes.medium,
                        colors = CardDefaults.cardColors(containerColor = SlateSurface),
                        border = null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = art.url.startsWith("http")) {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(art.url)))
                                }
                            }
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Text(
                                    text = art.title,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp)
                                )
                                Surface(color = sBg, shape = RoundedCornerShape(8.dp)) {
                                    Text(
                                        text = art.sentiment.labelId,
                                        color = sCol,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Text(
                                text = "${art.source} • $ageLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (art.corporateActions.isNotEmpty()) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    art.corporateActions.forEach { tag ->
                                        val fg = if (tag.isWarning) CoralBearish else ElectricCyan
                                        val bg = if (tag.isWarning) CoralSurface else CyanMuted
                                        Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
                                            Text(
                                                text = tag.labelId,
                                                color = fg,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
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

        // Salin Tiket Order Siap Stockbit
        item(key = "news_copy_stockbit_ticket", contentType = "action_button") {
            val newsTicketSizing = computeOrderTicketSizing(
                detail = detail,
                userSettings = userSettings,
                sevenLayerReport = sevenLayerReport
            )
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (newsTicketSizing.estLots <= 0) {
                    WarningBanner(
                        title = "Batas 25% Modal / Saldo Bebas (0 lot)",
                        message = "Modal / saldo bebas tidak mencukupi untuk 1 lot (batas maks 25% modal).",
                        isCritical = false
                    )
                }
                Button(
                    onClick = {
                        val ticket = buildStockbitOrderTicketText(
                            detail = detail,
                            userSettings = userSettings,
                            sevenLayerReport = sevenLayerReport
                        )
                        clipboard.setText(AnnotatedString(ticket))
                        onCopiedTicket("Tiket order ${detail.ticker} siap Stockbit disalin!")
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ElectricCyan,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("news_copy_stockbit_ticket_button")
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (newsTicketSizing.estLots <= 0) {
                            "Salin Tiket Order ${detail.ticker} (0 lot)"
                        } else {
                            "Salin Tiket Order ${detail.ticker}"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun TechnicalAndProSubTab(
    detail: StockDetailResponse,
    listState: LazyListState
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (detail.multiTimeframe != null || detail.oscillators != null) {
            item(key = "tech_mtf_oscillators", contentType = "mtf_oscillators") {
                MultiTimeframeAndOscillatorsCard(
                    mtf = detail.multiTimeframe,
                    osc = detail.oscillators
                )
            }
        }

        if (detail.bandarmologi != null) {
            item(key = "tech_bandarmologi", contentType = "bandarmologi") {
                BandarmologiProxyCard(
                    bandarmologi = detail.bandarmologi,
                    currentPrice = detail.price,
                    poc60d = detail.levels?.poc60d,
                    changePercent = detail.changePercent,
                    bandarmologiScore = detail.pillarScores?.bandarmologi
                )
            }
        }

        if (detail.backtest != null) {
            item(key = "tech_backtest", contentType = "backtest") {
                BacktestSummaryCard(backtest = detail.backtest)
            }
        }

        item(key = "tech_fundamentals", contentType = "fundamentals") {
            ProFundamentalCard(fundamental = detail.fundamental)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StockDetailHeaderCard(
    header: StockHeaderPreview,
    isWatchlisted: Boolean,
    activeAlertCount: Int,
    powerScorePct: Int? = null,
    hasDecisionData: Boolean = false,
    verdict: String? = null,
    netRiskReward: Double? = null,
    bandarLabel: String? = null,
    canCalculateLot: Boolean = false,
    canShare: Boolean = false,
    isSearchOpen: Boolean = false,
    compactMode: Boolean = false,
    onToggleSearch: () -> Unit = {},
    onOpenLotCalculator: () -> Unit = {},
    onShare: () -> Unit = {},
    onToggleWatchlist: () -> Unit,
    onOpenPriceAlert: () -> Unit
) {
    val chg = header.changePercent
    val chgColor = when {
        chg == null -> TextSecondary
        chg > 0.0 -> EmeraldBullish
        chg < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    val chgBg = when {
        chg == null -> ElevatedNavy
        chg > 0.0 -> EmeraldBullish.copy(alpha = 0.16f)
        chg < 0.0 -> CoralBearish.copy(alpha = 0.16f)
        else -> ElevatedNavy
    }

    val isDark = LocalTerminalColors.current.isDark
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .stockSharedBounds(
                key = StockMotionKeys.card(header.ticker),
                shape = RoundedCornerShape(22.dp)
            ),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = null
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Row 1: Spacious Identity + Price Header (stacks cleanly at >=150% font scale)
                val fontScale = LocalDensity.current.fontScale
                if (fontScale >= 1.5f) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = header.ticker,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                modifier = Modifier.stockSharedElement(StockMotionKeys.ticker(header.ticker))
                            )
                            SyariahBadge(isSyariah = header.isSyariah)
                            BoardBadge(board = header.board)
                        }
                        Text(
                            text = header.name ?: "—",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = BeiPricing.formatPriceIdr(header.price),
                                style = PriceHeadlineStyle.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.stockSharedElement(StockMotionKeys.price(header.ticker))
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (powerScorePct != null && !compactMode) {
                                    val psColor = when {
                                        powerScorePct >= 75 -> EmeraldBullish
                                        powerScorePct >= 55 -> ElectricCyan
                                        else -> WarmAmber
                                    }
                                    Surface(
                                        color = psColor.copy(alpha = 0.14f),
                                        shape = CircleShape
                                    ) {
                                        Text(
                                            text = "PS $powerScorePct",
                                            style = MonoLabelSmallStyle,
                                            fontWeight = FontWeight.Bold,
                                            color = psColor,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Surface(
                                    color = chgBg,
                                    shape = CircleShape
                                ) {
                                    Text(
                                        text = BeiPricing.formatPercent(chg),
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.Bold,
                                        color = chgColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        Text(
                            text = "${header.sector ?: "BEI"} • ${header.asOf ?: "—"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = header.ticker,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    modifier = Modifier.stockSharedElement(StockMotionKeys.ticker(header.ticker))
                                )
                                SyariahBadge(isSyariah = header.isSyariah)
                                BoardBadge(board = header.board)
                            }
                            Text(
                                text = header.name ?: "—",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${header.sector ?: "BEI"} • ${header.asOf ?: "—"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextMuted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = BeiPricing.formatPriceIdr(header.price),
                                style = PriceHeadlineStyle.copy(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold),
                                color = TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.stockSharedElement(StockMotionKeys.price(header.ticker))
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (powerScorePct != null && !compactMode) {
                                    val psColor = when {
                                        powerScorePct >= 75 -> EmeraldBullish
                                        powerScorePct >= 55 -> ElectricCyan
                                        else -> WarmAmber
                                    }
                                    Surface(
                                        color = psColor.copy(alpha = 0.14f),
                                        shape = CircleShape
                                    ) {
                                        Text(
                                            text = "PS $powerScorePct",
                                            style = MonoLabelSmallStyle,
                                            fontWeight = FontWeight.Bold,
                                            color = psColor,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                                Surface(
                                    color = chgBg,
                                    shape = CircleShape
                                ) {
                                    Text(
                                        text = BeiPricing.formatPercent(chg),
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.Bold,
                                        color = chgColor,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }

            if (hasDecisionData && !compactMode) {
                val rrSafe = (netRiskReward ?: 0.0).coerceAtLeast(0.0)
                val (rrFg, rrBg) = when {
                    rrSafe >= 1.5 -> EmeraldBullish to EmeraldSurface.copy(alpha = 0.80f)
                    rrSafe >= 1.2 -> WarmAmber to AmberSurface.copy(alpha = 0.80f)
                    else -> CoralBearish to CoralSurface.copy(alpha = 0.85f)
                }
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                        .testTag("detail_decision_first_strip"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VerdictChip(verdict = verdict)
                    Surface(
                        color = rrBg,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, rrFg.copy(alpha = 0.40f)),
                        modifier = Modifier.testTag("detail_header_net_rr_pill")
                    ) {
                        Text(
                            text = String.format(Locale.US, "Net R:R %.2fx", rrSafe),
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = rrFg,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                    if (!bandarLabel.isNullOrBlank()) {
                        val lower = bandarLabel.lowercase(Locale.US)
                        val (bFg, bBg) = when {
                            lower.contains("acc") || lower.contains("akumulasi") ->
                                EmeraldBullish to EmeraldSurface.copy(alpha = 0.80f)
                            lower.contains("dist") || lower.contains("distribusi") ->
                                CoralBearish to CoralSurface.copy(alpha = 0.85f)
                            else -> WarmAmber to AmberSurface.copy(alpha = 0.75f)
                        }
                        Surface(
                            color = bBg,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, bFg.copy(alpha = 0.35f)),
                            modifier = Modifier.testTag("detail_header_bandar_pill")
                        ) {
                            Text(
                                text = "Bandar: $bandarLabel",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = bFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.42f))

            // Row 2: Balanced 5-Action Strip (Pantau | Alert | Lot | Bagikan | Cari) — zero FAB overlap
            val hasActiveAlert = activeAlertCount > 0
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HeaderQuickActionButton(
                    icon = if (isWatchlisted) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    label = if (isWatchlisted) "Dipantau" else "Pantau",
                    tint = if (isWatchlisted) ElectricCyan else TextSecondary,
                    isActive = isWatchlisted,
                    iconOnly = compactMode,
                    onClick = onToggleWatchlist,
                    modifier = Modifier.weight(1f)
                )
                HeaderQuickActionButton(
                    icon = if (hasActiveAlert) Icons.Rounded.NotificationsActive else Icons.Rounded.AddAlert,
                    label = if (hasActiveAlert) "Alert ($activeAlertCount)" else "Alert",
                    tint = if (hasActiveAlert) WarmAmber else TextSecondary,
                    isActive = hasActiveAlert,
                    iconOnly = compactMode,
                    onClick = onOpenPriceAlert,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("detail_price_alert_button")
                )
                if (canCalculateLot) {
                    HeaderQuickActionButton(
                        icon = Icons.Rounded.Calculate,
                        label = "Lot",
                        tint = ElectricCyan,
                        isActive = true,
                        iconOnly = compactMode,
                        onClick = onOpenLotCalculator,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_lot_calculator_button")
                    )
                }
                if (canShare) {
                    HeaderQuickActionButton(
                        icon = Icons.Rounded.Share,
                        label = "Bagikan",
                        tint = TextSecondary,
                        isActive = false,
                        iconOnly = compactMode,
                        onClick = onShare,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("share_stock_analysis_button")
                    )
                }
                HeaderQuickActionButton(
                    icon = Icons.Rounded.Search,
                    label = "Cari",
                    tint = if (isSearchOpen) ElectricCyan else TextSecondary,
                    isActive = isSearchOpen,
                    iconOnly = compactMode,
                    onClick = onToggleSearch,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("detail_toggle_search_button")
                )
            }
        }
        }
    }
}

@Composable
private fun HeaderQuickActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    isActive: Boolean,
    iconOnly: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        color = if (isActive) tint.copy(alpha = 0.13f) else Color.Transparent,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .semantics(mergeDescendants = true) {
                role = Role.Button
                selected = isActive
            }
            .clickable(onClick = onClick)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = if (iconOnly) label else null,
                tint = tint,
                modifier = Modifier.size(if (iconOnly) 20.dp else 18.dp)
            )
            if (!iconOnly) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                    color = tint,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun buildShareAnalysisText(
    detail: StockDetailResponse,
    aiAction: String?,
    aiHeadline: String?,
    dataSourceMode: DataSourceMode = DataSourceMode.STANDALONE_YAHOO,
    sourceLabel: String? = null
): String {
    val lines = mutableListOf<String>()
    val syariahTag = if (detail.isSyariah) " [SYARIAH]" else ""
    lines.add("📊 *Analisis Saham ${detail.ticker}*$syariahTag")
    if (!detail.name.isNullOrBlank()) {
        lines.add(detail.name)
    }
    lines.add("Harga: ${BeiPricing.formatPriceIdr(detail.price)} (${BeiPricing.formatPercent(detail.changePercent)})")
    detail.cek?.verdict?.let { v ->
        val score = detail.powerScore?.pct
        lines.add("Sinyal: $v${if (score != null) " • PowerScore $score/100" else ""}")
    }
    val latestRsi = detail.candles.lastOrNull { it.rsi14 != null }?.rsi14
        ?: detail.multiTimeframe?.weeklyRsi14
    latestRsi?.let { rsi ->
        val rsiStatus = when {
            rsi >= 70.0 -> "Jenuh Beli"
            rsi <= 30.0 -> "Jenuh Jual"
            else -> "Netral"
        }
        lines.add(String.format(java.util.Locale.US, "RSI(14): %.1f (%s)", rsi, rsiStatus))
    }
    detail.levels?.let { lv ->
        val entry = lv.entryPullbackMa20 ?: detail.price
        lines.add("Rencana BEI: Entry ${BeiPricing.formatPriceIdr(entry)} | SL ${BeiPricing.formatPriceIdr(lv.sl1xAtr)} | TP1 ${BeiPricing.formatPriceIdr(lv.tp1)}")
    }
    if (!aiAction.isNullOrBlank()) {
        lines.add("Putusan AI: $aiAction${if (!aiHeadline.isNullOrBlank()) " — $aiHeadline" else ""}")
    }
    val sourceNote = when (dataSourceMode) {
        DataSourceMode.SAHAM_BOT_SERVER -> sourceLabel?.takeIf { it.isNotBlank() } ?: "SahamBot Server"
        DataSourceMode.STANDALONE_YAHOO -> sourceLabel?.takeIf { it.isNotBlank() } ?: "Yahoo Finance ~delay 15 mnt"
    }
    lines.add("Per: ${detail.asOf ?: "n/a"} ($sourceNote)")
    lines.add("_Disclaimer: Alat bantu analisis SahamBot, bukan rekomendasi jual/beli._")
    return lines.joinToString("\n")
}

private data class OrderTicketSizing(
    val pivot: Double,
    val bear: Double,
    val base: Double,
    val effectivePositionBudget: Double,
    val estLots: Int
)

private fun computeOrderTicketSizing(
    detail: StockDetailResponse,
    userSettings: UserSettings,
    sevenLayerReport: SevenLayerStockReport?
): OrderTicketSizing {
    val bear = sevenLayerReport?.scenarios?.firstOrNull { it.name == "BEAR" }?.targetPrice
        ?: detail.levels?.sl1xAtr
        ?: ((detail.price ?: 0.0) * 0.95)
    val base = sevenLayerReport?.scenarios?.firstOrNull { it.name == "BASE" }?.targetPrice
        ?: detail.levels?.tp1
        ?: ((detail.price ?: 0.0) * 1.06)
    val pivot = sevenLayerReport?.vcpAndPivot?.pivotPoint?.takeIf { it > 0.0 }
        ?: detail.levels?.entryPullbackMa20
        ?: detail.price
        ?: 1000.0
    val effectivePositionBudget = minOf(
        userSettings.defaultCapitalIdr * 0.25,
        userSettings.effectiveFreeBalanceIdr
    )
    val estLots = if (pivot > 0.0) {
        kotlin.math.floor(effectivePositionBudget / (pivot * 100.0 * 1.0015))
            .toInt()
            .coerceAtLeast(0)
    } else 0
    return OrderTicketSizing(
        pivot = pivot,
        bear = bear,
        base = base,
        effectivePositionBudget = effectivePositionBudget,
        estLots = estLots
    )
}

private fun buildStockbitOrderTicketText(
    detail: StockDetailResponse,
    userSettings: UserSettings,
    sevenLayerReport: SevenLayerStockReport?
): String {
    val sizing = computeOrderTicketSizing(
        detail = detail,
        userSettings = userSettings,
        sevenLayerReport = sevenLayerReport
    )
    return SevenLayerProEngine.formatStockbitOrderTicket(
        ticker = detail.ticker,
        lots = sizing.estLots,
        entryPrice = sizing.pivot,
        stopLoss = sizing.bear,
        takeProfit1 = sizing.base
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EligibilityAndLevelsCard(
    detail: StockDetailResponse,
    isBeginnerMode: Boolean = false,
    stockbitBandarLabel: String? = null,
    estimatedLots: Int? = null,
    onCopyOrderTicket: (() -> Unit)? = null
) {
    val ps = detail.powerScore
    val cek = detail.cek

    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Audit Kelayakan & Sinyal",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    VerdictChip(verdict = cek?.verdict)
                    Surface(
                        color = ElevatedNavy,
                        shape = CircleShape
                    ) {
                        Text(
                            text = "Power ${ps?.pct ?: "—"} (${ps?.rating ?: "—"})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = ElectricCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            var expandSignals by remember(detail.ticker) { mutableStateOf(false) }
            val vetos = ps?.vetoReasons.orEmpty()
            val warnings = cek?.warnings.orEmpty()
            val bulls = cek?.bullPoints.orEmpty()
            val bears = cek?.bearPoints.orEmpty()
            val hasOverflowSignals = warnings.size > 2 || bulls.size > 2 || bears.size > 2

            if (vetos.isNotEmpty() || ps?.vetoCapped == true) {
                Surface(
                    color = CoralSurface.copy(alpha = 0.72f),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = if (ps?.vetoCapped == true) "Veto Aktif • Skor Dibatasi" else "Peringatan Veto",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = CoralBearish,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        (if (expandSignals) vetos else vetos.take(2)).forEach { reason ->
                            Text(
                                text = "• $reason",
                                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                                textAlign = TextAlign.Start,
                                color = TextPrimary,
                                maxLines = if (expandSignals) 4 else 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }

            if (warnings.isNotEmpty()) {
                SignalBulletSection(
                    title = "Risiko",
                    badgeCount = warnings.size,
                    accentColor = WarmAmber,
                    prefix = "!",
                    items = if (expandSignals) warnings else warnings.take(2),
                    expanded = expandSignals
                )
            }

            if (bulls.isNotEmpty()) {
                SignalBulletSection(
                    title = "Kekuatan",
                    badgeCount = bulls.size,
                    accentColor = EmeraldBullish,
                    prefix = "+",
                    items = if (expandSignals) bulls else bulls.take(2),
                    expanded = expandSignals
                )
            }

            if (bears.isNotEmpty()) {
                SignalBulletSection(
                    title = "Perhatian",
                    badgeCount = bears.size,
                    accentColor = CoralBearish,
                    prefix = "−",
                    items = if (expandSignals) bears else bears.take(2),
                    expanded = expandSignals
                )
            }

            if (hasOverflowSignals) {
                Surface(
                    color = SubtleSurface,
                    shape = CircleShape,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable { expandSignals = !expandSignals }
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = if (expandSignals) "Ringkas poin" else "Lihat semua poin",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = ElectricCyan,
                            maxLines = 1
                        )
                    }
                }
            }

            HorizontalDivider(color = HairlineBorder)

            var showLevelsInfoDialog by remember(detail.ticker) { mutableStateOf(false) }

            if (showLevelsInfoDialog) {
                AlertDialog(
                    onDismissRequest = { showLevelsInfoDialog = false },
                    containerColor = SlateSurface,
                    title = {
                        Text(
                            text = "Panduan Entry, SL, TP1 & Net R:R",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                    },
                    text = {
                        Text(
                            text = "Entry adalah harga beli ideal, Stop Loss (SL) batas jual untuk membatasi rugi, Take Profit (TP1) target ambil untung, dan Net R:R adalah rasio potensi untung bersih terhadap risiko rugi setelah biaya transaksi BEI (0,40%).",
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                            color = TextSecondary
                        )
                    },
                    confirmButton = {
                        TextButton(onClick = { showLevelsInfoDialog = false }) {
                            Text(
                                text = "Mengerti",
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan
                            )
                        }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isBeginnerMode) "Rencana Harga Pemula (Entry / SL / TP1)" else "Level Teknikal & Fraksi BEI",
                    style = MaterialTheme.typography.titleSmall,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { showLevelsInfoDialog = true },
                    modifier = Modifier.testTag("detail_levels_info_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = "Info Entry, Stop Loss, Take Profit, dan Net R:R",
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            if (isBeginnerMode) {
                BeginnerPlanAndBandarSummary(
                    detail = detail,
                    stockbitBandarLabel = stockbitBandarLabel
                )
            } else {
                TradeLevelsGrid(detail = detail)
            }
            if (estimatedLots != null && estimatedLots <= 0) {
                WarningBanner(
                    title = "Batas 25% Modal / Saldo Bebas (0 lot)",
                    message = "Modal / saldo bebas tidak mencukupi untuk 1 lot (batas maks 25% modal).",
                    isCritical = false
                )
            }
            if (onCopyOrderTicket != null) {
                FilledTonalButton(
                    onClick = onCopyOrderTicket,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = CyanMuted,
                        contentColor = ElectricCyan
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("summary_copy_stockbit_ticket_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (estimatedLots != null && estimatedLots <= 0) {
                            "Salin Tiket Order (0 lot)"
                        } else {
                            "Salin Tiket Order"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun BeginnerPlanAndBandarSummary(
    detail: StockDetailResponse,
    stockbitBandarLabel: String?
) {
    val levels = detail.levels
    val rrSafe = (levels?.netRiskRewardRatio ?: 0.0).coerceAtLeast(0.0)
    val (rrFg, rrBg) = when {
        rrSafe >= 1.5 -> EmeraldBullish to EmeraldSurface.copy(alpha = 0.78f)
        rrSafe >= 1.2 -> WarmAmber to AmberSurface.copy(alpha = 0.78f)
        else -> CoralBearish to CoralSurface.copy(alpha = 0.85f)
    }
    val entryPrice = levels?.entryPullbackMa20 ?: detail.price
    val slPrice = levels?.sl1xAtr
    val tp1Price = levels?.tp1

    val bandarText = when {
        !stockbitBandarLabel.isNullOrBlank() -> {
            val lower = stockbitBandarLabel.lowercase(Locale.US)
            when {
                lower.contains("big acc") -> "Bandar ($stockbitBandarLabel): Broker besar terpantau aktif mengakumulasi."
                lower.contains("acc") -> "Bandar ($stockbitBandarLabel): Aliran dana broker cenderung masuk (akumulasi)."
                lower.contains("big dist") -> "Bandar ($stockbitBandarLabel): Waspada jualan besar dari top broker, hindari kejar harga."
                lower.contains("dist") -> "Bandar ($stockbitBandarLabel): Tekanan jual broker dominan, tunggu stabil."
                else -> "Bandar ($stockbitBandarLabel): Aliran dana broker masih seimbang/netral."
            }
        }
        detail.bandarmologi != null -> {
            val phase = detail.bandarmologi.phase ?: "NETRAL"
            val note = detail.bandarmologi.summaryNote?.takeIf { it.isNotBlank() }
            if (note != null) "Aliran Dana ($phase): $note"
            else when (phase.uppercase(Locale.US)) {
                "AKUMULASI" -> "Aliran Dana (AKUMULASI): Volume beli lebih kuat dari tekanan jual."
                "DISTRIBUSI" -> "Aliran Dana (DISTRIBUSI): Tekanan jual dominan, waspada lanjut turun."
                else -> "Aliran Dana (NETRAL): Belum ada dorongan volume besar yang jelas."
            }
        }
        else -> "Aliran Dana: Data bandarmologi belum tersedia untuk sesi ini."
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("beginner_plan_bandar_summary"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Surface(
            color = SubtleSurface,
            shape = MaterialTheme.shapes.medium
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LevelMetric("Area Beli", BeiPricing.formatPriceIdr(entryPrice), ElectricCyan, Modifier.weight(1f))
                LevelMetric("Batas Rugi (SL)", BeiPricing.formatPriceIdr(slPrice), CoralBearish, Modifier.weight(1f))
                LevelMetric("Target TP1", BeiPricing.formatPriceIdr(tp1Price), EmeraldBullish, Modifier.weight(1f))
            }
        }

        Surface(
            color = rrBg,
            shape = RoundedCornerShape(10.dp),
            border = BorderStroke(1.dp, rrFg.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            val rrHint = when {
                rrSafe >= 1.5 -> "Rasio potensi untung vs rugi sehat."
                rrSafe >= 1.2 -> "Rasio untung vs rugi tipis — pertimbangkan tunggu pullback."
                else -> "Rasio untung vs rugi kurang layak (< 1,2x) — risiko terlalu besar."
            }
            Text(
                text = String.format(Locale.US, "Net R:R %.2fx • %s", rrSafe, rrHint),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = rrFg,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
            )
        }

        Surface(
            color = ElevatedNavy,
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = bandarText,
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                textAlign = TextAlign.Start,
                color = TextSecondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun TradeLevelsGrid(detail: StockDetailResponse) {
    val levels = detail.levels
    val fontScale = LocalDensity.current.fontScale
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val rrVal = (levels?.netRiskRewardRatio ?: 0.0).coerceAtLeast(0.0)
    val rrColor = when {
        rrVal >= 1.5 -> EmeraldBullish
        rrVal >= 1.2 -> WarmAmber
        else -> CoralBearish
    }
    val allMetrics = listOf(
        Triple("Entry MA20", BeiPricing.formatPriceIdr(levels?.entryPullbackMa20), ElectricCyan),
        Triple("SL (1×ATR)", BeiPricing.formatPriceIdr(levels?.sl1xAtr), CoralBearish),
        Triple("BEP (+0,4%)", BeiPricing.formatPriceIdr(levels?.bepAfterTp1), WarmAmber),
        Triple("TP1 (1,5×ATR)", BeiPricing.formatPriceIdr(levels?.tp1), EmeraldBullish),
        Triple("TP2 (2×ATR)", BeiPricing.formatPriceIdr(levels?.tp2), EmeraldBullish),
        Triple("POC 60H", BeiPricing.formatPriceIdr(levels?.poc60d), VioletPoc),
        Triple("Swing Support", BeiPricing.formatPriceIdr(levels?.swingSupport), TextSecondary),
        Triple("Swing Resistance", BeiPricing.formatPriceIdr(levels?.swingResistance), TextSecondary),
        Triple("Trailing Stop", BeiPricing.formatPriceIdr(levels?.trailingStopChandelier), WarmAmber),
        Triple("Net R:R (0,4%)", String.format(Locale.US, "%.2fx", rrVal), rrColor),
        Triple("Batas ARB BEI", BeiPricing.formatPercent(levels?.arbLimitPct, signed = false), TextSecondary),
        Triple("vs 52W High", BeiPricing.formatPercent(detail.distFrom52wHighPct), TextSecondary)
    )
    val columns = if (screenWidthDp < 400 || fontScale >= 1.4f) 2 else 3
    val rows = allMetrics.chunked(columns)

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Surface(
            color = SubtleSurface,
            shape = MaterialTheme.shapes.medium
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                rows.forEachIndexed { rowIdx, rowItems ->
                    if (rowIdx > 0) {
                        HorizontalDivider(color = HairlineBorder.copy(alpha = 0.35f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { (label, value, color) ->
                            LevelMetric(label, value, color, Modifier.weight(1f))
                        }
                    }
                }
            }
        }

        levels?.entryFillOdds?.let { odds ->
            Surface(
                color = ElevatedNavy,
                shape = MaterialTheme.shapes.medium
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Target Entry ${BeiPricing.formatPriceIdr(odds.targetEntry)}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${BeiPricing.formatDecimal(odds.distAtr, " ATR")} • ${odds.expiryDays ?: 5} hari bursa",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    VerdictChip(verdict = odds.probability ?: "SEDANG")
                }
            }
        }
    }
}

@Composable
private fun LevelMetric(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = value,
            style = MetricValueStyle,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SignalBulletSection(
    title: String,
    badgeCount: Int,
    accentColor: Color,
    prefix: String,
    items: List<String>,
    expanded: Boolean
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = accentColor.copy(alpha = 0.14f),
                shape = CircleShape
            ) {
                Text(
                    text = "$title • $badgeCount",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
        items.forEach { item ->
            Text(
                text = "$prefix $item",
                style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                textAlign = TextAlign.Start,
                color = TextSecondary,
                maxLines = if (expanded) 4 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}


private fun isHardVetoReason(reason: String): Boolean {
    val l = reason.lowercase()
    return l.contains("falling knife") || l.contains("tp1") || l.contains("likuiditas")
}

@Composable
private fun WhyWaitingUnlockCard(
    detail: StockDetailResponse,
    vetos: List<String>,
    onWatchZone: () -> Unit
) {
    val primaryVeto = vetos.firstOrNull() ?: "Menunggu konfirmasi setup di zona entry"
    val isHard = vetos.any(::isHardVetoReason)
    val accent = if (isHard) CoralBearish else WarmAmber
    val bgTint = if (isHard) CoralSurface.copy(alpha = 0.30f) else AmberSurface.copy(alpha = 0.24f)

    val price = detail.price ?: 0.0
    val entry = detail.levels?.entryPullbackMa20 ?: 0.0
    val distPct = if (price > 0.0 && entry > 0.0) ((price - entry) / entry) * 100.0 else null

    val unlockSteps = buildList {
        if (entry > 0.0 && price > entry * 1.01) {
            add("Harga pullback ke ≤ ${BeiPricing.formatPriceIdr(entry)} (zona MA20)")
        }
        vetos.forEach { v ->
            val l = v.lowercase()
            when {
                l.contains("falling knife") -> add("Tunggu penutupan harga kembali di atas SMA50")
                l.contains("rsi") -> add("Tunggu RSI14 mereda di bawah 70")
                l.contains("ihsg") -> add("Tunggu IHSG pulih ke atas SMA50 (mode Risk-On)")
                l.contains("risk:reward") || l.contains("net risk") -> add("Tunggu harga mendekati support agar Net R:R ≥ 1,2x")
                l.contains("tp1") -> add("Harga sudah melewati TP1 — tunggu koreksi atau setup baru")
                l.contains("likuiditas") -> add("Tunggu nilai transaksi harian pulih di atas batas likuiditas minimum")
            }
        }
    }.distinct().take(3)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("why_waiting_unlock_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(bgTint)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Mengapa Menunggu?",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
                Surface(
                    color = accent.copy(alpha = 0.16f),
                    shape = CircleShape
                ) {
                    Text(
                        text = if (vetos.isNotEmpty()) "${vetos.size} Veto Aktif" else "Pantau",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Text(
                text = primaryVeto,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = TextPrimary
            )

            if (distPct != null && distPct > 0.0) {
                val closeness = (1.0f - (distPct.toFloat() / 10.0f).coerceIn(0f, 1f))
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Jarak ke Zona Entry",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        Text(
                            text = "+%.1f%% di atas entry".format(distPct),
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = accent
                        )
                    }
                    LinearProgressIndicator(
                        progress = { closeness },
                        color = accent,
                        trackColor = ElevatedNavy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                    )
                }
            }

            if (unlockSteps.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Syarat Buka Kunci:",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary
                    )
                    unlockSteps.forEach { step ->
                        Text(
                            text = "• $step",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                }
            }

            FilledTonalButton(
                onClick = onWatchZone,
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = ElectricCyan.copy(alpha = 0.16f),
                    contentColor = ElectricCyan
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text(
                    text = "Pantau Zona Ini (Pasang Alert)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}


private fun formatTradingDayCountdownWib(tradingDays: Int?): String = when {
    tradingDays == null -> "Jadwal WIB"
    tradingDays > 0 -> "H-$tradingDays hari bursa WIB"
    tradingDays == 0 -> "Hari ini (WIB)"
    else -> "H+${kotlin.math.abs(tradingDays)} hari bursa lalu"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EventCalendarWibCard(
    risk: EventCalendarRiskResult,
    isLoading: Boolean = false,
    modifier: Modifier = Modifier
) {
    val statusAccent = when (risk.dataStatus) {
        DataAvailabilityStatus.COMPLETE -> EmeraldBullish
        DataAvailabilityStatus.PARTIAL -> WarmAmber
        DataAvailabilityStatus.INSUFFICIENT_HISTORY,
        DataAvailabilityStatus.UNAVAILABLE -> TextMuted
    }
    val cardBorder = when {
        risk.hasHighRiskEvent -> CoralBearish.copy(alpha = 0.55f)
        risk.hasCautionEvent -> WarmAmber.copy(alpha = 0.5f)
        else -> HairlineBorder.copy(alpha = 0.55f)
    }
    val hasUpcomingEvents = risk.exDividendDateWib != null ||
        risk.earningsDateWib != null ||
        risk.flags.isNotEmpty() ||
        risk.hasHighRiskEvent ||
        risk.hasCautionEvent
    var expanded by remember(risk) { mutableStateOf(hasUpcomingEvents) }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, cardBorder),
        modifier = modifier
            .fillMaxWidth()
            .testTag("detail_event_calendar_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { expanded = !expanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Kalender & Aksi Korporasi (WIB)",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = ElevatedNavy,
                        shape = CircleShape,
                        border = BorderStroke(0.75.dp, statusAccent.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .semantics(mergeDescendants = true) {}
                            .testTag("detail_event_calendar_status_badge")
                    ) {
                        Text(
                            text = if (isLoading) "Memuat..." else "Data: ${risk.dataStatus.labelId}",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.SemiBold,
                            color = statusAccent,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = if (expanded) "Tutup kalender aksi korporasi" else "Buka kalender aksi korporasi",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (risk.exDividendDateWib != null || risk.earningsDateWib != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    risk.exDividendDateWib?.let { exDate ->
                        val countdown = formatTradingDayCountdownWib(risk.exDividendTradingDays)
                        val exAccent = if ((risk.exDividendTradingDays ?: 99) in 0..3) CoralBearish else ElectricCyan
                        Surface(
                            color = ElevatedNavy.copy(alpha = 0.8f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.75.dp, exAccent.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "Ex-Date Dividen: $exDate ($countdown)",
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.SemiBold,
                                color = exAccent,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    risk.earningsDateWib?.let { earnDate ->
                        val countdown = formatTradingDayCountdownWib(risk.earningsTradingDays)
                        val earnAccent = if ((risk.earningsTradingDays ?: 99) in 0..3) WarmAmber else ElectricCyan
                        Surface(
                            color = ElevatedNavy.copy(alpha = 0.8f),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.75.dp, earnAccent.copy(alpha = 0.5f))
                        ) {
                            Text(
                                text = "Rilis Laba: $earnDate ($countdown)",
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.SemiBold,
                                color = earnAccent,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            if (risk.flags.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    risk.flags.forEach { flag: CalendarRiskFlag ->
                        val (sevAccent, sevBg) = when (flag.severity) {
                            CalendarEventSeverity.HIGH -> CoralBearish to CoralSurface
                            CalendarEventSeverity.CAUTION -> WarmAmber to AmberSurface
                            CalendarEventSeverity.INFO -> ElectricCyan to CyanMuted
                        }
                        Surface(
                            color = ElevatedNavy.copy(alpha = 0.65f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.75.dp, sevAccent.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = flag.title,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 6.dp)
                                    )
                                    Surface(
                                        color = sevBg.copy(alpha = 0.85f),
                                        shape = CircleShape,
                                        border = BorderStroke(0.75.dp, sevAccent.copy(alpha = 0.6f)),
                                        modifier = Modifier.semantics(mergeDescendants = true) {}
                                    ) {
                                        Text(
                                            text = flag.severity.labelId,
                                            style = MonoLabelSmallStyle,
                                            fontWeight = FontWeight.Bold,
                                            color = sevAccent,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                if (flag.dateWib != null || flag.tradingDaysDelta != null) {
                                    val metaLine = buildString {
                                        flag.dateWib?.let { append(it) }
                                        flag.tradingDaysDelta?.let { d ->
                                            if (isNotEmpty()) append(" • ")
                                            append(formatTradingDayCountdownWib(d))
                                        }
                                    }
                                    Text(
                                        text = metaLine,
                                        style = MonoLabelSmallStyle,
                                        color = sevAccent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = flag.explanation,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            Text(
                text = risk.statusNote,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
                }
            }
        }
    }
}


@Composable
private fun DetailCompactSignalCard(
    detail: StockDetailResponse,
    userSettings: UserSettings,
    assistantDirective: AssistantStockDirective?,
    tacticalCandidate: TacticalCandidate?,
    onExpandFullAnalysis: () -> Unit,
    modifier: Modifier = Modifier
) {
    val verdictUpper = detail.cek?.verdict?.uppercase().orEmpty()
    val allVetos = detail.powerScore?.vetoReasons.orEmpty()
    val hasArbRisk = detail.levels?.arbGapRisk == true
    val isNonSyariahWarn = !detail.isSyariah && userSettings.syariahOnlyDefault

    // 1. Recommended simple action: BELI / JUAL / TAHAN
    val simpleSignalLabel: String
    val simpleSignalColor: Color
    val simpleSignalBg: Color
    val simpleSignalDesc: String
    when (assistantDirective?.action) {
        AssistantAction.BELI -> {
            simpleSignalLabel = if (verdictUpper.contains("ACCUM")) "CICIL BELI" else "BELI"
            simpleSignalColor = EmeraldBullish
            simpleSignalBg = EmeraldSurface.copy(alpha = 0.65f)
            simpleSignalDesc = assistantDirective.headline
        }
        AssistantAction.JUAL_CUT_LOSS, AssistantAction.JUAL_AMBIL_PROFIT, AssistantAction.HINDARI -> {
            simpleSignalLabel = if (assistantDirective.action == AssistantAction.HINDARI) "HINDARI" else "JUAL"
            simpleSignalColor = CoralBearish
            simpleSignalBg = CoralSurface.copy(alpha = 0.65f)
            simpleSignalDesc = assistantDirective.headline
        }
        AssistantAction.BELI_TAKTIS -> {
            simpleSignalLabel = "BELI BERISIKO"
            simpleSignalColor = WarmAmber
            simpleSignalBg = AmberSurface.copy(alpha = 0.65f)
            simpleSignalDesc = assistantDirective.headline
        }
        AssistantAction.TAHAN_NAIKKAN_SL, AssistantAction.TAHAN_PANTAU, AssistantAction.TAHAN_TUNGGU -> {
            simpleSignalLabel = "TUNGGU"
            simpleSignalColor = ElectricCyan
            simpleSignalBg = ElevatedNavy.copy(alpha = 0.85f)
            simpleSignalDesc = assistantDirective.headline
        }
        null -> {
            when {
                verdictUpper.contains("ACCUM") -> {
                    simpleSignalLabel = "CICIL BELI"
                    simpleSignalColor = EmeraldBullish
                    simpleSignalBg = EmeraldSurface.copy(alpha = 0.65f)
                    simpleSignalDesc = "Cicil bertahap"
                }
                verdictUpper.contains("BUY") || verdictUpper.contains("LAYAK") -> {
                    simpleSignalLabel = "BELI"
                    simpleSignalColor = EmeraldBullish
                    simpleSignalBg = EmeraldSurface.copy(alpha = 0.65f)
                    simpleSignalDesc = "Tren & volume kuat"
                }
                verdictUpper.contains("SELL") || verdictUpper.contains("AVOID") || verdictUpper.contains("HINDARI") -> {
                    simpleSignalLabel = "HINDARI"
                    simpleSignalColor = CoralBearish
                    simpleSignalBg = CoralSurface.copy(alpha = 0.65f)
                    simpleSignalDesc = "Risiko tinggi"
                }
                else -> {
                    simpleSignalLabel = "TUNGGU"
                    simpleSignalColor = ElectricCyan
                    simpleSignalBg = ElevatedNavy.copy(alpha = 0.85f)
                    simpleSignalDesc = "Tunggu area beli"
                }
            }
        }
    }

    // 2. Risky Buy Signal section
    val hasRiskyBuySignal = tacticalCandidate != null ||
        assistantDirective?.action == AssistantAction.BELI_TAKTIS ||
        ((verdictUpper.contains("BUY") || verdictUpper.contains("ACCUM") || verdictUpper.contains("LAYAK")) &&
            (hasArbRisk || allVetos.isNotEmpty() || isNonSyariahWarn))

    val riskyBuySummary: String = when {
        tacticalCandidate != null -> {
            "Beli Berisiko (${tacticalCandidate.lotScaleLabel}) • ${tacticalCandidate.regimeVetoReason.ifBlank { "Pakai batas rugi ketat." }}"
        }
        assistantDirective?.action == AssistantAction.BELI_TAKTIS -> {
            assistantDirective.reasons.firstOrNull() ?: "Porsi kecil & batas rugi ketat."
        }
        hasRiskyBuySignal -> {
            buildList {
                if (hasArbRisk) add("Risiko gap ARB")
                if (isNonSyariahWarn) add("Non-Syariah")
                addAll(allVetos.take(2))
            }.joinToString(" • ").ifBlank { "Ada catatan risiko pada sinyal ini." }
        }
        else -> "Risiko Terjaga"
    }

    val entryPrice = assistantDirective?.entryPriceIdr ?: detail.levels?.entryPullbackMa20 ?: detail.price
    val slPrice = assistantDirective?.stopLossIdr ?: detail.levels?.sl1xAtr
    val tp1Price = assistantDirective?.takeProfit1Idr ?: detail.levels?.tp1

    val scoreValue = detail.powerScore?.pct ?: detail.cek?.points ?: 0

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, simpleSignalColor.copy(alpha = 0.42f)),
        modifier = modifier
            .fillMaxWidth()
            .testTag("detail_compact_signal_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Section 1: Flutter Bento Visual Hero — Animated 0-100 Gauge + Bold Verdict + 4-Zone Meter
            Surface(
                color = simpleSignalBg,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, simpleSignalColor.copy(alpha = 0.42f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        CircularScoreGauge(
                            score = scoreValue,
                            maxScore = 100,
                            label = "",
                            accentColor = simpleSignalColor,
                            diameter = 84.dp
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = simpleSignalLabel,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.ExtraBold,
                                color = simpleSignalColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("detail_compact_signal_verdict")
                            )
                            Text(
                                text = simpleSignalDesc,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    SignalZoneMeter(
                        score = scoreValue,
                        accentColor = simpleSignalColor
                    )
                }
            }

            // Visual 5-Pillar Animated Bars (Tren, Momentum, Volume, Fundamental, Untung-Rugi)
            detail.pillarScores?.let { pillars ->
                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FivePillarVisualBars(
                        pillars = pillars,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }
            }

            // Compact 3-key-level strip (Entry / Stop Loss / Target)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text("Area Beli", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text(
                            text = BeiPricing.formatPriceIdr(entryPrice),
                            style = MetricValueStyle,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text("Batas Rugi", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text(
                            text = slPrice?.let { BeiPricing.formatPriceIdr(it) } ?: "-",
                            style = MetricValueStyle,
                            color = CoralBearish,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text("Target", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text(
                            text = tp1Price?.let { BeiPricing.formatPriceIdr(it) } ?: "-",
                            style = MetricValueStyle,
                            color = EmeraldBullish,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Visual Risk/Reward range bar (SL -> Entry -> Target)
            val currentPriceVal = detail.price
            if (slPrice != null && tp1Price != null && entryPrice != null && currentPriceVal != null && tp1Price > slPrice) {
                val entryFrac = ((entryPrice - slPrice) / (tp1Price - slPrice)).toFloat().coerceIn(0.05f, 0.95f)
                val currentFrac = ((currentPriceVal - slPrice) / (tp1Price - slPrice)).toFloat().coerceIn(0f, 1f)
                val riskColor = CoralBearish
                val rewardColor = EmeraldBullish
                val markerColor = TextPrimary
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .drawWithCache {
                            val cy = size.height / 2f
                            val strokePx = 6.dp.toPx()
                            val pad = strokePx / 2f
                            val usableW = (size.width - strokePx).coerceAtLeast(1f)
                            val entryX = pad + usableW * entryFrac
                            val currentX = pad + usableW * currentFrac
                            val dotRadius = 4.dp.toPx()
                            onDrawBehind {
                                drawLine(
                                    color = riskColor.copy(alpha = 0.65f),
                                    start = androidx.compose.ui.geometry.Offset(pad, cy),
                                    end = androidx.compose.ui.geometry.Offset(entryX, cy),
                                    strokeWidth = strokePx,
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                                )
                                drawLine(
                                    color = rewardColor.copy(alpha = 0.75f),
                                    start = androidx.compose.ui.geometry.Offset(entryX, cy),
                                    end = androidx.compose.ui.geometry.Offset(pad + usableW, cy),
                                    strokeWidth = strokePx,
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                                )
                                drawCircle(
                                    color = markerColor,
                                    radius = dotRadius,
                                    center = androidx.compose.ui.geometry.Offset(currentX, cy)
                                )
                            }
                        }
                )
            }

            // Compact Triple-Barrier Probability (TP vs SL) & Expected Value (E[R]) strip
            detail.levels?.tripleBarrier?.let { tb ->
                val evColor = when {
                    tb.expectedR >= 0.15 -> EmeraldBullish
                    tb.expectedR <= -0.10 -> CoralBearish
                    else -> WarmAmber
                }
                val evBg = when {
                    tb.expectedR >= 0.15 -> EmeraldSurface.copy(alpha = 0.55f)
                    tb.expectedR <= -0.10 -> CoralSurface.copy(alpha = 0.55f)
                    else -> AmberSurface.copy(alpha = 0.55f)
                }
                val isLowSample = tb.confidenceTier.equals("SAMPEL_MINIM", ignoreCase = true)
                val tpFrac = (tb.probTpPct / 100f).coerceIn(0f, 1f)
                val slFrac = (tb.probSlPct / 100f).coerceIn(0f, 1f - tpFrac)
                val tpColor = EmeraldBullish
                val timeoutColor = TextMuted.copy(alpha = 0.40f)
                val slColor = CoralBearish

                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Peluang ${tb.horizonDays} hari bursa: TP ${tb.probTpPct} persen, SL ${tb.probSlPct} persen, Expected Value ${String.format(Locale.US, "%+.2f", tb.expectedR)} R"
                        }
                        .testTag("detail_triple_barrier_strip")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "TP ${tb.probTpPct}% · SL ${tb.probSlPct}%",
                                    style = MonoLabelSmallStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isLowSample) {
                                    Text(
                                        text = "• Data minim",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextMuted,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Surface(
                                color = evBg,
                                shape = CircleShape,
                                modifier = Modifier.testTag("detail_triple_barrier_ev")
                            ) {
                                Text(
                                    text = "E[R] ${String.format(Locale.US, "%+.2fR", tb.expectedR)}",
                                    style = MonoLabelSmallStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = evColor,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }

                        Spacer(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .drawWithCache {
                                    val totalW = size.width.coerceAtLeast(1f)
                                    val h = size.height
                                    val tpW = totalW * tpFrac
                                    val slW = totalW * slFrac
                                    val timeoutW = (totalW - tpW - slW).coerceAtLeast(0f)
                                    onDrawBehind {
                                        if (tpW > 0f) {
                                            drawRect(
                                                color = tpColor,
                                                topLeft = androidx.compose.ui.geometry.Offset.Zero,
                                                size = androidx.compose.ui.geometry.Size(tpW, h)
                                            )
                                        }
                                        if (timeoutW > 0f) {
                                            drawRect(
                                                color = timeoutColor,
                                                topLeft = androidx.compose.ui.geometry.Offset(tpW, 0f),
                                                size = androidx.compose.ui.geometry.Size(timeoutW, h)
                                            )
                                        }
                                        if (slW > 0f) {
                                            drawRect(
                                                color = slColor,
                                                topLeft = androidx.compose.ui.geometry.Offset(tpW + timeoutW, 0f),
                                                size = androidx.compose.ui.geometry.Size(slW, h)
                                            )
                                        }
                                    }
                                }
                        )
                    }
                }
            }

            // Section 2: Minimal 1-line Risk status strip
            val riskyAccent = if (hasRiskyBuySignal) WarmAmber else EmeraldBullish
            val riskyBg = if (hasRiskyBuySignal) AmberSurface.copy(alpha = 0.55f) else SubtleSurface
            Surface(
                color = riskyBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, riskyAccent.copy(alpha = if (hasRiskyBuySignal) 0.55f else 0.25f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("detail_compact_risky_buy_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(riskyAccent)
                    )
                    Text(
                        text = riskyBuySummary,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasRiskyBuySignal) riskyAccent else TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Button to open Full Analysis
            OutlinedButton(
                onClick = onExpandFullAnalysis,
                shape = CircleShape,
                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.65f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("detail_toggle_full_analysis_button")
            ) {
                Text(
                    text = "Detail Lengkap",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = ElectricCyan
                )
            }
        }
    }
}
