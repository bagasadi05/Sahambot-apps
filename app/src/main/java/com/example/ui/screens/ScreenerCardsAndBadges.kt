package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.material3.HorizontalDivider
import androidx.compose.ui.graphics.Path
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.SahamBotApplication
import com.example.data.local.CachedStockDetailEntity
import com.example.data.local.DataSourceMode
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.StockDetailResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import com.example.data.local.ExperienceMode
import com.example.data.local.TradingProfile
import com.example.data.remote.MlShadowRankingItemDto
import com.example.data.remote.ScreenerItemDto
import com.example.domain.BeiPricing
import com.example.domain.RelativeTwelveFactorRank
import com.example.domain.TacticalCandidate
import com.example.domain.TacticalEvaluationSummary
import com.example.ui.components.AiScreenerBriefingCard
import com.example.ai.AiUiState
import com.example.ui.components.CompactRegimePillCard
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.ErrorStateCard
import com.example.ui.components.MiniScoreRing
import com.example.ui.components.OfflineCacheBanner
import com.example.ui.components.RealAreaSparkline
import com.example.ui.components.bentoPressScale
import com.example.ui.components.formatVerdictLabel
import com.example.ui.components.RegimeBannerSkeleton
import com.example.ui.components.ScreenerListSkeleton
import com.example.ui.components.ServerSetupPromptCard
import com.example.ui.components.StockMotionKeys
import com.example.ui.components.VerdictChip
import com.example.ui.components.stockSharedBounds
import com.example.ui.components.stockSharedElement
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.viewmodel.isNegatedOrAvoidScreenerVerdict
import com.example.ui.viewmodel.isPositiveScreenerBuyVerdict
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.PriceLargeStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.ScreenerSort
import com.example.ui.viewmodel.ScreenerUiState
import com.example.ui.viewmodel.UiLoadState
import java.util.Locale

