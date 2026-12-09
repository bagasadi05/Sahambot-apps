package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.remote.CandleDto
import com.example.data.remote.LevelsDto
import com.example.domain.BeiPricing
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.TerminalColors
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.VioletPoc
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.ChartOverlays
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

private val ProRightAxisWidth = 56.dp
private val RangePresets = listOf(30, 60, 120)
private const val AsyncSeriesThreshold = 120

private val MonoValueStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 11.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum"
)

private val MonoLabelStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 10.5.sp,
    fontWeight = FontWeight.Normal,
    fontFeatureSettings = "tnum"
)

private val MonoScrubBadgeStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 11.sp,
    fontWeight = FontWeight.Bold
)

private val MonoDateStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 11.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum"
)

private val MonoLegendStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 11.sp,
    fontWeight = FontWeight.Medium
)

private val MonoPanelTitleStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 11.sp,
    fontWeight = FontWeight.Bold
)

private val MonoPanelMetricStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontSize = 11.sp,
    fontWeight = FontWeight.SemiBold,
    fontFeatureSettings = "tnum"
)

@Immutable
private data class ProChartPoint(
    val timestamp: String,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long,
    val sma20: Double?,
    val sma50: Double?,
    val sma200: Double?,
    val bbUpper: Double?,
    val bbMiddle: Double?,
    val bbLower: Double?,
    val volMa20: Double?,
    val cmf20: Double?,
    val rsi14: Double?,
    val stochRsiK: Double?,
    val stochRsiD: Double?,
    val macd: Double?,
    val macdSignal: Double?,
    val macdHist: Double?
)

@Immutable
private data class ProChartWindowData(
    val window: List<ProChartPoint>,
    val startIndex: Int,
    val rawPriceMin: Double,
    val rawPriceMax: Double,
    val maxVolRaw: Double,
    val maxVolLabel: String,
    val maxAbsCmf: Double,
    val macdMaxAbs: Double,
    val bbValidIndices: IntArray,
    val histExpanding: BooleanArray,
    val xAxisDates: List<String>
)

private enum class ProLevelKind { ENTRY, SL, TP1, CHAND }

@Immutable
private data class ProLevelSpec(
    val price: Double,
    val tag: String,
    val labelText: String,
    val kind: ProLevelKind
)

@Immutable
private data class ProPriceBounds(
    val minPrice: Double,
    val maxPrice: Double,
    val priceSpan: Double,
    val gridPriceLabels: List<String>,
    val activeLevels: List<ProLevelSpec>
)

private class CachedLevelRender(
    val y: Float,
    val color: Color,
    val dash: PathEffect,
    val measured: TextLayoutResult,
    val boxLeft: Float,
    val boxTop: Float,
    val boxW: Float,
    val boxH: Float,
    val textLeft: Float,
    val textTop: Float
)

