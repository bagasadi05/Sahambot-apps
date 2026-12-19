package com.example.ui.screens

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import androidx.compose.runtime.rememberCoroutineScope
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddAlert
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ai.AiPortfolioAudit
import com.example.ai.AiUiState
import com.example.data.local.ExperienceMode
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.TradingProfile
import com.example.data.local.WatchlistEntity
import com.example.data.remote.TrackerReportResponse
import com.example.domain.BeiPricing
import com.example.domain.CalibrationConfidenceTier
import com.example.domain.ExecutionJournalExporter
import com.example.domain.SetupCalibrationBucket
import com.example.domain.SetupCalibrationEngine
import com.example.domain.SetupCalibrationReport
import com.example.ui.components.AiPortfolioAuditCard
import com.example.ui.components.AddPortfolioPositionDialog
import com.example.ui.components.AnimatedSpringDoubleCounter
import com.example.ui.components.ClosePositionDialog
import com.example.ui.components.CollapsibleSectionCard
import com.example.ui.components.EditPositionDialog
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ScreenerListSkeleton
import com.example.ui.components.ErrorStateCard
import com.example.ui.components.OfflineCacheBanner
import com.example.ui.components.PriceAlertCreateDialog
import com.example.ui.components.PriceAlertsTabContent
import com.example.ui.components.RealizedTradeCard
import com.example.ui.components.ServerSetupPromptCard
import com.example.ui.components.StockMotionKeys
import com.example.ui.components.bentoPressScale
import com.example.ui.components.SyariahBadge
import com.example.ui.components.VerdictChip
import com.example.ui.components.materialSharedAxisXTransition
import com.example.ui.components.stockSharedBounds
import com.example.ui.components.stockSharedElement
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.PriceLargeStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.PortfolioSummary
import com.example.ui.viewmodel.PriceAlertUiState
import com.example.ui.viewmodel.TrackerUiState
import com.example.ui.viewmodel.UiLoadState

