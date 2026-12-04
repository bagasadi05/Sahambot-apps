package com.example.data.remote

import com.example.security.ProductionDiagnostics
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

typealias YahooFinanceApi = YahooFinanceService

internal class InMemoryYahooCookieJar : CookieJar {
    private val cookies = CopyOnWriteArrayList<Cookie>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty()) return
        val incomingNames = cookies.map { it.name to it.domain }.toSet()
        this.cookies.removeAll { existing -> (existing.name to existing.domain) in incomingNames }
        this.cookies.addAll(cookies)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val now = System.currentTimeMillis()
        cookies.removeAll { it.expiresAt < now }
        return cookies.filter { it.matches(url) }
    }

    fun clear() {
        cookies.clear()
    }
}

object YahooFinanceClient {
    const val PRIMARY_HOST = "https://query1.finance.yahoo.com/"
    const val FALLBACK_HOST = "https://query2.finance.yahoo.com/"
    private const val COOKIE_SEED_URL = "https://fc.yahoo.com/"
    private const val COOKIE_BACKUP_URL = "https://finance.yahoo.com/"
    private const val CRUMB_URL_PRIMARY = "https://query2.finance.yahoo.com/v1/test/getcrumb"
    private const val CRUMB_URL_FALLBACK = "https://query1.finance.yahoo.com/v1/test/getcrumb"

    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

    private val cookieJar = InMemoryYahooCookieJar()
    private val crumbMutex = Mutex()
    @Volatile
    private var cachedCrumb: String? = null

    // Production resilience: bounded LRU TTL caches + stale-if-error fallback + rate-limit circuit breaker
    private val chartCache = TtlStaleCache<String, YahooChartResult>(
        maxEntries = 340,
        freshTtlMs = 90_000L,
        staleTtlMs = 12 * 60 * 60_000L
    )
    private val sparkCache = TtlStaleCache<String, Map<String, RealTimeTickerQuote>>(
        maxEntries = 48,
        freshTtlMs = 45_000L,
        staleTtlMs = 6 * 60 * 60_000L
    )
    private val fundamentalCache = TtlStaleCache<String, FundamentalDto>(
        maxEntries = 90,
        freshTtlMs = 30 * 60_000L,
        staleTtlMs = 24 * 60 * 60_000L
    )
    private val corporateActionsCache = TtlStaleCache<String, List<CorporateActionItem>>(
        maxEntries = 90,
        freshTtlMs = 6 * 60 * 60_000L,
        staleTtlMs = 7 * 24 * 60 * 60_000L
    )
    private val newsCache = TtlStaleCache<String, List<StockNewsArticle>>(
        maxEntries = 90,
        freshTtlMs = 15 * 60_000L,
        staleTtlMs = 12 * 60 * 60_000L
    )

    private val circuitBreaker = RateLimitCircuitBreaker(
        failureThreshold = 3,
        baseCooldownMs = 25_000L,
        maxCooldownMs = 120_000L
    )
    private val cacheHits = AtomicInteger(0)
    private val cacheMisses = AtomicInteger(0)
    private val staleFallbacks = AtomicInteger(0)
    private val networkErrors = AtomicInteger(0)
    private val lastSuccessAtMs = AtomicLong(0L)
    @Volatile
    private var lastErrorSummary: String? = null

    fun diagnosticsSnapshot(): MarketDataHealthSnapshot = MarketDataHealthSnapshot(
        cacheHits = cacheHits.get(),
        cacheMisses = cacheMisses.get(),
        staleFallbacks = staleFallbacks.get(),
        networkErrors = networkErrors.get(),
        circuitState = circuitBreaker.state(),
        cooldownRemainingSec = circuitBreaker.cooldownRemainingSec(),
        lastSuccessAtMillis = lastSuccessAtMs.get().takeIf { it > 0L },
        lastErrorSummary = lastErrorSummary
    )

    fun clearRuntimeCaches() {
        chartCache.clear()
        sparkCache.clear()
        fundamentalCache.clear()
        corporateActionsCache.clear()
        newsCache.clear()
        circuitBreaker.reset()
    }

