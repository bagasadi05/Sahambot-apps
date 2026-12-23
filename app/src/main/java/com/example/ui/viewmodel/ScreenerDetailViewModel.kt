package com.example.ui.viewmodel

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiChatMessage
import com.example.ai.AiScreenerBriefing
import com.example.ai.AiStockDecision
import com.example.ai.AiUiState
import com.example.ai.GeminiStockAnalyzer
import com.example.data.local.DataSourceMode
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.ScreenerResponse
import com.example.data.remote.ForensicFundamentalDto
import com.example.data.remote.MlShadowRankingItemDto
import com.example.data.remote.MlShadowRankingsResponseDto
import com.example.data.remote.MlShadowTickerResponseDto
import com.example.data.remote.StockCalendarEventsDto
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.StockbitBrokerTrendDto
import com.example.data.remote.StockbitEnrichmentDto
import com.example.data.repository.MuseDispatchResult
import com.example.data.repository.RepoResult
import com.example.data.repository.ScreenerFetchEvent
import com.example.data.repository.StockRepository
import com.example.domain.BandarOverlayEvaluator
import com.example.domain.BeiPricing
import com.example.domain.EventCalendarRiskEvaluator
import com.example.domain.ForensicQualityEvaluator
import com.example.domain.IdxIcSector
import com.example.domain.IdxSyariahUniverse
import com.example.domain.LiquidityTradeabilityGuard
import com.example.domain.MuseSignalDispatcher
import com.example.domain.PersonalAssistantEngine
import com.example.domain.SectorRegimeEvaluator
import com.example.domain.SectorRegimeSummary
import com.example.domain.TacticalCandidateEvaluator
import com.example.domain.TacticalEvaluationSummary
import com.google.firebase.ai.Chat
import java.util.LinkedHashMap
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ScreenerSort {
    POWER_SCORE,
    ML_SHADOW_RANK,
    RS_IHSG_20D
}

enum class ChartTimeframe(val label: String, val period: String, val interval: String) {
    D1_3M("1D (3B)", "3mo", "1d"),
    D1_6M("1D (6B)", "6mo", "1d"),
    D1_1Y("1D (1T)", "1y", "1d"),
    W1_2Y("1W (2T)", "2y", "1wk")
}

@Immutable
data class ChartOverlays(
    val showSma20: Boolean = true,
    val showSma50: Boolean = true,
    val showSma200: Boolean = false,
    val showBollinger: Boolean = false,
    val showVwap: Boolean = false,
    val showPoc60d: Boolean = true,
    val showSwingLevels: Boolean = true,
    val showTradeLevels: Boolean = true,
    val showVolume: Boolean = true,
    val showRsi: Boolean = true,
    val showMacd: Boolean = false,
    val showStochastic: Boolean = false,
    val showAdx: Boolean = false,
    val showObv: Boolean = false
)

@Immutable
data class ScanProgress(
    val scanned: Int,
    val total: Int,
    val currentTicker: String
)

@Stable
sealed interface UiLoadState<out T> {
    data object Idle : UiLoadState<Nothing>
    data object Loading : UiLoadState<Nothing>
    data class Ready<T>(
        val data: T,
        val isFromCache: Boolean = false,
        val notice: String? = null,
        val fetchedAtMillis: Long? = null,
        val sourceLabel: String? = null
    ) : UiLoadState<T>
    data class StandaloneNotice(val message: String) : UiLoadState<Nothing>
    data class NeedsConfig(val message: String) : UiLoadState<Nothing>
    data class Error(val message: String) : UiLoadState<Nothing>
}

@Immutable
data class ScreenerUiState(
    val dataSourceMode: DataSourceMode = DataSourceMode.STANDALONE_YAHOO,
    val syariahOnly: Boolean = true,
    val verdictFilter: String = "ALL",
    val searchQuery: String = "",
    val sortBy: ScreenerSort = ScreenerSort.POWER_SCORE,
    val regimeState: UiLoadState<RegimeResponse> = UiLoadState.Idle,
    val screenerState: UiLoadState<ScreenerResponse> = UiLoadState.Idle,
    val scanProgress: ScanProgress? = null,
    val sortedItems: List<ScreenerItemDto> = emptyList(),
    val universeCount: Int = 0,
    val tacticalSummary: TacticalEvaluationSummary = TacticalEvaluationSummary.EMPTY,
    val sectorRegimeList: List<SectorRegimeSummary> = emptyList(),
    val sectorRegimeByName: Map<String, SectorRegimeSummary> = emptyMap(),
    val isRefreshing: Boolean = false,
    val isServerWarming: Boolean = false,
    val aiBriefingState: AiUiState<AiScreenerBriefing> = AiUiState.Idle,
    val mlShadowRankings: MlShadowRankingsResponseDto? = null,
    val mlShadowByTicker: Map<String, MlShadowRankingItemDto> = emptyMap(),
    val isLoadingMlShadowRankings: Boolean = false
) {
    val isStaleWhileRevalidate: Boolean
        get() = isRefreshing && screenerState is UiLoadState.Ready && screenerState.data.items.isNotEmpty()
}

@Immutable
sealed interface MuseSendUiState {
    data object Ready : MuseSendUiState
    data object Sending : MuseSendUiState
    data class AlreadySent(
        val verdict: String,
        val priceDate: String,
        val sentAtMillis: Long,
        val sentAtWibLabel: String,
        val justSent: Boolean = false
    ) : MuseSendUiState
    data class Unavailable(
        val message: String,
        val requiresServerSetup: Boolean = false
    ) : MuseSendUiState
    data class Error(val message: String) : MuseSendUiState
}

@Immutable
data class DetailUiState(
    val selectedTicker: String? = null,
    val timeframe: ChartTimeframe = ChartTimeframe.D1_1Y,
    val overlays: ChartOverlays = ChartOverlays(),
    val detailState: UiLoadState<StockDetailResponse> = UiLoadState.Idle,
    val isRefreshing: Boolean = false,
    val isServerWarming: Boolean = false,
    val isTrackingSubmitting: Boolean = false,
    val museSendState: MuseSendUiState = MuseSendUiState.Ready,
    val actionFeedback: String? = null,
    val aiDecisionState: AiUiState<AiStockDecision> = AiUiState.Idle,
    val aiChatMessages: List<AiChatMessage> = emptyList(),
    val isAiChatStreaming: Boolean = false,
    val aiChatError: String? = null,
    val lastFailedChatQuestion: String? = null,
    val stockbitEnrichment: StockbitEnrichmentDto? = null,
    val isLoadingStockbit: Boolean = false,
    val brokerTrend: StockbitBrokerTrendDto? = null,
    val isLoadingBrokerTrend: Boolean = false,
    val forensicFundamental: ForensicFundamentalDto? = null,
    val isLoadingForensic: Boolean = false,
    val calendarEvents: StockCalendarEventsDto? = null,
    val isLoadingCalendar: Boolean = false,
    val mlShadowTicker: MlShadowTickerResponseDto? = null,
    val isLoadingMlShadow: Boolean = false,
    val isRunningCatalystAudit: Boolean = false,
    val catalystAuditError: String? = null
) {
    val isStaleWhileRevalidate: Boolean
        get() = isRefreshing && detailState is UiLoadState.Ready
}

private const val MAX_AI_SESSION_CACHE = 10

private data class ProxyConfigKey(
    val mode: DataSourceMode,
    val baseUrl: String,
    val apiKey: String
)

private data class CachedAiStockSession(
    val decisionState: AiUiState<AiStockDecision> = AiUiState.Idle,
    val chatMessages: List<AiChatMessage> = emptyList(),
    val chatSession: Chat? = null
)

