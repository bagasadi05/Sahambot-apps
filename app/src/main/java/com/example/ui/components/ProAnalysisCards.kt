package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.BacktestSummaryDto
import com.example.data.remote.BandarmologiProxyDto
import com.example.data.remote.FundamentalDto
import com.example.data.remote.LevelsDto
import com.example.data.remote.MultiTimeframeDto
import com.example.data.remote.PillarScoresDto
import com.example.data.remote.ProOscillatorsDto
import com.example.domain.BeiPricing
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import java.util.Locale

private data class ProMetricItem(
    val label: String,
    val value: String,
    val color: Color
)

@Composable
private fun AdaptiveProMetricGrid(
    items: List<ProMetricItem>,
    defaultColumns: Int = 3,
    modifier: Modifier = Modifier
) {
    val isLargeFont = LocalDensity.current.fontScale >= 1.35f
    val isCompactWidth = LocalConfiguration.current.screenWidthDp < 400
    val columns = when {
        isLargeFont -> minOf(2, defaultColumns)
        isCompactWidth && defaultColumns >= 4 -> 2
        else -> defaultColumns
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items.chunked(columns).forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { item ->
                    ProMetricCell(
                        label = item.label,
                        value = item.value,
                        color = item.color,
                        modifier = Modifier.weight(1f)
                    )
                }
                repeat(columns - rowItems.size) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun ProMetricCell(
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
private fun StatusPill(label: String, fg: Color, bg: Color) {
    Surface(
        color = bg,
        shape = CircleShape
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FivePillarScoreCard(
    pillars: PillarScoresDto?,
    oscillators: ProOscillatorsDto?,
    levels: LevelsDto?,
    distFrom52wHighPct: Double?,
    newsPinScore: Int? = null
) {
    if (pillars == null) return

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("five_pillar_score_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Skor 6 Pilar Kuantitatif",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Dominan: ${pillars.dominantSignal ?: "-"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                StatusPill(
                    label = "Profil ${pillars.profileName}",
                    fg = ElectricCyan,
                    bg = CyanMuted
                )
            }

            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(14.dp),
                border = null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PillarProgressRow("Tren & MTF (1W+1D)", pillars.trendMtf)
                    PillarProgressRow("Momentum & Pola", pillars.momentum)
                    PillarProgressRow("Bandarmologi Proxy", pillars.bandarmologi)
                    PillarProgressRow("Fundamental & Forensik", pillars.fundamental, isAvailable = pillars.hasFundamentalData)
                    PillarProgressRow("Risk / Reward & Likuiditas", pillars.riskReward)
                    PillarProgressRow("Sentimen Berita & Katalis", newsPinScore ?: 50)
                }
            }

            // Signal context chips (Net R:R, Candle Pattern, BB Squeeze, 52W High Distance)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (levels != null) {
                    val rr = (levels.netRiskRewardRatio ?: 0.0).coerceAtLeast(0.0)
                    val (rrFg, rrBg) = when {
                        rr >= 1.5 -> EmeraldBullish to EmeraldSurface.copy(alpha = 0.75f)
                        rr >= 1.2 -> WarmAmber to AmberSurface.copy(alpha = 0.75f)
                        else -> CoralBearish to CoralSurface.copy(alpha = 0.80f)
                    }
                    StatusPill(
                        label = String.format(Locale.US, "Net R:R %.2fx", rr),
                        fg = rrFg,
                        bg = rrBg
                    )
                }
                oscillators?.candlePattern?.let { pattern ->
                    val isBull = oscillators.candlePatternBias == "BULLISH"
                    StatusPill(
                        label = pattern,
                        fg = if (isBull) EmeraldBullish else CoralBearish,
                        bg = if (isBull) EmeraldSurface.copy(alpha = 0.75f) else CoralSurface.copy(alpha = 0.75f)
                    )
                }
                if (oscillators?.isBollingerSqueeze == true) {
                    StatusPill("BB Squeeze", VioletPoc, ElevatedNavy)
                }
                distFrom52wHighPct?.let { dist ->
                    StatusPill(
                        label = "vs 52W High ${BeiPricing.formatPercent(dist)}",
                        fg = TextSecondary,
                        bg = ElevatedNavy
                    )
                }
            }
        }
    }
}

