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
import com.example.ui.viewmodel.isPositiveScreenerBuyVerdict
import java.util.Locale

internal val TICKER_SANITIZE_REGEX = Regex("[^A-Z0-9]")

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
            val verdictUpper = activeDetail.cek?.verdict?.uppercase(Locale.US).orEmpty()
            val isBuyVerdict = isPositiveScreenerBuyVerdict(verdictUpper)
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
                                String.format(Locale.US, "R:R %.1fx", rrRatio)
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
internal fun DetailSegmentedBar(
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

