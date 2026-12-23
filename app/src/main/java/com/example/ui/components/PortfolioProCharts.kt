package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ShowChart
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.RealizedTradeEntity
import com.example.domain.BeiPricing
import com.example.domain.InverseVolAllocation
import com.example.domain.PortfolioRiskAnalytics
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Convenience container composing all three institutional portfolio risk charts
 * directly from a [PortfolioRiskAnalytics] snapshot.
 */
@Composable
fun PortfolioProChartsSection(
    riskAnalytics: PortfolioRiskAnalytics,
    modifier: Modifier = Modifier,
    hideBalance: Boolean = false
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        EquityBenchmarkChart(
            portfolioCurve = riskAnalytics.equityCurvePortfolio,
            ihsgCurve = riskAnalytics.equityCurveIhsg
        )
        CorrelationHeatmapGrid(
            tickers = riskAnalytics.correlationTickers,
            matrix = riskAnalytics.correlationMatrix
        )
        InverseVolWeightBars(
            allocations = riskAnalytics.targetInvVolWeights,
            hideBalance = hideBalance
        )
    }
}

/**
 * Dual-line Canvas chart comparing Portfolio equity curve against IHSG benchmark,
 * with crossover-aware alpha shading (emerald when outperforming, coral when underperforming),
 * interactive scrub crosshair, and live percentage legend.
 */
