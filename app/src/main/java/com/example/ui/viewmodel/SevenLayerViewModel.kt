package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AlertStatusLogEntity
import com.example.data.local.DividendEntity
import com.example.data.local.ExperienceMode
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.SettingsDataStore
import com.example.data.local.SignalHistoryEntity
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.data.repository.SevenLayerCoordinator
import com.example.domain.EmpiricalRealismEngine
import com.example.domain.EmpiricalRealismReport
import com.example.domain.IdxIcSector
import com.example.domain.InstitutionalQuantEngine
import com.example.domain.InstitutionalQuantReport
import com.example.domain.IntermarketMacroSummary
import com.example.domain.InverseVolAllocation
import com.example.domain.WalkForwardBacktestResult
import com.example.domain.LiveScorecardSummary
import com.example.domain.MarketBreadthSummary
import com.example.domain.NewsSentimentSummary
import com.example.domain.PortfolioRiskAnalytics
import com.example.domain.RawBar
import com.example.domain.RelativeTwelveFactorRank
import com.example.domain.SectorRotationRow
import com.example.domain.SevenLayerProEngine
import com.example.domain.SevenLayerStockReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SevenLayerUiState(
    val macroNews: NewsSentimentSummary? = null,
    val isLoadingMacroNews: Boolean = false,
    val intermarketMacro: IntermarketMacroSummary? = null,
    val isLoadingIntermarket: Boolean = false,
    val relativeRanks: Map<String, RelativeTwelveFactorRank> = emptyMap(),
    val marketBreadth: MarketBreadthSummary? = null,
    val sectorRotation: List<SectorRotationRow> = emptyList(),
    val buyPackage: List<InverseVolAllocation> = emptyList(),
    val compareTickers: List<String> = emptyList(),
    val activeStockReport: SevenLayerStockReport? = null,
    val activeQuantReport: InstitutionalQuantReport? = null,
    val activeRealismReport: EmpiricalRealismReport? = null,
    val isLoadingStockReport: Boolean = false,
    val portfolioRisk: PortfolioRiskAnalytics? = null,
    val isLoadingPortfolioRisk: Boolean = false,
    val liveScorecard: LiveScorecardSummary? = null,
    val isLoadingScorecard: Boolean = false,
    val walkForwardResult: WalkForwardBacktestResult? = null,
    val isRunningWalkForward: Boolean = false,
    val feedbackBanner: String? = null
)

private data class MarketSnapshotComputation(
    val relativeRanks: Map<String, RelativeTwelveFactorRank>,
    val marketBreadth: MarketBreadthSummary,
    val sectorRotation: List<SectorRotationRow>,
    val buyPackage: List<InverseVolAllocation>
)

