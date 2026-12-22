package com.example.data.repository

import com.example.domain.WibDateFormatters

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.room.withTransaction
import com.example.data.backup.BackupAppSettings
import com.example.data.backup.BackupRestoreSummary
import com.example.data.backup.LocalBackupManager
import com.example.data.cloud.CloudSyncRepository
import com.example.data.cloud.CloudSyncResult
import com.example.data.local.AppThemeMode
import com.example.data.local.BacktestDao
import com.example.data.local.BacktestRunEntity
import com.example.data.local.BacktestTradeEntity
import com.example.data.local.CacheDao
import com.example.data.local.CachedRegimeEntity
import com.example.data.local.CachedScreenerEntity
import com.example.data.local.CachedStockDetailEntity
import com.example.data.local.DataSourceMode
import com.example.data.local.DividendDao
import com.example.data.local.DividendEntity
import com.example.data.local.MarketSnapshotUpdate
import com.example.data.local.PortfolioDao
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertDao
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeDao
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.SahamBotDatabase
import com.example.data.local.SettingsDataStore
import com.example.data.local.SyariahOverrideDao
import com.example.data.local.SyariahOverrideEntity
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.local.WatchlistDao
import com.example.data.local.WatchlistEntity
import com.example.data.local.WidgetDisplayMode
import com.example.domain.BeiPricing
import com.example.domain.ExecutionAlphaCalculator
import com.example.domain.MuseSignalDispatcher
import com.example.widget.SahamBotWidgetProvider
import com.example.workers.MarketAutomationScheduler
import com.example.workers.PriceAlertWorkScheduler
import com.example.workers.StockbitKeepAliveAction
import com.example.workers.StockbitKeepAlivePolicy
import com.example.workers.StockbitKeepAliveScheduler
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.ForensicFundamentalDto
import com.example.data.remote.HealthResponse
import com.example.data.remote.MlCatalystAuditDto
import com.example.data.remote.MlShadowRankingsResponseDto
import com.example.data.remote.MlShadowTickerResponseDto
import com.example.data.remote.RealTimeTickerQuote
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.ScreenerResponse
import com.example.data.remote.StockCalendarEventsDto
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.StockbitBrokerTrendDto
import com.example.data.remote.StockbitEnrichmentDto
import com.example.data.remote.StockbitRefreshResponseDto
import com.example.data.remote.StockbitRefreshedTokensDto
import com.example.data.remote.StockbitStatusDto
import com.example.data.remote.StockEventsBundle
import com.example.data.remote.TrackerActionResponse
import com.example.data.remote.TrackerRecordRequest
import com.example.data.remote.TrackerReportResponse
import com.example.data.remote.YahooFinanceClient
import com.example.data.remote.YahooFinanceMapper
import com.example.domain.IdxStockMeta
import com.example.domain.IdxSyariahUniverse
import com.example.domain.LocalAnalyticsEngine
import com.example.domain.RawBar
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

sealed class RepoResult<out T> {
    data class Success<T>(
        val data: T,
        val isFromCache: Boolean = false,
        val cachedAtMillis: Long? = null,
        val warningMessage: String? = null,
        val sourceLabel: String? = null
    ) : RepoResult<T>()

    data class StandaloneModeNotice(val message: String) : RepoResult<Nothing>()
    data class NeedsConfiguration(val message: String) : RepoResult<Nothing>()
    data class Error(val message: String) : RepoResult<Nothing>()
}

sealed class ScreenerFetchEvent {
    data class Progress(
        val scanned: Int,
        val total: Int,
        val currentTicker: String,
        val partialItems: List<ScreenerItemDto>
    ) : ScreenerFetchEvent()

    data class Completed(val result: RepoResult<ScreenerResponse>) : ScreenerFetchEvent()
}

data class HealthCheckResult(
    val response: HealthResponse,
    val latencyMs: Long
)

data class PriceAlertCheckSummary(
    val checkedTickers: Int,
    val triggeredAlerts: List<PriceAlertEntity>,
    val checkedAtMillis: Long = System.currentTimeMillis()
)

sealed class MuseDispatchResult {
    data class Sent(val entry: MuseSignalDispatcher.SentEntry, val message: String) : MuseDispatchResult()
    data class AlreadySent(val entry: MuseSignalDispatcher.SentEntry, val message: String) : MuseDispatchResult()
    data class StandaloneMode(val message: String) : MuseDispatchResult()
    data class NeedsConfiguration(val message: String) : MuseDispatchResult()
    data class Offline(val message: String) : MuseDispatchResult()
    data class Error(val message: String) : MuseDispatchResult()
}

enum class StockbitKeepAliveOutcome {
    SKIPPED_NOT_CONFIGURED,
    SKIPPED_COOLDOWN,
    SKIPPED_FRESH,
    REFRESHED,
    TOKEN_EXPIRED,
    REFRESH_EXPIRED_LOCALLY,
    TRANSIENT_ERROR
}