@Composable
internal fun SmartZeroLayakRiskOffHeaderCard(
    summary: TacticalEvaluationSummary,
    onJumpNearValid: () -> Unit,
    onResetFilter: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalTerminalColors.current.isDark
    val vetoReasonText = summary.primaryRegimeVetoReason?.takeIf { it.isNotBlank() }
        ?: "IHSG defensif: BUY reguler ditahan untuk jaga modal."

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("smart_zero_layak_risk_off_card"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.42f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "0 Sinyal Layak — Mode Defensif IHSG",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                )
                Surface(
                    color = CoralSurface.copy(alpha = 0.75f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = summary.regimeLabel?.takeIf { it.isNotBlank() } ?: "RISK-OFF",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.Bold,
                        color = CoralBearish,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            Surface(
                color = CoralSurface.copy(alpha = 0.45f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(0.5.dp, CoralBearish.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = vetoReasonText,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${summary.regimeVetoedHighPowerCount} saham ber-RawPower ≥65 tertahan veto rezim IHSG",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.SemiBold,
                        color = WarmAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onJumpNearValid,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WarmAmber,
                        contentColor = if (isDark) ObsidianBg else TextPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp)
                        .testTag("zero_layak_jump_near_valid")
                ) {
                    Text(
                        text = "Hampir Valid (≤3%)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onResetFilter,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, HairlineBorder),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 46.dp)
                        .testTag("zero_layak_reset_filter")
                ) {
                    Text(
                        text = "Reset",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
internal fun TacticalDisclaimerBanner(
    disclaimer: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {}
            .testTag("tactical_disclaimer_banner"),
        color = AmberSurface.copy(alpha = 0.55f),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "MODE TAKTIS RISK-OFF",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.Bold,
                color = WarmAmber
            )
            Text(
                text = disclaimer,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun SmartZeroLayakTacticalSection(
    summary: TacticalEvaluationSummary,
    onOpenTicker: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("tactical_candidates_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        TacticalDisclaimerBanner(disclaimer = summary.disclaimer)

        Text(
            text = "Kandidat Taktis Teratas (${summary.candidates.size})",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = WarmAmber,
            modifier = Modifier.padding(horizontal = 2.dp)
        )

        summary.candidates.forEach { candidate ->
            TacticalCandidateCard(
                candidate = candidate,
                onClick = { onOpenTicker(candidate.item.ticker) }
            )
        }
    }
}

@Composable
internal fun TacticalCandidateCard(
    candidate: TacticalCandidate,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isDark = LocalTerminalColors.current.isDark
    val item = candidate.item
    val changePct = item.changePercent
    val changeColor = when {
        changePct == null -> TextSecondary
        changePct > 0.0 -> EmeraldBullish
        changePct < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    val originalVerdict = item.verdict?.takeIf { it.isNotBlank() } ?: "WAIT"

    Card(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .testTag("tactical_card_${item.ticker}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.42f))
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = WarmAmber,
                        shape = CircleShape
                    ) {
                        Text(
                            text = "TAKTIS · 25-50% LOT",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = if (isDark) ObsidianBg else TextPrimary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Surface(
                        color = AmberSurface.copy(alpha = 0.65f),
                        shape = CircleShape,
                        border = BorderStroke(0.5.dp, WarmAmber.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = candidate.lotScaleLabel,
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = WarmAmber,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
                Text(
                    text = "Verdict Asli: $originalVerdict",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMuted,
                    maxLines = 1
                )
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
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = item.ticker,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1
                    )
                    Text(
                        text = item.name ?: item.sector ?: "—",
                        style = MaterialTheme.typography.bodySmall,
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
                        text = BeiPricing.formatPriceIdr(item.price),
                        style = PriceLargeStyle,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1
                    )
                    val dirArrow = when {
                        changePct == null -> ""
                        changePct > 0.0 -> "▲ "
                        changePct < 0.0 -> "▼ "
                        else -> ""
                    }
                    Text(
                        text = "$dirArrow${BeiPricing.formatPercent(changePct)}",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.SemiBold,
                        color = changeColor,
                        maxLines = 1
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RawPower ${candidate.effectiveRawPower}",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.Bold,
                    color = EmeraldBullish,
                    maxLines = 1
                )
                Text(
                    text = "RS20D ${BeiPricing.formatPercent(candidate.rsIhsg20d)}",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = ElectricCyan,
                    maxLines = 1
                )
            }

            Text(
                text = candidate.tightStopLossNote,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun ScreenerEditorialEmptyState(
    title: String,
    subtitle: String,
    actionLabel: String,
    onAction: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(0.5.dp, HairlineBorder.copy(alpha = 0.38f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.7f)),
                color = ElevatedNavy.copy(alpha = 0.35f)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_empty_screener),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(width = 196.dp, height = 148.dp)
                        .clip(RoundedCornerShape(18.dp))
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Button(
                onClick = onAction,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldBullish,
                    contentColor = if (LocalTerminalColors.current.isDark) ObsidianBg else MaterialTheme.colorScheme.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("screener_reset_filter_button")
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

private val ScreenerCardShape = RoundedCornerShape(20.dp)

@Composable
internal fun ScreenerStockCard(
    item: ScreenerItemDto,
    isSelected: Boolean,
    isWatchlisted: Boolean,
    relativeRank: RelativeTwelveFactorRank?,
    mlShadowItem: MlShadowRankingItemDto? = null,
    isCompared: Boolean,
    showProBadges: Boolean = true,
    onClick: () -> Unit,
    onToggleWatchlist: () -> Unit,
    onToggleCompare: () -> Unit,
    modifier: Modifier = Modifier
) {
    val changePct = item.changePercent
    val changeColor = when {
        changePct == null -> TextSecondary
        changePct > 0.0 -> EmeraldBullish
        changePct < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    val verdictUpper = remember(item.verdict) { item.verdict?.uppercase().orEmpty() }
    val verdictLabel = remember(item.verdict) { formatVerdictLabel(item.verdict) }
    val verdictColor = when {
        isPositiveScreenerBuyVerdict(verdictUpper) -> EmeraldBullish
        isNegatedOrAvoidScreenerVerdict(verdictUpper) -> CoralBearish
        else -> WarmAmber
    }
    val priceFormatted = remember(item.price) { BeiPricing.formatPriceIdr(item.price) }
    val changeFormatted = remember(changePct) { BeiPricing.formatPercent(changePct) }
    val rsLabel = remember(item.rsIhsg20d) {
        item.rsIhsg20d?.let { "RS ${BeiPricing.formatPercent(it)}" }.orEmpty()
    }
    val metaText = remember(
        item.netRiskReward,
        item.probTpPct,
        item.expectedR,
        showProBadges,
        relativeRank?.quintile
    ) {
        buildList {
            item.netRiskReward?.takeIf { it > 0.0 }?.let { add(String.format(Locale.US, "R:R %.1fx", it)) }
            val tpPct = item.probTpPct
            val ev = item.expectedR?.takeIf { it.isFinite() }
            if (tpPct != null && ev != null) {
                add("TP $tpPct% · ${String.format(Locale.US, "%+.1fR", ev)}")
            }
            if (showProBadges && relativeRank != null) add(relativeRank.quintile)
        }.joinToString(" · ")
    }

    val cardInteractionSource = remember { MutableInteractionSource() }
    val cardShape = ScreenerCardShape
    val cardBg = if (isSelected) ElevatedNavy.copy(alpha = 0.85f) else SlateSurface
    val cardBorderColor = if (isSelected) ElectricCyan.copy(alpha = 0.55f) else HairlineBorder.copy(alpha = 0.60f)
    val verdictBadgeBg = when {
        isPositiveScreenerBuyVerdict(verdictUpper) -> EmeraldSurface
        isNegatedOrAvoidScreenerVerdict(verdictUpper) -> CoralSurface
        else -> AmberSurface
    }
    val tpPctVal = item.probTpPct
    val slPctVal = item.probSlPct
    val evVal = item.expectedR?.takeIf { it.isFinite() }

    Surface(
        shape = cardShape,
        color = cardBg,
        border = BorderStroke(1.dp, cardBorderColor),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .bentoPressScale(cardInteractionSource)
            .clickable(
                interactionSource = cardInteractionSource,
                indication = LocalIndication.current,
                onClick = onClick
            )
            .testTag("screener_card_${item.ticker}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // LEFT: Animated-style Mini Radial Score Ring (0-100)
                MiniScoreRing(
                    score = item.powerScore,
                    accentColor = verdictColor,
                    size = 40.dp
                )

                // Ticker + Syariah dot + Concise Pill + 1-line Name
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = item.ticker,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            modifier = Modifier.stockSharedElement(
                                key = StockMotionKeys.ticker(item.ticker),
                                enabled = isSelected
                            )
                        )
                        if (item.isSyariah) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(EmeraldBullish)
                            )
                        }
                        Surface(
                            color = verdictBadgeBg,
                            shape = CircleShape
                        ) {
                            Text(
                                text = verdictLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = verdictColor,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.5.dp)
                            )
                        }
                    }
                    Text(
                        text = item.name ?: item.sector ?: "—",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // CENTER: Real 20D Smooth Bezier Area Sparkline (60fps drawWithCache)
                RealAreaSparkline(
                    prices = item.sparklinePrices,
                    changePercent = changePct ?: 0.0,
                    rs20d = item.rsIhsg20d ?: 0.0,
                    lineColor = changeColor,
                    modifier = Modifier.size(width = 62.dp, height = 30.dp)
                )

                // RIGHT: Tabular Hero Price + % + Watchlist Star
                Column(
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = priceFormatted,
                        style = PriceLargeStyle,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        modifier = Modifier.stockSharedElement(
                            key = StockMotionKeys.price(item.ticker),
                            enabled = isSelected
                        )
                    )
                    Text(
                        text = changeFormatted,
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.SemiBold,
                        color = changeColor,
                        maxLines = 1
                    )
                }

                WatchlistIconToggle(
                    ticker = item.ticker,
                    isWatchlisted = isWatchlisted,
                    onClick = onToggleWatchlist
                )
            }

            // BOTTOM VISUAL STRIP: Micro TP/SL Probability Bar + Compact Numeric Readout + Compare
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (tpPctVal != null && slPctVal != null) {
                        val tpF = (tpPctVal / 100f).coerceIn(0f, 1f)
                        val slF = (slPctVal / 100f).coerceIn(0f, 1f - tpF)
                        val tpCol = EmeraldBullish
                        val midCol = TextMuted.copy(alpha = 0.28f)
                        val slCol = CoralBearish
                        Spacer(
                            modifier = Modifier
                                .size(width = 52.dp, height = 5.dp)
                                .clip(CircleShape)
                                .drawWithCache {
                                    val w = size.width.coerceAtLeast(1f)
                                    val h = size.height
                                    val tpW = w * tpF
                                    val slW = w * slF
                                    val midW = (w - tpW - slW).coerceAtLeast(0f)
                                    onDrawBehind {
                                        if (tpW > 0f) drawRect(tpCol, Offset.Zero, androidx.compose.ui.geometry.Size(tpW, h))
                                        if (midW > 0f) drawRect(midCol, Offset(tpW, 0f), androidx.compose.ui.geometry.Size(midW, h))
                                        if (slW > 0f) drawRect(slCol, Offset(tpW + midW, 0f), androidx.compose.ui.geometry.Size(slW, h))
                                    }
                                }
                        )
                        val evSummary = remember(tpPctVal, evVal, item.netRiskReward) {
                            buildList {
                                add("TP $tpPctVal%")
                                if (evVal != null) add(String.format(Locale.US, "%+.1fR", evVal))
                                item.netRiskReward?.takeIf { it > 0.0 }?.let {
                                    add(String.format(Locale.US, "R:R %.1fx", it))
                                }
                            }.joinToString(" · ")
                        }
                        Text(
                            text = evSummary,
                            style = MonoLabelSmallStyle,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (metaText.isNotEmpty()) {
                        Text(
                            text = metaText,
                            style = MonoLabelSmallStyle,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (rsLabel.isNotBlank()) {
                        Text(
                            text = rsLabel,
                            style = MonoLabelSmallStyle,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (showProBadges && mlShadowItem != null) {
                        val tierUpper = mlShadowItem.shadowTier.uppercase(Locale.US)
                        val (badgeFg, badgeBg) = when {
                            tierUpper.startsWith("TOP_ALPHA") -> VioletPoc to ElevatedNavy
                            tierUpper == "WATCH" -> ElectricCyan to CyanMuted.copy(alpha = 0.55f)
                            tierUpper == "AVOID" -> CoralBearish to CoralSurface.copy(alpha = 0.55f)
                            else -> TextSecondary to ElevatedNavy.copy(alpha = 0.65f)
                        }
                        Surface(
                            color = badgeBg,
                            shape = CircleShape,
                            border = BorderStroke(0.5.dp, badgeFg.copy(alpha = 0.45f)),
                            modifier = Modifier.testTag("screener_ml_badge_${item.ticker}")
                        ) {
                            Text(
                                text = "ML ${mlShadowItem.csRankPct.toInt()}% · P${mlShadowItem.beatIhsgProbPct.toInt()}%",
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.SemiBold,
                                color = badgeFg,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                CompareToggleChip(
                    ticker = item.ticker,
                    isCompared = isCompared,
                    onClick = onToggleCompare
                )
            }
        }
    }
}

@Composable
internal fun DirectionalMomentumIndicator(
    changePercent: Double,
    rs20d: Double,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    val baselineColor = HairlineBorder.copy(alpha = 0.55f)
    Box(
        modifier = modifier
            .semantics {
                contentDescription = "Arah momentum RS20D ke harian"
            }
            .drawWithCache {
                val w = size.width
                val h = size.height
                if (w <= 0f || h <= 0f) {
                    return@drawWithCache onDrawBehind {}
                }

                val baselineY = h * 0.5f
                val baselineStrokePx = 1.dp.toPx()

                // Straight 2-segment trajectory: neutral start -> RS20d slope -> 1D daily move
                val rsNorm = (rs20d.coerceIn(-15.0, 15.0) / 15.0).toFloat()
                val dayNorm = (changePercent.coerceIn(-8.0, 8.0) / 8.0).toFloat()
                val midYFrac = (0.5f - rsNorm * 0.32f).coerceIn(0.14f, 0.86f)
                val endYFrac = (midYFrac - dayNorm * 0.28f).coerceIn(0.12f, 0.88f)

                val xMid = w * 0.62f
                val yMid = midYFrac * h
                val xEnd = w - 2.dp.toPx()
                val yEnd = endYFrac * h

                val path = Path().apply {
                    moveTo(0f, baselineY)
                    lineTo(xMid, yMid)
                    lineTo(xEnd, yEnd)
                }
                val lineStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val pathColor = lineColor.copy(alpha = 0.90f)
                val dotRadius = 2.2.dp.toPx()
                val endCenter = Offset(xEnd, yEnd)

                onDrawBehind {
                    drawLine(
                        color = baselineColor,
                        start = Offset(0f, baselineY),
                        end = Offset(w, baselineY),
                        strokeWidth = baselineStrokePx
                    )
                    drawPath(
                        path = path,
                        color = pathColor,
                        style = lineStroke
                    )
                    drawCircle(
                        color = lineColor,
                        radius = dotRadius,
                        center = endCenter
                    )
                }
            }
    )
}

@Composable
internal fun TickerIdentityBlock(
    ticker: String,
    companyName: String,
    isSyariah: Boolean,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text(
                text = ticker,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.stockSharedElement(StockMotionKeys.ticker(ticker))
            )
            if (isSyariah) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_syariah_emblem),
                    contentDescription = "Saham Syariah DES",
                    tint = EmeraldBullish,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        Text(
            text = companyName,
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
internal fun ChangePercentPill(
    changePercent: Double?,
    textColor: Color,
    backgroundColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = backgroundColor,
        shape = CircleShape
    ) {
        Text(
            text = BeiPricing.formatPercent(changePercent),
            style = MonoLabelSmallStyle,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
        )
    }
}

@Composable
internal fun PowerScoreRingBadge(
    powerScore: Int?,
    modifier: Modifier = Modifier
) {
    val score = powerScore?.coerceIn(0, 100)
    val accent = when {
        score == null -> TextMuted
        score >= 70 -> EmeraldBullish
        score >= 50 -> ElectricCyan
        score >= 35 -> WarmAmber
        else -> CoralBearish
    }
    val trackColor = HairlineBorder.copy(alpha = 0.5f)
    val sweepFraction = (score ?: 0) / 100f
    val semanticLabel = if (score != null) "PowerScore $score dari 100" else "PowerScore belum tersedia"

    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = semanticLabel
        },
        color = accent.copy(alpha = 0.12f),
        shape = CircleShape,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f))
    ) {
        Row(
            modifier = Modifier.padding(start = 5.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Spacer(
                modifier = Modifier
                    .size(15.dp)
                    .drawWithCache {
                        val strokeWidth = 2.dp.toPx()
                        val trackStroke = Stroke(width = strokeWidth)
                        val activeStroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                        onDrawBehind {
                            drawArc(
                                color = trackColor,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = trackStroke
                            )
                            if (score != null && sweepFraction > 0f) {
                                drawArc(
                                    color = accent,
                                    startAngle = -90f,
                                    sweepAngle = 360f * sweepFraction,
                                    useCenter = false,
                                    style = activeStroke
                                )
                            }
                        }
                    }
            )
            Text(
                text = if (score != null) "PS $score" else "PS —",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.Bold,
                color = accent,
                letterSpacing = 0.1.sp,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun TwelveFactorQuintileBadge(
    quintile: String,
    modifier: Modifier = Modifier
) {
    val normalized = quintile.trim().uppercase()
    val accent = when (normalized) {
        "Q5" -> EmeraldBullish
        "Q4" -> ElectricCyan
        "Q3" -> TextSecondary
        "Q2" -> WarmAmber
        "Q1" -> CoralBearish
        else -> TextSecondary
    }
    Surface(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "Kuintil 12-Faktor $normalized"
        },
        color = accent.copy(alpha = 0.14f),
        shape = CircleShape,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f))
    ) {
        Text(
            text = normalized,
            style = MonoLabelSmallStyle,
            fontWeight = FontWeight.Bold,
            color = accent,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

@Composable
internal fun CompareToggleChip(
    ticker: String,
    isCompared: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isCompared) CyanMuted else ElevatedNavy.copy(alpha = 0.72f)
    val borderColor = if (isCompared) ElectricCyan.copy(alpha = 0.7f) else HairlineBorder.copy(alpha = 0.65f)
    val contentColor = if (isCompared) ElectricCyan else TextMuted
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = if (isCompared) {
                    "Hapus $ticker dari perbandingan"
                } else {
                    "Tambahkan $ticker ke perbandingan"
                }
            }
            .clickable(onClick = onClick)
            .testTag("compare_toggle_$ticker"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.size(32.dp),
            color = containerColor,
            shape = CircleShape,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isCompared) Icons.Rounded.Check else Icons.AutoMirrored.Rounded.CompareArrows,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
internal fun WatchlistIconToggle(
    ticker: String,
    isWatchlisted: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val containerColor = if (isWatchlisted) CyanMuted else SubtleSurface
    val borderColor = if (isWatchlisted) ElectricCyan.copy(alpha = 0.55f) else HairlineBorder.copy(alpha = 0.8f)
    Box(
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = if (isWatchlisted) {
                    "Hapus $ticker dari watchlist"
                } else {
                    "Simpan $ticker ke watchlist"
                }
            }
            .clickable(onClick = onClick)
            .testTag("watchlist_toggle_$ticker"),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.size(34.dp),
            color = containerColor,
            shape = CircleShape,
            border = BorderStroke(1.dp, borderColor)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (isWatchlisted) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                    contentDescription = null,
                    tint = if (isWatchlisted) ElectricCyan else TextMuted,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}