/**
 * Institutional-grade 4-Panel Interactive Native Jetpack Compose Technical Chart:
 * 1) Candlestick + SMA20/50/200 + Bollinger Bands + horizontal Entry/SL/TP1/Chandelier lines
 * 2) Volume bars (emerald/coral) + CMF(20) & Volume MA(20) overlay lines
 * 3) RSI(14) + StochRSI %K/%D with 30/70 guide lines
 * 4) MACD(12,26,9) + Signal + colored histogram
 *
 * Supports synchronized tap/drag crosshair scrubbing across all 4 panels, crisp OHLCV + indicator
 * readout strip above the chart, and 30D / 60D / 120D visible-window range selection.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FourPanelProChart(
    candles: List<CandleDto>,
    levels: LevelsDto? = null,
    modifier: Modifier = Modifier,
    initialRangeDays: Int = 60,
    initialShowAdvancedPanels: Boolean = false,
    overlays: ChartOverlays = ChartOverlays(),
    onUpdateOverlays: ((ChartOverlays) -> Unit)? = null
) {
    val colors = LocalTerminalColors.current
    val haptic = LocalHapticFeedback.current
    val textMeasurer = rememberTextMeasurer(cacheSize = 128)
    val density = LocalDensity.current
    val rightAxisWidthPx = with(density) { ProRightAxisWidth.toPx() }

    val syncSeries = remember(candles) {
        if (candles.size <= AsyncSeriesThreshold) buildProChartSeries(candles) else null
    }
    val asyncSeries by produceState<List<ProChartPoint>?>(
        initialValue = null,
        key1 = candles
    ) {
        value = if (candles.size > AsyncSeriesThreshold) {
            withContext(Dispatchers.Default) {
                buildProChartSeries(candles)
            }
        } else {
            null
        }
    }
    val series = syncSeries ?: asyncSeries

    if (series == null) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .testTag("four_panel_pro_chart_loading"),
            color = SlateSurface,
            shape = RoundedCornerShape(16.dp),
            border = null
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "4-Panel Pro Chart",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = ElectricCyan
                )
            }
        }
        return
    }

    if (series.isEmpty()) {
        Surface(
            modifier = modifier
                .fillMaxWidth()
                .testTag("four_panel_pro_chart_empty"),
            color = SlateSurface,
            shape = RoundedCornerShape(16.dp),
            border = null
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "4-Panel Pro Chart",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
                Text(
                    text = "Data histori candlestick belum tersedia untuk menampilkan indikator teknikal.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted
                )
            }
        }
        return
    }

    val normalizedInitial = if (initialRangeDays in RangePresets) initialRangeDays else 60
    var selectedRangeDays by remember(series.size, normalizedInitial) {
        mutableIntStateOf(normalizedInitial)
    }

    // All window slicing, indicator bounds, Bollinger valid indices, and X-axis labels are
    // strictly memoized on (candles, selectedRangeDays, active overlays) so scrub/tap frames do zero array work.
    val windowData = remember(
        series,
        selectedRangeDays,
        overlays.showSma20,
        overlays.showSma50,
        overlays.showSma200,
        overlays.showBollinger
    ) {
        buildProChartWindowData(
            series = series,
            selectedRangeDays = selectedRangeDays,
            overlays = overlays
        )
    }

    val priceBounds = remember(windowData, levels, overlays.showTradeLevels) {
        buildProPriceBounds(
            windowData = windowData,
            levels = levels,
            showTradeLevels = overlays.showTradeLevels
        )
    }

    // State holder kept un-read in this root scope so pointer scrubbing only invalidates
    // lightweight Draw-phase overlays and isolated readout strips without recomposing canvases.
    val selectedBarIdxState = remember(series, selectedRangeDays) {
        mutableStateOf<Int?>(null)
    }
    val selectedIdxProvider = remember(selectedBarIdxState) {
        { selectedBarIdxState.value }
    }

    val onTapPanel = remember(windowData, rightAxisWidthPx, selectedBarIdxState, haptic) {
        { xPos: Float, canvasWidth: Int ->
            val count = windowData.window.size
            if (count > 0 && canvasWidth > 0) {
                val plotW = (canvasWidth - rightAxisWidthPx).coerceAtLeast(1f)
                val idx = ((xPos / plotW) * count).toInt().coerceIn(0, count - 1)
                selectedBarIdxState.value = if (selectedBarIdxState.value == idx) null else idx
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    val onScrubPanel = remember(windowData, rightAxisWidthPx, selectedBarIdxState, haptic) {
        { xPos: Float, canvasWidth: Int ->
            val count = windowData.window.size
            if (count > 0 && canvasWidth > 0) {
                val plotW = (canvasWidth - rightAxisWidthPx).coerceAtLeast(1f)
                val idx = ((xPos / plotW) * count).toInt().coerceIn(0, count - 1)
                if (selectedBarIdxState.value != idx) {
                    selectedBarIdxState.value = idx
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            }
        }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("four_panel_pro_chart"),
        color = SlateSurface,
        shape = RoundedCornerShape(16.dp),
        border = null
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            var showAdvancedPanels by rememberSaveable(initialShowAdvancedPanels) {
                mutableStateOf(initialShowAdvancedPanels)
            }

            // Top Toolbar: Robinhood Legend Progressive Disclosure (Simple Price vs Pro Indikator)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = if (showAdvancedPanels) "Pro Chart (4-Panel)" else "Grafik Harga",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    ProChartSubtitle(selectedIdxProvider = selectedIdxProvider)
                }

                // Segmented 30D / 60D / 120D Window Selector
                Surface(
                    color = ObsidianBg,
                    shape = RoundedCornerShape(10.dp),
                    border = null
                ) {
                    Row(
                        modifier = Modifier.padding(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RangePresets.forEach { days ->
                            val isSelected = selectedRangeDays == days
                            Surface(
                                color = if (isSelected) ElevatedNavy else Color.Transparent,
                                shape = RoundedCornerShape(8.dp),
                                border = if (isSelected) {
                                    BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.65f))
                                } else {
                                    null
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        if (selectedRangeDays != days) {
                                            selectedRangeDays = days
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                    }
                                    .testTag("pro_chart_range_${days}d")
                            ) {
                                Text(
                                    text = "${days}D",
                                    style = TextStyle(
                                        fontFamily = JetBrainsMonoFontFamily,
                                        fontSize = 11.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = if (isSelected) ElectricCyan else TextMuted,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Crisp OHLCV + Indicator Readout Strip (isolated recomposition scope)
            ProReadoutStripSection(
                series = series,
                windowData = windowData,
                selectedIdxProvider = selectedIdxProvider
            )

            // Robinhood Legend Progressive Disclosure Pill: Clean Price vs Pro Indikator
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (showAdvancedPanels) "Vol • RSI • MACD aktif" else "Tampilan bersih • ketuk Pro untuk indikator",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    onClick = {
                        showAdvancedPanels = !showAdvancedPanels
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    },
                    color = if (showAdvancedPanels) ElectricCyan else ElevatedNavy,
                    shape = CircleShape,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("pro_chart_toggle_advanced")
                ) {
                    Text(
                        text = if (showAdvancedPanels) "Pro Aktif" else "+ Indikator Pro",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (showAdvancedPanels) {
                            if (LocalTerminalColors.current.isDark) ObsidianBg else Color.White
                        } else {
                            TextPrimary
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            // Unified Clean Chart Frame (borderless tonal surface)
            Surface(
                color = ObsidianBg,
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // PANEL 1 HEADER: Interactive Overlay Toggles (or Read-Only Legend) + Trade Levels
                    FlowRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onUpdateOverlays != null) {
                            OverlayToggleChip(
                                label = "SMA20",
                                color = ElectricCyan,
                                selected = overlays.showSma20,
                                tag = "pro_chart_overlay_sma20",
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateOverlays(overlays.copy(showSma20 = !overlays.showSma20))
                                }
                            )
                            OverlayToggleChip(
                                label = "SMA50",
                                color = WarmAmber,
                                selected = overlays.showSma50,
                                tag = "pro_chart_overlay_sma50",
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateOverlays(overlays.copy(showSma50 = !overlays.showSma50))
                                }
                            )
                            OverlayToggleChip(
                                label = "SMA200",
                                color = TextSecondary,
                                selected = overlays.showSma200,
                                tag = "pro_chart_overlay_sma200",
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateOverlays(overlays.copy(showSma200 = !overlays.showSma200))
                                }
                            )
                            OverlayToggleChip(
                                label = "BB(20,2)",
                                color = VioletPoc,
                                selected = overlays.showBollinger,
                                tag = "pro_chart_overlay_bb",
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onUpdateOverlays(overlays.copy(showBollinger = !overlays.showBollinger))
                                }
                            )
                            if (levels != null) {
                                OverlayToggleChip(
                                    label = "Level",
                                    color = EmeraldBullish,
                                    selected = overlays.showTradeLevels,
                                    tag = "pro_chart_overlay_levels",
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onUpdateOverlays(overlays.copy(showTradeLevels = !overlays.showTradeLevels))
                                    }
                                )
                            }
                        } else {
                            if (overlays.showSma20) LegendToken("SMA20", ElectricCyan)
                            if (overlays.showSma50) LegendToken("SMA50", WarmAmber)
                            if (overlays.showSma200) LegendToken("SMA200", TextSecondary)
                            if (overlays.showBollinger) LegendToken("BB(20,2)", VioletPoc)
                        }
                        if (overlays.showTradeLevels) {
                            if (levels?.entryPullbackMa20 != null) LegendToken("ENT", ElectricCyan)
                            if (levels?.sl1xAtr != null) LegendToken("SL", CoralBearish)
                            if (levels?.tp1 != null) LegendToken("TP1", EmeraldBullish)
                            if (levels?.trailingStopChandelier != null) LegendToken("CHAND", WarmAmber)
                        }
                    }

                    // PANEL 1: Candlestick + SMA20/50/200 + Bollinger Bands + Entry/SL/TP1/Chandelier
                    ProPricePanelCanvas(
                        windowData = windowData,
                        priceBounds = priceBounds,
                        overlays = overlays,
                        selectedIdxProvider = selectedIdxProvider,
                        rightAxisWidthPx = rightAxisWidthPx,
                        textMeasurer = textMeasurer,
                        colors = colors,
                        onTapPanel = onTapPanel,
                        onScrubPanel = onScrubPanel
                    )

                    AnimatedVisibility(visible = showAdvancedPanels) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f), thickness = 0.5.dp)

                            ProVolumePanelHeader(
                                windowData = windowData,
                                selectedIdxProvider = selectedIdxProvider,
                                colors = colors
                            )
                            ProVolumeCmfPanelCanvas(
                                windowData = windowData,
                                selectedIdxProvider = selectedIdxProvider,
                                rightAxisWidthPx = rightAxisWidthPx,
                                textMeasurer = textMeasurer,
                                colors = colors,
                                onTapPanel = onTapPanel,
                                onScrubPanel = onScrubPanel
                            )

                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f), thickness = 0.5.dp)

                            ProRsiPanelHeader(
                                windowData = windowData,
                                selectedIdxProvider = selectedIdxProvider,
                                colors = colors
                            )
                            ProRsiStochPanelCanvas(
                                windowData = windowData,
                                selectedIdxProvider = selectedIdxProvider,
                                rightAxisWidthPx = rightAxisWidthPx,
                                textMeasurer = textMeasurer,
                                colors = colors,
                                onTapPanel = onTapPanel,
                                onScrubPanel = onScrubPanel
                            )

                            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f), thickness = 0.5.dp)

                            ProMacdPanelHeader(
                                windowData = windowData,
                                selectedIdxProvider = selectedIdxProvider,
                                colors = colors
                            )
                            ProMacdPanelCanvas(
                                windowData = windowData,
                                selectedIdxProvider = selectedIdxProvider,
                                rightAxisWidthPx = rightAxisWidthPx,
                                textMeasurer = textMeasurer,
                                colors = colors,
                                onTapPanel = onTapPanel,
                                onScrubPanel = onScrubPanel
                            )
                        }
                    }

                    HorizontalDivider(color = HairlineBorder, thickness = 1.dp)

                    // Shared X-Axis Date Footer aligned to plotWidth
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = ProRightAxisWidth, top = 5.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        windowData.xAxisDates.forEach { dateLabel ->
                            Text(
                                text = dateLabel,
                                style = MonoDateStyle,
                                color = TextMuted
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProChartSubtitle(selectedIdxProvider: () -> Int?) {
    val isScrubbing by remember(selectedIdxProvider) {
        derivedStateOf { selectedIdxProvider() != null }
    }
    Text(
        text = if (isScrubbing) {
            "Crosshair aktif • Ketuk lagi untuk reset"
        } else {
            "Ketuk atau geser grafik untuk inspeksi bar"
        },
        style = MaterialTheme.typography.labelSmall,
        color = if (isScrubbing) ElectricCyan else TextMuted,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
private fun ProReadoutStripSection(
    series: List<ProChartPoint>,
    windowData: ProChartWindowData,
    selectedIdxProvider: () -> Int?
) {
    val window = windowData.window
    if (window.isEmpty()) return
    val selectedBarIdx = selectedIdxProvider()
    val activeIdx = selectedBarIdx?.coerceIn(0, window.lastIndex) ?: window.lastIndex
    val activeBar = window[activeIdx]
    val prevBar = window.getOrNull(activeIdx - 1) ?: series.getOrNull(windowData.startIndex + activeIdx - 1)

    ProReadoutStrip(
        bar = activeBar,
        prevBar = prevBar,
        isScrubbing = selectedBarIdx != null
    )
}

@Composable
private fun ProVolumePanelHeader(
    windowData: ProChartWindowData,
    selectedIdxProvider: () -> Int?,
    colors: TerminalColors
) {
    val window = windowData.window
    if (window.isEmpty()) return
    val activeIdx = selectedIdxProvider()?.coerceIn(0, window.lastIndex) ?: window.lastIndex
    val activeBar = window[activeIdx]

    PanelStripHeaderRow(title = "VOL • VMA(20) • CMF(20)") {
        PanelMetricText(
            text = "Vol ${formatProCompactVol(activeBar.volume)}",
            color = colors.textPrimary
        )
        activeBar.volMa20?.let {
            PanelMetricText(
                text = "MA ${formatProCompactVol(it.toLong())}",
                color = colors.warmAmber
            )
        }
        activeBar.cmf20?.let { cmf ->
            val cmfColor = if (cmf >= 0.0) colors.emeraldBullish else colors.coralBearish
            PanelMetricText(
                text = String.format(Locale.US, "CMF %+.2f", cmf),
                color = cmfColor
            )
        }
    }
}

@Composable
private fun ProRsiPanelHeader(
    windowData: ProChartWindowData,
    selectedIdxProvider: () -> Int?,
    colors: TerminalColors
) {
    val window = windowData.window
    if (window.isEmpty()) return
    val activeIdx = selectedIdxProvider()?.coerceIn(0, window.lastIndex) ?: window.lastIndex
    val activeBar = window[activeIdx]

    PanelStripHeaderRow(title = "RSI(14) • StochRSI") {
        activeBar.rsi14?.let { rsi ->
            val rsiColor = when {
                rsi >= 70.0 -> colors.coralBearish
                rsi <= 30.0 -> colors.emeraldBullish
                else -> colors.warmAmber
            }
            PanelMetricText(
                text = String.format(Locale.US, "RSI %.1f", rsi),
                color = rsiColor
            )
        }
        activeBar.stochRsiK?.let {
            PanelMetricText(
                text = String.format(Locale.US, "K %.1f", it),
                color = colors.electricCyan
            )
        }
        activeBar.stochRsiD?.let {
            PanelMetricText(
                text = String.format(Locale.US, "D %.1f", it),
                color = colors.violetPoc
            )
        }
    }
}

@Composable
private fun ProMacdPanelHeader(
    windowData: ProChartWindowData,
    selectedIdxProvider: () -> Int?,
    colors: TerminalColors
) {
    val window = windowData.window
    if (window.isEmpty()) return
    val activeIdx = selectedIdxProvider()?.coerceIn(0, window.lastIndex) ?: window.lastIndex
    val activeBar = window[activeIdx]

    PanelStripHeaderRow(title = "MACD (12,26,9)") {
        activeBar.macd?.let {
            PanelMetricText(
                text = String.format(Locale.US, "M %+.1f", it),
                color = colors.electricCyan
            )
        }
        activeBar.macdSignal?.let {
            PanelMetricText(
                text = String.format(Locale.US, "S %+.1f", it),
                color = colors.warmAmber
            )
        }
        activeBar.macdHist?.let { h ->
            val hColor = if (h >= 0.0) colors.emeraldBullish else colors.coralBearish
            PanelMetricText(
                text = String.format(Locale.US, "H %+.1f", h),
                color = hColor
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProReadoutStrip(
    bar: ProChartPoint,
    prevBar: ProChartPoint?,
    isScrubbing: Boolean
) {
    val prevClose = prevBar?.close ?: bar.open
    val deltaPct = if (prevClose > 0.0) ((bar.close - prevClose) / prevClose) * 100.0 else 0.0
    val isBull = bar.close >= bar.open
    val priceColor = if (isBull) EmeraldBullish else CoralBearish

    Surface(
        color = if (isScrubbing) ElevatedNavy else ObsidianBg,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (isScrubbing) ElectricCyan.copy(alpha = 0.55f) else HairlineBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("pro_chart_readout_strip")
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            // Line 1: Timestamp + Close & Delta%
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f, fill = false)
                ) {
                    Text(
                        text = bar.timestamp.take(10),
                        style = MonoValueStyle,
                        color = TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isScrubbing) {
                        Surface(
                            color = ElectricCyan.copy(alpha = 0.16f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = "SCRUB",
                                style = MonoScrubBadgeStyle,
                                color = ElectricCyan,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.padding(horizontal = 4.dp))
                Text(
                    text = "${BeiPricing.formatPriceIdr(bar.close)} (${BeiPricing.formatPercent(deltaPct)})",
                    style = MonoValueStyle,
                    color = priceColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Line 2: OHLCV
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ReadoutPair("O", bar.open.toInt().toString(), TextSecondary)
                ReadoutPair("H", bar.high.toInt().toString(), EmeraldBullish)
                ReadoutPair("L", bar.low.toInt().toString(), CoralBearish)
                ReadoutPair("C", bar.close.toInt().toString(), priceColor)
                ReadoutPair("V", formatProCompactVol(bar.volume), ElectricCyan)
            }

            // Line 3: Key Indicator Telemetry
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                bar.sma20?.let {
                    ReadoutPair("SMA20", it.toInt().toString(), ElectricCyan)
                }
                bar.rsi14?.let { rsi ->
                    val rsiCol = when {
                        rsi >= 70.0 -> CoralBearish
                        rsi <= 30.0 -> EmeraldBullish
                        else -> WarmAmber
                    }
                    ReadoutPair("RSI", String.format(Locale.US, "%.1f", rsi), rsiCol)
                }
                if (bar.stochRsiK != null && bar.stochRsiD != null) {
                    ReadoutPair(
                        "StRSI",
                        String.format(Locale.US, "%.0f/%.0f", bar.stochRsiK, bar.stochRsiD),
                        VioletPoc
                    )
                }
                bar.cmf20?.let { cmf ->
                    ReadoutPair(
                        "CMF",
                        String.format(Locale.US, "%+.2f", cmf),
                        if (cmf >= 0.0) EmeraldBullish else CoralBearish
                    )
                }
                bar.macdHist?.let { hist ->
                    ReadoutPair(
                        "MACD-H",
                        String.format(Locale.US, "%+.1f", hist),
                        if (hist >= 0.0) EmeraldBullish else CoralBearish
                    )
                }
            }
        }
    }
}

@Composable
private fun ReadoutPair(
    label: String,
    value: String,
    valueColor: Color
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MonoLabelStyle, color = TextMuted)
        Text(text = value, style = MonoValueStyle, color = valueColor)
    }
}

@Composable
private fun LegendToken(label: String, color: Color) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MonoLegendStyle,
            color = TextSecondary
        )
    }
}

@Composable
private fun OverlayToggleChip(
    label: String,
    color: Color,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = if (selected) ElevatedNavy else Color.Transparent,
        shape = CircleShape,
        border = BorderStroke(
            width = 1.dp,
            color = if (selected) color.copy(alpha = 0.65f) else HairlineBorder.copy(alpha = 0.55f)
        ),
        modifier = Modifier.testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (selected) color else TextMuted.copy(alpha = 0.45f))
            )
            Text(
                text = label,
                style = MonoLegendStyle,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) TextPrimary else TextMuted
            )
        }
    }
}

@Composable
private fun PanelStripHeaderRow(
    title: String,
    content: @Composable () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MonoPanelTitleStyle,
            color = TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            content()
        }
    }
}

@Composable
private fun PanelMetricText(
    text: String,
    color: Color
) {
    Text(
        text = text,
        style = MonoPanelMetricStyle,
        color = color,
        maxLines = 1
    )
}

// ============================================================================
// PANEL 1: CANDLESTICK + SMA20/50/200 + BOLLINGER BANDS + TRADE LEVELS
// ============================================================================

@Composable
private fun ProPricePanelCanvas(
    windowData: ProChartWindowData,
    priceBounds: ProPriceBounds,
    overlays: ChartOverlays,
    selectedIdxProvider: () -> Int?,
    rightAxisWidthPx: Float,
    textMeasurer: TextMeasurer,
    colors: TerminalColors,
    onTapPanel: (Float, Int) -> Unit,
    onScrubPanel: (Float, Int) -> Unit
) {
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(236.dp)
            .padding(top = 2.dp, bottom = 4.dp)
            .pointerInput(windowData, rightAxisWidthPx) {
                detectTapGestures { offset -> onTapPanel(offset.x, size.width) }
            }
            .pointerInput(windowData, rightAxisWidthPx) {
                detectHorizontalDragGestures { change, _ ->
                    onScrubPanel(change.position.x, size.width)
                }
            }
            .drawWithCache {
                val window = windowData.window
                if (window.isEmpty()) {
                    return@drawWithCache onDrawBehind { }
                }

                val n = window.size
                val plotWidth = (size.width - rightAxisWidthPx).coerceAtLeast(1f)
                val padV = 6.dp.toPx()
                val plotHeight = (size.height - padV * 2f).coerceAtLeast(1f)
                val minPrice = priceBounds.minPrice
                val priceSpan = priceBounds.priceSpan

                fun priceToY(price: Double): Float {
                    val ratio = ((price - minPrice) / priceSpan).toFloat().coerceIn(0f, 1f)
                    return (size.height - padV) - (ratio * plotHeight)
                }

                val axisStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textMuted,
                    fontFeatureSettings = "tnum"
                )
                val axisPadPx = 4.dp.toPx()
                val dividerStrokePx = 0.75.dp.toPx()
                val stepX = plotWidth / n.toFloat()
                val bodyW = (stepX * 0.64f).coerceIn(2.dp.toPx(), 12.dp.toPx())
                val halfBodyW = bodyW / 2f
                val wickW = 1.35.dp.toPx()
                val minBodyH = 1.5.dp.toPx()

                // Pre-measure 4 horizontal grid labels
                val gridY = FloatArray(4)
                val gridLabels = Array(4) { step ->
                    val frac = step / 3f
                    val y = padV + plotHeight * frac
                    gridY[step] = y
                    textMeasurer.measure(priceBounds.gridPriceLabels[step], style = axisStyle)
                }

                // Precompute per-bar candlestick coordinates in primitive arrays
                val cxArr = FloatArray(n)
                val yHighArr = FloatArray(n)
                val yLowArr = FloatArray(n)
                val yTopArr = FloatArray(n)
                val bodyHArr = FloatArray(n)
                val yCloseArr = FloatArray(n)
                val isBullArr = BooleanArray(n)
                for (idx in 0 until n) {
                    val p = window[idx]
                    val yOpen = priceToY(p.open)
                    val yClose = priceToY(p.close)
                    cxArr[idx] = idx * stepX + stepX / 2f
                    yHighArr[idx] = priceToY(p.high)
                    yLowArr[idx] = priceToY(p.low)
                    yTopArr[idx] = min(yOpen, yClose)
                    bodyHArr[idx] = max(abs(yClose - yOpen), minBodyH)
                    yCloseArr[idx] = yClose
                    isBullArr[idx] = p.close >= p.open
                }

                // Pre-build static Bollinger ribbon + indicator Paths & Strokes based on active overlays
                val bbRibbonPath = if (overlays.showBollinger) {
                    buildBollingerRibbonPath(window, windowData.bbValidIndices, stepX, ::priceToY)
                } else null
                val bbUpperPath = if (overlays.showBollinger) {
                    buildSeriesPath(window, stepX, ::priceToY) { it.bbUpper }
                } else null
                val bbMidPath = if (overlays.showBollinger) {
                    buildSeriesPath(window, stepX, ::priceToY) { it.bbMiddle }
                } else null
                val bbLowerPath = if (overlays.showBollinger) {
                    buildSeriesPath(window, stepX, ::priceToY) { it.bbLower }
                } else null
                val sma200Path = if (overlays.showSma200) {
                    buildSeriesPath(window, stepX, ::priceToY) { it.sma200 }
                } else null
                val sma50Path = if (overlays.showSma50) {
                    buildSeriesPath(window, stepX, ::priceToY) { it.sma50 }
                } else null
                val sma20Path = if (overlays.showSma20) {
                    buildSeriesPath(window, stepX, ::priceToY) { it.sma20 }
                } else null

                val bbEdgeStroke = Stroke(width = 1.1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val bbMidStroke = Stroke(width = 0.9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val sma200Stroke = Stroke(width = 1.35.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val sma50Stroke = Stroke(width = 1.45.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val sma20Stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

                val levelDash = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()), 0f)
                val chandDash = PathEffect.dashPathEffect(floatArrayOf(2.5.dp.toPx(), 3.dp.toPx()), 0f)
                val guideDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)

                val levelStrokePx = 1.15.dp.toPx()
                val levelCornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                val levelPadH = 4.dp.toPx()
                val levelPadV = 1.dp.toPx()
                val levelBoxLeft = 4.dp.toPx()
                val levelGap = 1.5.dp.toPx()

                val cachedLevels = if (overlays.showTradeLevels) {
                    priceBounds.activeLevels.mapNotNull { spec ->
                        val y = priceToY(spec.price)
                        if (y !in 0f..size.height) return@mapNotNull null
                        val lvColor = when (spec.kind) {
                            ProLevelKind.ENTRY -> colors.electricCyan
                            ProLevelKind.SL -> colors.coralBearish
                            ProLevelKind.TP1 -> colors.emeraldBullish
                            ProLevelKind.CHAND -> colors.warmAmber
                        }
                        val style = TextStyle(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = lvColor
                        )
                        val measured = textMeasurer.measure(spec.labelText, style = style)
                        val boxW = measured.size.width + levelPadH * 2f
                        val boxH = measured.size.height + levelPadV * 2f
                        val boxTop = (y - boxH - levelGap).coerceIn(0f, (size.height - boxH).coerceAtLeast(0f))
                        CachedLevelRender(
                            y = y,
                            color = lvColor,
                            dash = if (spec.kind == ProLevelKind.CHAND) chandDash else levelDash,
                            measured = measured,
                            boxLeft = levelBoxLeft,
                            boxTop = boxTop,
                            boxW = boxW,
                            boxH = boxH,
                            textLeft = levelBoxLeft + levelPadH,
                            textTop = boxTop + levelPadV
                        )
                    }
                } else {
                    emptyList()
                }

                // Cached colors & strokes for draw phase
                val dividerColor = colors.hairlineBorder.copy(alpha = 0.55f)
                val gridColor = colors.hairlineBorder.copy(alpha = 0.42f)
                val bbRibbonColor = colors.violetPoc.copy(alpha = 0.10f)
                val bbEdgeColor = colors.violetPoc.copy(alpha = 0.68f)
                val bbMidColor = colors.violetPoc.copy(alpha = 0.35f)
                val sma200Color = colors.textSecondary.copy(alpha = 0.85f)
                val levelBgColor = colors.obsidianBg.copy(alpha = 0.84f)
                val bullFull = colors.emeraldBullish
                val bullDim = colors.emeraldBullish.copy(alpha = 0.72f)
                val bearFull = colors.coralBearish
                val bearDim = colors.coralBearish.copy(alpha = 0.72f)
                val pillTextColor = if (colors.isDark) colors.obsidianBg else Color.White
                val pillTextStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = pillTextColor,
                    fontFeatureSettings = "tnum"
                )
                val crosshairVColor = colors.textPrimary.copy(alpha = 0.6f)
                val crosshairHColor = colors.electricCyan.copy(alpha = 0.65f)
                val focusHaloColor = colors.electricCyan.copy(alpha = 0.25f)
                val crosshairStrokePx = 1.dp.toPx()
                val lastLineStrokePx = 0.9.dp.toPx()
                val focusHaloRadius = 6.dp.toPx()
                val focusDotRadius = 3.dp.toPx()

                // Pre-cached idle last-price bar info
                val lastIdx = n - 1
                val lastBar = window[lastIdx]
                val lastY = yCloseArr[lastIdx]
                val lastColor = if (isBullArr[lastIdx]) bullFull else bearFull
                val lastLineColor = lastColor.copy(alpha = 0.5f)
                val lastPriceLabel = BeiPricing.roundToBeiFraction(lastBar.close).toInt().toString()

                onDrawBehind {
                    // Right-axis separator
                    drawLine(
                        color = dividerColor,
                        start = Offset(plotWidth, 0f),
                        end = Offset(plotWidth, size.height),
                        strokeWidth = dividerStrokePx
                    )

                    // Horizontal grid + cached right-axis price ticks
                    for (step in 0..3) {
                        val y = gridY[step]
                        drawLine(
                            color = gridColor,
                            start = Offset(0f, y),
                            end = Offset(plotWidth, y),
                            strokeWidth = dividerStrokePx
                        )
                        val measured = gridLabels[step]
                        val labelY = (y - measured.size.height / 2f)
                            .coerceIn(0f, (size.height - measured.size.height).coerceAtLeast(0f))
                        drawText(measured, topLeft = Offset(plotWidth + axisPadPx, labelY))
                    }

                    // 1. Shaded Bollinger Bands ribbon + lines
                    if (bbRibbonPath != null) {
                        drawPath(path = bbRibbonPath, color = bbRibbonColor)
                    }
                    if (bbUpperPath != null) {
                        drawPath(path = bbUpperPath, color = bbEdgeColor, style = bbEdgeStroke)
                    }
                    if (bbMidPath != null) {
                        drawPath(path = bbMidPath, color = bbMidColor, style = bbMidStroke)
                    }
                    if (bbLowerPath != null) {
                        drawPath(path = bbLowerPath, color = bbEdgeColor, style = bbEdgeStroke)
                    }

                    // 2. Candlesticks (primitive loop, zero allocations)
                    val selectedIdx = selectedIdxProvider()?.coerceIn(0, n - 1)
                    for (idx in 0 until n) {
                        val isHighlighted = selectedIdx == null || selectedIdx == idx
                        val cColor = if (isBullArr[idx]) {
                            if (isHighlighted) bullFull else bullDim
                        } else {
                            if (isHighlighted) bearFull else bearDim
                        }
                        val cx = cxArr[idx]
                        drawLine(cColor, Offset(cx, yHighArr[idx]), Offset(cx, yLowArr[idx]), strokeWidth = wickW)
                        drawRect(cColor, Offset(cx - halfBodyW, yTopArr[idx]), Size(bodyW, bodyHArr[idx]))
                    }

                    // 3. Moving Averages: SMA200, SMA50, SMA20
                    if (sma200Path != null) {
                        drawPath(path = sma200Path, color = sma200Color, style = sma200Stroke)
                    }
                    if (sma50Path != null) {
                        drawPath(path = sma50Path, color = colors.warmAmber, style = sma50Stroke)
                    }
                    if (sma20Path != null) {
                        drawPath(path = sma20Path, color = colors.electricCyan, style = sma20Stroke)
                    }

                    // 4. Horizontal Entry / SL / TP1 / Chandelier Lines
                    for (i in cachedLevels.indices) {
                        val lv = cachedLevels[i]
                        drawLine(
                            color = lv.color.copy(alpha = 0.85f),
                            start = Offset(0f, lv.y),
                            end = Offset(plotWidth, lv.y),
                            strokeWidth = levelStrokePx,
                            pathEffect = lv.dash
                        )
                        drawRoundRect(
                            color = levelBgColor,
                            topLeft = Offset(lv.boxLeft, lv.boxTop),
                            size = Size(lv.boxW, lv.boxH),
                            cornerRadius = levelCornerRadius
                        )
                        drawText(lv.measured, topLeft = Offset(lv.textLeft, lv.textTop))
                    }

                    // 5. Crosshair or Live Last-Price Pill
                    if (selectedIdx != null) {
                        val bar = window[selectedIdx]
                        val cx = cxArr[selectedIdx]
                        val cy = yCloseArr[selectedIdx]
                        drawLine(
                            color = crosshairVColor,
                            start = Offset(cx, 0f),
                            end = Offset(cx, size.height),
                            strokeWidth = crosshairStrokePx,
                            pathEffect = guideDash
                        )
                        drawLine(
                            color = crosshairHColor,
                            start = Offset(0f, cy),
                            end = Offset(plotWidth, cy),
                            strokeWidth = crosshairStrokePx,
                            pathEffect = guideDash
                        )
                        drawCircle(focusHaloColor, radius = focusHaloRadius, center = Offset(cx, cy))
                        drawCircle(colors.electricCyan, radius = focusDotRadius, center = Offset(cx, cy))
                        drawProAxisPill(
                            label = BeiPricing.roundToBeiFraction(bar.close).toInt().toString(),
                            y = cy,
                            plotWidth = plotWidth,
                            rightAxisWidthPx = rightAxisWidthPx,
                            pillColor = colors.electricCyan,
                            textStyle = pillTextStyle,
                            textMeasurer = textMeasurer
                        )
                    } else {
                        drawLine(
                            color = lastLineColor,
                            start = Offset(0f, lastY),
                            end = Offset(plotWidth, lastY),
                            strokeWidth = lastLineStrokePx,
                            pathEffect = guideDash
                        )
                        drawProAxisPill(
                            label = lastPriceLabel,
                            y = lastY,
                            plotWidth = plotWidth,
                            rightAxisWidthPx = rightAxisWidthPx,
                            pillColor = lastColor,
                            textStyle = pillTextStyle,
                            textMeasurer = textMeasurer
                        )
                    }
                }
            }
            .testTag("pro_chart_panel_price")
    )
}

// ============================================================================
// PANEL 2: VOLUME BARS (EMERALD/CORAL) + VOL MA(20) + CMF(20)
// ============================================================================

@Composable
private fun ProVolumeCmfPanelCanvas(
    windowData: ProChartWindowData,
    selectedIdxProvider: () -> Int?,
    rightAxisWidthPx: Float,
    textMeasurer: TextMeasurer,
    colors: TerminalColors,
    onTapPanel: (Float, Int) -> Unit,
    onScrubPanel: (Float, Int) -> Unit
) {
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(82.dp)
            .pointerInput(windowData, rightAxisWidthPx) {
                detectTapGestures { offset -> onTapPanel(offset.x, size.width) }
            }
            .pointerInput(windowData, rightAxisWidthPx) {
                detectHorizontalDragGestures { change, _ ->
                    onScrubPanel(change.position.x, size.width)
                }
            }
            .drawWithCache {
                val window = windowData.window
                if (window.isEmpty()) {
                    return@drawWithCache onDrawBehind { }
                }

                val n = window.size
                val plotWidth = (size.width - rightAxisWidthPx).coerceAtLeast(1f)
                val padV = 4.dp.toPx()
                val usableH = (size.height - padV * 2f).coerceAtLeast(1f)
                val stepX = plotWidth / n.toFloat()
                val maxVolRaw = windowData.maxVolRaw
                val maxAbsCmf = windowData.maxAbsCmf
                val midY = size.height / 2f

                fun volToY(v: Double): Float {
                    val ratio = (v / maxVolRaw).toFloat().coerceIn(0f, 1f)
                    return (size.height - padV) - (ratio * usableH)
                }

                fun cmfToY(c: Double): Float {
                    val norm = (c / maxAbsCmf).toFloat().coerceIn(-1f, 1f)
                    return midY - (norm * (usableH * 0.44f))
                }

                val barW = (stepX * 0.6f).coerceIn(1.5.dp.toPx(), 10.dp.toPx())
                val halfBarW = barW / 2f
                val minBarH = 1.dp.toPx()

                val cxArr = FloatArray(n)
                val barTopArr = FloatArray(n)
                val barHArr = FloatArray(n)
                val isBullArr = BooleanArray(n)
                for (idx in 0 until n) {
                    val p = window[idx]
                    val h = ((p.volume.toDouble() / maxVolRaw).toFloat() * usableH).coerceAtLeast(minBarH)
                    cxArr[idx] = idx * stepX + stepX / 2f
                    barTopArr[idx] = (size.height - padV) - h
                    barHArr[idx] = h
                    isBullArr[idx] = p.close >= p.open
                }

                val volMaPath = buildSeriesPath(window, stepX, ::volToY) { it.volMa20 }
                val cmfPath = buildSeriesPath(window, stepX, ::cmfToY) { it.cmf20 }
                val volMaStroke = Stroke(width = 1.35.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val cmfStroke = Stroke(width = 1.55.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val zeroDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)
                val dividerStrokePx = 0.75.dp.toPx()
                val crosshairStrokePx = 1.dp.toPx()
                val dividerColor = colors.hairlineBorder.copy(alpha = 0.55f)
                val volMaColor = colors.warmAmber.copy(alpha = 0.9f)
                val bullActive = colors.emeraldBullish.copy(alpha = 0.58f)
                val bullDim = colors.emeraldBullish.copy(alpha = 0.28f)
                val bearActive = colors.coralBearish.copy(alpha = 0.58f)
                val bearDim = colors.coralBearish.copy(alpha = 0.28f)
                val crosshairColor = colors.textPrimary.copy(alpha = 0.55f)
                val pillTextColor = if (colors.isDark) colors.obsidianBg else Color.White
                val pillTextStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = pillTextColor,
                    fontFeatureSettings = "tnum"
                )

                val axisStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = colors.textMuted, fontFeatureSettings = "tnum")
                val topVolLabel = textMeasurer.measure(windowData.maxVolLabel, style = axisStyle)
                val topVolOffset = Offset(plotWidth + 4.dp.toPx(), 2.dp.toPx())

                onDrawBehind {
                    // Right-axis divider
                    drawLine(
                        color = dividerColor,
                        start = Offset(plotWidth, 0f),
                        end = Offset(plotWidth, size.height),
                        strokeWidth = dividerStrokePx
                    )

                    val selectedIdx = selectedIdxProvider()?.coerceIn(0, n - 1)

                    // Volume bars
                    for (idx in 0 until n) {
                        val isHighlighted = selectedIdx == null || selectedIdx == idx
                        val barColor = if (isBullArr[idx]) {
                            if (isHighlighted) bullActive else bullDim
                        } else {
                            if (isHighlighted) bearActive else bearDim
                        }
                        drawRect(
                            color = barColor,
                            topLeft = Offset(cxArr[idx] - halfBarW, barTopArr[idx]),
                            size = Size(barW, barHArr[idx])
                        )
                    }

                    // Volume MA(20) + CMF(20)
                    drawPath(path = volMaPath, color = volMaColor, style = volMaStroke)
                    drawLine(
                        color = dividerColor,
                        start = Offset(0f, midY),
                        end = Offset(plotWidth, midY),
                        strokeWidth = dividerStrokePx,
                        pathEffect = zeroDash
                    )
                    drawPath(path = cmfPath, color = colors.electricCyan, style = cmfStroke)

                    // Cached max volume label
                    drawText(topVolLabel, topLeft = topVolOffset)

                    // Focus CMF pill
                    val focusIdx = selectedIdx ?: (n - 1)
                    val focusCmf = window[focusIdx].cmf20
                    if (focusCmf != null && focusCmf.isFinite()) {
                        val fy = cmfToY(focusCmf)
                        val cmfColor = if (focusCmf >= 0.0) colors.emeraldBullish else colors.coralBearish
                        drawProAxisPill(
                            label = String.format(Locale.US, "%+.2f", focusCmf),
                            y = fy,
                            plotWidth = plotWidth,
                            rightAxisWidthPx = rightAxisWidthPx,
                            pillColor = cmfColor,
                            textStyle = pillTextStyle,
                            textMeasurer = textMeasurer
                        )
                    }

                    if (selectedIdx != null) {
                        val cx = cxArr[selectedIdx]
                        drawLine(
                            color = crosshairColor,
                            start = Offset(cx, 0f),
                            end = Offset(cx, size.height),
                            strokeWidth = crosshairStrokePx,
                            pathEffect = zeroDash
                        )
                    }
                }
            }
            .testTag("pro_chart_panel_volume")
    )
}

// ============================================================================
// PANEL 3: RSI(14) + STOCHRSI %K/%D WITH 30/70 GUIDE LINES
// ============================================================================

@Composable
private fun ProRsiStochPanelCanvas(
    windowData: ProChartWindowData,
    selectedIdxProvider: () -> Int?,
    rightAxisWidthPx: Float,
    textMeasurer: TextMeasurer,
    colors: TerminalColors,
    onTapPanel: (Float, Int) -> Unit,
    onScrubPanel: (Float, Int) -> Unit
) {
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(88.dp)
            .pointerInput(windowData, rightAxisWidthPx) {
                detectTapGestures { offset -> onTapPanel(offset.x, size.width) }
            }
            .pointerInput(windowData, rightAxisWidthPx) {
                detectHorizontalDragGestures { change, _ ->
                    onScrubPanel(change.position.x, size.width)
                }
            }
            .drawWithCache {
                val window = windowData.window
                if (window.isEmpty()) {
                    return@drawWithCache onDrawBehind { }
                }

                val n = window.size
                val plotWidth = (size.width - rightAxisWidthPx).coerceAtLeast(1f)
                val padV = 5.dp.toPx()
                val usableH = (size.height - padV * 2f).coerceAtLeast(1f)
                val stepX = plotWidth / n.toFloat()

                fun oscY(v: Double): Float {
                    return (size.height - padV) - ((v.coerceIn(0.0, 100.0) / 100.0).toFloat() * usableH)
                }

                val y100 = oscY(100.0)
                val y70 = oscY(70.0)
                val y50 = oscY(50.0)
                val y30 = oscY(30.0)
                val y0 = oscY(0.0)

                val obHeight = (y70 - y100).coerceAtLeast(0f)
                val osHeight = (y0 - y30).coerceAtLeast(0f)

                val guideDash = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()), 0f)
                val midDash = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 4.dp.toPx()), 0f)
                val crosshairDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)

                val axisStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = colors.textMuted, fontFeatureSettings = "tnum")
                val label70 = textMeasurer.measure("70", style = axisStyle)
                val label50 = textMeasurer.measure("50", style = axisStyle)
                val label30 = textMeasurer.measure("30", style = axisStyle)
                val labelX = plotWidth + 4.dp.toPx()
                val label70Y = (y70 - label70.size.height / 2f).coerceIn(0f, (size.height - label70.size.height).coerceAtLeast(0f))
                val label50Y = (y50 - label50.size.height / 2f).coerceIn(0f, (size.height - label50.size.height).coerceAtLeast(0f))
                val label30Y = (y30 - label30.size.height / 2f).coerceIn(0f, (size.height - label30.size.height).coerceAtLeast(0f))

                val stochDPath = buildSeriesPath(window, stepX, ::oscY) { it.stochRsiD }
                val stochKPath = buildSeriesPath(window, stepX, ::oscY) { it.stochRsiK }
                val rsiPath = buildSeriesPath(window, stepX, ::oscY) { it.rsi14 }

                val stochDStroke = Stroke(width = 1.15.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val stochKStroke = Stroke(width = 1.3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val rsiStroke = Stroke(width = 1.85.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

                val dividerStrokePx = 0.75.dp.toPx()
                val guideStrokePx = 0.85.dp.toPx()
                val crosshairStrokePx = 1.dp.toPx()
                val haloRadius = 5.5.dp.toPx()
                val dotRadius = 2.75.dp.toPx()

                val dividerColor = colors.hairlineBorder.copy(alpha = 0.55f)
                val obFillColor = colors.coralBearish.copy(alpha = 0.09f)
                val osFillColor = colors.emeraldBullish.copy(alpha = 0.09f)
                val obLineColor = colors.coralBearish.copy(alpha = 0.6f)
                val osLineColor = colors.emeraldBullish.copy(alpha = 0.6f)
                val stochDColor = colors.violetPoc.copy(alpha = 0.85f)
                val stochKColor = colors.electricCyan.copy(alpha = 0.9f)
                val crosshairColor = colors.textPrimary.copy(alpha = 0.55f)
                val pillTextColor = if (colors.isDark) colors.obsidianBg else Color.White
                val pillTextStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = pillTextColor,
                    fontFeatureSettings = "tnum"
                )

                onDrawBehind {
                    // Right-axis divider
                    drawLine(
                        color = dividerColor,
                        start = Offset(plotWidth, 0f),
                        end = Offset(plotWidth, size.height),
                        strokeWidth = dividerStrokePx
                    )

                    // OB / OS shaded zones
                    drawRect(color = obFillColor, topLeft = Offset(0f, y100), size = Size(plotWidth, obHeight))
                    drawRect(color = osFillColor, topLeft = Offset(0f, y30), size = Size(plotWidth, osHeight))

                    // 70 / 50 / 30 guide lines
                    drawLine(obLineColor, Offset(0f, y70), Offset(plotWidth, y70), guideStrokePx, pathEffect = guideDash)
                    drawLine(dividerColor, Offset(0f, y50), Offset(plotWidth, y50), dividerStrokePx, pathEffect = midDash)
                    drawLine(osLineColor, Offset(0f, y30), Offset(plotWidth, y30), guideStrokePx, pathEffect = guideDash)

                    // Cached guide labels
                    drawText(label70, topLeft = Offset(labelX, label70Y))
                    drawText(label50, topLeft = Offset(labelX, label50Y))
                    drawText(label30, topLeft = Offset(labelX, label30Y))

                    // StochRSI %K/%D & RSI(14) lines
                    drawPath(path = stochDPath, color = stochDColor, style = stochDStroke)
                    drawPath(path = stochKPath, color = stochKColor, style = stochKStroke)
                    drawPath(path = rsiPath, color = colors.warmAmber, style = rsiStroke)

                    // Focus dot + right-axis RSI pill
                    val selectedIdx = selectedIdxProvider()?.coerceIn(0, n - 1)
                    val focusIdx = selectedIdx ?: (n - 1)
                    val focusRsi = window[focusIdx].rsi14
                    if (focusRsi != null && focusRsi.isFinite()) {
                        val fx = focusIdx * stepX + stepX / 2f
                        val fy = oscY(focusRsi)
                        val pillColor = when {
                            focusRsi >= 70.0 -> colors.coralBearish
                            focusRsi <= 30.0 -> colors.emeraldBullish
                            else -> colors.warmAmber
                        }
                        drawCircle(pillColor.copy(alpha = 0.25f), radius = haloRadius, center = Offset(fx, fy))
                        drawCircle(pillColor, radius = dotRadius, center = Offset(fx, fy))
                        drawProAxisPill(
                            label = String.format(Locale.US, "%.1f", focusRsi),
                            y = fy,
                            plotWidth = plotWidth,
                            rightAxisWidthPx = rightAxisWidthPx,
                            pillColor = pillColor,
                            textStyle = pillTextStyle,
                            textMeasurer = textMeasurer
                        )
                    }

                    if (selectedIdx != null) {
                        val cx = selectedIdx * stepX + stepX / 2f
                        drawLine(
                            color = crosshairColor,
                            start = Offset(cx, 0f),
                            end = Offset(cx, size.height),
                            strokeWidth = crosshairStrokePx,
                            pathEffect = crosshairDash
                        )
                    }
                }
            }
            .testTag("pro_chart_panel_rsi")
    )
}

// ============================================================================
// PANEL 4: MACD(12,26,9) + SIGNAL + COLORED HISTOGRAM
// ============================================================================

@Composable
private fun ProMacdPanelCanvas(
    windowData: ProChartWindowData,
    selectedIdxProvider: () -> Int?,
    rightAxisWidthPx: Float,
    textMeasurer: TextMeasurer,
    colors: TerminalColors,
    onTapPanel: (Float, Int) -> Unit,
    onScrubPanel: (Float, Int) -> Unit
) {
    Spacer(
        modifier = Modifier
            .fillMaxWidth()
            .height(84.dp)
            .pointerInput(windowData, rightAxisWidthPx) {
                detectTapGestures { offset -> onTapPanel(offset.x, size.width) }
            }
            .pointerInput(windowData, rightAxisWidthPx) {
                detectHorizontalDragGestures { change, _ ->
                    onScrubPanel(change.position.x, size.width)
                }
            }
            .drawWithCache {
                val window = windowData.window
                if (window.isEmpty()) {
                    return@drawWithCache onDrawBehind { }
                }

                val n = window.size
                val plotWidth = (size.width - rightAxisWidthPx).coerceAtLeast(1f)
                val padV = 5.dp.toPx()
                val usableHalfH = ((size.height - padV * 2f) / 2f).coerceAtLeast(1f)
                val midY = size.height / 2f
                val stepX = plotWidth / n.toFloat()
                val maxAbs = windowData.macdMaxAbs

                fun macdY(v: Double): Float {
                    val ratio = (v / maxAbs).toFloat().coerceIn(-1f, 1f)
                    return midY - (ratio * usableHalfH)
                }

                val barW = (stepX * 0.56f).coerceIn(1.5.dp.toPx(), 10.dp.toPx())
                val halfBarW = barW / 2f
                val minHistH = 1.dp.toPx()

                val cxArr = FloatArray(n)
                val barTopArr = FloatArray(n)
                val barHArr = FloatArray(n)
                val hasHistArr = BooleanArray(n)
                val isPosArr = BooleanArray(n)
                val histExpanding = windowData.histExpanding

                for (idx in 0 until n) {
                    cxArr[idx] = idx * stepX + stepX / 2f
                    val hist = window[idx].macdHist
                    if (hist != null && hist.isFinite()) {
                        hasHistArr[idx] = true
                        isPosArr[idx] = hist >= 0.0
                        val h = ((abs(hist) / maxAbs).toFloat() * usableHalfH).coerceAtLeast(minHistH)
                        barTopArr[idx] = if (hist >= 0.0) midY - h else midY
                        barHArr[idx] = h
                    }
                }

                val signalPath = buildSeriesPath(window, stepX, ::macdY) { it.macdSignal }
                val macdPath = buildSeriesPath(window, stepX, ::macdY) { it.macd }
                val signalStroke = Stroke(width = 1.35.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val macdStroke = Stroke(width = 1.65.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val crosshairDash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()), 0f)

                val dividerStrokePx = 0.75.dp.toPx()
                val zeroStrokePx = 0.85.dp.toPx()
                val crosshairStrokePx = 1.dp.toPx()

                val dividerColor = colors.hairlineBorder.copy(alpha = 0.55f)
                val zeroLineColor = colors.hairlineBorder.copy(alpha = 0.75f)
                val bullExp = colors.emeraldBullish.copy(alpha = 0.82f)
                val bullCon = colors.emeraldBullish.copy(alpha = 0.42f)
                val bullDim = colors.emeraldBullish.copy(alpha = 0.30f)
                val bearExp = colors.coralBearish.copy(alpha = 0.82f)
                val bearCon = colors.coralBearish.copy(alpha = 0.42f)
                val bearDim = colors.coralBearish.copy(alpha = 0.30f)
                val crosshairColor = colors.textPrimary.copy(alpha = 0.55f)
                val pillTextColor = if (colors.isDark) colors.obsidianBg else Color.White
                val pillTextStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = pillTextColor,
                    fontFeatureSettings = "tnum"
                )

                val axisStyle = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 11.sp, color = colors.textMuted, fontFeatureSettings = "tnum")
                val zeroM = textMeasurer.measure("0", style = axisStyle)
                val zeroOffset = Offset(
                    plotWidth + 4.dp.toPx(),
                    (midY - zeroM.size.height / 2f).coerceIn(0f, (size.height - zeroM.size.height).coerceAtLeast(0f))
                )

                onDrawBehind {
                    // Right-axis divider & zero baseline
                    drawLine(
                        color = dividerColor,
                        start = Offset(plotWidth, 0f),
                        end = Offset(plotWidth, size.height),
                        strokeWidth = dividerStrokePx
                    )
                    drawLine(
                        color = zeroLineColor,
                        start = Offset(0f, midY),
                        end = Offset(plotWidth, midY),
                        strokeWidth = zeroStrokePx
                    )

                    val selectedIdx = selectedIdxProvider()?.coerceIn(0, n - 1)

                    // Colored Histogram (brighter when expanding, softer when contracting)
                    for (idx in 0 until n) {
                        if (!hasHistArr[idx]) continue
                        val isDimmed = selectedIdx != null && selectedIdx != idx
                        val barColor = if (isPosArr[idx]) {
                            when {
                                isDimmed -> bullDim
                                histExpanding[idx] -> bullExp
                                else -> bullCon
                            }
                        } else {
                            when {
                                isDimmed -> bearDim
                                histExpanding[idx] -> bearExp
                                else -> bearCon
                            }
                        }
                        drawRect(
                            color = barColor,
                            topLeft = Offset(cxArr[idx] - halfBarW, barTopArr[idx]),
                            size = Size(barW, barHArr[idx])
                        )
                    }

                    // MACD & Signal lines
                    drawPath(path = signalPath, color = colors.warmAmber, style = signalStroke)
                    drawPath(path = macdPath, color = colors.electricCyan, style = macdStroke)

                    // Cached zero label
                    drawText(zeroM, topLeft = zeroOffset)

                    // Focus MACD pill
                    val focusIdx = selectedIdx ?: (n - 1)
                    val focusMacd = window[focusIdx].macd
                    if (focusMacd != null && focusMacd.isFinite()) {
                        val fy = macdY(focusMacd)
                        val pillColor = if (focusMacd >= 0.0) colors.emeraldBullish else colors.coralBearish
                        drawProAxisPill(
                            label = String.format(Locale.US, "%+.1f", focusMacd),
                            y = fy,
                            plotWidth = plotWidth,
                            rightAxisWidthPx = rightAxisWidthPx,
                            pillColor = pillColor,
                            textStyle = pillTextStyle,
                            textMeasurer = textMeasurer
                        )
                    }

                    if (selectedIdx != null) {
                        val cx = cxArr[selectedIdx]
                        drawLine(
                            color = crosshairColor,
                            start = Offset(cx, 0f),
                            end = Offset(cx, size.height),
                            strokeWidth = crosshairStrokePx,
                            pathEffect = crosshairDash
                        )
                    }
                }
            }
            .testTag("pro_chart_panel_macd")
    )
}

// ============================================================================
// SHARED PATH BUILDERS & DRAWING HELPERS
// ============================================================================

private fun buildBollingerRibbonPath(
    window: List<ProChartPoint>,
    validIndices: IntArray,
    stepX: Float,
    priceToY: (Double) -> Float
): Path? {
    if (validIndices.size < 2) return null
    val path = Path()
    for (pos in validIndices.indices) {
        val idx = validIndices[pos]
        val x = idx * stepX + stepX / 2f
        val y = priceToY(window[idx].bbUpper!!)
        if (pos == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    for (pos in validIndices.lastIndex downTo 0) {
        val idx = validIndices[pos]
        val x = idx * stepX + stepX / 2f
        val y = priceToY(window[idx].bbLower!!)
        path.lineTo(x, y)
    }
    path.close()
    return path
}

private inline fun buildSeriesPath(
    window: List<ProChartPoint>,
    stepX: Float,
    valueToY: (Double) -> Float,
    selector: (ProChartPoint) -> Double?
): Path {
    val path = Path()
    var started = false
    for (idx in window.indices) {
        val v = selector(window[idx])
        if (v != null && v.isFinite()) {
            val x = idx * stepX + stepX / 2f
            val y = valueToY(v)
            if (!started) {
                path.moveTo(x, y)
                started = true
            } else {
                path.lineTo(x, y)
            }
        } else {
            started = false
        }
    }
    return path
}

private fun DrawScope.drawProAxisPill(
    label: String,
    y: Float,
    plotWidth: Float,
    rightAxisWidthPx: Float,
    pillColor: Color,
    textStyle: TextStyle,
    textMeasurer: TextMeasurer
) {
    val measured = textMeasurer.measure(label, style = textStyle)
    val padH = 3.5.dp.toPx()
    val padV = 1.5.dp.toPx()
    val pillW = min(rightAxisWidthPx - 2.dp.toPx(), measured.size.width + padH * 2f)
    val pillH = measured.size.height + padV * 2f
    val pillTop = (y - pillH / 2f).coerceIn(0f, (size.height - pillH).coerceAtLeast(0f))
    val pillLeft = plotWidth + 2.dp.toPx()

    drawRoundRect(
        color = pillColor,
        topLeft = Offset(pillLeft, pillTop),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
    )
    drawText(measured, topLeft = Offset(pillLeft + padH, pillTop + padV))
}

// ============================================================================
// WINDOW SLICING & PRECOMPUTED Y-AXIS BOUNDS ENGINE
// ============================================================================

private fun buildProChartWindowData(
    series: List<ProChartPoint>,
    selectedRangeDays: Int,
    overlays: ChartOverlays = ChartOverlays()
): ProChartWindowData {
    val visibleCount = min(selectedRangeDays, series.size).coerceAtLeast(1)
    val startIndex = (series.size - visibleCount).coerceAtLeast(0)
    val window = series.subList(startIndex, series.size)
    val n = window.size

    var rawMin = Double.POSITIVE_INFINITY
    var rawMax = Double.NEGATIVE_INFINITY
    var maxVol = 1.0
    var maxCmf = -1.0
    var maxMacd = 0.0
    var bbCount = 0
    val histExpanding = BooleanArray(n)

    for (idx in 0 until n) {
        val p = window[idx]
        if (p.high > rawMax) rawMax = p.high
        if (p.low < rawMin) rawMin = p.low
        if (overlays.showSma20) {
            p.sma20?.let { if (it < rawMin) rawMin = it; if (it > rawMax) rawMax = it }
        }
        if (overlays.showSma50) {
            p.sma50?.let { if (it < rawMin) rawMin = it; if (it > rawMax) rawMax = it }
        }
        if (overlays.showSma200) {
            p.sma200?.let { if (it < rawMin) rawMin = it; if (it > rawMax) rawMax = it }
        }
        val bbU = p.bbUpper
        val bbL = p.bbLower
        if (overlays.showBollinger) {
            if (bbU != null) {
                if (bbU < rawMin) rawMin = bbU
                if (bbU > rawMax) rawMax = bbU
            }
            if (bbL != null) {
                if (bbL < rawMin) rawMin = bbL
                if (bbL > rawMax) rawMax = bbL
            }
        }
        if (bbU != null && bbL != null && bbU.isFinite() && bbL.isFinite()) {
            bbCount++
        }

        val volD = p.volume.toDouble()
        if (volD > maxVol) maxVol = volD
        p.volMa20?.let { if (it > maxVol) maxVol = it }

        p.cmf20?.let { c ->
            val ac = abs(c)
            if (ac > maxCmf) maxCmf = ac
        }

        p.macd?.let { val a = abs(it); if (a > maxMacd) maxMacd = a }
        p.macdSignal?.let { val a = abs(it); if (a > maxMacd) maxMacd = a }
        val h = p.macdHist
        if (h != null) {
            val a = abs(h)
            if (a > maxMacd) maxMacd = a
            val prevH = if (idx > 0) window[idx - 1].macdHist else null
            histExpanding[idx] = prevH == null || a >= abs(prevH)
        }
    }

    val bbValidIndices = IntArray(bbCount)
    if (bbCount > 0) {
        var pos = 0
        for (idx in 0 until n) {
            val p = window[idx]
            val u = p.bbUpper
            val l = p.bbLower
            if (u != null && l != null && u.isFinite() && l.isFinite()) {
                bbValidIndices[pos++] = idx
            }
        }
    }

    val xAxisDates = buildList(4) {
        add(formatProDate(window.first().timestamp))
        if (n >= 6) {
            add(formatProDate(window[n / 3].timestamp))
            add(formatProDate(window[(n * 2) / 3].timestamp))
        } else if (n >= 3) {
            add(formatProDate(window[n / 2].timestamp))
        }
        add(formatProDate(window.last().timestamp))
    }

    val maxVolRaw = maxVol.coerceAtLeast(1.0)
    val maxAbsCmf = max(if (maxCmf >= 0.0) maxCmf else 0.25, 0.20)
    val macdMaxAbs = (if (maxMacd > 0.0) maxMacd else 1.0).coerceAtLeast(1e-3)

    return ProChartWindowData(
        window = window,
        startIndex = startIndex,
        rawPriceMin = if (rawMin.isFinite()) rawMin else 0.0,
        rawPriceMax = if (rawMax.isFinite()) rawMax else 100.0,
        maxVolRaw = maxVolRaw,
        maxVolLabel = formatProCompactVol(maxVolRaw.toLong()),
        maxAbsCmf = maxAbsCmf,
        macdMaxAbs = macdMaxAbs,
        bbValidIndices = bbValidIndices,
        histExpanding = histExpanding,
        xAxisDates = xAxisDates
    )
}

private fun buildProPriceBounds(
    windowData: ProChartWindowData,
    levels: LevelsDto?,
    showTradeLevels: Boolean = true
): ProPriceBounds {
    var rawMin = windowData.rawPriceMin
    var rawMax = windowData.rawPriceMax
    val activeLevels = ArrayList<ProLevelSpec>(4)

    fun addLevel(price: Double?, tag: String, kind: ProLevelKind) {
        if (price != null && price.isFinite() && price > 0.0) {
            if (price < rawMin) rawMin = price
            if (price > rawMax) rawMax = price
            activeLevels.add(
                ProLevelSpec(
                    price = price,
                    tag = tag,
                    labelText = "$tag ${BeiPricing.roundToBeiFraction(price).toInt()}",
                    kind = kind
                )
            )
        }
    }

    if (showTradeLevels) {
        addLevel(levels?.entryPullbackMa20, "ENT", ProLevelKind.ENTRY)
        addLevel(levels?.sl1xAtr, "SL", ProLevelKind.SL)
        addLevel(levels?.tp1, "TP1", ProLevelKind.TP1)
        addLevel(levels?.trailingStopChandelier, "CHAND", ProLevelKind.CHAND)
    }

    val rawSpan = rawMax - rawMin
    val safePad = if (rawSpan < 1e-4) max(rawMax * 0.02, 5.0) else rawSpan * 0.08
    val minPrice = rawMin - safePad
    val maxPrice = rawMax + safePad
    val priceSpan = (maxPrice - minPrice).coerceAtLeast(1.0)

    val gridPriceLabels = List(4) { step ->
        val frac = step / 3f
        val gridPrice = maxPrice - (priceSpan * frac)
        BeiPricing.roundToBeiFraction(gridPrice).toInt().toString()
    }

    return ProPriceBounds(
        minPrice = minPrice,
        maxPrice = maxPrice,
        priceSpan = priceSpan,
        gridPriceLabels = gridPriceLabels,
        activeLevels = activeLevels
    )
}

// ============================================================================
// TECHNICAL INDICATOR COMPUTATION ENGINE (FULL LOOKBACK BEFORE SLICING)
// ============================================================================

private fun buildProChartSeries(rawCandles: List<CandleDto>): List<ProChartPoint> {
    val valid = rawCandles.filter {
        it.open != null && it.high != null && it.low != null && it.close != null &&
            it.open.isFinite() && it.high.isFinite() && it.low.isFinite() && it.close.isFinite()
    }
    if (valid.isEmpty()) return emptyList()

    val n = valid.size
    val closes = DoubleArray(n) { valid[it].close!! }
    val highs = DoubleArray(n) { valid[it].high!! }
    val lows = DoubleArray(n) { valid[it].low!! }
    val volumes = DoubleArray(n) { (valid[it].volume ?: 0L).coerceAtLeast(0L).toDouble() }

    val sma20Calc = computeSma(closes, 20)
    val sma50Calc = computeSma(closes, 50)
    val sma200Calc = computeSma(closes, 200)
    val (bbUpperCalc, bbMidCalc, bbLowerCalc) = computeBollinger(closes, 20, 2.0)
    val volMa20Calc = computeSma(volumes, 20)
    val cmf20Calc = computeCmf(highs, lows, closes, volumes, 20)

    val rsiCalc = computeWilderRsi(closes, 14)
    val mergedRsi = Array<Double?>(n) { i ->
        valid[i].rsi14?.takeIf { it.isFinite() } ?: rsiCalc[i]
    }
    val (stochRsiK, stochRsiD) = computeStochRsi(mergedRsi, rsiPeriod = 14, kSmooth = 3, dSmooth = 3)
    val (macdCalc, signalCalc, histCalc) = computeMacd(closes, 12, 26, 9)

    return List(n) { i ->
        val c = valid[i]
        val m = c.macd?.takeIf { it.isFinite() } ?: macdCalc[i]
        val s = c.macdSignal?.takeIf { it.isFinite() } ?: signalCalc[i]
        val h = c.macdHist?.takeIf { it.isFinite() } ?: if (m != null && s != null) m - s else histCalc[i]

        ProChartPoint(
            timestamp = c.timestamp,
            open = c.open!!,
            high = c.high!!,
            low = c.low!!,
            close = c.close!!,
            volume = c.volume ?: 0L,
            sma20 = c.sma20?.takeIf { it.isFinite() } ?: sma20Calc[i],
            sma50 = c.sma50?.takeIf { it.isFinite() } ?: sma50Calc[i],
            sma200 = c.sma200?.takeIf { it.isFinite() } ?: sma200Calc[i],
            bbUpper = c.bbUpper?.takeIf { it.isFinite() } ?: bbUpperCalc[i],
            bbMiddle = c.bbMiddle?.takeIf { it.isFinite() } ?: bbMidCalc[i],
            bbLower = c.bbLower?.takeIf { it.isFinite() } ?: bbLowerCalc[i],
            volMa20 = volMa20Calc[i],
            cmf20 = cmf20Calc[i],
            rsi14 = mergedRsi[i],
            stochRsiK = stochRsiK[i],
            stochRsiD = stochRsiD[i],
            macd = m,
            macdSignal = s,
            macdHist = h
        )
    }
}

private fun computeSma(values: DoubleArray, period: Int): Array<Double?> {
    val out = arrayOfNulls<Double>(values.size)
    if (values.size < period || period <= 0) return out
    var sum = 0.0
    for (i in values.indices) {
        sum += values[i]
        if (i >= period) sum -= values[i - period]
        if (i >= period - 1) out[i] = sum / period.toDouble()
    }
    return out
}

private fun computeBollinger(
    closes: DoubleArray,
    period: Int,
    stdMult: Double
): Triple<Array<Double?>, Array<Double?>, Array<Double?>> {
    val upper = arrayOfNulls<Double>(closes.size)
    val mid = arrayOfNulls<Double>(closes.size)
    val lower = arrayOfNulls<Double>(closes.size)
    if (closes.size < period) return Triple(upper, mid, lower)

    for (i in (period - 1) until closes.size) {
        var sum = 0.0
        for (j in (i - period + 1)..i) sum += closes[j]
        val mean = sum / period.toDouble()
        var sqSum = 0.0
        for (j in (i - period + 1)..i) {
            val d = closes[j] - mean
            sqSum += d * d
        }
        val std = sqrt(sqSum / period.toDouble())
        mid[i] = mean
        upper[i] = mean + stdMult * std
        lower[i] = mean - stdMult * std
    }
    return Triple(upper, mid, lower)
}

private fun computeCmf(
    highs: DoubleArray,
    lows: DoubleArray,
    closes: DoubleArray,
    volumes: DoubleArray,
    period: Int
): Array<Double?> {
    val n = closes.size
    val out = arrayOfNulls<Double>(n)
    if (n < period) return out

    val mfv = DoubleArray(n) { i ->
        val range = highs[i] - lows[i]
        val mfm = if (range > 1e-9) {
            ((closes[i] - lows[i]) - (highs[i] - closes[i])) / range
        } else {
            0.0
        }
        mfm * volumes[i]
    }

    var sumMfv = 0.0
    var sumVol = 0.0
    for (i in 0 until n) {
        sumMfv += mfv[i]
        sumVol += volumes[i]
        if (i >= period) {
            sumMfv -= mfv[i - period]
            sumVol -= volumes[i - period]
        }
        if (i >= period - 1 && sumVol > 0.0) {
            out[i] = (sumMfv / sumVol).coerceIn(-1.0, 1.0)
        }
    }
    return out
}

private fun computeWilderRsi(closes: DoubleArray, period: Int): Array<Double?> {
    val n = closes.size
    val out = arrayOfNulls<Double>(n)
    if (n <= period) return out

    var gainSum = 0.0
    var lossSum = 0.0
    for (i in 1..period) {
        val diff = closes[i] - closes[i - 1]
        if (diff > 0.0) gainSum += diff else lossSum += -diff
    }
    var avgGain = gainSum / period.toDouble()
    var avgLoss = lossSum / period.toDouble()
    out[period] = if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgGain / avgLoss))

    for (i in (period + 1) until n) {
        val diff = closes[i] - closes[i - 1]
        val gain = if (diff > 0.0) diff else 0.0
        val loss = if (diff < 0.0) -diff else 0.0
        avgGain = ((avgGain * (period - 1)) + gain) / period.toDouble()
        avgLoss = ((avgLoss * (period - 1)) + loss) / period.toDouble()
        out[i] = if (avgLoss == 0.0) 100.0 else 100.0 - (100.0 / (1.0 + avgGain / avgLoss))
    }
    return out
}

private fun computeStochRsi(
    rsi: Array<Double?>,
    rsiPeriod: Int = 14,
    kSmooth: Int = 3,
    dSmooth: Int = 3
): Pair<Array<Double?>, Array<Double?>> {
    val n = rsi.size
    val raw = arrayOfNulls<Double>(n)
    for (i in (rsiPeriod - 1) until n) {
        var minR = Double.POSITIVE_INFINITY
        var maxR = Double.NEGATIVE_INFINITY
        var validCount = 0
        for (j in (i - rsiPeriod + 1)..i) {
            val v = rsi[j]
            if (v != null && v.isFinite()) {
                if (v < minR) minR = v
                if (v > maxR) maxR = v
                validCount++
            }
        }
        val curr = rsi[i]
        if (validCount == rsiPeriod && curr != null && curr.isFinite()) {
            val span = maxR - minR
            raw[i] = if (span > 1e-9) ((curr - minR) / span * 100.0).coerceIn(0.0, 100.0) else 50.0
        }
    }

    val kLine = smoothNullableSma(raw, kSmooth)
    val dLine = smoothNullableSma(kLine, dSmooth)
    return kLine to dLine
}

private fun smoothNullableSma(values: Array<Double?>, period: Int): Array<Double?> {
    val out = arrayOfNulls<Double>(values.size)
    if (period <= 0 || values.size < period) return out
    for (i in (period - 1) until values.size) {
        var sum = 0.0
        var ok = true
        for (j in (i - period + 1)..i) {
            val v = values[j]
            if (v == null || !v.isFinite()) {
                ok = false
                break
            }
            sum += v
        }
        if (ok) out[i] = sum / period.toDouble()
    }
    return out
}

private fun computeMacd(
    closes: DoubleArray,
    fastPeriod: Int,
    slowPeriod: Int,
    signalPeriod: Int
): Triple<Array<Double?>, Array<Double?>, Array<Double?>> {
    val n = closes.size
    val macdOut = arrayOfNulls<Double>(n)
    val signalOut = arrayOfNulls<Double>(n)
    val histOut = arrayOfNulls<Double>(n)
    if (n < slowPeriod) return Triple(macdOut, signalOut, histOut)

    val emaFast = computeEma(closes, fastPeriod)
    val emaSlow = computeEma(closes, slowPeriod)

    for (i in 0 until n) {
        val f = emaFast[i]
        val s = emaSlow[i]
        if (f != null && s != null) {
            macdOut[i] = f - s
        }
    }

    // Signal EMA over non-null MACD values
    val firstValid = macdOut.indexOfFirst { it != null }
    if (firstValid >= 0 && n - firstValid >= signalPeriod) {
        var initSum = 0.0
        for (i in firstValid until firstValid + signalPeriod) {
            initSum += macdOut[i] ?: 0.0
        }
        var emaSig = initSum / signalPeriod.toDouble()
        val k = 2.0 / (signalPeriod + 1.0)
        val sigStart = firstValid + signalPeriod - 1
        signalOut[sigStart] = emaSig
        histOut[sigStart] = (macdOut[sigStart] ?: 0.0) - emaSig
        for (i in (sigStart + 1) until n) {
            val m = macdOut[i] ?: continue
            emaSig = (m - emaSig) * k + emaSig
            signalOut[i] = emaSig
            histOut[i] = m - emaSig
        }
    }
    return Triple(macdOut, signalOut, histOut)
}

private fun computeEma(values: DoubleArray, period: Int): Array<Double?> {
    val out = arrayOfNulls<Double>(values.size)
    if (values.size < period || period <= 0) return out
    var sum = 0.0
    for (i in 0 until period) sum += values[i]
    var ema = sum / period.toDouble()
    val k = 2.0 / (period + 1.0)
    out[period - 1] = ema
    for (i in period until values.size) {
        ema = (values[i] - ema) * k + ema
        out[i] = ema
    }
    return out
}

// ============================================================================
// FORMATTING HELPERS
// ============================================================================

private fun formatProDate(raw: String): String {
    val clean = raw.trim()
    if (clean.length >= 10 && clean[4] == '-' && clean[7] == '-') {
        val yy = clean.substring(2, 4)
        val mm = clean.substring(5, 7)
        val dd = clean.substring(8, 10)
        return "$dd/$mm/$yy"
    }
    return clean.take(10)
}

private fun formatProCompactVol(volume: Long): String {
    val absVol = abs(volume)
    val sign = if (volume < 0L) "-" else ""
    return when {
        absVol >= 1_000_000_000L -> String.format(Locale.US, "%s%.2fB", sign, absVol / 1_000_000_000.0)
        absVol >= 1_000_000L -> String.format(Locale.US, "%s%.1fM", sign, absVol / 1_000_000.0)
        absVol >= 1_000L -> String.format(Locale.US, "%s%.1fK", sign, absVol / 1_000.0)
        else -> volume.toString()
    }
}