@Composable
fun EquityBenchmarkChart(
    portfolioCurve: List<Double>,
    ihsgCurve: List<Double>,
    modifier: Modifier = Modifier
) {
    val colors = LocalTerminalColors.current
    val haptic = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val rightAxisPx = with(density) { 48.dp.toPx() }

    val portPctSeries = remember(portfolioCurve) { normalizeToReturnPct(portfolioCurve) }
    val ihsgPctSeries = remember(ihsgCurve) { normalizeToReturnPct(ihsgCurve) }
    val hasBenchmark = ihsgPctSeries.size >= 2
    val pointCount = when {
        portPctSeries.size < 2 -> 0
        hasBenchmark -> min(portPctSeries.size, ihsgPctSeries.size)
        else -> portPctSeries.size
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_equity_benchmark_chart"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (pointCount < 2) {
                Row(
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
                        text = "Kurva Ekuitas vs IHSG",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                }
                Text(
                    text = "Data historis belum cukup untuk membandingkan kurva ekuitas portofolio dengan IHSG.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                return@Column
            }

            val alignedPort = remember(portPctSeries, pointCount) { portPctSeries.takeLast(pointCount) }
            val alignedIhsg = remember(ihsgPctSeries, pointCount, hasBenchmark) {
                if (hasBenchmark) ihsgPctSeries.takeLast(pointCount) else List(pointCount) { 0.0 }
            }

            var selectedIdx by remember(alignedPort, alignedIhsg) { mutableStateOf<Int?>(null) }
            val activeIdx = (selectedIdx ?: (pointCount - 1)).coerceIn(0, pointCount - 1)
            val activePortPct = alignedPort[activeIdx]
            val activeIhsgPct = alignedIhsg[activeIdx]
            val activeAlphaPct = activePortPct - activeIhsgPct
            val alphaPositive = activeAlphaPct >= 0.0
            val alphaColor = if (alphaPositive) EmeraldBullish else CoralBearish
            val alphaBg = if (alphaPositive) EmeraldSurface else CoralSurface

            // Header + Alpha Pill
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
                        text = "Kurva Ekuitas vs IHSG",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = alphaBg,
                    shape = CircleShape
                ) {
                    Text(
                        text = "Alpha ${BeiPricing.formatPercent(activeAlphaPct)}",
                        style = MonoLabelSmallStyle,
                        fontWeight = FontWeight.Bold,
                        color = alphaColor,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            // Percentage Legend Strip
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
                    LegendMetricItem(
                        dotColor = ElectricCyan,
                        label = "Portofolio",
                        value = BeiPricing.formatPercent(activePortPct),
                        valueColor = if (activePortPct >= 0.0) EmeraldBullish else CoralBearish
                    )
                    LegendMetricItem(
                        dotColor = WarmAmber,
                        label = "IHSG",
                        value = if (hasBenchmark) BeiPricing.formatPercent(activeIhsgPct) else "n/a",
                        valueColor = TextPrimary
                    )
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = if (selectedIdx == null) "Terkini" else "Hari #${activeIdx + 1}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        Text(
                            text = "${pointCount - 1} hari bursa",
                            style = MonoLabelSmallStyle,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Interactive Dual-Line Canvas with Crossover-Aware Alpha Shading
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(SubtleSurface)
                    .pointerInput(alignedPort, alignedIhsg, rightAxisPx) {
                        detectTapGestures { offset ->
                            val plotW = (size.width - rightAxisPx).coerceAtLeast(1f)
                            val frac = (offset.x / plotW).coerceIn(0f, 1f)
                            val idx = (frac * (pointCount - 1)).toInt().coerceIn(0, pointCount - 1)
                            selectedIdx = if (selectedIdx == idx) null else idx
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                    }
                    .pointerInput(alignedPort, alignedIhsg, rightAxisPx) {
                        detectHorizontalDragGestures(
                            onHorizontalDrag = { change, _ ->
                                val plotW = (size.width - rightAxisPx).coerceAtLeast(1f)
                                val frac = (change.position.x / plotW).coerceIn(0f, 1f)
                                val idx = (frac * (pointCount - 1)).toInt().coerceIn(0, pointCount - 1)
                                if (selectedIdx != idx) {
                                    selectedIdx = idx
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                            }
                        )
                    }
            ) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .padding(horizontal = 8.dp, vertical = 12.dp)
                        .drawWithCache {
                            val plotW = (size.width - rightAxisPx).coerceAtLeast(1f)
                            val plotH = size.height

                            val allVals = if (hasBenchmark) alignedPort + alignedIhsg else alignedPort
                            val rawMin = min(0.0, allVals.minOrNull() ?: 0.0)
                            val rawMax = max(0.0, allVals.maxOrNull() ?: 0.0)
                            val span = (rawMax - rawMin).coerceAtLeast(2.0)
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
                                fontWeight = FontWeight.Medium,
                                color = colors.textMuted
                            )
                            val gridStrokePx = 0.75.dp.toPx()
                            val labelPadPx = 4.dp.toPx()
                            val zeroStrokePx = 1.dp.toPx()
                            val zeroDash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f)
                            val crosshairDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)

                            val gridEntries = (0..2).map { step ->
                                val frac = step / 2f
                                val y = plotH * frac
                                val v = maxVal - totalSpan * frac
                                val label = String.format(Locale.US, "%+.1f%%", v)
                                val measured = textMeasurer.measure(label, style = axisStyle)
                                val ly = (y - measured.size.height / 2f)
                                    .coerceIn(0f, (plotH - measured.size.height).coerceAtLeast(0f))
                                Triple(y, measured, ly)
                            }

                            val zeroY = valToY(0.0)
                            val stepX = plotW / max(1, pointCount - 1).toFloat()

                            // Cache crossover-aware alpha shading in two reusable Paths
                            val alphaPosPath = Path()
                            val alphaNegPath = Path()
                            if (hasBenchmark) {
                                for (i in 0 until pointCount - 1) {
                                    val x0 = i * stepX
                                    val x1 = (i + 1) * stepX
                                    val p0 = alignedPort[i]
                                    val p1 = alignedPort[i + 1]
                                    val b0 = alignedIhsg[i]
                                    val b1 = alignedIhsg[i + 1]
                                    val d0 = p0 - b0
                                    val d1 = p1 - b1

                                    val py0 = valToY(p0)
                                    val py1 = valToY(p1)
                                    val by0 = valToY(b0)
                                    val by1 = valToY(b1)

                                    if ((d0 >= 0.0 && d1 >= 0.0) || (d0 <= 0.0 && d1 <= 0.0)) {
                                        val target = if ((d0 + d1) >= 0.0) alphaPosPath else alphaNegPath
                                        target.moveTo(x0, py0)
                                        target.lineTo(x1, py1)
                                        target.lineTo(x1, by1)
                                        target.lineTo(x0, by0)
                                        target.close()
                                    } else {
                                        val denom = (d0 - d1)
                                        val t = if (abs(denom) > 1e-9) (d0 / denom).toFloat().coerceIn(0f, 1f) else 0.5f
                                        val cx = x0 + (x1 - x0) * t
                                        val cy = py0 + (py1 - py0) * t

                                        val firstTarget = if (d0 >= 0.0) alphaPosPath else alphaNegPath
                                        firstTarget.moveTo(x0, py0)
                                        firstTarget.lineTo(cx, cy)
                                        firstTarget.lineTo(x0, by0)
                                        firstTarget.close()

                                        val secondTarget = if (d1 >= 0.0) alphaPosPath else alphaNegPath
                                        secondTarget.moveTo(cx, cy)
                                        secondTarget.lineTo(x1, py1)
                                        secondTarget.lineTo(x1, by1)
                                        secondTarget.close()
                                    }
                                }
                            }

                            val ihsgPath = if (hasBenchmark) {
                                Path().apply {
                                    alignedIhsg.forEachIndexed { idx, v ->
                                        val x = idx * stepX
                                        val y = valToY(v)
                                        if (idx == 0) moveTo(x, y) else lineTo(x, y)
                                    }
                                }
                            } else null
                            val ihsgStroke = Stroke(
                                width = 1.75.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()), 0f)
                            )

                            val portPath = Path().apply {
                                alignedPort.forEachIndexed { idx, v ->
                                    val x = idx * stepX
                                    val y = valToY(v)
                                    if (idx == 0) moveTo(x, y) else lineTo(x, y)
                                }
                            }
                            val portStroke = Stroke(
                                width = 2.4.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )

                            val gridColor = colors.hairlineBorder.copy(alpha = 0.5f)
                            val zeroColor = colors.textMuted.copy(alpha = 0.55f)
                            val posShadeColor = colors.emeraldBullish.copy(alpha = 0.22f)
                            val negShadeColor = colors.coralBearish.copy(alpha = 0.20f)
                            val ihsgColor = colors.warmAmber.copy(alpha = 0.85f)
                            val crosshairColor = colors.textPrimary.copy(alpha = 0.45f)
                            val haloColor = colors.electricCyan.copy(alpha = 0.25f)
                            val benchDotRadius = 3.2.dp.toPx()
                            val haloRadius = 7.dp.toPx()
                            val portDotRadius = 3.8.dp.toPx()

                            onDrawBehind {
                                // Horizontal gridlines & right Y-axis labels
                                gridEntries.forEach { (y, measured, ly) ->
                                    drawLine(
                                        color = gridColor,
                                        start = Offset(0f, y),
                                        end = Offset(plotW, y),
                                        strokeWidth = gridStrokePx
                                    )
                                    drawText(measured, topLeft = Offset(plotW + labelPadPx, ly))
                                }

                                // Zero return baseline
                                drawLine(
                                    color = zeroColor,
                                    start = Offset(0f, zeroY),
                                    end = Offset(plotW, zeroY),
                                    strokeWidth = zeroStrokePx,
                                    pathEffect = zeroDash
                                )

                                // Alpha shading between Portfolio and IHSG
                                if (hasBenchmark) {
                                    drawPath(path = alphaPosPath, color = posShadeColor)
                                    drawPath(path = alphaNegPath, color = negShadeColor)
                                }

                                // IHSG benchmark line (dashed warm amber)
                                if (ihsgPath != null) {
                                    drawPath(path = ihsgPath, color = ihsgColor, style = ihsgStroke)
                                }

                                // Portfolio line (solid electric cyan)
                                drawPath(path = portPath, color = colors.electricCyan, style = portStroke)

                                // Active point markers + scrub crosshair (state read deferred to draw phase)
                                val drawSelectedIdx = selectedIdx
                                val drawActiveIdx = (drawSelectedIdx ?: (pointCount - 1)).coerceIn(0, pointCount - 1)
                                val ax = drawActiveIdx * stepX
                                val apy = valToY(alignedPort.getOrElse(drawActiveIdx) { 0.0 })
                                if (drawSelectedIdx != null) {
                                    drawLine(
                                        color = crosshairColor,
                                        start = Offset(ax, 0f),
                                        end = Offset(ax, plotH),
                                        strokeWidth = zeroStrokePx,
                                        pathEffect = crosshairDash
                                    )
                                }
                                if (hasBenchmark) {
                                    val aby = valToY(alignedIhsg.getOrElse(drawActiveIdx) { 0.0 })
                                    drawCircle(
                                        color = colors.warmAmber,
                                        radius = benchDotRadius,
                                        center = Offset(ax, aby)
                                    )
                                }
                                drawCircle(
                                    color = haloColor,
                                    radius = haloRadius,
                                    center = Offset(ax, apy)
                                )
                                drawCircle(
                                    color = colors.electricCyan,
                                    radius = portDotRadius,
                                    center = Offset(ax, apy)
                                )
                            }
                        }
                )
            }

            // Shading footer legend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ShadingLegendDot(color = EmeraldBullish, label = "Alpha +")
                    ShadingLegendDot(color = CoralBearish, label = "Alpha -")
                }
                Text(
                    text = if (selectedIdx == null) "Geser grafik untuk inspeksi" else "Ketuk lagi untuk reset",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        }
    }
}

