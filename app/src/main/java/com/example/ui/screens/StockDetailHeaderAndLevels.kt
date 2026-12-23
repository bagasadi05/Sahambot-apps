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
internal fun StockDetailHeaderCard(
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
internal fun HeaderQuickActionButton(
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

internal fun buildShareAnalysisText(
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

internal data class OrderTicketSizing(
    val pivot: Double,
    val bear: Double,
    val base: Double,
    val effectivePositionBudget: Double,
    val estLots: Int
)

internal fun computeOrderTicketSizing(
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

internal fun buildStockbitOrderTicketText(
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
internal fun EligibilityAndLevelsCard(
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
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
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

            // Header: Title + Verdict + Power + Info(?)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isBeginnerMode) "Rencana Harga" else "Level & Sinyal",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    VerdictChip(verdict = cek?.verdict)
                    Surface(
                        color = ElevatedNavy,
                        shape = CircleShape
                    ) {
                        Text(
                            text = "P ${ps?.pct ?: "—"}",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = ElectricCyan,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    IconButton(
                        onClick = { showLevelsInfoDialog = true },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("detail_levels_info_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = "Info Entry, Stop Loss, Take Profit, dan Net R:R",
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Visual Levels FIRST so numbers immediately answer the setup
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
                    title = "Batas 25% Modal (0 lot)",
                    message = "Saldo bebas belum cukup untuk 1 lot.",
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
                        .heightIn(min = 46.dp)
                        .testTag("summary_copy_stockbit_ticket_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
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

            // Visual Bull/Bear/Veto Balance Bar + Interactive Chips (bullets expand on tap)
            var expandSignals by remember(detail.ticker) { mutableStateOf(false) }
            val vetos = ps?.vetoReasons.orEmpty()
            val warnings = cek?.warnings.orEmpty()
            val bulls = cek?.bullPoints.orEmpty()
            val bears = cek?.bearPoints.orEmpty()
            val hasAnySignals = vetos.isNotEmpty() || ps?.vetoCapped == true || warnings.isNotEmpty() || bulls.isNotEmpty() || bears.isNotEmpty()

            if (hasAnySignals) {
                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.6f))

                val bullCount = bulls.size
                val riskCount = bears.size + warnings.size + vetos.size
                val totalCount = (bullCount + riskCount).coerceAtLeast(1)
                val bullFrac = (bullCount.toFloat() / totalCount.toFloat()).coerceIn(0f, 1f)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { expandSignals = !expandSignals }
                        .padding(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            if (vetos.isNotEmpty() || ps?.vetoCapped == true) {
                                Surface(color = CoralSurface.copy(alpha = 0.85f), shape = CircleShape) {
                                    Text(
                                        text = "Veto ${vetos.size.coerceAtLeast(1)}",
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.Bold,
                                        color = CoralBearish,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (bulls.isNotEmpty()) {
                                Surface(color = EmeraldSurface.copy(alpha = 0.7f), shape = CircleShape) {
                                    Text(
                                        text = "+${bulls.size} Kuat",
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.Bold,
                                        color = EmeraldBullish,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (warnings.isNotEmpty()) {
                                Surface(color = AmberSurface.copy(alpha = 0.7f), shape = CircleShape) {
                                    Text(
                                        text = "!${warnings.size} Risiko",
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.Bold,
                                        color = WarmAmber,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            if (bears.isNotEmpty()) {
                                Surface(color = CoralSurface.copy(alpha = 0.55f), shape = CircleShape) {
                                    Text(
                                        text = "−${bears.size} Lemah",
                                        style = MonoLabelSmallStyle,
                                        fontWeight = FontWeight.Bold,
                                        color = CoralBearish,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                        Icon(
                            imageVector = if (expandSignals) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (expandSignals) "Ringkas poin" else "Lihat poin",
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    // Proportional Bull vs Risk visual bar
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(CoralBearish.copy(alpha = 0.45f))
                    ) {
                        if (bullFrac > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(bullFrac)
                                    .height(5.dp)
                                    .background(EmeraldBullish)
                            )
                        }
                    }

                    // Always show concise 1-line primary veto if veto is active & collapsed
                    if (!expandSignals && vetos.isNotEmpty()) {
                        Text(
                            text = "⚠ ${vetos.first()}",
                            style = MaterialTheme.typography.labelSmall,
                            color = CoralBearish,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                AnimatedVisibility(visible = expandSignals) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (vetos.isNotEmpty() || ps?.vetoCapped == true) {
                            Surface(
                                color = CoralSurface.copy(alpha = 0.72f),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = if (ps?.vetoCapped == true) "Veto Aktif • Skor Dibatasi" else "Peringatan Veto",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = CoralBearish,
                                        maxLines = 1
                                    )
                                    vetos.forEach { reason ->
                                        Text(
                                            text = "• $reason",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextPrimary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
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
                                items = warnings,
                                expanded = true
                            )
                        }
                        if (bulls.isNotEmpty()) {
                            SignalBulletSection(
                                title = "Kekuatan",
                                badgeCount = bulls.size,
                                accentColor = EmeraldBullish,
                                prefix = "+",
                                items = bulls,
                                expanded = true
                            )
                        }
                        if (bears.isNotEmpty()) {
                            SignalBulletSection(
                                title = "Perhatian",
                                badgeCount = bears.size,
                                accentColor = CoralBearish,
                                prefix = "−",
                                items = bears,
                                expanded = true
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BeginnerPlanAndBandarSummary(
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

    val (bandarShort, bandarFg, bandarBg) = when {
        !stockbitBandarLabel.isNullOrBlank() -> {
            val lower = stockbitBandarLabel.lowercase(Locale.US)
            when {
                lower.contains("acc") -> Triple("Bandar · Akum", EmeraldBullish, EmeraldSurface.copy(alpha = 0.72f))
                lower.contains("dist") -> Triple("Bandar · Dist", CoralBearish, CoralSurface.copy(alpha = 0.78f))
                else -> Triple("Bandar · Netral", TextSecondary, ElevatedNavy)
            }
        }
        detail.bandarmologi != null -> {
            when ((detail.bandarmologi.phase ?: "NETRAL").uppercase(Locale.US)) {
                "AKUMULASI" -> Triple("Dana · Akum", EmeraldBullish, EmeraldSurface.copy(alpha = 0.72f))
                "DISTRIBUSI" -> Triple("Dana · Dist", CoralBearish, CoralSurface.copy(alpha = 0.78f))
                else -> Triple("Dana · Netral", TextSecondary, ElevatedNavy)
            }
        }
        else -> Triple("Bandar · N/A", TextMuted, ElevatedNavy)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("beginner_plan_bandar_summary"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Surface(
            color = SubtleSurface,
            shape = MaterialTheme.shapes.medium
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LevelMetric("Entry", BeiPricing.formatPriceIdr(entryPrice), ElectricCyan, Modifier.weight(1f))
                LevelMetric("SL", BeiPricing.formatPriceIdr(slPrice), CoralBearish, Modifier.weight(1f))
                LevelMetric("TP1", BeiPricing.formatPriceIdr(tp1Price), EmeraldBullish, Modifier.weight(1f))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val rrStatus = when {
                rrSafe >= 1.5 -> "Sehat"
                rrSafe >= 1.2 -> "Tipis"
                else -> "Kurang"
            }
            Surface(
                color = rrBg,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, rrFg.copy(alpha = 0.35f)),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = String.format(Locale.US, "R:R %.2fx · %s", rrSafe, rrStatus),
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.Bold,
                    color = rrFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
            Surface(
                color = bandarBg,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, bandarFg.copy(alpha = 0.30f)),
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    text = bandarShort,
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.Bold,
                    color = bandarFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }
        }
    }
}

@Composable
internal fun TradeLevelsGrid(detail: StockDetailResponse) {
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
internal fun LevelMetric(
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
internal fun SignalBulletSection(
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


internal fun isHardVetoReason(reason: String): Boolean {
    val l = reason.lowercase()
    return l.contains("falling knife") || l.contains("tp1") || l.contains("likuiditas")
}

@Composable
internal fun WhyWaitingUnlockCard(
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
                            text = String.format(java.util.Locale.US, "+%.1f%% di atas entry", distPct),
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


