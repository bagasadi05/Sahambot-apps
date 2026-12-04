package com.example.data.repository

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
import com.example.data.cloud.CloudSyncSnapshot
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
import com.example.notifications.PriceAlertNotifier
import com.example.widget.SahamBotWidgetProvider
import com.example.workers.PriceAlertWorkScheduler
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.HealthResponse
import com.example.data.remote.RealTimeTickerQuote
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.ScreenerResponse
import com.example.data.remote.StockDetailResponse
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

class StockRepository(
    private val context: Context,
    private val settingsDataStore: SettingsDataStore,
    private val watchlistDao: WatchlistDao,
    private val portfolioDao: PortfolioDao,
    private val realizedTradeDao: RealizedTradeDao,
    private val dividendDao: DividendDao,
    private val syariahOverrideDao: SyariahOverrideDao,
    private val cacheDao: CacheDao,
    private val backtestDao: BacktestDao,
    private val priceAlertDao: PriceAlertDao,
    private val cloudSyncRepository: CloudSyncRepository? = null,
    private val database: SahamBotDatabase = SahamBotDatabase.getInstance(context)
) {
    val settingsFlow: Flow<UserSettings> = settingsDataStore.settingsFlow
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
    private val stockbitTokenMutex = Mutex()

    companion object {
        private const val STOCKBIT_SERVER_REQUIRED_MSG =
            "Aktifkan mode Server Pribadi & isi URL Server untuk menggunakan Stockbit."
        private const val SERVER_DETAIL_CACHE_TTL_MS = 2L * 60L * 1000L
    }

    fun observeIsWatchlisted(ticker: String): Flow<Boolean> =
        watchlistDao.observeIsWatchlisted(ticker.uppercase().trim())

    private fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    private fun currentCacheTtlMs(): Long {
        val tz = TimeZone.getTimeZone("Asia/Jakarta")
        val cal = Calendar.getInstance(tz)
        val day = cal.get(Calendar.DAY_OF_WEEK)
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val isMarketHours = day in Calendar.MONDAY..Calendar.FRIDAY && mins in (9 * 60)..(16 * 60 + 30)
        return if (isMarketHours) 15L * 60L * 1000L else 4L * 60L * 60L * 1000L
    }

    private fun currentWibStamp(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm 'WIB'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        return sdf.format(Date())
    }

    suspend fun saveDataSourceMode(mode: DataSourceMode) {
        settingsDataStore.saveDataSourceMode(mode)
    }

    suspend fun saveServerConfig(
        baseUrl: String,
        apiKey: String,
        backupBaseUrl: String = "",
        backupApiKey: String = ""
    ) {
        DynamicServerClient.configureFailover(backupBaseUrl, backupApiKey)
        settingsDataStore.saveServerConfig(baseUrl, apiKey, backupBaseUrl, backupApiKey)
    }

    private fun stockbitServerRequiredStatus(): StockbitStatusDto = StockbitStatusDto(
        configured = false,
        valid = false,
        circuitState = "SERVER_REQUIRED",
        message = STOCKBIT_SERVER_REQUIRED_MSG
    )

    private suspend fun persistRefreshedStockbitTokensLocked(refreshed: StockbitRefreshedTokensDto?) {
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
        }
    }

    suspend fun updateStockbitRefreshToken(token: String) {
        stockbitTokenMutex.withLock {
            settingsDataStore.updateStockbitRefreshToken(token)
        }
    }

    suspend fun clearStockbitTokens() {
        stockbitTokenMutex.withLock {
            settingsDataStore.updateStockbitTokens(accessToken = "", refreshToken = "")
        }
    }

    suspend fun checkStockbitStatus(): StockbitStatusDto? = withContext(Dispatchers.IO) {
        stockbitTokenMutex.withLock {
            val settings = settingsDataStore.settingsFlow.first()
            if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
                return@withLock stockbitServerRequiredStatus()
            }
            if (!isNetworkAvailable()) return@withLock null
            try {
                val status = DynamicServerClient.getStockbitStatus(
                    baseUrl = settings.baseUrl,
                    apiKey = settings.apiKey,
                    stockbitToken = settings.stockbitAccessToken.takeIf { it.isNotBlank() },
                    stockbitRefreshToken = settings.stockbitRefreshToken.takeIf { it.isNotBlank() }
                )
                persistRefreshedStockbitTokensLocked(status.refreshedTokens)
                status
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
    }

    suspend fun fetchStockbitEnrichment(ticker: String): StockbitEnrichmentDto? = withContext(Dispatchers.IO) {
        val cleanTicker = ticker.uppercase().trim().removeSuffix(".JK")
        if (cleanTicker.isEmpty()) return@withContext null
        stockbitTokenMutex.withLock {
            val settings = settingsDataStore.settingsFlow.first()
            if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
                return@withLock StockbitEnrichmentDto(
                    ticker = cleanTicker,
                    available = false,
                    reason = "SERVER_REQUIRED",
                    status = stockbitServerRequiredStatus()
                )
            }
            if (!isNetworkAvailable()) return@withLock null
            try {
                val enrichment = DynamicServerClient.getStockbitEnrichment(
                    baseUrl = settings.baseUrl,
                    apiKey = settings.apiKey,
                    ticker = cleanTicker,
                    stockbitToken = settings.stockbitAccessToken.takeIf { it.isNotBlank() },
                    stockbitRefreshToken = settings.stockbitRefreshToken.takeIf { it.isNotBlank() }
                )
                persistRefreshedStockbitTokensLocked(enrichment.refreshedTokens ?: enrichment.status?.refreshedTokens)
                enrichment
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
    }

    suspend fun refreshStockbitSessionNow(): StockbitRefreshResponseDto? = withContext(Dispatchers.IO) {
        stockbitTokenMutex.withLock {
            val settings = settingsDataStore.settingsFlow.first()
            if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
                return@withLock StockbitRefreshResponseDto(
                    refreshed = false,
                    status = stockbitServerRequiredStatus(),
                    message = STOCKBIT_SERVER_REQUIRED_MSG
                )
            }
            if (settings.stockbitRefreshToken.isBlank() || !isNetworkAvailable()) {
                return@withLock null
            }
            try {
                val response = DynamicServerClient.refreshStockbitToken(
                    baseUrl = settings.baseUrl,
                    apiKey = settings.apiKey,
                    stockbitRefreshToken = settings.stockbitRefreshToken
                )
                if (response.refreshed && !response.accessToken.isNullOrBlank()) {
                    settingsDataStore.updateStockbitTokens(
                        accessToken = response.accessToken,
                        refreshToken = response.refreshToken?.takeIf { it.isNotBlank() }
                    )
                }
                response
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
    }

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
            val api = DynamicServerClient.getApi(baseUrl, apiKey)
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
                if (parsed != null) return@withContext RepoResult.Success(data = parsed, isFromCache = false)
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
                        emit(ScreenerFetchEvent.Completed(RepoResult.Success(data = scopedResponse, isFromCache = false)))
                        return@flow
                    }
                }
            }

            if (!isNetworkAvailable()) {
                val fallback = fallbackScreenerCache(
                    cacheKey = cacheKey,
                    reason = "Perangkat sedang offline — menampilkan hasil screener tersimpan."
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
                                            val analyzed = runCatching {
                                                val payload = YahooFinanceClient.fetchHistoricalOhlcv(
                                                    symbol = yahooSymbol,
                                                    range = "1y",
                                                    interval = "1d"
                                                )
                                                val bars = YahooFinanceMapper.toRawBars(payload.candles)
                                                if (bars.size < 20) return@runCatching null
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
                                                    tradingProfile = settings.tradingProfile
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
                        reason = "Gagal mengambil data saham dari Yahoo Finance (kemungkinan batas laju/jaringan)."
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
                emit(
                    ScreenerFetchEvent.Completed(
                        RepoResult.Success(
                            data = response,
                            isFromCache = false,
                            warningMessage = partialWarning
                        )
                    )
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val diag = DynamicServerClient.toDiagnosticMessage(e).message ?: "Gagal memindai screener standalone"
                emit(ScreenerFetchEvent.Completed(fallbackScreenerCache(cacheKey = cacheKey, reason = diag)))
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
        val cacheKey = "screener_${syariahOnly}_${signal}_${query.trim().uppercase()}"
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
            if (item.price != null && item.price > 0.0) {
                priceSnapshots[t] = item.price
            }
        }
        watchlistDao.syncMarketSnapshotsBatch(batchUpdates)
        if (priceSnapshots.isNotEmpty()) {
            evaluatePriceAlertsWithSnapshots(priceSnapshots)
        }
    }

    private suspend fun fallbackScreenerCache(
        cacheKey: String,
        reason: String,
        needsConfig: Boolean = false
    ): RepoResult<ScreenerResponse> {
        val adapter = DynamicServerClient.moshi.adapter(ScreenerResponse::class.java)
        val cached = cacheDao.getScreener(cacheKey)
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
            val cacheKey = "standalone_${ticker}_${period}_${interval}_${settings.tradingProfile.name}"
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
                        runCatching {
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

                val ihsgBars = runCatching { getIhsgBarsStandalone(false) }.getOrDefault(emptyList())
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
                    tradingProfile = settings.tradingProfile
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
        val cacheKey = "${ticker}_${period}_${interval}"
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
            val detail = rawDetail.copy(candles = sanitizedCandles)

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
        return runCatching {
            val yahooSymbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
            val payload = YahooFinanceClient.fetchHistoricalOhlcv(
                symbol = yahooSymbol,
                range = "1y",
                interval = "1d"
            )
            val bars = YahooFinanceMapper.toRawBars(payload.candles)
            if (bars.size < 20) return@runCatching null
            val ihsgBars = runCatching { getIhsgBarsStandalone(false) }.getOrDefault(emptyList())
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
                tradingProfile = settings.tradingProfile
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

    suspend fun fetchTrackerReport(): RepoResult<TrackerReportResponse> {
        val settings = settingsDataStore.settingsFlow.first()
        if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
            return RepoResult.StandaloneModeNotice(
                "Mode Standalone aktif. Pelacak Akurasi H+5/H+20 berjalan di server REST API saham-bot (opsional di tab Pengaturan)."
            )
        }
        if (settings.baseUrl.isBlank()) {
            return RepoResult.NeedsConfiguration("Hubungkan Base URL server saham-bot di Pengaturan untuk melihat Rapor Akurasi.")
        }
        if (!isNetworkAvailable()) {
            return RepoResult.Error("Perangkat sedang offline.")
        }
        return try {
            val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
            RepoResult.Success(api.getTrackerReport())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            RepoResult.Error(DynamicServerClient.toDiagnosticMessage(e).message ?: "Gagal memuat rapor akurasi")
        }
    }

    suspend fun recordToTracker(detail: StockDetailResponse, regime: String?): Result<TrackerActionResponse> {
        val settings = settingsDataStore.settingsFlow.first()
        if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
            return Result.failure(
                IllegalStateException("Mode Standalone aktif. Pencatatan Pelacak Akurasi membutuhkan Server saham-bot di Pengaturan.")
            )
        }
        if (settings.baseUrl.isBlank()) {
            return Result.failure(IllegalStateException("Base URL belum diatur di Pengaturan."))
        }
        if (!isNetworkAvailable()) {
            return Result.failure(IllegalStateException("Perangkat sedang offline."))
        }
        return try {
            val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
            val response = api.recordToTracker(
                TrackerRecordRequest(
                    ticker = detail.ticker,
                    verdict = detail.cek?.verdict,
                    powerScore = detail.powerScore?.pct,
                    entryPrice = detail.levels?.entryPullbackMa20 ?: detail.price,
                    stopLoss = detail.levels?.sl1xAtr,
                    takeProfit1 = detail.levels?.tp1,
                    regime = regime
                )
            )
            Result.success(response)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(DynamicServerClient.toDiagnosticMessage(e))
        }
    }

    suspend fun evaluateTracker(): Result<TrackerActionResponse> {
        val settings = settingsDataStore.settingsFlow.first()
        if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO) {
            return Result.failure(
                IllegalStateException("Mode Standalone aktif. Evaluasi Pelacak Akurasi membutuhkan Server saham-bot di Pengaturan.")
            )
        }
        if (settings.baseUrl.isBlank()) {
            return Result.failure(IllegalStateException("Base URL belum diatur di Pengaturan."))
        }
        if (!isNetworkAvailable()) {
            return Result.failure(IllegalStateException("Perangkat sedang offline."))
        }
        return try {
            val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
            Result.success(api.evaluateTracker())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(DynamicServerClient.toDiagnosticMessage(e))
        }
    }

    // --- Local Watchlist & Portfolio Actions ---

    suspend fun toggleWatchlist(item: ScreenerItemDto) {
        val cleanTicker = item.ticker.uppercase().trim()
        val exists = watchlistDao.observeIsWatchlisted(cleanTicker).first()
        if (exists) {
            watchlistDao.deleteByTicker(cleanTicker)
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
        }
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun toggleWatchlist(detail: StockDetailResponse) {
        val cleanTicker = detail.ticker.uppercase().trim()
        val exists = watchlistDao.observeIsWatchlisted(cleanTicker).first()
        if (exists) {
            watchlistDao.deleteByTicker(cleanTicker)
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
        }
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun removeWatchlist(ticker: String) {
        watchlistDao.deleteByTicker(ticker.uppercase().trim())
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
        notes: String
    ): RealizedTradeEntity {
        val actualLots = sellLots.coerceIn(1, position.lots.coerceAtLeast(1))
        val roundedSell = BeiPricing.roundToBeiFraction(sellPrice)
        val shares = actualLots * BeiPricing.SHARES_PER_LOT
        val buyCost = shares * position.entryPrice * (1.0 + BeiPricing.BUY_FEE_RATE)
        val sellProceedsNet = shares * roundedSell * (1.0 - BeiPricing.SELL_FEE_RATE)
        val realizedPnl = sellProceedsNet - buyCost
        val realizedPct = if (buyCost > 0.0) (realizedPnl / buyCost) * 100.0 else 0.0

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
            buyDateWib = position.orderDateWib,
            sellDateWib = BeiPricing.currentWibDateIso(),
            notes = finalNotes
        )
        database.withTransaction {
            realizedTradeDao.insert(trade)

            val remainingLots = position.lots - actualLots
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
        SahamBotWidgetProvider.requestUpdate(context)
        return trade
    }

    suspend fun deleteRealizedTrade(id: Long) {
        realizedTradeDao.deleteById(id)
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
        dividendDao.deleteById(id)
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
        refreshSyariahOverridesInMemory()
        cacheDao.clearScreenerCache()
    }

    suspend fun deleteSyariahOverride(rawTicker: String) {
        val cleanTicker = rawTicker.uppercase().trim().removeSuffix(".JK")
        syariahOverrideDao.deleteByTicker(cleanTicker)
        cloudSyncRepository?.deleteCloudSyariahOverride(cleanTicker)
        refreshSyariahOverridesInMemory()
        cacheDao.clearScreenerCache()
    }

    suspend fun resetSyariahOverrides() {
        val all = syariahOverrideDao.getAllOnce()
        syariahOverrideDao.clearAll()
        all.forEach { cloudSyncRepository?.deleteCloudSyariahOverride(it.ticker) }
        refreshSyariahOverridesInMemory()
        cacheDao.clearScreenerCache()
    }

    private suspend fun refreshSyariahOverridesInMemory() {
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
                    runCatching { YahooFinanceClient.fetchTickerNews(cleanTicker, newsCount = 8) }
                        .getOrDefault(emptyList())
                }
                val actionsDeferred = async(Dispatchers.IO) {
                    runCatching { YahooFinanceClient.fetchCorporateActions(cleanTicker) }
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
    suspend fun syncWithCloud(): Result<CloudSyncResult> {
        val cloud = cloudSyncRepository
            ?: return Result.failure(IllegalStateException("Layanan sinkronisasi cloud belum aktif."))
        if (!isNetworkAvailable()) {
            return Result.failure(IllegalStateException("Perangkat offline — tidak dapat menyinkronkan ke cloud."))
        }
        return try {
            val remoteSnapshot = cloud.pullAll().getOrElse { return Result.failure(it) }
            var pulledCount = 0

            // 1. Merge remote Watchlist -> Local Room
            val localWatchlistMap = watchlistDao.getAllOnce().associateBy { it.ticker }
            remoteSnapshot.watchlist.forEach { remote ->
                val local = localWatchlistMap[remote.ticker]
                if (local == null || remote.addedAt > local.addedAt) {
                    watchlistDao.upsert(remote)
                    pulledCount++
                }
            }

            // 2. Merge remote Positions -> Local Room
            val existingPosKeys = portfolioDao.getAllOnce()
                .map { "${it.ticker}_${it.createdAt}" }
                .toHashSet()
            remoteSnapshot.positions.forEach { p ->
                val key = "${p.ticker}_${p.createdAt}"
                if (existingPosKeys.add(key)) {
                    portfolioDao.insert(p)
                    pulledCount++
                }
            }

            // 3. Merge remote Realized Trades -> Local Room
            val existingRealizedKeys = realizedTradeDao.getAllOnce()
                .map { "${it.ticker}_${it.closedAt}" }
                .toHashSet()
            remoteSnapshot.realizedTrades.forEach { t ->
                val key = "${t.ticker}_${t.closedAt}"
                if (existingRealizedKeys.add(key)) {
                    realizedTradeDao.insert(t)
                    pulledCount++
                }
            }

            // 4. Merge remote Dividends -> Local Room
            val existingDivKeys = dividendDao.getAllOnce()
                .map { "${it.ticker}_${it.recordedAt}" }
                .toHashSet()
            remoteSnapshot.dividends.forEach { d ->
                val key = "${d.ticker}_${d.recordedAt}"
                if (existingDivKeys.add(key)) {
                    dividendDao.insert(d)
                    pulledCount++
                }
            }

            // 5. Merge remote Price Alerts -> Local Room
            val existingAlertKeys = priceAlertDao.getAllOnce()
                .map { "${it.ticker}_${it.createdAt}" }
                .toHashSet()
            remoteSnapshot.priceAlerts.forEach { a ->
                val key = "${a.ticker}_${a.createdAt}"
                if (existingAlertKeys.add(key)) {
                    priceAlertDao.insert(a)
                    pulledCount++
                }
            }

            // 6. Merge remote Syariah Overrides -> Local Room
            val localOverrides = syariahOverrideDao.getAllOnce().associateBy { it.ticker }
            remoteSnapshot.syariahOverrides.forEach { remote ->
                val local = localOverrides[remote.ticker]
                if (local == null || remote.updatedAt > local.updatedAt) {
                    syariahOverrideDao.upsert(remote)
                    pulledCount++
                }
            }
            refreshSyariahOverridesInMemory()

            // 7. Push merged local state back to Firestore
            val mergedLocal = CloudSyncSnapshot(
                watchlist = watchlistDao.getAllOnce(),
                positions = portfolioDao.getAllOnce(),
                realizedTrades = realizedTradeDao.getAllOnce(),
                dividends = dividendDao.getAllOnce(),
                priceAlerts = priceAlertDao.getAllOnce(),
                syariahOverrides = syariahOverrideDao.getAllOnce()
            )
            val pushedCount = cloud.pushAll(mergedLocal).getOrElse { return Result.failure(it) }
            SahamBotWidgetProvider.requestUpdate(context)

            Result.success(
                CloudSyncResult(
                    pushedCount = pushedCount,
                    pulledCount = pulledCount
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun markPositionMatched(id: Long, latestPrice: Double? = null) {
        portfolioDao.markAsMatched(id, latestPrice)
        SahamBotWidgetProvider.requestUpdate(context)
    }

    suspend fun deletePortfolioPosition(id: Long) {
        portfolioDao.deleteById(id)
        SahamBotWidgetProvider.requestUpdate(context)
    }

    // --- Local Backup & Restore (SAF JSON & CSV) ---

    suspend fun exportBackupJson(uri: Uri): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        val watchlist = watchlistDao.getAllOnce()
        val positions = portfolioDao.getAllOnce()
        val realized = realizedTradeDao.getAllOnce()
        val dividends = dividendDao.getAllOnce()
        val alerts = priceAlertDao.getAllOnce()
        val overrides = syariahOverrideDao.getAllOnce()
        val currentSettings = BackupAppSettings.fromUserSettings(settingsDataStore.settingsFlow.first())
        val json = LocalBackupManager.buildJsonBackup(
            watchlist = watchlist,
            positions = positions,
            realizedTrades = realized,
            alerts = alerts,
            dividends = dividends,
            syariahOverrides = overrides,
            settings = currentSettings
        )
        LocalBackupManager.writeTextToUri(context, uri, json).map {
            BackupRestoreSummary(
                watchlistCount = watchlist.size,
                positionsCount = positions.size,
                realizedCount = realized.size,
                alertsCount = alerts.size,
                dividendsCount = dividends.size,
                syariahOverridesCount = overrides.size,
                settingsRestored = true
            )
        }
    }

    suspend fun exportPortfolioCsv(uri: Uri): Result<Int> {
        val positions = portfolioDao.getAllOnce()
        val realized = realizedTradeDao.getAllOnce()
        val dividends = dividendDao.getAllOnce()
        val csv = LocalBackupManager.buildPortfolioCsv(positions, realized, dividends)
        return LocalBackupManager.writeTextToUri(context, uri, csv).map {
            positions.size + realized.size + dividends.size
        }
    }

    suspend fun importBackupJson(uri: Uri): Result<BackupRestoreSummary> = withContext(Dispatchers.IO) {
        val readResult = LocalBackupManager.readTextFromUri(context, uri)
        val rawJson = readResult.getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val payload = LocalBackupManager.parseJsonBackup(rawJson)

            var importedPositions = 0
            var importedRealized = 0
            var importedAlerts = 0
            var importedDividends = 0

            database.withTransaction {
                payload.watchlist.forEach { w ->
                    watchlistDao.upsert(
                        WatchlistEntity(
                            ticker = w.ticker.uppercase().trim(),
                            name = w.name,
                            isSyariah = w.isSyariah,
                            lastPrice = w.lastPrice,
                            changePercent = w.changePercent,
                            verdict = w.verdict,
                            powerScore = w.powerScore,
                            asOf = w.asOf,
                            addedAt = w.addedAt
                        )
                    )
                }

                val existingPosKeys = portfolioDao.getAllOnce()
                    .map { "${it.ticker}_${it.status}_${it.lots}_${it.entryPrice}_${it.createdAt}" }
                    .toHashSet()
                payload.portfolioPositions.forEach { p ->
                    val key = "${p.ticker.uppercase().trim()}_${p.status}_${p.lots}_${p.entryPrice}_${p.createdAt}"
                    if (existingPosKeys.add(key)) {
                        portfolioDao.insert(
                            PortfolioPositionEntity(
                                ticker = p.ticker.uppercase().trim(),
                                name = p.name,
                                isSyariah = p.isSyariah,
                                status = p.status,
                                orderValidity = p.orderValidity,
                                lots = p.lots,
                                entryPrice = p.entryPrice,
                                stopLoss = p.stopLoss,
                                takeProfit1 = p.takeProfit1,
                                orderDateWib = p.orderDateWib,
                                lastPrice = p.lastPrice,
                                notes = p.notes,
                                createdAt = p.createdAt
                            )
                        )
                        importedPositions++
                    }
                }

                val existingRealizedKeys = realizedTradeDao.getAllOnce()
                    .map { "${it.ticker}_${it.lots}_${it.entryPrice}_${it.exitPrice}_${it.closedAt}" }
                    .toHashSet()
                payload.realizedTrades.forEach { t ->
                    val key = "${t.ticker.uppercase().trim()}_${t.lots}_${t.entryPrice}_${t.exitPrice}_${t.closedAt}"
                    if (existingRealizedKeys.add(key)) {
                        realizedTradeDao.insert(
                            RealizedTradeEntity(
                                ticker = t.ticker.uppercase().trim(),
                                name = t.name,
                                isSyariah = t.isSyariah,
                                lots = t.lots,
                                entryPrice = t.entryPrice,
                                exitPrice = t.exitPrice,
                                buyCostIdr = t.buyCostIdr,
                                sellProceedsNetIdr = t.sellProceedsNetIdr,
                                realizedPnlIdr = t.realizedPnlIdr,
                                realizedPnlPct = t.realizedPnlPct,
                                buyDateWib = t.buyDateWib,
                                sellDateWib = t.sellDateWib,
                                notes = t.notes,
                                closedAt = t.closedAt
                            )
                        )
                        importedRealized++
                    }
                }

                val existingAlertKeys = priceAlertDao.getAllOnce()
                    .map { "${it.ticker}_${it.condition}_${it.targetPrice}_${it.createdAt}" }
                    .toHashSet()
                payload.priceAlerts.forEach { a ->
                    val key = "${a.ticker.uppercase().trim()}_${a.condition}_${a.targetPrice}_${a.createdAt}"
                    if (existingAlertKeys.add(key)) {
                        priceAlertDao.insert(
                            PriceAlertEntity(
                                ticker = a.ticker.uppercase().trim(),
                                stockName = a.stockName,
                                condition = a.condition,
                                targetPrice = a.targetPrice,
                                isActive = a.isActive,
                                triggeredAt = a.triggeredAt,
                                triggeredPrice = a.triggeredPrice,
                                notes = a.notes,
                                createdAt = a.createdAt
                            )
                        )
                        importedAlerts++
                    }
                }

                val existingDivKeys = dividendDao.getAllOnce()
                    .map { "${it.ticker}_${it.lots}_${it.dividendPerShare}_${it.payDateWib}_${it.recordedAt}" }
                    .toHashSet()
                payload.dividends.forEach { d ->
                    val key = "${d.ticker.uppercase().trim()}_${d.lots}_${d.dividendPerShare}_${d.payDateWib}_${d.recordedAt}"
                    if (existingDivKeys.add(key)) {
                        dividendDao.insert(
                            DividendEntity(
                                ticker = d.ticker.uppercase().trim(),
                                name = d.name,
                                lots = d.lots,
                                dividendPerShare = d.dividendPerShare,
                                grossAmountIdr = d.grossAmountIdr,
                                taxPct = d.taxPct,
                                netAmountIdr = d.netAmountIdr,
                                payDateWib = d.payDateWib,
                                notes = d.notes,
                                recordedAt = d.recordedAt
                            )
                        )
                        importedDividends++
                    }
                }

                payload.syariahOverrides.forEach { o ->
                    syariahOverrideDao.upsert(
                        SyariahOverrideEntity(
                            ticker = o.ticker.uppercase().trim(),
                            isSyariah = o.isSyariah,
                            desPeriod = o.desPeriod,
                            notes = o.notes,
                            updatedAt = o.updatedAt
                        )
                    )
                }
            }
            if (payload.syariahOverrides.isNotEmpty()) {
                refreshSyariahOverridesInMemory()
            }

            var settingsRestored = false
            payload.settings?.let { backupSettings ->
                val effectiveSettings = if (backupSettings.apiKey.isBlank()) {
                    val existingApiKey = settingsDataStore.settingsFlow.first().apiKey
                    backupSettings.copy(apiKey = existingApiKey)
                } else {
                    backupSettings
                }
                settingsDataStore.restoreSettings(effectiveSettings)
                runCatching {
                    PriceAlertWorkScheduler.syncSchedule(context, effectiveSettings.backgroundAlertsEnabled)
                }
                settingsRestored = true
            }

            SahamBotWidgetProvider.requestUpdate(context)
            BackupRestoreSummary(
                watchlistCount = payload.watchlist.size,
                positionsCount = importedPositions,
                realizedCount = importedRealized,
                alertsCount = importedAlerts,
                dividendsCount = importedDividends,
                syariahOverridesCount = payload.syariahOverrides.size,
                settingsRestored = settingsRestored
            )
        }
    }

    suspend fun clearAllCaches() {
        cachedIhsgBars = emptyList()
        cachedIhsgFetchedAt = 0L
        YahooFinanceClient.clearRuntimeCaches()
        cacheDao.clearScreenerCache()
        cacheDao.clearDetailCache()
    }

    // --- Local Room Backtest Simulations ---

    suspend fun runAndPersistBacktest(
        rawTicker: String,
        profile: TradingProfile
    ): Result<BacktestRunEntity> = withContext(Dispatchers.IO) {
        val ticker = rawTicker.uppercase().trim().removeSuffix(".JK")
        if (ticker.length < 3) {
            return@withContext Result.failure(IllegalArgumentException("Kode saham tidak valid (cth: BRIS, TLKM)."))
        }
        if (!isNetworkAvailable()) {
            return@withContext Result.failure(IllegalStateException("Perangkat offline — koneksi internet diperlukan untuk mengunduh data historis 2 tahun."))
        }
        try {
            val symbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
            val payload = YahooFinanceClient.fetchHistoricalOhlcv(
                symbol = symbol,
                range = "2y",
                interval = "1d"
            )
            val dailyBars = YahooFinanceMapper.toRawBars(payload.candles)
            if (dailyBars.size < 75) {
                return@withContext Result.failure(IllegalStateException("Data historis $ticker terlalu pendek (${dailyBars.size} hari bursa, minimal 75 hari)."))
            }

            val sim = withContext(Dispatchers.Default) {
                LocalAnalyticsEngine.runDetailedWalkForwardBacktest(dailyBars, profile)
            }
            val now = System.currentTimeMillis()
            val runId = "${ticker}_${profile.name}_$now"
            val summary = sim.summary

            val runEntity = BacktestRunEntity(
                runId = runId,
                ticker = ticker,
                strategyProfile = profile.name,
                sampleDays = summary.sampleDays,
                totalTrades = summary.totalTrades,
                wins = summary.wins,
                losses = summary.losses,
                winRatePct = summary.winRatePct ?: 0.0,
                profitFactor = summary.profitFactor ?: 0.0,
                avgReturnNetPct = summary.avgReturnNetPct ?: 0.0,
                cumulativeReturnPct = summary.cumulativeReturnPct ?: 0.0,
                maxDrawdownPct = summary.maxDrawdownPct ?: 0.0,
                expectancyPct = summary.expectancyPct ?: 0.0,
                createdAt = now
            )

            val tradeEntities = sim.trades.map { t ->
                BacktestTradeEntity(
                    runId = runId,
                    ticker = ticker,
                    strategyProfile = profile.name,
                    entryDate = t.entryDate,
                    exitDate = t.exitDate,
                    entryPrice = t.entryPrice,
                    stopLossPrice = t.stopLossPrice,
                    takeProfitPrice = t.takeProfitPrice,
                    exitPrice = t.exitPrice,
                    exitReason = t.exitReason,
                    holdingDays = t.holdingDays,
                    netReturnPct = t.netReturnPct,
                    isWin = t.isWin,
                    createdAt = now
                )
            }

            // Replace prior simulation for the same ticker + strategy so aggregate metrics stay accurate
            database.withTransaction {
                backtestDao.deleteTradesForTickerAndStrategy(ticker, profile.name)
                backtestDao.deleteRunsForTickerAndStrategy(ticker, profile.name)
                backtestDao.insertRun(runEntity)
                if (tradeEntities.isNotEmpty()) {
                    backtestDao.insertTrades(tradeEntities)
                }
            }
            Result.success(runEntity)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(
                IllegalStateException(e.message ?: "Gagal menjalankan simulasi backtest untuk $ticker.", e)
            )
        }
    }

    suspend fun runAndPersistBacktestAllProfiles(
        rawTicker: String
    ): Result<List<BacktestRunEntity>> = withContext(Dispatchers.IO) {
        val ticker = rawTicker.uppercase().trim().removeSuffix(".JK")
        if (ticker.length < 3) {
            return@withContext Result.failure(IllegalArgumentException("Kode saham tidak valid (cth: BRIS, TLKM)."))
        }
        if (!isNetworkAvailable()) {
            return@withContext Result.failure(IllegalStateException("Perangkat offline — koneksi internet diperlukan untuk mengunduh data historis 2 tahun."))
        }
        try {
            val symbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
            val payload = YahooFinanceClient.fetchHistoricalOhlcv(
                symbol = symbol,
                range = "2y",
                interval = "1d"
            )
            val dailyBars = YahooFinanceMapper.toRawBars(payload.candles)
            if (dailyBars.size < 75) {
                return@withContext Result.failure(IllegalStateException("Data historis $ticker terlalu pendek (${dailyBars.size} hari bursa, minimal 75 hari)."))
            }

            val baseNow = System.currentTimeMillis()
            val pendingWrites = withContext(Dispatchers.Default) {
                TradingProfile.entries.mapIndexed { idx, profile ->
                    val sim = LocalAnalyticsEngine.runDetailedWalkForwardBacktest(dailyBars, profile)
                val now = baseNow + idx
                val runId = "${ticker}_${profile.name}_$now"
                val summary = sim.summary

                val runEntity = BacktestRunEntity(
                    runId = runId,
                    ticker = ticker,
                    strategyProfile = profile.name,
                    sampleDays = summary.sampleDays,
                    totalTrades = summary.totalTrades,
                    wins = summary.wins,
                    losses = summary.losses,
                    winRatePct = summary.winRatePct ?: 0.0,
                    profitFactor = summary.profitFactor ?: 0.0,
                    avgReturnNetPct = summary.avgReturnNetPct ?: 0.0,
                    cumulativeReturnPct = summary.cumulativeReturnPct ?: 0.0,
                    maxDrawdownPct = summary.maxDrawdownPct ?: 0.0,
                    expectancyPct = summary.expectancyPct ?: 0.0,
                    createdAt = now
                )

                val tradeEntities = sim.trades.map { t ->
                    BacktestTradeEntity(
                        runId = runId,
                        ticker = ticker,
                        strategyProfile = profile.name,
                        entryDate = t.entryDate,
                        exitDate = t.exitDate,
                        entryPrice = t.entryPrice,
                        stopLossPrice = t.stopLossPrice,
                        takeProfitPrice = t.takeProfitPrice,
                        exitPrice = t.exitPrice,
                        exitReason = t.exitReason,
                        holdingDays = t.holdingDays,
                        netReturnPct = t.netReturnPct,
                        isWin = t.isWin,
                        createdAt = now
                    )
                }

                    Triple(profile, runEntity, tradeEntities)
                }
            }

            database.withTransaction {
                pendingWrites.forEach { (profile, runEntity, tradeEntities) ->
                    backtestDao.deleteTradesForTickerAndStrategy(ticker, profile.name)
                    backtestDao.deleteRunsForTickerAndStrategy(ticker, profile.name)
                    backtestDao.insertRun(runEntity)
                    if (tradeEntities.isNotEmpty()) {
                        backtestDao.insertTrades(tradeEntities)
                    }
                }
            }
            Result.success(pendingWrites.map { it.second })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(
                IllegalStateException(e.message ?: "Gagal menjalankan perbandingan 3 profil untuk $ticker.", e)
            )
        }
    }

    suspend fun deleteBacktestRun(runId: String) {
        database.withTransaction {
            backtestDao.deleteTradesByRunId(runId)
            backtestDao.deleteRunById(runId)
        }
    }

    suspend fun clearStrategyBacktests(profile: TradingProfile) {
        database.withTransaction {
            backtestDao.clearTradesForStrategy(profile.name)
            backtestDao.clearRunsForStrategy(profile.name)
        }
    }

    // --- Local Price Alerts (Room + Live Yahoo Finance Evaluation + Notifications) ---

    suspend fun createPriceAlert(
        rawTicker: String,
        stockName: String,
        condition: String,
        targetPrice: Double,
        notes: String = ""
    ): Long {
        val cleanTicker = rawTicker.uppercase().trim().removeSuffix(".JK")
        val normalizedCond = if (condition.equals("BELOW", ignoreCase = true)) "BELOW" else "ABOVE"
        val entity = PriceAlertEntity(
            ticker = cleanTicker,
            stockName = stockName.ifBlank { cleanTicker },
            condition = normalizedCond,
            targetPrice = targetPrice,
            isActive = true,
            notes = notes.trim()
        )
        return priceAlertDao.insert(entity)
    }

    suspend fun togglePriceAlert(id: Long, active: Boolean) {
        if (active) {
            priceAlertDao.reactivate(id)
        } else {
            priceAlertDao.setActive(id, false)
        }
    }

    suspend fun deletePriceAlert(id: Long) {
        priceAlertDao.deleteById(id)
    }

    suspend fun evaluatePriceAlertsWithSnapshots(priceMap: Map<String, Double>): List<PriceAlertEntity> {
        if (priceMap.isEmpty()) return emptyList()
        val activeAlerts = priceAlertDao.getActiveAlerts()
        if (activeAlerts.isEmpty()) return emptyList()

        val now = System.currentTimeMillis()
        val triggered = mutableListOf<PriceAlertEntity>()

        activeAlerts.forEach { alert ->
            val currentPrice = priceMap[alert.ticker.uppercase().trim()] ?: return@forEach
            if (!currentPrice.isFinite() || currentPrice <= 0.0) return@forEach

            val isHit = when (alert.condition.uppercase(Locale.US)) {
                "BELOW" -> currentPrice <= alert.targetPrice
                else -> currentPrice >= alert.targetPrice
            }
            if (isHit) {
                priceAlertDao.markTriggered(
                    id = alert.id,
                    triggeredAt = now,
                    triggeredPrice = currentPrice
                )
                val updated = alert.copy(
                    isActive = false,
                    triggeredAt = now,
                    triggeredPrice = currentPrice
                )
                triggered.add(updated)
                PriceAlertNotifier.notifyAlertTriggered(
                    context = context,
                    alert = updated,
                    currentPrice = currentPrice
                )
            }
        }

        if (triggered.isNotEmpty()) {
            _triggeredAlertsEvents.tryEmit(triggered)
        }
        return triggered
    }

    suspend fun checkAllActivePriceAlertsNow(): Result<PriceAlertCheckSummary> = withContext(Dispatchers.IO) {
        val activeAlerts = priceAlertDao.getActiveAlerts()
        val matchedPositions = runCatching {
            portfolioDao.getAllOnce().filter { it.status.equals("MATCHED", ignoreCase = true) }
        }.getOrDefault(emptyList())
        if (activeAlerts.isEmpty() && matchedPositions.isEmpty()) {
            return@withContext Result.success(
                PriceAlertCheckSummary(
                    checkedTickers = 0,
                    triggeredAlerts = emptyList()
                )
            )
        }
        if (!isNetworkAvailable()) {
            return@withContext Result.failure(
                IllegalStateException("Perangkat offline — tidak dapat memeriksa harga alert secara live.")
            )
        }

        val distinctTickers = (activeAlerts.map { it.ticker.uppercase().trim() } +
            matchedPositions.map { it.ticker.uppercase().trim() }).distinct()
        try {
            val priceMap = mutableMapOf<String, Double>()
            // Fast batch spark quote call first, then fallback to per-ticker real-time quote for any missing ticker
            val sparkQuotes = runCatching {
                YahooFinanceClient.fetchBatchSparkQuotes(distinctTickers)
            }.getOrDefault(emptyMap())
            sparkQuotes.forEach { (ticker, quote) ->
                if (quote.lastPrice.isFinite() && quote.lastPrice > 0.0) {
                    priceMap[ticker] = quote.lastPrice
                    portfolioDao.updateTickerPrice(ticker, quote.lastPrice)
                    watchlistDao.updateLastPrice(ticker, quote.lastPrice, quote.changePercent)
                }
            }

            val missingTickers = distinctTickers.filter { !priceMap.containsKey(it) }
            if (missingTickers.isNotEmpty()) {
                val semaphore = Semaphore(4)
                coroutineScope {
                    missingTickers.map { ticker ->
                        async(Dispatchers.IO) {
                            semaphore.withPermit {
                                val symbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
                                val quote = runCatching { YahooFinanceClient.fetchRealTimeTicker(symbol) }.getOrNull()
                                val price = quote?.lastPrice
                                if (price != null && price.isFinite() && price > 0.0) {
                                    Triple(ticker, price, quote.changePercent)
                                } else {
                                    null
                                }
                            }
                        }
                    }.awaitAll().filterNotNull().forEach { (ticker, price, changePct) ->
                        priceMap[ticker] = price
                        portfolioDao.updateTickerPrice(ticker, price)
                        watchlistDao.updateLastPrice(ticker, price, changePct)
                    }
                }
            }
            if (distinctTickers.isNotEmpty() && priceMap.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Gagal mengambil seluruh harga live dari Yahoo Finance untuk ${distinctTickers.size} emiten.")
                )
            }
            if (priceMap.isNotEmpty()) {
                SahamBotWidgetProvider.requestUpdate(context)
            }
            val triggered = evaluatePriceAlertsWithSnapshots(priceMap)
            runCatching { evaluatePortfolioExitBindingAlerts(matchedPositions, priceMap) }
            Result.success(
                PriceAlertCheckSummary(
                    checkedTickers = priceMap.size,
                    triggeredAlerts = triggered
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(
                IllegalStateException(e.message ?: "Gagal memeriksa alert harga dari Yahoo Finance.", e)
            )
        }
    }

    private fun evaluatePortfolioExitBindingAlerts(
        matchedPositions: List<PortfolioPositionEntity>,
        priceMap: Map<String, Double>
    ) {
        val activePositions = matchedPositions.filter { it.lots > 0 }
        if (activePositions.isEmpty()) return
        val prefs = context.applicationContext.getSharedPreferences(
            "sahambot_exit_binding_dedup",
            Context.MODE_PRIVATE
        )

        activePositions.forEach { pos ->
            val ticker = pos.ticker.uppercase().trim()
            val livePrice = priceMap[ticker] ?: pos.lastPrice ?: return@forEach
            if (!livePrice.isFinite() || livePrice <= 0.0 || pos.entryPrice <= 0.0) return@forEach

            // Trigger 1: Exit Parsial 50% (exit_partial: min(TP1, entry * 1.04), fallback entry * 1.04 when TP1 <= 0)
            val rawPartialTarget = if (pos.takeProfit1 > 0.0) {
                minOf(pos.takeProfit1, pos.entryPrice * 1.04)
            } else {
                pos.entryPrice * 1.04
            }
            val partialTarget = BeiPricing.roundToBeiFraction(rawPartialTarget)
            if (partialTarget > 0.0 && livePrice >= partialTarget) {
                val key = "partial_${pos.id}"
                if (!prefs.getBoolean(key, false)) {
                    PriceAlertNotifier.notifyStatusChangeAlert(
                        context = context,
                        notificationId = 71000 + (pos.id % 1000).toInt(),
                        title = "Exit Parsial 50% — $ticker",
                        body = "Harga ${BeiPricing.formatPriceIdr(livePrice)} menyentuh target Segmen 1 (${BeiPricing.formatPriceIdr(partialTarget)}). Realisasikan 50%, sisanya trail Chandelier.",
                        ticker = ticker
                    )
                    prefs.edit().putBoolean(key, true).apply()
                }
            }

            // Trigger 2: Evaluasi Hari ke-5 (signal decay checkpoint, BEI Mon-Fri weekdays from orderDateWib)
            val heldTradingDays = countBeiWeekdaysSince(pos.orderDateWib, pos.createdAt)
            if (heldTradingDays >= 5L) {
                val key = "day5_${pos.id}"
                if (!prefs.getBoolean(key, false)) {
                    PriceAlertNotifier.notifyStatusChangeAlert(
                        context = context,
                        notificationId = 72000 + (pos.id % 1000).toInt(),
                        title = "Evaluasi Hari ke-$heldTradingDays — $ticker",
                        body = "Sinyal swing mulai meluruh setelah hari bursa ke-5. Cek trailing stop Chandelier atau kunci profit di Portofolio.",
                        ticker = ticker
                    )
                    prefs.edit().putBoolean(key, true).apply()
                }
            }
        }
    }

    private fun countBeiWeekdaysSince(orderDateWib: String, fallbackCreatedAtMs: Long): Long {
        val wibTz = TimeZone.getTimeZone("Asia/Jakarta")
        val startCal = Calendar.getInstance(wibTz)
        val parsedStart = runCatching {
            val clean = orderDateWib.trim().take(10)
            if (clean.length == 10) {
                SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                    timeZone = wibTz
                    isLenient = false
                }.parse(clean)
            } else {
                null
            }
        }.getOrNull()
        startCal.timeInMillis = parsedStart?.time ?: fallbackCreatedAtMs
        startCal.set(Calendar.HOUR_OF_DAY, 0)
        startCal.set(Calendar.MINUTE, 0)
        startCal.set(Calendar.SECOND, 0)
        startCal.set(Calendar.MILLISECOND, 0)

        val endCal = Calendar.getInstance(wibTz).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (!startCal.before(endCal)) return 0L

        var weekdays = 0L
        var guard = 0
        while (startCal.before(endCal) && guard < 3650) {
            startCal.add(Calendar.DAY_OF_MONTH, 1)
            val dow = startCal.get(Calendar.DAY_OF_WEEK)
            if (dow in Calendar.MONDAY..Calendar.FRIDAY) {
                weekdays++
            }
            guard++
        }
        return weekdays
    }
}
