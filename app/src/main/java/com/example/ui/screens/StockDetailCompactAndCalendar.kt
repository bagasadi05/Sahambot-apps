package com.example.ui.screens

import com.example.ui.viewmodel.isNegatedOrAvoidScreenerVerdict
import com.example.ui.viewmodel.isPositiveScreenerBuyVerdict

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

internal fun formatTradingDayCountdownWib(tradingDays: Int?): String = when {
    tradingDays == null -> "Jadwal WIB"
    tradingDays > 0 -> "H-$tradingDays hari bursa WIB"
    tradingDays == 0 -> "Hari ini (WIB)"
    else -> "H+${kotlin.math.abs(tradingDays)} hari bursa lalu"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EventCalendarWibCard(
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
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            if (risk.statusNote.isNotBlank()) {
                Text(
                    text = risk.statusNote,
                    style = MaterialTheme.typography.labelSmall,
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
internal fun DetailCompactSignalCard(
    detail: StockDetailResponse,
    userSettings: UserSettings,
    assistantDirective: AssistantStockDirective?,
    tacticalCandidate: TacticalCandidate?,
    onExpandFullAnalysis: () -> Unit,
    modifier: Modifier = Modifier
) {
    val verdictUpper = detail.cek?.verdict?.uppercase(Locale.US).orEmpty()
    val isPositiveBuyVerdict = isPositiveScreenerBuyVerdict(verdictUpper)
    val isNegatedOrAvoidVerdict = isNegatedOrAvoidScreenerVerdict(verdictUpper)
    val isPositiveAccumVerdict = isPositiveBuyVerdict && verdictUpper.contains("ACCUM")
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
            simpleSignalLabel = if (isPositiveAccumVerdict) "CICIL BELI" else "BELI"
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
                isNegatedOrAvoidVerdict -> {
                    simpleSignalLabel = "HINDARI"
                    simpleSignalColor = CoralBearish
                    simpleSignalBg = CoralSurface.copy(alpha = 0.65f)
                    simpleSignalDesc = "Risiko tinggi"
                }
                isPositiveAccumVerdict -> {
                    simpleSignalLabel = "CICIL BELI"
                    simpleSignalColor = EmeraldBullish
                    simpleSignalBg = EmeraldSurface.copy(alpha = 0.65f)
                    simpleSignalDesc = "Cicil bertahap"
                }
                isPositiveBuyVerdict -> {
                    simpleSignalLabel = "BELI"
                    simpleSignalColor = EmeraldBullish
                    simpleSignalBg = EmeraldSurface.copy(alpha = 0.65f)
                    simpleSignalDesc = "Tren & volume kuat"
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
        (isPositiveBuyVerdict &&
            (hasArbRisk || allVetos.isNotEmpty() || isNonSyariahWarn))

    val riskyBuySummary: String = when {
        tacticalCandidate != null -> {
            "Taktis (${tacticalCandidate.lotScaleLabel}) • ${tacticalCandidate.regimeVetoReason.ifBlank { "SL ketat" }}"
        }
        assistantDirective?.action == AssistantAction.BELI_TAKTIS -> {
            assistantDirective.reasons.firstOrNull() ?: "Lot kecil & SL ketat"
        }
        hasRiskyBuySignal -> {
            buildList {
                if (hasArbRisk) add("Gap ARB")
                if (isNonSyariahWarn) add("Non-Syariah")
                addAll(allVetos.take(2))
            }.joinToString(" • ").ifBlank { "Ada catatan risiko" }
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

            // Compact 3-key-level strip (Entry / SL / TP1)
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
                        Text("Entry", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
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
                        Text("SL", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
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
                        Text("TP1", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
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
