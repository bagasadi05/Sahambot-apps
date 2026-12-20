package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.ExperienceMode
import com.example.domain.BeiExecutionRealismReport
import com.example.domain.BeiPricing
import com.example.domain.DataConfidenceTier
import com.example.domain.EmpiricalAnalogResult
import com.example.domain.EmpiricalRealismReport
import com.example.domain.IntraSectorPeerReport
import com.example.domain.LiquidityGrade
import com.example.domain.PreMortemRiskItem
import com.example.domain.RiskSeverity
import com.example.domain.SectorPeerRow
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import java.util.Locale

/**
 * Visual-first Empirical Realism & Credibility section for Stock Detail -> Analisis tab.
 * Displays compact Data Confidence & Empirical Hit-Rate summary pills followed by
 * 4 clean collapsible accordions:
 * 1. Bukti Historis 5T Analog
 * 2. Peer Satu Sektor IDX-IC (clickable tickers)
 * 3. Realisme Eksekusi BEI ARA/ARB & ADTV
 * 4. Pre-Mortem Risiko Kegagalan
 */
@Composable
fun EmpiricalRealismSection(
    report: EmpiricalRealismReport?,
    experienceMode: ExperienceMode,
    onOpenTicker: (String) -> Unit = {}
) {
    if (report == null) return

    val isProMode = experienceMode == ExperienceMode.PRO

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. Compact Data Confidence & Empirical Hit-Rate Summary Strip
        RealismSummaryPillStrip(report = report)

        // 2. Accordion 1: Bukti Historis 5T Analog (collapsed by default, hit-rate pill visible above)
        EmpiricalAnalogAccordion(
            analog = report.analog,
            initiallyExpanded = false
        )

        // 3. Accordion 2: Peer Satu Sektor IDX-IC (with clickable tickers)
        IntraSectorPeersAccordion(
            peers = report.intraSectorPeers,
            onOpenTicker = onOpenTicker
        )

        // 4. Accordion 3: Realisme Eksekusi BEI ARA/ARB & ADTV
        BeiExecutionRealismAccordion(
            bei = report.beiExecution
        )

        // 5. Accordion 4: Pre-Mortem Risiko Kegagalan
        PreMortemRisksAccordion(
            title = "Pre-Mortem Risiko Kegagalan",
            risks = report.preMortemRisks
        )
    }
}