/**
 * Color-coded NxN pairwise correlation heatmap grid for active portfolio tickers:
 * - Emerald (< 0.30): low correlation / healthy diversification
 * - Amber (0.30..0.65): moderate co-movement
 * - Coral (> 0.65): high concentration risk
 */
@Composable
fun CorrelationHeatmapGrid(
    tickers: List<String>,
    matrix: List<List<Double>>,
    modifier: Modifier = Modifier
) {
    val colors = LocalTerminalColors.current
    val haptic = LocalHapticFeedback.current
    var selectedPair by remember(tickers, matrix) { mutableStateOf<Pair<Int, Int>?>(null) }

    // Compute average off-diagonal correlation for quick portfolio diversification readout
    val avgOffDiag = remember(tickers, matrix) {
        if (tickers.size < 2) null
        else {
            var sum = 0.0
            var count = 0
            for (i in tickers.indices) {
                for (j in i + 1 until tickers.size) {
                    val v = matrix.getOrNull(i)?.getOrNull(j)
                    if (v != null && v.isFinite()) {
                        sum += v.coerceIn(-1.0, 1.0)
                        count++
                    }
                }
            }
            if (count > 0) sum / count else null
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_correlation_heatmap"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder)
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
                        imageVector = Icons.Rounded.GridOn,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Heatmap Korelasi Portofolio",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (avgOffDiag != null) {
                    val (badgeFg, badgeBg) = correlationColors(avgOffDiag, colors)
                    Surface(color = badgeBg, shape = CircleShape) {
                        Text(
                            text = "Avg ${String.format(Locale.US, "%.2f", avgOffDiag)}",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = badgeFg,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (tickers.size < 2 || matrix.isEmpty()) {
                Text(
                    text = "Minimal 2 posisi aktif diperlukan untuk menampilkan matriks korelasi NxN.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                return@Column
            }

            val cellWidth = if (tickers.size <= 4) 62.dp else 54.dp
            val rowLabelWidth = 54.dp

            // Scrollable NxN Grid
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Column Headers
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(modifier = Modifier.width(rowLabelWidth))
                    tickers.forEach { colTicker ->
                        Text(
                            text = colTicker.removeSuffix(".JK").take(5),
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(cellWidth)
                        )
                    }
                }

                // Data Rows
                tickers.forEachIndexed { rowIdx, rowTicker ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = rowTicker.removeSuffix(".JK").take(5),
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.width(rowLabelWidth)
                        )

                        tickers.forEachIndexed { colIdx, _ ->
                            val isDiag = rowIdx == colIdx
                            val rawVal = matrix.getOrNull(rowIdx)?.getOrNull(colIdx)
                                ?: if (isDiag) 1.0 else 0.0
                            val corr = if (rawVal.isFinite()) rawVal.coerceIn(-1.0, 1.0) else 0.0
                            val isSelected = selectedPair == (rowIdx to colIdx)

                            val (fgColor, bgColor) = if (isDiag) {
                                colors.textMuted to colors.elevatedNavy
                            } else {
                                correlationColors(corr, colors)
                            }

                            Box(
                                modifier = Modifier
                                    .width(cellWidth)
                                    .height(38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(bgColor)
                                    .then(
                                        if (isSelected) {
                                            Modifier.border(1.5.dp, colors.electricCyan, RoundedCornerShape(8.dp))
                                        } else {
                                            Modifier.border(0.5.dp, colors.hairlineBorder.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                                        }
                                    )
                                    .clickable {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        selectedPair = if (isSelected) null else (rowIdx to colIdx)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%.2f", corr),
                                    style = MonoLabelSmallStyle,
                                    fontWeight = if (isDiag) FontWeight.Normal else FontWeight.Bold,
                                    color = fgColor
                                )
                            }
                        }
                    }
                }
            }

            // Selected pair detail callout
            selectedPair?.let { (r, c) ->
                val t1 = tickers.getOrNull(r).orEmpty()
                val t2 = tickers.getOrNull(c).orEmpty()
                val rawVal = matrix.getOrNull(r)?.getOrNull(c) ?: if (r == c) 1.0 else 0.0
                val corr = if (rawVal.isFinite()) rawVal.coerceIn(-1.0, 1.0) else 0.0
                val riskLabel = when {
                    r == c -> "Identitas (Aset Sama)"
                    corr < 0.30 -> "Diversifikasi Baik (< 0.30)"
                    corr <= 0.65 -> "Korelasi Sedang (0.30–0.65)"
                    else -> "Risiko Terkonsentrasi (> 0.65)"
                }
                val (fg, _) = if (r == c) colors.textSecondary to colors.elevatedNavy else correlationColors(corr, colors)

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
                        Text(
                            text = "${t1.removeSuffix(".JK")} × ${t2.removeSuffix(".JK")}",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Text(
                            text = "${String.format(Locale.US, "%+.2f", corr)} • $riskLabel",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = fg
                        )
                    }
                }
            }

            // Threshold Legend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ShadingLegendDot(color = EmeraldBullish, label = "< 0.30 Rendah")
                ShadingLegendDot(color = WarmAmber, label = "0.30–0.65 Sedang")
                ShadingLegendDot(color = CoralBearish, label = "> 0.65 Tinggi")
            }
        }
    }
}