@Composable
internal fun PortfolioBenchmarkDownsideStrip(
    portfolioPnlPct: Double,
    portfolioPnlIdr: Double,
    ihsgChangePct: Double?,
    experienceMode: ExperienceMode,
    modifier: Modifier = Modifier
) {
    val safePortfolioPct = if (portfolioPnlPct.isFinite()) portfolioPnlPct else 0.0
    val isDownside = portfolioPnlIdr < 0.0
    val relativeDelta = ihsgChangePct?.let { safePortfolioPct - it }
    val isOutperforming = relativeDelta != null && relativeDelta >= 0.0

    val containerBg = when {
        isOutperforming && !isDownside -> EmeraldSurface.copy(alpha = 0.28f)
        else -> SubtleSurface.copy(alpha = 0.88f)
    }
    val borderColor = when {
        isOutperforming && !isDownside -> EmeraldBullish.copy(alpha = 0.28f)
        isDownside -> ElectricCyan.copy(alpha = 0.24f)
        else -> HairlineBorder.copy(alpha = 0.65f)
    }

    Surface(
        color = containerBg,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier.testTag("portfolio_benchmark_downside_strip")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (ihsgChangePct != null && relativeDelta != null) {
                val badgeColor = if (isOutperforming) EmeraldBullish else WarmAmber
                val badgeBg = if (isOutperforming) {
                    EmeraldSurface.copy(alpha = 0.45f)
                } else {
                    AmberSurface.copy(alpha = 0.45f)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Insights,
                            contentDescription = null,
                            tint = if (isOutperforming) EmeraldBullish else ElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Vs IHSG (${BeiPricing.formatPercent(ihsgChangePct)})",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        color = badgeBg,
                        shape = CircleShape
                    ) {
                        Text(
                            text = if (isOutperforming) {
                                "Unggul ${BeiPricing.formatPercent(relativeDelta)}"
                            } else {
                                "${BeiPricing.formatPercent(relativeDelta)} vs IHSG"
                            },
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            if (isDownside) {
                val calmNote = if (ihsgChangePct != null && ihsgChangePct < 0.0 && isOutperforming) {
                    "Lebih tahan dari IHSG — patuhi batas Stop Loss."
                } else {
                    "Fluktuasi wajar — tetap patuhi batas Stop Loss."
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(15.dp)
                    )
                    Text(
                        text = calmNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        }
    }
}

@Composable
internal fun PortfolioSectionHeader(
    title: String,
    count: Int,
    accentColor: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )
        Surface(
            color = accentColor.copy(alpha = 0.14f),
            shape = CircleShape
        ) {
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accentColor,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PortfolioPositionCard(
    pos: PortfolioPositionEntity,
    badgeText: String,
    badgeColor: Color,
    hideBalance: Boolean,
    showMatchAction: Boolean,
    onOpenTicker: () -> Unit,
    onMarkMatched: () -> Unit,
    onEdit: () -> Unit,
    onCloseSell: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isMatched = pos.status == "MATCHED"
    val refPrice = pos.lastPrice?.takeIf { it > 0.0 } ?: pos.entryPrice
    val (pnlIdr, pnlPct) = remember(isMatched, pos.lots, pos.entryPrice, refPrice) {
        if (isMatched) {
            BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, refPrice)
        } else 0.0 to 0.0
    }
    val pnlColor = if (pnlIdr >= 0.0) EmeraldBullish else CoralBearish

    val posInteractionSource = remember { MutableInteractionSource() }
    val posCardShape = RoundedCornerShape(20.dp)
    Surface(
        shape = posCardShape,
        color = SlateSurface,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .bentoPressScale(posInteractionSource)
            .clip(posCardShape)
            .clickable(
                interactionSource = posInteractionSource,
                indication = LocalIndication.current,
                onClick = onOpenTicker
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header: Ticker + badges + delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = pos.ticker,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    SyariahBadge(isSyariah = pos.isSyariah)
                    Surface(
                        color = badgeColor.copy(alpha = 0.16f),
                        shape = CircleShape
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus posisi",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Lot + Avg vs Net P&L / Order Date (collision-safe on 360dp widths)
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "${pos.lots} lot • ${BeiPricing.formatPriceIdr(pos.entryPrice)}",
                    style = MetricValueStyle,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 8.dp)
                )
                if (isMatched) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (hideBalance) "Rp ••••••" else BeiPricing.formatIdr(pnlIdr),
                            style = MetricValueStyle,
                            color = pnlColor,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            color = pnlColor.copy(alpha = 0.14f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = BeiPricing.formatPercent(pnlPct),
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.Bold,
                                color = pnlColor,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                } else {
                    Text(
                        text = pos.orderDateWib,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
            }

            // Adaptive price levels strip
            val isLargeFont = LocalDensity.current.fontScale >= 1.4f
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.padding(end = 4.dp)
            ) {
                if (isLargeFont) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PositionLevelCell("Stop Loss", BeiPricing.formatPriceIdr(pos.stopLoss), CoralBearish, Modifier.weight(1f))
                            PositionLevelCell("Target TP1", BeiPricing.formatPriceIdr(pos.takeProfit1), EmeraldBullish, Modifier.weight(1f))
                        }
                        PositionLevelCell("Harga", BeiPricing.formatPriceIdr(refPrice), TextSecondary, Modifier.fillMaxWidth())
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        PositionLevelCell("Stop Loss", BeiPricing.formatPriceIdr(pos.stopLoss), CoralBearish, Modifier.weight(1f))
                        PositionLevelCell("Target TP1", BeiPricing.formatPriceIdr(pos.takeProfit1), EmeraldBullish, Modifier.weight(1f))
                        PositionLevelCell("Harga", BeiPricing.formatPriceIdr(refPrice), TextSecondary, Modifier.weight(1f))
                    }
                }
            }

            if (pos.stopLoss > 0.0 && pos.takeProfit1 > pos.stopLoss && refPrice > 0.0) {
                SlToTp1ProgressBar(
                    positionId = pos.id,
                    stopLoss = pos.stopLoss,
                    entryPrice = pos.entryPrice,
                    currentPrice = refPrice,
                    takeProfit1 = pos.takeProfit1,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp)
                )
            }

            if (isMatched && pos.lots > 0 && pos.entryPrice > 0.0 && refPrice > 0.0) {
                val partialTarget = remember(pos.takeProfit1, pos.entryPrice) {
                    val raw = if (pos.takeProfit1 > 0.0) minOf(pos.takeProfit1, pos.entryPrice * 1.04) else pos.entryPrice * 1.04
                    BeiPricing.roundToBeiFraction(raw)
                }
                val partialHit = partialTarget > 0.0 && refPrice >= partialTarget
                val heldTradingDays = remember(pos.orderDateWib, pos.createdAt) {
                    countBeiWeekdaysSince(pos.orderDateWib, pos.createdAt)
                }
                val targetPriceText = remember(partialTarget) { BeiPricing.formatPriceIdr(partialTarget) }
                Surface(
                    color = if (partialHit) EmeraldSurface.copy(alpha = 0.40f) else ElevatedNavy.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                pos.lots == 1 && partialHit -> "Target 100% tercapai • $targetPriceText"
                                partialHit -> "TP 50% tercapai • $targetPriceText + Trail"
                                pos.lots == 1 -> "Exit 100%: $targetPriceText"
                                else -> "TP 50%: $targetPriceText • Trail"
                            },
                            style = MonoLabelSmallStyle,
                            fontWeight = if (partialHit) FontWeight.Bold else FontWeight.Medium,
                            color = if (partialHit) EmeraldBullish else TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        if (heldTradingDays >= 5) {
                            Surface(
                                color = AmberSurface.copy(alpha = 0.75f),
                                shape = CircleShape
                            ) {
                                Text(
                                    text = "H$heldTradingDays • Cek",
                                    style = MonoLabelSmallStyle,
                                    color = WarmAmber,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (pos.notes.isNotBlank()) {
                Text(
                    text = pos.notes,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(end = 4.dp)
                )
            }

            if (isMatched) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onEdit,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = SubtleSurface,
                            contentColor = TextPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("edit_position_${pos.id}")
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Edit / Avg",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = onCloseSell,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = EmeraldBullish.copy(alpha = 0.16f),
                            contentColor = EmeraldBullish
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("close_position_${pos.id}")
                    ) {
                        Icon(
                            Icons.Rounded.Sell,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Jual",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (showMatchAction) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onEdit,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = SubtleSurface,
                            contentColor = TextPrimary
                        ),
                        modifier = Modifier
                            .weight(0.9f)
                            .heightIn(min = 48.dp)
                            .testTag("edit_position_${pos.id}")
                    ) {
                        Icon(
                            Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            "Edit",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    FilledTonalButton(
                        onClick = onMarkMatched,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = EmeraldBullish.copy(alpha = 0.16f),
                            contentColor = EmeraldBullish
                        ),
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Sudah Match",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else {
                FilledTonalButton(
                    onClick = onEdit,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = SubtleSurface,
                        contentColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 4.dp)
                        .heightIn(min = 48.dp)
                        .testTag("edit_position_${pos.id}")
                ) {
                    Icon(
                        Icons.Rounded.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "Edit Order",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
internal fun PositionLevelCell(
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
            style = MonoLabelSmallStyle,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccuracyTrackerTabContent(
    trackerState: TrackerUiState,
    onRefresh: () -> Unit,
    onEvaluate: () -> Unit,
    onOpenSettings: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "tracker_header_card", contentType = "tracker_header") {
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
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
                            text = "Rapor Akurasi",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "Audit sinyal H+5 / H+20",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                    if (trackerState.reportState !is UiLoadState.StandaloneNotice) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                                Icon(
                                    Icons.Rounded.Refresh,
                                    contentDescription = "Muat ulang rapor",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            FilledTonalButton(
                                onClick = onEvaluate,
                                enabled = !trackerState.isEvaluating,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = CyanMuted,
                                    contentColor = ElectricCyan
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("evaluate_tracker_button")
                            ) {
                                Text(
                                    text = if (trackerState.isEvaluating) "Proses..." else "Evaluasi",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }

        if (trackerState.feedback != null) {
            item(key = "tracker_feedback_banner", contentType = "feedback_banner") {
                OfflineCacheBanner(message = trackerState.feedback)
            }
        }

        when (val rState = trackerState.reportState) {
            UiLoadState.Idle, UiLoadState.Loading -> {
                item(key = "tracker_loading", contentType = "loading") {
                    ScreenerListSkeleton(
                        itemCount = 3,
                        modifier = Modifier.testTag("tracker_loading_skeleton")
                    )
                }
            }
            is UiLoadState.StandaloneNotice -> {
                item(key = "tracker_standalone_notice", contentType = "empty_state") {
                    EmptyStateCard(
                        icon = Icons.Rounded.Assessment,
                        title = "Membutuhkan Server Backend",
                        subtitle = rState.message,
                        actionLabel = "Buka Pengaturan",
                        onAction = onOpenSettings
                    )
                }
            }
            is UiLoadState.NeedsConfig -> {
                item(key = "tracker_needs_config", contentType = "empty_state") {
                    ServerSetupPromptCard(message = rState.message, onOpenSettings = onOpenSettings)
                }
            }
            is UiLoadState.Error -> {
                item(key = "tracker_error", contentType = "error_state") {
                    ErrorStateCard(message = rState.message, onRetry = onRefresh, onOpenSettings = onOpenSettings)
                }
            }
            is UiLoadState.Ready -> {
                val report = rState.data
                item(key = "tracker_summary_card", contentType = "tracker_summary") {
                    TrackerSummaryCard(report = report)
                }
                if (report.byRegime.isNotEmpty()) {
                    item(key = "tracker_by_regime_card", contentType = "tracker_by_regime") {
                        Card(
                            shape = MaterialTheme.shapes.large,
                            colors = CardDefaults.cardColors(containerColor = SlateSurface)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("Per Rezim IHSG", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                report.byRegime.forEach { (regimeName, stat) ->
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Text(
                                            text = regimeName,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (regimeName == "RISK_ON") EmeraldBullish else WarmAmber
                                        )
                                        Text(
                                            text = "Total ${stat.total} • Fill ${stat.filled} • TP1 ${stat.tp1} • SL ${stat.sl}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TrackerSummaryCard(report: TrackerReportResponse) {
    Card(
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val isLargeFont = LocalDensity.current.fontScale >= 1.4f
            if (isLargeFont) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerStat("Fill Rate", BeiPricing.formatPercent(report.fillRatePct, signed = false), ElectricCyan, Modifier.weight(1f))
                    TrackerStat("Win Rate", BeiPricing.formatPercent(report.winRatePct, signed = false), EmeraldBullish, Modifier.weight(1f))
                }
                HorizontalDivider(color = HairlineBorder)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerStat("SL Hit", BeiPricing.formatPercent(report.slRatePct, signed = false), CoralBearish, Modifier.weight(1f))
                    TrackerStat("Avg Net", BeiPricing.formatPercent(report.avgClosedReturnPct), TextPrimary, Modifier.weight(1f))
                }
                HorizontalDivider(color = HairlineBorder)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerStat("Sinyal", report.totalRecords.toString(), TextPrimary, Modifier.weight(1f))
                    TrackerStat("Selesai", "${report.filledCount}/${report.closedCount}", TextSecondary, Modifier.weight(1f))
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerStat("Fill Rate", BeiPricing.formatPercent(report.fillRatePct, signed = false), ElectricCyan, Modifier.weight(1f))
                    TrackerStat("Win Rate", BeiPricing.formatPercent(report.winRatePct, signed = false), EmeraldBullish, Modifier.weight(1f))
                    TrackerStat("SL Hit", BeiPricing.formatPercent(report.slRatePct, signed = false), CoralBearish, Modifier.weight(1f))
                }
                HorizontalDivider(color = HairlineBorder)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TrackerStat("Avg Net", BeiPricing.formatPercent(report.avgClosedReturnPct), TextPrimary, Modifier.weight(1f))
                    TrackerStat("Sinyal", report.totalRecords.toString(), TextPrimary, Modifier.weight(1f))
                    TrackerStat("Selesai", "${report.filledCount}/${report.closedCount}", TextSecondary, Modifier.weight(1f))
                }
            }
            HorizontalDivider(color = HairlineBorder)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Pending ${report.pending}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Text("Open ${report.open}", style = MaterialTheme.typography.labelSmall, color = WarmAmber)
                Text("Expired ${report.expiredUnfilled}", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Text("TP1 ${report.tp1HitCount} • SL ${report.slHitCount}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }
    }
}

@Composable
internal fun TrackerStat(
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
            style = PriceLargeStyle,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun SlToTp1ProgressBar(
    positionId: Long,
    stopLoss: Double,
    entryPrice: Double,
    currentPrice: Double,
    takeProfit1: Double,
    modifier: Modifier = Modifier
) {
    val range = (takeProfit1 - stopLoss).coerceAtLeast(1.0)
    val progress = ((currentPrice - stopLoss) / range).toFloat().coerceIn(0f, 1f)
    val entryFraction = ((entryPrice - stopLoss) / range).toFloat().coerceIn(0f, 1f)
    val distToSlPct = ((stopLoss - currentPrice) / currentPrice) * 100.0
    val distToTp1Pct = ((takeProfit1 - currentPrice) / currentPrice) * 100.0

    val fillColor = when {
        currentPrice <= stopLoss || progress < 0.25f -> CoralBearish
        progress < 0.50f -> WarmAmber
        progress < 0.80f -> ElectricCyan
        else -> EmeraldBullish
    }
    val statusLabel = when {
        currentPrice <= stopLoss -> "Tersentuh SL"
        currentPrice >= takeProfit1 -> "Capai TP1"
        progress < 0.25f -> "Dekat SL"
        progress >= 0.80f -> "Dekat TP1"
        else -> "SL → TP1"
    }
    val trackColor = ElevatedNavy
    val entryTickColor = TextMuted.copy(alpha = 0.85f)

    Column(
        modifier = modifier.testTag("sl_tp_progress_$positionId"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SL ${BeiPricing.formatPercent(distToSlPct)}",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.SemiBold,
                color = CoralBearish,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fillColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "TP1 ${BeiPricing.formatPercent(distToTp1Pct)}",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.SemiBold,
                color = EmeraldBullish,
                maxLines = 1,
                softWrap = false
            )
        }
        Spacer(
            modifier = Modifier
                .fillMaxWidth()
                .height(10.dp)
                .drawWithCache {
                    val cy = size.height / 2f
                    val strokePx = 6.dp.toPx()
                    val pad = strokePx / 2f
                    val usableW = (size.width - strokePx).coerceAtLeast(1f)
                    val trackStart = Offset(pad, cy)
                    val trackEnd = Offset(pad + usableW, cy)
                    val fillEndX = pad + usableW * progress
                    val fillEnd = Offset(fillEndX, cy)
                    val entryX = pad + usableW * entryFraction
                    val tickStart = Offset(entryX, 1.dp.toPx())
                    val tickEnd = Offset(entryX, size.height - 1.dp.toPx())
                    val tickStroke = 1.5.dp.toPx()
                    val dotRadius = 4.dp.toPx()

                    onDrawBehind {
                        drawLine(
                            color = trackColor,
                            start = trackStart,
                            end = trackEnd,
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                        if (progress > 0f) {
                            drawLine(
                                color = fillColor,
                                start = trackStart,
                                end = fillEnd,
                                strokeWidth = strokePx,
                                cap = StrokeCap.Round
                            )
                        }
                        drawLine(
                            color = entryTickColor,
                            start = tickStart,
                            end = tickEnd,
                            strokeWidth = tickStroke,
                            cap = StrokeCap.Round
                        )
                        drawCircle(
                            color = fillColor,
                            radius = dotRadius,
                            center = fillEnd
                        )
                    }
                }
        )
    }
}

@Composable
internal fun PortfolioKpiTile(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SubtleSurface.copy(alpha = 0.85f),
        shape = RoundedCornerShape(14.dp),
        border = null,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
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
                color = valueColor,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun EditorialPortfolioEmptyCard(
    onAddFirstPosition: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                border = null,
                color = SubtleSurface,
                modifier = Modifier
                    .width(198.dp)
                    .height(148.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_empty_portfolio),
                    contentDescription = "Ilustrasi portofolio kosong",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Text(
                text = "Mulai Portofolio Pertamamu",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Pantau P&L & target BEI.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Button(
                onClick = onAddFirstPosition,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = ElectricCyan,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
            ) {
                Text(
                    text = "+ Catat Saham Pertama",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

