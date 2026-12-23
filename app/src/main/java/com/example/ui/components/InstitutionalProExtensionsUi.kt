package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.BeiPricing
import com.example.domain.IntermarketAssetSnapshot
import com.example.domain.IntermarketMacroEngine
import com.example.domain.IntermarketMacroSummary
import com.example.domain.PortfolioStressTestReport
import com.example.domain.StressScenarioResult
import com.example.domain.WalkForwardBacktestResult
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.SurfaceHighest
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import java.util.Locale
import kotlin.math.abs

/**
 * 1. Makro Intermarket Global Card (USD/IDR, US10Y, Emas, Brent, S&P500 -> dampak sektoral BEI).
 */
@Composable
fun IntermarketMacroCard(
    summary: IntermarketMacroSummary?,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (regimeFg, regimeBg) = when (summary?.regimeLabel) {
        IntermarketMacroEngine.REGIME_TAILWIND -> EmeraldBullish to EmeraldSurface
        IntermarketMacroEngine.REGIME_HEADWIND -> CoralBearish to CoralSurface
        else -> WarmAmber to AmberSurface
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("intermarket_macro_card"),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(
            width = 1.dp,
            color = if (summary != null) regimeFg.copy(alpha = 0.35f) else HairlineBorder
        ),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Public,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Makro Intermarket",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    summary?.let { s ->
                        SegmentedStatusPill(
                            text = "${s.regimeLabel} ${s.macroScore}",
                            color = regimeFg,
                            backgroundColor = regimeBg
                        )
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Segarkan Makro Intermarket",
                            tint = ElectricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            if (isLoading) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = ElectricCyan
                )
            }

            if (summary == null || summary.assets.isEmpty()) {
                Text(
                    text = if (isLoading) {
                        "Memuat USD/IDR, US 10Y, Emas, Brent & S&P 500..."
                    } else {
                        "Tekan segarkan untuk memuat indikator makro lintas-pasar."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            } else {
                // 2-column Bento grid for the 5 macro assets
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    summary.assets.chunked(2).forEach { pair ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pair.forEach { asset ->
                                val tileAccent = intermarketAssetColor(asset)
                                BentoMetricTile(
                                    label = asset.label,
                                    value = formatIntermarketPrice(asset),
                                    badge = String.format(Locale.US, "%+.1f%%", asset.change20dPct),
                                    accentColor = tileAccent,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (pair.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }

                // Compact 1-line summary
                Surface(
                    color = ElevatedNavy.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = summary.summaryLine,
                        style = MaterialTheme.typography.labelMedium,
                        color = TextSecondary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }

                // Collapsible Sector Impacts
                if (summary.sectorImpacts.isNotEmpty()) {
                    CollapsibleProSection(
                        title = "Dampak Sektor BEI",
                        badge = "${summary.sectorImpacts.size} Sektor",
                        badgeColor = regimeFg,
                        initiallyExpanded = false
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            summary.sectorImpacts.forEach { impact ->
                                val (bFg, bBg) = when (impact.bias) {
                                    IntermarketMacroEngine.BIAS_POSITIVE -> EmeraldBullish to EmeraldSurface
                                    IntermarketMacroEngine.BIAS_NEGATIVE -> CoralBearish to CoralSurface
                                    else -> WarmAmber to AmberSurface
                                }
                                Surface(
                                    color = SubtleSurface,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = impact.sector.labelId,
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.Bold,
                                                color = TextPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Spacer(Modifier.width(8.dp))
                                            SegmentedStatusPill(
                                                text = impact.bias,
                                                color = bFg,
                                                backgroundColor = bBg
                                            )
                                        }
                                        Text(
                                            text = impact.note,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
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

/**
 * 2. Portfolio Stress Test Card (5 skenario guncangan BEI + skor ketahanan & mitigasi).
 */
@Composable
fun PortfolioStressTestCard(
    report: PortfolioStressTestReport?,
    modifier: Modifier = Modifier,
    hideBalance: Boolean = false
) {
    val score = report?.resilienceScore ?: 0
    val hasScenarios = report != null && report.scenarios.isNotEmpty()
    val (gradeFg, gradeBg) = when {
        !hasScenarios -> ElectricCyan to CyanMuted
        score >= 75 -> EmeraldBullish to EmeraldSurface
        score >= 50 -> WarmAmber to AmberSurface
        else -> CoralBearish to CoralSurface
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_stress_test_card"),
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(
            width = 1.dp,
            color = if (hasScenarios) gradeFg.copy(alpha = 0.35f) else HairlineBorder.copy(alpha = 0.65f)
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = gradeFg,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Stress Test Portofolio BEI",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (report != null && report.scenarios.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    SegmentedStatusPill(
                        text = "Grade ${report.resilienceGrade} • ${report.resilienceScore}",
                        color = gradeFg,
                        backgroundColor = gradeBg
                    )
                }
            }

            if (report == null || report.scenarios.isEmpty()) {
                Text(
                    text = report?.mitigationHint
                        ?: "Tambahkan posisi aktif (MATCHED) untuk menjalankan simulasi 5 skenario guncangan BEI.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            } else {
                // 2-column Bento overview
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BentoMetricTile(
                        label = "Skor Ketahanan",
                        value = "${report.resilienceScore}/100",
                        badge = report.resilienceGrade,
                        accentColor = gradeFg,
                        modifier = Modifier.weight(1f)
                    )
                    val worstDd = report.scenarios.maxOfOrNull { it.estimatedDrawdownPct } ?: 0.0
                    BentoMetricTile(
                        label = "Worst Drawdown",
                        value = String.format(Locale.US, "-%.1f%%", worstDd),
                        badge = "5 UJI",
                        accentColor = if (worstDd >= 10.0) CoralBearish else WarmAmber,
                        modifier = Modifier.weight(1f)
                    )
                }

                // 5 visual scenario impact bars
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    report.scenarios.forEach { scenario ->
                        StressScenarioRow(
                            scenario = scenario,
                            totalPortfolioValueIdr = report.portfolioValueIdr,
                            hideBalance = hideBalance
                        )
                    }
                }

                // Collapsible Mitigation & Scenario Details
                CollapsibleProSection(
                    title = "Mitigasi & Detail Skenario",
                    badge = "Aksi",
                    badgeColor = ElectricCyan,
                    initiallyExpanded = false
                ) {
                    Surface(
                        color = ElevatedNavy.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, gradeFg.copy(alpha = 0.25f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = report.mitigationHint,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = TextPrimary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        report.scenarios.forEach { sc ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${sc.title} (Paling Rentan: ${sc.mostVulnerableTicker})",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                                Text(
                                    text = sc.shockDescription,
                                    style = MaterialTheme.typography.bodySmall,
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

@Composable
private fun StressScenarioRow(
    scenario: StressScenarioResult,
    totalPortfolioValueIdr: Double = 0.0,
    hideBalance: Boolean = false
) {
    val (sevFg, sevBg) = when (scenario.severity.uppercase(Locale.US)) {
        "KRITIS" -> CoralBearish to CoralSurface
        "TINGGI" -> CoralBearish to CoralSurface
        "SEDANG" -> WarmAmber to AmberSurface
        else -> EmeraldBullish to EmeraldSurface
    }
    val pnlPositive = scenario.estimatedPnlIdr >= 0.0
    val barFraction = (scenario.estimatedDrawdownPct / 20.0).toFloat().coerceIn(0.03f, 1f)
    val rawPnlPct = if (totalPortfolioValueIdr > 0.0) {
        (scenario.estimatedPnlIdr / totalPortfolioValueIdr) * 100.0
    } else {
        -scenario.estimatedDrawdownPct
    }
    val normalizedPct = if (abs(rawPnlPct) < 0.05) 0.0 else rawPnlPct
    val pctText = when {
        normalizedPct > 0.0 -> String.format(Locale.US, "+%.1f%%", normalizedPct)
        normalizedPct < 0.0 -> String.format(Locale.US, "%.1f%%", normalizedPct)
        else -> "0.0%"
    }
    val idrText = if (hideBalance) "Rp ••••••" else BeiPricing.formatIdr(scenario.estimatedPnlIdr)

    Surface(
        color = SubtleSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = scenario.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                SegmentedStatusPill(
                    text = scenario.severity,
                    color = sevFg,
                    backgroundColor = sevBg
                )
            }

            // Compact visual drawdown gauge bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(SurfaceHighest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(barFraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (pnlPositive) EmeraldBullish else sevFg)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Rentan: ${scenario.mostVulnerableTicker}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Text(
                    text = "$idrText ($pctText)",
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.Bold,
                    color = if (pnlPositive) EmeraldBullish else sevFg
                )
            }
        }
    }
}

/**
 * 3. Walk-Forward Out-of-Sample Multi-Stock Portfolio Backtest Section.
 */
@Composable
fun WalkForwardPortfolioBacktestSection(
    result: WalkForwardBacktestResult?,
    isRunning: Boolean,
    capitalIdr: Double,
    onRunWalkForward: () -> Unit,
    modifier: Modifier = Modifier,
    errorMessage: String? = null
) {
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(ObsidianBg)
            .testTag("walk_forward_backtest_section"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Control & Run Card
        item(key = "wf_header") {
            Card(
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(18.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Timeline,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Walk-Forward Portofolio OOS",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        SegmentedStatusPill(
                            text = "ZERO LOOKAHEAD",
                            color = ElectricCyan,
                            backgroundColor = CyanMuted
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Top 8 Likuid BEI • 1Y • Rebalance 20H",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        Text(
                            text = "Modal ${BeiPricing.formatIdr(capitalIdr)}",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.SemiBold,
                            color = TextSecondary
                        )
                    }

                    if (isRunning) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = ElectricCyan
                        )
                    }

                    Button(
                        onClick = onRunWalkForward,
                        enabled = !isRunning,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = ElectricCyan,
                            contentColor = ObsidianBg
                        ),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isRunning) "Menjalankan Simulasi..." else "Jalankan Walk-Forward 1Y",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            item(key = "wf_error") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = CoralSurface.copy(alpha = 0.55f)),
                    border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.testTag("walk_forward_error_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Simulasi Walk-Forward Gagal",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = CoralBearish
                        )
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                }
            }
        }

        if (result == null) {
            item(key = "wf_empty") {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateSurface),
                    border = BorderStroke(1.dp, HairlineBorder),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(
                        text = "Simulasi kausal 12-faktor + rezim IHSG (SMA50/200) + bobot inverse-volatility dengan biaya BEI & slippage pada 8 saham likuid BEI.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            // 2-column Bento KPI Grid
            item(key = "wf_kpis") {
                val retColor = if (result.totalReturnPct >= 0.0) EmeraldBullish else CoralBearish
                val alphaColor = if (result.alphaPct >= 0.0) EmeraldBullish else CoralBearish
                val sharpeColor = if (result.sharpeRatio >= 1.0) EmeraldBullish else if (result.sharpeRatio >= 0.0) ElectricCyan else CoralBearish

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BentoMetricTile(
                            label = "Return Portofolio",
                            value = String.format(Locale.US, "%+.2f%%", result.totalReturnPct),
                            badge = String.format(Locale.US, "CAGR %+.1f%%", result.cagrPct),
                            accentColor = retColor,
                            modifier = Modifier.weight(1f)
                        )
                        BentoMetricTile(
                            label = "Alpha vs IHSG",
                            value = String.format(Locale.US, "%+.2f%%", result.alphaPct),
                            badge = String.format(Locale.US, "IHSG %+.1f%%", result.ihsgTotalReturnPct),
                            accentColor = alphaColor,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BentoMetricTile(
                            label = "Sharpe Ratio",
                            value = String.format(Locale.US, "%.2f", result.sharpeRatio),
                            badge = String.format(Locale.US, "Sortino %.2f", result.sortinoRatio),
                            accentColor = sharpeColor,
                            modifier = Modifier.weight(1f)
                        )
                        BentoMetricTile(
                            label = "Max Drawdown",
                            value = String.format(Locale.US, "-%.1f%%", result.maxDrawdownPct),
                            badge = String.format(Locale.US, "Win %.0f%%", result.winRateRebalancesPct),
                            accentColor = CoralBearish,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        val holdoutRet = result.holdoutReturnPct
                        val holdoutColor = when {
                            holdoutRet == null -> TextMuted
                            holdoutRet >= 0.0 -> EmeraldBullish
                            else -> CoralBearish
                        }
                        val holdoutBadge = if (result.holdoutSharpeRatio != null) {
                            String.format(Locale.US, "t=%.1f • S=%.1f", result.tStat, result.holdoutSharpeRatio)
                        } else {
                            String.format(Locale.US, "t-stat %.2f", result.tStat)
                        }
                        BentoMetricTile(
                            label = "Hold-Out 30%",
                            value = holdoutRet?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "N/A",
                            badge = holdoutBadge,
                            accentColor = holdoutColor,
                            modifier = Modifier.weight(1f)
                        )

                        val stressRet = result.doubleCostReturnPct
                        val stressColor = when {
                            stressRet == null -> TextMuted
                            result.doubleCostSurvivesEdge -> EmeraldBullish
                            else -> WarmAmber
                        }
                        val stressBadge = when {
                            stressRet == null -> "TANPA BIAYA"
                            result.doubleCostSurvivesEdge -> "TAHAN"
                            else -> "TERGERUS"
                        }
                        BentoMetricTile(
                            label = "Biaya 2x BEI",
                            value = stressRet?.let { String.format(Locale.US, "%+.2f%%", it) } ?: "N/A",
                            badge = stressBadge,
                            accentColor = stressColor,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    BentoMetricTile(
                        label = "Ekuitas Akhir",
                        value = BeiPricing.formatIdr(result.finalCapitalIdr),
                        badge = "${result.totalRebalances}x Rebalance",
                        accentColor = VioletPoc,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Dual-line Equity Benchmark Chart vs IHSG
            item(key = "wf_chart") {
                EquityBenchmarkChart(
                    portfolioCurve = result.equityCurvePortfolio,
                    ihsgCurve = result.equityCurveIhsg
                )
            }

            // Collapsible Rebalance Period Log
            item(key = "wf_logs") {
                CollapsibleProSection(
                    title = "Log Rebalancing OOS",
                    badge = "${result.periodLogs.size} Periode",
                    badgeColor = ElectricCyan,
                    initiallyExpanded = false
                ) {
                    Surface(
                        color = ElevatedNavy.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = result.summaryNote,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(10.dp)
                        )
                    }

                    if (result.periodLogs.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            result.periodLogs.forEach { log ->
                                val isRiskOn = log.regime.equals("RISK-ON", ignoreCase = true)
                                val regFg = if (isRiskOn) EmeraldBullish else WarmAmber
                                val regBg = if (isRiskOn) EmeraldSurface else AmberSurface
                                val pRetColor = if (log.periodReturnPct >= 0.0) EmeraldBullish else CoralBearish

                                Surface(
                                    color = SubtleSurface,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = log.rebalanceDate,
                                                    style = MonoLabelSmallStyle,
                                                    fontWeight = FontWeight.Bold,
                                                    color = TextPrimary
                                                )
                                                SegmentedStatusPill(
                                                    text = log.regime,
                                                    color = regFg,
                                                    backgroundColor = regBg
                                                )
                                            }
                                            Text(
                                                text = if (log.selectedTickers.isEmpty()) "100% Kas" else log.selectedTickers.joinToString(" • "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = String.format(Locale.US, "%+.2f%%", log.periodReturnPct),
                                                style = MonoLabelSmallStyle,
                                                fontWeight = FontWeight.Bold,
                                                color = pRetColor
                                            )
                                            Text(
                                                text = String.format(Locale.US, "IHSG %+.1f%%", log.ihsgPeriodReturnPct),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextMuted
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

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun intermarketAssetColor(asset: IntermarketAssetSnapshot): Color {
    // For USD/IDR and US10Y, rising is headwind for IHSG; for Gold, Brent, S&P500, rising is tailwind.
    val isInverseForIhsg = asset.symbol == IntermarketMacroEngine.SYMBOL_USD_IDR ||
        asset.symbol == IntermarketMacroEngine.SYMBOL_US10Y
    return when {
        abs(asset.change20dPct) < 0.35 -> WarmAmber
        asset.change20dPct > 0.0 -> if (isInverseForIhsg) CoralBearish else EmeraldBullish
        else -> if (isInverseForIhsg) EmeraldBullish else CoralBearish
    }
}

private fun formatIntermarketPrice(asset: IntermarketAssetSnapshot): String = when (asset.symbol) {
    IntermarketMacroEngine.SYMBOL_USD_IDR -> String.format(Locale.US, "%,.0f", asset.lastPrice)
    IntermarketMacroEngine.SYMBOL_US10Y -> String.format(Locale.US, "%.2f%%", asset.lastPrice)
    IntermarketMacroEngine.SYMBOL_SP500 -> String.format(Locale.US, "%,.0f", asset.lastPrice)
    else -> String.format(Locale.US, "$%,.1f", asset.lastPrice)
}
