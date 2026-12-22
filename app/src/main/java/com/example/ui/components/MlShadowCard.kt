package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.MlCatalystAuditDto
import com.example.data.remote.MlShadowDriverDto
import com.example.data.remote.MlShadowPredictionDto
import com.example.data.remote.MlShadowRankingItemDto
import com.example.data.remote.MlShadowRankingsResponseDto
import com.example.data.remote.MlShadowTickerResponseDto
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

private fun formatShadowTierLabel(tier: String): String = when (tier.uppercase(Locale.US)) {
    "TOP_ALPHA" -> "TOP ALPHA"
    "TOP_ALPHA_DEFENSIVE" -> "TOP ALPHA DEFENSIF"
    "WATCH" -> "PANTAU"
    "AVOID" -> "HINDARI"
    else -> "NETRAL"
}

@Composable
private fun shadowTierColors(tier: String): Pair<Color, Color> = when (tier.uppercase(Locale.US)) {
    "TOP_ALPHA" -> EmeraldBullish to EmeraldSurface
    "TOP_ALPHA_DEFENSIVE" -> ElectricCyan to CyanMuted
    "WATCH" -> WarmAmber to AmberSurface
    "AVOID" -> CoralBearish to CoralSurface
    else -> TextSecondary to ElevatedNavy
}

private fun formatCatalystVerdictLabel(verdict: String): String = when (verdict.uppercase(Locale.US)) {
    "SUPPORTIVE" -> "MENDUKUNG"
    "MIXED" -> "BERIMBANG"
    "CAUTION" -> "WASPADA"
    "AVOID_CATALYST" -> "RISIKO TINGGI"
    else -> verdict
}

@Composable
private fun catalystVerdictColors(verdict: String): Pair<Color, Color> = when (verdict.uppercase(Locale.US)) {
    "SUPPORTIVE" -> EmeraldBullish to EmeraldSurface
    "MIXED" -> ElectricCyan to CyanMuted
    "CAUTION" -> WarmAmber to AmberSurface
    "AVOID_CATALYST" -> CoralBearish to CoralSurface
    else -> TextSecondary to ElevatedNavy
}

private fun formatSignedPct(value: Double?): String {
    if (value == null || !value.isFinite()) return "-"
    return String.format(Locale.US, "%+.1f%%", value)
}

private fun formatIdrInteger(value: Double?): String {
    if (value == null || !value.isFinite() || value <= 0.0) return "-"
    return String.format(Locale.forLanguageTag("id-ID"), "Rp%,.0f", value)
}

/**
 * Compact horizontally scrollable Top-Alpha ML Shadow v2.1 strip for ScreenerScreen.
 * Only displayed when the SahamBot server returns active shadow rankings.
 */
