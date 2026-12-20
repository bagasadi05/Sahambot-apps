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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SummaryAndAiSubTab(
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
                is AiUiState.Loading -> "Memuat..."
                is AiUiState.Success -> st.data.verdict.label
                is AiUiState.Error -> "Ulangi"
                else -> "Analisis"
            }
            com.example.ui.components.CollapsibleSectionCard(
                title = "Analisis AI",
                subtitle = null,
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
                    shadowPred != null -> String.format(Locale.US, "P%.0f%% · R%.0f%%", shadowPred.beatIhsgProbPct, shadowPred.csRankPct)
                    shadowAudit?.verdict != null -> shadowAudit.verdict
                    uiState.isLoadingMlShadow -> "..."
                    else -> "SHADOW"
                }
                com.example.ui.components.CollapsibleSectionCard(
                    title = "ML Shadow & Katalis",
                    subtitle = null,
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
                    title = "5 Pilar Teknikal",
                    subtitle = null,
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

        // Always render Stockbit Bandarmology & Orderbook card (default collapsed with live Acc/Dist badge)
        item(key = "detail_stockbit_bandar", contentType = "stockbit_bandar") {
            val sbAvailable = uiState.stockbitEnrichment?.available == true
            val rawAccDist = uiState.stockbitEnrichment?.bandar?.brokerAccDist.orEmpty()
            val (sbBadge, sbAccent) = when {
                uiState.isLoadingStockbit -> "..." to ElectricCyan
                sbAvailable -> when {
                    rawAccDist.contains("Acc", ignoreCase = true) || rawAccDist.contains("Akum", ignoreCase = true) ->
                        "Akumulasi" to EmeraldBullish
                    rawAccDist.contains("Dist", ignoreCase = true) ->
                        "Distribusi" to CoralBearish
                    rawAccDist.isNotBlank() ->
                        rawAccDist.take(14) to ElectricCyan
                    else -> "Aktif" to EmeraldBullish
                }
                uiState.stockbitEnrichment?.reason?.contains("TOKEN", ignoreCase = true) == true ->
                    "Token Exp" to CoralBearish
                else -> "Ketuk" to WarmAmber
            }
            com.example.ui.components.CollapsibleSectionCard(
                title = "Bandarmology & Orderbook",
                subtitle = null,
                icon = Icons.Rounded.Insights,
                badgeText = sbBadge,
                badgeColor = sbAccent,
                iconTint = sbAccent,
                initiallyExpanded = false,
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
                val forensicAccent = when (effectiveForensicReport.grade) {
                    ForensicGrade.A, ForensicGrade.B -> EmeraldBullish
                    ForensicGrade.C -> WarmAmber
                    ForensicGrade.D -> CoralBearish
                    ForensicGrade.UNAVAILABLE -> TextMuted
                }
                com.example.ui.components.CollapsibleSectionCard(
                    title = "Forensik Fundamental",
                    subtitle = null,
                    icon = Icons.Rounded.VerifiedUser,
                    badgeText = if (effectiveForensicReport.grade == com.example.domain.ForensicGrade.UNAVAILABLE) "N/A" else "Grade ${effectiveForensicReport.grade.name}",
                    badgeColor = forensicAccent,
                    iconTint = forensicAccent,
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
                val (calBadge, calColor) = when {
                    effectiveEventCalendarRisk.hasHighRiskEvent -> "RISIKO" to CoralBearish
                    effectiveEventCalendarRisk.hasCautionEvent -> "WASPADA" to WarmAmber
                    else -> "AMAN" to EmeraldBullish
                }
                com.example.ui.components.CollapsibleSectionCard(
                    title = "Kalender Korporasi",
                    subtitle = null,
                    icon = Icons.Rounded.Schedule,
                    badgeText = calBadge,
                    badgeColor = calColor,
                    iconTint = calColor,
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
                title = "Kirim ke Muse",
                subtitle = null,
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
                        text = if (uiState.isTrackingSubmitting) "Menyimpan..." else "Catat ke Rapor",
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
internal fun MuseSendSignalCard(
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
        MuseSendUiState.Ready -> "Siap kirim sinyal $ticker ke Muse."
        MuseSendUiState.Sending -> "Mengirim $ticker ke Muse..."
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
internal fun ChartAndLevelsSubTab(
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
internal fun QuantAndSevenLayerSubTab(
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
internal fun NewsAndSentimentSubTab(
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
internal fun TechnicalAndProSubTab(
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

