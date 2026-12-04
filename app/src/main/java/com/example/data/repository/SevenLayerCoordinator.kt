package com.example.data.repository

import com.example.data.local.AlertStatusLogDao
import com.example.data.local.AlertStatusLogEntity
import com.example.data.local.DividendDao
import com.example.data.local.DividendEntity
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.SignalHistoryDao
import com.example.data.local.SignalHistoryEntity
import com.example.data.remote.GoogleNewsRssClient
import com.example.data.remote.IntermarketMacroClient
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.YahooFinanceClient
import com.example.data.remote.YahooFinanceMapper
import com.example.domain.IdxIcSector
import com.example.domain.IdxMarketHours
import com.example.domain.IdxSyariahUniverse
import com.example.domain.IndonesianNewsNlpEngine
import com.example.domain.IntermarketMacroSummary
import com.example.domain.WalkForwardBacktestResult
import com.example.domain.WalkForwardPortfolioBacktestEngine
import com.example.domain.LiveScorecardSummary
import com.example.domain.RawBar
import com.example.domain.NewsSentimentSummary
import com.example.domain.PortfolioRiskAnalytics
import com.example.domain.RawTwelveFactors
import com.example.domain.RelativeTwelveFactorRank
import com.example.domain.SevenLayerProEngine
import com.example.domain.SevenLayerStockReport
import com.example.domain.SignalEvaluationPoint
import com.example.domain.TwelveFactorCrossSectionalEngine
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Koordinator 7 Lapisan Analisis Standalone:
 * - Menghubungkan Google News RSS + NLP Lexicon Bahasa Indonesia (L4)
 * - Menjalankan Peringkat Relatif 12 Faktor Cross-Sectional & Intra-Sektor (L2)
 * - Menyusun Laporan 7 Lapisan Lengkap per Emiten (L1, L3, L5)
 * - Menghitung Risiko Portofolio VaR95/ES95/Beta/Korelasi/Inv-Vol (L7)
 * - Mencatat & mengevaluasi Scorecard Sinyal Live 20 hari bursa XIDX (/jejak)
 */
