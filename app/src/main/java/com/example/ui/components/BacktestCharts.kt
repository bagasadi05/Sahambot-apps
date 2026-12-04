package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.CompareArrows
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.TradingProfile
import com.example.domain.BeiPricing
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.EquityPoint
import com.example.ui.viewmodel.ProfileComparisonSummary
import com.example.ui.viewmodel.StrategyPerformanceMetrics
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

@Composable
fun EquityCurveAndDrawdownCard(
    strategy: TradingProfile,
    equityCurve: List<EquityPoint>,
    metrics: StrategyPerformanceMetrics,
    modifier: Modifier = Modifier
) {
    if (equityCurve.size < 2) return

    val colors = LocalTerminalColors.current
    val haptic = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rightAxisPx = with(density) { 48.dp.toPx() }

    var selectedIdx by remember(equityCurve) { mutableStateOf<Int?>(null) }
    val activePoint = selectedIdx?.let { equityCurve.getOrNull(it) } ?: equityCurve.last()
    val isNetPositive = metrics.cumulativeReturnPct >= 0.0
    val curveColor = if (isNetPositive) colors.emeraldBullish else colors.coralBearish

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("backtest_equity_curve_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ShowChart,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Kurva Ekuitas (${strategy.label})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = curveColor.copy(alpha = 0.14f),
                    shape = CircleShape
                ) {
                    Text(
                        text = BeiPricing.formatPercent(metrics.cumulativeReturnPct),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = curveColor,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            // Live Scrub / Latest HUD strip
            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        val stepTitle = if (activePoint.stepIndex == 0) {
                            "Awal • ${activePoint.date}"
                        } else {
                            "#${activePoint.stepIndex} ${activePoint.ticker} • ${activePoint.date}"
                        }
                        Text(
                            text = stepTitle,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (selectedIdx == null) "Geser grafik untuk cek titik" else "Trade ${BeiPricing.formatPercent(activePoint.tradeReturnPct)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = BeiPricing.formatPercent(activePoint.equityPct),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (activePoint.equityPct >= 0.0) EmeraldBullish else CoralBearish
                        )
                        Text(
                            text = "DD ${String.format(Locale.US, "%.1f%%", activePoint.drawdownPct)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (activePoint.drawdownPct < -0.1) CoralBearish else TextMuted
                        )
                    }
                }
            }

            // Interactive Equity Curve Canvas
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(168.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SubtleSurface)
                    .pointerInput(equityCurve, rightAxisPx) {
                        detectTapGestures { offset ->
                            val plotW = (size.width - rightAxisPx).coerceAtLeast(1f)
                            val frac = (offset.x / plotW).coerceIn(0f, 1f)
                            val idx = (frac * equityCurve.lastIndex).toInt().coerceIn(0, equityCurve.lastIndex)
                            selectedIdx = if (selectedIdx == idx) null else idx
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                    .pointerInput(equityCurve, rightAxisPx) {
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, _ ->
                                val plotW = (size.width - rightAxisPx).coerceAtLeast(1f)
                                val frac = (change.position.x / plotW).coerceIn(0f, 1f)
                                val idx = (frac * equityCurve.lastIndex).toInt().coerceIn(0, equityCurve.lastIndex)
                                if (selectedIdx != idx) {
                                    selectedIdx = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        )
                    }
            ) {
                Canvas(
                    modifier = Modifier
                        .matchParentSize()
                        .padding(horizontal = 6.dp, vertical = 10.dp)
                ) {
                    val plotW = (size.width - rightAxisPx).coerceAtLeast(1f)
                    val plotH = size.height
                    val rawMin = min(0.0, equityCurve.minOf { it.equityPct })
                    val rawMax = max(0.0, equityCurve.maxOf { it.equityPct })
                    val span = (rawMax - rawMin).coerceAtLeast(4.0)
                    val pad = span * 0.12
                    val minVal = rawMin - pad
                    val maxVal = rawMax + pad
                    val totalSpan = (maxVal - minVal).coerceAtLeast(1.0)

                    fun valToY(v: Double): Float {
                        val r = ((v - minVal) / totalSpan).toFloat().coerceIn(0f, 1f)
                        return plotH - r * plotH
                    }

                    val axisStyle = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textMuted
                    )

                    // Horizontal grid + axis labels
                    for (step in 0..2) {
                        val frac = step / 2f
                        val y = plotH * frac
                        val v = maxVal - totalSpan * frac
                        drawLine(
                            color = colors.hairlineBorder.copy(alpha = 0.5f),
                            start = Offset(0f, y),
                            end = Offset(plotW, y),
                            strokeWidth = 0.75.dp.toPx()
                        )
                        val label = String.format(Locale.US, "%+.0f%%", v)
                        val measured = textMeasurer.measure(label, style = axisStyle)
                        val ly = (y - measured.size.height / 2f).coerceIn(0f, (plotH - measured.size.height).coerceAtLeast(0f))
                        drawText(measured, topLeft = Offset(plotW + 4.dp.toPx(), ly))
                    }

                    // Zero baseline
                    val zeroY = valToY(0.0)
                    drawLine(
                        color = colors.textMuted.copy(alpha = 0.55f),
                        start = Offset(0f, zeroY),
                        end = Offset(plotW, zeroY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
                    )

                    val stepX = plotW / max(1, equityCurve.lastIndex).toFloat()
                    val linePath = Path()
                    val fillPath = Path()
                    equityCurve.forEachIndexed { idx, pt ->
                        val x = idx * stepX
                        val y = valToY(pt.equityPct)
                        if (idx == 0) {
                            linePath.moveTo(x, y)
                            fillPath.moveTo(x, zeroY)
                            fillPath.lineTo(x, y)
                        } else {
                            linePath.lineTo(x, y)
                            fillPath.lineTo(x, y)
                        }
                    }
                    fillPath.lineTo(equityCurve.lastIndex * stepX, zeroY)
                    fillPath.close()

                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(curveColor.copy(alpha = 0.28f), curveColor.copy(alpha = 0.02f)),
                            startY = 0f,
                            endY = plotH
                        )
                    )
                    drawPath(
                        path = linePath,
                        color = curveColor,
                        style = Stroke(
                            width = 2.25.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                    )

                    // Active point cursor
                    val activeIndex = selectedIdx ?: equityCurve.lastIndex
                    val ax = activeIndex * stepX
                    val ay = valToY(equityCurve[activeIndex].equityPct)
                    if (selectedIdx != null) {
                        drawLine(
                            color = colors.textPrimary.copy(alpha = 0.5f),
                            start = Offset(ax, 0f),
                            end = Offset(ax, plotH),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
                        )
                    }
                    drawCircle(
                        color = curveColor.copy(alpha = 0.25f),
                        radius = 7.dp.toPx(),
                        center = Offset(ax, ay)
                    )
                    drawCircle(
                        color = curveColor,
                        radius = 3.5.dp.toPx(),
                        center = Offset(ax, ay)
                    )
                }
            }

            // Underwater Drawdown Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Drawdown",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Text(
                    text = "Max -${String.format(Locale.US, "%.1f%%", metrics.maxDrawdownPct)}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (metrics.maxDrawdownPct > 12.0) CoralBearish else WarmAmber
                )
            }

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(SubtleSurface)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                val plotW = (size.width - rightAxisPx).coerceAtLeast(1f)
                val plotH = size.height
                val maxDdDepth = max(5.0, equityCurve.minOfOrNull { it.drawdownPct }?.let { -it } ?: 5.0)
                val stepX = plotW / max(1, equityCurve.lastIndex).toFloat()

                val ddPath = Path()
                val ddFill = Path()
                ddFill.moveTo(0f, 0f)
                equityCurve.forEachIndexed { idx, pt ->
                    val x = idx * stepX
                    val depth = (-pt.drawdownPct).coerceIn(0.0, maxDdDepth)
                    val y = ((depth / maxDdDepth).toFloat() * plotH)
                    if (idx == 0) {
                        ddPath.moveTo(x, y)
                        ddFill.lineTo(x, y)
                    } else {
                        ddPath.lineTo(x, y)
                        ddFill.lineTo(x, y)
                    }
                }
                ddFill.lineTo(equityCurve.lastIndex * stepX, 0f)
                ddFill.close()

                drawPath(
                    path = ddFill,
                    brush = Brush.verticalGradient(
                        colors = listOf(colors.coralBearish.copy(alpha = 0.08f), colors.coralBearish.copy(alpha = 0.35f)),
                        startY = 0f,
                        endY = plotH
                    )
                )
                drawPath(
                    path = ddPath,
                    color = colors.coralBearish.copy(alpha = 0.9f),
                    style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                selectedIdx?.let { idx ->
                    val sx = idx * stepX
                    drawLine(
                        color = colors.textPrimary.copy(alpha = 0.5f),
                        start = Offset(sx, 0f),
                        end = Offset(sx, plotH),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
                    )
                }
            }

            // Timeline footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(text = equityCurve.first().date, style = MaterialTheme.typography.labelSmall, color = TextMuted)
                Text(
                    text = "${equityCurve.size - 1} trade",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Text(text = equityCurve.last().date, style = MaterialTheme.typography.labelSmall, color = TextMuted)
            }
        }
    }
}