class SevenLayerViewModel(
    private val coordinator: SevenLayerCoordinator,
    private val settingsDataStore: SettingsDataStore
) : ViewModel() {

    private val _uiState = MutableStateFlow(SevenLayerUiState())
    val uiState: StateFlow<SevenLayerUiState> = _uiState.asStateFlow()

    private var marketSnapshotJob: Job? = null
    private var detailReportJob: Job? = null
    private var intermarketJob: Job? = null
    private var walkForwardJob: Job? = null
    private var macroNewsJob: Job? = null
    private var portfolioRiskJob: Job? = null
    private var liveScorecardJob: Job? = null
    private var lastDetailTicker: String? = null

    val signalHistory: StateFlow<List<SignalHistoryEntity>> = coordinator.observeSignalHistory()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val alertStatusLogs: StateFlow<List<AlertStatusLogEntity>> = coordinator.observeAlertStatusLogs()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val dividends: StateFlow<List<DividendEntity>> = coordinator.observeDividends()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private var hasTriggeredInitialMacroNews = false

    init {
        viewModelScope.launch {
            val prefs = runCatching { settingsDataStore.settingsFlow.first() }.getOrNull()
            if (prefs?.appLockEnabled != true) {
                hasTriggeredInitialMacroNews = true
                refreshMacroNews(forceRefresh = false)
            }
        }
    }

    fun ensureInitialMacroNewsLoaded() {
        if (!hasTriggeredInitialMacroNews && _uiState.value.macroNews == null && !_uiState.value.isLoadingMacroNews) {
            hasTriggeredInitialMacroNews = true
            refreshMacroNews(forceRefresh = false)
        }
    }

    fun setExperienceMode(mode: ExperienceMode) {
        viewModelScope.launch {
            settingsDataStore.saveExperienceMode(mode)
        }
    }

    fun selectCapitalPreset(capitalIdr: Double) {
        viewModelScope.launch {
            settingsDataStore.saveCapitalPreset(capitalIdr)
        }
    }

    fun refreshMacroNews(forceRefresh: Boolean = true) {
        macroNewsJob?.cancel()
        macroNewsJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMacroNews = true) }
            val summary = runCatching { coordinator.fetchMacroNewsSummary(forceRefresh) }.getOrNull()
            _uiState.update { it.copy(macroNews = summary, isLoadingMacroNews = false) }
        }
    }

    fun refreshIntermarketMacro(forceRefresh: Boolean = false) {
        if (!forceRefresh && (_uiState.value.intermarketMacro != null || _uiState.value.isLoadingIntermarket)) {
            return
        }
        intermarketJob?.cancel()
        intermarketJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingIntermarket = true) }
            val summary = runCatching { coordinator.fetchIntermarketMacroSummary(forceRefresh) }.getOrNull()
            _uiState.update { current ->
                current.copy(
                    intermarketMacro = summary ?: current.intermarketMacro,
                    isLoadingIntermarket = false
                )
            }
        }
    }

    fun runWalkForwardPortfolioBacktest(capitalIdr: Double) {
        if (_uiState.value.isRunningWalkForward) return
        walkForwardJob?.cancel()
        walkForwardJob = viewModelScope.launch {
            _uiState.update { it.copy(isRunningWalkForward = true) }
            val result = runCatching { coordinator.runWalkForwardPortfolioBacktest(capitalIdr) }.getOrNull()
            _uiState.update { current ->
                current.copy(
                    walkForwardResult = result ?: current.walkForwardResult,
                    isRunningWalkForward = false
                )
            }
        }
    }

    /**
     * Dipanggil otomatis ketika daftar Screener atau Rezim IHSG diperbarui:
     * Debounced 350ms + dijalankan pada Dispatchers.Default agar progressive scan
     * tidak memicu spam CPU atau penulisan Room berulang di Main Thread.
     */
    fun onMarketSnapshotUpdated(
        items: List<ScreenerItemDto>,
        regime: RegimeResponse?,
        capitalIdr: Double
    ) {
        if (items.isEmpty()) return
        marketSnapshotJob?.cancel()
        marketSnapshotJob = viewModelScope.launch {
            delay(350L)
            val computed = withContext(Dispatchers.Default) {
                val ranks = coordinator.computeFastCrossSectionalRanks(items)
                val breadth = SevenLayerProEngine.computeMarketBreadthAndRegimeRules(items, regime)
                val sectors = SevenLayerProEngine.computeSectorRotation(items)
                val pkg = SevenLayerProEngine.buildBuyPackage(items, capitalIdr, regime, maxStocks = 4)
                MarketSnapshotComputation(
                    relativeRanks = ranks,
                    marketBreadth = breadth,
                    sectorRotation = sectors,
                    buyPackage = pkg
                )
            }
            _uiState.update {
                it.copy(
                    relativeRanks = computed.relativeRanks,
                    marketBreadth = computed.marketBreadth,
                    sectorRotation = computed.sectorRotation,
                    buyPackage = computed.buyPackage
                )
            }
            coordinator.logQualifiedSignals(items, computed.relativeRanks)
        }
    }

    fun loadSevenLayerReportForDetail(
        detail: StockDetailResponse,
        regime: RegimeResponse?,
        forceRefreshNews: Boolean = false,
        capitalIdr: Double = 100_000_000.0,
        universeItems: List<ScreenerItemDto> = emptyList()
    ) {
        detailReportJob?.cancel()
        val incomingTicker = detail.ticker.trim().uppercase()
        val isTickerSwitch = lastDetailTicker != null && lastDetailTicker != incomingTicker
        lastDetailTicker = incomingTicker
        detailReportJob = viewModelScope.launch {
            _uiState.update { current ->
                if (isTickerSwitch) {
                    current.copy(
                        activeStockReport = null,
                        activeQuantReport = null,
                        activeRealismReport = null,
                        isLoadingStockReport = true
                    )
                } else {
                    current.copy(isLoadingStockReport = true)
                }
            }
            val barsDeferred = async(Dispatchers.Default) {
                detail.candles.mapNotNull { c ->
                    val close = c.close?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
                    val open = c.open?.takeIf { it.isFinite() && it > 0.0 } ?: close
                    val high = c.high?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtLeast(maxOf(open, close))
                        ?: maxOf(open, close)
                    val low = c.low?.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(minOf(open, close))
                        ?: minOf(open, close)
                    RawBar(
                        timestamp = c.timestamp,
                        open = open,
                        high = high,
                        low = low,
                        close = close,
                        volume = (c.volume ?: 0L).coerceAtLeast(0L)
                    )
                }
            }
            val quantDeferred = async(Dispatchers.Default) {
                runCatching {
                    val bars = barsDeferred.await()
                    val sector = IdxIcSector.fromRawSector(detail.sector)
                    val isFca = detail.board?.let { b ->
                        b.contains("FCA", ignoreCase = true) || b.contains("Pemantauan", ignoreCase = true)
                    } ?: false
                    InstitutionalQuantEngine.analyze(
                        ticker = detail.ticker,
                        bars = bars,
                        fundamental = detail.fundamental,
                        sector = sector,
                        currentPrice = detail.price,
                        capitalIdr = capitalIdr,
                        isFca = isFca
                    )
                }.getOrNull()
            }
            val report = runCatching {
                coordinator.buildSevenLayerReport(detail, regime, forceRefreshNews)
            }.getOrNull()
            val realismDeferred = async(Dispatchers.Default) {
                runCatching {
                    val bars = barsDeferred.await()
                    val orderVal = if (capitalIdr.isFinite() && capitalIdr > 0.0) capitalIdr else 10_000_000.0
                    EmpiricalRealismEngine.evaluate(
                        detail = detail,
                        bars = bars,
                        universeItems = universeItems,
                        regime = regime,
                        orderValueIdr = orderVal,
                        hasNews = report?.newsSummary?.articles?.isNotEmpty() == true
                    )
                }.getOrNull()
            }
            val quantReport = quantDeferred.await()
            val realismReport = realismDeferred.await()
            _uiState.update {
                it.copy(
                    activeStockReport = report,
                    activeQuantReport = quantReport,
                    activeRealismReport = realismReport,
                    isLoadingStockReport = false
                )
            }
        }
    }

    fun toggleCompareTicker(ticker: String) {
        val clean = ticker.trim().uppercase()
        _uiState.update { current ->
            val list = current.compareTickers.toMutableList()
            if (list.contains(clean)) {
                list.remove(clean)
            } else {
                if (list.size >= 3) list.removeAt(0)
                list.add(clean)
            }
            current.copy(compareTickers = list)
        }
    }

    fun refreshPortfolioRisk(positions: List<PortfolioPositionEntity>, totalCapitalIdr: Double) {
        portfolioRiskJob?.cancel()
        portfolioRiskJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingPortfolioRisk = true) }
            val risk = runCatching {
                coordinator.computePortfolioRiskAnalytics(positions, totalCapitalIdr)
            }.getOrNull()
            _uiState.update {
                it.copy(portfolioRisk = risk, isLoadingPortfolioRisk = false)
            }
        }
    }

    fun refreshLiveScorecard() {
        liveScorecardJob?.cancel()
        liveScorecardJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingScorecard = true) }
            val sc = runCatching { coordinator.evaluateAndBuildLiveScorecard() }.getOrNull()
            _uiState.update {
                it.copy(liveScorecard = sc, isLoadingScorecard = false)
            }
        }
    }

    fun emitFeedback(message: String) {
        _uiState.update { it.copy(feedbackBanner = message) }
    }

    fun clearFeedback() {
        _uiState.update { it.copy(feedbackBanner = null) }
    }
}
