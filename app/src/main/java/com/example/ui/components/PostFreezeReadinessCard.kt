package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import com.example.data.remote.PostFreezeCheckDto
import com.example.data.remote.PostFreezeReadinessResponseDto
import com.example.ui.theme.AmberSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import java.util.Locale

/**
 * Visual-first Post-Freeze Promotion Gate & ML v3 60-Day Warehouse Readiness card
 * backed by GET /api/shadow-v2/promotion-readiness.
 */
@Composable
fun PostFreezeReadinessCard(
    readiness: PostFreezeReadinessResponseDto,
    modifier: Modifier = Modifier
) {
    val passedCount = readiness.promotionChecks.count { it.passed }
    val totalChecks = readiness.promotionChecks.size.coerceAtLeast(1)
    val gateFrac = (passedCount.toFloat() / totalChecks.toFloat()).coerceIn(0f, 1f)
    val mlV3 = readiness.mlV3WarehouseReadiness
    val isReady = readiness.readyForPostFreezePromotion

    Card(
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(
            1.dp,
            if (isReady) EmeraldBullish.copy(alpha = 0.45f) else ElectricCyan.copy(alpha = 0.35f)
        ),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("research_post_freeze_readiness_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row: status pill + policy badges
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
                    Icon(
                        imageVector = Icons.Rounded.Verified,
                        contentDescription = null,
                        tint = if (isReady) EmeraldBullish else ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Gate Promosi ($passedCount/$totalChecks)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = if (isReady) EmeraldSurface else AmberSurface,
                    shape = CircleShape
                ) {
                    Text(
                        text = if (isReady) "SIAP PROMOSI" else "TAHAP UJI",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.Bold,
                        color = if (isReady) EmeraldBullish else WarmAmber,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }

            // Overall gate progress bar
            LinearProgressIndicator(
                progress = { gateFrac },
                color = if (isReady) EmeraldBullish else ElectricCyan,
                trackColor = ElevatedNavy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
            )

            // 4 Promotion Gate Check rows (visual status icon + concise label + metric)
            if (readiness.promotionChecks.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    readiness.promotionChecks.forEach { check ->
                        PostFreezeCheckRow(check = check)
                    }
                }
            }

            // ML v3 60-Day Warehouse Readiness Bars
            if (mlV3 != null) {
                HorizontalDivider(color = HairlineBorder.copy(alpha = 0.5f))
                val cov = mlV3.coverageDays
                val flowDays = maxOf(cov?.brokerFlow ?: 0, cov?.foreignFlow ?: 0)
                val extDays = cov?.marketExtremes ?: 0
                val fundDays = cov?.fundamentals ?: 0
                val minDays = mlV3.minTradingDaysRequired.coerceAtLeast(1)
                val minFund = mlV3.minFundamentalDaysRequired.coerceAtLeast(1)
                val minSamples = mlV3.minMatureSamplesRequired.coerceAtLeast(1)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ML v3 Warehouse (${mlV3.featureCount} Fitur)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = VioletPoc
                    )
                    Surface(
                        color = if (mlV3.readyToTrain) EmeraldSurface else CyanMuted.copy(alpha = 0.55f),
                        shape = CircleShape,
                        modifier = Modifier.testTag("ml_v3_readiness_badge")
                    ) {
                        Text(
                            text = if (mlV3.readyToTrain) "SIAP LATIH" else "H-${mlV3.estimatedTradingDaysRemaining} bursa",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = if (mlV3.readyToTrain) EmeraldBullish else ElectricCyan,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    WarehouseProgressBarRow(
                        label = "Broker & Asing",
                        current = flowDays,
                        target = minDays,
                        unit = "H",
                        accent = ElectricCyan
                    )
                    WarehouseProgressBarRow(
                        label = "Ekstrem ARA/ARB",
                        current = extDays,
                        target = minDays,
                        unit = "H",
                        accent = VioletPoc
                    )
                    WarehouseProgressBarRow(
                        label = "Fundamental",
                        current = fundDays,
                        target = minFund,
                        unit = "H",
                        accent = EmeraldBullish
                    )
                    WarehouseProgressBarRow(
                        label = "Sampel Matang",
                        current = mlV3.matureMlShadowRows,
                        target = minSamples,
                        unit = "",
                        accent = WarmAmber
                    )
                }
            }

            // Policy pill footer
            val exitLabel = readiness.recommendedExitStandard?.uppercase(Locale.US)?.replace('_', ' ') ?: "HOLD 20D"
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Surface(color = ElevatedNavy, shape = CircleShape) {
                    Text(
                        text = "Exit: $exitLabel",
                        style = MonoLabelSmallStyle,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Surface(color = ElevatedNavy, shape = CircleShape) {
                    Text(
                        text = "Veto → Sizing",
                        style = MonoLabelSmallStyle,
                        color = ElectricCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PostFreezeCheckRow(check: PostFreezeCheckDto) {
    val shortTitle = when (check.id) {
        "v1_freeze_mature" -> "v1 Freeze Matang"
        "shadow_v2_sample_gate" -> "Hybrid Top-Alpha"
        "hybrid_beats_v1_rank_ic" -> "Hybrid IC > v1"
        "rule_v1_2_non_negative_ic" -> "Rule v1.2 IC ≥ 0"
        else -> check.label.take(26)
    }
    val metricText = when {
        check.id.contains("ic") -> {
            val cur = check.current?.let { String.format(Locale.US, "%+.3f", it) } ?: "—"
            val base = check.baseline?.let { String.format(Locale.US, " vs %+.3f", it) }.orEmpty()
            "$cur$base"
        }
        check.target != null -> "${check.current?.toInt() ?: 0}/${check.target.toInt()}"
        else -> if (check.passed) "OK" else "—"
    }
    val accent = if (check.passed) EmeraldBullish else TextMuted

    Surface(
        color = ElevatedNavy.copy(alpha = 0.55f),
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("post_freeze_check_${check.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = if (check.passed) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = shortTitle,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = metricText,
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.Bold,
                color = if (check.passed) EmeraldBullish else ElectricCyan,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun WarehouseProgressBarRow(
    label: String,
    current: Int,
    target: Int,
    unit: String,
    accent: Color
) {
    val safeTarget = target.coerceAtLeast(1)
    val frac = (current.toFloat() / safeTarget.toFloat()).coerceIn(0f, 1f)
    val done = current >= safeTarget
    val barColor = if (done) EmeraldBullish else accent
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                maxLines = 1
            )
            Text(
                text = "$current/$safeTarget$unit",
                style = MonoLabelSmallStyle,
                fontWeight = FontWeight.Bold,
                color = barColor,
                maxLines = 1
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(CircleShape)
                .background(ElevatedNavy)
        ) {
            if (frac > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(frac.coerceIn(0.03f, 1f))
                        .height(4.dp)
                        .background(barColor)
                )
            }
        }
    }
}
