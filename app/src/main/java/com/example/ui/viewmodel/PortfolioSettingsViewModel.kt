package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import com.example.SahamBotApplication
import androidx.lifecycle.viewModelScope
import com.example.ai.AiPortfolioAudit
import com.example.ai.AiUiState
import com.example.ai.GeminiStockAnalyzer
import com.example.data.local.AppThemeMode
import com.example.data.local.DataSourceMode
import com.example.data.local.ExperienceMode
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.SettingsDataStore
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.local.WatchlistEntity
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockbitStatusDto
import com.example.data.remote.TrackerReportResponse
import com.example.data.repository.HealthCheckResult
import com.example.data.repository.RepoResult
import com.example.data.repository.StockRepository
import com.example.domain.BeiPricing
import com.example.notifications.PriceAlertNotifier
import com.example.notifications.SahamBotMessagingService
import com.example.workers.LiveSignalMonitorService
import com.example.workers.MarketAutomationScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PortfolioSummary(
    val matchedPositions: List<PortfolioPositionEntity> = emptyList(),
    val activeOpenOrders: List<PortfolioPositionEntity> = emptyList(),
    val expiredDayOrders: List<PortfolioPositionEntity> = emptyList(),
    val totalInvestedIdr: Double = 0.0,
    val totalMarketValueNetIdr: Double = 0.0,
    val totalNetPnlIdr: Double = 0.0,
    val totalNetPnlPct: Double = 0.0,
    val realizedTrades: List<RealizedTradeEntity> = emptyList(),
    val totalRealizedPnlIdr: Double = 0.0,
    val realizedWins: Int = 0,
    val realizedLosses: Int = 0
)

data class TrackerUiState(
    val reportState: UiLoadState<TrackerReportResponse> = UiLoadState.Idle,
    val isEvaluating: Boolean = false,
    val feedback: String? = null
)

data class PriceAlertUiState(
    val isChecking: Boolean = false,
    val lastCheckedAtMillis: Long? = null,
    val statusBanner: String? = null,
    val latestTriggeredBanner: PriceAlertEntity? = null
)

sealed interface HealthTestState {
    data object Idle : HealthTestState
    data object Testing : HealthTestState
    data class Connected(val result: HealthCheckResult) : HealthTestState
    data class Failed(val errorMessage: String) : HealthTestState
}

data class SettingsUiState(
    val dataSourceMode: DataSourceMode = DataSourceMode.STANDALONE_YAHOO,
    val baseUrlInput: String = "",
    val apiKeyInput: String = "",
    val backupBaseUrlInput: String = "",
    val backupApiKeyInput: String = "",
    val capitalInput: String = "2500000",
    val freeBalanceInput: String = "",
    val riskPctInput: String = "1.0",
    val syariahOnlyDefault: Boolean = true,
    val tradingProfile: TradingProfile = TradingProfile.SWING,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val hidePortfolioBalance: Boolean = false,
    val appLockEnabled: Boolean = false,
    val backgroundAlertsEnabled: Boolean = true,
    val backgroundAlertsMarketHoursOnly: Boolean = true,
    val isBackupBusy: Boolean = false,
    val healthTestState: HealthTestState = HealthTestState.Idle,
    val savedBanner: String? = null,
    val experienceMode: ExperienceMode = ExperienceMode.PEMULA,
    val autoMorningReportEnabled: Boolean = true,
    val autoClosingReportEnabled: Boolean = true,
    val dividendExDateReminderEnabled: Boolean = true,
    val layakAlarmEnabled: Boolean = true,
    val layakAlarmInsistent: Boolean = true,
    val layakAlarmIncludeTactical: Boolean = false,
    val liveMonitorServiceEnabled: Boolean = false,
    val stockbitAccessToken: String = "",
    val stockbitRefreshToken: String = "",
    val stockbitStatus: StockbitStatusDto? = null,
    val isCheckingStockbit: Boolean = false,
    val overlayBandarEnabled: Boolean = true,
    val overlayForensicEnabled: Boolean = true,
    val overlayLiquidityEnabled: Boolean = true,
    val overlayShadowMode: Boolean = true,
    val overlaySectorRegimeEnabled: Boolean = true,
    val overlayCalendarEnabled: Boolean = true,
    val overlayPortfolioRiskEnabled: Boolean = true
)