@Composable
private fun RealismSummaryPillStrip(report: EmpiricalRealismReport) {
    val audit = report.dataConfidence
    val analog = report.analog
    val bei = report.beiExecution

    val (confColor, confBg) = when (audit.tier) {
        DataConfidenceTier.TINGGI -> EmeraldBullish to EmeraldSurface
        DataConfidenceTier.SEDANG -> WarmAmber to AmberSurface
        DataConfidenceTier.RENDAH -> CoralBearish to CoralSurface
    }

    val (hitColor, hitBg) = when {
        analog.sampleCount == 0 -> TextMuted to SubtleSurface
        analog.hitRatePct >= 55.0 -> EmeraldBullish to EmeraldSurface
        analog.hitRatePct >= 45.0 -> WarmAmber to AmberSurface
        else -> CoralBearish to CoralSurface
    }

    val (credColor, credBg) = when {
        report.overallCredibilityScore >= 72 -> EmeraldBullish to EmeraldSurface
        report.overallCredibilityScore >= 52 -> WarmAmber to AmberSurface
        else -> CoralBearish to CoralSurface
    }

    val (liqColor, liqBg) = when {
        bei.isFcaBoard || bei.liquidityGrade == LiquidityGrade.TIPIS -> CoralBearish to CoralSurface
        bei.liquidityGrade == LiquidityGrade.SEDANG -> WarmAmber to AmberSurface
        else -> ElectricCyan to CyanMuted
    }

    val hitPillText = if (analog.sampleCount > 0) {
        "Hit-Rate ${fmt0(analog.hitRatePct)}% (${analog.sampleCount}x)"
    } else {
        "Analog 0x"
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = SlateSurface,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.85f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Realisme Empiris & Kredibilitas",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                SegmentedStatusPill(
                    text = "Kredibilitas ${report.overallCredibilityScore}/100",
                    color = credColor,
                    backgroundColor = credBg
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SegmentedStatusPill(
                    text = "Data ${audit.tierLabel} ${audit.completenessPct}%",
                    color = confColor,
                    backgroundColor = confBg
                )
                SegmentedStatusPill(
                    text = hitPillText,
                    color = hitColor,
                    backgroundColor = hitBg
                )
                SegmentedStatusPill(
                    text = if (bei.isFcaBoard) "FCA ±${fmt0(bei.arbLimitPct)}%" else bei.liquidityGradeLabel,
                    color = liqColor,
                    backgroundColor = liqBg
                )
            }

            Text(
                text = audit.honestyNote,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun EmpiricalAnalogAccordion(
    analog: EmpiricalAnalogResult,
    initiallyExpanded: Boolean
) {
    val badgeText = if (analog.sampleCount > 0) {
        "${fmt0(analog.hitRatePct)}% · ${analog.sampleCount}x"
    } else {
        "0 sampel"
    }
    val badgeColor = when {
        analog.sampleCount == 0 -> WarmAmber
        analog.hitRatePct >= 55.0 -> EmeraldBullish
        analog.hitRatePct >= 45.0 -> WarmAmber
        else -> CoralBearish
    }

    CollapsibleProSection(
        title = "Bukti Historis 5T Analog",
        badge = badgeText,
        badgeColor = badgeColor,
        initiallyExpanded = initiallyExpanded
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BentoMetricTile(
                label = "Hit Rate ${analog.forwardDays}H",
                value = if (analog.sampleCount > 0) "${fmt1(analog.hitRatePct)}%" else "N/A",
                badge = analog.confidenceLabel,
                accentColor = badgeColor,
                modifier = Modifier.weight(1f)
            )
            BentoMetricTile(
                label = "Median Return",
                value = if (analog.sampleCount > 0) fmtSigned(analog.medianReturnPct) else "N/A",
                badge = if (analog.sampleCount > 0) "Avg ${fmtSigned(analog.avgReturnPct)}" else null,
                accentColor = if (analog.medianReturnPct >= 0.0) EmeraldBullish else CoralBearish,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BentoMetricTile(
                label = "Drawdown Terburuk",
                value = if (analog.sampleCount > 0) fmtSigned(analog.worstDrawdownPct) else "N/A",
                accentColor = CoralBearish,
                modifier = Modifier.weight(1f)
            )
            BentoMetricTile(
                label = "Return Terbaik",
                value = if (analog.sampleCount > 0) fmtSigned(analog.bestReturnPct) else "N/A",
                accentColor = EmeraldBullish,
                modifier = Modifier.weight(1f)
            )
        }

        if (analog.currentRsi14 != null || analog.currentVolatilityPct != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                analog.currentRsi14?.let { rsi ->
                    SegmentedStatusPill(
                        text = "RSI14 ${fmt1(rsi)}",
                        color = ElectricCyan,
                        backgroundColor = CyanMuted
                    )
                }
                analog.currentVolatilityPct?.let { vol ->
                    SegmentedStatusPill(
                        text = "Vol 20H ${fmt1(vol)}%",
                        color = WarmAmber,
                        backgroundColor = AmberSurface
                    )
                }
                SegmentedStatusPill(
                    text = "${analog.sampleCount} Setup Non-Overlap",
                    color = TextSecondary,
                    backgroundColor = SubtleSurface
                )
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = SubtleSurface,
            border = BorderStroke(0.75.dp, HairlineBorder.copy(alpha = 0.6f))
        ) {
            Text(
                text = analog.evidenceSentence,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                modifier = Modifier.padding(12.dp)
            )
        }
    }
}

@Composable
private fun IntraSectorPeersAccordion(
    peers: IntraSectorPeerReport,
    onOpenTicker: (String) -> Unit
) {
    val hasRank = peers.rankInSector > 0 && peers.sectorTotal > 0
    val badgeText = if (hasRank) "#${peers.rankInSector}/${peers.sectorTotal}" else peers.sector.labelId
    val pctRank = if (hasRank) peers.rankInSector.toDouble() / peers.sectorTotal.toDouble() else 0.5
    val badgeColor = when {
        !hasRank -> ElectricCyan
        pctRank <= 0.30 -> EmeraldBullish
        pctRank <= 0.65 -> ElectricCyan
        else -> WarmAmber
    }

    CollapsibleProSection(
        title = "Peer Satu Sektor IDX-IC",
        badge = badgeText,
        badgeColor = badgeColor,
        initiallyExpanded = false
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BentoMetricTile(
                label = peers.sector.labelId,
                value = if (hasRank) "#${peers.rankInSector} / ${peers.sectorTotal}" else "Belum Masuk",
                accentColor = badgeColor,
                modifier = Modifier.weight(1f)
            )
            BentoMetricTile(
                label = "Skor vs Median",
                value = "${peers.targetPowerScore ?: "-"} / ${peers.sectorMedianPowerScore?.let { fmt0(it) } ?: "-"}",
                accentColor = ElectricCyan,
                modifier = Modifier.weight(1f)
            )
        }

        Text(
            text = peers.leadershipSummary,
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )

        if (peers.peers.isEmpty()) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                color = SubtleSurface
            ) {
                Text(
                    text = "Belum ada emiten pembanding sektor ${peers.sector.labelId} di hasil screener saat ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                peers.peers.forEach { peer ->
                    SectorPeerClickableRow(
                        peer = peer,
                        onClick = { onOpenTicker(peer.ticker) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SectorPeerClickableRow(
    peer: SectorPeerRow,
    onClick: () -> Unit
) {
    val chgColor = when {
        (peer.changePercent ?: 0.0) > 0.0 -> EmeraldBullish
        (peer.changePercent ?: 0.0) < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    val scoreColor = when {
        (peer.powerScore ?: 0) >= 75 -> EmeraldBullish
        (peer.powerScore ?: 0) >= 55 -> ElectricCyan
        else -> WarmAmber
    }
    val scoreBg = when {
        (peer.powerScore ?: 0) >= 75 -> EmeraldSurface
        (peer.powerScore ?: 0) >= 55 -> CyanMuted
        else -> AmberSurface
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = SubtleSurface,
        border = BorderStroke(0.75.dp, HairlineBorder.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = peer.ticker,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = ElectricCyan,
                    maxLines = 1
                )
                Text(
                    text = peer.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = BeiPricing.formatPriceIdr(peer.price),
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1
                )
                Text(
                    text = BeiPricing.formatPercent(peer.changePercent),
                    style = MonoLabelSmallStyle,
                    color = chgColor,
                    maxLines = 1
                )
            }

            peer.powerScore?.let { ps ->
                SegmentedStatusPill(
                    text = "PS $ps",
                    color = scoreColor,
                    backgroundColor = scoreBg
                )
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Buka ${peer.ticker}",
                tint = TextMuted,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun BeiExecutionRealismAccordion(bei: BeiExecutionRealismReport) {
    val badgeText = if (bei.isFcaBoard) {
        "FCA ±${fmt0(bei.arbLimitPct)}%"
    } else {
        "${bei.liquidityGradeLabel} · ±${fmt0(bei.arbLimitPct)}%"
    }
    val badgeColor = when {
        bei.isFcaBoard || bei.liquidityGrade == LiquidityGrade.TIPIS -> CoralBearish
        bei.liquidityGrade == LiquidityGrade.SEDANG || bei.orderToAdtvPct >= 1.0 -> WarmAmber
        else -> EmeraldBullish
    }

    CollapsibleProSection(
        title = "Realisme Eksekusi BEI ARA/ARB & ADTV",
        badge = badgeText,
        badgeColor = badgeColor,
        initiallyExpanded = false
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SegmentedStatusPill(
                text = bei.boardLabel,
                color = if (bei.isFcaBoard) CoralBearish else ElectricCyan,
                backgroundColor = if (bei.isFcaBoard) CoralSurface else CyanMuted
            )
            SegmentedStatusPill(
                text = "Fraksi Rp${bei.tickFractionIdr}",
                color = TextSecondary,
                backgroundColor = SubtleSurface
            )
            bei.distTo52wHighPct?.let { dist ->
                SegmentedStatusPill(
                    text = "52W High ${fmtSigned(dist)}",
                    color = if (dist >= -5.0) EmeraldBullish else WarmAmber,
                    backgroundColor = if (dist >= -5.0) EmeraldSurface else AmberSurface
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BentoMetricTile(
                label = "Batas ARA",
                value = BeiPricing.formatPriceIdr(bei.araPriceIdr),
                badge = "+${fmt0(bei.araLimitPct)}%",
                accentColor = EmeraldBullish,
                modifier = Modifier.weight(1f)
            )
            BentoMetricTile(
                label = "Batas ARB",
                value = BeiPricing.formatPriceIdr(bei.arbPriceIdr),
                badge = "-${fmt0(bei.arbLimitPct)}%",
                accentColor = CoralBearish,
                modifier = Modifier.weight(1f)
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BentoMetricTile(
                label = "ADTV 20H",
                value = BeiPricing.formatIdr(bei.adtv20dIdr),
                badge = bei.liquidityGradeLabel,
                accentColor = badgeColor,
                modifier = Modifier.weight(1f)
            )
            BentoMetricTile(
                label = "Dampak Order",
                value = "${fmt2(bei.orderToAdtvPct)}% ADTV",
                badge = "Cost ${fmt2(bei.roundTripCostPct)}%",
                accentColor = if (bei.orderToAdtvPct >= 1.0) CoralBearish else ElectricCyan,
                modifier = Modifier.weight(1f)
            )
        }

        if (bei.warnings.isNotEmpty()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                bei.warnings.forEach { warning ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = if (bei.isFcaBoard || bei.liquidityGrade == LiquidityGrade.TIPIS) CoralSurface else AmberSurface,
                        border = BorderStroke(
                            0.75.dp,
                            (if (bei.isFcaBoard || bei.liquidityGrade == LiquidityGrade.TIPIS) CoralBearish else WarmAmber)
                                .copy(alpha = 0.35f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = "Peringatan Eksekusi",
                                tint = if (bei.isFcaBoard || bei.liquidityGrade == LiquidityGrade.TIPIS) CoralBearish else WarmAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = warning,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreMortemRisksAccordion(
    title: String,
    risks: List<PreMortemRiskItem>
) {
    val highCount = risks.count { it.severity == RiskSeverity.TINGGI }
    val badgeText = if (highCount > 0) "$highCount Tinggi" else "${risks.size} Risiko"
    val badgeColor = when {
        highCount > 0 -> CoralBearish
        risks.any { it.severity == RiskSeverity.SEDANG } -> WarmAmber
        else -> EmeraldBullish
    }

    CollapsibleProSection(
        title = title,
        badge = badgeText,
        badgeColor = badgeColor,
        initiallyExpanded = false
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            risks.forEach { item ->
                PreMortemRiskCard(item = item)
            }
        }
    }
}

@Composable
private fun PreMortemRiskCard(item: PreMortemRiskItem) {
    val (sevColor, sevBg) = when (item.severity) {
        RiskSeverity.TINGGI -> CoralBearish to CoralSurface
        RiskSeverity.SEDANG -> WarmAmber to AmberSurface
        RiskSeverity.RENDAH -> ElectricCyan to CyanMuted
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = SubtleSurface,
        border = BorderStroke(0.75.dp, sevColor.copy(alpha = 0.30f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                SegmentedStatusPill(
                    text = item.severity.labelId,
                    color = sevColor,
                    backgroundColor = sevBg
                )
            }

            Text(
                text = item.evidence,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            Spacer(modifier = Modifier.height(1.dp))

            Text(
                text = "Mitigasi: ${item.mitigation}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = ElectricCyan
            )
        }
    }
}

private fun fmt0(v: Double): String = String.format(Locale.US, "%.0f", v)
private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
private fun fmtSigned(v: Double): String {
    val prefix = if (v > 0.0) "+" else ""
    return String.format(Locale.US, "%s%.1f%%", prefix, v)
}