class StockRepository(
    internal val context: Context,
    internal val settingsDataStore: SettingsDataStore,
    internal val watchlistDao: WatchlistDao,
    internal val portfolioDao: PortfolioDao,
    internal val realizedTradeDao: RealizedTradeDao,
    internal val dividendDao: DividendDao,
    internal val syariahOverrideDao: SyariahOverrideDao,
    internal val cacheDao: CacheDao,
    internal val backtestDao: BacktestDao,
    internal val priceAlertDao: PriceAlertDao,
    private val cloudSyncRepository: CloudSyncRepository? = null,
    internal val database: SahamBotDatabase = SahamBotDatabase.getInstance(context)
) {
    val settingsFlow: Flow<UserSettings> = settingsDataStore.settingsFlow
    val museSentLedgerFlow: Flow<Map<String, MuseSignalDispatcher.SentEntry>> =
        settingsDataStore.museSentLedgerJsonFlow
            .map { raw -> MuseSignalDispatcher.parseLedgerJson(raw) }
            .flowOn(Dispatchers.IO)
    val watchlistFlow: Flow<List<WatchlistEntity>> = watchlistDao.observeAll()
    val portfolioFlow: Flow<List<PortfolioPositionEntity>> = portfolioDao.observeAll()
    val realizedTradesFlow: Flow<List<RealizedTradeEntity>> = realizedTradeDao.observeAll()
    val dividendsFlow: Flow<List<DividendEntity>> = dividendDao.observeAll()
    val syariahOverridesFlow: Flow<List<SyariahOverrideEntity>> = syariahOverrideDao.observeAll()
    val priceAlertsFlow: Flow<List<PriceAlertEntity>> = priceAlertDao.observeAll()
    val activePriceAlertCountFlow: Flow<Int> = priceAlertDao.observeActiveCount()
    val allBacktestRunsFlow: Flow<List<BacktestRunEntity>> = backtestDao.observeAllRuns()
    val allBacktestTradesFlow: Flow<List<BacktestTradeEntity>> = backtestDao.observeAllTrades()

    private val _triggeredAlertsEvents = MutableSharedFlow<List<PriceAlertEntity>>(extraBufferCapacity = 8)
    val triggeredAlertsEvents: SharedFlow<List<PriceAlertEntity>> = _triggeredAlertsEvents.asSharedFlow()

    fun observePriceAlertsForTicker(ticker: String): Flow<List<PriceAlertEntity>> =
        priceAlertDao.observeByTicker(ticker.uppercase().trim())

    fun observeBacktestRunsByStrategy(profile: TradingProfile): Flow<List<BacktestRunEntity>> =
        backtestDao.observeRunsByStrategy(profile.name)

    fun observeBacktestTradesByStrategy(profile: TradingProfile): Flow<List<BacktestTradeEntity>> =
        backtestDao.observeTradesByStrategy(profile.name)

    // In-memory short-lived cache for IHSG 1Y daily bars to avoid duplicate ^JKSE calls during a scan
    private var cachedIhsgBars: List<RawBar> = emptyList()
    private var cachedIhsgFetchedAt: Long = 0L
    private val ihsgMutex = Mutex()
    internal val stockbitTokenMutex = Mutex()
    internal val museDispatchMutex = Mutex()
    internal val forensicCache = ConcurrentHashMap<String, Pair<Long, ForensicFundamentalDto>>()
    internal val brokerTrendCache = ConcurrentHashMap<String, Pair<Long, StockbitBrokerTrendDto>>()
    internal val calendarEventsCache = ConcurrentHashMap<String, Pair<Long, StockCalendarEventsDto>>()
    internal val mlShadowTickerCache = ConcurrentHashMap<String, Pair<Long, MlShadowTickerResponseDto>>()
    @Volatile internal var mlShadowRankingsCache: Triple<Long, Int, MlShadowRankingsResponseDto>? = null

    private val cloudSyncCoordinator by lazy {
        CloudSyncCoordinator(
            context = context,
            settingsDataStore = settingsDataStore,
            watchlistDao = watchlistDao,
            portfolioDao = portfolioDao,
            realizedTradeDao = realizedTradeDao,
            dividendDao = dividendDao,
            syariahOverrideDao = syariahOverrideDao,
            priceAlertDao = priceAlertDao,
            cloudSyncRepository = cloudSyncRepository,
            database = database,
            isNetworkAvailable = { isNetworkAvailable() },
            onSyariahOverridesUpdated = { refreshSyariahOverridesInMemory() }
        )
    }

    private val portfolioAlertEvaluator by lazy {
        PortfolioAlertEvaluator(
            context = context,
            watchlistDao = watchlistDao,
            portfolioDao = portfolioDao,
            priceAlertDao = priceAlertDao,
            database = database,
            isNetworkAvailable = { isNetworkAvailable() },
            onAlertsTriggered = { triggered -> _triggeredAlertsEvents.tryEmit(triggered) }
        )
    }

    companion object {
        internal const val STOCKBIT_SERVER_REQUIRED_MSG =
            "Aktifkan mode Server Pribadi & isi URL Server untuk menggunakan Stockbit."
        private const val SERVER_DETAIL_CACHE_TTL_MS = 2L * 60L * 1000L
        internal const val FORENSIC_CACHE_TTL_MS = 24L * 60L * 60L * 1000L
        internal const val CALENDAR_CACHE_TTL_MS = 12L * 60L * 60L * 1000L
        private const val BROKER_TREND_MARKET_TTL_MS = 15L * 60L * 1000L
        private const val BROKER_TREND_OFF_HOURS_TTL_MS = 6L * 60L * 60L * 1000L

        fun museServerScope(baseUrl: String): String {
            val normalized = DynamicServerClient.normalizeBaseUrl(baseUrl) ?: baseUrl
            return MuseSignalDispatcher.normalizeServerScope(normalized)
        }

        fun serverCachePrefix(baseUrl: String): String {
            val normalized = DynamicServerClient.normalizeBaseUrl(baseUrl) ?: baseUrl.trim()
            return normalized.hashCode().toUInt().toString(16)
        }

        fun detailCacheKey(
            ticker: String,
            isServerMode: Boolean,
            baseUrl: String = "",
            period: String = "1y",
            interval: String = "1d",
            tradingProfileName: String = TradingProfile.SWING.name,
            syariahOnly: Boolean = false
        ): String {
            val cleanTicker = ticker.uppercase().trim().removeSuffix(".JK")
            return if (isServerMode) {
                val serverKey = serverCachePrefix(baseUrl)
                "server_${serverKey}_${cleanTicker}_${period}_${interval}"
            } else {
                val syariahScope = if (syariahOnly) "syariah" else "all"
                "standalone_${cleanTicker}_${period}_${interval}_${tradingProfileName}_$syariahScope"
            }
        }
    }

    internal inline fun <T> runSuspendCatching(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }

    private fun applyScreenerFilters(
        response: ScreenerResponse,
        syariahOnly: Boolean,
        signal: String,
        query: String
    ): ScreenerResponse {
        val normSignal = signal.trim().uppercase(Locale.US)
        val normQuery = query.trim()
        val filtered = response.items.filter { item ->
            val matchSyariah = !syariahOnly || item.isSyariah
            val verdictUpper = item.verdict.orEmpty().uppercase(Locale.US)
            val matchSignal = when {
                normSignal.isEmpty() || normSignal == "ALL" -> true
                normSignal == "LAYAK" -> verdictUpper.contains("LAYAK") || verdictUpper.contains("BUY")
                normSignal == "TUNGGU" -> verdictUpper.contains("TUNGGU") || verdictUpper.contains("WAIT") || verdictUpper.contains("HOLD")
                normSignal == "HINDARI" -> verdictUpper.contains("HINDARI") || verdictUpper.contains("SELL") || verdictUpper.contains("AVOID")
                else -> verdictUpper == normSignal
            }
            val matchQuery = normQuery.isEmpty() ||
                item.ticker.contains(normQuery, ignoreCase = true) ||
                (item.name?.contains(normQuery, ignoreCase = true) == true) ||
                (item.sector?.contains(normQuery, ignoreCase = true) == true)
            matchSyariah && matchSignal && matchQuery
        }
        return response.copy(items = filtered)
    }

    private fun clearExitBindingDedupPrefs(positionId: Long) {
        portfolioAlertEvaluator.clearExitBindingDedupPrefs(positionId)
    }

    fun observeIsWatchlisted(ticker: String): Flow<Boolean> =
        watchlistDao.observeIsWatchlisted(ticker.uppercase().trim())

    internal fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun isIdxMarketHoursNow(): Boolean {
        val tz = TimeZone.getTimeZone("Asia/Jakarta")
        val cal = Calendar.getInstance(tz)
        val day = cal.get(Calendar.DAY_OF_WEEK)
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return day in Calendar.MONDAY..Calendar.FRIDAY && mins in (9 * 60)..(16 * 60 + 30)
    }

    private fun currentCacheTtlMs(): Long {
        return if (isIdxMarketHoursNow()) 15L * 60L * 1000L else 4L * 60L * 60L * 1000L
    }

    internal fun currentBrokerTrendTtlMs(): Long {
        return if (isIdxMarketHoursNow()) BROKER_TREND_MARKET_TTL_MS else BROKER_TREND_OFF_HOURS_TTL_MS
    }

    private fun currentWibStamp(): String {
        return WibDateFormatters.get("yyyy-MM-dd HH:mm 'WIB'").format(Date())
    }

    suspend fun saveDataSourceMode(mode: DataSourceMode) {
        settingsDataStore.saveDataSourceMode(mode)
        runCatching {
            StockbitKeepAliveScheduler.syncSchedule(context, settingsDataStore.settingsFlow.first())
        }
    }

    suspend fun saveServerConfig(
        baseUrl: String,
        apiKey: String,
        backupBaseUrl: String = "",
        backupApiKey: String = ""
    ) {
        DynamicServerClient.configureFailover(backupBaseUrl, backupApiKey)
        settingsDataStore.saveServerConfig(baseUrl, apiKey, backupBaseUrl, backupApiKey)
        runCatching {
            StockbitKeepAliveScheduler.syncSchedule(context, settingsDataStore.settingsFlow.first())
        }
    }

    internal fun stockbitServerRequiredStatus(): StockbitStatusDto = StockbitStatusDto(
        configured = false,
        valid = false,
        circuitState = "SERVER_REQUIRED",
        message = STOCKBIT_SERVER_REQUIRED_MSG
    )

    internal suspend fun persistRefreshedStockbitTokensLocked(refreshed: StockbitRefreshedTokensDto?) {
        val newAccess = refreshed?.accessToken?.trim().orEmpty()
        if (newAccess.isEmpty()) return
        val newRefresh = refreshed?.refreshToken?.trim()?.takeIf { it.isNotEmpty() }
        settingsDataStore.updateStockbitTokens(
            accessToken = newAccess,
            refreshToken = newRefresh
        )
    }

    suspend fun updateStockbitAccessToken(token: String) {
        stockbitTokenMutex.withLock {
            settingsDataStore.updateStockbitAccessToken(token)
            brokerTrendCache.clear()
            StockbitKeepAliveScheduler.resetCooldown(context)
        }
    }

    suspend fun updateStockbitRefreshToken(token: String) {
        stockbitTokenMutex.withLock {
            settingsDataStore.updateStockbitRefreshToken(token)
            brokerTrendCache.clear()
            StockbitKeepAliveScheduler.resetCooldown(context)
        }
        runCatching {
            StockbitKeepAliveScheduler.syncSchedule(context, settingsDataStore.settingsFlow.first())
        }
    }

    suspend fun updateStockbitTokens(accessToken: String, refreshToken: String) {
        stockbitTokenMutex.withLock {
            settingsDataStore.updateStockbitTokens(
                accessToken = accessToken,
                refreshToken = refreshToken
            )
            brokerTrendCache.clear()
            StockbitKeepAliveScheduler.resetCooldown(context)
        }
        runCatching {
            StockbitKeepAliveScheduler.syncSchedule(context, settingsDataStore.settingsFlow.first())
        }
    }

    suspend fun clearStockbitTokens() {
        stockbitTokenMutex.withLock {
            settingsDataStore.updateStockbitTokens(accessToken = "", refreshToken = "")
            brokerTrendCache.clear()
            StockbitKeepAliveScheduler.resetCooldown(context)
        }
        StockbitKeepAliveScheduler.syncSchedule(context, enabled = false)
    }

    suspend fun checkStockbitStatus(): StockbitStatusDto? = checkStockbitStatusImpl()

    suspend fun fetchStockbitEnrichment(ticker: String): StockbitEnrichmentDto? =
        fetchStockbitEnrichmentImpl(ticker)

    suspend fun refreshStockbitSessionNow(): StockbitRefreshResponseDto? =
        refreshStockbitSessionNowImpl()

    /**
     * Proactively keeps the user's Android Stockbit session alive in the background
     * without hitting the network when tokens are fresh or within cooldown.
     */
    suspend fun keepAliveStockbitSessionIfNeeded(
        forceCheck: Boolean = false
    ): StockbitKeepAliveOutcome = keepAliveStockbitSessionIfNeededImpl(forceCheck)

    suspend fun setOverlayConfig(
        bandarEnabled: Boolean? = null,
        forensicEnabled: Boolean? = null,
        liquidityEnabled: Boolean? = null,
        shadowMode: Boolean? = null,
        sectorRegimeEnabled: Boolean? = null,
        calendarEnabled: Boolean? = null,
        portfolioRiskEnabled: Boolean? = null
    ) {
        settingsDataStore.setOverlayConfig(
            bandarEnabled = bandarEnabled,
            forensicEnabled = forensicEnabled,
            liquidityEnabled = liquidityEnabled,
            shadowMode = shadowMode,
            sectorRegimeEnabled = sectorRegimeEnabled,
            calendarEnabled = calendarEnabled,
            portfolioRiskEnabled = portfolioRiskEnabled
        )
    }

    /**
     * Fetches 3D/5D Stockbit broker trend overlay with 15m (IDX hours) / 6h (off-hours) TTL cache.
     */
    suspend fun fetchStockbitBrokerTrend(
        ticker: String,
        days: Int = 5,
        forceRefresh: Boolean = false
    ): StockbitBrokerTrendDto? = fetchStockbitBrokerTrendImpl(ticker, days, forceRefresh)

    /**
     * Reads last persisted ML Shadow v2.1 rankings from DataStore for instant cold-start rendering.
     */
    suspend fun loadCachedMlShadowRankings(): MlShadowRankingsResponseDto? =
        loadCachedMlShadowRankingsImpl()

    /**
     * Fetches latest Fase 2 ML Shadow v2.1 Top-N rankings from GET /api/ml-shadow/rankings.
     */
    suspend fun fetchMlShadowRankings(
        limit: Int = 120,
        forceRefresh: Boolean = false
    ): MlShadowRankingsResponseDto? = fetchMlShadowRankingsImpl(limit, forceRefresh)

    /**
     * Fetches latest Fase 2 ML Shadow v2.1 prediction & cached Fase 4 catalyst audit for a single ticker.
     */
    suspend fun fetchMlShadowTicker(
        ticker: String,
        forceRefresh: Boolean = false
    ): MlShadowTickerResponseDto? = fetchMlShadowTickerImpl(ticker, forceRefresh)

    /**
     * Triggers on-demand Fase 4 Gemini Bull-vs-Bear Catalyst Audit via POST /api/ml-shadow/catalyst/{ticker}/audit.
     */
    suspend fun runMlCatalystAudit(
        ticker: String,
        forceRefresh: Boolean = false
    ): Result<MlCatalystAuditDto> = runMlCatalystAuditImpl(ticker, forceRefresh)

    /**
     * Fetches forensic fundamental overlay with 24h TTL cache.
     */
    suspend fun fetchStockForensic(
        ticker: String,
        forceRefresh: Boolean = false
    ): ForensicFundamentalDto? = fetchStockForensicImpl(ticker, forceRefresh)

    /**
     * Fetches stock event & corporate action calendar with 12h TTL cache.
     */
    suspend fun fetchStockCalendarEvents(
        ticker: String,
        forceRefresh: Boolean = false
    ): StockCalendarEventsDto? = fetchStockCalendarEventsImpl(ticker, forceRefresh)

    suspend fun saveTradingProfile(profile: TradingProfile) {
        settingsDataStore.saveTradingProfile(profile)
    }

    suspend fun saveThemeMode(themeMode: AppThemeMode) {
        settingsDataStore.saveThemeMode(themeMode)
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        settingsDataStore.setOnboardingCompleted(completed)
    }

    suspend fun setHidePortfolioBalance(hidden: Boolean) {
        settingsDataStore.setHidePortfolioBalance(hidden)
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        settingsDataStore.setAppLockEnabled(enabled)
    }

    suspend fun setBackgroundAlerts(enabled: Boolean, marketHoursOnly: Boolean? = null) {
        settingsDataStore.setBackgroundAlerts(enabled, marketHoursOnly)
        PriceAlertWorkScheduler.syncSchedule(context, enabled)
    }

    suspend fun setSyariahOnlyDefault(enabled: Boolean) {
        settingsDataStore.setSyariahOnlyDefault(enabled)
    }

    suspend fun saveFreeBalanceIdr(balanceIdr: Double) {
        settingsDataStore.saveFreeBalanceIdr(balanceIdr)
    }

    suspend fun saveTradingPreferences(
        capitalIdr: Double,
        riskPct: Double,
        syariahOnlyDefault: Boolean,
        tradingProfile: TradingProfile? = null,
        freeBalanceIdr: Double? = null
    ) {
        settingsDataStore.saveTradingPreferences(capitalIdr, riskPct, syariahOnlyDefault, tradingProfile, freeBalanceIdr)
    }

    suspend fun testHealth(baseUrl: String, apiKey: String): Result<HealthCheckResult> = withContext(Dispatchers.IO) {
        if (!isNetworkAvailable()) {
            return@withContext Result.failure(IllegalStateException("Perangkat sedang offline. Periksa koneksi internet/Wi-Fi Anda."))
        }
        try {
            val api = DynamicServerClient.getApiDirect(baseUrl, apiKey)
            val start = System.currentTimeMillis()
            val health = api.getHealth()
            val latency = (System.currentTimeMillis() - start).coerceAtLeast(1L)
            Result.success(HealthCheckResult(health, latency))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(DynamicServerClient.toDiagnosticMessage(e))
        }
    }

    private suspend fun getIhsgBarsStandalone(forceRefresh: Boolean): List<RawBar> {
        return ihsgMutex.withLock {
            val age = System.currentTimeMillis() - cachedIhsgFetchedAt
            if (!forceRefresh && cachedIhsgBars.isNotEmpty() && age < currentCacheTtlMs()) {
                return@withLock cachedIhsgBars
            }
            val payload = YahooFinanceClient.fetchHistoricalOhlcv("^JKSE", range = "1y", interval = "1d")
            val bars = YahooFinanceMapper.toRawBars(payload.candles)
            if (bars.isNotEmpty()) {
                cachedIhsgBars = bars
                cachedIhsgFetchedAt = System.currentTimeMillis()
            }
            bars
        }
    }

    private suspend fun getCachedOrFetchIhsgBarsBestEffort(): List<RawBar> {
        val (cached, fetchedAt) = ihsgMutex.withLock { cachedIhsgBars to cachedIhsgFetchedAt }
        val isFresh = cached.isNotEmpty() && (System.currentTimeMillis() - fetchedAt) < currentCacheTtlMs()
        if (isFresh) return cached
        if (!isNetworkAvailable()) return cached
        val fresh = runSuspendCatching { getIhsgBarsStandalone(forceRefresh = false) }
            .getOrDefault(emptyList())
        return if (fresh.isNotEmpty()) fresh else cached
    }

    internal suspend fun recordAndTryCloudDelete(collection: String, rawDocId: String) {
        runSuspendCatching { settingsDataStore.recordCloudDeletionTombstone(collection, rawDocId) }
        if (!isNetworkAvailable()) return
        val deleted = runSuspendCatching {
            cloudSyncRepository?.deleteCloudDocument(collection, rawDocId)?.isSuccess == true
        }.getOrDefault(false)
        if (deleted) {
            runSuspendCatching { settingsDataStore.removeCloudDeletionTombstone(collection, rawDocId) }
        }
    }

    private suspend fun clearDeletionTombstone(collection: String, rawDocId: String) {
        runSuspendCatching { settingsDataStore.removeCloudDeletionTombstone(collection, rawDocId) }
    }

    suspend fun fetchRealTimeQuote(rawTicker: String): RepoResult<RealTimeTickerQuote> {
        val clean = rawTicker.uppercase().trim()
        if (clean.isEmpty()) return RepoResult.Error("Kode ticker tidak valid.")
        if (!isNetworkAvailable()) {
            return RepoResult.Error("Perangkat sedang offline. Periksa koneksi internet/Wi-Fi Anda.")
        }
        return try {
            val yahooSymbol = YahooFinanceClient.toYahooIdxSymbol(clean)
            val quote = YahooFinanceClient.fetchRealTimeTicker(symbol = yahooSymbol)
            RepoResult.Success(data = quote, isFromCache = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            RepoResult.Error(DynamicServerClient.toDiagnosticMessage(e).message ?: "Gagal memuat kuotasi real-time $clean")
        }
    }

    suspend fun fetchRegime(forceRefresh: Boolean = false): RepoResult<RegimeResponse> = withContext(Dispatchers.IO) {
        val settings = settingsDataStore.settingsFlow.first()
        val adapter = DynamicServerClient.moshi.adapter(RegimeResponse::class.java)

        if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
            val cached = cacheDao.getRegime()
            if (!forceRefresh && cached != null && (System.currentTimeMillis() - cached.cachedAt) < currentCacheTtlMs()) {
                val parsed = runCatching { adapter.fromJson(cached.jsonPayload) }.getOrNull()
                if (parsed != null) {
                    return@withContext RepoResult.Success(
                        data = parsed,
                        isFromCache = true,
                        cachedAtMillis = cached.cachedAt
                    )
                }
            }
            if (!isNetworkAvailable()) {
                return@withContext fallbackRegimeCache("Perangkat offline — menampilkan snapshot rezim tersimpan.")
            }
            return@withContext try {
                val ihsgBars = getIhsgBarsStandalone(forceRefresh)
                val regime = LocalAnalyticsEngine.analyzeRegime(ihsgBars)
                cacheDao.saveRegime(CachedRegimeEntity(id = 0, jsonPayload = adapter.toJson(regime)))
                SahamBotWidgetProvider.requestUpdate(context)
                RepoResult.Success(data = regime, isFromCache = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val diag = DynamicServerClient.toDiagnosticMessage(e).message ?: "Gagal memuat data ^JKSE"
                fallbackRegimeCache(diag)
            }
        }

        // SAHAM_BOT_SERVER mode
        if (settings.baseUrl.isBlank()) {
            val cached = cacheDao.getRegime()
            if (cached != null) {
                val parsed = runCatching { adapter.fromJson(cached.jsonPayload) }.getOrNull()
                if (parsed != null) {
                    return@withContext RepoResult.Success(
                        data = parsed,
                        isFromCache = true,
                        cachedAtMillis = cached.cachedAt,
                        warningMessage = "URL server belum diatur — menampilkan snapshot rezim terakhir."
                    )
                }
            }
            return@withContext RepoResult.NeedsConfiguration("Atur Base URL server saham-bot di Pengaturan, atau beralih ke Mode Standalone.")
        }

        if (!isNetworkAvailable()) {
            return@withContext fallbackRegimeCache("Perangkat offline — menampilkan snapshot rezim tersimpan.")
        }

        try {
            val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
            val fresh = api.getRegime()
            cacheDao.saveRegime(CachedRegimeEntity(id = 0, jsonPayload = adapter.toJson(fresh)))
            SahamBotWidgetProvider.requestUpdate(context)
            RepoResult.Success(data = fresh, isFromCache = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val diag = DynamicServerClient.toDiagnosticMessage(e).message ?: "Gagal memuat rezim IHSG"
            fallbackRegimeCache(diag)
        }
    }

    private suspend fun fallbackRegimeCache(reason: String): RepoResult<RegimeResponse> {
        val adapter = DynamicServerClient.moshi.adapter(RegimeResponse::class.java)
        val cached = cacheDao.getRegime()
        if (cached != null) {
            val parsed = runCatching { adapter.fromJson(cached.jsonPayload) }.getOrNull()
            if (parsed != null) {
                return RepoResult.Success(
                    data = parsed,
                    isFromCache = true,
                    cachedAtMillis = cached.cachedAt,
                    warningMessage = reason
                )
            }
        }
        return RepoResult.Error(reason)
    }

    fun fetchScreenerFlow(
        syariahOnly: Boolean,
        signal: String,
        query: String,
        forceRefresh: Boolean = false
    ): Flow<ScreenerFetchEvent> = flow {
        val settings = settingsDataStore.settingsFlow.first()
        if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
            val scopeKey = if (syariahOnly) "syariah" else "all"
            val cacheKey = "standalone_screener_v2_${scopeKey}_${settings.tradingProfile.name}"
            val allCacheKey = "standalone_screener_v2_all_${settings.tradingProfile.name}"
            val adapter = DynamicServerClient.moshi.adapter(ScreenerResponse::class.java)
            val now = System.currentTimeMillis()
            val ttlMs = currentCacheTtlMs()
            val primaryCached = cacheDao.getScreener(cacheKey)
            val cached = when {
                primaryCached != null && (now - primaryCached.cachedAt) < ttlMs -> primaryCached
                syariahOnly -> cacheDao.getScreener(allCacheKey)
                else -> primaryCached
            }

            if (!forceRefresh && cached != null && (now - cached.cachedAt) < ttlMs) {
                val parsed = runCatching { adapter.fromJson(cached.jsonPayload) }.getOrNull()
                if (parsed != null && parsed.items.isNotEmpty()) {
                    val scopedResponse = if (syariahOnly) {
                        parsed.copy(items = parsed.items.filter { it.isSyariah })
                    } else {
                        parsed
                    }
                    if (scopedResponse.items.isNotEmpty() && (syariahOnly || scopedResponse.items.any { !it.isSyariah })) {
                        val filtered = applyScreenerFilters(scopedResponse, syariahOnly, signal, query)
                        emit(
                            ScreenerFetchEvent.Completed(
                                RepoResult.Success(
                                    data = filtered,
                                    isFromCache = true,
                                    cachedAtMillis = cached.cachedAt
                                )
                            )
                        )
                        return@flow
                    }
                }
            }

            if (!isNetworkAvailable()) {
                val fallback = fallbackScreenerCache(
                    cacheKey = cacheKey,
                    reason = "Perangkat sedang offline — menampilkan hasil screener tersimpan.",
                    syariahOnly = syariahOnly,
                    signal = signal,
                    query = query
                )
                emit(ScreenerFetchEvent.Completed(fallback))
                return@flow
            }

            try {
                val ihsgBars = getIhsgBarsStandalone(forceRefresh)
                val regime = LocalAnalyticsEngine.analyzeRegime(ihsgBars)
                val regimeStatus = regime.status ?: "DEFENSIVE"

                // Build universe respecting syariahOnly filter (DES OJK Syariah vs Full IDX) + matching Watchlist tickers
                val watchlistItems = watchlistDao.observeAll().first()
                val universeMap = LinkedHashMap<String, IdxStockMeta>()
                val baseUniverse = if (syariahOnly) {
                    IdxSyariahUniverse.effectiveSyariahUniverse()
                } else {
                    IdxSyariahUniverse.effectiveFullIdxUniverse()
                }
                baseUniverse.forEach { meta ->
                    val key = meta.ticker.uppercase()
                    if (!universeMap.containsKey(key)) {
                        universeMap[key] = meta
                    }
                }
                watchlistItems.forEach { w ->
                    val t = w.ticker.uppercase().trim()
                    if (!universeMap.containsKey(t)) {
                        val known = IdxSyariahUniverse.findMeta(t)
                        val resolvedIsSyariah = known?.isSyariah ?: w.isSyariah
                        if (!syariahOnly || resolvedIsSyariah) {
                            universeMap[t] = known ?: IdxStockMeta(
                                ticker = t,
                                name = w.name,
                                sector = "Watchlist",
                                isSyariah = resolvedIsSyariah
                            )
                        }
                    }
                }

                val targets = universeMap.values.toList()
                val total = targets.size
                val collected = mutableListOf<ScreenerItemDto>()
                val semaphore = Semaphore(5)
                val emitBatchSize = 8
                var completedCount = 0

                // Pipeline with Semaphore(5) concurrency and emit UI updates every 8 completed tickers
                // to keep 220+ stock scans fast, smooth, and free of Compose recomposition floods.
                coroutineScope {
                    val resultChannel = Channel<Pair<String, ScreenerItemDto?>>(Channel.UNLIMITED)
                    launch {
                        try {
                            coroutineScope {
                                targets.forEach { meta ->
                                    launch {
                                        semaphore.withPermit {
                                            delay(65L)
                                            val yahooSymbol = YahooFinanceClient.toYahooIdxSymbol(meta.ticker)
                                            val analyzed = runSuspendCatching {
                                                val payload = YahooFinanceClient.fetchHistoricalOhlcv(
                                                    symbol = yahooSymbol,
                                                    range = "1y",
                                                    interval = "1d"
                                                )
                                                val bars = YahooFinanceMapper.toRawBars(payload.candles)
                                                if (bars.size < 20) return@runSuspendCatching null
                                                val resolvedName = payload.quote.shortName?.takeIf { it.isNotBlank() } ?: meta.name
                                                LocalAnalyticsEngine.analyzeStock(
                                                    ticker = meta.ticker,
                                                    name = resolvedName,
                                                    sector = meta.sector,
                                                    board = meta.board,
                                                    isSyariah = meta.isSyariah,
                                                    bars = bars,
                                                    ihsgBars = ihsgBars,
                                                    regimeStatus = regimeStatus,
                                                    tradingProfile = settings.tradingProfile,
                                                    syariahOnly = syariahOnly
                                                ).screenerItem
                                            }.getOrNull()
                                            resultChannel.send(meta.ticker to analyzed)
                                        }
                                    }
                                }
                            }
                        } finally {
                            resultChannel.close()
                        }
                    }

                    for ((completedTicker, analyzed) in resultChannel) {
                        completedCount++
                        if (analyzed != null) {
                            collected.add(analyzed)
                        }
                        if (completedCount % emitBatchSize == 0 || completedCount == total) {
                            emit(
                                ScreenerFetchEvent.Progress(
                                    scanned = completedCount,
                                    total = total,
                                    currentTicker = completedTicker,
                                    partialItems = collected.toList()
                                )
                            )
                        }
                    }
                }

                if (collected.isEmpty()) {
                    val fallback = fallbackScreenerCache(
                        cacheKey = cacheKey,
                        reason = "Gagal mengambil data saham dari Yahoo Finance (kemungkinan batas laju/jaringan).",
                        syariahOnly = syariahOnly,
                        signal = signal,
                        query = query
                    )
                    emit(ScreenerFetchEvent.Completed(fallback))
                    return@flow
                }

                val response = ScreenerResponse(
                    updatedAt = currentWibStamp(),
                    regime = regimeStatus,
                    items = collected
                )
                val isTruncatedResult = total > 0 && collected.size * 2 < total
                if (!isTruncatedResult) {
                    cacheDao.saveScreener(CachedScreenerEntity(cacheKey = cacheKey, jsonPayload = adapter.toJson(response)))
                }
                syncSnapshotsToWatchlistAndPortfolio(collected)
                val partialWarning = if (isTruncatedResult) {
                    "Pemindaian parsial (${collected.size}/$total saham — kemungkinan batas laju Yahoo Finance); hasil tidak disimpan ke cache penuh."
                } else {
                    null
                }
                val filteredResponse = applyScreenerFilters(response, syariahOnly, signal, query)
                emit(
                    ScreenerFetchEvent.Completed(
                        RepoResult.Success(
                            data = filteredResponse,
                            isFromCache = false,
                            warningMessage = partialWarning
                        )
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val diag = DynamicServerClient.toDiagnosticMessage(e).message ?: "Gagal memindai screener standalone"
                emit(
                    ScreenerFetchEvent.Completed(
                        fallbackScreenerCache(
                            cacheKey = cacheKey,
                            reason = diag,
                            syariahOnly = syariahOnly,
                            signal = signal,
                            query = query
                        )
                    )
                )
            }
        } else {
            val result = fetchScreenerFromServer(syariahOnly, signal, query, forceRefresh)
            emit(ScreenerFetchEvent.Completed(result))
        }
    }.flowOn(Dispatchers.IO)

    private suspend fun fetchScreenerFromServer(
        syariahOnly: Boolean,
        signal: String,
        query: String,
        forceRefresh: Boolean = false
    ): RepoResult<ScreenerResponse> {
        val settings = settingsDataStore.settingsFlow.first()
        val serverKey = serverCachePrefix(settings.baseUrl)
        val cacheKey = "screener_${serverKey}_${syariahOnly}_${signal}_${query.trim().uppercase()}"
        val adapter = DynamicServerClient.moshi.adapter(ScreenerResponse::class.java)

        if (settings.baseUrl.isBlank()) {
            return fallbackScreenerCache(
                cacheKey = cacheKey,
                reason = "Atur Base URL server REST API saham-bot di Pengaturan, atau beralih ke Mode Standalone.",
                needsConfig = true
            )
        }

        val serverCacheTtlMs = 2L * 60L * 1000L
        if (!forceRefresh && query.isBlank()) {
            val cached = cacheDao.getScreener(cacheKey)
            if (cached != null && (System.currentTimeMillis() - cached.cachedAt) < serverCacheTtlMs) {
                val parsed = runCatching { adapter.fromJson(cached.jsonPayload) }.getOrNull()
                if (parsed != null) {
                    return RepoResult.Success(
                        data = parsed,
                        isFromCache = true,
                        cachedAtMillis = cached.cachedAt
                    )
                }
            }
        }

        if (!isNetworkAvailable()) {
            return fallbackScreenerCache(
                cacheKey = cacheKey,
                reason = "Perangkat sedang offline — menampilkan hasil screener tersimpan."
            )
        }

        return try {
            val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
            val fresh = api.getScreener(
                syariahOnly = syariahOnly,
                signal = signal,
                query = query.trim().uppercase()
            )
            cacheDao.saveScreener(CachedScreenerEntity(cacheKey = cacheKey, jsonPayload = adapter.toJson(fresh)))
            syncSnapshotsToWatchlistAndPortfolio(fresh.items)
            RepoResult.Success(data = fresh, isFromCache = false)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val diag = DynamicServerClient.toDiagnosticMessage(e).message ?: "Gagal memuat screener"
            fallbackScreenerCache(cacheKey = cacheKey, reason = diag)
        }
    }

    private suspend fun syncSnapshotsToWatchlistAndPortfolio(items: List<ScreenerItemDto>) {
        if (items.isEmpty()) return
        val priceSnapshots = mutableMapOf<String, Double>()
        val batchUpdates = ArrayList<MarketSnapshotUpdate>(items.size)
        items.forEach { item ->
            val t = item.ticker.uppercase().trim()
            batchUpdates.add(
                MarketSnapshotUpdate(
                    ticker = t,
                    price = item.price,
                    changePct = item.changePercent,
                    verdict = item.verdict,
                    powerScore = item.powerScore,
                    asOf = item.asOf
                )
            )
            if (item.price != null && item.price.isFinite() && item.price > 0.0) {
                priceSnapshots[t] = item.price
            }
        }
        watchlistDao.syncMarketSnapshotsBatch(batchUpdates)
        if (priceSnapshots.isNotEmpty()) {
            priceSnapshots.forEach { (ticker, price) ->
                portfolioDao.updateTickerPrice(ticker, price)
            }
            evaluatePriceAlertsWithSnapshots(priceSnapshots)
        }
    }

    private suspend fun fallbackScreenerCache(
        cacheKey: String,
        reason: String,
        needsConfig: Boolean = false,
        syariahOnly: Boolean? = null,
        signal: String = "ALL",
        query: String = ""
    ): RepoResult<ScreenerResponse> {
        val adapter = DynamicServerClient.moshi.adapter(ScreenerResponse::class.java)
        val cached = cacheDao.getScreener(cacheKey)
        if (cached != null) {
            val parsed = runCatching { adapter.fromJson(cached.jsonPayload) }.getOrNull()
            if (parsed != null) {
                val effective = if (syariahOnly != null) {
                    applyScreenerFilters(parsed, syariahOnly, signal, query)
                } else {
                    parsed
                }
                return RepoResult.Success(
                    data = effective,
                    isFromCache = true,
                    cachedAtMillis = cached.cachedAt,
                    warningMessage = reason
                )
            }
        }
        return if (needsConfig) RepoResult.NeedsConfiguration(reason) else RepoResult.Error(reason)
    }

    suspend fun fetchStockDetail(
        rawTicker: String,
        period: String = "1y",
        interval: String = "1d",
        forceRefresh: Boolean = false
    ): RepoResult<StockDetailResponse> = withContext(Dispatchers.IO) {
        val ticker = rawTicker.uppercase().trim().removeSuffix(".JK")
        if (ticker.isEmpty()) return@withContext RepoResult.Error("Kode ticker tidak valid.")

        val settings = settingsDataStore.settingsFlow.first()
        val adapter = DynamicServerClient.moshi.adapter(StockDetailResponse::class.java)

        if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
            val yahooSymbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
            val syariahScope = if (settings.syariahOnlyDefault) "syariah" else "all"
            val cacheKey = "standalone_${ticker}_${period}_${interval}_${settings.tradingProfile.name}_$syariahScope"
            val cached = cacheDao.getStockDetail(cacheKey)
            if (!forceRefresh && cached != null && (System.currentTimeMillis() - cached.cachedAt) < currentCacheTtlMs()) {
                val parsed = runCatching { adapter.fromJson(cached.jsonPayload) }.getOrNull()
                if (parsed != null) {
                    val cachedSource = if (parsed.fundamental != null) {
                        "Yahoo Finance API v8 & v10 ($yahooSymbol)"
                    } else {
                        "Yahoo Finance Chart API v8 ($yahooSymbol)"
                    }
                    return@withContext RepoResult.Success(
                        data = parsed,
                        isFromCache = true,
                        cachedAtMillis = cached.cachedAt,
                        sourceLabel = cachedSource
                    )
                }
            }
            if (!isNetworkAvailable()) {
                return@withContext fallbackDetailCache(
                    cacheKey = cacheKey,
                    reason = "Perangkat sedang offline — menampilkan analisis & candle tersimpan.",
                    sourceLabel = "Yahoo Finance Chart API v8 ($yahooSymbol)"
                )
            }

            return@withContext try {
                // Always fetch 2y daily (1d) bars so 1W+1D MTF, SMA200, RS20H, Backtest, and ATR levels stay 100% accurate.
                val (payload, fundamentalDto) = coroutineScope {
                    val chartDeferred = async {
                        YahooFinanceClient.fetchHistoricalOhlcv(
                            symbol = yahooSymbol,
                            range = "2y",
                            interval = "1d"
                        )
                    }
                    val fundDeferred = async {
                        runSuspendCatching {
                            YahooFinanceClient.fetchFundamentalSummary(
                                symbol = yahooSymbol,
                                fallbackCurrency = "IDR"
                            )
                        }.getOrNull()
                    }
                    chartDeferred.await() to fundDeferred.await()
                }

                val dailyBars = YahooFinanceMapper.toRawBars(payload.candles)
                if (dailyBars.isEmpty()) {
                    return@withContext RepoResult.Error("Data candlestick kosong untuk $ticker di Yahoo Finance.")
                }

                val ihsgBars = runSuspendCatching { getIhsgBarsStandalone(false) }.getOrDefault(emptyList())
                val regimeStatus = if (ihsgBars.isNotEmpty()) {
                    LocalAnalyticsEngine.analyzeRegime(ihsgBars).status ?: "DEFENSIVE"
                } else "DEFENSIVE"

                val knownMeta = IdxSyariahUniverse.findMeta(ticker)
                val resolvedName = knownMeta?.name
                    ?: payload.quote.longName?.takeIf { it.isNotBlank() }
                    ?: payload.quote.shortName?.takeIf { it.isNotBlank() }
                    ?: ticker

                val resolvedSector = knownMeta?.sector ?: "IDX"
                if (knownMeta == null) {
                    IdxSyariahUniverse.registerDynamicStock(
                        IdxStockMeta(
                            ticker = ticker,
                            name = resolvedName,
                            sector = resolvedSector,
                            board = "Utama",
                            isSyariah = false
                        )
                    )
                }
                val fullResult = LocalAnalyticsEngine.analyzeStock(
                    ticker = ticker,
                    name = resolvedName,
                    sector = resolvedSector,
                    board = knownMeta?.board ?: "Utama",
                    isSyariah = knownMeta?.isSyariah ?: false,
                    bars = dailyBars,
                    ihsgBars = ihsgBars,
                    regimeStatus = regimeStatus,
                    fundamental = fundamentalDto,
                    tradingProfile = settings.tradingProfile,
                    syariahOnly = settings.syariahOnlyDefault
                ).detailResponse

                // Resample to 1W candles ONLY for chart display when interval == "1wk"; keep all 1D quantitative metrics intact.
                val displayCandles = when {
                    interval == "1wk" -> LocalAnalyticsEngine.buildWeeklyChartCandles(dailyBars)
                    period == "3mo" && fullResult.candles.size > 66 -> fullResult.candles.takeLast(66)
                    period == "6mo" && fullResult.candles.size > 132 -> fullResult.candles.takeLast(132)
                    period == "1y" && fullResult.candles.size > 252 -> fullResult.candles.takeLast(252)
                    else -> fullResult.candles
                }
                val finalDetail = fullResult.copy(candles = displayCandles)

                val fetchedAt = System.currentTimeMillis()
                val sourceLabel = if (fundamentalDto != null) {
                    "Yahoo Finance API v8 & v10 ($yahooSymbol)"
                } else {
                    "Yahoo Finance Chart API v8 ($yahooSymbol)"
                }
                cacheDao.saveStockDetail(
                    CachedStockDetailEntity(
                        cacheKey = cacheKey,
                        jsonPayload = adapter.toJson(finalDetail),
                        cachedAt = fetchedAt
                    )
                )
                syncDetailToWatchlistAndPortfolio(ticker, finalDetail)
                RepoResult.Success(
                    data = finalDetail,
                    isFromCache = false,
                    cachedAtMillis = fetchedAt,
                    sourceLabel = sourceLabel
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val diag = DynamicServerClient.toDiagnosticMessage(e).message ?: "Gagal memuat detail $ticker"
                fallbackDetailCache(
                    cacheKey = cacheKey,
                    reason = diag,
                    sourceLabel = "Yahoo Finance Chart API v8 ($yahooSymbol)"
                )
            }
        }

        // SAHAM_BOT_SERVER mode
        val serverKey = serverCachePrefix(settings.baseUrl)
        val cacheKey = "server_${serverKey}_${ticker}_${period}_${interval}"
        if (settings.baseUrl.isBlank()) {
            return@withContext fallbackDetailCache(
                cacheKey = cacheKey,
                reason = "Base URL server saham-bot belum diatur di Pengaturan.",
                needsConfig = true
            )
        }

        val serverSource = "Server saham-bot REST API (/api/detail/$ticker)"
        if (!forceRefresh) {
            val cached = cacheDao.getStockDetail(cacheKey)
            if (cached != null && (System.currentTimeMillis() - cached.cachedAt) < SERVER_DETAIL_CACHE_TTL_MS) {
                val parsed = runCatching { adapter.fromJson(cached.jsonPayload) }.getOrNull()
                if (parsed != null) {
                    return@withContext RepoResult.Success(
                        data = parsed,
                        isFromCache = true,
                        cachedAtMillis = cached.cachedAt,
                        sourceLabel = serverSource
                    )
                }
            }
        }

        if (!isNetworkAvailable()) {
            return@withContext fallbackDetailCache(
                cacheKey = cacheKey,
                reason = "Perangkat sedang offline — menampilkan analisis & candle tersimpan."
            )
        }

        try {
            val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
            val rawDetail = api.getStockDetail(ticker = ticker, period = period, interval = interval)
            val sanitizedCandles = rawDetail.candles
                .filter { it.open != null && it.high != null && it.low != null && it.close != null }
                .distinctBy { it.timestamp }
                .sortedBy { it.timestamp }
            val enrichedLevels = rawDetail.levels?.let { lvl ->
                if (lvl.tripleBarrier != null || interval == "1wk") {
                    lvl
                } else {
                    val rawBars = sanitizedCandles.map { c ->
                        RawBar(
                            timestamp = c.timestamp,
                            open = c.open!!,
                            high = c.high!!,
                            low = c.low!!,
                            close = c.close!!,
                            volume = c.volume ?: 0L
                        )
                    }
                    val entryPx = lvl.entryPullbackMa20 ?: rawDetail.price ?: rawBars.lastOrNull()?.close ?: 0.0
                    val slPx = lvl.sl1xAtr ?: (entryPx * 0.94)
                    val tp1Px = lvl.tp1 ?: (entryPx * 1.12)
                    if (entryPx > 0.0 && rawBars.size >= com.example.domain.TripleBarrierForecastEngine.MIN_REQUIRED_BARS) {
                        lvl.copy(
                            tripleBarrier = com.example.domain.TripleBarrierForecastEngine.evaluate(
                                bars = rawBars,
                                entryPrice = entryPx,
                                stopLoss = slPx,
                                takeProfit1 = tp1Px
                            ).toDto()
                        )
                    } else lvl
                }
            }
            val detail = rawDetail.copy(candles = sanitizedCandles, levels = enrichedLevels)

            val fetchedAt = System.currentTimeMillis()
            cacheDao.saveStockDetail(
                CachedStockDetailEntity(
                    cacheKey = cacheKey,
                    jsonPayload = adapter.toJson(detail),
                    cachedAt = fetchedAt
                )
            )
            syncDetailToWatchlistAndPortfolio(ticker, detail)
            RepoResult.Success(
                data = detail,
                isFromCache = false,
                cachedAtMillis = fetchedAt,
                sourceLabel = serverSource
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val diag = DynamicServerClient.toDiagnosticMessage(e).message ?: "Gagal memuat detail $ticker"
            fallbackDetailCache(
                cacheKey = cacheKey,
                reason = diag,
                sourceLabel = "Server saham-bot REST API (/api/detail/$ticker)"
            )
        }
    }

    /**
     * On-demand snapshot analyzer for portfolio tickers that are outside the current Screener list.
     */
    suspend fun fetchQuickScreenerSnapshot(rawTicker: String): ScreenerItemDto? {
        val ticker = rawTicker.uppercase().trim().removeSuffix(".JK")
        if (ticker.isEmpty() || !isNetworkAvailable()) return null
        val settings = settingsDataStore.settingsFlow.first()
        return runSuspendCatching {
            val yahooSymbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
            val payload = YahooFinanceClient.fetchHistoricalOhlcv(
                symbol = yahooSymbol,
                range = "1y",
                interval = "1d"
            )
            val bars = YahooFinanceMapper.toRawBars(payload.candles)
            if (bars.size < 20) return@runSuspendCatching null
            val ihsgBars = runSuspendCatching { getIhsgBarsStandalone(false) }.getOrDefault(emptyList())
            val regimeStatus = if (ihsgBars.isNotEmpty()) {
                LocalAnalyticsEngine.analyzeRegime(ihsgBars).status ?: "DEFENSIVE"
            } else "DEFENSIVE"
            val knownMeta = IdxSyariahUniverse.findMeta(ticker)
            val resolvedName = knownMeta?.name
                ?: payload.quote.shortName?.takeIf { it.isNotBlank() }
                ?: ticker
            if (knownMeta == null) {
                IdxSyariahUniverse.registerDynamicStock(
                    IdxStockMeta(
                        ticker = ticker,
                        name = resolvedName,
                        sector = "IDX",
                        board = "Utama",
                        isSyariah = false
                    )
                )
            }
            val item = LocalAnalyticsEngine.analyzeStock(
                ticker = ticker,
                name = resolvedName,
                sector = knownMeta?.sector ?: "IDX",
                board = knownMeta?.board ?: "Utama",
                isSyariah = knownMeta?.isSyariah ?: false,
                bars = bars,
                ihsgBars = ihsgBars,
                regimeStatus = regimeStatus,
                tradingProfile = settings.tradingProfile,
                syariahOnly = settings.syariahOnlyDefault
            ).screenerItem
            if (item.price != null && item.price > 0.0) {
                portfolioDao.updateTickerPrice(ticker, item.price)
            }
            item
        }.getOrNull()
    }

    private suspend fun syncDetailToWatchlistAndPortfolio(ticker: String, detail: StockDetailResponse) {
        watchlistDao.updateMarketSnapshot(
            ticker = ticker,
            price = detail.price,
            changePct = detail.changePercent,
            verdict = detail.cek?.verdict,
            powerScore = detail.powerScore?.pct,
            asOf = detail.asOf
        )
        if (detail.price != null && detail.price > 0.0) {
            portfolioDao.updateTickerPrice(ticker, detail.price)
            evaluatePriceAlertsWithSnapshots(mapOf(ticker.uppercase().trim() to detail.price))
        }
    }

    private suspend fun fallbackDetailCache(
        cacheKey: String,
        reason: String,
        needsConfig: Boolean = false,
        sourceLabel: String? = null
    ): RepoResult<StockDetailResponse> {
        val adapter = DynamicServerClient.moshi.adapter(StockDetailResponse::class.java)
        val cached = cacheDao.getStockDetail(cacheKey)
        if (cached != null) {
            val parsed = runCatching { adapter.fromJson(cached.jsonPayload) }.getOrNull()
            if (parsed != null) {
                return RepoResult.Success(
                    data = parsed,
                    isFromCache = true,
                    cachedAtMillis = cached.cachedAt,
                    warningMessage = reason,
                    sourceLabel = sourceLabel
                )
            }
        }
        return if (needsConfig) RepoResult.NeedsConfiguration(reason) else RepoResult.Error(reason)
    }

    suspend fun fetchTrackerReport(): RepoResult<TrackerReportResponse> = fetchTrackerReportImpl()

    suspend fun recordToTracker(
        detail: StockDetailResponse,
        regime: String?,
        overlaySnapshot: String? = null
    ): Result<TrackerActionResponse> = recordToTrackerImpl(detail, regime, overlaySnapshot)

    /**
     * Explicit single-stock dispatch from StockDetailScreen routed strictly through
     * [MuseSignalDispatcher] dedup ledger so identical signals are never POSTed twice.
     */
    suspend fun dispatchDetailSignalToMuse(
        detail: StockDetailResponse,
        regime: String?,
        overlaySnapshot: String? = null
    ): MuseDispatchResult = dispatchDetailSignalToMuseImpl(detail, regime, overlaySnapshot)

    /**
     * Dispatch top 8 candidates by PowerScore (any verdict) plus all BUY verdicts outside top 8
     * to backend POST /api/tracker/record (header X-API-Key) for asynchronous Muse agent polling.
     */
    suspend fun syncScreenerSignalsToMuse(
        response: ScreenerResponse,
        fallbackRegime: String? = null
    ): Int = syncScreenerSignalsToMuseImpl(response, fallbackRegime)

    suspend fun evaluateTracker(): Result<TrackerActionResponse> = evaluateTrackerImpl()

    // --- Local Watchlist & Portfolio Actions ---

    suspend fun toggleWatchlist(item: ScreenerItemDto) {
        val cleanTicker = item.ticker.uppercase().trim()
        val exists = watchlistDao.observeIsWatchlisted(cleanTicker).first()
        if (exists) {
            watchlistDao.deleteByTicker(cleanTicker)
            recordAndTryCloudDelete(CloudSyncRepository.COL_WATCHLIST, cleanTicker)
        } else {
            watchlistDao.upsert(
                WatchlistEntity(
                    ticker = cleanTicker,
                    name = item.name ?: cleanTicker,
                    isSyariah = item.isSyariah,
                    lastPrice = item.price,
                    changePercent = item.changePercent,
                    verdict = item.verdict,
                    powerScore = item.powerScore,
                    asOf = item.asOf
                )
            )
            clearDeletionTombstone(CloudSyncRepository.COL_WATCHLIST, cleanTicker)
        }
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun toggleWatchlist(detail: StockDetailResponse) {
        val cleanTicker = detail.ticker.uppercase().trim()
        val exists = watchlistDao.observeIsWatchlisted(cleanTicker).first()
        if (exists) {
            watchlistDao.deleteByTicker(cleanTicker)
            recordAndTryCloudDelete(CloudSyncRepository.COL_WATCHLIST, cleanTicker)
        } else {
            watchlistDao.upsert(
                WatchlistEntity(
                    ticker = cleanTicker,
                    name = detail.name ?: cleanTicker,
                    isSyariah = detail.isSyariah,
                    lastPrice = detail.price,
                    changePercent = detail.changePercent,
                    verdict = detail.cek?.verdict,
                    powerScore = detail.powerScore?.pct,
                    asOf = detail.asOf
                )
            )
            clearDeletionTombstone(CloudSyncRepository.COL_WATCHLIST, cleanTicker)
        }
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun removeWatchlist(ticker: String) {
        val cleanTicker = ticker.uppercase().trim()
        watchlistDao.deleteByTicker(cleanTicker)
        recordAndTryCloudDelete(CloudSyncRepository.COL_WATCHLIST, cleanTicker)
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun addPortfolioPosition(position: PortfolioPositionEntity) {
        portfolioDao.insert(position)
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun updatePortfolioPosition(position: PortfolioPositionEntity) {
        portfolioDao.update(position)
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun closePortfolioPosition(
        position: PortfolioPositionEntity,
        sellLots: Int,
        sellPrice: Double,
        notes: String,
        setupType: String? = null,
        verdictAtEntry: String? = null,
        powerScoreAtEntry: Int? = null,
        regimeAtEntry: String? = null,
        activeOverlayWarningsJson: String? = null
    ): RealizedTradeEntity {
        val cleanTicker = position.ticker.uppercase().trim().removeSuffix(".JK")
        val actualLots = sellLots.coerceIn(1, position.lots.coerceAtLeast(1))
        val roundedSell = BeiPricing.roundToBeiFraction(sellPrice)
        val shares = actualLots * BeiPricing.SHARES_PER_LOT
        val buyCost = shares * position.entryPrice * (1.0 + BeiPricing.BUY_FEE_RATE)
        val sellProceedsNet = shares * roundedSell * (1.0 - BeiPricing.SELL_FEE_RATE)
        val realizedPnl = sellProceedsNet - buyCost
        val realizedPct = if (buyCost > 0.0) (realizedPnl / buyCost) * 100.0 else 0.0
        val sellDateWib = BeiPricing.currentWibDateIso()
        val buyDateWib = position.orderDateWib.trim().ifBlank { sellDateWib }

        val disciplinePrefix = when {
            position.notes.contains("[PATUH]", ignoreCase = true) -> "[PATUH]"
            position.notes.contains("[OVERRIDE]", ignoreCase = true) -> "[OVERRIDE]"
            else -> null
        }
        val trimmedExitNotes = notes.trim()
        val finalNotes = if (disciplinePrefix != null) {
            when {
                trimmedExitNotes.contains(disciplinePrefix, ignoreCase = true) -> trimmedExitNotes
                trimmedExitNotes.isEmpty() -> disciplinePrefix
                else -> "$disciplinePrefix $trimmedExitNotes"
            }
        } else {
            trimmedExitNotes
        }

        // Populate execution journal metrics from signal_history, position parameters, and cached OHLCV candles
        val matchedSignal = runSuspendCatching {
            database.signalHistoryDao().findLatestSignalOnOrBefore(cleanTicker, buyDateWib.take(10))
        }.getOrNull()
        val resolvedSignalPrice = matchedSignal?.entryPrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: position.entryPrice.takeIf { it.isFinite() && it > 0.0 }
        val resolvedSlippagePct = if (
            resolvedSignalPrice != null &&
            resolvedSignalPrice > 0.0 &&
            position.entryPrice.isFinite() &&
            position.entryPrice > 0.0
        ) {
            (((position.entryPrice - resolvedSignalPrice) / resolvedSignalPrice) * 100.0)
                .takeIf { it.isFinite() }
        } else {
            null
        }
        val resolvedInitialSl = position.stopLoss.takeIf { it.isFinite() && it > 0.0 }
        val resolvedRMultiple = if (
            resolvedInitialSl != null &&
            resolvedInitialSl < position.entryPrice &&
            position.entryPrice.isFinite() &&
            position.entryPrice > 0.0
        ) {
            val riskPerShareNet = (position.entryPrice * (1.0 + BeiPricing.BUY_FEE_RATE)) -
                (resolvedInitialSl * (1.0 - BeiPricing.SELL_FEE_RATE))
            val pnlPerShareNet = (roundedSell * (1.0 - BeiPricing.SELL_FEE_RATE)) -
                (position.entryPrice * (1.0 + BeiPricing.BUY_FEE_RATE))
            if (riskPerShareNet > 0.0) {
                (pnlPerShareNet / riskPerShareNet).takeIf { it.isFinite() }
            } else null
        } else {
            null
        }
        val resolvedThesis = position.notes.trim().ifBlank { finalNotes }.take(240)

        var resolvedMaePct: Double? = null
        var resolvedMfePct: Double? = null
        if (position.entryPrice.isFinite() && position.entryPrice > 0.0) {
            val cachedDetail = runSuspendCatching {
                cacheDao.findLatestStockDetailForTicker(cleanTicker)
            }.getOrNull()
            val detailObj = cachedDetail?.let {
                runCatching {
                    DynamicServerClient.moshi.adapter(StockDetailResponse::class.java).fromJson(it.jsonPayload)
                }.getOrNull()
            }
            val startIso = buyDateWib.take(10)
            val endIso = sellDateWib.take(10)
            val windowCandles = detailObj?.candles.orEmpty().filter { candle ->
                val day = candle.timestamp.take(10)
                day.length == 10 && day >= startIso && day <= endIso
            }
            if (windowCandles.isNotEmpty()) {
                val minLow = windowCandles.mapNotNull { it.low?.takeIf { v -> v.isFinite() && v > 0.0 } }.minOrNull()
                val maxHigh = windowCandles.mapNotNull { it.high?.takeIf { v -> v.isFinite() && v > 0.0 } }.maxOrNull()
                if (minLow != null) {
                    val worstPrice = minOf(minLow, roundedSell)
                    resolvedMaePct = (((worstPrice - position.entryPrice) / position.entryPrice) * 100.0)
                        .coerceAtMost(0.0)
                        .takeIf { it.isFinite() }
                }
                if (maxHigh != null) {
                    val bestPrice = maxOf(maxHigh, roundedSell)
                    resolvedMfePct = (((bestPrice - position.entryPrice) / position.entryPrice) * 100.0)
                        .coerceAtLeast(0.0)
                        .takeIf { it.isFinite() }
                }
            }
        }

        val ihsgBars = getCachedOrFetchIhsgBarsBestEffort()
        val resolvedAlphaVsIhsgPct = ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
            realizedPnlPct = realizedPct,
            buyDateWib = buyDateWib,
            sellDateWib = sellDateWib,
            ihsgBars = ihsgBars
        )

        val trade = RealizedTradeEntity(
            ticker = position.ticker,
            name = position.name,
            isSyariah = position.isSyariah,
            lots = actualLots,
            entryPrice = position.entryPrice,
            exitPrice = roundedSell,
            buyCostIdr = buyCost,
            sellProceedsNetIdr = sellProceedsNet,
            realizedPnlIdr = realizedPnl,
            realizedPnlPct = realizedPct,
            buyDateWib = buyDateWib,
            sellDateWib = sellDateWib,
            notes = finalNotes,
            signalPrice = resolvedSignalPrice,
            slippagePct = resolvedSlippagePct,
            maePct = resolvedMaePct,
            mfePct = resolvedMfePct,
            rMultiple = resolvedRMultiple,
            alphaVsIhsgPct = resolvedAlphaVsIhsgPct,
            initialStopLoss = resolvedInitialSl,
            thesisSummary = resolvedThesis,
            setupType = setupType?.trim()?.uppercase(Locale.US)?.takeIf { it.isNotEmpty() },
            verdictAtEntry = verdictAtEntry?.trim()?.takeIf { it.isNotEmpty() } ?: matchedSignal?.verdict,
            powerScoreAtEntry = powerScoreAtEntry ?: matchedSignal?.powerScore,
            regimeAtEntry = regimeAtEntry?.trim()?.takeIf { it.isNotEmpty() },
            activeOverlayWarningsJson = activeOverlayWarningsJson?.trim()?.takeIf { it.isNotEmpty() }
        )
        val remainingLots = position.lots - actualLots
        database.withTransaction {
            realizedTradeDao.insert(trade)

            if (remainingLots <= 0) {
                portfolioDao.deleteById(position.id)
            } else {
                portfolioDao.update(
                    position.copy(
                        lots = remainingLots,
                        lastPrice = roundedSell
                    )
                )
            }
        }
        if (remainingLots <= 0) {
            clearExitBindingDedupPrefs(position.id)
            recordAndTryCloudDelete(CloudSyncRepository.COL_POSITIONS, "pos_${position.ticker}_${position.createdAt}")
        }
        SahamBotWidgetProvider.requestUpdate(context)
        return trade
    }

    suspend fun deleteRealizedTrade(id: Long) {
        val existing = realizedTradeDao.getById(id)
        realizedTradeDao.deleteById(id)
        if (existing != null) {
            recordAndTryCloudDelete(CloudSyncRepository.COL_REALIZED_TRADES, "tr_${existing.ticker}_${existing.closedAt}")
        }
    }

    suspend fun addDividend(
        rawTicker: String,
        stockName: String,
        lots: Int,
        dividendPerShare: Double,
        taxPct: Double,
        payDateWib: String,
        notes: String
    ): DividendEntity {
        val cleanTicker = rawTicker.uppercase().trim().removeSuffix(".JK")
        val shares = lots.coerceAtLeast(1) * BeiPricing.SHARES_PER_LOT
        val gross = shares * dividendPerShare.coerceAtLeast(0.0)
        val cleanTax = taxPct.coerceIn(0.0, 50.0)
        val net = gross * (1.0 - cleanTax / 100.0)
        val entity = DividendEntity(
            ticker = cleanTicker,
            name = stockName.ifBlank { IdxSyariahUniverse.findMeta(cleanTicker)?.name ?: cleanTicker },
            lots = lots.coerceAtLeast(1),
            dividendPerShare = dividendPerShare,
            grossAmountIdr = gross,
            taxPct = cleanTax,
            netAmountIdr = net,
            payDateWib = payDateWib.ifBlank { BeiPricing.currentWibDateIso() },
            notes = notes.trim()
        )
        dividendDao.insert(entity)
        SahamBotWidgetProvider.requestUpdate(context)
        return entity
    }

    suspend fun deleteDividend(id: Long) {
        val existing = dividendDao.getById(id)
        dividendDao.deleteById(id)
        if (existing != null) {
            recordAndTryCloudDelete(CloudSyncRepository.COL_DIVIDENDS, "div_${existing.ticker}_${existing.recordedAt}")
        }
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun saveSyariahOverride(
        rawTicker: String,
        isSyariah: Boolean,
        desPeriod: String = "DES OJK Kustom",
        notes: String = ""
    ) {
        val cleanTicker = rawTicker.uppercase().trim().removeSuffix(".JK")
        if (cleanTicker.length < 2) return
        syariahOverrideDao.upsert(
            SyariahOverrideEntity(
                ticker = cleanTicker,
                isSyariah = isSyariah,
                desPeriod = desPeriod.trim().ifBlank { "DES OJK Kustom" },
                notes = notes.trim(),
                updatedAt = System.currentTimeMillis()
            )
        )
        clearDeletionTombstone(CloudSyncRepository.COL_SYARIAH_OVERRIDES, cleanTicker)
        refreshSyariahOverridesInMemory()
        cacheDao.clearScreenerCache()
        cacheDao.clearDetailCache()
    }

    suspend fun deleteSyariahOverride(rawTicker: String) {
        val cleanTicker = rawTicker.uppercase().trim().removeSuffix(".JK")
        syariahOverrideDao.deleteByTicker(cleanTicker)
        recordAndTryCloudDelete(CloudSyncRepository.COL_SYARIAH_OVERRIDES, cleanTicker)
        refreshSyariahOverridesInMemory()
        cacheDao.clearScreenerCache()
        cacheDao.clearDetailCache()
    }

    suspend fun resetSyariahOverrides() {
        val all = syariahOverrideDao.getAllOnce()
        syariahOverrideDao.clearAll()
        all.forEach { override ->
            recordAndTryCloudDelete(CloudSyncRepository.COL_SYARIAH_OVERRIDES, override.ticker)
        }
        refreshSyariahOverridesInMemory()
        cacheDao.clearScreenerCache()
        cacheDao.clearDetailCache()
    }

    internal suspend fun refreshSyariahOverridesInMemory() {
        val all = syariahOverrideDao.getAllOnce()
        IdxSyariahUniverse.applyOverrides(all.associate { it.ticker to it.isSyariah })
    }

    suspend fun saveWidgetPreferences(
        displayMode: WidgetDisplayMode,
        pinnedTickers: String,
        hideAmounts: Boolean
    ) {
        settingsDataStore.saveWidgetPreferences(displayMode, pinnedTickers, hideAmounts)
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun fetchStockEventsBundle(rawTicker: String): Result<StockEventsBundle> {
        val cleanTicker = rawTicker.uppercase().trim().removeSuffix(".JK")
        if (cleanTicker.length < 2) {
            return Result.failure(IllegalArgumentException("Kode saham tidak valid."))
        }
        if (!isNetworkAvailable()) {
            return Result.failure(IllegalStateException("Perangkat offline — berita & aksi korporasi membutuhkan internet."))
        }
        return try {
            coroutineScope {
                val newsDeferred = async(Dispatchers.IO) {
                    runSuspendCatching { YahooFinanceClient.fetchTickerNews(cleanTicker, newsCount = 8) }
                        .getOrDefault(emptyList())
                }
                val actionsDeferred = async(Dispatchers.IO) {
                    runSuspendCatching { YahooFinanceClient.fetchCorporateActions(cleanTicker) }
                        .getOrDefault(emptyList())
                }
                val news = newsDeferred.await()
                val actions = actionsDeferred.await()
                val cutoffSec = (System.currentTimeMillis() / 1000L) - (366L * 24L * 3600L)
                val trailing12m = actions
                    .filter { it.type == "DIVIDEN" && it.epochSec >= cutoffSec }
                    .sumOf { it.dividendPerShareIdr ?: 0.0 }
                Result.success(
                    StockEventsBundle(
                        ticker = cleanTicker,
                        news = news,
                        corporateActions = actions.take(16),
                        trailing12mDividendIdr = trailing12m
                    )
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Two-way idempotent Cloud Sync between local Room database and Firebase Firestore.
     * Requires an active Google Sign-In session (enforced by CloudSyncRepository).
     */
    suspend fun syncWithCloud(): Result<CloudSyncResult> =
        cloudSyncCoordinator.syncWithCloud()

    suspend fun markPositionMatched(id: Long, latestPrice: Double? = null) {
        portfolioDao.markAsMatched(id, latestPrice)
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun deletePortfolioPosition(id: Long) {
        val existing = portfolioDao.getById(id)
        portfolioDao.deleteById(id)
        clearExitBindingDedupPrefs(id)
        if (existing != null) {
            recordAndTryCloudDelete(CloudSyncRepository.COL_POSITIONS, "pos_${existing.ticker}_${existing.createdAt}")
        }
        SahamBotWidgetProvider.requestUpdate(context)
    }

    // --- Local Backup & Restore (SAF JSON & CSV) ---

    suspend fun exportBackupJson(uri: Uri): Result<BackupRestoreSummary> = exportBackupJsonImpl(uri)

    suspend fun exportPortfolioCsv(uri: Uri): Result<Int> = exportPortfolioCsvImpl(uri)

    suspend fun importBackupJson(uri: Uri): Result<BackupRestoreSummary> = importBackupJsonImpl(uri)

    suspend fun clearAllCaches() {
        cachedIhsgBars = emptyList()
        cachedIhsgFetchedAt = 0L
        forensicCache.clear()
        brokerTrendCache.clear()
        calendarEventsCache.clear()
        mlShadowTickerCache.clear()
        mlShadowRankingsCache = null
        runCatching { settingsDataStore.saveMlShadowRankingsCacheJson("") }
        YahooFinanceMapper.clearCalendarEventsCache()
        YahooFinanceClient.clearRuntimeCaches()
        cacheDao.clearScreenerCache()
        cacheDao.clearDetailCache()
        cacheDao.clearRegimeCache()
    }

    // --- Local Room Backtest Simulations (implemented in StockRepositoryBacktestAndAlerts.kt) ---

    suspend fun runAndPersistBacktest(
        rawTicker: String,
        profile: TradingProfile
    ): Result<BacktestRunEntity> = runAndPersistBacktestImpl(rawTicker, profile)

    suspend fun runAndPersistBacktestAllProfiles(
        rawTicker: String
    ): Result<List<BacktestRunEntity>> = runAndPersistBacktestAllProfilesImpl(rawTicker)

    suspend fun deleteBacktestRun(runId: String) = deleteBacktestRunImpl(runId)

    suspend fun clearStrategyBacktests(profile: TradingProfile) = clearStrategyBacktestsImpl(profile)

    // --- Local Price Alerts (Room + Live Yahoo Finance Evaluation + Notifications) ---

    suspend fun createPriceAlert(
        rawTicker: String,
        stockName: String,
        condition: String,
        targetPrice: Double,
        notes: String = ""
    ): Long = createPriceAlertImpl(rawTicker, stockName, condition, targetPrice, notes)

    suspend fun togglePriceAlert(id: Long, active: Boolean) = togglePriceAlertImpl(id, active)

    suspend fun deletePriceAlert(id: Long) = deletePriceAlertImpl(id)

    suspend fun evaluatePriceAlertsWithSnapshots(priceMap: Map<String, Double>): List<PriceAlertEntity> =
        portfolioAlertEvaluator.evaluatePriceAlertsWithSnapshots(priceMap)

    suspend fun checkAllActivePriceAlertsNow(): Result<PriceAlertCheckSummary> =
        portfolioAlertEvaluator.checkAllActivePriceAlertsNow()
}