@Composable
fun MlShadowTopAlphaStrip(
    rankingsResponse: MlShadowRankingsResponseDto?,
    isLoading: Boolean,
    onOpenTicker: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val items = rankingsResponse?.rankings.orEmpty()
    if (!isLoading && items.isEmpty()) return

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.75f)),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("screener_ml_shadow_strip")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Psychology,
                        contentDescription = null,
                        tint = VioletPoc,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = "ML Shadow v2.1 · Top Alpha",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val metaLine = buildString {
                            rankingsResponse?.signalDate?.let { append("Sesi $it") }
                            val reg = items.firstOrNull()?.regimeIhsg
                            if (!reg.isNullOrBlank()) {
                                if (isNotEmpty()) append(" • ")
                                append("IHSG $reg")
                            }
                        }.ifBlank { "Peringkat probabilistik 20 hari" }
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    color = ElevatedNavy,
                    shape = CircleShape
                ) {
                    Text(
                        text = "SHADOW",
                        style = MonoLabelSmallStyle,
                        color = VioletPoc,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            if (isLoading && items.isEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = VioletPoc,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Memuat peringkat ML Shadow...",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            } else {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(
                        items = items.take(10),
                        key = { idx, item -> item.ticker.ifBlank { "idx_$idx" } },
                        contentType = { _, _ -> "ml_shadow_mini_card" }
                    ) { idx, item ->
                        MlShadowRankingMiniCard(
                            rankIndex = idx + 1,
                            item = item,
                            onClick = { onOpenTicker(item.ticker) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MlShadowRankingMiniCard(
    rankIndex: Int,
    item: MlShadowRankingItemDto,
    onClick: () -> Unit
) {
    val (tierFg, tierBg) = shadowTierColors(item.shadowTier)
    Surface(
        onClick = onClick,
        color = SubtleSurface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.7f)),
        modifier = Modifier
            .width(138.dp)
            .testTag("ml_shadow_rank_chip_${item.ticker}")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "#$rankIndex ${item.ticker}",
                    style = MetricValueStyle,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(tierFg)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = String.format(Locale.US, "P %.0f%%", item.beatIhsgProbPct),
                    style = MonoLabelSmallStyle,
                    color = ElectricCyan
                )
                Text(
                    text = String.format(Locale.US, "R %.0f%%", item.csRankPct),
                    style = MonoLabelSmallStyle,
                    color = TextSecondary
                )
            }
            val verdictTag = item.catalystVerdict?.takeIf { it.isNotBlank() }
            if (verdictTag != null) {
                val (vFg, vBg) = catalystVerdictColors(verdictTag)
                Surface(color = vBg, shape = CircleShape) {
                    Text(
                        text = formatCatalystVerdictLabel(verdictTag),
                        style = MonoLabelSmallStyle,
                        color = vFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            } else {
                Surface(color = tierBg, shape = CircleShape) {
                    Text(
                        text = formatShadowTierLabel(item.shadowTier),
                        style = MonoLabelSmallStyle,
                        color = tierFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

/**
 * Full ML Shadow v2.1 Probabilistic Card + Fase 4 Gemini Bull-vs-Bear Catalyst Auditor
 * for StockDetailScreen. Strictly additive & never alters v1 signal verdicts.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MlShadowProbabilisticCard(
    ticker: String,
    shadowResponse: MlShadowTickerResponseDto?,
    isLoading: Boolean,
    isRunningCatalystAudit: Boolean,
    catalystAuditError: String?,
    isServerMode: Boolean,
    onRunCatalystAudit: (forceRefresh: Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val prediction = shadowResponse?.prediction
    val catalystAudit = shadowResponse?.catalystAudit

    // Keep Standalone mode clean unless cached shadow/audit data exists
    if (!isServerMode && prediction == null && catalystAudit == null) return
    if (!isLoading && prediction == null && catalystAudit == null && !isRunningCatalystAudit) return

    var expandCatalyst by rememberSaveable(ticker) { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.8f)),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("detail_ml_shadow_card")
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
                        imageVector = Icons.Rounded.Psychology,
                        contentDescription = null,
                        tint = VioletPoc,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "ML Shadow v2.1 · Probabilistik",
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val sub = buildString {
                            prediction?.signalDate?.let { append("Sesi $it") }
                            prediction?.regimeIhsg?.takeIf { it.isNotBlank() }?.let { reg ->
                                if (isNotEmpty()) append(" • ")
                                append("IHSG $reg")
                            }
                            prediction?.exposureMultiplier?.let { mult ->
                                if (isNotEmpty()) append(" • ")
                                append(String.format(Locale.US, "Size %.2fx", mult))
                            }
                        }.ifBlank { "Model paralel 20H" }
                        Text(
                            text = sub,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (prediction != null) {
                    val (tierFg, tierBg) = shadowTierColors(prediction.shadowTier)
                    Surface(color = tierBg, shape = CircleShape) {
                        Text(
                            text = formatShadowTierLabel(prediction.shadowTier),
                            style = MonoLabelSmallStyle,
                            color = tierFg,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            if (isLoading && prediction == null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(vertical = 4.dp)
                ) {
                    CircularProgressIndicator(
                        strokeWidth = 2.dp,
                        color = VioletPoc,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Memuat ML Shadow $ticker...",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
            }

            if (prediction != null) {
                MlShadowMetricsGrid(prediction = prediction)

                val shownDrivers = prediction.topDrivers.take(3)
                if (shownDrivers.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Top-${shownDrivers.size} Penggerak",
                            style = MaterialTheme.typography.labelMedium,
                            color = TextSecondary,
                            fontWeight = FontWeight.SemiBold
                        )
                        shownDrivers.forEach { driver ->
                            MlShadowDriverRow(driver = driver)
                        }
                    }
                }
            }

            // Divider & Fase 4: Gemini Bull-vs-Bear Catalyst Auditor Section
            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.65f))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    onClick = { expandCatalyst = !expandCatalyst },
                    color = Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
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
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Audit Katalis AI",
                                style = MaterialTheme.typography.titleSmall,
                                color = TextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (catalystAudit != null) {
                                val (vFg, vBg) = catalystVerdictColors(catalystAudit.verdict)
                                Surface(color = vBg, shape = CircleShape) {
                                    Text(
                                        text = formatCatalystVerdictLabel(catalystAudit.verdict),
                                        style = MonoLabelSmallStyle,
                                        color = vFg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                            Icon(
                                imageVector = if (expandCatalyst) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = expandCatalyst) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (catalystAudit != null) {
                            CatalystAuditContent(
                                audit = catalystAudit,
                                isRunning = isRunningCatalystAudit,
                                onRefreshAudit = { onRunCatalystAudit(true) }
                            )
                        } else {
                            Text(
                                text = "Debat Bull vs Bear dari berita, bandar & makro.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Button(
                                onClick = { onRunCatalystAudit(false) },
                                enabled = !isRunningCatalystAudit,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = ElectricCyan,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("detail_run_catalyst_audit_button")
                            ) {
                                if (isRunningCatalystAudit) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Menganalisis...")
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Jalankan Audit Katalis AI")
                                }
                            }
                        }

                        if (!catalystAuditError.isNullOrBlank()) {
                            Surface(
                                color = CoralSurface.copy(alpha = 0.65f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = catalystAuditError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = CoralBearish,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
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
private fun MlShadowMetricsGrid(prediction: MlShadowPredictionDto) {
    val q10 = prediction.conformalBandPct.getOrNull(0)
    val q90 = prediction.conformalBandPct.getOrNull(1)
    val probColor = when {
        prediction.beatIhsgProbPct >= 53.0 -> EmeraldBullish
        prediction.beatIhsgProbPct >= 48.0 -> ElectricCyan
        else -> WarmAmber
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        MlMetricPill(
            label = "P(TopHalf)",
            value = String.format(Locale.US, "%.1f%%", prediction.beatIhsgProbPct),
            valueColor = probColor,
            caption = "20H",
            progressFrac = (prediction.beatIhsgProbPct / 100.0).toFloat().coerceIn(0f, 1f),
            modifier = Modifier.weight(1f)
        )
        MlMetricPill(
            label = "Rank ML",
            value = String.format(Locale.US, "%.0f%%", prediction.csRankPct),
            valueColor = VioletPoc,
            caption = "BEI",
            progressFrac = (prediction.csRankPct / 100.0).toFloat().coerceIn(0f, 1f),
            modifier = Modifier.weight(1f)
        )
        MlMetricPill(
            label = "Rentang 20H",
            value = "${formatSignedPct(q10)}..${formatSignedPct(q90)}",
            valueColor = TextPrimary,
            caption = prediction.closeSl10Ref?.let { "SL ${formatIdrInteger(it)}" } ?: "Q10–Q90",
            modifier = Modifier.weight(1.25f)
        )
    }
}

@Composable
private fun MlMetricPill(
    label: String,
    value: String,
    valueColor: Color,
    caption: String,
    progressFrac: Float? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SubtleSurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.6f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
                overflow = TextOverflow.Ellipsis
            )
            if (progressFrac != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(ElevatedNavy)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFrac.coerceIn(0.03f, 1f))
                            .height(4.dp)
                            .background(valueColor)
                    )
                }
            }
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MlShadowDriverRow(driver: MlShadowDriverDto) {
    val isPos = !driver.direction.equals("NEGATIVE", ignoreCase = true)
    val accent = if (isPos) EmeraldBullish else CoralBearish
    val pillBg = if (isPos) EmeraldSurface.copy(alpha = 0.55f) else CoralSurface.copy(alpha = 0.55f)
    Surface(
        color = SubtleSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.5f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Surface(color = pillBg, shape = CircleShape) {
                    Icon(
                        imageVector = if (isPos) Icons.Rounded.ArrowUpward else Icons.Rounded.ArrowDownward,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier
                            .padding(4.dp)
                            .size(13.dp)
                    )
                }
                Text(
                    text = driver.label.ifBlank { driver.feature },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = String.format(Locale.US, "%+.3f", driver.impact),
                style = MonoLabelSmallStyle,
                color = accent,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalystAuditContent(
    audit: MlCatalystAuditDto,
    isRunning: Boolean,
    onRefreshAudit: () -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.testTag("detail_catalyst_audit_content")
    ) {
        // Synthesis summary
        if (audit.catalystSummary.isNotBlank()) {
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = audit.catalystSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = TextPrimary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val srcLabel = if (audit.auditSource.equals("gemini", ignoreCase = true)) {
                            "Gemini AI (${audit.geminiModel ?: "flash"})"
                        } else {
                            "Audit Heuristik Offline"
                        }
                        Text(
                            text = "$srcLabel • Keyakinan ${String.format(Locale.US, "%.0f%%", audit.confidencePct)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp)
                        )
                        audit.auditDate?.let { d ->
                            Text(
                                text = d,
                                style = MonoLabelSmallStyle,
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }

        // Bull Case
        if (audit.bullPoints.isNotEmpty()) {
            Surface(
                color = EmeraldSurface.copy(alpha = 0.35f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, EmeraldBullish.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = EmeraldBullish,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Bull (${audit.bullPoints.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = EmeraldBullish
                        )
                    }
                    audit.bullPoints.forEach { pt ->
                        Text(
                            text = "• $pt",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Bear Case
        if (audit.bearPoints.isNotEmpty()) {
            Surface(
                color = CoralSurface.copy(alpha = 0.35f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, CoralBearish.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = CoralBearish,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Bear (${audit.bearPoints.size})",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = CoralBearish
                        )
                    }
                    audit.bearPoints.forEach { pt ->
                        Text(
                            text = "• $pt",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Risk Flag Chips
        if (audit.riskFlags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                audit.riskFlags.forEach { flag ->
                    Surface(
                        color = AmberSurface.copy(alpha = 0.55f),
                        shape = CircleShape,
                        border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f))
                    ) {
                        Text(
                            text = flag.replace('_', ' '),
                            style = MonoLabelSmallStyle,
                            color = WarmAmber,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }

        // Compact Refresh Button
        OutlinedButton(
            onClick = onRefreshAudit,
            enabled = !isRunning,
            shape = CircleShape,
            border = BorderStroke(1.dp, HairlineBorder),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 46.dp)
                .testTag("detail_refresh_catalyst_audit_button")
        ) {
            if (isRunning) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    color = ElectricCyan,
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Memperbarui...", color = TextSecondary)
            } else {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Perbarui Audit AI", color = ElectricCyan)
            }
        }
    }
}