class SevenLayerCoordinator(
    private val newsRssClient: GoogleNewsRssClient = GoogleNewsRssClient(),
    private val signalHistoryDao: SignalHistoryDao,
    private val alertStatusLogDao: AlertStatusLogDao,
    private val dividendDao: DividendDao? = null
) {
    private val newsCache = ConcurrentHashMap<String, Pair<Long, NewsSentimentSummary>>()
    private val rankCache = ConcurrentHashMap<String, RelativeTwelveFactorRank>()

    fun observeSignalHistory(): Flow<List<SignalHistoryEntity>> = signalHistoryDao.observeAll()
    fun observeAlertStatusLogs(): Flow<List<AlertStatusLogEntity>> = alertStatusLogDao.observeAll()
    fun observeDividends(): Flow<List<DividendEntity>> = dividendDao?.observeAll() ?: flowOf(emptyList())

    suspend fun fetchMacroNewsSummary(forceRefresh: Boolean = false): NewsSentimentSummary = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            newsCache["__MACRO__"]?.let { (ts, cached) ->
                if (now - ts < 15 * 60 * 1000L) return@withContext cached
            }
        }
        val raw = newsRssClient.fetchMacroMarketNews(maxItems = 12)
        val analyzed = IndonesianNewsNlpEngine.analyzeBatch(raw, now)
        newsCache["__MACRO__"] = now to analyzed
        analyzed
    }

    suspend fun fetchTickerNewsSummary(
        ticker: String,
        companyName: String? = null,
        forceRefresh: Boolean = false
    ): NewsSentimentSummary = withContext(Dispatchers.IO) {
        val clean = ticker.trim().uppercase().removeSuffix(".JK")
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            newsCache[clean]?.let { (ts, cached) ->
                if (now - ts < 15 * 60 * 1000L) return@withContext cached
            }
        }
        val raw = newsRssClient.fetchTickerNews(clean, companyName, maxItems = 12)
        val analyzed = IndonesianNewsNlpEngine.analyzeBatch(raw, now)
        newsCache[clean] = now to analyzed
        analyzed
    }

    fun computeFastCrossSectionalRanks(items: List<ScreenerItemDto>): Map<String, RelativeTwelveFactorRank> {
        if (items.isEmpty()) return emptyMap()
        val rawList = items.map { item ->
            val p = (item.price ?: 100.0).coerceAtLeast(1.0)
            val sl = item.stopLoss ?: (p * 0.94)
            val tp = item.takeProfit1 ?: (p * 1.09)
            val ps = (item.powerScore ?: 0) / 100.0
            val rs = (item.rsIhsg20d ?: 0.0) / 100.0
            val chg = (item.changePercent ?: 0.0) / 100.0
            val rr = (item.netRiskReward ?: 1.0).coerceIn(0.0, 5.0) / 5.0
            val stopDist = kotlin.math.abs(p - sl) / p
            val tpDist = kotlin.math.abs(tp - p) / p

            RawTwelveFactors(
                ticker = item.ticker.uppercase(),
                sector = IdxIcSector.fromRawSector(item.sector),
                closeSma50 = ps * 0.6 + rs * 0.4,
                closeSma200 = ps * 0.5 + rs * 0.5,
                sma20Sma50 = ps * 0.7,
                sma50Sma200 = rs * 0.8,
                macd = ps * 0.5 + chg * 0.5,
                rsi = (ps + 0.2).coerceIn(-1.0, 1.0),
                breakout = tpDist * -0.5 + ps * 0.5,
                volume = if (item.vetoCapped) -0.5 else ps * 0.4 + chg * 0.6,
                mom20 = rs,
                mom1 = chg,
                volat = -stopDist,
                atr = -stopDist + rr * 0.2
            )
        }
        val ranked = TwelveFactorCrossSectionalEngine.rankUniverse(rawList)
        rankCache.clear()
        rankCache.putAll(ranked)
        return ranked
    }

    suspend fun computeFullOhlcvCrossSectionalRanks(
        tickers: List<String>,
        sectorByTicker: Map<String, String?> = emptyMap()
    ): Map<String, RelativeTwelveFactorRank> = withContext(Dispatchers.IO) {
        val cleanTickers = tickers
            .map { it.trim().uppercase().removeSuffix(".JK") }
            .filter { it.isNotBlank() }
            .distinct()
        if (cleanTickers.isEmpty()) return@withContext emptyMap()

        val normalizedSectors = sectorByTicker.entries.associate { (k, v) ->
            k.trim().uppercase().removeSuffix(".JK") to v
        }

        val sem = Semaphore(4)
        val rawList = coroutineScope {
            cleanTickers.map { ticker ->
                async {
                    sem.withPermit {
                        val bars = fetchDailyBarsSafe(
                            symbol = YahooFinanceClient.toYahooIdxSymbol(ticker),
                            range = "1y"
                        )
                        TwelveFactorCrossSectionalEngine.extractRawFactors(
                            ticker = ticker,
                            rawSector = normalizedSectors[ticker],
                            bars = bars
                        )
                    }
                }
            }.awaitAll().filterNotNull()
        }

        if (rawList.isEmpty()) return@withContext emptyMap()

        val ranked = TwelveFactorCrossSectionalEngine.rankUniverse(rawList)
        if (ranked.isNotEmpty()) {
            rankCache.clear()
            rankCache.putAll(ranked)
        }
        ranked
    }

    fun getCachedRank(ticker: String): RelativeTwelveFactorRank? =
        rankCache[ticker.trim().uppercase().removeSuffix(".JK")]

    suspend fun buildSevenLayerReport(
        detail: StockDetailResponse,
        regime: RegimeResponse?,
        forceRefreshNews: Boolean = false
    ): SevenLayerStockReport = withContext(Dispatchers.IO) {
        val news = fetchTickerNewsSummary(detail.ticker, detail.name, forceRefreshNews)
        val bars = detail.candles.mapNotNull { c ->
            val o = c.open ?: c.close ?: return@mapNotNull null
            val h = c.high ?: c.close ?: return@mapNotNull null
            val l = c.low ?: c.close ?: return@mapNotNull null
            val cl = c.close ?: return@mapNotNull null
            RawBar(
                timestamp = c.timestamp.take(10),
                open = o,
                high = h,
                low = l,
                close = cl,
                volume = c.volume ?: 0L
            )
        }
        val rank = getCachedRank(detail.ticker)
        SevenLayerProEngine.buildSevenLayerReport(
            detail = detail,
            bars = bars,
            regime = regime,
            newsSummary = news,
            relativeRank = rank
        )
    }

    suspend fun logQualifiedSignals(
        items: List<ScreenerItemDto>,
        ranks: Map<String, RelativeTwelveFactorRank>
    ) = withContext(Dispatchers.IO) {
        val todayWib = IdxMarketHours.formatDateWib()
        items.forEach { item ->
            val rank = ranks[item.ticker.uppercase()]
            val isQualified = item.verdict.equals("LAYAK", ignoreCase = true) || rank?.quintile == "Q5"
            val entry = item.entryPrice ?: item.price
            if (isQualified && entry != null && entry >= 50.0) {
                val entity = SignalHistoryEntity(
                    signalKey = "${item.ticker.uppercase()}_$todayWib",
                    ticker = item.ticker.uppercase(),
                    signalDateWib = todayWib,
                    verdict = item.verdict ?: "LAYAK",
                    powerScore = item.powerScore ?: 0,
                    relativeQuintile = rank?.quintile ?: "Q4",
                    zScore12 = rank?.marketZScore12 ?: 0.0,
                    entryPrice = entry,
                    evaluatedAfter20d = false,
                    status = "PENDING"
                )
                runCatching { signalHistoryDao.insertIfAbsent(entity) }
            }
        }
    }

    suspend fun evaluateAndBuildLiveScorecard(): LiveScorecardSummary = withContext(Dispatchers.IO) {
        val todayWib = IdxMarketHours.formatDateWib()
        val pending = runCatching { signalHistoryDao.getPendingSignals() }.getOrDefault(emptyList())
        val maturedPending = pending.filter {
            IdxMarketHours.tradingDaysBetween(it.signalDateWib, todayWib) >= 20
        }

        if (maturedPending.isNotEmpty()) {
            val ihsgBars = fetchDailyBarsSafe("^JKSE")
            val sem = Semaphore(4)
            coroutineScope {
                maturedPending.take(100).map { sig ->
                    async {
                        sem.withPermit {
                            val bars = fetchDailyBarsSafe("${sig.ticker}.JK")
                            val targetDate = IdxMarketHours.addTradingDaysWib(sig.signalDateWib, 20)
                            val evalBar = bars.firstOrNull { it.timestamp.take(10) >= targetDate }
                            val ihsgStart = ihsgBars.firstOrNull { it.timestamp.take(10) >= sig.signalDateWib }?.close
                            val ihsgEnd = ihsgBars.firstOrNull { it.timestamp.take(10) >= targetDate }?.close
                            if (evalBar != null && sig.entryPrice > 0.0) {
                                val ret20 = ((evalBar.close - sig.entryPrice) / sig.entryPrice) * 100.0
                                val ihsgRet20 = if (ihsgStart != null && ihsgStart > 0.0 && ihsgEnd != null) {
                                    ((ihsgEnd - ihsgStart) / ihsgStart) * 100.0
                                } else 0.0
                                signalHistoryDao.markEvaluated(sig.signalKey, ret20, ihsgRet20)
                            }
                        }
                    }
                }.awaitAll()
            }
        }

        val all = runCatching { signalHistoryDao.getAllOnce() }.getOrDefault(emptyList())
        val evaluatedPoints = all
            .filter { it.evaluatedAfter20d && it.return20dPct != null }
            .map {
                SignalEvaluationPoint(
                    ticker = it.ticker,
                    zScore12 = it.zScore12,
                    quintile = it.relativeQuintile,
                    return20dPct = it.return20dPct ?: 0.0,
                    ihsgReturn20dPct = it.ihsgReturn20dPct ?: 0.0
                )
            }

        SevenLayerProEngine.computeLiveScorecard(
            totalLogged = all.size,
            maturedPoints = evaluatedPoints
        )
    }

    suspend fun computePortfolioRiskAnalytics(
        positions: List<PortfolioPositionEntity>,
        totalCapitalIdr: Double
    ): PortfolioRiskAnalytics = withContext(Dispatchers.IO) {
        val active = positions.filter { it.status == "MATCHED" && it.lots > 0 }
        if (active.isEmpty()) {
            return@withContext SevenLayerProEngine.computePortfolioRisk(
                positions = emptyList(),
                returnsByTicker = emptyMap(),
                ihsgReturns = emptyList(),
                totalCapitalIdr = totalCapitalIdr
            )
        }

        val tickers = active.map { it.ticker.uppercase() }.distinct()
        val sem = Semaphore(4)
        val returnsByTicker = ConcurrentHashMap<String, List<Double>>()

        val ihsgReturns = coroutineScope {
            val ihsgJob = async { toDailyReturns(fetchDailyBarsSafe("^JKSE")) }
            val tickerJobs = tickers.map { t ->
                async {
                    sem.withPermit {
                        returnsByTicker[t] = toDailyReturns(fetchDailyBarsSafe("$t.JK"))
                    }
                }
            }
            tickerJobs.awaitAll()
            ihsgJob.await()
        }

        SevenLayerProEngine.computePortfolioRisk(
            positions = active,
            returnsByTicker = returnsByTicker,
            ihsgReturns = ihsgReturns,
            totalCapitalIdr = totalCapitalIdr
        )
    }

    suspend fun fetchIntermarketMacroSummary(forceRefresh: Boolean = false): IntermarketMacroSummary =
        withContext(Dispatchers.IO) {
            IntermarketMacroClient.fetchMacroSummary(forceRefresh = forceRefresh)
        }

    suspend fun runWalkForwardPortfolioBacktest(capitalIdr: Double): WalkForwardBacktestResult {
        val syariahLiquidTickers = listOf("TLKM", "ASII", "ADRO", "ICBP", "ANTM", "BRIS", "KLBF", "INDF", "UNTR", "PGAS")
        val sectorByTicker = syariahLiquidTickers.associateWith { tk ->
            IdxIcSector.fromRawSector(IdxSyariahUniverse.findMeta(tk)?.sector)
        }

        val (ihsgBars, barsByTicker) = withContext(Dispatchers.IO) {
            val sem = Semaphore(4)
            coroutineScope {
                val ihsgDeferred = async {
                    sem.withPermit { fetchDailyBarsSafe("^JKSE", range = "1y") }
                }
                val stockDeferreds = syariahLiquidTickers.map { tk ->
                    async {
                        sem.withPermit {
                            tk to fetchDailyBarsSafe(YahooFinanceClient.toYahooIdxSymbol(tk), range = "1y")
                        }
                    }
                }
                val ihsg = ihsgDeferred.await()
                val stockMap = stockDeferreds.awaitAll().toMap()
                ihsg to stockMap
            }
        }

        return withContext(Dispatchers.Default) {
            WalkForwardPortfolioBacktestEngine.run(
                barsByTicker = barsByTicker,
                ihsgBars = ihsgBars,
                sectorByTicker = sectorByTicker,
                initialCapitalIdr = capitalIdr
            )
        }
    }

    private suspend fun fetchDailyBarsSafe(symbol: String, range: String = "6mo"): List<RawBar> {
        return try {
            val chart = YahooFinanceClient.fetchChartWithFailover(symbol = symbol, range = range, interval = "1d")
            val candles = YahooFinanceMapper.toOhlcvCandles(chart)
            YahooFinanceMapper.toRawBars(candles)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun toDailyReturns(bars: List<RawBar>): List<Double> {
        if (bars.size < 2) return emptyList()
        val res = ArrayList<Double>(bars.size - 1)
        for (i in 1 until bars.size) {
            val prev = bars[i - 1].close
            val curr = bars[i].close
            if (prev > 0.0) {
                res.add((curr - prev) / prev)
            }
        }
        return res
    }
}