    private suspend fun <K, V> withTtlCache(
        cache: TtlStaleCache<K, V>,
        key: K,
        fetcher: suspend () -> V
    ): V {
        cache.getFresh(key)?.let {
            cacheHits.incrementAndGet()
            return it
        }
        cacheMisses.incrementAndGet()
        return try {
            val fresh = fetcher()
            cache.put(key, fresh)
            fresh
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val stale = cache.getStaleIfAvailable(key)
            if (stale != null) {
                staleFallbacks.incrementAndGet()
                return stale
            }
            throw e
        }
    }

    private val okHttp: OkHttpClient by lazy {
        val headerInterceptor = Interceptor { chain ->
            val req = chain.request().newBuilder()
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "application/json,text/plain,*/*")
                .header("Accept-Language", "en-US,en;q=0.9,id;q=0.8")
                .build()
            chain.proceed(req)
        }
        OkHttpClient.Builder()
            .cookieJar(cookieJar)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(headerInterceptor)
            .build()
    }

    fun createService(
        baseUrl: String = PRIMARY_HOST,
        client: OkHttpClient = okHttp
    ): YahooFinanceService {
        return Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(DynamicServerClient.moshi))
            .build()
            .create(YahooFinanceService::class.java)
    }

    private val primaryService: YahooFinanceService by lazy { createService(PRIMARY_HOST) }
    private val fallbackService: YahooFinanceService by lazy { createService(FALLBACK_HOST) }

    fun toYahooIdxSymbol(rawTicker: String): String {
        val clean = rawTicker.uppercase().trim()
        return when {
            clean.startsWith("^") -> clean
            clean.endsWith(".JK") -> clean
            else -> "$clean.JK"
        }
    }

    private suspend fun getOrRefreshCrumb(forceRefresh: Boolean = false): String {
        if (!forceRefresh) {
            cachedCrumb?.let { return it }
        }
        return crumbMutex.withLock {
            if (!forceRefresh) {
                cachedCrumb?.let { return@withLock it }
            } else {
                cachedCrumb = null
                cookieJar.clear()
            }

            withContext(Dispatchers.IO) {
                // Step 1: Seed Yahoo session cookies via fc.yahoo.com (note: 404 still delivers Set-Cookie A3)
                listOf(COOKIE_SEED_URL, COOKIE_BACKUP_URL).forEach { seedUrl ->
                    runCatching {
                        okHttp.newCall(Request.Builder().url(seedUrl).get().build()).execute().close()
                    }
                }

                // Step 2: Fetch active crumb tied to session cookie
                var fetchedCrumb: String? = null
                for (crumbUrl in listOf(CRUMB_URL_PRIMARY, CRUMB_URL_FALLBACK)) {
                    val candidate = runCatching {
                        okHttp.newCall(Request.Builder().url(crumbUrl).get().build()).execute().use { resp ->
                            if (resp.isSuccessful) {
                                val text = resp.body?.string()?.trim().orEmpty()
                                if (text.isNotEmpty() && !text.contains("<html", ignoreCase = true) && !text.contains("Too Many Requests", ignoreCase = true)) {
                                    text
                                } else null
                            } else null
                        }
                    }.getOrNull()
                    if (candidate != null) {
                        fetchedCrumb = candidate
                        break
                    }
                }

                val resolved = fetchedCrumb
                    ?: throw ApiDiagnosticException("Sesi Crumb Yahoo Finance tidak dapat dibuat saat ini.")
                cachedCrumb = resolved
                resolved
            }
        }
    }

    private suspend fun invalidateCrumb() {
        crumbMutex.withLock {
            cachedCrumb = null
            cookieJar.clear()
        }
    }

    private suspend fun <T> executeWithFailover(
        symbolLabel: String,
        call: suspend (YahooFinanceService) -> T
    ): T {
        if (!circuitBreaker.allowRequest()) {
            val waitSec = circuitBreaker.cooldownRemainingSec().coerceAtLeast(1L)
            throw ApiDiagnosticException(
                "Yahoo Finance sedang membatasi permintaan (HTTP 429). Menunggu pemulihan otomatis ${waitSec} dtk."
            )
        }

        val services = listOf(primaryService, fallbackService)
        var lastError: Throwable? = null

        for ((attempt, service) in services.withIndex()) {
            if (attempt > 0 && !circuitBreaker.allowRequest()) {
                val waitSec = circuitBreaker.cooldownRemainingSec().coerceAtLeast(1L)
                throw ApiDiagnosticException(
                    "Yahoo Finance sedang membatasi permintaan (HTTP 429). Menunggu pemulihan otomatis ${waitSec} dtk."
                )
            }
            try {
                val response = call(service)
                circuitBreaker.recordSuccess()
                lastSuccessAtMs.set(System.currentTimeMillis())
                lastErrorSummary = null
                return response
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                lastError = e
                val code = e.code()
                if (code == 404) {
                    throw ApiDiagnosticException("Simbol $symbolLabel tidak ditemukan di Bursa Efek Indonesia.", 404, e)
                }
                if (code == 429 || code in 500..599) {
                    val retryAfterSec = e.response()?.headers()?.get("Retry-After")?.trim()?.toLongOrNull()
                    circuitBreaker.recordRateLimitOrServerFailure(retryAfterSec)
                    if (!circuitBreaker.allowRequest()) {
                        val waitSec = circuitBreaker.cooldownRemainingSec().coerceAtLeast(1L)
                        throw ApiDiagnosticException(
                            "Yahoo Finance sedang membatasi permintaan (HTTP $code). Menunggu pemulihan otomatis ${waitSec} dtk.",
                            code,
                            e
                        )
                    }
                    val backoffMs = ((retryAfterSec?.coerceIn(1L, 4L)?.times(1000L))
                        ?: if (attempt == 0) 650L else 1400L) + (attempt * 150L)
                    delay(backoffMs)
                } else {
                    networkErrors.incrementAndGet()
                    lastErrorSummary = "HTTP $code ($symbolLabel)"
                    throw ApiDiagnosticException("Yahoo Finance HTTP $code untuk $symbolLabel.", code, e)
                }
            } catch (e: ApiDiagnosticException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                if (attempt == 0) delay(350L)
            }
        }

        networkErrors.incrementAndGet()
        val diag = DynamicServerClient.toDiagnosticMessage(
            lastError ?: IllegalStateException("Gagal memuat data pasar $symbolLabel.")
        )
        lastErrorSummary = diag.message
        ProductionDiagnostics.recordNonFatal("YahooFinance", "Failover gagal ($symbolLabel): ${diag.message}", lastError)
        throw diag
    }

    private fun unwrapChartResult(symbol: String, resp: YahooChartResponse): YahooChartResult {
        val chartError = resp.chart?.error
        if (chartError != null) {
            throw ApiDiagnosticException(
                chartError.description ?: "Simbol $symbol tidak ditemukan di Yahoo Finance."
            )
        }
        return resp.chart?.result?.firstOrNull()
            ?: throw ApiDiagnosticException("Data pasar kosong untuk $symbol.")
    }

    /**
     * Fetches real-time ticker quote snapshot with automatic query1 -> query2 failover.
     */
    suspend fun fetchRealTimeTicker(
        symbol: String,
        interval: String = "1m"
    ): RealTimeTickerQuote {
        val result = executeWithFailover(symbol) { service ->
            val resp = service.getRealTimeTicker(symbol = symbol, range = "1d", interval = interval)
            unwrapChartResult(symbol, resp)
        }
        return YahooFinanceMapper.toRealTimeQuote(result, fallbackSymbol = symbol)
    }

    /**
     * Fetches batch closing/latest quotes for multiple IDX tickers via Yahoo v8 spark endpoint
     * with automatic chunking (max 20 symbols/call) and query1 -> query2 failover.
     */
    suspend fun fetchBatchSparkQuotes(
        rawTickers: List<String>,
        range: String = "5d",
        interval: String = "1d"
    ): Map<String, RealTimeTickerQuote> {
        val symbols = rawTickers
            .map { toYahooIdxSymbol(it) }
            .filter { it.isNotBlank() }
            .distinct()
        if (symbols.isEmpty()) return emptyMap()

        val merged = LinkedHashMap<String, RealTimeTickerQuote>()
        symbols.chunked(20).forEach { batch ->
            val joined = batch.joinToString(",")
            val batchKey = "spark|$joined|$range|$interval"
            val quotes = try {
                withTtlCache(sparkCache, batchKey) {
                    val map = executeWithFailover(joined) { service ->
                        service.getSparkQuotes(symbols = joined, range = range, interval = interval)
                    }
                    YahooFinanceMapper.toSparkQuotes(map)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyMap()
            }
            merged.putAll(quotes)
        }
        return merged
    }

    /**
     * Fetches historical OHLCV candles plus live quote metadata by relative range & interval.
     */
    private fun chartCacheKey(symbol: String, range: String, interval: String): String =
        "chart|$symbol|$range|$interval"

    suspend fun fetchHistoricalOhlcv(
        symbol: String,
        range: String = "1y",
        interval: String = "1d"
    ): YahooTickerChartPayload {
        val isIntraday = interval.endsWith("m") || interval.endsWith("h")
        val cacheKey = chartCacheKey(symbol, range, interval)
        val result = withTtlCache(chartCache, cacheKey) {
            executeWithFailover(symbol) { service ->
                val resp = service.getHistoricalOhlcv(symbol = symbol, range = range, interval = interval)
                unwrapChartResult(symbol, resp)
            }
        }
        return YahooFinanceMapper.toPayload(
            result = result,
            fallbackSymbol = symbol,
            includeTimeInTimestamp = isIntraday
        )
    }

    /**
     * Fetches historical OHLCV candles between explicit Unix epoch timestamps (seconds).
     */
    suspend fun fetchHistoricalOhlcvByPeriod(
        symbol: String,
        period1Sec: Long,
        period2Sec: Long,
        interval: String = "1d"
    ): YahooTickerChartPayload {
        val isIntraday = interval.endsWith("m") || interval.endsWith("h")
        val result = executeWithFailover(symbol) { service ->
            val resp = service.getHistoricalOhlcvByPeriod(
                symbol = symbol,
                period1 = period1Sec,
                period2 = period2Sec,
                interval = interval
            )
            unwrapChartResult(symbol, resp)
        }
        return YahooFinanceMapper.toPayload(
            result = result,
            fallbackSymbol = symbol,
            includeTimeInTimestamp = isIntraday
        )
    }

    /**
     * Fetches Yahoo v8 chart data with automatic query1 -> query2 failover and 429 exponential backoff.
     */
    suspend fun fetchChartWithFailover(
        symbol: String,
        range: String = "1y",
        interval: String = "1d"
    ): YahooChartResult {
        val cacheKey = chartCacheKey(symbol, range, interval)
        return withTtlCache(chartCache, cacheKey) {
            executeWithFailover(symbol) { service ->
                val resp = service.getChart(symbol = symbol, range = range, interval = interval)
                unwrapChartResult(symbol, resp)
            }
        }
    }

    /**
     * Searches tickers on Yahoo Finance with failover support.
     */
    suspend fun searchTickers(
        query: String,
        quotesCount: Int = 10
    ): List<YahooSearchQuote> {
        return executeWithFailover(query) { service ->
            service.searchTickers(query = query, quotesCount = quotesCount).quotes
        }
    }

    /**
     * Fetches latest ticker news from Yahoo Finance v1 search endpoint with failover.
     */
    suspend fun fetchTickerNews(
        rawTicker: String,
        newsCount: Int = 8
    ): List<StockNewsArticle> {
        val clean = rawTicker.uppercase().trim().removeSuffix(".JK")
        if (clean.isBlank()) return emptyList()
        return withTtlCache(newsCache, "news|$clean|$newsCount") {
            val symbolQuery = "$clean.JK"
            val primaryNews = try {
                executeWithFailover(symbolQuery) { service ->
                    service.searchTickers(query = symbolQuery, quotesCount = 1, newsCount = newsCount).news
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
            val items = if (primaryNews.isNotEmpty()) {
                primaryNews
            } else {
                try {
                    executeWithFailover(clean) { service ->
                        service.searchTickers(query = clean, quotesCount = 1, newsCount = newsCount).news
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    emptyList()
                }
            }
            YahooFinanceMapper.toNewsArticles(items)
        }
    }

    /**
     * Fetches historical dividend & stock split events (5-year window) via Yahoo Finance v8 chart events.
     */
    suspend fun fetchCorporateActions(rawTicker: String): List<CorporateActionItem> {
        val symbol = toYahooIdxSymbol(rawTicker)
        return withTtlCache(corporateActionsCache, "corp|$symbol") {
            val result = executeWithFailover(symbol) { service ->
                val resp = service.getChart(
                    symbol = symbol,
                    range = "5y",
                    interval = "1mo",
                    events = "div,splits"
                )
                unwrapChartResult(symbol, resp)
            }
            YahooFinanceMapper.toCorporateActions(result)
        }
    }

    /**
     * Fetches fundamental data from Yahoo v10 quoteSummary with managed session Cookie + Crumb
     * and automatic 401/403 crumb invalidation & retry.
     */
    suspend fun fetchFundamentalSummary(
        symbol: String,
        fallbackCurrency: String = "IDR"
    ): FundamentalDto = withTtlCache(fundamentalCache, "fund|$symbol|$fallbackCurrency") {
        fetchFundamentalSummaryNetwork(symbol, fallbackCurrency)
    }

    private suspend fun fetchFundamentalSummaryNetwork(
        symbol: String,
        fallbackCurrency: String
    ): FundamentalDto {
        if (!circuitBreaker.allowRequest()) {
            val waitSec = circuitBreaker.cooldownRemainingSec().coerceAtLeast(1L)
            throw ApiDiagnosticException(
                "Yahoo Finance sedang membatasi permintaan (HTTP 429). Menunggu pemulihan otomatis ${waitSec} dtk."
            )
        }

        val services = listOf(fallbackService, primaryService)
        var lastError: Throwable? = null

        for (round in 0..1) {
            if (!circuitBreaker.allowRequest()) {
                val waitSec = circuitBreaker.cooldownRemainingSec().coerceAtLeast(1L)
                throw ApiDiagnosticException(
                    "Yahoo Finance sedang membatasi permintaan (HTTP 429). Menunggu pemulihan otomatis ${waitSec} dtk."
                )
            }
            val forceRefresh = round > 0
            val crumb = getOrRefreshCrumb(forceRefresh = forceRefresh)
            for (service in services) {
                if (!circuitBreaker.allowRequest()) {
                    val waitSec = circuitBreaker.cooldownRemainingSec().coerceAtLeast(1L)
                    throw ApiDiagnosticException(
                        "Yahoo Finance sedang membatasi permintaan (HTTP 429). Menunggu pemulihan otomatis ${waitSec} dtk."
                    )
                }
                try {
                    val resp = service.getQuoteSummary(symbol = symbol, crumb = crumb)
                    val summaryError = resp.quoteSummary?.error
                    if (summaryError != null) {
                        throw ApiDiagnosticException(summaryError.description ?: "Gagal memuat fundamental $symbol")
                    }
                    val result = resp.quoteSummary?.result?.firstOrNull()
                        ?: throw ApiDiagnosticException("Data fundamental kosong untuk $symbol")
                    circuitBreaker.recordSuccess()
                    lastSuccessAtMs.set(System.currentTimeMillis())
                    lastErrorSummary = null
                    return YahooFinanceMapper.toFundamentalDto(result, fallbackCurrency = fallbackCurrency)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: HttpException) {
                    lastError = e
                    val code = e.code()
                    if (code == 401 || code == 403) {
                        invalidateCrumb()
                        break // retry outer loop with freshly seeded cookie + crumb
                    }
                    if (code == 429 || code in 500..599) {
                        val retryAfterSec = e.response()?.headers()?.get("Retry-After")?.trim()?.toLongOrNull()
                        circuitBreaker.recordRateLimitOrServerFailure(retryAfterSec)
                        if (!circuitBreaker.allowRequest()) {
                            val waitSec = circuitBreaker.cooldownRemainingSec().coerceAtLeast(1L)
                            throw ApiDiagnosticException(
                                "Yahoo Finance sedang membatasi permintaan (HTTP $code). Menunggu pemulihan otomatis ${waitSec} dtk.",
                                code,
                                e
                            )
                        }
                        delay(500L)
                    } else {
                        throw ApiDiagnosticException("Yahoo quoteSummary HTTP $code untuk $symbol.", code, e)
                    }
                } catch (e: ApiDiagnosticException) {
                    throw e
                } catch (e: Throwable) {
                    lastError = e
                }
            }
        }

        throw DynamicServerClient.toDiagnosticMessage(
            lastError ?: IllegalStateException("Gagal memuat data fundamental $symbol dari Yahoo Finance.")
        )
    }
}
