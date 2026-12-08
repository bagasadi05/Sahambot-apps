package com.example.data.remote

import com.example.domain.ForensicQualityEvaluator
import com.example.domain.RawBar
import com.squareup.moshi.JsonClass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.min
import retrofit2.http.GET
import retrofit2.http.Path
import kotlinx.coroutines.CancellationException
import retrofit2.http.Query

/**
 * Retrofit service interface for Yahoo Finance public v8 chart & v1 search APIs.
 * Fetches both real-time ticker quote snapshots and historical OHLCV series for chart rendering.
 */
interface YahooFinanceService {

    /**
     * General chart endpoint supporting range/interval queries.
     */
    @GET("v8/finance/chart/{symbol}")
    suspend fun getChart(
        @Path("symbol", encoded = false) symbol: String,
        @Query("range") range: String = "1y",
        @Query("interval") interval: String = "1d",
        @Query("includePrePost") includePrePost: Boolean = false,
        @Query("includeAdjustedClose") includeAdjustedClose: Boolean = true,
        @Query("events") events: String = "div,splits"
    ): YahooChartResponse

    /**
     * Fetches real-time ticker quote metadata (regularMarketPrice, dayHigh/Low, volume, previousClose)
     * alongside intraday 1m/5m bars for the current trading session.
     */
    @GET("v8/finance/chart/{symbol}")
    suspend fun getRealTimeTicker(
        @Path("symbol", encoded = false) symbol: String,
        @Query("range") range: String = "1d",
        @Query("interval") interval: String = "1m",
        @Query("includePrePost") includePrePost: Boolean = false
    ): YahooChartResponse

    /**
     * Fetches historical OHLCV series by relative range (e.g. "3mo", "6mo", "1y", "2y", "5y")
     * for candlestick chart rendering and technical indicator calculation.
     */
    @GET("v8/finance/chart/{symbol}")
    suspend fun getHistoricalOhlcv(
        @Path("symbol", encoded = false) symbol: String,
        @Query("range") range: String = "1y",
        @Query("interval") interval: String = "1d",
        @Query("includePrePost") includePrePost: Boolean = false,
        @Query("includeAdjustedClose") includeAdjustedClose: Boolean = true,
        @Query("events") events: String = "div,splits"
    ): YahooChartResponse

    /**
     * Fetches historical OHLCV series between explicit Unix epoch timestamps (in seconds).
     */
    @GET("v8/finance/chart/{symbol}")
    suspend fun getHistoricalOhlcvByPeriod(
        @Path("symbol", encoded = false) symbol: String,
        @Query("period1") period1: Long,
        @Query("period2") period2: Long,
        @Query("interval") interval: String = "1d",
        @Query("includePrePost") includePrePost: Boolean = false,
        @Query("includeAdjustedClose") includeAdjustedClose: Boolean = true,
        @Query("events") events: String = "div,splits"
    ): YahooChartResponse

    /**
     * Searches Yahoo Finance symbols/tickers for quick lookup.
     */
    @GET("v1/finance/search")
    suspend fun searchTickers(
        @Query("q") query: String,
        @Query("quotesCount") quotesCount: Int = 10,
        @Query("newsCount") newsCount: Int = 0
    ): YahooSearchResponse

    /**
     * Fetches comprehensive fundamental valuation, profitability, balance sheet, and quarterly financials
     * from Yahoo Finance v10 quoteSummary API (requires active Cookie + Crumb).
     */
    @GET("v10/finance/quoteSummary/{symbol}")
    suspend fun getQuoteSummary(
        @Path("symbol", encoded = false) symbol: String,
        @Query("modules") modules: String = DEFAULT_QUOTE_SUMMARY_MODULES,
        @Query("crumb") crumb: String
    ): YahooQuoteSummaryResponse

    /**
     * Batch lightweight price & sparkline endpoint (`v8/finance/spark`) for fast multi-ticker
     * standalone price refreshes (watchlist, portfolio, and price alert polling).
     */
    @GET("v8/finance/spark")
    suspend fun getSparkQuotes(
        @Query("symbols") symbols: String,
        @Query("range") range: String = "5d",
        @Query("interval") interval: String = "1d"
    ): Map<String, YahooSparkEntry>

    companion object {
        const val DEFAULT_QUOTE_SUMMARY_MODULES =
            "summaryDetail,defaultKeyStatistics,financialData,incomeStatementHistoryQuarterly,balanceSheetHistoryQuarterly,assetProfile,calendarEvents"
        const val CALENDAR_QUOTE_SUMMARY_MODULES =
            "calendarEvents,defaultKeyStatistics,summaryDetail"
    }
}

@JsonClass(generateAdapter = true)
data class YahooChartResponse(
    val chart: YahooChartData? = null
)

@JsonClass(generateAdapter = true)
data class YahooChartData(
    val result: List<YahooChartResult>? = null,
    val error: YahooChartError? = null
)

@JsonClass(generateAdapter = true)
data class YahooChartError(
    val code: String? = null,
    val description: String? = null
)

@JsonClass(generateAdapter = true)
data class YahooChartResult(
    val meta: YahooChartMeta? = null,
    val timestamp: List<Long?>? = null,
    val indicators: YahooIndicators? = null,
    val events: YahooChartEvents? = null
)

@JsonClass(generateAdapter = true)
data class YahooChartEvents(
    val dividends: Map<String, YahooDividendEvent>? = null,
    val splits: Map<String, YahooSplitEvent>? = null
)

@JsonClass(generateAdapter = true)
data class YahooDividendEvent(
    val amount: Double? = null,
    val date: Long? = null
)