class PortfolioSettingsViewModel(
    private val repository: StockRepository,
    private val geminiAnalyzer: GeminiStockAnalyzer,
    private val settingsDataStore: SettingsDataStore? = null,
    private val appContext: Context? = null
) : ViewModel() {

    val watchlist: StateFlow<List<WatchlistEntity>> = repository.watchlistFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val portfolioSummary: StateFlow<PortfolioSummary> = combine(
        repository.portfolioFlow,
        repository.realizedTradesFlow
    ) { all, realizedTrades ->
        val todayWib = BeiPricing.currentWibDateIso()
        val matched = all.filter { it.status == "MATCHED" }
        val openAll = all.filter { it.status != "MATCHED" }
        val expiredDay = openAll.filter {
            it.orderValidity == "DAY" && BeiPricing.isDayOrderExpired(it.orderDateWib, todayWib)
        }
        val activeOpen = openAll.filterNot {
            it.orderValidity == "DAY" && BeiPricing.isDayOrderExpired(it.orderDateWib, todayWib)
        }

        var totalCost = 0.0
        var totalNetVal = 0.0
        matched.forEach { pos ->
            val shares = pos.lots * BeiPricing.SHARES_PER_LOT
            val cost = shares * pos.entryPrice * (1.0 + BeiPricing.BUY_FEE_RATE)
            val refPrice = pos.lastPrice?.takeIf { it > 0.0 } ?: pos.entryPrice
            val netVal = shares * refPrice * (1.0 - BeiPricing.SELL_FEE_RATE)
            totalCost += cost
            totalNetVal += netVal
        }
        val netPnl = totalNetVal - totalCost
        val netPct = if (totalCost > 0.0) (netPnl / totalCost) * 100.0 else 0.0

        val totalRealized = realizedTrades.sumOf { it.realizedPnlIdr }
        val wins = realizedTrades.count { it.realizedPnlIdr >= 0.0 }
        val losses = realizedTrades.count { it.realizedPnlIdr < 0.0 }

        PortfolioSummary(
            matchedPositions = matched,
            activeOpenOrders = activeOpen,
            expiredDayOrders = expiredDay,
            totalInvestedIdr = totalCost,
            totalMarketValueNetIdr = totalNetVal,
            totalNetPnlIdr = netPnl,
            totalNetPnlPct = netPct,
            realizedTrades = realizedTrades,
            totalRealizedPnlIdr = totalRealized,
            realizedWins = wins,
            realizedLosses = losses
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PortfolioSummary())

    val priceAlerts: StateFlow<List<PriceAlertEntity>> = repository.priceAlertsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activePriceAlertCount: StateFlow<Int> = repository.activePriceAlertCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _priceAlertUiState = MutableStateFlow(PriceAlertUiState())
    val priceAlertUiState: StateFlow<PriceAlertUiState> = _priceAlertUiState.asStateFlow()

    private val _trackerState = MutableStateFlow(TrackerUiState())
    val trackerState: StateFlow<TrackerUiState> = _trackerState.asStateFlow()

    private val _settingsState = MutableStateFlow(SettingsUiState())
    val settingsState: StateFlow<SettingsUiState> = _settingsState.asStateFlow()

    val settingsFlow: StateFlow<UserSettings> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val loadedSettingsFlow: StateFlow<UserSettings?> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _aiAuditState = MutableStateFlow<AiUiState<AiPortfolioAudit>>(AiUiState.Idle)
    val aiAuditState: StateFlow<AiUiState<AiPortfolioAudit>> = _aiAuditState.asStateFlow()

    private val _stockbitStatus = MutableStateFlow<StockbitStatusDto?>(null)
    val stockbitStatus: StateFlow<StockbitStatusDto?> = _stockbitStatus.asStateFlow()

    private val _isCheckingStockbit = MutableStateFlow(false)
    val isCheckingStockbit: StateFlow<Boolean> = _isCheckingStockbit.asStateFlow()

    private var trackerJob: Job? = null
    private var evaluateTrackerJob: Job? = null
    private var aiAuditJob: Job? = null
    private var alertCheckJob: Job? = null
    private var backupJob: Job? = null
    private var healthTestJob: Job? = null
    private var stockbitActionJob: Job? = null
    private var lastProxyConfig: Triple<DataSourceMode, String, String>? = null
    private var hasInitializedSettings = false

    init {
        viewModelScope.launch {
            var lastPrefsCapitalIdr: Double? = null
            var lastPrefsFreeBalanceIdr: Double? = null
            repository.settingsFlow.collect { prefs ->
                com.example.data.remote.DynamicServerClient.configureFailover(prefs.backupBaseUrl, prefs.backupApiKey)
                val proxyConfig = Triple(prefs.dataSourceMode, prefs.baseUrl.trim(), prefs.apiKey.trim())
                if (proxyConfig != lastProxyConfig) {
                    lastProxyConfig = proxyConfig
                    geminiAnalyzer.configureServerProxy(prefs.dataSourceMode, prefs.baseUrl, prefs.apiKey)
                }
                val externalCapitalChanged = lastPrefsCapitalIdr != null &&
                    lastPrefsCapitalIdr != prefs.defaultCapitalIdr
                lastPrefsCapitalIdr = prefs.defaultCapitalIdr
                val externalFreeBalanceChanged = lastPrefsFreeBalanceIdr != null &&
                    lastPrefsFreeBalanceIdr != prefs.freeBalanceIdr
                lastPrefsFreeBalanceIdr = prefs.freeBalanceIdr
                val isFirstInit = !hasInitializedSettings
                hasInitializedSettings = true
                if (!isFirstInit && _settingsState.value.tradingProfile != prefs.tradingProfile) {
                    aiAuditJob?.cancel()
                    _aiAuditState.value = AiUiState.Idle
                }
                _settingsState.update { current ->
                    if (isFirstInit) {
                        current.copy(
                            dataSourceMode = prefs.dataSourceMode,
                            baseUrlInput = prefs.baseUrl,
                            apiKeyInput = prefs.apiKey,
                            backupBaseUrlInput = prefs.backupBaseUrl,
                            backupApiKeyInput = prefs.backupApiKey,
                            capitalInput = prefs.defaultCapitalIdr.toLong().toString(),
                            freeBalanceInput = if (prefs.freeBalanceIdr > 0.0) prefs.freeBalanceIdr.toLong().toString() else "",
                            riskPctInput = prefs.defaultRiskPct.toString(),
                            syariahOnlyDefault = prefs.syariahOnlyDefault,
                            tradingProfile = prefs.tradingProfile,
                            themeMode = prefs.themeMode,
                            hidePortfolioBalance = prefs.hidePortfolioBalance,
                            appLockEnabled = prefs.appLockEnabled,
                            backgroundAlertsEnabled = prefs.backgroundAlertsEnabled,
                            backgroundAlertsMarketHoursOnly = prefs.backgroundAlertsMarketHoursOnly,
                            experienceMode = prefs.experienceMode,
                            autoMorningReportEnabled = prefs.autoMorningReportEnabled,
                            autoClosingReportEnabled = prefs.autoClosingReportEnabled,
                            dividendExDateReminderEnabled = prefs.dividendExDateReminderEnabled,
                            layakAlarmEnabled = prefs.layakAlarmEnabled,
                            layakAlarmInsistent = prefs.layakAlarmInsistent,
                            layakAlarmIncludeTactical = prefs.layakAlarmIncludeTactical,
                            liveMonitorServiceEnabled = prefs.liveMonitorServiceEnabled,
                            stockbitAccessToken = prefs.stockbitAccessToken,
                            stockbitRefreshToken = prefs.stockbitRefreshToken,
                            overlayBandarEnabled = prefs.overlayBandarEnabled,
                            overlayForensicEnabled = prefs.overlayForensicEnabled,
                            overlayLiquidityEnabled = prefs.overlayLiquidityEnabled,
                            overlayShadowMode = prefs.overlayShadowMode,
                            overlaySectorRegimeEnabled = prefs.overlaySectorRegimeEnabled,
                            overlayCalendarEnabled = prefs.overlayCalendarEnabled,
                            overlayPortfolioRiskEnabled = prefs.overlayPortfolioRiskEnabled
                        )
                    } else {
                        current.copy(
                            dataSourceMode = prefs.dataSourceMode,
                            capitalInput = if (externalCapitalChanged) {
                                prefs.defaultCapitalIdr.toLong().toString()
                            } else {
                                current.capitalInput
                            },
                            freeBalanceInput = if (externalFreeBalanceChanged) {
                                if (prefs.freeBalanceIdr > 0.0) prefs.freeBalanceIdr.toLong().toString() else ""
                            } else {
                                current.freeBalanceInput
                            },
                            syariahOnlyDefault = prefs.syariahOnlyDefault,
                            tradingProfile = prefs.tradingProfile,
                            themeMode = prefs.themeMode,
                            hidePortfolioBalance = prefs.hidePortfolioBalance,
                            appLockEnabled = prefs.appLockEnabled,
                            backgroundAlertsEnabled = prefs.backgroundAlertsEnabled,
                            backgroundAlertsMarketHoursOnly = prefs.backgroundAlertsMarketHoursOnly,
                            experienceMode = prefs.experienceMode,
                            autoMorningReportEnabled = prefs.autoMorningReportEnabled,
                            autoClosingReportEnabled = prefs.autoClosingReportEnabled,
                            dividendExDateReminderEnabled = prefs.dividendExDateReminderEnabled,
                            layakAlarmEnabled = prefs.layakAlarmEnabled,
                            layakAlarmInsistent = prefs.layakAlarmInsistent,
                            layakAlarmIncludeTactical = prefs.layakAlarmIncludeTactical,
                            liveMonitorServiceEnabled = prefs.liveMonitorServiceEnabled,
                            stockbitAccessToken = prefs.stockbitAccessToken,
                            stockbitRefreshToken = prefs.stockbitRefreshToken,
                            overlayBandarEnabled = prefs.overlayBandarEnabled,
                            overlayForensicEnabled = prefs.overlayForensicEnabled,
                            overlayLiquidityEnabled = prefs.overlayLiquidityEnabled,
                            overlayShadowMode = prefs.overlayShadowMode,
                            overlaySectorRegimeEnabled = prefs.overlaySectorRegimeEnabled,
                            overlayCalendarEnabled = prefs.overlayCalendarEnabled,
                            overlayPortfolioRiskEnabled = prefs.overlayPortfolioRiskEnabled
                        )
                    }
                }
            }
        }

        // Observe live triggered alerts from screener/detail/manual checks for instant in-app banner
        viewModelScope.launch {
            repository.triggeredAlertsEvents.collect { newlyTriggered ->
                newlyTriggered.firstOrNull()?.let { latest ->
                    _priceAlertUiState.update {
                        it.copy(
                            latestTriggeredBanner = latest,
                            statusBanner = "Alert ${latest.ticker} terpicu di ${BeiPricing.formatPriceIdr(latest.triggeredPrice ?: latest.targetPrice)}!"
                        )
                    }
                }
            }
        }

    }

    fun removeFromWatchlist(ticker: String) {
        viewModelScope.launch { repository.removeWatchlist(ticker) }
    }

    fun addManualPosition(
        ticker: String,
        name: String,
        isSyariah: Boolean,
        status: String,
        orderValidity: String,
        lots: Int,
        rawEntryPrice: Double,
        rawStopLoss: Double,
        rawTp1: Double,
        notes: String
    ) {
        val cleanTicker = ticker.uppercase().trim().removeSuffix(".JK")
        if (cleanTicker.isEmpty() || lots <= 0 || rawEntryPrice <= 0.0) return
        val roundedEntry = BeiPricing.roundToBeiFraction(rawEntryPrice)
        val roundedSl = if (rawStopLoss > 0) BeiPricing.roundToBeiFraction(rawStopLoss) else 0.0
        val roundedTp = if (rawTp1 > 0) BeiPricing.roundToBeiFraction(rawTp1) else 0.0

        viewModelScope.launch {
            repository.addPortfolioPosition(
                PortfolioPositionEntity(
                    ticker = cleanTicker,
                    name = name.ifBlank { cleanTicker },
                    isSyariah = isSyariah,
                    status = status,
                    orderValidity = if (status == "MATCHED") "GTC" else orderValidity,
                    lots = lots,
                    entryPrice = roundedEntry,
                    stopLoss = roundedSl,
                    takeProfit1 = roundedTp,
                    orderDateWib = BeiPricing.currentWibDateIso(),
                    lastPrice = roundedEntry,
                    notes = notes.trim()
                )
            )
        }
    }

    fun markOrderMatched(position: PortfolioPositionEntity) {
        viewModelScope.launch {
            repository.markPositionMatched(position.id, position.lastPrice ?: position.entryPrice)
        }
    }

    fun updatePosition(
        position: PortfolioPositionEntity,
        lots: Int,
        rawEntryPrice: Double,
        rawStopLoss: Double,
        rawTp1: Double,
        notes: String
    ) {
        if (lots <= 0 || rawEntryPrice <= 0.0) return
        val roundedEntry = BeiPricing.roundToBeiFraction(rawEntryPrice)
        val roundedSl = if (rawStopLoss > 0.0) BeiPricing.roundToBeiFraction(rawStopLoss) else 0.0
        val roundedTp = if (rawTp1 > 0.0) BeiPricing.roundToBeiFraction(rawTp1) else 0.0
        viewModelScope.launch {
            repository.updatePortfolioPosition(
                position.copy(
                    lots = lots,
                    entryPrice = roundedEntry,
                    stopLoss = roundedSl,
                    takeProfit1 = roundedTp,
                    notes = notes.trim()
                )
            )
        }
    }

    fun averageDownPosition(
        position: PortfolioPositionEntity,
        addedLots: Int,
        rawBuyPrice: Double,
        notes: String
    ) {
        val computed = computeAverageDownResult(
            existingLots = position.lots,
            existingEntryPrice = position.entryPrice,
            addedLots = addedLots,
            rawBuyPrice = rawBuyPrice
        ) ?: return
        val (totalLots, weightedAvg, buyRounded) = computed
        viewModelScope.launch {
            repository.updatePortfolioPosition(
                position.copy(
                    lots = totalLots,
                    entryPrice = weightedAvg,
                    lastPrice = position.lastPrice ?: buyRounded,
                    notes = notes.trim()
                )
            )
        }
    }

    fun closePosition(
        position: PortfolioPositionEntity,
        sellLots: Int,
        rawSellPrice: Double,
        notes: String
    ) {
        if (sellLots <= 0 || rawSellPrice <= 0.0) return
        viewModelScope.launch {
            repository.closePortfolioPosition(
                position = position,
                sellLots = sellLots,
                sellPrice = rawSellPrice,
                notes = notes
            )
        }
    }

    fun deletePosition(id: Long) {
        viewModelScope.launch { repository.deletePortfolioPosition(id) }
    }

    fun deleteRealizedTrade(id: Long) {
        viewModelScope.launch { repository.deleteRealizedTrade(id) }
    }

    fun addDividend(
        ticker: String,
        stockName: String = "",
        lots: Int,
        dividendPerShare: Double,
        taxPct: Double = 10.0,
        payDateWib: String,
        notes: String = ""
    ) {
        val cleanTicker = ticker.uppercase().trim().removeSuffix(".JK")
        if (cleanTicker.length < 3 || lots <= 0 || dividendPerShare <= 0.0) return
        viewModelScope.launch {
            repository.addDividend(
                rawTicker = cleanTicker,
                stockName = stockName,
                lots = lots,
                dividendPerShare = dividendPerShare,
                taxPct = taxPct,
                payDateWib = payDateWib,
                notes = notes
            )
            _settingsState.update {
                it.copy(savedBanner = "Dividen $cleanTicker ($lots lot) berhasil dicatat ke kalender.")
            }
        }
    }

    fun deleteDividend(id: Long) {
        viewModelScope.launch {
            repository.deleteDividend(id)
            _settingsState.update {
                it.copy(savedBanner = "Catatan dividen dihapus.")
            }
        }
    }

    // --- Price Alerts Actions ---

    fun createPriceAlert(
        ticker: String,
        stockName: String,
        condition: String,
        targetPrice: Double,
        notes: String = ""
    ) {
        val cleanTicker = ticker.uppercase().trim().removeSuffix(".JK")
        if (cleanTicker.length < 3 || targetPrice <= 0.0) return
        val roundedTarget = BeiPricing.roundToBeiFraction(targetPrice)
        viewModelScope.launch {
            repository.createPriceAlert(
                rawTicker = cleanTicker,
                stockName = stockName.ifBlank { cleanTicker },
                condition = condition,
                targetPrice = roundedTarget,
                notes = notes
            )
            val dir = if (condition.equals("BELOW", ignoreCase = true)) "≤" else "≥"
            _priceAlertUiState.update {
                it.copy(statusBanner = "Alert $cleanTicker ($dir ${BeiPricing.formatPriceIdr(roundedTarget)}) berhasil disimpan.")
            }
        }
    }

    fun togglePriceAlert(id: Long, active: Boolean) {
        viewModelScope.launch {
            repository.togglePriceAlert(id, active)
        }
    }

    fun deletePriceAlert(id: Long) {
        viewModelScope.launch {
            repository.deletePriceAlert(id)
        }
    }

    fun checkPriceAlertsNow() {
        alertCheckJob?.cancel()
        lateinit var currentJob: Job
        currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _priceAlertUiState.update { it.copy(isChecking = true, statusBanner = null) }
            try {
                val result = repository.checkAllActivePriceAlertsNow()
                if (alertCheckJob === currentJob) {
                    _priceAlertUiState.update { state ->
                        result.fold(
                            onSuccess = { summary ->
                                val msg = when {
                                    summary.checkedTickers == 0 -> "Tidak ada alert aktif untuk diperiksa."
                                    summary.triggeredAlerts.isNotEmpty() ->
                                        "${summary.triggeredAlerts.size} alert terpicu dari ${summary.checkedTickers} saham diperiksa!"
                                    else -> "Selesai cek ${summary.checkedTickers} saham — belum ada target harga yang tersentuh."
                                }
                                state.copy(
                                    isChecking = false,
                                    lastCheckedAtMillis = summary.checkedAtMillis,
                                    statusBanner = msg
                                )
                            },
                            onFailure = { err ->
                                state.copy(
                                    isChecking = false,
                                    statusBanner = err.message ?: "Gagal memeriksa alert harga."
                                )
                            }
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (alertCheckJob === currentJob) {
                    _priceAlertUiState.update {
                        it.copy(
                            isChecking = false,
                            statusBanner = e.message ?: "Gagal memeriksa alert harga."
                        )
                    }
                }
            } finally {
                if (alertCheckJob === currentJob) {
                    _priceAlertUiState.update { it.copy(isChecking = false) }
                }
            }
        }
        alertCheckJob = currentJob
        currentJob.start()
    }

    fun dismissTriggeredAlertBanner() {
        _priceAlertUiState.update { it.copy(latestTriggeredBanner = null) }
    }

    fun refreshTrackerReport() {
        trackerJob?.cancel()
        lateinit var currentJob: Job
        currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _trackerState.update { it.copy(reportState = UiLoadState.Loading, feedback = null) }
            val result = try {
                repository.fetchTrackerReport()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RepoResult.Error(e.message ?: "Gagal memuat laporan tracker.")
            }
            if (trackerJob === currentJob) {
                _trackerState.update { state ->
                    state.copy(
                        reportState = when (result) {
                            is RepoResult.Success -> UiLoadState.Ready(result.data)
                            is RepoResult.StandaloneModeNotice -> UiLoadState.StandaloneNotice(result.message)
                            is RepoResult.NeedsConfiguration -> UiLoadState.NeedsConfig(result.message)
                            is RepoResult.Error -> UiLoadState.Error(result.message)
                        }
                    )
                }
            }
        }
        trackerJob = currentJob
        currentJob.start()
    }

    fun evaluateTracker() {
        if (evaluateTrackerJob?.isActive == true) return
        lateinit var currentJob: Job
        currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _trackerState.update { it.copy(isEvaluating = true, feedback = null) }
            try {
                val res = repository.evaluateTracker()
                if (evaluateTrackerJob === currentJob) {
                    _trackerState.update {
                        it.copy(
                            isEvaluating = false,
                            feedback = res.fold(
                                onSuccess = { resp -> resp.message ?: "Evaluasi akurasi selesai (${resp.updatedCount ?: 0} diperbarui)" },
                                onFailure = { err -> err.message ?: "Gagal mengevaluasi tracker" }
                            )
                        )
                    }
                    if (res.isSuccess) refreshTrackerReport()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (evaluateTrackerJob === currentJob) {
                    _trackerState.update {
                        it.copy(
                            isEvaluating = false,
                            feedback = e.message ?: "Gagal mengevaluasi tracker"
                        )
                    }
                }
            } finally {
                if (evaluateTrackerJob === currentJob) {
                    _trackerState.update { it.copy(isEvaluating = false) }
                }
            }
        }
        evaluateTrackerJob = currentJob
        currentJob.start()
    }

    // --- Settings Actions ---

    fun onDataSourceModeSelected(mode: DataSourceMode) {
        _settingsState.update { it.copy(dataSourceMode = mode, savedBanner = null) }
        viewModelScope.launch {
            repository.saveDataSourceMode(mode)
            _trackerState.update { it.copy(reportState = UiLoadState.Idle) }
            if (mode == DataSourceMode.SAHAM_BOT_SERVER && _settingsState.value.baseUrlInput.isNotBlank()) {
                syncFcmTokenAsync()
            }
        }
    }

    fun onBaseUrlChanged(value: String) {
        _settingsState.update { it.copy(baseUrlInput = value, savedBanner = null) }
    }

    fun onApiKeyChanged(value: String) {
        _settingsState.update { it.copy(apiKeyInput = value, savedBanner = null) }
    }

    fun onBackupBaseUrlChanged(value: String) {
        _settingsState.update { it.copy(backupBaseUrlInput = value, savedBanner = null) }
    }

    fun onBackupApiKeyChanged(value: String) {
        _settingsState.update { it.copy(backupApiKeyInput = value, savedBanner = null) }
    }

    fun onCapitalChanged(value: String) {
        val digits = value.filter { it.isDigit() }
        _settingsState.update { it.copy(capitalInput = digits, savedBanner = null) }
    }

    fun onFreeBalanceChanged(value: String) {
        val digits = value.filter { it.isDigit() }
        _settingsState.update { it.copy(freeBalanceInput = digits, savedBanner = null) }
    }

    fun saveFreeBalanceIdr(balanceIdr: Double) {
        val sanitized = balanceIdr.coerceAtLeast(0.0)
        _settingsState.update {
            it.copy(
                freeBalanceInput = if (sanitized > 0.0) sanitized.toLong().toString() else "",
                savedBanner = null
            )
        }
        viewModelScope.launch {
            repository.saveFreeBalanceIdr(sanitized)
        }
    }

    fun onRiskPctChanged(value: String) {
        val sb = StringBuilder()
        var hasDot = false
        for (ch in value) {
            if (ch.isDigit()) {
                sb.append(ch)
            } else if (ch == '.' && !hasDot) {
                hasDot = true
                sb.append(ch)
            }
        }
        _settingsState.update { it.copy(riskPctInput = sb.toString(), savedBanner = null) }
    }

    fun onSyariahDefaultChanged(enabled: Boolean) {
        _settingsState.update {
            it.copy(
                syariahOnlyDefault = enabled,
                savedBanner = if (enabled) {
                    "Filter Syariah (DES OJK) aktif di Screener."
                } else {
                    "Filter Syariah dimatikan — Screener menampilkan seluruh saham IDX (termasuk Non-Syariah)."
                }
            )
        }
        viewModelScope.launch {
            repository.setSyariahOnlyDefault(enabled)
        }
    }

    fun onTradingProfileSelected(profile: TradingProfile) {
        _settingsState.update { it.copy(tradingProfile = profile, savedBanner = null) }
        viewModelScope.launch {
            repository.saveTradingProfile(profile)
        }
    }

    fun onThemeModeSelected(mode: AppThemeMode) {
        _settingsState.update { it.copy(themeMode = mode, savedBanner = null) }
        viewModelScope.launch {
            repository.saveThemeMode(mode)
        }
    }

    fun setOnboardingCompleted() {
        viewModelScope.launch {
            repository.setOnboardingCompleted(true)
        }
    }

    fun toggleHidePortfolioBalance() {
        val next = !_settingsState.value.hidePortfolioBalance
        setHidePortfolioBalance(next)
    }

    fun setHidePortfolioBalance(hidden: Boolean) {
        _settingsState.update { it.copy(hidePortfolioBalance = hidden, savedBanner = null) }
        viewModelScope.launch {
            repository.setHidePortfolioBalance(hidden)
        }
    }

    fun setAppLockEnabled(enabled: Boolean) {
        _settingsState.update {
            it.copy(
                appLockEnabled = enabled,
                savedBanner = if (enabled) {
                    "Kunci biometrik/PIN aktif saat membuka aplikasi."
                } else {
                    "Kunci biometrik/PIN dinonaktifkan."
                }
            )
        }
        viewModelScope.launch {
            repository.setAppLockEnabled(enabled)
        }
    }

    fun setBackgroundAlertsEnabled(enabled: Boolean) {
        val marketHoursOnly = _settingsState.value.backgroundAlertsMarketHoursOnly
        _settingsState.update {
            it.copy(
                backgroundAlertsEnabled = enabled,
                savedBanner = if (enabled) {
                    "Pengecekan alert otomatis di latar belakang aktif (tiap ~15 mnt)."
                } else {
                    "Pengecekan alert di latar belakang dimatikan."
                }
            )
        }
        viewModelScope.launch {
            repository.setBackgroundAlerts(enabled = enabled, marketHoursOnly = marketHoursOnly)
        }
    }

    fun setBackgroundAlertsMarketHoursOnly(marketHoursOnly: Boolean) {
        val enabled = _settingsState.value.backgroundAlertsEnabled
        _settingsState.update {
            it.copy(
                backgroundAlertsMarketHoursOnly = marketHoursOnly,
                savedBanner = if (marketHoursOnly) {
                    "Alert latar belakang dibatasi pada jam bursa BEI (Sen–Jum 09:00–16:15 WIB)."
                } else {
                    "Alert latar belakang berjalan sepanjang hari (hemat saat ada alert aktif)."
                }
            )
        }
        viewModelScope.launch {
            repository.setBackgroundAlerts(enabled = enabled, marketHoursOnly = marketHoursOnly)
        }
    }

    private fun resolveAppContext(context: Context?): Context? =
        (context ?: appContext)?.applicationContext

    private fun resolveSettingsDataStore(context: Context?): SettingsDataStore? {
        if (settingsDataStore != null) return settingsDataStore
        val ctx = resolveAppContext(context) ?: return null
        return (ctx as? SahamBotApplication)?.settingsDataStore ?: SettingsDataStore(ctx)
    }

    private fun persistAndSyncAutomation(
        morningEnabled: Boolean,
        closingEnabled: Boolean,
        dividendReminderEnabled: Boolean,
        context: Context?
    ) {
        viewModelScope.launch {
            resolveSettingsDataStore(context)?.setAutoReportsConfig(
                morningEnabled = morningEnabled,
                closingEnabled = closingEnabled,
                dividendReminderEnabled = dividendReminderEnabled
            )
            resolveAppContext(context)?.let { ctx ->
                MarketAutomationScheduler.syncAll(
                    context = ctx,
                    morningEnabled = morningEnabled,
                    closingEnabled = closingEnabled,
                    dividendReminderEnabled = dividendReminderEnabled
                )
            }
        }
    }

    fun setExperienceMode(mode: ExperienceMode, context: Context? = null) {
        _settingsState.update {
            it.copy(
                experienceMode = mode,
                savedBanner = "Mode Pengalaman diatur ke ${mode.label}."
            )
        }
        viewModelScope.launch {
            resolveSettingsDataStore(context)?.saveExperienceMode(mode)
        }
    }

    fun setAutoMorningReportEnabled(enabled: Boolean, context: Context? = null) {
        var closing = true
        var dividend = true
        _settingsState.update { current ->
            closing = current.autoClosingReportEnabled
            dividend = current.dividendExDateReminderEnabled
            current.copy(
                autoMorningReportEnabled = enabled,
                savedBanner = if (enabled) {
                    "Laporan Pagi 08:30 WIB aktif pada hari bursa BEI."
                } else {
                    "Laporan Pagi 08:30 WIB dinonaktifkan."
                }
            )
        }
        persistAndSyncAutomation(
            morningEnabled = enabled,
            closingEnabled = closing,
            dividendReminderEnabled = dividend,
            context = context
        )
    }

    fun setAutoClosingReportEnabled(enabled: Boolean, context: Context? = null) {
        var morning = true
        var dividend = true
        _settingsState.update { current ->
            morning = current.autoMorningReportEnabled
            dividend = current.dividendExDateReminderEnabled
            current.copy(
                autoClosingReportEnabled = enabled,
                savedBanner = if (enabled) {
                    "Laporan Penutupan 16:15 WIB aktif pada hari bursa BEI."
                } else {
                    "Laporan Penutupan 16:15 WIB dinonaktifkan."
                }
            )
        }
        persistAndSyncAutomation(
            morningEnabled = morning,
            closingEnabled = enabled,
            dividendReminderEnabled = dividend,
            context = context
        )
    }

    fun setDividendExDateReminderEnabled(enabled: Boolean, context: Context? = null) {
        var morning = true
        var closing = true
        _settingsState.update { current ->
            morning = current.autoMorningReportEnabled
            closing = current.autoClosingReportEnabled
            current.copy(
                dividendExDateReminderEnabled = enabled,
                savedBanner = if (enabled) {
                    "Pengingat Ex-Date Dividen H-3 & H-1 aktif."
                } else {
                    "Pengingat Ex-Date Dividen H-3 & H-1 dinonaktifkan."
                }
            )
        }
        persistAndSyncAutomation(
            morningEnabled = morning,
            closingEnabled = closing,
            dividendReminderEnabled = enabled,
            context = context
        )
    }

    fun setLayakAlarmEnabled(enabled: Boolean, context: Context? = null) {
        _settingsState.update {
            it.copy(
                layakAlarmEnabled = enabled,
                savedBanner = if (enabled) {
                    "Alarm Sinyal LAYAK aktif — bunyi alarm saat saham baru lolos BUY/ACCUMULATE."
                } else {
                    "Alarm Sinyal LAYAK dinonaktifkan."
                }
            )
        }
        viewModelScope.launch {
            resolveSettingsDataStore(context)?.setLayakAlarmConfig(enabled = enabled)
        }
    }

    fun setLayakAlarmInsistent(insistent: Boolean, context: Context? = null) {
        _settingsState.update {
            it.copy(
                layakAlarmInsistent = insistent,
                savedBanner = if (insistent) {
                    "Bunyi alarm berulang (Insistent) aktif hingga dimatikan."
                } else {
                    "Bunyi alarm diatur 1x bunyi (non-berulang)."
                }
            )
        }
        viewModelScope.launch {
            resolveSettingsDataStore(context)?.setLayakAlarmConfig(insistent = insistent)
        }
    }

    fun setLayakAlarmIncludeTactical(includeTactical: Boolean, context: Context? = null) {
        _settingsState.update {
            it.copy(
                layakAlarmIncludeTactical = includeTactical,
                savedBanner = if (includeTactical) {
                    "Kandidat Taktis (Risk-Off) ikut memicu alarm sinyal."
                } else {
                    "Alarm sinyal hanya untuk kandidat LAYAK (BUY/ACCUMULATE)."
                }
            )
        }
        viewModelScope.launch {
            resolveSettingsDataStore(context)?.setLayakAlarmConfig(includeTactical = includeTactical)
        }
    }

    fun setLiveMonitorServiceEnabled(enabled: Boolean, context: Context? = null) {
        val ctx = resolveAppContext(context)
        if (enabled) {
            val started = if (ctx != null) LiveSignalMonitorService.startSafely(ctx) else true
            if (!started) {
                _settingsState.update {
                    it.copy(
                        liveMonitorServiceEnabled = false,
                        savedBanner = "Android membatasi layanan latar belakang (FGS). Atur Baterai Tanpa Pembatasan lalu coba lagi; pantau otomatis WorkManager tetap aktif."
                    )
                }
                viewModelScope.launch {
                    resolveSettingsDataStore(context)?.setLayakAlarmConfig(liveMonitorEnabled = false)
                }
                return
            }
            _settingsState.update {
                it.copy(
                    liveMonitorServiceEnabled = true,
                    savedBanner = "Mode Pantau Live aktif (Sen–Jum 08:45–16:15 WIB; hemat baterai di luar jam bursa)."
                )
            }
            viewModelScope.launch {
                resolveSettingsDataStore(context)?.setLayakAlarmConfig(liveMonitorEnabled = true)
            }
        } else {
            if (ctx != null) {
                LiveSignalMonitorService.stopSafely(ctx)
            }
            _settingsState.update {
                it.copy(
                    liveMonitorServiceEnabled = false,
                    savedBanner = "Mode Pantau Live dihentikan."
                )
            }
            viewModelScope.launch {
                resolveSettingsDataStore(context)?.setLayakAlarmConfig(liveMonitorEnabled = false)
            }
        }
    }

    fun triggerTestLayakAlarm(context: Context? = null) {
        val ctx = resolveAppContext(context)
        if (ctx != null) {
            PriceAlertNotifier.notifyTestLayakAlarm(ctx, _settingsState.value.layakAlarmInsistent)
            _settingsState.update {
                it.copy(savedBanner = "Tes bunyi alarm dikirim! Ketuk 'Matikan' pada notifikasi untuk menghentikan.")
            }
        } else {
            _settingsState.update {
                it.copy(savedBanner = "Konteks perangkat tidak tersedia untuk tes bunyi alarm.")
            }
        }
    }

    fun setOverlayBandarEnabled(enabled: Boolean) {
        _settingsState.update {
            it.copy(
                overlayBandarEnabled = enabled,
                savedBanner = if (enabled) {
                    "Overlay Bandarmologi 3D/5D diaktifkan."
                } else {
                    "Overlay Bandarmologi 3D/5D dimatikan (kill-switch)."
                }
            )
        }
        viewModelScope.launch {
            repository.setOverlayConfig(bandarEnabled = enabled)
        }
    }

    fun setOverlayForensicEnabled(enabled: Boolean) {
        _settingsState.update {
            it.copy(
                overlayForensicEnabled = enabled,
                savedBanner = if (enabled) {
                    "Overlay Forensik Fundamental diaktifkan."
                } else {
                    "Overlay Forensik Fundamental dimatikan (kill-switch)."
                }
            )
        }
        viewModelScope.launch {
            repository.setOverlayConfig(forensicEnabled = enabled)
        }
    }

    fun setOverlayLiquidityEnabled(enabled: Boolean) {
        _settingsState.update {
            it.copy(
                overlayLiquidityEnabled = enabled,
                savedBanner = if (enabled) {
                    "Guard Likuiditas & Tradeability diaktifkan."
                } else {
                    "Guard Likuiditas & Tradeability dimatikan (kill-switch)."
                }
            )
        }
        viewModelScope.launch {
            repository.setOverlayConfig(liquidityEnabled = enabled)
        }
    }

    fun setOverlayShadowMode(enabled: Boolean) {
        _settingsState.update {
            it.copy(
                overlayShadowMode = enabled,
                savedBanner = if (enabled) {
                    "Shadow Mode aktif (advisory-only, tanpa mengubah verdict/lot v1)."
                } else {
                    "Shadow Mode dimatikan (warning overlay tetap tampil sebagai panduan)."
                }
            )
        }
        viewModelScope.launch {
            repository.setOverlayConfig(shadowMode = enabled)
        }
    }

    fun setOverlaySectorRegimeEnabled(enabled: Boolean) {
        _settingsState.update {
            it.copy(
                overlaySectorRegimeEnabled = enabled,
                savedBanner = if (enabled) {
                    "Overlay Regime Sektor Pure-Market diaktifkan."
                } else {
                    "Overlay Regime Sektor Pure-Market dimatikan (kill-switch)."
                }
            )
        }
        viewModelScope.launch {
            repository.setOverlayConfig(sectorRegimeEnabled = enabled)
        }
    }

    fun setOverlayCalendarEnabled(enabled: Boolean) {
        _settingsState.update {
            it.copy(
                overlayCalendarEnabled = enabled,
                savedBanner = if (enabled) {
                    "Overlay Kalender Event WIB diaktifkan."
                } else {
                    "Overlay Kalender Event WIB dimatikan (kill-switch)."
                }
            )
        }
        viewModelScope.launch {
            repository.setOverlayConfig(calendarEnabled = enabled)
        }
    }

    fun setOverlayPortfolioRiskEnabled(enabled: Boolean) {
        _settingsState.update {
            it.copy(
                overlayPortfolioRiskEnabled = enabled,
                savedBanner = if (enabled) {
                    "Overlay Guard Risiko Portofolio diaktifkan."
                } else {
                    "Overlay Guard Risiko Portofolio dimatikan (kill-switch)."
                }
            )
        }
        viewModelScope.launch {
            repository.setOverlayConfig(portfolioRiskEnabled = enabled)
        }
    }

    fun exportBackupJson(uri: Uri) {
        if (backupJob?.isActive == true) return
        lateinit var currentJob: Job
        currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _settingsState.update { it.copy(isBackupBusy = true, savedBanner = null) }
            try {
                val result = repository.exportBackupJson(uri)
                if (backupJob === currentJob) {
                    _settingsState.update {
                        it.copy(
                            isBackupBusy = false,
                            savedBanner = result.fold(
                                onSuccess = { sum ->
                                    val settingsSuffix = if (sum.settingsRestored) " + Pengaturan & Server" else ""
                                    "Backup JSON tersimpan (${sum.watchlistCount} Watchlist, ${sum.positionsCount} Posisi, ${sum.realizedCount} Jurnal, ${sum.alertsCount} Alert$settingsSuffix)."
                                },
                                onFailure = { err -> err.message ?: "Gagal mengekspor backup JSON." }
                            )
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (backupJob === currentJob) {
                    _settingsState.update {
                        it.copy(
                            isBackupBusy = false,
                            savedBanner = e.message ?: "Gagal mengekspor backup JSON."
                        )
                    }
                }
            } finally {
                if (backupJob === currentJob) {
                    _settingsState.update { it.copy(isBackupBusy = false) }
                }
            }
        }
        backupJob = currentJob
        currentJob.start()
    }

    fun exportPortfolioCsv(uri: Uri) {
        if (backupJob?.isActive == true) return
        lateinit var currentJob: Job
        currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _settingsState.update { it.copy(isBackupBusy = true, savedBanner = null) }
            try {
                val result = repository.exportPortfolioCsv(uri)
                if (backupJob === currentJob) {
                    _settingsState.update {
                        it.copy(
                            isBackupBusy = false,
                            savedBanner = result.fold(
                                onSuccess = { count -> "Ekspor CSV selesai ($count baris posisi & jurnal realisasi)." },
                                onFailure = { err -> err.message ?: "Gagal mengekspor CSV." }
                            )
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (backupJob === currentJob) {
                    _settingsState.update {
                        it.copy(
                            isBackupBusy = false,
                            savedBanner = e.message ?: "Gagal mengekspor CSV."
                        )
                    }
                }
            } finally {
                if (backupJob === currentJob) {
                    _settingsState.update { it.copy(isBackupBusy = false) }
                }
            }
        }
        backupJob = currentJob
        currentJob.start()
    }

    fun importBackupJson(uri: Uri) {
        if (backupJob?.isActive == true) return
        lateinit var currentJob: Job
        currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _settingsState.update { it.copy(isBackupBusy = true, savedBanner = null) }
            try {
                val result = repository.importBackupJson(uri)
                val restoredPrefs = if (result.getOrNull()?.settingsRestored == true) {
                    runCatchingNonCancellation { repository.settingsFlow.first() }.getOrNull()
                } else {
                    null
                }
                if (backupJob === currentJob) {
                    _settingsState.update { current ->
                        val synced = if (restoredPrefs != null) {
                            applyRestoredPreferencesToSettingsUiState(current, restoredPrefs)
                        } else {
                            current
                        }
                        synced.copy(
                            isBackupBusy = false,
                            savedBanner = result.fold(
                                onSuccess = { sum ->
                                    val settingsSuffix = if (sum.settingsRestored) " + Pengaturan & Server" else ""
                                    "Restore berhasil: ${sum.watchlistCount} Watchlist, ${sum.positionsCount} Posisi baru, ${sum.realizedCount} Jurnal baru, ${sum.alertsCount} Alert baru$settingsSuffix."
                                },
                                onFailure = { err -> err.message ?: "Gagal membaca file backup JSON." }
                            )
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (backupJob === currentJob) {
                    _settingsState.update {
                        it.copy(
                            isBackupBusy = false,
                            savedBanner = e.message ?: "Gagal membaca file backup JSON."
                        )
                    }
                }
            } finally {
                if (backupJob === currentJob) {
                    _settingsState.update { it.copy(isBackupBusy = false) }
                }
            }
        }
        backupJob = currentJob
        currentJob.start()
    }

    private fun syncFcmTokenAsync(context: Context? = null) {
        val ctx = resolveAppContext(context) ?: return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                SahamBotMessagingService.syncCurrentTokenToServer(ctx)
            }
        }
    }

    fun saveSettings() {
        val s = _settingsState.value
        val capital = s.capitalInput.toDoubleOrNull() ?: 2_500_000.0
        val freeBalance = s.freeBalanceInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
        val risk = s.riskPctInput.toDoubleOrNull() ?: 1.0
        viewModelScope.launch {
            repository.saveDataSourceMode(s.dataSourceMode)
            repository.saveServerConfig(s.baseUrlInput, s.apiKeyInput, s.backupBaseUrlInput, s.backupApiKeyInput)
            repository.saveTradingPreferences(capital, risk, s.syariahOnlyDefault, s.tradingProfile, freeBalance)
            repository.saveFreeBalanceIdr(freeBalance)
            _settingsState.update { it.copy(savedBanner = "Pengaturan sumber data, profil strategi & preferensi BEI tersimpan.") }
            if (s.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER && s.baseUrlInput.isNotBlank()) {
                syncFcmTokenAsync()
            }
        }
    }

    fun testServerConnection() {
        val s = _settingsState.value
        healthTestJob?.cancel()
        lateinit var currentJob: Job
        currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _settingsState.update { it.copy(healthTestState = HealthTestState.Testing, savedBanner = null) }
            try {
                val result = repository.testHealth(s.baseUrlInput, s.apiKeyInput)
                val nextHealthState = result.fold(
                    onSuccess = { ok ->
                        repository.saveServerConfig(s.baseUrlInput, s.apiKeyInput, s.backupBaseUrlInput, s.backupApiKeyInput)
                        HealthTestState.Connected(ok)
                    },
                    onFailure = { err ->
                        HealthTestState.Failed(err.message ?: "Koneksi gagal")
                    }
                )
                if (healthTestJob === currentJob) {
                    _settingsState.update {
                        it.copy(healthTestState = nextHealthState)
                    }
                    if (result.isSuccess && _settingsState.value.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER) {
                        syncFcmTokenAsync()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (healthTestJob === currentJob) {
                    _settingsState.update {
                        it.copy(healthTestState = HealthTestState.Failed(e.message ?: "Koneksi gagal"))
                    }
                }
            }
        }
        healthTestJob = currentJob
        currentJob.start()
    }

    fun clearCaches() {
        viewModelScope.launch {
            repository.clearAllCaches()
            _settingsState.update { it.copy(savedBanner = "Cache screener & chart lokal berhasil dibersihkan.") }
        }
    }

    fun saveStockbitTokens(accessToken: String, refreshToken: String, verifyAfterSave: Boolean = true) {
        viewModelScope.launch {
            val cleanedAccess = com.example.data.local.StockbitJwtHelper.stripBearerPrefix(accessToken)
            val cleanedRefresh = com.example.data.local.StockbitJwtHelper.stripBearerPrefix(refreshToken)
            repository.updateStockbitTokens(cleanedAccess, cleanedRefresh)
            _stockbitStatus.value = null
            _settingsState.update {
                it.copy(
                    stockbitAccessToken = cleanedAccess,
                    stockbitRefreshToken = cleanedRefresh,
                    stockbitStatus = null,
                    savedBanner = if (cleanedAccess.isBlank() && cleanedRefresh.isBlank()) {
                        "Token Stockbit dihapus dari penyimpanan terenkripsi."
                    } else {
                        "Token Stockbit baru tersimpan terenkripsi — memverifikasi ke server..."
                    }
                )
            }
            if (verifyAfterSave && (cleanedAccess.isNotBlank() || cleanedRefresh.isNotBlank())) {
                checkStockbitStatus()
            }
        }
    }

    fun updateStockbitAccessToken(token: String) {
        viewModelScope.launch {
            val cleaned = com.example.data.local.StockbitJwtHelper.stripBearerPrefix(token)
            repository.updateStockbitAccessToken(cleaned)
            _stockbitStatus.value = null
            _settingsState.update {
                it.copy(
                    stockbitAccessToken = cleaned,
                    stockbitStatus = null,
                    savedBanner = if (cleaned.isBlank()) {
                        "Token Stockbit dihapus dari penyimpanan terenkripsi."
                    } else {
                        "Token Stockbit tersimpan terenkripsi di perangkat."
                    }
                )
            }
        }
    }

    fun updateStockbitRefreshToken(token: String) {
        viewModelScope.launch {
            val cleaned = com.example.data.local.StockbitJwtHelper.stripBearerPrefix(token)
            repository.updateStockbitRefreshToken(cleaned)
            _stockbitStatus.value = null
            _settingsState.update {
                it.copy(
                    stockbitRefreshToken = cleaned,
                    stockbitStatus = null,
                    savedBanner = if (cleaned.isBlank()) {
                        "Refresh Token Stockbit dihapus dari penyimpanan terenkripsi."
                    } else {
                        "Refresh Token Stockbit tersimpan terenkripsi (auto-refresh 7 hari aktif)."
                    }
                )
            }
        }
    }

    fun clearStockbitTokens() {
        viewModelScope.launch {
            repository.clearStockbitTokens()
            _stockbitStatus.value = null
            _settingsState.update {
                it.copy(
                    stockbitAccessToken = "",
                    stockbitRefreshToken = "",
                    stockbitStatus = null,
                    savedBanner = "Access Token & Refresh Token Stockbit dihapus dari perangkat."
                )
            }
        }
    }

    fun clearStockbitAccessToken() {
        clearStockbitTokens()
    }

    fun checkStockbitStatus() {
        stockbitActionJob?.cancel()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _isCheckingStockbit.value = true
            _settingsState.update { it.copy(isCheckingStockbit = true) }
            try {
                val hasToken = _settingsState.value.stockbitAccessToken.isNotBlank() ||
                    _settingsState.value.stockbitRefreshToken.isNotBlank()
                val status = repository.checkStockbitStatus() ?: StockbitStatusDto(
                    configured = hasToken,
                    valid = false,
                    circuitState = "UNREACHABLE",
                    message = "Endpoint Stockbit belum merespons (pastikan Server Pribadi aktif & API Key cocok)."
                )
                _stockbitStatus.value = status
                _settingsState.update {
                    it.copy(
                        stockbitStatus = status,
                        savedBanner = if (!status.refreshedTokens?.accessToken.isNullOrBlank()) {
                            "Sesi Stockbit diperbarui otomatis & token baru tersimpan."
                        } else {
                            it.savedBanner
                        }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                val hasToken = _settingsState.value.stockbitAccessToken.isNotBlank() ||
                    _settingsState.value.stockbitRefreshToken.isNotBlank()
                val errStatus = StockbitStatusDto(
                    configured = hasToken,
                    valid = false,
                    circuitState = "ERROR",
                    message = "Gagal memeriksa status Stockbit. Coba lagi."
                )
                _stockbitStatus.value = errStatus
                _settingsState.update { it.copy(stockbitStatus = errStatus) }
            } finally {
                if (stockbitActionJob === coroutineContext[Job]) {
                    _isCheckingStockbit.value = false
                    _settingsState.update { it.copy(isCheckingStockbit = false) }
                }
            }
        }
        stockbitActionJob = job
        job.start()
    }

    fun refreshStockbitSessionNow() {
        stockbitActionJob?.cancel()
        val job = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _isCheckingStockbit.value = true
            _settingsState.update { it.copy(isCheckingStockbit = true) }
            try {
                val hasToken = _settingsState.value.stockbitAccessToken.isNotBlank() ||
                    _settingsState.value.stockbitRefreshToken.isNotBlank()
                val res = repository.refreshStockbitSessionNow()
                if (res != null && res.refreshed) {
                    val nextStatus = res.status ?: StockbitStatusDto(
                        configured = true,
                        valid = true,
                        expiresAt = res.expiresAt,
                        expiresInSeconds = res.expiresInSeconds,
                        circuitState = "CLOSED",
                        message = res.message ?: "Sesi Stockbit berhasil diperbarui."
                    )
                    _stockbitStatus.value = nextStatus
                    _settingsState.update {
                        it.copy(
                            stockbitAccessToken = res.accessToken?.takeIf { t -> t.isNotBlank() } ?: it.stockbitAccessToken,
                            stockbitRefreshToken = res.refreshToken?.takeIf { t -> t.isNotBlank() } ?: it.stockbitRefreshToken,
                            stockbitStatus = nextStatus,
                            savedBanner = res.message ?: "Sesi Stockbit berhasil diperbarui & token rotasi tersimpan."
                        )
                    }
                } else {
                    val fallbackMsg = res?.message?.takeIf { it.isNotBlank() }
                        ?: "Refresh Token ditolak Stockbit (sesi terotasi/logout di browser lain). Ambil ulang pasangan Access & Refresh Token baru dari tab Incognito."
                    val failStatus = (res?.status ?: StockbitStatusDto(
                        configured = hasToken,
                        valid = false,
                        circuitState = "TOKEN_EXPIRED",
                        message = fallbackMsg
                    )).let { st ->
                        if (st.message.isNullOrBlank()) st.copy(message = fallbackMsg) else st
                    }
                    _stockbitStatus.value = failStatus
                    _settingsState.update {
                        it.copy(
                            stockbitStatus = failStatus,
                            savedBanner = failStatus.message
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                val hasToken = _settingsState.value.stockbitAccessToken.isNotBlank() ||
                    _settingsState.value.stockbitRefreshToken.isNotBlank()
                val errStatus = StockbitStatusDto(
                    configured = hasToken,
                    valid = false,
                    circuitState = "ERROR",
                    message = "Gagal memperbarui sesi Stockbit. Coba lagi."
                )
                _stockbitStatus.value = errStatus
                _settingsState.update { it.copy(stockbitStatus = errStatus) }
            } finally {
                if (stockbitActionJob === coroutineContext[Job]) {
                    _isCheckingStockbit.value = false
                    _settingsState.update { it.copy(isCheckingStockbit = false) }
                }
            }
        }
        stockbitActionJob = job
        job.start()
    }

    fun analyzePortfolioWithAi(
        regime: RegimeResponse?,
        screenerItems: List<ScreenerItemDto>
    ) {
        val summary = portfolioSummary.value
        if (summary.matchedPositions.isEmpty() && summary.activeOpenOrders.isEmpty()) {
            _aiAuditState.value = AiUiState.Error("Belum ada posisi MATCHED atau antrean OPEN untuk diaudit AI.")
            return
        }
        aiAuditJob?.cancel()
        aiAuditJob = viewModelScope.launch {
            _aiAuditState.value = AiUiState.Loading
            try {
                val lookup = screenerItems.associateBy { it.ticker.uppercase() }.toMutableMap()
                val portfolioTickers = (summary.matchedPositions + summary.activeOpenOrders)
                    .map { it.ticker.uppercase() }
                    .distinct()
                val missingTickers = portfolioTickers.filter { !lookup.containsKey(it) }
                if (missingTickers.isNotEmpty()) {
                    val hydrated = coroutineScope {
                        missingTickers.map { ticker ->
                            async {
                                runCatching { repository.fetchQuickScreenerSnapshot(ticker) }.getOrNull()
                            }
                        }.awaitAll().filterNotNull()
                    }
                    hydrated.forEach { item -> lookup[item.ticker.uppercase()] = item }
                }

                val audit = geminiAnalyzer.analyzePortfolioHealth(
                    summary = summary,
                    regime = regime,
                    screenerLookup = lookup,
                    tradingProfile = settingsFlow.value.tradingProfile
                )
                _aiAuditState.value = AiUiState.Success(audit)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _aiAuditState.value = AiUiState.Error(e.message ?: "Gagal menjalankan audit portofolio AI.")
            }
        }
    }
}

internal data class AverageDownComputation(
    val totalLots: Int,
    val weightedAveragePrice: Double,
    val roundedBuyPrice: Double
)

internal fun computeAverageDownResult(
    existingLots: Int,
    existingEntryPrice: Double,
    addedLots: Int,
    rawBuyPrice: Double
): AverageDownComputation? {
    if (existingLots < 0 || addedLots <= 0 || !rawBuyPrice.isFinite() || rawBuyPrice <= 0.0) return null
    if (existingLots > 0 && (!existingEntryPrice.isFinite() || existingEntryPrice <= 0.0)) return null
    val totalLotsLong = existingLots.toLong() + addedLots.toLong()
    if (totalLotsLong <= 0L || totalLotsLong > Int.MAX_VALUE.toLong()) return null
    val buyRounded = BeiPricing.roundToBeiFraction(rawBuyPrice)
    if (!buyRounded.isFinite() || buyRounded <= 0.0) return null
    val weightedAvg = ((existingLots.toDouble() * existingEntryPrice) + (addedLots.toDouble() * buyRounded)) /
        totalLotsLong.toDouble()
    if (!weightedAvg.isFinite() || weightedAvg <= 0.0) return null
    return AverageDownComputation(
        totalLots = totalLotsLong.toInt(),
        weightedAveragePrice = weightedAvg,
        roundedBuyPrice = buyRounded
    )
}

internal fun applyRestoredPreferencesToSettingsUiState(
    current: SettingsUiState,
    restoredPrefs: UserSettings
): SettingsUiState = current.copy(
    dataSourceMode = restoredPrefs.dataSourceMode,
    baseUrlInput = restoredPrefs.baseUrl,
    apiKeyInput = restoredPrefs.apiKey,
    backupBaseUrlInput = restoredPrefs.backupBaseUrl,
    backupApiKeyInput = restoredPrefs.backupApiKey,
    capitalInput = restoredPrefs.defaultCapitalIdr.toLong().toString(),
    freeBalanceInput = if (restoredPrefs.freeBalanceIdr > 0.0) restoredPrefs.freeBalanceIdr.toLong().toString() else "",
    riskPctInput = restoredPrefs.defaultRiskPct.toString(),
    syariahOnlyDefault = restoredPrefs.syariahOnlyDefault,
    tradingProfile = restoredPrefs.tradingProfile,
    themeMode = restoredPrefs.themeMode,
    hidePortfolioBalance = restoredPrefs.hidePortfolioBalance,
    appLockEnabled = restoredPrefs.appLockEnabled,
    backgroundAlertsEnabled = restoredPrefs.backgroundAlertsEnabled,
    backgroundAlertsMarketHoursOnly = restoredPrefs.backgroundAlertsMarketHoursOnly,
    experienceMode = restoredPrefs.experienceMode,
    autoMorningReportEnabled = restoredPrefs.autoMorningReportEnabled,
    autoClosingReportEnabled = restoredPrefs.autoClosingReportEnabled,
    dividendExDateReminderEnabled = restoredPrefs.dividendExDateReminderEnabled,
    layakAlarmEnabled = restoredPrefs.layakAlarmEnabled,
    layakAlarmInsistent = restoredPrefs.layakAlarmInsistent,
    layakAlarmIncludeTactical = restoredPrefs.layakAlarmIncludeTactical,
    liveMonitorServiceEnabled = restoredPrefs.liveMonitorServiceEnabled,
    stockbitAccessToken = restoredPrefs.stockbitAccessToken,
    stockbitRefreshToken = restoredPrefs.stockbitRefreshToken,
    overlayBandarEnabled = restoredPrefs.overlayBandarEnabled,
    overlayForensicEnabled = restoredPrefs.overlayForensicEnabled,
    overlayLiquidityEnabled = restoredPrefs.overlayLiquidityEnabled,
    overlayShadowMode = restoredPrefs.overlayShadowMode,
    overlaySectorRegimeEnabled = restoredPrefs.overlaySectorRegimeEnabled,
    overlayCalendarEnabled = restoredPrefs.overlayCalendarEnabled,
    overlayPortfolioRiskEnabled = restoredPrefs.overlayPortfolioRiskEnabled
)
