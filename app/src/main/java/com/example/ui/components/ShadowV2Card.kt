package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.ShadowV2HeadToHeadEntryDto
import com.example.data.remote.ShadowV2RankingItemDto
import com.example.data.remote.ShadowV2RankingsResponseDto
import com.example.data.remote.ShadowV2ReportDto
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import java.util.Locale

private const val ENGINE_HYBRID = "hybrid_70ml_30v1_2"
private const val ENGINE_RULE_V1_2 = "rule_v1_2"

private fun formatSignedPctOrDash(value: Double?): String {
    if (value == null || !value.isFinite()) return "-"
    return String.format(Locale.US, "%+.2f%%", value)
}

private fun formatIcOrDash(value: Double?): String {
    if (value == null || !value.isFinite()) return "-"
    return String.format(Locale.US, "%+.3f", value)
}

private fun formatExposureBadge(mult: Double): String {
    if (!mult.isFinite()) return "1.0x"
    return String.format(Locale.US, "%.2fx", mult).replace(".00x", ".0x")
}

private fun shadowV2TierLabel(tier: String): String = when (tier.uppercase(Locale.US)) {
    "TOP_ALPHA" -> "TOP ALPHA"
    "TOP_ALPHA_DEFENSIVE" -> "DEFENSIF"
    "WATCH" -> "PANTAU"
    "BLOCKED" -> "DIBLOKIR"
    "AVOID" -> "HINDARI"
    else -> "NETRAL"
}

@Composable
private fun shadowV2TierColors(tier: String): Pair<Color, Color> = when (tier.uppercase(Locale.US)) {
    "TOP_ALPHA" -> EmeraldBullish to EmeraldSurface
    "TOP_ALPHA_DEFENSIVE" -> ElectricCyan to CyanMuted
    "WATCH" -> WarmAmber to AmberSurface
    "BLOCKED", "AVOID" -> CoralBearish to CoralSurface
    else -> TextSecondary to ElevatedNavy
}