/**
 * Horizontal inverse-volatility target weight bars with recommended BEI lots,
 * annualized volatility callouts, sector tags, and IDR allocation summary.
 */
@Composable
fun InverseVolWeightBars(
    allocations: List<InverseVolAllocation>,
    modifier: Modifier = Modifier,
    hideBalance: Boolean = false
) {
    val colors = LocalTerminalColors.current
    val sorted = remember(allocations) { allocations.sortedByDescending { it.targetWeightPct } }
    val totalLots = remember(sorted) { sorted.sumOf { it.recommendedLots } }
    val totalAllocIdr = remember(sorted) { sorted.sumOf { it.allocationIdr } }
    val maxWeight = remember(sorted) {
        max(sorted.maxOfOrNull { it.targetWeightPct } ?: 25.0, 25.0)
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("portfolio_inv_vol_weight_bars"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder)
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
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Balance,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Bobot Inverse-Volatility",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (sorted.isNotEmpty()) {
                    Surface(color = CyanMuted, shape = CircleShape) {
                        Text(
                            text = "$totalLots lot",
                            style = MonoLabelSmallStyle,
                            fontWeight = FontWeight.Bold,
                            color = ElectricCyan,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            if (sorted.isEmpty()) {
                Text(
                    text = "Belum ada target alokasi Inverse-Volatility untuk posisi portofolio saat ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
                return@Column
            }

            sorted.forEach { alloc ->
                val volColor = when {
                    alloc.annualizedVolPct <= 25.0 -> colors.emeraldBullish
                    alloc.annualizedVolPct <= 40.0 -> colors.electricCyan
                    else -> colors.warmAmber
                }
                val volBg = when {
                    alloc.annualizedVolPct <= 25.0 -> colors.emeraldSurface
                    alloc.annualizedVolPct <= 40.0 -> colors.cyanMuted
                    else -> colors.amberSurface
                }
                val barFraction = (alloc.targetWeightPct / maxWeight).toFloat().coerceIn(0.04f, 1f)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(SubtleSurface)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Row 1: Ticker + Sector pill | Weight % + Lot callout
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
                            Text(
                                text = alloc.ticker.removeSuffix(".JK"),
                                style = MaterialTheme.typography.labelLarge,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary,
                                maxLines = 1
                            )
                            Surface(
                                color = ElevatedNavy,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = alloc.sector.labelId,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .widthIn(max = 120.dp)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = String.format(Locale.US, "%.1f%%", alloc.targetWeightPct),
                                style = MonoLabelSmallStyle,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan
                            )
                            Surface(
                                color = volBg,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "${alloc.recommendedLots} lot",
                                    style = MonoLabelSmallStyle,
                                    fontWeight = FontWeight.Bold,
                                    color = volColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }

                    // Row 2: Visual horizontal weight bar
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(ElevatedNavy)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(barFraction)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            volColor.copy(alpha = 0.72f),
                                            volColor
                                        )
                                    )
                                )
                        )
                    }

                    // Row 3: Volatility & IDR allocation callouts
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Vol ${String.format(Locale.US, "%.1f%%", alloc.annualizedVolPct)}/thn",
                            style = MonoLabelSmallStyle,
                            color = volColor
                        )
                        Text(
                            text = if (hideBalance) "Rp ••••••" else BeiPricing.formatIdr(alloc.allocationIdr),
                            style = MonoLabelSmallStyle,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Total Allocation Footer
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Total Alokasi Target (${sorted.size} emiten)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Text(
                    text = if (hideBalance) "Rp ••••••" else BeiPricing.formatIdr(totalAllocIdr),
                    style = MonoLabelSmallStyle,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            }
        }
    }
}