class ScreenerDetailViewModel(
    private val repository: StockRepository,
    private val geminiAnalyzer: GeminiStockAnalyzer
) : ViewModel() {

    private val _screenerState = MutableStateFlow(ScreenerUiState())
    val screenerState: StateFlow<ScreenerUiState> = _screenerState.asStateFlow()

    private val _detailState = MutableStateFlow(DetailUiState())
    val detailState: StateFlow<DetailUiState> = _detailState.asStateFlow()

    val watchlistedTickers: StateFlow<Set<String>> = repository.watchlistFlow
        .map { list -> list.map { it.ticker.uppercase() }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    val defaultSettings: StateFlow<UserSettings> = repository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val isSelectedWatchlisted: StateFlow<Boolean> = _detailState
        .map { it.selectedTicker }
        .distinctUntilChanged()
        .flatMapLatest { ticker ->
            if (ticker.isNullOrBlank()) flowOf(false)
            else repository.observeIsWatchlisted(ticker)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val selectedTickerAlerts: StateFlow<List<PriceAlertEntity>> = _detailState
        .map { it.selectedTicker }
        .distinctUntilChanged()
        .flatMapLatest { ticker ->
            if (ticker.isNullOrBlank()) flowOf(emptyList())
            else repository.observePriceAlertsForTicker(ticker)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var screenerJob: Job? = null
    private var searchDebounceJob: Job? = null
    private var regimeJob: Job? = null
    private var mlShadowRankingsJob: Job? = null
    private var detailJob: Job? = null
    private var stockbitJob: Job? = null
    private var brokerTrendJob: Job? = null
    private var forensicJob: Job? = null
    private var calendarJob: Job? = null
    private var mlShadowTickerJob: Job? = null
    private var catalystAuditJob: Job? = null
    private var aiStockJob: Job? = null
    private var aiChatJob: Job? = null
    private var aiScreenerJob: Job? = null
    private var lastProxyConfig: ProxyConfigKey? = null
    private val aiSessionCache = object : LinkedHashMap<String, CachedAiStockSession>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, CachedAiStockSession>?
        ): Boolean = size > MAX_AI_SESSION_CACHE
    }

    private var hasTriggeredInitialLoad = false
    private var latestMuseLedger: Map<String, MuseSignalDispatcher.SentEntry> = emptyMap()
    private var latestSettings: UserSettings = UserSettings()

    private fun computeMuseSendState(
        detail: StockDetailResponse?,
        settings: UserSettings,
        ledger: Map<String, MuseSignalDispatcher.SentEntry>,
        preserveJustSent: Boolean = false,
        currentState: MuseSendUiState? = null
    ): MuseSendUiState {
        if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
            return MuseSendUiState.Unavailable(
                message = "Mode Standalone aktif. Aktifkan Mode Server di Pengaturan untuk mengirim sinyal ke Muse.",
                requiresServerSetup = true
            )
        }
        if (settings.baseUrl.isBlank()) {
            return MuseSendUiState.Unavailable(
                message = "Base URL server belum diatur di Pengaturan.",
                requiresServerSetup = true
            )
        }
        if (detail == null) {
            return MuseSendUiState.Ready
        }
        val serverScope = StockRepository.museServerScope(settings.baseUrl)
        return when (val decision = MuseSignalDispatcher.evaluateDetailDispatch(detail, ledger, serverScope = serverScope)) {
            is MuseSignalDispatcher.DetailDedupDecision.AlreadySent -> {
                val entry = decision.entry
                val keepJustSent = preserveJustSent &&
                    (currentState as? MuseSendUiState.AlreadySent)?.let {
                        it.justSent && it.sentAtMillis == entry.sentAtMillis
                    } == true
                MuseSendUiState.AlreadySent(
                    verdict = entry.verdict,
                    priceDate = entry.priceDate,
                    sentAtMillis = entry.sentAtMillis,
                    sentAtWibLabel = MuseSignalDispatcher.formatWibDisplay(entry.sentAtMillis),
                    justSent = keepJustSent
                )
            }
            is MuseSignalDispatcher.DetailDedupDecision.Dispatch -> MuseSendUiState.Ready
        }
    }

    private fun syncMuseSendState(resetError: Boolean = false) {
        _detailState.update { state ->
            if (state.museSendState is MuseSendUiState.Sending) return@update state
            if (!resetError && state.museSendState is MuseSendUiState.Error) return@update state
            val detail = (state.detailState as? UiLoadState.Ready)?.data
            val computed = computeMuseSendState(
                detail = detail,
                settings = latestSettings,
                ledger = latestMuseLedger,
                preserveJustSent = true,
                currentState = state.museSendState
            )
            if (computed == state.museSendState) state else state.copy(museSendState = computed)
        }
    }

    private fun configureProxyIfChanged(settings: UserSettings) {
        val key = ProxyConfigKey(
            mode = settings.dataSourceMode,
            baseUrl = settings.baseUrl.trim(),
            apiKey = settings.apiKey.trim()
        )
        if (key != lastProxyConfig) {
            lastProxyConfig = key
            geminiAnalyzer.configureServerProxy(settings.dataSourceMode, settings.baseUrl, settings.apiKey)
        }
    }

    fun ensureInitialDataLoaded() {
        if (!hasTriggeredInitialLoad) {
            hasTriggeredInitialLoad = true
            refreshAllMarketData(forceRefresh = false)
        }
    }

    init {
        viewModelScope.launch {
            repository.museSentLedgerFlow.collect { ledger ->
                latestMuseLedger = ledger
                syncMuseSendState(resetError = false)
            }
        }
        viewModelScope.launch {
            val prefs = repository.settingsFlow.first()
            latestSettings = prefs
            configureProxyIfChanged(prefs)
            syncMuseSendState(resetError = true)
            _screenerState.update {
                it.copy(
                    syariahOnly = prefs.syariahOnlyDefault,
                    dataSourceMode = prefs.dataSourceMode
                )
            }
            if (!prefs.appLockEnabled) {
                hasTriggeredInitialLoad = true
                refreshAllMarketData(forceRefresh = false)
            }

            // Automatically react when DataSourceMode, server URL/API key, TradingProfile, or syariahOnlyDefault changes
            var lastProfile = prefs.tradingProfile
            var lastSyariahPref = prefs.syariahOnlyDefault
            var lastBaseUrl = prefs.baseUrl.trim()
            var lastApiKey = prefs.apiKey.trim()
            var lastOverlayBandar = prefs.overlayBandarEnabled
            var lastOverlayForensic = prefs.overlayForensicEnabled
            var lastOverlayCalendar = prefs.overlayCalendarEnabled
            var lastStockbitAccessToken = prefs.stockbitAccessToken
            var lastStockbitRefreshToken = prefs.stockbitRefreshToken
            repository.settingsFlow
                .collect { settings ->
                    latestSettings = settings
                    configureProxyIfChanged(settings)
                    syncMuseSendState(resetError = true)
                    val mode = settings.dataSourceMode
                    val profile = settings.tradingProfile
                    val syariahPref = settings.syariahOnlyDefault
                    val trimmedBaseUrl = settings.baseUrl.trim()
                    val trimmedApiKey = settings.apiKey.trim()
                    val modeChanged = _screenerState.value.dataSourceMode != mode
                    val profileChanged = lastProfile != profile
                    val syariahPrefChanged = lastSyariahPref != syariahPref
                    val serverConfigChanged = mode == DataSourceMode.SAHAM_BOT_SERVER &&
                        (lastBaseUrl != trimmedBaseUrl || lastApiKey != trimmedApiKey)
                    val overlayBandarChanged = lastOverlayBandar != settings.overlayBandarEnabled
                    val overlayForensicChanged = lastOverlayForensic != settings.overlayForensicEnabled
                    val overlayCalendarChanged = lastOverlayCalendar != settings.overlayCalendarEnabled
                    val stockbitTokenChanged = lastStockbitAccessToken != settings.stockbitAccessToken ||
                        lastStockbitRefreshToken != settings.stockbitRefreshToken
                    lastProfile = profile
                    lastSyariahPref = syariahPref
                    lastBaseUrl = trimmedBaseUrl
                    lastApiKey = trimmedApiKey
                    lastOverlayBandar = settings.overlayBandarEnabled
                    lastOverlayForensic = settings.overlayForensicEnabled
                    lastOverlayCalendar = settings.overlayCalendarEnabled
                    lastStockbitAccessToken = settings.stockbitAccessToken
                    lastStockbitRefreshToken = settings.stockbitRefreshToken

                    if (stockbitTokenChanged) {
                        val activeTicker = _detailState.value.selectedTicker
                        stockbitJob?.cancel()
                        brokerTrendJob?.cancel()
                        _detailState.update {
                            it.copy(
                                stockbitEnrichment = null,
                                isLoadingStockbit = false,
                                brokerTrend = null,
                                isLoadingBrokerTrend = false
                            )
                        }
                        if (!activeTicker.isNullOrBlank() && mode == DataSourceMode.SAHAM_BOT_SERVER) {
                            refreshStockbitEnrichment(activeTicker)
                            if (settings.overlayBandarEnabled) {
                                refreshBrokerTrend(activeTicker, forceRefresh = true)
                            }
                        }
                    }

                    if (overlayBandarChanged) {
                        val activeTicker = _detailState.value.selectedTicker
                        if (!settings.overlayBandarEnabled) {
                            brokerTrendJob?.cancel()
                            _detailState.update { it.copy(brokerTrend = null, isLoadingBrokerTrend = false) }
                        } else if (!activeTicker.isNullOrBlank()) {
                            refreshBrokerTrend(activeTicker, forceRefresh = false)
                        }
                    }
                    if (overlayForensicChanged) {
                        val activeTicker = _detailState.value.selectedTicker
                        if (!settings.overlayForensicEnabled) {
                            forensicJob?.cancel()
                            _detailState.update { it.copy(forensicFundamental = null, isLoadingForensic = false) }
                        } else if (!activeTicker.isNullOrBlank()) {
                            refreshForensicFundamental(activeTicker, forceRefresh = false)
                        }
                    }
                    if (overlayCalendarChanged) {
                        val activeTicker = _detailState.value.selectedTicker
                        if (!settings.overlayCalendarEnabled) {
                            calendarJob?.cancel()
                            _detailState.update { it.copy(calendarEvents = null, isLoadingCalendar = false) }
                        } else if (!activeTicker.isNullOrBlank()) {
                            refreshCalendarEvents(activeTicker, forceRefresh = false)
                        }
                    }

                    if (syariahPrefChanged && _screenerState.value.syariahOnly != syariahPref) {
                        var needsStandaloneReload = false
                        _screenerState.update { state ->
                            val raw = (state.screenerState as? UiLoadState.Ready)?.data?.items ?: emptyList()
                            if (!syariahPref && mode == DataSourceMode.STANDALONE_YAHOO && state.scanProgress == null && raw.isNotEmpty() && raw.none { !it.isSyariah }) {
                                needsStandaloneReload = true
                            }
                            enrichScreenerDerivedState(state.copy(syariahOnly = syariahPref))
                        }
                        if (!modeChanged && !profileChanged && !serverConfigChanged && hasTriggeredInitialLoad) {
                            if (mode == DataSourceMode.SAHAM_BOT_SERVER) {
                                refreshScreener(forceRefresh = false)
                            } else if (needsStandaloneReload) {
                                refreshScreener(forceRefresh = true)
                            }
                        }
                    }

                    if (modeChanged || profileChanged || serverConfigChanged) {
                        _screenerState.update { it.copy(dataSourceMode = mode, aiBriefingState = AiUiState.Idle) }
                        if (profileChanged) {
                            val selectedTicker = _detailState.value.selectedTicker
                            val hadActiveAi = selectedTicker != null && (
                                _detailState.value.aiDecisionState is AiUiState.Success ||
                                    _detailState.value.aiDecisionState is AiUiState.Loading
                                )
                            aiStockJob?.cancel()
                            aiChatJob?.cancel()
                            aiSessionCache.clear()
                            _detailState.update {
                                it.copy(
                                    aiDecisionState = if (hadActiveAi) AiUiState.Loading else AiUiState.Idle,
                                    aiChatMessages = emptyList(),
                                    isAiChatStreaming = false,
                                    aiChatError = null,
                                    lastFailedChatQuestion = null
                                )
                            }
                            selectedTicker?.let { ticker ->
                                loadStockDetail(
                                    ticker = ticker,
                                    timeframe = _detailState.value.timeframe,
                                    forceRefresh = false,
                                    autoRunAiAfterLoad = hadActiveAi
                                )
                            }
                        }
                        if (hasTriggeredInitialLoad || !settings.appLockEnabled) {
                            hasTriggeredInitialLoad = true
                            refreshAllMarketData(forceRefresh = serverConfigChanged)
                        }
                    }
                }
        }
    }

    fun setTradingProfile(profile: TradingProfile) {
        viewModelScope.launch {
            repository.saveTradingProfile(profile)
        }
    }

    fun refreshAllMarketData(forceRefresh: Boolean = true) {
        refreshRegime(forceRefresh)
        refreshScreener(forceRefresh)
        refreshMlShadowRankings(forceRefresh)
    }

    fun refreshMlShadowRankings(forceRefresh: Boolean = false) {
        mlShadowRankingsJob?.cancel()
        mlShadowRankingsJob = viewModelScope.launch {
            if (_screenerState.value.mlShadowRankings == null) {
                val diskCached = runCatching { repository.loadCachedMlShadowRankings() }.getOrNull()
                if (diskCached != null && diskCached.rankings.isNotEmpty()) {
                    val mapByTicker = diskCached.rankings.associateBy { it.ticker.uppercase(Locale.US) }
                    _screenerState.update { state ->
                        val updated = state.copy(
                            mlShadowRankings = diskCached,
                            mlShadowByTicker = mapByTicker
                        )
                        if (updated.sortBy == ScreenerSort.ML_SHADOW_RANK) {
                            val raw = (updated.screenerState as? UiLoadState.Ready)?.data?.items ?: emptyList()
                            updated.copy(sortedItems = applyLocalFilterAndSort(raw, updated))
                        } else {
                            updated
                        }
                    }
                }
            }
            _screenerState.update { it.copy(isLoadingMlShadowRankings = true) }
            try {
                val resp = repository.fetchMlShadowRankings(limit = 120, forceRefresh = forceRefresh)
                _screenerState.update { state ->
                    val effective = resp ?: state.mlShadowRankings
                    val mapByTicker = effective?.rankings
                        ?.associateBy { it.ticker.uppercase(Locale.US) }
                        ?: state.mlShadowByTicker
                    val updated = state.copy(
                        mlShadowRankings = effective,
                        mlShadowByTicker = mapByTicker,
                        isLoadingMlShadowRankings = false
                    )
                    if (updated.sortBy == ScreenerSort.ML_SHADOW_RANK) {
                        val raw = (updated.screenerState as? UiLoadState.Ready)?.data?.items ?: emptyList()
                        updated.copy(sortedItems = applyLocalFilterAndSort(raw, updated))
                    } else {
                        updated
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _screenerState.update { it.copy(isLoadingMlShadowRankings = false) }
            }
        }
    }

    fun refreshRegime(forceRefresh: Boolean = false) {
        regimeJob?.cancel()
        regimeJob = viewModelScope.launch {
            _screenerState.update { state ->
                if (state.regimeState is UiLoadState.Ready) state
                else state.copy(regimeState = UiLoadState.Loading)
            }
            val result = repository.fetchRegime(forceRefresh = forceRefresh)
            _screenerState.update { state ->
                val updatedRegime = state.copy(
                    regimeState = when (result) {
                        is RepoResult.Success -> UiLoadState.Ready(
                            data = result.data,
                            isFromCache = result.isFromCache,
                            notice = result.warningMessage
                        )
                        is RepoResult.StandaloneModeNotice -> UiLoadState.StandaloneNotice(result.message)
                        is RepoResult.NeedsConfiguration -> UiLoadState.NeedsConfig(result.message)
                        is RepoResult.Error -> UiLoadState.Error(result.message)
                    }
                )
                enrichScreenerDerivedState(updatedRegime)
            }
        }
    }

    fun refreshScreener(forceRefresh: Boolean = false) {
        screenerJob?.cancel()
        screenerJob = viewModelScope.launch {
            val snapshot = _screenerState.value
            val hasCachedReady = snapshot.screenerState is UiLoadState.Ready &&
                snapshot.screenerState.data.items.isNotEmpty()
            _screenerState.update {
                it.copy(
                    screenerState = if (hasCachedReady) it.screenerState else UiLoadState.Loading,
                    isRefreshing = true,
                    isServerWarming = false,
                    scanProgress = null
                )
            }
            val warmingHintJob = if (snapshot.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER) {
                launch {
                    delay(1500L)
                    _screenerState.update { state ->
                        if (state.isRefreshing) state.copy(isServerWarming = true) else state
                    }
                }
            } else {
                null
            }
            try {
            repository.fetchScreenerFlow(
                syariahOnly = snapshot.syariahOnly,
                signal = "ALL",
                query = "",
                forceRefresh = forceRefresh
            ).collect { event ->
                when (event) {
                    is ScreenerFetchEvent.Progress -> {
                        _screenerState.update { state ->
                            val partialResponse = ScreenerResponse(
                                updatedAt = "Memindai...",
                                items = event.partialItems
                            )
                            val updated = state.copy(
                                scanProgress = ScanProgress(
                                    scanned = event.scanned,
                                    total = event.total,
                                    currentTicker = event.currentTicker
                                ),
                                screenerState = if (event.partialItems.isNotEmpty()) {
                                    UiLoadState.Ready(data = partialResponse)
                                } else {
                                    state.screenerState
                                }
                            )
                            enrichScreenerDerivedState(updated)
                        }
                    }
                    is ScreenerFetchEvent.Completed -> {
                        val completedResult = event.result
                        _screenerState.update { state ->
                            val newState = when (val res = completedResult) {
                                is RepoResult.Success -> UiLoadState.Ready(
                                    data = res.data,
                                    isFromCache = res.isFromCache,
                                    notice = res.warningMessage
                                )
                                is RepoResult.StandaloneModeNotice -> UiLoadState.StandaloneNotice(res.message)
                                is RepoResult.NeedsConfiguration -> UiLoadState.NeedsConfig(res.message)
                                is RepoResult.Error -> UiLoadState.Error(res.message)
                            }
                            warmingHintJob?.cancel()
                            val updated = state.copy(
                                scanProgress = null,
                                isRefreshing = false,
                                isServerWarming = false,
                                screenerState = newState
                            )
                            enrichScreenerDerivedState(updated)
                        }
                        if (completedResult is RepoResult.Success &&
                            !completedResult.isFromCache &&
                            completedResult.data.items.isNotEmpty()
                        ) {
                            val fallbackRegime = (_screenerState.value.regimeState as? UiLoadState.Ready)?.data?.status
                            viewModelScope.launch {
                                runCatching {
                                    repository.syncScreenerSignalsToMuse(
                                        response = completedResult.data,
                                        fallbackRegime = fallbackRegime
                                    )
                                }
                            }
                        }
                    }
                }
            }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _screenerState.update { state ->
                    val existingReady = state.screenerState as? UiLoadState.Ready
                    val fallbackState = if (existingReady != null && existingReady.data.items.isNotEmpty()) {
                        existingReady.copy(notice = e.message ?: "Gagal memperbarui screener")
                    } else {
                        UiLoadState.Error(e.message ?: "Gagal memuat screener")
                    }
                    state.copy(
                        scanProgress = null,
                        isRefreshing = false,
                        isServerWarming = false,
                        screenerState = fallbackState
                    )
                }
            } finally {
                warmingHintJob?.cancel()
                val currentJob = coroutineContext[Job]
                _screenerState.update { state ->
                    if (screenerJob === currentJob) {
                        state.copy(
                            scanProgress = null,
                            isRefreshing = false,
                            isServerWarming = false
                        )
                    } else {
                        state.copy(isServerWarming = false)
                    }
                }
            }
        }
    }

    fun setSyariahOnly(enabled: Boolean) {
        var needsStandaloneReload = false
        _screenerState.update { state ->
            val raw = (state.screenerState as? UiLoadState.Ready)?.data?.items ?: emptyList()
            if (!enabled &&
                state.dataSourceMode == DataSourceMode.STANDALONE_YAHOO &&
                state.scanProgress == null &&
                raw.isNotEmpty() &&
                raw.none { !it.isSyariah }
            ) {
                needsStandaloneReload = true
            }
            enrichScreenerDerivedState(state.copy(syariahOnly = enabled))
        }
        viewModelScope.launch {
            repository.setSyariahOnlyDefault(enabled)
        }
        if (_screenerState.value.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER) {
            refreshScreener(forceRefresh = false)
        } else if (needsStandaloneReload) {
            refreshScreener(forceRefresh = true)
        }
    }

    fun setVerdictFilter(verdict: String) {
        var needsFetch = false
        _screenerState.update { state ->
            needsFetch = state.screenerState !is UiLoadState.Ready && !state.isRefreshing
            val raw = (state.screenerState as? UiLoadState.Ready)?.data?.items ?: emptyList()
            val updated = state.copy(verdictFilter = verdict)
            updated.copy(sortedItems = applyLocalFilterAndSort(raw, updated))
        }
        if (needsFetch) {
            refreshScreener(forceRefresh = false)
        }
    }

    fun setSearchQuery(query: String) {
        val clean = sanitizeScreenerSearchQuery(query)
        val previousQuery = _screenerState.value.searchQuery
        var needsFetch = false
        _screenerState.update { state ->
            needsFetch = state.screenerState !is UiLoadState.Ready && !state.isRefreshing
            val raw = (state.screenerState as? UiLoadState.Ready)?.data?.items ?: emptyList()
            val updated = state.copy(searchQuery = clean)
            updated.copy(sortedItems = applyLocalFilterAndSort(raw, updated))
        }
        if (clean != previousQuery && needsFetch) {
            searchDebounceJob?.cancel()
            searchDebounceJob = viewModelScope.launch {
                delay(350L)
                val current = _screenerState.value
                if (current.screenerState !is UiLoadState.Ready && !current.isRefreshing) {
                    refreshScreener(forceRefresh = false)
                }
            }
        }
    }

    fun setSort(sort: ScreenerSort) {
        _screenerState.update { state ->
            val raw = (state.screenerState as? UiLoadState.Ready)?.data?.items ?: emptyList()
            val updated = state.copy(sortBy = sort)
            updated.copy(sortedItems = applyLocalFilterAndSort(raw, updated))
        }
    }

    private fun enrichScreenerDerivedState(state: ScreenerUiState): ScreenerUiState {
        val screenerData = (state.screenerState as? UiLoadState.Ready)?.data
        val rawItems = screenerData?.items ?: emptyList()
        val syariahScopedItems = if (state.syariahOnly) {
            rawItems.filter { it.isSyariah }
        } else {
            rawItems
        }
        val regimeData = (state.regimeState as? UiLoadState.Ready)?.data
        val tacticalSummary = TacticalCandidateEvaluator.evaluate(
            items = syariahScopedItems,
            regime = regimeData,
            screenerRegime = screenerData?.regime
        )
        val sectorRegimes = if (rawItems.isNotEmpty()) {
            SectorRegimeEvaluator.evaluateSectorRegimes(
                SectorRegimeEvaluator.fromScreenerItems(rawItems)
            )
        } else {
            emptyList()
        }
        val enriched = state.copy(
            universeCount = syariahScopedItems.size,
            tacticalSummary = tacticalSummary,
            sectorRegimeList = sectorRegimes,
            sectorRegimeByName = sectorRegimes.associateBy { it.sector.name }
        )
        return enriched.copy(sortedItems = applyLocalFilterAndSort(rawItems, enriched))
    }

    private fun applyLocalFilterAndSort(
        items: List<ScreenerItemDto>,
        state: ScreenerUiState
    ): List<ScreenerItemDto> {
        val isTacticalFilter = state.verdictFilter.equals(
            TacticalCandidateEvaluator.SIGNAL_LABEL_TACTICAL,
            ignoreCase = true
        )
        val tacticalOrderIndex = if (isTacticalFilter) {
            state.tacticalSummary.candidates
                .mapIndexed { index, candidate -> candidate.item.ticker.uppercase() to index }
                .toMap()
        } else {
            emptyMap()
        }
        val filtered = items.filter { item ->
            val matchSyariah = !state.syariahOnly || item.isSyariah
            val verdictUpper = item.verdict.orEmpty().uppercase()
            val matchVerdict = when (state.verdictFilter.uppercase()) {
                "ALL" -> true
                "LAYAK" -> isPositiveScreenerBuyVerdict(verdictUpper)
                TacticalCandidateEvaluator.SIGNAL_LABEL_TACTICAL -> item.ticker.uppercase() in tacticalOrderIndex
                "TUNGGU" -> !isNegatedOrAvoidScreenerVerdict(verdictUpper) &&
                    (verdictUpper.contains("TUNGGU") || verdictUpper.contains("WAIT") || verdictUpper.contains("HOLD"))
                "HINDARI" -> isNegatedOrAvoidScreenerVerdict(verdictUpper)
                else -> verdictUpper == state.verdictFilter.uppercase()
            }
            val matchQuery = state.searchQuery.isBlank() ||
                item.ticker.contains(state.searchQuery, ignoreCase = true) ||
                (item.name?.contains(state.searchQuery, ignoreCase = true) == true)
            matchSyariah && matchVerdict && matchQuery
        }
        return when (state.sortBy) {
            ScreenerSort.POWER_SCORE -> if (isTacticalFilter) {
                filtered.sortedWith(
                    compareBy<ScreenerItemDto> { tacticalOrderIndex[it.ticker.uppercase()] ?: Int.MAX_VALUE }
                        .thenByDescending { it.rawPower ?: it.powerScore ?: Int.MIN_VALUE }
                )
            } else {
                filtered.sortedByDescending { it.powerScore ?: Int.MIN_VALUE }
            }
            ScreenerSort.ML_SHADOW_RANK -> filtered.sortedWith(
                compareByDescending<ScreenerItemDto> {
                    state.mlShadowByTicker[it.ticker.uppercase(Locale.US)]?.csRankPct ?: Double.NEGATIVE_INFINITY
                }.thenByDescending { it.powerScore ?: Int.MIN_VALUE }
            )
            ScreenerSort.RS_IHSG_20D -> filtered.sortedByDescending { it.rsIhsg20d ?: Double.NEGATIVE_INFINITY }
        }
    }

    fun openTickerDetail(rawTicker: String) {
        val clean = rawTicker.uppercase().trim().removeSuffix(".JK")
        if (clean.isEmpty()) return
        aiStockJob?.cancel()
        aiChatJob?.cancel()
        stockbitJob?.cancel()
        brokerTrendJob?.cancel()
        forensicJob?.cancel()
        calendarJob?.cancel()
        mlShadowTickerJob?.cancel()
        catalystAuditJob?.cancel()
        val cachedAi = aiSessionCache[clean]
        _detailState.update {
            it.copy(
                selectedTicker = clean,
                museSendState = computeMuseSendState(
                    detail = null,
                    settings = latestSettings,
                    ledger = latestMuseLedger
                ),
                actionFeedback = null,
                aiDecisionState = cachedAi?.decisionState ?: AiUiState.Idle,
                aiChatMessages = cachedAi?.chatMessages ?: emptyList(),
                isAiChatStreaming = false,
                aiChatError = null,
                lastFailedChatQuestion = null,
                stockbitEnrichment = null,
                isLoadingStockbit = false,
                brokerTrend = null,
                isLoadingBrokerTrend = false,
                forensicFundamental = null,
                isLoadingForensic = false,
                calendarEvents = null,
                isLoadingCalendar = false,
                mlShadowTicker = null,
                isLoadingMlShadow = false,
                isRunningCatalystAudit = false,
                catalystAuditError = null
            )
        }
        loadStockDetail(clean, _detailState.value.timeframe, forceRefresh = false)
    }

    fun setTimeframe(timeframe: ChartTimeframe) {
        val ticker = _detailState.value.selectedTicker ?: return
        _detailState.update { it.copy(timeframe = timeframe) }
        loadStockDetail(ticker, timeframe, forceRefresh = false)
    }

    fun refreshCurrentDetail() {
        val state = _detailState.value
        val ticker = state.selectedTicker ?: return
        loadStockDetail(ticker, state.timeframe, forceRefresh = true)
    }

    fun refreshStockbitEnrichment(ticker: String) {
        val clean = ticker.uppercase().trim().removeSuffix(".JK")
        if (clean.isEmpty()) return
        stockbitJob?.cancel()
        stockbitJob = viewModelScope.launch {
            _detailState.update { it.copy(isLoadingStockbit = true) }
            try {
                val enrichment = repository.fetchStockbitEnrichment(clean)
                if (_detailState.value.selectedTicker.equals(clean, ignoreCase = true)) {
                    _detailState.update {
                        it.copy(
                            stockbitEnrichment = enrichment,
                            isLoadingStockbit = false
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (_detailState.value.selectedTicker.equals(clean, ignoreCase = true)) {
                    _detailState.update { it.copy(isLoadingStockbit = false) }
                }
            }
        }
    }

    fun refreshBrokerTrend(ticker: String, forceRefresh: Boolean = false) {
        val clean = ticker.uppercase().trim().removeSuffix(".JK")
        if (clean.isEmpty()) return
        if (!latestSettings.overlayBandarEnabled) {
            brokerTrendJob?.cancel()
            _detailState.update { it.copy(brokerTrend = null, isLoadingBrokerTrend = false) }
            return
        }
        brokerTrendJob?.cancel()
        brokerTrendJob = viewModelScope.launch {
            _detailState.update { it.copy(isLoadingBrokerTrend = true) }
            try {
                val trend = repository.fetchStockbitBrokerTrend(
                    ticker = clean,
                    days = 5,
                    forceRefresh = forceRefresh
                )
                if (_detailState.value.selectedTicker.equals(clean, ignoreCase = true)) {
                    _detailState.update {
                        it.copy(
                            brokerTrend = trend,
                            isLoadingBrokerTrend = false
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (_detailState.value.selectedTicker.equals(clean, ignoreCase = true)) {
                    _detailState.update { it.copy(isLoadingBrokerTrend = false) }
                }
            }
        }
    }

    fun refreshForensicFundamental(ticker: String, forceRefresh: Boolean = false) {
        val clean = ticker.uppercase().trim().removeSuffix(".JK")
        if (clean.isEmpty()) return
        if (!latestSettings.overlayForensicEnabled) {
            forensicJob?.cancel()
            _detailState.update { it.copy(forensicFundamental = null, isLoadingForensic = false) }
            return
        }
        forensicJob?.cancel()
        forensicJob = viewModelScope.launch {
            _detailState.update { it.copy(isLoadingForensic = true) }
            try {
                val forensic = repository.fetchStockForensic(
                    ticker = clean,
                    forceRefresh = forceRefresh
                )
                if (_detailState.value.selectedTicker.equals(clean, ignoreCase = true)) {
                    _detailState.update {
                        it.copy(
                            forensicFundamental = forensic,
                            isLoadingForensic = false
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (_detailState.value.selectedTicker.equals(clean, ignoreCase = true)) {
                    _detailState.update { it.copy(isLoadingForensic = false) }
                }
            }
        }
    }

    fun refreshCalendarEvents(ticker: String, forceRefresh: Boolean = false) {
        val clean = ticker.uppercase().trim().removeSuffix(".JK")
        if (clean.isEmpty()) return
        if (!latestSettings.overlayCalendarEnabled) {
            calendarJob?.cancel()
            _detailState.update { it.copy(calendarEvents = null, isLoadingCalendar = false) }
            return
        }
        calendarJob?.cancel()
        calendarJob = viewModelScope.launch {
            _detailState.update { it.copy(isLoadingCalendar = true) }
            try {
                val events = repository.fetchStockCalendarEvents(
                    ticker = clean,
                    forceRefresh = forceRefresh
                )
                if (_detailState.value.selectedTicker.equals(clean, ignoreCase = true)) {
                    _detailState.update {
                        it.copy(
                            calendarEvents = events,
                            isLoadingCalendar = false
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (_detailState.value.selectedTicker.equals(clean, ignoreCase = true)) {
                    _detailState.update { it.copy(isLoadingCalendar = false) }
                }
            }
        }
    }

    private fun isCurrentDetailTicker(cleanTicker: String): Boolean {
        val active = _detailState.value.selectedTicker
            ?: (_detailState.value.detailState as? UiLoadState.Ready)?.data?.ticker
            ?: return false
        return active.uppercase().trim().removeSuffix(".JK") == cleanTicker
    }

    fun refreshMlShadowTicker(ticker: String, forceRefresh: Boolean = false) {
        val clean = ticker.uppercase().trim().removeSuffix(".JK")
        if (clean.isEmpty()) return
        mlShadowTickerJob?.cancel()
        mlShadowTickerJob = viewModelScope.launch {
            _detailState.update { it.copy(isLoadingMlShadow = true, catalystAuditError = null) }
            try {
                val resp = repository.fetchMlShadowTicker(clean, forceRefresh = forceRefresh)
                if (isCurrentDetailTicker(clean)) {
                    _detailState.update {
                        it.copy(
                            mlShadowTicker = resp,
                            isLoadingMlShadow = false
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isCurrentDetailTicker(clean)) {
                    _detailState.update { it.copy(isLoadingMlShadow = false) }
                }
            }
        }
    }

    fun runCatalystAuditForCurrent(forceRefresh: Boolean = false) {
        val currentTicker = _detailState.value.selectedTicker
            ?: (_detailState.value.detailState as? UiLoadState.Ready)?.data?.ticker
            ?: return
        val clean = currentTicker.uppercase().trim().removeSuffix(".JK")
        if (clean.isEmpty()) return
        catalystAuditJob?.cancel()
        lateinit var currentJob: Job
        currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            _detailState.update {
                it.copy(
                    isRunningCatalystAudit = true,
                    catalystAuditError = null
                )
            }
            try {
                val result = repository.runMlCatalystAudit(clean, forceRefresh = forceRefresh)
                if (catalystAuditJob === currentJob && isCurrentDetailTicker(clean)) {
                    result.fold(
                        onSuccess = { audit ->
                            _detailState.update { state ->
                                val existing = state.mlShadowTicker ?: MlShadowTickerResponseDto(
                                    status = "OK",
                                    shadowOnly = true,
                                    ticker = clean,
                                    prediction = null,
                                    catalystAudit = null
                                )
                                state.copy(
                                    mlShadowTicker = existing.copy(catalystAudit = audit),
                                    isRunningCatalystAudit = false,
                                    catalystAuditError = null
                                )
                            }
                            _screenerState.update { sState ->
                                val rankings = sState.mlShadowRankings ?: return@update sState
                                if (rankings.rankings.none { it.ticker.equals(clean, ignoreCase = true) }) {
                                    return@update sState
                                }
                                val updated = rankings.rankings.map { item ->
                                    if (item.ticker.equals(clean, ignoreCase = true)) {
                                        item.copy(
                                            catalystVerdict = audit.verdict,
                                            catalystBias = audit.sentimentBias,
                                            catalystSource = audit.auditSource
                                        )
                                    } else {
                                        item
                                    }
                                }
                                sState.copy(mlShadowRankings = rankings.copy(rankings = updated))
                            }
                        },
                        onFailure = { err ->
                            _detailState.update {
                                it.copy(
                                    isRunningCatalystAudit = false,
                                    catalystAuditError = err.message ?: "Gagal menjalankan Audit Katalis AI."
                                )
                            }
                        }
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (catalystAuditJob === currentJob && isCurrentDetailTicker(clean)) {
                    _detailState.update {
                        it.copy(
                            isRunningCatalystAudit = false,
                            catalystAuditError = e.message ?: "Gagal menjalankan Audit Katalis AI."
                        )
                    }
                }
            } finally {
                if (catalystAuditJob === currentJob) {
                    _detailState.update { it.copy(isRunningCatalystAudit = false) }
                }
            }
        }
        catalystAuditJob = currentJob
        currentJob.start()
    }

    private fun loadStockDetail(
        ticker: String,
        timeframe: ChartTimeframe,
        forceRefresh: Boolean,
        autoRunAiAfterLoad: Boolean = false
    ) {
        val alreadyLoadedStockbit = _detailState.value.stockbitEnrichment
            ?.ticker
            ?.equals(ticker, ignoreCase = true) == true
        if (forceRefresh || !alreadyLoadedStockbit) {
            refreshStockbitEnrichment(ticker)
        }
        val alreadyLoadedBrokerTrend = _detailState.value.brokerTrend
            ?.ticker
            ?.equals(ticker, ignoreCase = true) == true
        if (latestSettings.overlayBandarEnabled && (forceRefresh || !alreadyLoadedBrokerTrend)) {
            refreshBrokerTrend(ticker, forceRefresh = forceRefresh)
        }
        val alreadyLoadedForensic = _detailState.value.forensicFundamental
            ?.ticker
            ?.equals(ticker, ignoreCase = true) == true
        if (latestSettings.overlayForensicEnabled && (forceRefresh || !alreadyLoadedForensic)) {
            refreshForensicFundamental(ticker, forceRefresh = forceRefresh)
        }
        val alreadyLoadedCalendar = _detailState.value.calendarEvents
            ?.ticker
            ?.equals(ticker, ignoreCase = true) == true
        if (latestSettings.overlayCalendarEnabled && (forceRefresh || !alreadyLoadedCalendar)) {
            refreshCalendarEvents(ticker, forceRefresh = forceRefresh)
        }
        val alreadyLoadedMlShadow = _detailState.value.mlShadowTicker
            ?.ticker
            ?.equals(ticker, ignoreCase = true) == true
        if (forceRefresh || !alreadyLoadedMlShadow) {
            refreshMlShadowTicker(ticker, forceRefresh = forceRefresh)
        }
        detailJob?.cancel()
        lateinit var currentJob: Job
        currentJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            val currentReady = _detailState.value.detailState as? UiLoadState.Ready
            val hasSameTickerData = currentReady != null &&
                currentReady.data.ticker.equals(ticker, ignoreCase = true)
            _detailState.update {
                it.copy(
                    detailState = if (hasSameTickerData) it.detailState else UiLoadState.Loading,
                    isRefreshing = hasSameTickerData,
                    isServerWarming = false
                )
            }
            val warmingHintJob = if (_screenerState.value.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER) {
                launch {
                    delay(1500L)
                    _detailState.update { state ->
                        if (state.isRefreshing) state.copy(isServerWarming = true) else state
                    }
                }
            } else {
                null
            }
            val result = try {
                repository.fetchStockDetail(
                    rawTicker = ticker,
                    period = timeframe.period,
                    interval = timeframe.interval,
                    forceRefresh = forceRefresh
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                RepoResult.Error(e.message ?: "Gagal memuat detail saham $ticker.")
            } finally {
                warmingHintJob?.cancel()
                if (detailJob === currentJob) {
                    _detailState.update { it.copy(isRefreshing = false, isServerWarming = false) }
                }
            }
            if (detailJob !== currentJob) return@launch
            _detailState.update { state ->
                state.copy(
                    isRefreshing = false,
                    isServerWarming = false,
                    detailState = when (result) {
                        is RepoResult.Success -> UiLoadState.Ready(
                            data = result.data,
                            isFromCache = result.isFromCache,
                            notice = result.warningMessage,
                            fetchedAtMillis = result.cachedAtMillis,
                            sourceLabel = result.sourceLabel
                        )
                        is RepoResult.StandaloneModeNotice -> UiLoadState.StandaloneNotice(result.message)
                        is RepoResult.NeedsConfiguration -> UiLoadState.NeedsConfig(result.message)
                        is RepoResult.Error -> UiLoadState.Error(result.message)
                    }
                )
            }
            syncMuseSendState(resetError = true)
            if (autoRunAiAfterLoad) {
                if (result is RepoResult.Success) {
                    analyzeCurrentStockWithAi(forceRefresh = true)
                } else {
                    _detailState.update { it.copy(aiDecisionState = AiUiState.Idle) }
                }
            }
        }
        detailJob = currentJob
        currentJob.start()
    }

    fun updateOverlays(transform: (ChartOverlays) -> ChartOverlays) {
        _detailState.update { it.copy(overlays = transform(it.overlays)) }
    }

    fun toggleWatchlist(item: ScreenerItemDto) {
        viewModelScope.launch { repository.toggleWatchlist(item) }
    }

    fun toggleCurrentDetailWatchlist() {
        val detail = (_detailState.value.detailState as? UiLoadState.Ready)?.data ?: return
        viewModelScope.launch { repository.toggleWatchlist(detail) }
    }

    private fun escapeJson(raw: String): String = buildString(raw.length + 8) {
        raw.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) append(' ') else append(ch)
            }
        }
    }

    private fun buildOverlaySnapshotJson(
        detail: StockDetailResponse,
        state: DetailUiState,
        settings: UserSettings,
        regime: RegimeResponse?
    ): String? {
        val anyEnabled = settings.overlayBandarEnabled ||
            settings.overlayForensicEnabled ||
            settings.overlayLiquidityEnabled ||
            settings.overlaySectorRegimeEnabled ||
            settings.overlayCalendarEnabled
        if (!anyEnabled) return null

        val bandarOverlay = if (settings.overlayBandarEnabled) {
            BandarOverlayEvaluator.evaluate(
                trendDto = state.brokerTrend,
                latestBandar = state.stockbitEnrichment?.takeIf { it.available }?.bandar,
                currentPrice = detail.price
            )
        } else {
            null
        }
        val forensicReport = if (settings.overlayForensicEnabled) {
            ForensicQualityEvaluator.evaluate(
                ticker = detail.ticker,
                forensicDto = state.forensicFundamental,
                fundamentalDto = detail.fundamental,
                sectorFallback = detail.sector
            )
        } else {
            null
        }
        val liquidityGuard = if (settings.overlayLiquidityEnabled) {
            LiquidityTradeabilityGuard.evaluate(
                candles = detail.candles,
                board = detail.board,
                orderbook = state.stockbitEnrichment?.takeIf { it.available }?.orderbook,
                warnings = detail.cek?.warnings.orEmpty(),
                vetoReasons = detail.powerScore?.vetoReasons.orEmpty(),
                arbGapRisk = detail.levels?.arbGapRisk == true
            )
        } else {
            null
        }
        val resolvedSector = IdxSyariahUniverse.findMeta(detail.ticker)?.sector
            ?.let { IdxIcSector.fromRawSector(it) }
            ?: IdxIcSector.fromRawSector(detail.sector)
        val sectorRegime = if (settings.overlaySectorRegimeEnabled) {
            _screenerState.value.sectorRegimeByName[resolvedSector.name]
        } else {
            null
        }
        val eventCalendarRisk = if (settings.overlayCalendarEnabled) {
            EventCalendarRiskEvaluator.evaluate(
                calendarEvents = state.calendarEvents,
                warnings = detail.cek?.warnings.orEmpty(),
                vetoReasons = detail.powerScore?.vetoReasons.orEmpty()
            )
        } else {
            null
        }
        val screenerItems = (_screenerState.value.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty()
        val sectorPeerRs20d = screenerItems
            .filter { item ->
                val itemSector = IdxSyariahUniverse.findMeta(item.ticker)?.sector
                    ?.let { IdxIcSector.fromRawSector(it) }
                    ?: IdxIcSector.fromRawSector(item.sector)
                itemSector == resolvedSector
            }
            .mapNotNull { it.rsIhsg20d?.takeIf { v -> v.isFinite() } }
        val matchedScreenerItem = screenerItems.firstOrNull {
            it.ticker.equals(detail.ticker, ignoreCase = true)
        }
        val stockRelativeStrength = SectorRegimeEvaluator.computeRelativeStrength(
            candles = detail.candles,
            sectorPeerRs20dList = sectorPeerRs20d,
            fallbackRs20dVsIhsgPct = matchedScreenerItem?.rsIhsg20d
        )
        val directive = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = settings.effectiveFreeBalanceIdr,
            riskPerTradePct = settings.defaultRiskPct,
            regime = regime,
            bandarOverlay = bandarOverlay,
            forensicReport = forensicReport,
            liquidityGuard = liquidityGuard,
            shadowMode = settings.overlayShadowMode,
            sectorRegime = sectorRegime,
            eventCalendarRisk = eventCalendarRisk,
            stockRelativeStrength = stockRelativeStrength
        )

        val warningsJson = directive.overlayWarnings.take(6).joinToString(",") { w ->
            "{\"level\":${w.level},\"severity\":\"${escapeJson(w.severity)}\",\"category\":\"${escapeJson(w.category)}\",\"title\":\"${escapeJson(w.title)}\"}"
        }
        val payload = buildString {
            append("{\"schemaVersion\":\"1.0\",")
            append("\"shadowMode\":${settings.overlayShadowMode},")
            append("\"bandarStatus\":\"${bandarOverlay?.dataStatus?.name ?: "DISABLED"}\",")
            append("\"bandarTrend\":\"${bandarOverlay?.trendLabel?.name ?: "NONE"}\",")
            append("\"forensicStatus\":\"${forensicReport?.dataStatus?.name ?: "DISABLED"}\",")
            append("\"forensicGrade\":\"${forensicReport?.grade?.name ?: "NONE"}\",")
            append("\"liquiditySeverity\":\"${liquidityGuard?.severity?.name ?: "DISABLED"}\",")
            append("\"sectorRegime\":\"${sectorRegime?.regime?.name ?: "DISABLED"}\",")
            append("\"calendarStatus\":\"${eventCalendarRisk?.dataStatus?.name ?: "DISABLED"}\",")
            append("\"warnings\":[$warningsJson]}")
        }
        return if (payload.length <= 2048) payload else payload.take(2048)
    }

    fun recordCurrentToTracker() {
        val current = _detailState.value
        val detail = (current.detailState as? UiLoadState.Ready)?.data ?: return
        val regimeObj = (_screenerState.value.regimeState as? UiLoadState.Ready)?.data
        val regime = regimeObj?.status
        val overlaySnapshot = buildOverlaySnapshotJson(detail, current, latestSettings, regimeObj)
        viewModelScope.launch {
            _detailState.update { it.copy(isTrackingSubmitting = true, actionFeedback = null) }
            val res = repository.recordToTracker(detail, regime, overlaySnapshot = overlaySnapshot)
            _detailState.update {
                it.copy(
                    isTrackingSubmitting = false,
                    actionFeedback = res.fold(
                        onSuccess = { resp -> resp.message ?: "${detail.ticker} dicatat ke Pelacak Akurasi" },
                        onFailure = { err -> err.message ?: "Gagal mencatat ke Pelacak Akurasi" }
                    )
                )
            }
        }
    }

    fun sendCurrentDetailToMuse() {
        val current = _detailState.value
        if (current.museSendState is MuseSendUiState.Sending) return
        val detail = (current.detailState as? UiLoadState.Ready)?.data ?: return
        val regimeObj = (_screenerState.value.regimeState as? UiLoadState.Ready)?.data
        val regime = regimeObj?.status
        val overlaySnapshot = buildOverlaySnapshotJson(detail, current, latestSettings, regimeObj)
        val targetTicker = MuseSignalDispatcher.normalizeTicker(detail.ticker)
        viewModelScope.launch {
            _detailState.update {
                it.copy(
                    museSendState = MuseSendUiState.Sending,
                    actionFeedback = null
                )
            }
            val result = repository.dispatchDetailSignalToMuse(detail, regime, overlaySnapshot = overlaySnapshot)
            val stillSameTicker = _detailState.value.selectedTicker.equals(targetTicker, ignoreCase = true)
            if (!stillSameTicker) return@launch
            _detailState.update { state ->
                when (result) {
                    is MuseDispatchResult.Sent -> state.copy(
                        museSendState = MuseSendUiState.AlreadySent(
                            verdict = result.entry.verdict,
                            priceDate = result.entry.priceDate,
                            sentAtMillis = result.entry.sentAtMillis,
                            sentAtWibLabel = MuseSignalDispatcher.formatWibDisplay(result.entry.sentAtMillis),
                            justSent = true
                        ),
                        actionFeedback = result.message
                    )
                    is MuseDispatchResult.AlreadySent -> state.copy(
                        museSendState = MuseSendUiState.AlreadySent(
                            verdict = result.entry.verdict,
                            priceDate = result.entry.priceDate,
                            sentAtMillis = result.entry.sentAtMillis,
                            sentAtWibLabel = MuseSignalDispatcher.formatWibDisplay(result.entry.sentAtMillis),
                            justSent = false
                        ),
                        actionFeedback = result.message
                    )
                    is MuseDispatchResult.StandaloneMode -> state.copy(
                        museSendState = MuseSendUiState.Unavailable(
                            message = result.message,
                            requiresServerSetup = true
                        ),
                        actionFeedback = result.message
                    )
                    is MuseDispatchResult.NeedsConfiguration -> state.copy(
                        museSendState = MuseSendUiState.Unavailable(
                            message = result.message,
                            requiresServerSetup = true
                        ),
                        actionFeedback = result.message
                    )
                    is MuseDispatchResult.Offline -> state.copy(
                        museSendState = MuseSendUiState.Error(result.message),
                        actionFeedback = result.message
                    )
                    is MuseDispatchResult.Error -> state.copy(
                        museSendState = MuseSendUiState.Error(result.message),
                        actionFeedback = result.message
                    )
                }
            }
        }
    }

    fun saveOrderToPortfolio(
        ticker: String,
        name: String,
        isSyariah: Boolean,
        lots: Int,
        entryPrice: Double,
        stopLoss: Double,
        tp1: Double,
        validity: String,
        lastPrice: Double?,
        notes: String = "",
        status: String = "OPEN"
    ) {
        if (lots <= 0) return
        val normalizedStatus = if (status.equals("MATCHED", ignoreCase = true)) "MATCHED" else "OPEN"
        viewModelScope.launch {
            repository.addPortfolioPosition(
                PortfolioPositionEntity(
                    ticker = ticker.uppercase().trim(),
                    name = name,
                    isSyariah = isSyariah,
                    status = normalizedStatus,
                    orderValidity = validity,
                    lots = lots,
                    entryPrice = entryPrice,
                    stopLoss = stopLoss,
                    takeProfit1 = tp1,
                    orderDateWib = BeiPricing.currentWibDateIso(),
                    lastPrice = lastPrice,
                    notes = notes
                )
            )
            _detailState.update {
                it.copy(
                    actionFeedback = if (normalizedStatus == "MATCHED") {
                        "Posisi HOLD $lots lot $ticker disimpan ke Portofolio"
                    } else {
                        "Antrean order $validity $lots lot $ticker disimpan ke Portofolio"
                    }
                )
            }
        }
    }

    fun createPriceAlertForCurrent(
        ticker: String,
        stockName: String,
        condition: String,
        targetPrice: Double,
        notes: String
    ) {
        val clean = ticker.uppercase().trim().removeSuffix(".JK")
        if (clean.length < 3 || targetPrice <= 0.0) return
        val rounded = BeiPricing.roundToBeiFraction(targetPrice)
        viewModelScope.launch {
            repository.createPriceAlert(
                rawTicker = clean,
                stockName = stockName.ifBlank { clean },
                condition = condition,
                targetPrice = rounded,
                notes = notes
            )
            val dir = if (condition.equals("BELOW", ignoreCase = true)) "≤" else "≥"
            _detailState.update {
                it.copy(actionFeedback = "Alert harga $clean ($dir ${BeiPricing.formatPriceIdr(rounded)}) aktif")
            }
        }
    }

    fun deletePriceAlert(id: Long) {
        viewModelScope.launch { repository.deletePriceAlert(id) }
    }

    fun analyzeCurrentStockWithAi(forceRefresh: Boolean = false) {
        val detail = (_detailState.value.detailState as? UiLoadState.Ready)?.data ?: return
        val ticker = detail.ticker.uppercase()
        val cached = aiSessionCache[ticker]
        if (!forceRefresh && cached?.decisionState is AiUiState.Success) {
            _detailState.update {
                it.copy(
                    aiDecisionState = cached.decisionState,
                    aiChatMessages = cached.chatMessages
                )
            }
            return
        }

        aiStockJob?.cancel()
        aiStockJob = viewModelScope.launch {
            _detailState.update { it.copy(aiDecisionState = AiUiState.Loading, aiChatError = null) }
            try {
                val regime = (_screenerState.value.regimeState as? UiLoadState.Ready)?.data
                val portfolioPositions = repository.portfolioFlow.first()
                val settings = repository.settingsFlow.first()
                val liveStockbit = _detailState.value.stockbitEnrichment
                    ?.takeIf { it.ticker.isBlank() || it.ticker.equals(ticker, ignoreCase = true) }
                val decision = geminiAnalyzer.analyzeStockDecision(
                    detail = detail,
                    regime = regime,
                    portfolioPositions = portfolioPositions,
                    userSettings = settings,
                    stockbit = liveStockbit
                )
                val successState = AiUiState.Success(decision)
                val prev = aiSessionCache[ticker] ?: CachedAiStockSession()
                aiSessionCache[ticker] = prev.copy(
                    decisionState = successState,
                    chatSession = null
                )
                if (_detailState.value.selectedTicker.equals(ticker, ignoreCase = true)) {
                    _detailState.update { it.copy(aiDecisionState = successState) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val errState = AiUiState.Error(e.message ?: "Gagal menjalankan analisis Gemini.")
                if (_detailState.value.selectedTicker.equals(ticker, ignoreCase = true)) {
                    _detailState.update { it.copy(aiDecisionState = errState) }
                }
            }
        }
    }

    fun retryLastAiChatQuestion() {
        val pending = _detailState.value.lastFailedChatQuestion?.takeIf { it.isNotBlank() } ?: return
        sendAiChatQuestion(pending)
    }

    fun sendAiChatQuestion(rawQuestion: String) {
        val question = rawQuestion.trim()
        if (question.isEmpty() || _detailState.value.isAiChatStreaming) return
        val detail = (_detailState.value.detailState as? UiLoadState.Ready)?.data ?: return
        val ticker = detail.ticker.uppercase()

        aiChatJob?.cancel()
        aiChatJob = viewModelScope.launch {
            val previousMessages = _detailState.value.aiChatMessages
            val userMsg = AiChatMessage(
                id = UUID.randomUUID().toString(),
                isUser = true,
                text = question
            )
            val modelMsgId = UUID.randomUUID().toString()
            val placeholderMsg = AiChatMessage(
                id = modelMsgId,
                isUser = false,
                text = "",
                isStreaming = true
            )
            val updatedInitial = previousMessages + userMsg + placeholderMsg
            _detailState.update {
                it.copy(
                    aiChatMessages = updatedInitial,
                    isAiChatStreaming = true,
                    aiChatError = null,
                    lastFailedChatQuestion = null
                )
            }

            try {
                val existing = aiSessionCache[ticker] ?: CachedAiStockSession()
                val regime = (_screenerState.value.regimeState as? UiLoadState.Ready)?.data
                val portfolioPositions = repository.portfolioFlow.first()
                val settings = repository.settingsFlow.first()
                val currentDecision = (existing.decisionState as? AiUiState.Success)?.data
                val liveStockbit = _detailState.value.stockbitEnrichment
                    ?.takeIf { it.ticker.isBlank() || it.ticker.equals(ticker, ignoreCase = true) }
                var activeChat = existing.chatSession ?: geminiAnalyzer.startStockChatSession(
                    detail = detail,
                    regime = regime,
                    decision = currentDecision,
                    portfolioPositions = portfolioPositions,
                    userSettings = settings,
                    priorMessages = previousMessages,
                    stockbit = liveStockbit
                )
                aiSessionCache[ticker] = existing.copy(chatSession = activeChat)

                geminiAnalyzer.streamChatReply(
                    chat = activeChat,
                    question = question,
                    fallbackChatProvider = {
                        val fallbackChat = geminiAnalyzer.startStockChatSession(
                            detail = detail,
                            regime = regime,
                            decision = currentDecision,
                            portfolioPositions = portfolioPositions,
                            userSettings = settings,
                            priorMessages = previousMessages,
                            useFallbackModel = true,
                            stockbit = liveStockbit
                        )
                        activeChat = fallbackChat
                        aiSessionCache[ticker] = (aiSessionCache[ticker] ?: existing).copy(chatSession = fallbackChat)
                        fallbackChat
                    }
                ).collect { partial ->
                    if (_detailState.value.selectedTicker.equals(ticker, ignoreCase = true)) {
                        _detailState.update { state ->
                            state.copy(
                                aiChatMessages = state.aiChatMessages.map { msg ->
                                    if (msg.id == modelMsgId) msg.copy(text = partial, isStreaming = true)
                                    else msg
                                }
                            )
                        }
                    }
                }

                val finalizedMessages = _detailState.value.aiChatMessages.map { msg ->
                    if (msg.id == modelMsgId) msg.copy(isStreaming = false) else msg
                }
                aiSessionCache[ticker] = (aiSessionCache[ticker] ?: CachedAiStockSession())
                    .copy(chatMessages = finalizedMessages)
                if (_detailState.value.selectedTicker.equals(ticker, ignoreCase = true)) {
                    _detailState.update {
                        it.copy(
                            aiChatMessages = finalizedMessages,
                            isAiChatStreaming = false,
                            lastFailedChatQuestion = null
                        )
                    }
                }
            } catch (e: CancellationException) {
                aiSessionCache[ticker]?.let { cached ->
                    aiSessionCache[ticker] = cached.copy(chatSession = null)
                }
                throw e
            } catch (e: Exception) {
                // Reset chatSession to null so the SDK never retains a broken unpaired user turn (prevents HTTP 400 on next message)
                val cleaned = _detailState.value.aiChatMessages.filterNot {
                    it.id == modelMsgId || it.id == userMsg.id
                }
                aiSessionCache[ticker] = (aiSessionCache[ticker] ?: CachedAiStockSession())
                    .copy(chatMessages = cleaned, chatSession = null)
                if (_detailState.value.selectedTicker.equals(ticker, ignoreCase = true)) {
                    _detailState.update {
                        it.copy(
                            aiChatMessages = cleaned,
                            isAiChatStreaming = false,
                            aiChatError = e.message ?: "Gagal mengirim pertanyaan ke Gemini.",
                            lastFailedChatQuestion = question
                        )
                    }
                }
            }
        }
    }

    fun analyzeScreenerWithAi() {
        val stateSnapshot = _screenerState.value
        val items = stateSnapshot.sortedItems.ifEmpty {
            (stateSnapshot.screenerState as? UiLoadState.Ready)?.data?.items.orEmpty()
        }
        if (items.isEmpty()) {
            _screenerState.update {
                it.copy(aiBriefingState = AiUiState.Error("Data screener belum tersedia untuk dikurasi AI."))
            }
            return
        }

        aiScreenerJob?.cancel()
        aiScreenerJob = viewModelScope.launch {
            _screenerState.update { it.copy(aiBriefingState = AiUiState.Loading) }
            try {
                val regime = (stateSnapshot.regimeState as? UiLoadState.Ready)?.data
                val portfolioPositions = repository.portfolioFlow.first()
                val settings = repository.settingsFlow.first()
                val briefing = geminiAnalyzer.analyzeScreenerTopPicks(
                    regime = regime,
                    items = items,
                    syariahOnly = stateSnapshot.syariahOnly,
                    portfolioPositions = portfolioPositions,
                    tradingProfile = settings.tradingProfile
                )
                _screenerState.update { it.copy(aiBriefingState = AiUiState.Success(briefing)) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _screenerState.update {
                    it.copy(aiBriefingState = AiUiState.Error(e.message ?: "Gagal membuat kurasi Screener AI."))
                }
            }
        }
    }
}

internal fun sanitizeScreenerSearchQuery(raw: String): String =
    raw.uppercase(Locale.US)
        .replace(Regex("[^A-Z0-9. ]"), "")
        .replace(Regex("\\s+"), " ")
        .trimStart()
        .take(24)

internal fun isNegatedOrAvoidScreenerVerdict(verdictUpper: String): Boolean {
    if (verdictUpper.isBlank()) return false
    return verdictUpper.contains("TIDAK LAYAK") ||
        verdictUpper.contains("BELUM LAYAK") ||
        verdictUpper.contains("NOT BUY") ||
        verdictUpper.contains("NON-BUY") ||
        verdictUpper.contains("JANGAN BELI") ||
        verdictUpper.contains("HINDARI") ||
        verdictUpper.contains("AVOID") ||
        verdictUpper.contains("SELL")
}

internal fun isPositiveScreenerBuyVerdict(verdictUpper: String): Boolean {
    if (verdictUpper.isBlank() || isNegatedOrAvoidScreenerVerdict(verdictUpper)) return false
    return verdictUpper.contains("LAYAK") ||
        verdictUpper.contains("BUY") ||
        verdictUpper.contains("ACCUM")
}
