package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.BacktestRunEntity
import com.example.data.local.BacktestTradeEntity
import com.example.data.local.TradingProfile
import com.example.data.repository.StockRepository
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class EquityPoint(
    val stepIndex: Int,
    val ticker: String,
    val date: String,
    val tradeReturnPct: Double,
    val equityPct: Double,
    val drawdownPct: Double
)

data class StrategyPerformanceMetrics(
    val totalRuns: Int = 0,
    val totalTrades: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val winRatePct: Double = 0.0,
    val profitFactor: Double = 0.0,
    val avgReturnNetPct: Double = 0.0,
    val expectancyPct: Double = 0.0,
    val cumulativeReturnPct: Double = 0.0,
    val maxDrawdownPct: Double = 0.0,
    val bestTradePct: Double? = null,
    val worstTradePct: Double? = null,
    val avgHoldingDays: Double = 0.0,
    val tp1HitCount: Int = 0,
    val slHitCount: Int = 0,
    val horizonExitCount: Int = 0
)

data class ProfileComparisonSummary(
    val profile: TradingProfile,
    val metrics: StrategyPerformanceMetrics,
    val equityCurve: List<EquityPoint>,
    val isBestStrategy: Boolean = false
)

data class BacktestSectionUiState(
    val selectedStrategy: TradingProfile = TradingProfile.SWING,
    val metrics: StrategyPerformanceMetrics = StrategyPerformanceMetrics(),
    val equityCurve: List<EquityPoint> = emptyList(),
    val profileComparisons: List<ProfileComparisonSummary> = emptyList(),
    val runs: List<BacktestRunEntity> = emptyList(),
    val trades: List<BacktestTradeEntity> = emptyList(),
    val isRunning: Boolean = false,
    val runningProgressLabel: String? = null,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null
)

private data class BacktestTransientState(
    val isRunning: Boolean = false,
    val runningProgressLabel: String? = null,
    val feedbackMessage: String? = null,
    val errorMessage: String? = null
)