@JsonClass(generateAdapter = true)
data class YahooSplitEvent(
    val date: Long? = null,
    val numerator: Double? = null,
    val denominator: Double? = null,
    val splitRatio: String? = null
)

@JsonClass(generateAdapter = true)
data class YahooChartMeta(
    val symbol: String? = null,
    val shortName: String? = null,
    val longName: String? = null,
    val currency: String? = null,
    val exchangeName: String? = null,
    val instrumentType: String? = null,
    val timezone: String? = null,
    val exchangeTimezoneName: String? = null,
    val gmtoffset: Long? = null,
    val marketState: String? = null,
    val regularMarketTime: Long? = null,
    val regularMarketPrice: Double? = null,
    val regularMarketDayHigh: Double? = null,
    val regularMarketDayLow: Double? = null,
    val regularMarketVolume: Long? = null,
    val chartPreviousClose: Double? = null,
    val previousClose: Double? = null,
    val fiftyTwoWeekHigh: Double? = null,
    val fiftyTwoWeekLow: Double? = null
)

@JsonClass(generateAdapter = true)
data class YahooIndicators(
    val quote: List<YahooQuoteIndicator>? = null,
    val adjclose: List<YahooAdjCloseIndicator>? = null
)

@JsonClass(generateAdapter = true)
data class YahooQuoteIndicator(
    val open: List<Double?>? = null,
    val high: List<Double?>? = null,
    val low: List<Double?>? = null,
    val close: List<Double?>? = null,
    val volume: List<Long?>? = null
)

@JsonClass(generateAdapter = true)
data class YahooAdjCloseIndicator(
    val adjclose: List<Double?>? = null
)

@JsonClass(generateAdapter = true)
data class YahooSearchResponse(
    val quotes: List<YahooSearchQuote> = emptyList(),
    val news: List<YahooNewsItem> = emptyList()
)

@JsonClass(generateAdapter = true)
data class YahooNewsItem(
    val uuid: String? = null,
    val title: String? = null,
    val publisher: String? = null,
    val link: String? = null,
    val providerPublishTime: Long? = null,
    val type: String? = null
)

@JsonClass(generateAdapter = true)
data class YahooSparkEntry(
    val symbol: String? = null,
    val timestamp: List<Long?>? = null,
    val close: List<Double?>? = null,
    val previousClose: Double? = null,
    val chartPreviousClose: Double? = null
)

@JsonClass(generateAdapter = true)
data class YahooSearchQuote(
    val symbol: String? = null,
    val shortname: String? = null,
    val longname: String? = null,
    val exchange: String? = null,
    val quoteType: String? = null,
    val sector: String? = null
)

@JsonClass(generateAdapter = true)
data class YahooQuoteSummaryResponse(
    val quoteSummary: YahooQuoteSummaryData? = null
)

@JsonClass(generateAdapter = true)
data class YahooQuoteSummaryData(
    val result: List<YahooQuoteSummaryResult>? = null,
    val error: YahooChartError? = null
)

@JsonClass(generateAdapter = true)
data class YahooQuoteSummaryResult(
    val summaryDetail: YahooSummaryDetail? = null,
    val defaultKeyStatistics: YahooDefaultKeyStatistics? = null,
    val financialData: YahooFinancialData? = null,
    val incomeStatementHistoryQuarterly: YahooIncomeStatementHistory? = null,
    val balanceSheetHistoryQuarterly: YahooBalanceSheetHistory? = null,
    val assetProfile: YahooAssetProfile? = null,
    val calendarEvents: YahooCalendarEvents? = null
)

@JsonClass(generateAdapter = true)
data class YahooCalendarEvents(
    val exDividendDate: YahooRawValue? = null,
    val dividendDate: YahooRawValue? = null,
    val earnings: YahooCalendarEarnings? = null
)

@JsonClass(generateAdapter = true)
data class YahooCalendarEarnings(
    val earningsDate: List<YahooRawValue> = emptyList()
)

@JsonClass(generateAdapter = true)
data class YahooRawValue(
    val raw: Double? = null,
    val fmt: String? = null
)

@JsonClass(generateAdapter = true)
data class YahooSummaryDetail(
    val trailingPE: YahooRawValue? = null,
    val forwardPE: YahooRawValue? = null,
    val dividendYield: YahooRawValue? = null,
    val trailingAnnualDividendYield: YahooRawValue? = null,
    val payoutRatio: YahooRawValue? = null,
    val marketCap: YahooRawValue? = null,
    val fiftyTwoWeekHigh: YahooRawValue? = null,
    val fiftyTwoWeekLow: YahooRawValue? = null,
    val exDividendDate: YahooRawValue? = null,
    val dividendDate: YahooRawValue? = null,
    val currency: String? = null
)

@JsonClass(generateAdapter = true)
data class YahooDefaultKeyStatistics(
    val priceToBook: YahooRawValue? = null,
    val forwardPE: YahooRawValue? = null,
    val trailingEps: YahooRawValue? = null,
    val lastSplitFactor: String? = null,
    val lastSplitDate: YahooRawValue? = null
)

@JsonClass(generateAdapter = true)
data class YahooFinancialData(
    val returnOnEquity: YahooRawValue? = null,
    val debtToEquity: YahooRawValue? = null,
    val profitMargins: YahooRawValue? = null,
    val freeCashflow: YahooRawValue? = null,
    val operatingCashflow: YahooRawValue? = null,
    val ebitda: YahooRawValue? = null,
    val totalDebt: YahooRawValue? = null,
    val totalCash: YahooRawValue? = null,
    val revenueGrowth: YahooRawValue? = null,
    val earningsGrowth: YahooRawValue? = null,
    val financialCurrency: String? = null
)

