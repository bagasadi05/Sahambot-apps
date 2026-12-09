package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.BacktestRunEntity
import com.example.data.local.BacktestTradeEntity
import com.example.data.local.TradingProfile
import com.example.domain.BeiPricing
import com.example.ui.components.AiTradingProfileSelector
import com.example.ui.components.EmptyStateCard
import com.example.ui.components.EquityCurveAndDrawdownCard
import com.example.ui.components.OfflineCacheBanner
import com.example.ui.components.ThreeProfileComparisonCard
import com.example.ui.components.WarningBanner
import com.example.ui.theme.CoralBearish
import com.example.ui.theme.CoralSurface
import com.example.ui.theme.CyanMuted
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.ElevatedNavy
import com.example.ui.theme.EmeraldBullish
import com.example.ui.theme.EmeraldSurface
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.LocalTerminalColors
import com.example.ui.theme.MetricValueStyle
import com.example.ui.theme.MonoLabelSmallStyle
import com.example.ui.theme.PriceHeadlineStyle
import com.example.ui.theme.SlateSurface
import com.example.ui.theme.SubtleSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.WarmAmber
import com.example.ui.viewmodel.BacktestSectionUiState
import com.example.ui.viewmodel.StrategyPerformanceMetrics
import java.util.Locale

private enum class TradeLogFilter(val label: String, val tag: String) {
    ALL("Semua", "backtest_filter_all"),
    WINS("Menang", "backtest_filter_win"),
    LOSSES("Kalah", "backtest_filter_loss")
}