class BacktestViewModel(
    private val repository: StockRepository
) : ViewModel() {

    private val _selectedStrategy = MutableStateFlow(TradingProfile.SWING)
    private val _transient = MutableStateFlow(BacktestTransientState())
    private var simulationJob: Job? = null

    init {
        viewModelScope.launch {
            val initialProfile = repository.settingsFlow.first().tradingProfile
            _selectedStrategy.value = initialProfile
        }
    }

    val uiState: StateFlow<BacktestSectionUiState> = combine(
        _selectedStrategy,
        repository.allBacktestRunsFlow,
        repository.allBacktestTradesFlow,
        _transient
    ) { strategy, allRuns, allTrades, transient ->
        val runsByProfile = allRuns.groupBy { it.strategyProfile }
        val tradesByProfile = allTrades.groupBy { it.strategyProfile }

        val selectedRuns = runsByProfile[strategy.name].orEmpty()
        val selectedTrades = tradesByProfile[strategy.name].orEmpty()
        val selectedEquity = buildEquityCurve(selectedTrades)
        val selectedMetrics = computeStrategyMetrics(selectedRuns, selectedTrades, selectedEquity)

        val rawComparisons = TradingProfile.entries.map { profile ->
            val pRuns = runsByProfile[profile.name].orEmpty()
            val pTrades = tradesByProfile[profile.name].orEmpty()
            val pEquity = buildEquityCurve(pTrades)
            val pMetrics = computeStrategyMetrics(pRuns, pTrades, pEquity)
            ProfileComparisonSummary(
                profile = profile,
                metrics = pMetrics,
                equityCurve = pEquity
            )
        }
        val bestProfile = rawComparisons
            .filter { it.metrics.totalTrades > 0 }
            .maxByOrNull { summary ->
                (summary.metrics.expectancyPct * 2.0) +
                    (summary.metrics.profitFactor * 1.5) -
                    (summary.metrics.maxDrawdownPct * 0.08)
            }?.profile

        val comparisons = rawComparisons.map { item ->
            item.copy(isBestStrategy = bestProfile != null && item.profile == bestProfile)
        }

        BacktestSectionUiState(
            selectedStrategy = strategy,
            metrics = selectedMetrics,
            equityCurve = selectedEquity,
            profileComparisons = comparisons,
            runs = selectedRuns,
            trades = selectedTrades,
            isRunning = transient.isRunning,
            runningProgressLabel = transient.runningProgressLabel,
            feedbackMessage = transient.feedbackMessage,
            errorMessage = transient.errorMessage
        )
    }.flowOn(Dispatchers.Default).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = BacktestSectionUiState()
    )

    fun selectStrategy(profile: TradingProfile) {
        _selectedStrategy.value = profile
        _transient.update { it.copy(feedbackMessage = null, errorMessage = null) }
    }

    fun runBacktestForTicker(rawTicker: String) {
        val clean = rawTicker.uppercase().trim().removeSuffix(".JK")
        if (clean.length < 3) {
            _transient.update { it.copy(errorMessage = "Masukkan kode saham IDX valid (cth: BRIS, TLKM).", feedbackMessage = null) }
            return
        }
        val strategy = _selectedStrategy.value
        simulationJob?.cancel()
        simulationJob = viewModelScope.launch {
            _transient.value = BacktestTransientState(
                isRunning = true,
                runningProgressLabel = "Mensimulasikan $clean (${strategy.label})..."
            )
            val result = repository.runAndPersistBacktest(clean, strategy)
            result.fold(
                onSuccess = { run ->
                    val winText = if (run.totalTrades > 0) {
                        "${run.totalTrades} trade • Win Rate ${String.format(java.util.Locale.US, "%.1f%%", run.winRatePct)}"
                    } else {
                        "0 sinyal valid dalam 2 tahun terakhir"
                    }
                    _transient.value = BacktestTransientState(
                        feedbackMessage = "Simulasi ${run.ticker} (${strategy.label}) tersimpan di Room: $winText"
                    )
                },
                onFailure = { err ->
                    _transient.value = BacktestTransientState(
                        errorMessage = err.message ?: "Gagal menjalankan backtest untuk $clean."
                    )
                }
            )
        }
    }

    fun compareAllProfiles(rawTicker: String = "") {
        val clean = rawTicker.uppercase().trim().removeSuffix(".JK")
        val targetTickers = if (clean.length >= 3) listOf(clean) else DEFAULT_COMPARE_TICKERS
        simulationJob?.cancel()
        simulationJob = viewModelScope.launch {
            var completed = 0
            var totalTrades = 0
            var lastError: String? = null
            targetTickers.forEachIndexed { idx, ticker ->
                _transient.value = BacktestTransientState(
                    isRunning = true,
                    runningProgressLabel = "Membandingkan 3 profil (${idx + 1}/${targetTickers.size}): $ticker..."
                )
                try {
                    val res = repository.runAndPersistBacktestAllProfiles(ticker)
                    res.onSuccess { runs ->
                        completed++
                        totalTrades += runs.sumOf { it.totalTrades }
                    }.onFailure { err ->
                        lastError = err.message
                    }
                } catch (e: CancellationException) {
                    throw e
                }
            }
            if (completed > 0) {
                val label = if (targetTickers.size == 1) targetTickers.first() else "$completed emiten"
                _transient.value = BacktestTransientState(
                    feedbackMessage = "Perbandingan 3 profil ($label) selesai • $totalTrades trade tersimpan di Room."
                )
            } else {
                _transient.value = BacktestTransientState(
                    errorMessage = lastError ?: "Gagal membandingkan 3 profil. Periksa koneksi internet."
                )
            }
        }
    }

    fun runPresetBatch(tickers: List<String> = DEFAULT_PRESET_TICKERS) {
        val strategy = _selectedStrategy.value
        simulationJob?.cancel()
        simulationJob = viewModelScope.launch {
            var completed = 0
            var totalTradesAdded = 0
            var lastError: String? = null
            tickers.forEachIndexed { index, ticker ->
                _transient.value = BacktestTransientState(
                    isRunning = true,
                    runningProgressLabel = "Simulasi ${index + 1}/${tickers.size}: $ticker (${strategy.label})..."
                )
                try {
                    val res = repository.runAndPersistBacktest(ticker, strategy)
                    res.onSuccess { run ->
                        completed++
                        totalTradesAdded += run.totalTrades
                    }.onFailure { err ->
                        lastError = err.message
                    }
                } catch (e: CancellationException) {
                    throw e
                }
            }
            if (completed > 0) {
                _transient.value = BacktestTransientState(
                    feedbackMessage = "Selesai mensimulasikan $completed/${tickers.size} emiten (${strategy.label}) • $totalTradesAdded trade tersimpan di Room."
                )
            } else {
                _transient.value = BacktestTransientState(
                    errorMessage = lastError ?: "Gagal menjalankan simulasi batch. Periksa koneksi internet."
                )
            }
        }
    }

    fun deleteRun(runId: String) {
        viewModelScope.launch {
            repository.deleteBacktestRun(runId)
            _transient.update { it.copy(feedbackMessage = "Riwayat simulasi dihapus dari database lokal.", errorMessage = null) }
        }
    }

    fun clearSelectedStrategyHistory() {
        val strategy = _selectedStrategy.value
        viewModelScope.launch {
            repository.clearStrategyBacktests(strategy)
            _transient.update {
                it.copy(
                    feedbackMessage = "Seluruh riwayat backtest strategi ${strategy.label} dibersihkan.",
                    errorMessage = null
                )
            }
        }
    }

    companion object {
        val DEFAULT_PRESET_TICKERS = listOf("BRIS", "TLKM", "ICBP", "KLBF", "ANTM")
        val DEFAULT_COMPARE_TICKERS = listOf("BRIS", "TLKM", "ICBP")

        internal fun buildEquityCurve(trades: List<BacktestTradeEntity>): List<EquityPoint> {
            if (trades.isEmpty()) return emptyList()
            val chronological = trades.sortedWith(
                compareBy<BacktestTradeEntity>({ it.exitDate }, { it.entryDate }, { it.id })
            )
            val points = ArrayList<EquityPoint>(chronological.size + 1)
            points.add(
                EquityPoint(
                    stepIndex = 0,
                    ticker = "START",
                    date = chronological.first().entryDate,
                    tradeReturnPct = 0.0,
                    equityPct = 0.0,
                    drawdownPct = 0.0
                )
            )
            var equityFactor = 1.0
            var peakFactor = 1.0
            chronological.forEachIndexed { idx, trade ->
                val stepReturn = (trade.netReturnPct / 100.0).coerceIn(-0.95, 5.0)
                equityFactor *= (1.0 + stepReturn)
                if (equityFactor > peakFactor) {
                    peakFactor = equityFactor
                }
                val equityPct = (equityFactor - 1.0) * 100.0
                val drawdownPct = if (peakFactor > 0.0) {
                    ((equityFactor - peakFactor) / peakFactor) * 100.0
                } else {
                    0.0
                }
                points.add(
                    EquityPoint(
                        stepIndex = idx + 1,
                        ticker = trade.ticker,
                        date = trade.exitDate,
                        tradeReturnPct = trade.netReturnPct,
                        equityPct = equityPct,
                        drawdownPct = drawdownPct.coerceAtMost(0.0)
                    )
                )
            }
            return points
        }

        internal fun computeStrategyMetrics(
            runs: List<BacktestRunEntity>,
            trades: List<BacktestTradeEntity>,
            equityCurve: List<EquityPoint> = buildEquityCurve(trades)
        ): StrategyPerformanceMetrics {
            if (trades.isEmpty()) {
                return StrategyPerformanceMetrics(totalRuns = runs.size)
            }
            val totalTrades = trades.size
            val wins = trades.count { it.isWin }
            val losses = totalTrades - wins
            val winRatePct = (wins.toDouble() / totalTrades) * 100.0

            val grossWin = trades.filter { it.netReturnPct > 0.0 }.sumOf { it.netReturnPct }
            val grossLoss = trades.filter { it.netReturnPct <= 0.0 }.sumOf { abs(it.netReturnPct) }
            val profitFactor = when {
                grossLoss <= 1e-6 -> if (grossWin > 0.0) 9.99 else 0.0
                else -> (grossWin / grossLoss).coerceAtMost(9.99)
            }

            val avgReturn = trades.map { it.netReturnPct }.average()
            val avgWin = if (wins > 0) grossWin / wins else 0.0
            val avgLoss = if (losses > 0) grossLoss / losses else 0.0
            val expectancyPct = ((wins.toDouble() / totalTrades) * avgWin) - ((losses.toDouble() / totalTrades) * avgLoss)
            val cumulativeReturnPct = equityCurve.lastOrNull()?.equityPct ?: 0.0
            val maxDrawdownPct = equityCurve.minOfOrNull { it.drawdownPct }?.let { abs(it) } ?: 0.0

            return StrategyPerformanceMetrics(
                totalRuns = runs.size,
                totalTrades = totalTrades,
                wins = wins,
                losses = losses,
                winRatePct = winRatePct,
                profitFactor = profitFactor,
                avgReturnNetPct = avgReturn,
                expectancyPct = expectancyPct,
                cumulativeReturnPct = cumulativeReturnPct,
                maxDrawdownPct = max(0.0, maxDrawdownPct),
                bestTradePct = trades.maxOfOrNull { it.netReturnPct },
                worstTradePct = trades.minOfOrNull { it.netReturnPct },
                avgHoldingDays = trades.map { it.holdingDays.toDouble() }.average(),
                tp1HitCount = trades.count { it.exitReason == "TP1" },
                slHitCount = trades.count { it.exitReason == "SL" },
                horizonExitCount = trades.count { it.exitReason == "HORIZON" }
            )
        }
    }
}