@Composable
private fun PillarProgressRow(label: String, score: Int, isAvailable: Boolean = true) {
    val clamped = if (isAvailable) score.coerceIn(0, 100) else 0
    val barColor = when {
        !isAvailable -> TextMuted
        clamped >= 70 -> EmeraldBullish
        clamped >= 45 -> ElectricCyan
        clamped >= 30 -> WarmAmber
        else -> CoralBearish
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (isAvailable) "$clamped/100" else "N/A",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.Bold,
                color = barColor
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(ElevatedNavy)
        ) {
            if (isAvailable && clamped > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped / 100f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(barColor)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiTimeframeAndOscillatorsCard(
    mtf: MultiTimeframeDto?,
    osc: ProOscillatorsDto?
) {
    if (mtf == null && osc == null) return

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null,
        modifier = Modifier.testTag("pro_mtf_card")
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
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Multi-Timeframe (1W + 1D) & Indikator Pro",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                mtf?.alignment?.let { align ->
                    val (fg, bg) = when (align) {
                        "BULLISH_ALIGNED" -> EmeraldBullish to EmeraldSurface.copy(alpha = 0.75f)
                        "PULLBACK_UPTREND" -> ElectricCyan to CyanMuted
                        "COUNTER_TREND" -> WarmAmber to AmberSurface.copy(alpha = 0.75f)
                        "BEARISH_ALIGNED" -> CoralBearish to CoralSurface.copy(alpha = 0.75f)
                        else -> TextSecondary to ElevatedNavy
                    }
                    StatusPill(align.replace('_', ' '), fg, bg)
                }
            }

            mtf?.alignmentLabel?.let { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                    textAlign = TextAlign.Start,
                    color = TextSecondary,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (mtf != null) {
                val wColor = when (mtf.weeklyTrend) {
                    "BULLISH" -> EmeraldBullish
                    "BEARISH" -> CoralBearish
                    else -> WarmAmber
                }
                val dColor = when (mtf.dailyTrend) {
                    "BULLISH" -> EmeraldBullish
                    "BEARISH" -> CoralBearish
                    else -> WarmAmber
                }
                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = null
                ) {
                    AdaptiveProMetricGrid(
                        items = listOf(
                            ProMetricItem("Tren 1W", mtf.weeklyTrend ?: "n/a", wColor),
                            ProMetricItem("Tren 1D", mtf.dailyTrend ?: "n/a", dColor),
                            ProMetricItem("RSI 1W", BeiPricing.formatDecimal(mtf.weeklyRsi14), TextPrimary),
                            ProMetricItem(
                                "MACD 1W",
                                BeiPricing.formatDecimal(mtf.weeklyMacdHist),
                                if ((mtf.weeklyMacdHist ?: 0.0) >= 0.0) EmeraldBullish else CoralBearish
                            )
                        ),
                        defaultColumns = 4,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            if (mtf?.divergence != null && mtf.divergence != "NONE" && !mtf.divergenceNote.isNullOrBlank()) {
                val isBullDiv = mtf.divergence == "BULLISH_DIVERGENCE"
                val divBg = if (isBullDiv) EmeraldSurface.copy(alpha = 0.72f) else CoralSurface.copy(alpha = 0.72f)
                Surface(
                    color = divBg,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = mtf.divergenceNote,
                        style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                        textAlign = TextAlign.Start,
                        color = TextPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp)
                    )
                }
            }

            if (osc != null) {
                val adxColor = if ((osc.adx14 ?: 0.0) >= 25.0) ElectricCyan else TextSecondary
                val stochColor = when (osc.stochZone) {
                    "OVERSOLD" -> EmeraldBullish
                    "OVERBOUGHT" -> CoralBearish
                    else -> TextPrimary
                }
                Surface(
                    color = SubtleSurface,
                    shape = RoundedCornerShape(12.dp),
                    border = null
                ) {
                    AdaptiveProMetricGrid(
                        items = listOf(
                            ProMetricItem("ADX14", BeiPricing.formatDecimal(osc.adx14), adxColor),
                            ProMetricItem("+DI / -DI", "${osc.plusDi14?.toInt() ?: "-"} / ${osc.minusDi14?.toInt() ?: "-"}", TextPrimary),
                            ProMetricItem("Kekuatan", osc.trendStrength ?: "n/a", adxColor),
                            ProMetricItem("Stoch %K/%D", "${osc.stochK?.toInt() ?: "-"} / ${osc.stochD?.toInt() ?: "-"}", stochColor),
                            ProMetricItem("Zona Stoch", osc.stochZone ?: "NETRAL", stochColor),
                            ProMetricItem("BB %B / Lebar", "${osc.bbPositionPct?.toInt() ?: "-"}% / ${BeiPricing.formatDecimal(osc.bbWidthPct, "%")}", VioletPoc)
                        ),
                        defaultColumns = 3,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BandarmologiProxyCard(
    bandarmologi: BandarmologiProxyDto?,
    currentPrice: Double? = null,
    poc60d: Double? = null,
    changePercent: Double? = null,
    bandarmologiScore: Int? = null
) {
    if (bandarmologi == null) return

    val phaseUpper = bandarmologi.phase?.uppercase(Locale.US) ?: "NETRAL"
    val (fg, bg) = when (phaseUpper) {
        "AKUMULASI" -> EmeraldBullish to EmeraldSurface.copy(alpha = 0.75f)
        "DISTRIBUSI" -> CoralBearish to CoralSurface.copy(alpha = 0.75f)
        else -> WarmAmber to AmberSurface.copy(alpha = 0.75f)
    }

    val phaseDelta = when (phaseUpper) {
        "AKUMULASI" -> 24
        "DISTRIBUSI" -> -24
        else -> 0
    }
    val volRatio = bandarmologi.volumeSpikeRatio ?: 0.0
    val volSpikeDelta = if (volRatio >= 1.2 && (changePercent == null || changePercent > 0.0)) 12 else 0
    val pocDelta: Int? = if (poc60d != null && currentPrice != null) {
        if (currentPrice >= poc60d) 10 else -8
    } else {
        null
    }
    val computedTotal = (50 + phaseDelta + volSpikeDelta + (pocDelta ?: 0)).coerceIn(0, 100)
    val displayTotal = bandarmologiScore ?: computedTotal

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null,
        modifier = Modifier.testTag("pro_bandarmologi_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Bandarmologi Proxy (Harga & Volume)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Proxy CMF, VWAP, Volume & OBV (terpisah dari Broker Summary Stockbit)",
                        style = MaterialTheme.typography.labelSmall.copy(lineHeight = 16.sp),
                        color = TextMuted
                    )
                }
                StatusPill(bandarmologi.phase ?: "NETRAL", fg, bg)
            }

            // Deterministic point-contribution breakdown pill row
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(12.dp),
                border = null,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bandarmologi_point_breakdown")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Rincian Skor Pilar Bandarmologi ($displayTotal/100)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = TextSecondary
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatusPill("Basis 50", TextPrimary, ElevatedNavy)
                        val phaseSign = if (phaseDelta > 0) "+$phaseDelta" else "$phaseDelta"
                        val (pFg, pBg) = when {
                            phaseDelta > 0 -> EmeraldBullish to EmeraldSurface.copy(alpha = 0.75f)
                            phaseDelta < 0 -> CoralBearish to CoralSurface.copy(alpha = 0.75f)
                            else -> TextSecondary to ElevatedNavy
                        }
                        StatusPill("Fase $phaseSign", pFg, pBg)
                        val volLabel = if (volSpikeDelta > 0) "Vol +$volSpikeDelta" else "Vol 0"
                        val (vFg, vBg) = if (volSpikeDelta > 0) {
                            ElectricCyan to CyanMuted
                        } else {
                            TextSecondary to ElevatedNavy
                        }
                        StatusPill(volLabel, vFg, vBg)
                        if (pocDelta != null) {
                            val pocSign = if (pocDelta > 0) "+$pocDelta" else "$pocDelta"
                            val (pocFg, pocBg) = if (pocDelta > 0) {
                                VioletPoc to VioletPoc.copy(alpha = 0.16f)
                            } else {
                                CoralBearish to CoralSurface.copy(alpha = 0.75f)
                            }
                            StatusPill("POC $pocSign", pocFg, pocBg)
                        }
                        val (totFg, totBg) = when {
                            displayTotal >= 70 -> EmeraldBullish to EmeraldSurface.copy(alpha = 0.80f)
                            displayTotal >= 45 -> ElectricCyan to CyanMuted
                            else -> CoralBearish to CoralSurface.copy(alpha = 0.80f)
                        }
                        StatusPill("= $displayTotal", totFg, totBg)
                    }
                }
            }

            bandarmologi.summaryNote?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                    textAlign = TextAlign.Start,
                    color = TextSecondary,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            val vwapDiffColor = if ((bandarmologi.priceVsVwapPct ?: 0.0) >= 0.0) EmeraldBullish else CoralBearish
            val cmfColor = when {
                (bandarmologi.cmf20 ?: 0.0) >= 0.05 -> EmeraldBullish
                (bandarmologi.cmf20 ?: 0.0) <= -0.05 -> CoralBearish
                else -> TextSecondary
            }
            val spikeColor = if ((bandarmologi.volumeSpikeRatio ?: 0.0) >= 1.5) ElectricCyan else TextPrimary
            val obvColor = when (bandarmologi.obvTrend) {
                "NAIK" -> EmeraldBullish
                "TURUN" -> CoralBearish
                else -> TextSecondary
            }
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(12.dp),
                border = null
            ) {
                AdaptiveProMetricGrid(
                    items = listOf(
                        ProMetricItem("VWAP 20H", BeiPricing.formatPriceIdr(bandarmologi.vwap20), ElectricCyan),
                        ProMetricItem("VWAP 60H", BeiPricing.formatPriceIdr(bandarmologi.vwap60), VioletPoc),
                        ProMetricItem("vs VWAP20", BeiPricing.formatPercent(bandarmologi.priceVsVwapPct), vwapDiffColor),
                        ProMetricItem("CMF 20H", BeiPricing.formatDecimal(bandarmologi.cmf20), cmfColor),
                        ProMetricItem("Vol Spike", BeiPricing.formatDecimal(bandarmologi.volumeSpikeRatio, "x"), spikeColor),
                        ProMetricItem("Up/Dn Vol", BeiPricing.formatDecimal(bandarmologi.upDownVolRatio, "x"), TextPrimary),
                        ProMetricItem("OBV Trend", bandarmologi.obvTrend ?: "DATAR", obvColor)
                    ),
                    defaultColumns = 3,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BacktestSummaryCard(backtest: BacktestSummaryDto?) {
    if (backtest == null) return

    val winRate = backtest.winRatePct
    val badgeFg = when {
        winRate == null -> TextSecondary
        winRate >= 55.0 -> EmeraldBullish
        winRate >= 40.0 -> WarmAmber
        else -> CoralBearish
    }
    val badgeBg = when {
        winRate == null -> ElevatedNavy
        winRate >= 55.0 -> EmeraldSurface.copy(alpha = 0.75f)
        winRate >= 40.0 -> AmberSurface.copy(alpha = 0.75f)
        else -> CoralSurface.copy(alpha = 0.75f)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null,
        modifier = Modifier.testTag("pro_backtest_card")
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
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Backtest Historis Strategi (Net Fee BEI)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                StatusPill(
                    label = if (winRate != null) "Win Rate ${String.format(Locale.US, "%.1f%%", winRate)}" else "Belum Ada Setup",
                    fg = badgeFg,
                    bg = badgeBg
                )
            }

            val avgColor = if ((backtest.avgReturnNetPct ?: 0.0) >= 0.0) EmeraldBullish else CoralBearish
            val cumColor = if ((backtest.cumulativeReturnPct ?: 0.0) >= 0.0) EmeraldBullish else CoralBearish
            val btItems = buildList {
                add(ProMetricItem("Total Sinyal", "${backtest.totalTrades} (${backtest.wins}W/${backtest.losses}L)", TextPrimary))
                add(ProMetricItem("Win Rate", BeiPricing.formatPercent(backtest.winRatePct, signed = false), badgeFg))
                add(ProMetricItem("Profit Factor", BeiPricing.formatDecimal(backtest.profitFactor), ElectricCyan))
                add(ProMetricItem("Avg Net/Trade", BeiPricing.formatPercent(backtest.avgReturnNetPct), avgColor))
                add(ProMetricItem("Cum. Return", BeiPricing.formatPercent(backtest.cumulativeReturnPct), cumColor))
                add(ProMetricItem("Max Drawdown", BeiPricing.formatPercent(backtest.maxDrawdownPct, signed = false), CoralBearish))
                backtest.expectancyPct?.let { exp ->
                    val expColor = if (exp >= 0.0) EmeraldBullish else CoralBearish
                    add(ProMetricItem("Expectancy/Trade", BeiPricing.formatPercent(exp), expColor))
                    add(ProMetricItem("Sampel Hari", "${backtest.sampleDays}H", TextSecondary))
                }
            }
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(12.dp),
                border = null
            ) {
                AdaptiveProMetricGrid(
                    items = btItems,
                    defaultColumns = 3,
                    modifier = Modifier.padding(12.dp)
                )
            }

            backtest.strategyNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                    textAlign = TextAlign.Start,
                    color = TextMuted,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

fun formatCompactMarketCap(marketCap: Double?): String {
    if (marketCap == null || !marketCap.isFinite() || marketCap <= 0.0) return "n/a"
    return when {
        marketCap >= 1_000_000_000_000.0 -> String.format(Locale.US, "Rp%.1fT", marketCap / 1_000_000_000_000.0)
        marketCap >= 1_000_000_000.0 -> String.format(Locale.US, "Rp%.1fM", marketCap / 1_000_000_000.0)
        else -> BeiPricing.formatIdr(marketCap)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProFundamentalCard(fundamental: FundamentalDto?) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = null,
        modifier = Modifier.testTag("pro_fundamental_card")
    ) {
        if (fundamental == null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Fundamental & Valuasi Pro",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Data fundamental otomatis belum tersedia untuk sesi ini. Analisis teknikal, Multi-Timeframe 1W+1D, Bandarmologi Proxy, dan Backtest tetap aktif penuh.",
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                    textAlign = TextAlign.Start,
                    color = TextSecondary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            return@Card
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Fundamental & Valuasi Pro",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                StatusPill(
                    label = "Skor ${fundamental.scorePct ?: "n/a"}/100 • Penalti ${fundamental.forensicPenalty ?: 0}",
                    fg = ElectricCyan,
                    bg = CyanMuted
                )
            }

            val roeColor = if ((fundamental.roePct ?: 0.0) >= 12.0) EmeraldBullish else TextPrimary
            val derColor = when {
                fundamental.derRatio == null -> TextSecondary
                fundamental.derRatio <= 1.0 -> EmeraldBullish
                fundamental.derRatio > 2.2 -> CoralBearish
                else -> WarmAmber
            }
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(12.dp),
                border = null
            ) {
                AdaptiveProMetricGrid(
                    items = listOf(
                        ProMetricItem("PER (TTM)", BeiPricing.formatDecimal(fundamental.per, "x"), TextPrimary),
                        ProMetricItem("Fwd PER", BeiPricing.formatDecimal(fundamental.forwardPer, "x"), TextSecondary),
                        ProMetricItem("PBV", BeiPricing.formatDecimal(fundamental.pbv, "x"), TextPrimary),
                        ProMetricItem("ROE", BeiPricing.formatPercent(fundamental.roePct, signed = false), roeColor),
                        ProMetricItem("DER", BeiPricing.formatDecimal(fundamental.derRatio, "x"), derColor),
                        ProMetricItem("Div Yield", BeiPricing.formatPercent(fundamental.dividendYieldPct, signed = false), ElectricCyan),
                        ProMetricItem("NPM", BeiPricing.formatPercent(fundamental.npmPct, signed = false), TextPrimary),
                        ProMetricItem("FCF Yield", BeiPricing.formatPercent(fundamental.fcfYieldPct, signed = false), TextSecondary),
                        ProMetricItem("Kapitalisasi", formatCompactMarketCap(fundamental.marketCapIdr), TextPrimary),
                        ProMetricItem("Mata Uang", fundamental.currency ?: "IDR", TextSecondary)
                    ),
                    defaultColumns = 4,
                    modifier = Modifier.padding(12.dp)
                )
            }

            if (fundamental.highlights.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Catatan Fundamental & Risiko", style = MaterialTheme.typography.labelLarge, color = ElectricCyan)
                    fundamental.highlights.forEach { note ->
                        Text(
                            text = "• $note",
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                            textAlign = TextAlign.Start,
                            color = TextSecondary,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            fundamental.bankRatios?.let { bank ->
                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))
                Text("Rasio Perbankan", style = MaterialTheme.typography.labelLarge, color = ElectricCyan)
                AdaptiveProMetricGrid(
                    items = listOf(
                        ProMetricItem("NIM", BeiPricing.formatPercent(bank.nimPct, signed = false), TextPrimary),
                        ProMetricItem("NPF Gross", BeiPricing.formatPercent(bank.npfGrossPct, signed = false), TextPrimary),
                        ProMetricItem("CAR", BeiPricing.formatPercent(bank.carPct, signed = false), EmeraldBullish),
                        ProMetricItem("CASA", BeiPricing.formatPercent(bank.casaPct, signed = false), TextPrimary)
                    ),
                    defaultColumns = 4
                )
            }

            if (fundamental.quarterly.isNotEmpty()) {
                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))
                Text("Tren Kuartalan (4Q)", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                fundamental.quarterly.forEach { q ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = q.period ?: "-",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Rev ${BeiPricing.formatPercent(q.revenueGrowthPct)} • NI ${BeiPricing.formatPercent(q.netIncomeGrowthPct)} • NPM ${BeiPricing.formatPercent(q.npmPct, signed = false)}",
                            style = MonoLabelSmallStyle.copy(fontFeatureSettings = "tnum"),
                            color = TextPrimary,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (!fundamental.filingNote.isNullOrBlank()) {
                Text(
                    text = fundamental.filingNote,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 20.sp),
                    textAlign = TextAlign.Start,
                    color = TextMuted,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