@Composable
fun BacktestScreen(
    uiState: BacktestSectionUiState,
    onSelectStrategy: (TradingProfile) -> Unit,
    onRunBacktest: (String) -> Unit,
    onRunPresetBatch: () -> Unit,
    onCompareAllProfiles: (String) -> Unit,
    onDeleteRun: (String) -> Unit,
    onClearStrategyHistory: () -> Unit,
    onOpenTicker: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var tickerInput by rememberSaveable { mutableStateOf("") }
    var tradeFilter by rememberSaveable { mutableStateOf(TradeLogFilter.ALL) }
    var showAllTrades by rememberSaveable { mutableStateOf(false) }
    var showClearHistoryDialog by remember { mutableStateOf(false) }

    if (showClearHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showClearHistoryDialog = false },
            containerColor = SlateSurface,
            title = {
                Text(
                    text = "Hapus Semua Riwayat?",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary
                )
            },
            text = {
                Text(
                    text = "Seluruh ${uiState.runs.size} riwayat backtest untuk strategi ${uiState.selectedStrategy.label} akan dihapus permanen.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showClearHistoryDialog = false
                        onClearStrategyHistory()
                    }
                ) {
                    Text(
                        text = "Hapus Semua",
                        fontWeight = FontWeight.Bold,
                        color = CoralBearish
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearHistoryDialog = false }) {
                    Text(text = "Batal", color = TextSecondary)
                }
            }
        )
    }

    val filteredTrades = remember(uiState.trades, tradeFilter) {
        when (tradeFilter) {
            TradeLogFilter.ALL -> uiState.trades
            TradeLogFilter.WINS -> uiState.trades.filter { it.isWin }
            TradeLogFilter.LOSSES -> uiState.trades.filter { !it.isWin }
        }
    }
    val visibleTrades = if (showAllTrades) filteredTrades else filteredTrades.take(25)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("backtest_screen_list"),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Fresh Visual Strategy & Simulation Runner Card
        item(key = "backtest_runner_card", contentType = "runner_card") {
            val isDark = LocalTerminalColors.current.isDark
            Card(
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = SlateSurface),
                elevation = CardDefaults.cardElevation(defaultElevation = if (isDark) 0.dp else 1.5.dp),
                border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f))
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    if (!isDark) {
                        Image(
                            painter = painterResource(id = R.drawable.img_header_fresh_bg_1795834258906),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            alpha = 0.34f,
                            modifier = Modifier.matchParentSize()
                        )
                    }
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
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = if (isDark) ElevatedNavy else SlateSurface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, ElectricCyan.copy(alpha = 0.25f)),
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(id = R.drawable.ic_backtest_lab),
                                            contentDescription = null,
                                            tint = Color.Unspecified,
                                            modifier = Modifier.size(21.dp)
                                        )
                                    }
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "Backtest Strategi",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary
                                    )
                                    Text(
                                        text = "Historis 2Th • Net fee BEI",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = TextSecondary
                                    )
                                }
                            }
                            FilledTonalButton(
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onRunPresetBatch()
                                },
                                enabled = !uiState.isRunning,
                                shape = CircleShape,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = CyanMuted,
                                    contentColor = ElectricCyan
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("backtest_run_batch_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = "5 Populer",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                    AiTradingProfileSelector(
                        selectedProfile = uiState.selectedStrategy,
                        onSelectProfile = { profile ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelectStrategy(profile)
                        },
                        compact = true
                    )

                    val ruleCaption = when (uiState.selectedStrategy) {
                        TradingProfile.DEFENSIVE -> "SMA20/50/200 + ADX≥20 • TP 1,8× • SL 1,0× • 20H"
                        TradingProfile.SWING -> "SMA20/50 + MACD/ADX • TP 1,5× • SL 1,0× • 15H"
                        TradingProfile.AGGRESSIVE -> "Momentum + Vol Spike • TP 1,3× • SL 0,9× • 10H"
                    }
                    Text(
                        text = ruleCaption,
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = tickerInput,
                            onValueChange = {
                                tickerInput = it.uppercase().replace(Regex("[^A-Z0-9]"), "").take(6)
                            },
                            placeholder = { Text("Kode saham (BBCA, BRIS)", color = TextMuted) },
                            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = ElectricCyan) },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            enabled = !uiState.isRunning,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                imeAction = ImeAction.Done
                            ),
                            keyboardActions = KeyboardActions(
                                onDone = {
                                    if (tickerInput.length >= 3 && !uiState.isRunning) {
                                        onRunBacktest(tickerInput)
                                    }
                                }
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = ElectricCyan,
                                unfocusedBorderColor = HairlineBorder,
                                focusedContainerColor = SubtleSurface,
                                unfocusedContainerColor = SubtleSurface
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("backtest_ticker_input")
                        )
                        Button(
                            onClick = {
                                if (tickerInput.length >= 3) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onRunBacktest(tickerInput)
                                }
                            },
                            enabled = tickerInput.length >= 3 && !uiState.isRunning,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ElectricCyan,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .heightIn(min = 52.dp)
                                .testTag("backtest_run_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Uji", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                    }

                    // Single-line scrollable quick preset tickers
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf("BRIS", "TLKM", "ICBP", "KLBF", "ANTM", "BBCA").forEach { preset ->
                            val selected = tickerInput.equals(preset, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                enabled = !uiState.isRunning,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    tickerInput = preset
                                    onRunBacktest(preset)
                                },
                                shape = CircleShape,
                                label = {
                                    Text(
                                        preset,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = SlateSurface,
                                    labelColor = TextSecondary,
                                    selectedContainerColor = ElectricCyan,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = !uiState.isRunning,
                                    selected = selected,
                                    borderColor = HairlineBorder.copy(alpha = 0.8f),
                                    selectedBorderColor = Color.Transparent
                                ),
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("backtest_quick_$preset")
                            )
                        }
                    }

                    if (uiState.isRunning) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                color = ElectricCyan,
                                trackColor = ElevatedNavy,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = uiState.runningProgressLabel ?: "Menjalankan simulasi...",
                                style = MaterialTheme.typography.bodySmall,
                                color = ElectricCyan
                            )
                        }
                    }
                }
            }
        }
        }

        if (!uiState.feedbackMessage.isNullOrBlank()) {
            item(key = "backtest_feedback_banner", contentType = "feedback_banner") { OfflineCacheBanner(message = uiState.feedbackMessage) }
        }

        if (!uiState.errorMessage.isNullOrBlank()) {
            item(key = "backtest_error_banner", contentType = "error_banner") {
                WarningBanner(
                    title = "Simulasi Gagal",
                    message = uiState.errorMessage,
                    isCritical = true
                )
            }
        }

        // 2. 3-Profile Strategy Comparison Board
        if (uiState.profileComparisons.isNotEmpty()) {
            item(key = "backtest_three_profile_card", contentType = "three_profile_comparison") {
                ThreeProfileComparisonCard(
                    comparisons = uiState.profileComparisons,
                    selectedStrategy = uiState.selectedStrategy,
                    isRunning = uiState.isRunning,
                    onSelectStrategy = onSelectStrategy,
                    onCompareAllProfiles = { onCompareAllProfiles(tickerInput) }
                )
            }
        }

        // 3. Performance Metrics & Interactive Equity Curve
        if (uiState.runs.isEmpty()) {
            item(key = "backtest_empty_state", contentType = "empty_state") {
                EmptyStateCard(
                    icon = Icons.Rounded.Science,
                    title = "Belum Ada Simulasi ${uiState.selectedStrategy.label}",
                    subtitle = "Pilih saham di atas atau jalankan uji 5 emiten populer sekaligus.",
                    actionLabel = if (!uiState.isRunning) "Uji 5 Populer" else null,
                    onAction = if (!uiState.isRunning) {
                        {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onRunPresetBatch()
                        }
                    } else null
                )
            }
        } else {
            item(key = "backtest_winrate_card", contentType = "winrate_card") {
                WinRatePerformanceCard(
                    strategy = uiState.selectedStrategy,
                    metrics = uiState.metrics
                )
            }

            if (uiState.equityCurve.size >= 2) {
                item(key = "backtest_equity_curve", contentType = "equity_curve") {
                    EquityCurveAndDrawdownCard(
                        strategy = uiState.selectedStrategy,
                        equityCurve = uiState.equityCurve,
                        metrics = uiState.metrics
                    )
                }
            }

            // 4. Stored Simulation Runs per Ticker
            item(key = "backtest_runs_header", contentType = "section_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Hasil Emiten",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        Surface(
                            color = ElectricCyan.copy(alpha = 0.14f),
                            shape = CircleShape
                        ) {
                            Text(
                                text = uiState.runs.size.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = ElectricCyan,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                    TextButton(
                        onClick = { showClearHistoryDialog = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("backtest_clear_strategy_button")
                    ) {
                        Text(
                            text = "Hapus Semua",
                            style = MaterialTheme.typography.labelMedium,
                            color = CoralBearish
                        )
                    }
                }
            }

            items(uiState.runs, key = { it.runId }, contentType = { "backtest_run_card" }) { run ->
                BacktestRunCard(
                    run = run,
                    onOpenTicker = { onOpenTicker(run.ticker) },
                    onDelete = { onDeleteRun(run.runId) },
                    modifier = Modifier.animateItem()
                )
            }

            // 5. Historical Simulated Trades Ledger
            if (uiState.trades.isNotEmpty()) {
                item(key = "backtest_trades_header", contentType = "section_header") {
                    Column(
                        modifier = Modifier.padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Riwayat Trade",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Surface(
                                color = SubtleSurface,
                                shape = CircleShape
                            ) {
                                Text(
                                    text = filteredTrades.size.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextSecondary,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TradeLogFilter.entries.forEach { filter ->
                                val selected = tradeFilter == filter
                                FilterChip(
                                    selected = selected,
                                    onClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        tradeFilter = filter
                                    },
                                    shape = CircleShape,
                                    label = {
                                        Text(
                                            text = filter.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            maxLines = 1
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = SlateSurface,
                                        labelColor = TextSecondary,
                                        selectedContainerColor = CyanMuted,
                                        selectedLabelColor = ElectricCyan
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = HairlineBorder.copy(alpha = 0.55f),
                                        selectedBorderColor = Color.Transparent
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag(filter.tag)
                                )
                            }
                        }
                    }
                }

                items(visibleTrades, key = { "trade_${it.id}" }, contentType = { "simulated_trade_row" }) { trade ->
                    SimulatedTradeRowCard(
                        trade = trade,
                        onOpenTicker = { onOpenTicker(trade.ticker) },
                        modifier = Modifier.animateItem()
                    )
                }

                if (filteredTrades.size > 25) {
                    item(key = "backtest_toggle_all_trades", contentType = "action_button") {
                        OutlinedButton(
                            onClick = { showAllTrades = !showAllTrades },
                            shape = CircleShape,
                            border = BorderStroke(1.dp, HairlineBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("backtest_toggle_all_trades")
                        ) {
                            Text(
                                text = if (showAllTrades) "Ringkas Riwayat" else "Lihat Semua (${filteredTrades.size})",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = ElectricCyan
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WinRatePerformanceCard(
    strategy: TradingProfile,
    metrics: StrategyPerformanceMetrics
) {
    val winColor = when {
        metrics.winRatePct >= 55.0 -> EmeraldBullish
        metrics.winRatePct >= 45.0 -> WarmAmber
        else -> CoralBearish
    }
    val pfColor = when {
        metrics.profitFactor >= 1.5 -> EmeraldBullish
        metrics.profitFactor >= 1.0 -> WarmAmber
        else -> CoralBearish
    }
    val winFraction by animateFloatAsState(
        targetValue = (metrics.winRatePct / 100.0).toFloat().coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 450),
        label = "win_rate_bar_anim"
    )

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("backtest_winrate_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = ElevatedNavy),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.55f))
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
                Text(
                    text = "Win Rate • ${strategy.label}",
                    style = MaterialTheme.typography.labelLarge,
                    color = ElectricCyan
                )
                Surface(
                    color = SubtleSurface,
                    shape = CircleShape
                ) {
                    Text(
                        text = "${metrics.totalTrades} Trade • ${metrics.totalRuns} Emiten",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = String.format(Locale.US, "%.1f%%", metrics.winRatePct),
                    style = PriceHeadlineStyle,
                    color = winColor
                )
                Text(
                    text = "${metrics.wins} Menang • ${metrics.losses} Kalah",
                    style = MaterialTheme.typography.labelLarge,
                    color = TextPrimary
                )
            }

            // Win vs Loss animated visual ratio bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(CoralBearish.copy(alpha = 0.4f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(winFraction)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(EmeraldBullish)
                )
            }

            HorizontalDivider(color = HairlineBorder.copy(alpha = 0.55f))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BacktestMetricCell(
                    label = "Profit Factor",
                    value = BeiPricing.formatDecimal(metrics.profitFactor),
                    color = pfColor,
                    modifier = Modifier.weight(1f)
                )
                BacktestMetricCell(
                    label = "Expectancy",
                    value = BeiPricing.formatPercent(metrics.expectancyPct),
                    color = if (metrics.expectancyPct >= 0.0) EmeraldBullish else CoralBearish,
                    modifier = Modifier.weight(1f)
                )
                BacktestMetricCell(
                    label = "Avg Net",
                    value = BeiPricing.formatPercent(metrics.avgReturnNetPct),
                    color = if (metrics.avgReturnNetPct >= 0.0) EmeraldBullish else CoralBearish,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BacktestMetricCell(
                    label = "Avg Hold",
                    value = String.format(Locale.US, "%.1f H", metrics.avgHoldingDays),
                    color = TextPrimary,
                    modifier = Modifier.weight(1f)
                )
                BacktestMetricCell(
                    label = "Terbaik",
                    value = BeiPricing.formatPercent(metrics.bestTradePct),
                    color = EmeraldBullish,
                    modifier = Modifier.weight(1f)
                )
                BacktestMetricCell(
                    label = "Terburuk",
                    value = BeiPricing.formatPercent(metrics.worstTradePct),
                    color = CoralBearish,
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExitBadge("TP1 ${metrics.tp1HitCount}", EmeraldBullish, EmeraldSurface, Modifier.weight(1f))
                ExitBadge("SL ${metrics.slHitCount}", CoralBearish, CoralSurface, Modifier.weight(1f))
                ExitBadge("Horizon ${metrics.horizonExitCount}", WarmAmber, SubtleSurface, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun BacktestMetricCell(
    label: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = SubtleSurface,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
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
                text = value,
                style = MetricValueStyle,
                color = color,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ExitBadge(text: String, fg: Color, bg: Color, modifier: Modifier = Modifier) {
    Surface(
        color = bg,
        shape = CircleShape,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BacktestRunCard(
    run: BacktestRunEntity,
    onOpenTicker: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val winColor = if (run.winRatePct >= 50.0) EmeraldBullish else CoralBearish
    val cumColor = if (run.cumulativeReturnPct >= 0.0) EmeraldBullish else CoralBearish

    Card(
        onClick = onOpenTicker,
        modifier = modifier
            .fillMaxWidth()
            .testTag("backtest_run_${run.ticker}"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = SlateSurface),
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.45f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = run.ticker,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = ElectricCyan
                    )
                    Surface(
                        color = winColor.copy(alpha = 0.15f),
                        shape = CircleShape
                    ) {
                        Text(
                            text = "WR ${String.format(Locale.US, "%.0f%%", run.winRatePct)}",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = winColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "${run.wins}W/${run.losses}L • ${run.sampleDays}H",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("backtest_delete_${run.ticker}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "Hapus simulasi ${run.ticker}",
                        tint = TextMuted,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Surface(
                color = SubtleSurface,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.padding(end = 4.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RunStatCell("Profit Factor", BeiPricing.formatDecimal(run.profitFactor), TextPrimary, Modifier.weight(1f))
                    RunStatCell("Kumulatif", BeiPricing.formatPercent(run.cumulativeReturnPct), cumColor, Modifier.weight(1f))
                    RunStatCell("Max DD", "-${String.format(Locale.US, "%.1f%%", run.maxDrawdownPct)}", WarmAmber, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun RunStatCell(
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
            style = MonoLabelSmallStyle,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun SimulatedTradeRowCard(
    trade: BacktestTradeEntity,
    onOpenTicker: () -> Unit,
    modifier: Modifier = Modifier
) {
    val retColor = if (trade.isWin) EmeraldBullish else CoralBearish
    val reasonColor = when (trade.exitReason) {
        "TP1" -> EmeraldBullish
        "SL" -> CoralBearish
        else -> WarmAmber
    }

    Surface(
        onClick = onOpenTicker,
        color = SubtleSurface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, HairlineBorder.copy(alpha = 0.38f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = trade.ticker,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Surface(
                        color = reasonColor.copy(alpha = 0.15f),
                        shape = CircleShape
                    ) {
                        Text(
                            text = trade.exitReason,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = reasonColor,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = "${trade.holdingDays}H",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }
                Text(
                    text = "${BeiPricing.formatPriceIdr(trade.entryPrice)} → ${BeiPricing.formatPriceIdr(trade.exitPrice)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${trade.entryDate} → ${trade.exitDate}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                color = retColor.copy(alpha = 0.14f),
                shape = CircleShape
            ) {
                Text(
                    text = BeiPricing.formatPercent(trade.netReturnPct),
                    style = MetricValueStyle,
                    fontWeight = FontWeight.Bold,
                    color = retColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }
    }
}