/**
 * Exports realized trade journal entries to RFC 4180 compliant CSV format
 * with deterministic US-locale decimal formatting.
 */
fun exportJournalToCsv(trades: List<RealizedTradeEntity>): String {
    val header = listOf(
        "id",
        "ticker",
        "name",
        "is_syariah",
        "lots",
        "entry_price",
        "exit_price",
        "buy_cost_idr",
        "sell_proceeds_net_idr",
        "realized_pnl_idr",
        "realized_pnl_pct",
        "buy_date_wib",
        "sell_date_wib",
        "signal_price",
        "slippage_pct",
        "mae_pct",
        "mfe_pct",
        "r_multiple",
        "alpha_vs_ihsg_pct",
        "initial_stop_loss",
        "thesis_summary",
        "notes"
    ).joinToString(",")

    val sb = StringBuilder()
    sb.append(header).append('\n')

    for (t in trades) {
        val row = listOf(
            t.id.toString(),
            escapeCsvField(t.ticker),
            escapeCsvField(t.name),
            t.isSyariah.toString(),
            t.lots.toString(),
            formatCsvDouble(t.entryPrice),
            formatCsvDouble(t.exitPrice),
            formatCsvDouble(t.buyCostIdr),
            formatCsvDouble(t.sellProceedsNetIdr),
            formatCsvDouble(t.realizedPnlIdr),
            formatCsvDouble(t.realizedPnlPct),
            escapeCsvField(t.buyDateWib),
            escapeCsvField(t.sellDateWib),
            formatCsvDouble(t.signalPrice),
            formatCsvDouble(t.slippagePct),
            formatCsvDouble(t.maePct),
            formatCsvDouble(t.mfePct),
            formatCsvDouble(t.rMultiple),
            formatCsvDouble(t.alphaVsIhsgPct),
            formatCsvDouble(t.initialStopLoss),
            escapeCsvField(t.thesisSummary),
            escapeCsvField(t.notes)
        ).joinToString(",")
        sb.append(row).append('\n')
    }
    return sb.toString()
}

