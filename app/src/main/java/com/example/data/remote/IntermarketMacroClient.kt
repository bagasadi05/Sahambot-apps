package com.example.data.remote

import com.example.domain.IntermarketMacroEngine
import com.example.domain.IntermarketMacroSummary
import com.example.domain.RawBar
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Klien Intermarket Macro standalone:
 * Mengambil bar harian 6 bulan untuk 5 indikator makro global (USD/IDR, US 10Y Yield, Emas,
 * Minyak Brent, S&P 500) secara paralel melalui YahooFinanceClient.fetchChartWithFailover
 * dengan batas konkurensi Semaphore(3), cache memori 15 menit, serta fallback per-simbol.
 */
object IntermarketMacroClient {

    private const val CACHE_KEY = "intermarket_macro_6mo_1d"
    private const val RANGE = "6mo"
    private const val INTERVAL = "1d"
    private const val FRESH_TTL_MS = 15 * 60_000L
    private const val STALE_TTL_MS = 6 * 60 * 60_000L

    private val fetchSemaphore = Semaphore(permits = 3)
    private val summaryCache = TtlStaleCache<String, IntermarketMacroSummary>(
        maxEntries = 4,
        freshTtlMs = FRESH_TTL_MS,
        staleTtlMs = STALE_TTL_MS
    )

    suspend fun fetchMacroSummary(forceRefresh: Boolean = false): IntermarketMacroSummary {
        if (!forceRefresh) {
            summaryCache.getFresh(CACHE_KEY)?.let { return it }
        }

        val barsBySymbol = fetchAllSymbolBars()
        if (barsBySymbol.values.all { it.isEmpty() }) {
            summaryCache.getStaleIfAvailable(CACHE_KEY)?.let { return it }
        }

        val summary = IntermarketMacroEngine.analyze(barsBySymbol)
        if (summary.assets.isNotEmpty()) {
            summaryCache.put(CACHE_KEY, summary)
        }
        return summary
    }

    fun clearCache() {
        summaryCache.clear()
    }

    private suspend fun fetchAllSymbolBars(): Map<String, List<RawBar>> = coroutineScope {
        val pairs = IntermarketMacroEngine.TRACKED_SYMBOLS.map { symbol ->
            async(Dispatchers.IO) {
                val bars = fetchSemaphore.withPermit {
                    fetchDailyBarsSafe(symbol)
                }
                symbol to bars
            }
        }.awaitAll()

        val result = LinkedHashMap<String, List<RawBar>>(pairs.size)
        for ((symbol, bars) in pairs) {
            result[symbol] = bars
        }
        result
    }

    private suspend fun fetchDailyBarsSafe(symbol: String): List<RawBar> {
        return try {
            val chart = YahooFinanceClient.fetchChartWithFailover(
                symbol = symbol,
                range = RANGE,
                interval = INTERVAL
            )
            val candles = YahooFinanceMapper.toOhlcvCandles(chart)
            YahooFinanceMapper.toRawBars(candles)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }
}