/**
 * Head-to-head live benchmark card for Research Hub comparing:
 * `v1_frozen` vs `ml_shadow_v2_1` vs `rule_v1_2` vs `hybrid_70ml_30v1_2`
 * along with switchable Top Alpha rankings (Hold 20D primary exit + exposure sizing).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ShadowV2HeadToHeadCard(
    report: ShadowV2ReportDto,
    hybridRankings: ShadowV2RankingsResponseDto?,
    ruleV12Rankings: ShadowV2RankingsResponseDto?,
    modifier: Modifier = Modifier
) {
    var selectedEngine by rememberSaveable { mutableStateOf(ENGINE_HYBRID) }
    val activeRankings = if (selectedEngine == ENGINE_HYBRID) hybridRankings else ruleV12Rankings
    val hybridSummary = report.engines[ENGINE_HYBRID]
    val ruleSummary = report.engines[ENGINE_RULE_V1_2]
    val h2h = report.headToHeadLive

    val h2hRows = listOf(
        Triple("Hybrid 70/30", VioletPoc, h2h[ENGINE_HYBRID]),
        Triple("ML v2.1", ElectricCyan, h2h["ml_shadow_v2_1"]),
        Triple("Rule v1.2", EmeraldBullish, h2h[ENGINE_RULE_V1_2]),
        Triple("v1 Frozen", WarmAmber, h2h["v1_frozen"])
    )

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, VioletPoc.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("research_shadow_v2_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoGraph,
                        contentDescription = null,
                        tint = VioletPoc,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Shadow v2 · Adu Live 4 Engine",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildString {
                            val days = maxOf(
                                hybridSummary?.distinctTradingDays ?: 0,
                                ruleSummary?.distinctTradingDays ?: 0
                            )
                            val latest = hybridSummary?.latestSignalDate ?: ruleSummary?.latestSignalDate
                            append("$days hari bursa")
                            if (!latest.isNullOrBlank()) append(" • Sesi $latest")
                        }
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    color = VioletPoc.copy(alpha = 0.16f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, VioletPoc.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "HOLD 20D",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = VioletPoc,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // Logged predictions summary strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShadowV2MiniMetricTile(
                    label = "Hybrid 70/30",
                    value = "${hybridSummary?.totalPredictionsLogged ?: 0}",
                    sub = "Matang ${hybridSummary?.liveEvaluation?.matureTopAlphaTrades ?: 0}/${hybridSummary?.liveEvaluation?.minRequiredForGate ?: 30}",
                    accent = VioletPoc,
                    modifier = Modifier.weight(1f)
                )
                ShadowV2MiniMetricTile(
                    label = "Rule v1.2",
                    value = "${ruleSummary?.totalPredictionsLogged ?: 0}",
                    sub = "Matang ${ruleSummary?.liveEvaluation?.matureTopAlphaTrades ?: 0}/${ruleSummary?.liveEvaluation?.minRequiredForGate ?: 30}",
                    accent = EmeraldBullish,
                    modifier = Modifier.weight(1f)
                )
            }

            // Head-to-head comparison table
            Surface(
                color = ElevatedNavy.copy(alpha = 0.60f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Engine",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextMuted,
                            modifier = Modifier.weight(1.3f)
                        )
                        Text(
                            text = "Matang",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextMuted,
                            modifier = Modifier.weight(0.75f)
                        )
                        Text(
                            text = "RankIC",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextMuted,
                            modifier = Modifier.weight(0.95f)
                        )
                        Text(
                            text = "Excess 20D",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextMuted,
                            modifier = Modifier.weight(1.0f)
                        )
                    }
                    HorizontalDivider(color = HairlineBorder.copy(alpha = 0.45f))
                    h2hRows.forEach { (label, accent, entry) ->
                        ShadowV2HeadToHeadRow(
                            engineLabel = label,
                            accent = accent,
                            entry = entry
                        )
                    }
                }
            }

            // Switchable Top Rankings preview
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = selectedEngine == ENGINE_HYBRID,
                    onClick = { selectedEngine = ENGINE_HYBRID },
                    label = { Text("Top Hybrid 70/30") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = VioletPoc.copy(alpha = 0.22f),
                        selectedLabelColor = VioletPoc
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("shadow_v2_chip_hybrid")
                )
                FilterChip(
                    selected = selectedEngine == ENGINE_RULE_V1_2,
                    onClick = { selectedEngine = ENGINE_RULE_V1_2 },
                    label = { Text("Top Rule v1.2") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = EmeraldSurface,
                        selectedLabelColor = EmeraldBullish
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("shadow_v2_chip_rule_v1_2")
                )
            }

            val topItems = activeRankings?.rankings.orEmpty().take(5)
            if (topItems.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    topItems.forEachIndexed { idx, item ->
                        ShadowV2RankingRow(rank = idx + 1, item = item)
                    }
                }
            } else {
                Text(
                    text = "Belum ada peringkat Shadow v2 untuk engine ini. Jalankan scan harian untuk mengisi data.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }

            Text(
                text = "Shadow logging paralel (Hold 20D + posisi adaptif) • Tidak mengubah sinyal v1 yang dibekukan.",
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
    }
}

@Composable
private fun ShadowV2MiniMetricTile(
    label: String,
    value: String,
    sub: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = ElevatedNavy.copy(alpha = 0.65f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "$value sinyal",
                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
                color = accent,
                maxLines = 1
            )
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun ShadowV2HeadToHeadRow(
    engineLabel: String,
    accent: Color,
    entry: ShadowV2HeadToHeadEntryDto?
) {
    val ic = entry?.meanRankIc
    val icColor = when {
        ic == null -> TextMuted
        ic > 0.0 -> EmeraldBullish
        ic < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    val exc = entry?.actionableMeanExcess20dPct
    val excColor = when {
        exc == null -> TextMuted
        exc > 0.0 -> EmeraldBullish
        exc < 0.0 -> CoralBearish
        else -> TextSecondary
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = engineLabel,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.3f)
        )
        Text(
            text = "${entry?.matureRows ?: 0}",
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            color = TextPrimary,
            modifier = Modifier.weight(0.75f)
        )
        Text(
            text = formatIcOrDash(ic),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = icColor,
            modifier = Modifier.weight(0.95f)
        )
        Text(
            text = formatSignedPctOrDash(exc),
            style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.SemiBold,
            color = excColor,
            modifier = Modifier.weight(1.0f)
        )
    }
}

@Composable
private fun ShadowV2RankingRow(
    rank: Int,
    item: ShadowV2RankingItemDto
) {
    val (tierFg, tierBg) = shadowV2TierColors(item.shadowTier)
    Surface(
        color = ElevatedNavy.copy(alpha = 0.50f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "#$rank ${item.ticker}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Surface(color = tierBg, shape = RoundedCornerShape(999.dp)) {
                        Text(
                            text = shadowV2TierLabel(item.shadowTier),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = tierFg,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                val detailLine = buildString {
                    append(String.format(Locale.US, "Peringkat %.1f%% • Skor %.1f", item.csRankPct, item.rawScore))
                    append(" • Posisi ${formatExposureBadge(item.exposureMultiplier)}")
                    item.v1Decision?.takeIf { it.isNotBlank() }?.let { append(" • v1 $it") }
                }
                Text(
                    text = detailLine,
                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(1.dp))
        }
    }
}