// --- Internal Helpers ---

private fun normalizeToReturnPct(curve: List<Double>): List<Double> {
    if (curve.isEmpty()) return emptyList()
    val first = curve.first()
    if (!first.isFinite()) return curve.map { if (it.isFinite()) it else 0.0 }
    return if (abs(first) > 1e-9) {
        curve.map { v ->
            if (v.isFinite()) ((v / first) - 1.0) * 100.0 else 0.0
        }
    } else {
        curve.map { v -> if (v.isFinite()) v else 0.0 }
    }
}

private fun correlationColors(
    corr: Double,
    colors: com.example.ui.theme.TerminalColors
): Pair<Color, Color> = when {
    corr < 0.30 -> colors.emeraldBullish to colors.emeraldSurface
    corr <= 0.65 -> colors.warmAmber to colors.amberSurface
    else -> colors.coralBearish to colors.coralSurface
}

@Composable
private fun LegendMetricItem(
    dotColor: Color,
    label: String,
    value: String,
    valueColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = TextMuted
            )
        }
        Text(
            text = value,
            style = MonoLabelSmallStyle,
            fontWeight = FontWeight.Bold,
            color = valueColor
        )
    }
}

@Composable
private fun ShadingLegendDot(
    color: Color,
    label: String
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = TextMuted
        )
    }
}

private fun formatCsvDouble(value: Double?): String {
    if (value == null || !value.isFinite()) return ""
    return String.format(Locale.US, "%.4f", value)
}

private fun escapeCsvField(raw: String): String {
    val needsQuoting = raw.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
    if (!needsQuoting) return raw
    return "\"${raw.replace("\"", "\"\"")}\""
}