@Composable
fun ThreeProfileComparisonCard(
    comparisons: List<ProfileComparisonSummary>,
    selectedStrategy: TradingProfile,
    isRunning: Boolean,
    onSelectStrategy: (TradingProfile) -> Unit,
    onCompareAllProfiles: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalTerminalColors.current
    val haptic = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rightAxisPx = with(density) { 48.dp.toPx() }

    val profilesWithData = comparisons.count { it.metrics.totalTrades > 0 }

    fun profileAccent(profile: TradingProfile): Color = when (profile) {
        TradingProfile.DEFENSIVE -> colors.emeraldBullish
        TradingProfile.SWING -> colors.electricCyan
        TradingProfile.AGGRESSIVE -> colors.warmAmber
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("backtest_three_profile_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface)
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
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "Bandingkan 3 Profil",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        text = "Defensif • Swing • Agresif",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextMuted
                    )
                }

                FilledTonalButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onCompareAllProfiles()
                    },
                    enabled = !isRunning,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = CyanMuted,
                        contentColor = ElectricCyan
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("backtest_compare_3_profiles_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.CompareArrows,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (profilesWithData < 3) "Bandingkan" else "Perbarui",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Multi-profile Overlay Equity Chart when at least 1 profile has curves
            if (profilesWithData > 0) {
                // Legend Strip
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    comparisons.forEach { item ->
                        val accent = profileAccent(item.profile)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(accent)
                            )
                            Text(
                                text = item.profile.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (item.profile == selectedStrategy) TextPrimary else TextMuted,
                                fontWeight = if (item.profile == selectedStrategy) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(144.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SubtleSurface)
                        .padding(horizontal = 6.dp, vertical = 10.dp)
                ) {
                    val plotW = (size.width - rightAxisPx).coerceAtLeast(1f)
                    val plotH = size.height

                    val allEquityVals = comparisons.flatMap { c -> c.equityCurve.map { it.equityPct } }
                    val rawMin = min(0.0, allEquityVals.minOrNull() ?: 0.0)
                    val rawMax = max(0.0, allEquityVals.maxOrNull() ?: 0.0)
                    val span = (rawMax - rawMin).coerceAtLeast(4.0)
                    val pad = span * 0.14
                    val minVal = rawMin - pad
                    val maxVal = rawMax + pad
                    val totalSpan = (maxVal - minVal).coerceAtLeast(1.0)

                    fun valToY(v: Double): Float {
                        val r = ((v - minVal) / totalSpan).toFloat().coerceIn(0f, 1f)
                        return plotH - r * plotH
                    }

                    val axisStyle = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 11.sp,
                        color = colors.textMuted
                    )
                    for (step in 0..2) {
                        val frac = step / 2f
                        val y = plotH * frac
                        val v = maxVal - totalSpan * frac
                        drawLine(
                            color = colors.hairlineBorder.copy(alpha = 0.5f),
                            start = Offset(0f, y),
                            end = Offset(plotW, y),
                            strokeWidth = 0.75.dp.toPx()
                        )
                        val measured = textMeasurer.measure(String.format(Locale.US, "%+.0f%%", v), style = axisStyle)
                        val ly = (y - measured.size.height / 2f).coerceIn(0f, (plotH - measured.size.height).coerceAtLeast(0f))
                        drawText(measured, topLeft = Offset(plotW + 4.dp.toPx(), ly))
                    }

                    val zeroY = valToY(0.0)
                    drawLine(
                        color = colors.textMuted.copy(alpha = 0.5f),
                        start = Offset(0f, zeroY),
                        end = Offset(plotW, zeroY),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
                    )

                    comparisons.forEach { summary ->
                        val curve = summary.equityCurve
                        if (curve.size >= 2) {
                            val accent = profileAccent(summary.profile)
                            val isSelected = summary.profile == selectedStrategy
                            val path = Path()
                            curve.forEachIndexed { idx, pt ->
                                val x = (idx.toFloat() / curve.lastIndex.toFloat()) * plotW
                                val y = valToY(pt.equityPct)
                                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                            }
                            drawPath(
                                path = path,
                                color = accent.copy(alpha = if (isSelected) 1f else 0.7f),
                                style = Stroke(
                                    width = if (isSelected) 2.6.dp.toPx() else 1.7.dp.toPx(),
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                            val lastPt = curve.last()
                            drawCircle(
                                color = accent,
                                radius = if (isSelected) 4.dp.toPx() else 3.dp.toPx(),
                                center = Offset(plotW, valToY(lastPt.equityPct))
                            )
                        }
                    }
                }
            }

            // 3-Column Comparison Cards (equal height, tap to switch active strategy)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                comparisons.forEach { item ->
                    val accent = profileAccent(item.profile)
                    val isSelected = item.profile == selectedStrategy
                    val hasTrades = item.metrics.totalTrades > 0
                    Surface(
                        color = if (isSelected) ElevatedNavy else SubtleSurface,
                        shape = MaterialTheme.shapes.medium,
                        border = if (isSelected) BorderStroke(1.25.dp, accent.copy(alpha = 0.7f)) else null,
                        modifier = Modifier
                            .weight(1f)
                            .clip(MaterialTheme.shapes.medium)
                            .clickable {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectStrategy(item.profile)
                            }
                            .testTag("compare_profile_card_${item.profile.name}")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = item.profile.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = accent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                if (item.isBestStrategy) {
                                    Icon(
                                        imageVector = Icons.Rounded.EmojiEvents,
                                        contentDescription = "Strategi Terbaik",
                                        tint = WarmAmber,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }

                            if (hasTrades) {
                                Text(
                                    text = "WR ${String.format(Locale.US, "%.0f%%", item.metrics.winRatePct)}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextPrimary,
                                    maxLines = 1
                                )
                                Text(
                                    text = BeiPricing.formatPercent(item.metrics.cumulativeReturnPct),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (item.metrics.cumulativeReturnPct >= 0.0) EmeraldBullish else CoralBearish,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "PF ${BeiPricing.formatDecimal(item.metrics.profitFactor)} • ${item.metrics.totalTrades}T",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Text(
                                    text = "Belum diuji",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted,
                                    modifier = Modifier.padding(vertical = 12.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