@JsonClass(generateAdapter = true)
data class YahooIncomeStatementHistory(
    val incomeStatementHistory: List<YahooIncomeStatement> = emptyList()
)

@JsonClass(generateAdapter = true)
data class YahooIncomeStatement(
    val endDate: YahooRawValue? = null,
    val totalRevenue: YahooRawValue? = null,
    val netIncome: YahooRawValue? = null,
    val ebit: YahooRawValue? = null,
    val operatingIncome: YahooRawValue? = null,
    val interestExpense: YahooRawValue? = null
)

@JsonClass(generateAdapter = true)
data class YahooBalanceSheetHistory(
    val balanceSheetStatements: List<YahooBalanceSheetStatement> = emptyList()
)

@JsonClass(generateAdapter = true)
data class YahooBalanceSheetStatement(
    val endDate: YahooRawValue? = null,
    val totalStockholderEquity: YahooRawValue? = null,
    val totalDebt: YahooRawValue? = null,
    val longTermDebt: YahooRawValue? = null
)

@JsonClass(generateAdapter = true)
data class YahooAssetProfile(
    val sector: String? = null,
    val industry: String? = null
)

data class RealTimeTickerQuote(
    val symbol: String,
    val shortName: String?,
    val longName: String?,
    val currency: String?,
    val exchangeName: String?,
    val marketState: String?,
    val lastPrice: Double,
    val previousClose: Double?,
    val change: Double?,
    val changePercent: Double?,
    val dayHigh: Double?,
    val dayLow: Double?,
    val volume: Long?,
    val fiftyTwoWeekHigh: Double?,
    val fiftyTwoWeekLow: Double?,
    val marketTimeEpochSec: Long?
)

data class OhlcvCandle(
    val timestampSec: Long,
    val isoTimestamp: String,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val adjustedClose: Double?,
    val volume: Long
)

data class YahooTickerChartPayload(
    val quote: RealTimeTickerQuote,
    val candles: List<OhlcvCandle>,
    val rawResult: YahooChartResult
)

data class StockNewsArticle(
    val id: String,
    val title: String,
    val publisher: String,
    val link: String,
    val publishedAtSec: Long,
    val publishedLabelWib: String
)

data class CorporateActionItem(
    val type: String, // "DIVIDEN" or "SPLIT"
    val dateIso: String,
    val epochSec: Long,
    val dividendPerShareIdr: Double? = null,
    val splitRatioLabel: String? = null,
    val summary: String
)

data class StockEventsBundle(
    val ticker: String,
    val news: List<StockNewsArticle> = emptyList(),
    val corporateActions: List<CorporateActionItem> = emptyList(),
    val trailing12mDividendIdr: Double = 0.0
)

object YahooFinanceMapper {
    private val jakartaTz: TimeZone = TimeZone.getTimeZone("Asia/Jakarta")
    private val rawSummaryByDtoIdentity = ConcurrentHashMap<Int, YahooQuoteSummaryResult>()

    fun toOhlcvCandles(
        result: YahooChartResult,
        includeTimeInTimestamp: Boolean = false
    ): List<OhlcvCandle> {
        val timestamps = result.timestamp ?: return emptyList()
        val quote = result.indicators?.quote?.firstOrNull() ?: return emptyList()
        val opens = quote.open ?: return emptyList()
        val highs = quote.high ?: return emptyList()
        val lows = quote.low ?: return emptyList()
        val closes = quote.close ?: return emptyList()
        val volumes = quote.volume
        val adjCloses = result.indicators.adjclose?.firstOrNull()?.adjclose

        val pattern = if (includeTimeInTimestamp) "yyyy-MM-dd HH:mm" else "yyyy-MM-dd"
        val sdf = SimpleDateFormat(pattern, Locale.US).apply { timeZone = jakartaTz }
        val count = minOf(timestamps.size, opens.size, highs.size, lows.size, closes.size)
        val deduplicated = LinkedHashMap<String, OhlcvCandle>()

        for (i in 0 until count) {
            val ts = timestamps[i] ?: continue
            val o = opens[i]?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val h = highs[i]?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val l = lows[i]?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val c = closes[i]?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val adj = adjCloses?.getOrNull(i)?.takeIf { it.isFinite() && it > 0.0 }
            val vol = volumes?.getOrNull(i)?.coerceAtLeast(0L) ?: 0L

            val iso = sdf.format(Date(ts * 1000L))
            deduplicated[iso] = OhlcvCandle(
                timestampSec = ts,
                isoTimestamp = iso,
                open = o,
                high = maxOf(h, o, c),
                low = minOf(l, o, c),
                close = c,
                adjustedClose = adj,
                volume = vol
            )
        }
        return deduplicated.values.sortedBy { it.timestampSec }
    }

