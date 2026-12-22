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
internal fun PersonalAssistantDirectiveCard(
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
        directive.reasons.map { it.trim() }.filter { it.isNotEmpty() }.take(2)
    }
    val topSteps = remember(directive.actionSteps) {
        directive.actionSteps.map { it.trim() }.filter { it.isNotEmpty() }.take(2)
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
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Ringkasan Keputusan",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = accentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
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
                color = TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            if (summaryChips.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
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
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            if (topSteps.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    topSteps.forEachIndexed { idx, cleanStep ->
                        Text(
                            text = "${idx + 1}. $cleanStep",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (topReasons.isNotEmpty()) {
                HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.6f))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    topReasons.forEach { reason ->
                        Text(
                            text = "• $reason",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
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
                HorizontalDivider(thickness = 0.75.dp, color = HairlineBorder.copy(alpha = 0.55f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { expandTechnicalDetails = !expandTechnicalDetails }
                        .padding(vertical = 3.dp)
                        .testTag("assistant_directive_details_toggle"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (expandTechnicalDetails) "Tutup Detail Teknis" else "Detail Risiko & Teknis",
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
internal fun OverlayWarningItemRow(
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
internal fun DetailTacticalBanner(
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
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = "Bukan sinyal BUY reguler · Lot 25–50% & SL ketat.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ForensicQualityCard(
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
            report.scorePct?.let { pct ->
                val frac = (pct.toFloat() / 100f).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { frac },
                    color = gradeAccent,
                    trackColor = ElevatedNavy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape)
                )
            }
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
                            text = "Memuat...",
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
                                    maxLines = 1,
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
                            text = "Red Flag (${report.redFlags.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = CoralBearish
                        )
                        report.redFlags.take(3).forEach { flag ->
                            Text(
                                text = "• $flag",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            bandarOverlay?.avgPriceCautionNote?.takeIf { it.isNotBlank() }?.let { caution ->
                Text(
                    text = "Bandar: $caution",
                    style = MaterialTheme.typography.labelSmall,
                    color = WarmAmber,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (report.explanation.isNotBlank()) {
                Text(
                    text = report.explanation,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
                }
            }
        }
    }
}