    fun toRealTimeQuote(
        result: YahooChartResult,
        fallbackSymbol: String = ""
    ): RealTimeTickerQuote {
        val meta = result.meta
        val candles = toOhlcvCandles(result, includeTimeInTimestamp = false)
        val lastBar = candles.lastOrNull()
        val prevBar = candles.getOrNull(candles.lastIndex - 1)

        val lastPrice = meta?.regularMarketPrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: lastBar?.close
            ?: 0.0

        val prevClose = meta?.previousClose?.takeIf { it.isFinite() && it > 0.0 }
            ?: meta?.chartPreviousClose?.takeIf { it.isFinite() && it > 0.0 }
            ?: prevBar?.close

        val change = if (prevClose != null && prevClose > 0.0 && lastPrice > 0.0) {
            lastPrice - prevClose
        } else null

        val changePct = if (change != null && prevClose != null && prevClose > 0.0) {
            (change / prevClose) * 100.0
        } else null

        return RealTimeTickerQuote(
            symbol = meta?.symbol ?: fallbackSymbol,
            shortName = meta?.shortName,
            longName = meta?.longName,
            currency = meta?.currency,
            exchangeName = meta?.exchangeName,
            marketState = meta?.marketState,
            lastPrice = lastPrice,
            previousClose = prevClose,
            change = change,
            changePercent = changePct,
            dayHigh = meta?.regularMarketDayHigh?.takeIf { it.isFinite() && it > 0.0 } ?: lastBar?.high,
            dayLow = meta?.regularMarketDayLow?.takeIf { it.isFinite() && it > 0.0 } ?: lastBar?.low,
            volume = meta?.regularMarketVolume?.takeIf { it >= 0L } ?: lastBar?.volume,
            fiftyTwoWeekHigh = meta?.fiftyTwoWeekHigh?.takeIf { it.isFinite() && it > 0.0 },
            fiftyTwoWeekLow = meta?.fiftyTwoWeekLow?.takeIf { it.isFinite() && it > 0.0 },
            marketTimeEpochSec = meta?.regularMarketTime ?: lastBar?.timestampSec
        )
    }

    fun toPayload(
        result: YahooChartResult,
        fallbackSymbol: String = "",
        includeTimeInTimestamp: Boolean = false
    ): YahooTickerChartPayload {
        val quote = toRealTimeQuote(result, fallbackSymbol)
        val candles = toOhlcvCandles(result, includeTimeInTimestamp = includeTimeInTimestamp)
        return YahooTickerChartPayload(
            quote = quote,
            candles = candles,
            rawResult = result
        )
    }

    fun toSparkQuotes(sparkMap: Map<String, YahooSparkEntry>): Map<String, RealTimeTickerQuote> {
        val out = LinkedHashMap<String, RealTimeTickerQuote>()
        sparkMap.forEach { (key, entry) ->
            val rawSymbol = (entry.symbol ?: key).uppercase().trim()
            val cleanTicker = rawSymbol.removeSuffix(".JK")
            val validCloses = entry.close.orEmpty().mapNotNull { c ->
                c?.takeIf { it.isFinite() && it > 0.0 }
            }
            val lastPrice = validCloses.lastOrNull() ?: return@forEach
            val prevClose = validCloses.getOrNull(validCloses.lastIndex - 1)
                ?: entry.previousClose?.takeIf { it.isFinite() && it > 0.0 }
                ?: entry.chartPreviousClose?.takeIf { it.isFinite() && it > 0.0 }
            val change = if (prevClose != null && prevClose > 0.0) lastPrice - prevClose else null
            val changePct = if (change != null && prevClose != null && prevClose > 0.0) {
                (change / prevClose) * 100.0
            } else null
            val lastTs = entry.timestamp.orEmpty().mapNotNull { it }.lastOrNull()
            out[cleanTicker] = RealTimeTickerQuote(
                symbol = rawSymbol,
                shortName = cleanTicker,
                longName = null,
                currency = "IDR",
                exchangeName = "JKT",
                marketState = null,
                lastPrice = lastPrice,
                previousClose = prevClose,
                change = change,
                changePercent = changePct,
                dayHigh = null,
                dayLow = null,
                volume = null,
                fiftyTwoWeekHigh = null,
                fiftyTwoWeekLow = null,
                marketTimeEpochSec = lastTs
            )
        }
        return out
    }

    fun toCorporateActions(result: YahooChartResult): List<CorporateActionItem> {
        val events = result.events ?: return emptyList()
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = jakartaTz }
        val list = mutableListOf<CorporateActionItem>()

        events.dividends?.values?.forEach { div ->
            val amt = div.amount?.takeIf { it.isFinite() && it > 0.0 } ?: return@forEach
            val ts = div.date?.takeIf { it > 0L } ?: return@forEach
            val dateIso = sdf.format(Date(ts * 1000L))
            val amtStr = if (amt >= 10.0) String.format(Locale.US, "Rp%,.0f", amt).replace(',', '.')
            else String.format(Locale.US, "Rp%.2f", amt)
            list.add(
                CorporateActionItem(
                    type = "DIVIDEN",
                    dateIso = dateIso,
                    epochSec = ts,
                    dividendPerShareIdr = amt,
                    summary = "Dividen Tunai $amtStr / lembar"
                )
            )
        }

        events.splits?.values?.forEach { sp ->
            val ts = sp.date?.takeIf { it > 0L } ?: return@forEach
            val dateIso = sdf.format(Date(ts * 1000L))
            val ratio = sp.splitRatio?.takeIf { it.isNotBlank() } ?: run {
                val num = sp.numerator?.toInt() ?: 1
                val den = sp.denominator?.toInt() ?: 1
                "$num:$den"
            }
            list.add(
                CorporateActionItem(
                    type = "SPLIT",
                    dateIso = dateIso,
                    epochSec = ts,
                    splitRatioLabel = ratio,
                    summary = "Stock Split rasio $ratio"
                )
            )
        }

        return list.sortedByDescending { it.epochSec }
    }

    fun toNewsArticles(items: List<YahooNewsItem>): List<StockNewsArticle> {
        val sdf = SimpleDateFormat("dd MMM yyyy, HH:mm 'WIB'", Locale.US).apply { timeZone = jakartaTz }
        return items.mapNotNull { item ->
            val title = item.title?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val link = item.link?.trim()?.takeIf {
                it.startsWith("https://", ignoreCase = true) || it.startsWith("http://", ignoreCase = true)
            } ?: return@mapNotNull null
            val ts = item.providerPublishTime ?: 0L
            val dateLabel = if (ts > 0L) sdf.format(Date(ts * 1000L)) else "Terbaru"
            StockNewsArticle(
                id = item.uuid?.takeIf { it.isNotBlank() } ?: link.hashCode().toString(),
                title = title,
                publisher = item.publisher?.trim()?.ifBlank { "Yahoo Finance" } ?: "Yahoo Finance",
                link = link,
                publishedAtSec = ts,
                publishedLabelWib = dateLabel
            )
        }.distinctBy { it.link }.sortedByDescending { it.publishedAtSec }
    }

    fun toRawBars(candles: List<OhlcvCandle>): List<RawBar> {
        return candles.map {
            RawBar(
                timestamp = it.isoTimestamp,
                open = it.open,
                high = max(it.high, max(it.open, it.close)),
                low = min(it.low, min(it.open, it.close)),
                close = it.close,
                volume = it.volume
            )
        }
    }

    fun toFundamentalDto(
        summary: YahooQuoteSummaryResult,
        fallbackCurrency: String = "IDR"
    ): FundamentalDto {
        val sd = summary.summaryDetail
        val ks = summary.defaultKeyStatistics
        val fd = summary.financialData

        val currency = fd?.financialCurrency?.takeIf { it.isNotBlank() }
            ?: sd?.currency?.takeIf { it.isNotBlank() }
            ?: fallbackCurrency

        val per = sd?.trailingPE?.raw?.takeIf { it.isFinite() }
        val forwardPer = (sd?.forwardPE?.raw ?: ks?.forwardPE?.raw)?.takeIf { it.isFinite() }
        val pbv = ks?.priceToBook?.raw?.takeIf { it.isFinite() }
        val roePct = fd?.returnOnEquity?.raw?.takeIf { it.isFinite() }?.times(100.0)
        val npmPct = fd?.profitMargins?.raw?.takeIf { it.isFinite() }?.times(100.0)
        val divYieldRaw = sd?.dividendYield?.raw ?: sd?.trailingAnnualDividendYield?.raw
        val dividendYieldPct = divYieldRaw?.takeIf { it.isFinite() }?.times(100.0)
        val marketCap = sd?.marketCap?.raw?.takeIf { it.isFinite() && it > 0.0 }
        val fcf = fd?.freeCashflow?.raw?.takeIf { it.isFinite() }
        val fcfYieldPct = if (fcf != null && marketCap != null && marketCap > 0.0) {
            (fcf / marketCap) * 100.0
        } else null

        // Yahoo financialData.debtToEquity is expressed in % (e.g., 45.2 means 0.452x)
        val latestBalance = summary.balanceSheetHistoryQuarterly?.balanceSheetStatements?.firstOrNull()
        val derRatio = fd?.debtToEquity?.raw?.takeIf { it.isFinite() && it >= 0.0 }?.div(100.0)
            ?: run {
                val eq = latestBalance?.totalStockholderEquity?.raw
                val debt = latestBalance?.totalDebt?.raw ?: latestBalance?.longTermDebt?.raw
                if (eq != null && debt != null && eq > 0.0 && debt >= 0.0) debt / eq else null
            }

        // Quarterly income trend (most recent 4 quarters)
        val statements = summary.incomeStatementHistoryQuarterly?.incomeStatementHistory.orEmpty()
        val quarterly = statements.take(4).mapIndexed { index, stmt ->
            val prev = statements.getOrNull(index + 1)
            val rev = stmt.totalRevenue?.raw?.takeIf { it.isFinite() }
            val ni = stmt.netIncome?.raw?.takeIf { it.isFinite() }
            val prevRev = prev?.totalRevenue?.raw?.takeIf { it.isFinite() && kotlin.math.abs(it) > 1.0 }
            val prevNi = prev?.netIncome?.raw?.takeIf { it.isFinite() && kotlin.math.abs(it) > 1.0 }

            val revGrowth = if (rev != null && prevRev != null) {
                ((rev - prevRev) / kotlin.math.abs(prevRev)) * 100.0
            } else if (index == 0) {
                fd?.revenueGrowth?.raw?.takeIf { it.isFinite() }?.times(100.0)
            } else null

            val niGrowth = if (ni != null && prevNi != null) {
                ((ni - prevNi) / kotlin.math.abs(prevNi)) * 100.0
            } else if (index == 0) {
                fd?.earningsGrowth?.raw?.takeIf { it.isFinite() }?.times(100.0)
            } else null

            val qNpm = if (rev != null && ni != null && kotlin.math.abs(rev) > 1.0) {
                (ni / rev) * 100.0
            } else null

            val periodLabel = stmt.endDate?.fmt?.takeIf { it.isNotBlank() }
                ?: stmt.endDate?.raw?.let { epoch ->
                    SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = jakartaTz }
                        .format(Date(epoch.toLong() * 1000L))
                }
                ?: "Q-${index + 1}"

            QuarterlyMetricDto(
                period = periodLabel,
                revenueGrowthPct = revGrowth,
                netIncomeGrowthPct = niGrowth,
                npmPct = qNpm
            )
        }

        // Compute objective fundamental quality score & forensic penalties
        var qualityScore = 0
        var availableMetrics = 0
        var forensicPenalty = 0
        val highlights = mutableListOf<String>()

        if (per != null) {
            availableMetrics++
            when {
                per in 0.1..15.0 -> {
                    qualityScore += 22
                    highlights.add("Valuasi PER atraktif (${String.format(Locale.US, "%.1fx", per)})")
                }
                per in 15.0..24.0 -> qualityScore += 14
                per > 35.0 -> {
                    forensicPenalty += 10
                    highlights.add("PER premium tinggi (>35x), rawan kontraksi valuasi")
                }
                per < 0.0 -> {
                    forensicPenalty += 20
                    highlights.add("Laba per saham negatif (rugi bersih TTM)")
                }
            }
        }

        if (pbv != null) {
            availableMetrics++
            when {
                pbv in 0.1..1.5 -> {
                    qualityScore += 16
                    highlights.add("PBV murah/wajar (${String.format(Locale.US, "%.2fx", pbv)})")
                }
                pbv in 1.5..3.0 -> qualityScore += 10
                pbv > 5.0 -> {
                    forensicPenalty += 8
                    highlights.add("PBV mahal (>5x)")
                }
            }
        }

        if (roePct != null) {
            availableMetrics++
            when {
                roePct >= 15.0 -> {
                    qualityScore += 24
                    highlights.add("Profitabilitas tinggi (ROE ${String.format(Locale.US, "%.1f%%", roePct)})")
                }
                roePct >= 10.0 -> qualityScore += 14
                roePct < 0.0 -> {
                    forensicPenalty += 15
                    highlights.add("ROE negatif (${String.format(Locale.US, "%.1f%%", roePct)})")
                }
            }
        }

        if (derRatio != null) {
            availableMetrics++
            when {
                derRatio <= 0.8 -> {
                    qualityScore += 16
                    highlights.add("Struktur utang sehat (DER ${String.format(Locale.US, "%.2fx", derRatio)})")
                }
                derRatio <= 1.5 -> qualityScore += 9
                derRatio > 2.5 -> {
                    forensicPenalty += 15
                    highlights.add("Leverage tinggi (DER ${String.format(Locale.US, "%.2fx", derRatio)})")
                }
            }
        }

        if (dividendYieldPct != null && dividendYieldPct > 0.0) {
            availableMetrics++
            if (dividendYieldPct >= 3.0) {
                qualityScore += 10
                highlights.add("Dividen atraktif (${String.format(Locale.US, "%.2f%%", dividendYieldPct)})")
            } else {
                qualityScore += 5
            }
        }

        if (fcfYieldPct != null) {
            availableMetrics++
            when {
                fcfYieldPct >= 3.0 -> qualityScore += 12
                fcfYieldPct > 0.0 -> qualityScore += 6
                fcfYieldPct < -3.0 -> {
                    forensicPenalty += 10
                    highlights.add("Arus kas bebas negatif (FCF Yield ${String.format(Locale.US, "%.1f%%", fcfYieldPct)})")
                }
            }
        }

        val scorePct = if (availableMetrics > 0) {
            (qualityScore - forensicPenalty).coerceIn(0, 100)
        } else null

        val sectorNote = summary.assetProfile?.industry?.takeIf { it.isNotBlank() }
        val noteParts = mutableListOf("Sumber otomatis Yahoo Finance ($currency)")
        if (sectorNote != null) noteParts.add(sectorNote)

        val dto = FundamentalDto(
            currency = currency,
            per = per,
            forwardPer = forwardPer,
            pbv = pbv,
            roePct = roePct,
            derRatio = derRatio,
            dividendYieldPct = dividendYieldPct,
            npmPct = npmPct,
            fcfYieldPct = fcfYieldPct,
            marketCapIdr = marketCap,
            scorePct = scorePct,
            forensicPenalty = forensicPenalty,
            filingNote = noteParts.joinToString(" • "),
            highlights = highlights,
            bankRatios = null,
            quarterly = quarterly
        )
        if (rawSummaryByDtoIdentity.size >= 64) {
            rawSummaryByDtoIdentity.clear()
        }
        rawSummaryByDtoIdentity[System.identityHashCode(dto)] = summary
        return dto
    }

    fun findRawSummaryFor(fundamental: FundamentalDto): YahooQuoteSummaryResult? =
        rawSummaryByDtoIdentity[System.identityHashCode(fundamental)]

    /**
     * Maps Yahoo Finance quoteSummary payload into backward-compatible [ForensicFundamentalDto]
     * for Standalone mode (using operatingCashflow, netIncome, totalDebt, payoutRatio, ebitda).
     */
    fun toForensicFundamentalDto(
        ticker: String,
        summary: YahooQuoteSummaryResult,
        sectorFallback: String? = null
    ): ForensicFundamentalDto {
        val cleanTicker = ticker.trim().uppercase(Locale.US).removeSuffix(".JK")
        val sd = summary.summaryDetail
        val ks = summary.defaultKeyStatistics
        val fd = summary.financialData
        val profile = summary.assetProfile
        val sector = profile?.sector?.takeIf { it.isNotBlank() } ?: sectorFallback
        val isFinancial = ForensicQualityEvaluator.isFinancialSector(
            sector = sector,
            industry = profile?.industry
        )

        val ocf = fd?.operatingCashflow?.raw?.takeIf { it.isFinite() }
        val fcf = fd?.freeCashflow?.raw?.takeIf { it.isFinite() }
        val payoutRatioPct = sd?.payoutRatio?.raw?.takeIf { it.isFinite() && it >= 0.0 }?.times(100.0)
        val ebitda = fd?.ebitda?.raw?.takeIf { it.isFinite() }
        val latestBalance = summary.balanceSheetHistoryQuarterly?.balanceSheetStatements?.firstOrNull()
        val totalDebt = fd?.totalDebt?.raw?.takeIf { it.isFinite() && it >= 0.0 }
            ?: latestBalance?.totalDebt?.raw?.takeIf { it.isFinite() && it >= 0.0 }
            ?: latestBalance?.longTermDebt?.raw?.takeIf { it.isFinite() && it >= 0.0 }
        val totalCash = fd?.totalCash?.raw?.takeIf { it.isFinite() && it >= 0.0 }

        val qStmts = summary.incomeStatementHistoryQuarterly?.incomeStatementHistory.orEmpty().take(4)
        val qNetIncomes = qStmts.mapNotNull { it.netIncome?.raw?.takeIf { v -> v.isFinite() } }
        val netIncomeTtm = if (qNetIncomes.isNotEmpty()) qNetIncomes.sum() else null

        val qEbits = qStmts.mapNotNull { (it.ebit?.raw ?: it.operatingIncome?.raw)?.takeIf { v -> v.isFinite() } }
        val ebitTtm = if (qEbits.isNotEmpty()) qEbits.sum() else null

        val qIntExps = qStmts.mapNotNull { it.interestExpense?.raw?.takeIf { v -> v.isFinite() } }
        val interestExpTtm = if (qIntExps.isNotEmpty()) qIntExps.sum() else null

        val ocfToNi = if (ocf != null && netIncomeTtm != null && kotlin.math.abs(netIncomeTtm) > 1.0) {
            ocf / netIncomeTtm
        } else null
        val icr = if (ebitTtm != null && interestExpTtm != null && kotlin.math.abs(interestExpTtm) > 1.0) {
            ebitTtm / kotlin.math.abs(interestExpTtm)
        } else null
        val netDebtToEbitda = if (totalDebt != null && ebitda != null && ebitda > 1.0) {
            val netDebt = if (totalCash != null) totalDebt - totalCash else totalDebt
            netDebt / ebitda
        } else null

        val roePct = fd?.returnOnEquity?.raw?.takeIf { it.isFinite() }?.times(100.0)
        val npmPct = fd?.profitMargins?.raw?.takeIf { it.isFinite() }?.times(100.0)
        val per = sd?.trailingPE?.raw?.takeIf { it.isFinite() }
        val pbv = ks?.priceToBook?.raw?.takeIf { it.isFinite() }

        val available = if (isFinancial) {
            listOf(roePct != null, pbv != null, npmPct != null).count { it }
        } else {
            listOf(
                ocfToNi != null || (ocf != null && netIncomeTtm != null),
                fcf != null,
                payoutRatioPct != null,
                icr != null || netDebtToEbitda != null,
                false // sector median unavailable in pure single-ticker standalone
            ).count { it }
        }
        val totalMetrics = if (isFinancial) 3 else 5
        val dataStatus = when {
            available >= 3 -> "COMPLETE"
            available in 1..2 -> "PARTIAL"
            else -> "UNAVAILABLE"
        }

        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'+07:00'", Locale.US).apply { timeZone = jakartaTz }
        return ForensicFundamentalDto(
            schemaVersion = "1.0",
            ticker = cleanTicker,
            sector = sector,
            isFinancialSector = isFinancial,
            dataStatus = dataStatus,
            availableMetricsCount = available,
            totalMetricsCount = totalMetrics,
            operatingCashflowIdr = ocf,
            netIncomeTtmIdr = netIncomeTtm,
            ocfToNetIncomeRatio = ocfToNi,
            freeCashflowIdr = fcf,
            payoutRatioPct = payoutRatioPct,
            dividendToFcfPct = null,
            ebitIdr = ebitTtm,
            ebitdaIdr = ebitda,
            interestExpenseIdr = interestExpTtm,
            interestCoverageRatio = icr,
            totalDebtIdr = totalDebt,
            netDebtToEbitda = netDebtToEbitda,
            roePct = roePct,
            npmPct = npmPct,
            per = per,
            pbv = pbv,
            fetchedAt = sdf.format(Date())
        )
    }

    /**
     * Best-effort fallback mapping from an already-cached [FundamentalDto] when raw quoteSummary is unavailable.
     */
    fun toForensicFundamentalDtoFromFundamental(
        ticker: String,
        fundamental: FundamentalDto,
        sectorFallback: String? = null
    ): ForensicFundamentalDto {
        val cleanTicker = ticker.trim().uppercase(Locale.US).removeSuffix(".JK")
        val isFinancial = ForensicQualityEvaluator.isFinancialSector(sector = sectorFallback)
        val fcf = if (fundamental.fcfYieldPct != null && fundamental.marketCapIdr != null &&
            fundamental.fcfYieldPct.isFinite() && fundamental.marketCapIdr.isFinite() && fundamental.marketCapIdr > 0.0
        ) {
            (fundamental.fcfYieldPct / 100.0) * fundamental.marketCapIdr
        } else null

        val available = if (isFinancial) {
            listOf(fundamental.roePct != null, fundamental.pbv != null, fundamental.npmPct != null).count { it }
        } else {
            listOf(fcf != null).count { it }
        }
        val totalMetrics = if (isFinancial) 3 else 5
        val dataStatus = when {
            available >= 3 -> "COMPLETE"
            available in 1..2 -> "PARTIAL"
            else -> "UNAVAILABLE"
        }
        return ForensicFundamentalDto(
            schemaVersion = "1.0",
            ticker = cleanTicker,
            sector = sectorFallback,
            isFinancialSector = isFinancial,
            dataStatus = dataStatus,
            availableMetricsCount = available,
            totalMetricsCount = totalMetrics,
            freeCashflowIdr = fcf,
            roePct = fundamental.roePct,
            npmPct = fundamental.npmPct,
            per = fundamental.per,
            pbv = fundamental.pbv
        )
    }

    private const val CALENDAR_CACHE_TTL_MS = 12L * 60L * 60L * 1000L
    private val calendarEventsCache = ConcurrentHashMap<String, Pair<Long, StockCalendarEventsDto>>()
    private val isoDatePrefixRegex = Regex("^\\d{4}-\\d{2}-\\d{2}")

    fun clearCalendarEventsCache() {
        calendarEventsCache.clear()
    }

    /**
     * Fetches Yahoo quoteSummary calendarEvents, defaultKeyStatistics, and summaryDetail
     * with a 12-hour in-memory TTL cache for Standalone mode or server fallback.
     */
    suspend fun fetchCalendarEvents(
        ticker: String,
        forceRefresh: Boolean = false
    ): StockCalendarEventsDto {
        val cleanTicker = ticker.trim().uppercase(Locale.US).removeSuffix(".JK")
        if (cleanTicker.isEmpty()) {
            return StockCalendarEventsDto(ticker = "", dataStatus = "UNAVAILABLE")
        }
        val now = System.currentTimeMillis()
        val cached = calendarEventsCache[cleanTicker]
        if (!forceRefresh && cached != null && (now - cached.first) < CALENDAR_CACHE_TTL_MS) {
            return cached.second
        }
        return try {
            val yahooSymbol = YahooFinanceClient.toYahooIdxSymbol(cleanTicker)
            val fundamental = YahooFinanceClient.fetchFundamentalSummary(yahooSymbol)
            val rawSummary = findRawSummaryFor(fundamental)
            val mapped = if (rawSummary != null) {
                toStockCalendarEventsDto(cleanTicker, rawSummary)
            } else {
                StockCalendarEventsDto(
                    schemaVersion = "1.0",
                    ticker = cleanTicker,
                    dataStatus = "UNAVAILABLE",
                    fetchedAt = formatIsoWibNow()
                )
            }
            calendarEventsCache[cleanTicker] = now to mapped
            mapped
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            cached?.second ?: StockCalendarEventsDto(
                schemaVersion = "1.0",
                ticker = cleanTicker,
                dataStatus = "UNAVAILABLE",
                fetchedAt = formatIsoWibNow()
            )
        }
    }

    /**
     * Maps Yahoo Finance quoteSummary payload (calendarEvents, defaultKeyStatistics, summaryDetail)
     * into backward-compatible [StockCalendarEventsDto] with WIB YYYY-MM-DD dates.
     */
    fun toStockCalendarEventsDto(
        ticker: String,
        summary: YahooQuoteSummaryResult
    ): StockCalendarEventsDto {
        val cleanTicker = ticker.trim().uppercase(Locale.US).removeSuffix(".JK")
        val cal = summary.calendarEvents
        val sd = summary.summaryDetail
        val ks = summary.defaultKeyStatistics

        val exDivDate = formatYahooDateWib(cal?.exDividendDate ?: sd?.exDividendDate)
        val divDate = formatYahooDateWib(cal?.dividendDate ?: sd?.dividendDate)
        val earningsList = cal?.earnings?.earningsDate.orEmpty()
        val earnStart = earningsList.firstOrNull()?.let { formatYahooDateWib(it) }
        val earnEnd = if (earningsList.size >= 2) {
            formatYahooDateWib(earningsList.last())
        } else {
            earnStart
        }

        val lastSplitFactor = ks?.lastSplitFactor?.trim()?.takeIf { it.isNotEmpty() }
        val lastSplitDate = formatYahooDateWib(ks?.lastSplitDate)

        val corporateActions = mutableListOf<StockCorporateActionDto>()
        if (lastSplitFactor != null) {
            val parts = lastSplitFactor.split(":", "/").mapNotNull { it.trim().toDoubleOrNull() }
            val isReverse = parts.size == 2 && parts[0] > 0.0 && parts[1] > 0.0 && parts[0] < parts[1]
            corporateActions += StockCorporateActionDto(
                type = if (isReverse) "REVERSE_SPLIT" else "STOCK_SPLIT",
                title = if (isReverse) "Reverse Split ($lastSplitFactor)" else "Stock Split ($lastSplitFactor)",
                date = lastSplitDate,
                severity = if (isReverse) "HIGH" else "CAUTION"
            )
        }

        val hasAnyDate = exDivDate != null || divDate != null || earnStart != null ||
            lastSplitDate != null || corporateActions.isNotEmpty()
        val dataStatus = when {
            hasAnyDate -> "COMPLETE"
            cal != null -> "PARTIAL"
            else -> "UNAVAILABLE"
        }

        return StockCalendarEventsDto(
            schemaVersion = "1.0",
            ticker = cleanTicker,
            dataStatus = dataStatus,
            exDividendDate = exDivDate,
            dividendDate = divDate,
            earningsDateStart = earnStart,
            earningsDateEnd = earnEnd,
            lastSplitFactor = lastSplitFactor,
            lastSplitDate = lastSplitDate,
            corporateActions = corporateActions,
            fetchedAt = formatIsoWibNow()
        )
    }

    private fun formatYahooDateWib(rawValue: YahooRawValue?): String? {
        if (rawValue == null) return null
        val epochSec = rawValue.raw?.takeIf { it.isFinite() && it > 0.0 }?.toLong()
        if (epochSec != null) {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = jakartaTz }
            return sdf.format(Date(epochSec * 1000L))
        }
        val fmt = rawValue.fmt?.trim().orEmpty()
        if (fmt.length >= 10 && isoDatePrefixRegex.containsMatchIn(fmt)) {
            return fmt.substring(0, 10)
        }
        return null
    }

    private fun formatIsoWibNow(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'+07:00'", Locale.US).apply { timeZone = jakartaTz }
        return sdf.format(Date())
    }
}
