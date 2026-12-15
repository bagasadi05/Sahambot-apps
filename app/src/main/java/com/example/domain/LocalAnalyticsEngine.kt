package com.example.domain

import com.example.data.local.TradingProfile
import com.example.data.remote.BacktestSummaryDto
import com.example.data.remote.BandarmologiProxyDto
import com.example.data.remote.CandleDto
import com.example.data.remote.CekDto
import com.example.data.remote.EntryFillOddsDto
import com.example.data.remote.FundamentalDto
import com.example.data.remote.LevelsDto
import com.example.data.remote.MultiTimeframeDto
import com.example.data.remote.PillarScoresDto
import com.example.data.remote.PowerScoreDto
import com.example.data.remote.ProOscillatorsDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class RawBar(
    val timestamp: String,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double,
    val volume: Long
)

data class AnalyzedStockResult(
    val screenerItem: ScreenerItemDto,
    val detailResponse: StockDetailResponse
)

/**
 * Pure Kotlin professional analytics engine for Standalone IDX Swing Trading (1W + 1D):
 * - Technicals: SMA(20/50/200), Bollinger(20,2), RSI14, MACD, ATR14, ADX14(+DI/-DI), Stochastic(14,3,3), OBV
 * - Multi-Timeframe (1W + 1D) & RSI Bullish/Bearish Divergence
 * - Bandarmologi Proxy: VWAP(20/60), CMF20, Up/Down Volume Ratio, Volume Spike, POC 60H
 * - Walk-Forward Historical Backtest with BEI fees (0.15% buy + 0.25% sell) & Peraturan II-A ticks
 * - Integrated with live Yahoo Finance FundamentalDto when available
 */
object LocalAnalyticsEngine {

    private val jakartaTz: TimeZone = TimeZone.getTimeZone("Asia/Jakarta")

    fun sanitizeYahooSeries(
        timestampsSec: List<Long?>?,
        opens: List<Double?>?,
        highs: List<Double?>?,
        lows: List<Double?>?,
        closes: List<Double?>?,
        volumes: List<Long?>?
    ): List<RawBar> {
        if (timestampsSec.isNullOrEmpty() || opens == null || highs == null || lows == null || closes == null) {
            return emptyList()
        }
        val sdf = WibDateFormatters.get("yyyy-MM-dd", jakartaTz)
        val count = minOf(timestampsSec.size, opens.size, highs.size, lows.size, closes.size)
        val byDate = LinkedHashMap<String, RawBar>()

        for (i in 0 until count) {
            val ts = timestampsSec[i] ?: continue
            val o = opens[i]?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val h = highs[i]?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val l = lows[i]?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val c = closes[i]?.takeIf { it.isFinite() && it > 0.0 } ?: continue
            val v = volumes?.getOrNull(i)?.coerceAtLeast(0L) ?: 0L

            val dateStr = sdf.format(Date(ts * 1000L))
            byDate[dateStr] = RawBar(
                timestamp = dateStr,
                open = o,
                high = maxOf(h, o, c),
                low = minOf(l, o, c),
                close = c,
                volume = v
            )
        }
        return byDate.values.sortedBy { it.timestamp }
    }

    internal fun buildRegimeVetoReason(regimeStatus: String): String =
        "Rezim IHSG ${regimeStatus.trim().uppercase(Locale.US).ifEmpty { "DEFENSIVE" }} — tahan beli"

    fun detectIsIntradayBar(lastBarDateIso: String?, nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (lastBarDateIso.isNullOrBlank()) return false
        val sdf = WibDateFormatters.get("yyyy-MM-dd", jakartaTz)
        val todayWib = sdf.format(Date(nowMillis))
        if (lastBarDateIso != todayWib) return false

        val cal = Calendar.getInstance(jakartaTz).apply { timeInMillis = nowMillis }
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        if (dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY) return false

        val minutesOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        // IDX closes 16:00 WIB (+15m settlement/feed buffer = 16:15 WIB = 975 mins)
        return minutesOfDay in (9 * 60) until (16 * 60 + 15)
    }

    fun computeSma(values: List<Double>, period: Int): List<Double?> {
        if (period <= 0) return List(values.size) { null }
        val result = MutableList<Double?>(values.size) { null }
        if (values.size < period) return result
        var sum = 0.0
        var nonFiniteCount = 0
        for (i in values.indices) {
            val v = values[i]
            if (v.isFinite()) {
                sum += v
            } else {
                nonFiniteCount++
            }
            if (i >= period) {
                val exiting = values[i - period]
                if (exiting.isFinite()) {
                    sum -= exiting
                } else {
                    nonFiniteCount--
                    if (nonFiniteCount == 0) {
                        var recomputed = 0.0
                        for (j in (i - period + 1)..i) {
                            recomputed += values[j]
                        }
                        sum = recomputed
                    }
                }
            }
            if (i >= period - 1 && nonFiniteCount == 0 && sum.isFinite()) {
                result[i] = sum / period
            }
        }
        return result
    }

    fun computeEma(values: List<Double>, period: Int): List<Double?> {
        val result = MutableList<Double?>(values.size) { null }
        if (period <= 0 || values.size < period) return result
        val k = 2.0 / (period + 1.0)
        var ema = values.subList(0, period).average()
        result[period - 1] = ema
        for (i in period until values.size) {
            ema = (values[i] - ema) * k + ema
            result[i] = ema
        }
        return result
    }

    data class BollingerSeries(
        val upper: List<Double?>,
        val middle: List<Double?>,
        val lower: List<Double?>
    )

    fun computeBollingerBands(
        closes: List<Double>,
        period: Int = 20,
        multiplier: Double = 2.0
    ): BollingerSeries {
        val upper = MutableList<Double?>(closes.size) { null }
        val middle = computeSma(closes, period)
        val lower = MutableList<Double?>(closes.size) { null }
        if (period <= 1 || closes.size < period) return BollingerSeries(upper, middle, lower)

        for (i in (period - 1) until closes.size) {
            val mean = middle[i] ?: continue
            var sqSum = 0.0
            for (k in (i - period + 1)..i) {
                val d = closes[k] - mean
                sqSum += d * d
            }
            val stdDev = sqrt(sqSum / period.toDouble())
            upper[i] = mean + multiplier * stdDev
            lower[i] = mean - multiplier * stdDev
        }
        return BollingerSeries(upper, middle, lower)
    }

    fun computeRsi14(closes: List<Double>, period: Int = 14): List<Double?> {
        val result = MutableList<Double?>(closes.size) { null }
        if (closes.size <= period) return result

        var gainSum = 0.0
        var lossSum = 0.0
        for (i in 1..period) {
            val diff = closes[i] - closes[i - 1]
            if (diff >= 0.0) gainSum += diff else lossSum += -diff
        }
        var avgGain = gainSum / period
        var avgLoss = lossSum / period
        result[period] = when {
            avgGain <= 1e-12 && avgLoss <= 1e-12 -> 50.0
            avgLoss <= 1e-12 -> 100.0
            else -> 100.0 - (100.0 / (1.0 + avgGain / avgLoss))
        }

        for (i in (period + 1) until closes.size) {
            val diff = closes[i] - closes[i - 1]
            val gain = if (diff > 0.0) diff else 0.0
            val loss = if (diff < 0.0) -diff else 0.0
            avgGain = ((avgGain * (period - 1)) + gain) / period
            avgLoss = ((avgLoss * (period - 1)) + loss) / period
            result[i] = when {
                avgGain <= 1e-12 && avgLoss <= 1e-12 -> 50.0
                avgLoss <= 1e-12 -> 100.0
                else -> 100.0 - (100.0 / (1.0 + avgGain / avgLoss))
            }
        }
        return result
    }

    fun computeAtr14(bars: List<RawBar>, period: Int = 14): List<Double?> {
        val result = MutableList<Double?>(bars.size) { null }
        if (bars.size <= period) return result
        val tr = DoubleArray(bars.size)
        tr[0] = bars[0].high - bars[0].low
        for (i in 1 until bars.size) {
            val prevClose = bars[i - 1].close
            tr[i] = maxOf(
                bars[i].high - bars[i].low,
                abs(bars[i].high - prevClose),
                abs(bars[i].low - prevClose)
            )
        }
        var atr = (1..period).sumOf { tr[it] } / period
        result[period] = atr
        for (i in (period + 1) until bars.size) {
            atr = ((atr * (period - 1)) + tr[i]) / period
            result[i] = atr
        }
        return result
    }

    data class AdxSeries(
        val adx: List<Double?>,
        val plusDi: List<Double?>,
        val minusDi: List<Double?>
    )

    fun computeAdx14(bars: List<RawBar>, period: Int = 14): AdxSeries {
        val n = bars.size
        val adxList = MutableList<Double?>(n) { null }
        val plusDiList = MutableList<Double?>(n) { null }
        val minusDiList = MutableList<Double?>(n) { null }
        if (n <= period * 2) return AdxSeries(adxList, plusDiList, minusDiList)

        val tr = DoubleArray(n)
        val plusDm = DoubleArray(n)
        val minusDm = DoubleArray(n)

        for (i in 1 until n) {
            val prev = bars[i - 1]
            val curr = bars[i]
            val upMove = curr.high - prev.high
            val downMove = prev.low - curr.low
            plusDm[i] = if (upMove > downMove && upMove > 0.0) upMove else 0.0
            minusDm[i] = if (downMove > upMove && downMove > 0.0) downMove else 0.0
            tr[i] = maxOf(
                curr.high - curr.low,
                abs(curr.high - prev.close),
                abs(curr.low - prev.close)
            )
        }

        var smTr = (1..period).sumOf { tr[it] }
        var smPlusDm = (1..period).sumOf { plusDm[it] }
        var smMinusDm = (1..period).sumOf { minusDm[it] }

        val dxValues = DoubleArray(n) { Double.NaN }
        for (i in period until n) {
            if (i > period) {
                smTr = smTr - (smTr / period) + tr[i]
                smPlusDm = smPlusDm - (smPlusDm / period) + plusDm[i]
                smMinusDm = smMinusDm - (smMinusDm / period) + minusDm[i]
            }
            if (smTr > 1e-9) {
                val pDi = (smPlusDm / smTr) * 100.0
                val mDi = (smMinusDm / smTr) * 100.0
                plusDiList[i] = pDi
                minusDiList[i] = mDi
                val sumDi = pDi + mDi
                dxValues[i] = if (sumDi > 1e-9) (abs(pDi - mDi) / sumDi) * 100.0 else 0.0
            } else {
                plusDiList[i] = 0.0
                minusDiList[i] = 0.0
                dxValues[i] = 0.0
            }
        }

        val firstAdxIdx = period * 2 - 1
        if (firstAdxIdx < n) {
            var adx = (period..firstAdxIdx).sumOf { dxValues[it] } / period
            adxList[firstAdxIdx] = adx
            for (i in (firstAdxIdx + 1) until n) {
                adx = ((adx * (period - 1)) + dxValues[i]) / period
                adxList[i] = adx
            }
        }
        return AdxSeries(adxList, plusDiList, minusDiList)
    }

    data class StochasticSeries(
        val k: List<Double?>,
        val d: List<Double?>
    )

    fun computeStochastic(
        bars: List<RawBar>,
        kPeriod: Int = 14,
        smoothK: Int = 3,
        smoothD: Int = 3
    ): StochasticSeries {
        val n = bars.size
        val rawK = MutableList<Double?>(n) { null }
        if (n < kPeriod) return StochasticSeries(List(n) { null }, List(n) { null })

        for (i in (kPeriod - 1) until n) {
            var lowest = Double.POSITIVE_INFINITY
            var highest = Double.NEGATIVE_INFINITY
            for (j in (i - kPeriod + 1)..i) {
                if (bars[j].low < lowest) lowest = bars[j].low
                if (bars[j].high > highest) highest = bars[j].high
            }
            val span = highest - lowest
            rawK[i] = if (span > 1e-9) {
                ((bars[i].close - lowest) / span).coerceIn(0.0, 1.0) * 100.0
            } else 50.0
        }

        val slowK = smoothNullableSma(rawK, smoothK)
        val slowD = smoothNullableSma(slowK, smoothD)
        return StochasticSeries(slowK, slowD)
    }

    private fun smoothNullableSma(values: List<Double?>, period: Int): List<Double?> {
        val out = MutableList<Double?>(values.size) { null }
        if (period <= 0) return out
        val validVals = mutableListOf<Double>()
        val validIndices = mutableListOf<Int>()
        values.forEachIndexed { idx, v ->
            if (v != null && v.isFinite()) {
                validVals.add(v)
                validIndices.add(idx)
            }
        }
        val sma = computeSma(validVals, period)
        for (i in validIndices.indices) {
            out[validIndices[i]] = sma[i]
        }
        return out
    }

    fun computeObv(bars: List<RawBar>): List<Double> {
        if (bars.isEmpty()) return emptyList()
        val obv = MutableList(bars.size) { 0.0 }
        obv[0] = bars[0].volume.toDouble()
        for (i in 1 until bars.size) {
            obv[i] = when {
                bars[i].close > bars[i - 1].close -> obv[i - 1] + bars[i].volume.toDouble()
                bars[i].close < bars[i - 1].close -> obv[i - 1] - bars[i].volume.toDouble()
                else -> obv[i - 1]
            }
        }
        return obv
    }

    fun computeRollingVwap(bars: List<RawBar>, period: Int = 20): List<Double?> {
        val out = MutableList<Double?>(bars.size) { null }
        if (bars.isEmpty() || period <= 0) return out
        for (i in bars.indices) {
            val start = max(0, i - period + 1)
            var pvSum = 0.0
            var volSum = 0.0
            for (k in start..i) {
                val b = bars[k]
                val typical = (b.high + b.low + b.close) / 3.0
                val vol = b.volume.toDouble().coerceAtLeast(0.0)
                pvSum += typical * vol
                volSum += vol
            }
            if (volSum > 0.0 && i >= min(period - 1, bars.lastIndex)) {
                out[i] = pvSum / volSum
            }
        }
        return out
    }

    fun computeCmf(bars: List<RawBar>, period: Int = 20): List<Double?> {
        val out = MutableList<Double?>(bars.size) { null }
        if (bars.size < period || period <= 0) return out
        val mfv = DoubleArray(bars.size)
        for (i in bars.indices) {
            val b = bars[i]
            val hl = b.high - b.low
            val mfm = if (hl > 1e-9) ((b.close - b.low) - (b.high - b.close)) / hl else 0.0
            mfv[i] = mfm * b.volume.toDouble()
        }
        for (i in (period - 1) until bars.size) {
            var sumMfv = 0.0
            var sumVol = 0.0
            for (k in (i - period + 1)..i) {
                sumMfv += mfv[k]
                sumVol += bars[k].volume.toDouble()
            }
            out[i] = if (sumVol > 0.0) (sumMfv / sumVol).coerceIn(-1.0, 1.0) else 0.0
        }
        return out
    }

    data class MacdSeries(
        val macd: List<Double?>,
        val signal: List<Double?>,
        val hist: List<Double?>
    )

    fun computeMacd(closes: List<Double>): MacdSeries {
        val ema12 = computeEma(closes, 12)
        val ema26 = computeEma(closes, 26)
        val macdLine = MutableList<Double?>(closes.size) { null }
        val validMacdValues = mutableListOf<Double>()
        val validMacdIndices = mutableListOf<Int>()

        for (i in closes.indices) {
            val e12 = ema12[i]
            val e26 = ema26[i]
            if (e12 != null && e26 != null) {
                val m = e12 - e26
                macdLine[i] = m
                validMacdValues.add(m)
                validMacdIndices.add(i)
            }
        }

        val signalLine = MutableList<Double?>(closes.size) { null }
        val histLine = MutableList<Double?>(closes.size) { null }
        val signalRaw = computeEma(validMacdValues, 9)
        for (j in validMacdIndices.indices) {
            val origIdx = validMacdIndices[j]
            val sig = signalRaw[j]
            if (sig != null) {
                signalLine[origIdx] = sig
                histLine[origIdx] = validMacdValues[j] - sig
            }
        }
        return MacdSeries(macdLine, signalLine, histLine)
    }

    fun computePoc60d(bars: List<RawBar>, bins: Int = 24): Double? {
        if (bars.isEmpty()) return null
        val window = if (bars.size > 60) bars.takeLast(60) else bars
        val minLow = window.minOf { it.low }
        val maxHigh = window.maxOf { it.high }
        if (maxHigh <= minLow) return BeiPricing.roundToBeiFraction(window.last().close)

        val step = (maxHigh - minLow) / bins
        val binVolumes = DoubleArray(bins)
        window.forEach { bar ->
            val typical = (bar.high + bar.low + bar.close) / 3.0
            val idx = ((typical - minLow) / step).toInt().coerceIn(0, bins - 1)
            binVolumes[idx] += bar.volume.toDouble()
        }
        val maxIdx = binVolumes.indices.maxByOrNull { binVolumes[it] } ?: 0
        val pocRaw = minLow + (maxIdx + 0.5) * step
        return BeiPricing.roundToBeiFraction(pocRaw)
    }

    /**
     * Resamples chronological daily bars into ISO weekly (Mon-Fri WIB) OHLCV bars for 1W multi-timeframe validation.
     */
    fun resampleWeeklyBars(dailyBars: List<RawBar>): List<RawBar> {
        if (dailyBars.isEmpty()) return emptyList()
        val cal = Calendar.getInstance(jakartaTz).apply {
            firstDayOfWeek = Calendar.MONDAY
            minimalDaysInFirstWeek = 4
        }
        val grouped = LinkedHashMap<String, MutableList<RawBar>>()
        for (bar in dailyBars) {
            val datePrefix = bar.timestamp.take(10)
            val parts = datePrefix.split("-")
            val weekKey = if (parts.size == 3) {
                val y = parts[0].toIntOrNull()
                val m = parts[1].toIntOrNull()
                val d = parts[2].toIntOrNull()
                if (y != null && m != null && d != null) {
                    cal.set(y, (m - 1).coerceIn(0, 11), d.coerceIn(1, 31), 12, 0, 0)
                    val wy = cal.get(Calendar.YEAR)
                    val wk = cal.get(Calendar.WEEK_OF_YEAR)
                    // Handle December dates falling into ISO week 1 of next year or Jan into week 52/53
                    val adjustedYear = when {
                        m == 12 && wk == 1 -> wy + 1
                        m == 1 && wk >= 52 -> wy - 1
                        else -> wy
                    }
                    "$adjustedYear-W$wk"
                } else bar.timestamp
            } else bar.timestamp

            grouped.getOrPut(weekKey) { mutableListOf() }.add(bar)
        }

        return grouped.values.map { group ->
            RawBar(
                timestamp = group.last().timestamp,
                open = group.first().open,
                high = group.maxOf { it.high },
                low = group.minOf { it.low },
                close = group.last().close,
                volume = group.sumOf { it.volume }
            )
        }
    }

    /**
     * Builds weekly CandleDto list from daily bars for 1W chart display without affecting 1D quantitative scoring.
     */
    fun buildWeeklyChartCandles(dailyBars: List<RawBar>): List<CandleDto> {
        val weeklyBars = resampleWeeklyBars(dailyBars)
        if (weeklyBars.isEmpty()) return emptyList()
        val closes = weeklyBars.map { it.close }
        val sma20 = computeSma(closes, 20)
        val sma50 = computeSma(closes, 50)
        val sma200 = computeSma(closes, 200)
        val bollinger = computeBollingerBands(closes, 20, 2.0)
        val rsi14 = computeRsi14(closes, 14)
        val macdSeries = computeMacd(closes)
        val adxSeries = computeAdx14(weeklyBars, 14)
        val stochSeries = computeStochastic(weeklyBars, 14, 3, 3)
        val obvSeries = computeObv(weeklyBars)
        val vwap20 = computeRollingVwap(weeklyBars, 20)

        return weeklyBars.mapIndexed { idx, bar ->
            CandleDto(
                timestamp = bar.timestamp,
                open = bar.open,
                high = bar.high,
                low = bar.low,
                close = bar.close,
                volume = bar.volume,
                sma20 = sma20[idx],
                sma50 = sma50[idx],
                sma200 = sma200[idx],
                rsi14 = rsi14[idx],
                macd = macdSeries.macd[idx],
                macdSignal = macdSeries.signal[idx],
                macdHist = macdSeries.hist[idx],
                bbUpper = bollinger.upper[idx],
                bbMiddle = bollinger.middle[idx],
                bbLower = bollinger.lower[idx],
                vwap20 = vwap20[idx],
                stochK = stochSeries.k[idx],
                stochD = stochSeries.d[idx],
                adx14 = adxSeries.adx[idx],
                plusDi14 = adxSeries.plusDi[idx],
                minusDi14 = adxSeries.minusDi[idx],
                obv = obvSeries[idx]
            )
        }
    }

    fun detectCandlePattern(bars: List<RawBar>, volRatio: Double): Pair<String?, String?> {
        if (bars.size < 3) return null to null
        val curr = bars.last()
        val prev = bars[bars.lastIndex - 1]
        val range = (curr.high - curr.low).coerceAtLeast(1e-6)
        val body = abs(curr.close - curr.open)
        val prevBody = abs(prev.close - prev.open)
        val upperWick = curr.high - max(curr.open, curr.close)
        val lowerWick = min(curr.open, curr.close) - curr.low

        // 1. Breakout Volume (20D high break with >= 1.5x volume)
        if (bars.size >= 21) {
            val prev20High = bars.subList(bars.size - 21, bars.size - 1).maxOf { it.high }
            if (curr.close > prev20High && curr.close > curr.open && volRatio >= 1.5) {
                return "Breakout Volume" to "BULLISH"
            }
        }

        // 2. Bullish / Bearish Engulfing
        val prevBearish = prev.close < prev.open
        val prevBullish = prev.close > prev.open
        val currBullish = curr.close > curr.open
        val currBearish = curr.close < curr.open
        if (prevBearish && currBullish && prevBody > 0.0 &&
            curr.open <= prev.close * 1.002 && curr.close >= prev.open && body >= prevBody * 1.05
        ) {
            return "Bullish Engulfing" to "BULLISH"
        }
        if (prevBullish && currBearish && prevBody > 0.0 &&
            curr.open >= prev.close * 0.998 && curr.close <= prev.open && body >= prevBody * 1.05
        ) {
            return "Bearish Engulfing" to "BEARISH"
        }

        // 3. Hammer / Pin Bar (bullish rejection)
        if (body > 0.0 && lowerWick >= body * 2.0 && upperWick <= body * 0.5 && (curr.close - curr.low) / range >= 0.6) {
            return "Hammer / Pin Bar" to "BULLISH"
        }

        // 4. Shooting Star (bearish rejection)
        if (body > 0.0 && upperWick >= body * 2.0 && lowerWick <= body * 0.5 && (curr.high - curr.close) / range >= 0.6) {
            return "Shooting Star" to "BEARISH"
        }

        return null to null
    }

    fun detectBollingerSqueeze(bollinger: BollingerSeries): Boolean {
        val widths = bollinger.upper.indices.mapNotNull { i ->
            val u = bollinger.upper[i]
            val m = bollinger.middle[i]
            val l = bollinger.lower[i]
            if (u != null && m != null && l != null && m > 0.0) ((u - l) / m) * 100.0 else null
        }
        if (widths.size < 20) return false
        val window = widths.takeLast(60)
        val current = window.last()
        val minWidth = window.minOrNull() ?: return false
        val maxWidth = window.maxOrNull() ?: return false
        val span = maxWidth - minWidth
        val percentilePos = if (span > 1e-6) (current - minWidth) / span else 1.0
        return current <= 6.5 || percentilePos <= 0.15
    }

    fun computeChandelierExit(bars: List<RawBar>, atr14: Double, period: Int = 22, multiplier: Double = 3.0): Double? {
        if (bars.isEmpty() || !atr14.isFinite() || atr14 <= 0.0) return null
        val window = if (bars.size > period) bars.takeLast(period) else bars
        val highestHigh = window.maxOf { it.high }
        val rawStop = highestHigh - (multiplier * atr14)
        if (rawStop <= 0.0) return null
        return BeiPricing.roundToBeiFraction(rawStop, BeiRoundingMode.FLOOR)
    }

    fun detectRsiDivergence(
        bars: List<RawBar>,
        rsi14: List<Double?>,
        lookback: Int = 50
    ): Pair<String, String?> {
        if (bars.size < 25 || rsi14.size != bars.size) return "NONE" to null
        val start = max(2, bars.size - lookback)
        val end = bars.lastIndex - 2
        if (end <= start) return "NONE" to null

        val pivotLows = mutableListOf<Int>()
        val pivotHighs = mutableListOf<Int>()
        for (i in start..end) {
            if (rsi14[i] == null) continue
            // 2-bar pivot confirmation on both sides to eliminate single-candle noise
            val isPivotLow = bars[i].low < bars[i - 1].low &&
                bars[i].low <= bars[i - 2].low &&
                bars[i].low < bars[i + 1].low &&
                bars[i].low <= bars[i + 2].low
            if (isPivotLow) pivotLows.add(i)

            val isPivotHigh = bars[i].high > bars[i - 1].high &&
                bars[i].high >= bars[i - 2].high &&
                bars[i].high > bars[i + 1].high &&
                bars[i].high >= bars[i + 2].high
            if (isPivotHigh) pivotHighs.add(i)
        }

        // Check Bullish Divergence first if recent
        if (pivotLows.size >= 2) {
            val idx1 = pivotLows[pivotLows.size - 2]
            val idx2 = pivotLows[pivotLows.size - 1]
            val rsi1 = rsi14[idx1]
            val rsi2 = rsi14[idx2]
            if (idx2 - idx1 >= 4 && rsi1 != null && rsi2 != null) {
                val lowerPriceLow = bars[idx2].low < bars[idx1].low * 0.995
                val higherRsiLow = rsi2 > rsi1 + 2.0 && rsi1 < 48.0
                if (lowerPriceLow && higherRsiLow && (bars.lastIndex - idx2) <= 14) {
                    return "BULLISH_DIVERGENCE" to
                        "Bullish RSI Divergence (${bars[idx1].timestamp} -> ${bars[idx2].timestamp}: harga lower-low, RSI naik ${String.format(Locale.US, "%.1f -> %.1f", rsi1, rsi2)})"
                }
            }
        }

        // Check Bearish Divergence
        if (pivotHighs.size >= 2) {
            val idx1 = pivotHighs[pivotHighs.size - 2]
            val idx2 = pivotHighs[pivotHighs.size - 1]
            val rsi1 = rsi14[idx1]
            val rsi2 = rsi14[idx2]
            if (idx2 - idx1 >= 4 && rsi1 != null && rsi2 != null) {
                val higherPriceHigh = bars[idx2].high > bars[idx1].high * 1.005
                val lowerRsiHigh = rsi2 < rsi1 - 2.0 && rsi1 > 55.0
                if (higherPriceHigh && lowerRsiHigh && (bars.lastIndex - idx2) <= 14) {
                    return "BEARISH_DIVERGENCE" to
                        "Bearish RSI Divergence (${bars[idx1].timestamp} -> ${bars[idx2].timestamp}: harga higher-high, RSI turun ${String.format(Locale.US, "%.1f -> %.1f", rsi1, rsi2)})"
                }
            }
        }

        return "NONE" to null
    }

    fun analyzeMultiTimeframeAndDivergence(
        dailyBars: List<RawBar>,
        dailySma20: List<Double?>,
        dailySma50: List<Double?>,
        dailyRsi14: List<Double?>
    ): MultiTimeframeDto {
        if (dailyBars.isEmpty()) {
            return MultiTimeframeDto(
                weeklyTrend = "SIDEWAYS",
                weeklyRsi14 = null,
                weeklyMacdHist = null,
                dailyTrend = "SIDEWAYS",
                alignment = "SIDEWAYS_MIXED",
                alignmentLabel = "Data histori belum tersedia",
                divergence = "NONE",
                divergenceNote = null
            )
        }
        val weeklyBars = resampleWeeklyBars(dailyBars)
        val wCloses = weeklyBars.map { it.close }
        val wSma10 = computeSma(wCloses, 10)
        val wSma20 = computeSma(wCloses, 20)
        val wRsi14 = computeRsi14(wCloses, 14)
        val wMacd = computeMacd(wCloses)

        val wLastClose = wCloses.lastOrNull() ?: dailyBars.last().close
        val wLastSma10 = wSma10.lastOrNull()
        val wLastSma20 = wSma20.lastOrNull()
        val wLastRsi = wRsi14.lastOrNull()
        val wLastMacdHist = wMacd.hist.lastOrNull()

        val weeklyTrend = when {
            wLastSma10 != null && wLastClose >= wLastSma10 && (wLastSma20 == null || wLastSma10 >= wLastSma20 * 0.99) -> "BULLISH"
            wLastSma10 != null && wLastClose < wLastSma10 && (wLastSma20 == null || wLastClose < wLastSma20) -> "BEARISH"
            else -> "SIDEWAYS"
        }

        val dLastClose = dailyBars.last().close
        val dLastSma20 = dailySma20.lastOrNull()
        val dLastSma50 = dailySma50.lastOrNull()
        val dailyTrend = when {
            dLastSma20 != null && dLastClose >= dLastSma20 && (dLastSma50 == null || dLastClose >= dLastSma50) -> "BULLISH"
            dLastSma20 != null && dLastClose < dLastSma20 && (dLastSma50 == null || dLastClose < dLastSma50) -> "BEARISH"
            else -> "SIDEWAYS"
        }

        val (alignment, alignmentLabel) = when {
            weeklyTrend == "BULLISH" && dailyTrend == "BULLISH" ->
                "BULLISH_ALIGNED" to "1W & 1D Searah Naik (Swing High-Conviction)"
            weeklyTrend == "BULLISH" ->
                "PULLBACK_UPTREND" to "1W Uptrend, 1D Pullback/Konsolidasi"
            weeklyTrend == "BEARISH" && dailyTrend == "BULLISH" ->
                "COUNTER_TREND" to "1D Rebound Melawan Downtrend Mingguan (1W)"
            weeklyTrend == "BEARISH" && dailyTrend == "BEARISH" ->
                "BEARISH_ALIGNED" to "1W & 1D Searah Turun (Hindari Swing Buy)"
            else ->
                "SIDEWAYS_MIXED" to "Konsolidasi / Transisi 1W + 1D"
        }

        val (divergence, divNote) = detectRsiDivergence(dailyBars, dailyRsi14)

        return MultiTimeframeDto(
            weeklyTrend = weeklyTrend,
            weeklyRsi14 = wLastRsi,
            weeklyMacdHist = wLastMacdHist,
            dailyTrend = dailyTrend,
            alignment = alignment,
            alignmentLabel = alignmentLabel,
            divergence = divergence,
            divergenceNote = divNote
        )
    }

    fun analyzeBandarmologiProxy(
        bars: List<RawBar>,
        vwap20: List<Double?>,
        vwap60: List<Double?>,
        cmf20: List<Double?>,
        obv: List<Double>
    ): BandarmologiProxyDto {
        if (bars.isEmpty()) {
            return BandarmologiProxyDto(
                phase = "NETRAL",
                vwap20 = null,
                vwap60 = null,
                priceVsVwapPct = null,
                cmf20 = null,
                volumeSpikeRatio = 0.0,
                upDownVolRatio = 1.0,
                obvTrend = "DATAR",
                summaryNote = "Data histori volume belum tersedia"
            )
        }
        val lastBar = bars.last()
        val lastVwap20 = vwap20.lastOrNull()
        val lastVwap60 = vwap60.lastOrNull()
        val lastCmf20 = cmf20.lastOrNull()

        val recent20 = if (bars.size > 20) bars.takeLast(20) else bars
        val avgVol20 = recent20.map { it.volume.toDouble() }.average().coerceAtLeast(1.0)
        val spikeRatio = lastBar.volume.toDouble() / avgVol20

        var upVol = 0.0
        var downVol = 0.0
        recent20.forEach { b ->
            if (b.close >= b.open) upVol += b.volume.toDouble() else downVol += b.volume.toDouble()
        }
        val upDownVolRatio = when {
            downVol > 0.0 -> upVol / downVol
            upVol > 0.0 -> 2.5
            else -> 1.0
        }

        val obvSma20 = computeSma(obv, 20).lastOrNull()
        val obvLast = obv.lastOrNull() ?: 0.0
        val obvTrend = when {
            obvSma20 == null || abs(obvSma20) < 1e-6 -> "DATAR"
            else -> {
                val band = abs(obvSma20) * 0.01
                when {
                    obvLast > obvSma20 + band -> "NAIK"
                    obvLast < obvSma20 - band -> "TURUN"
                    else -> "DATAR"
                }
            }
        }

        val priceVsVwapPct = if (lastVwap20 != null && lastVwap20 > 0.0) {
            ((lastBar.close - lastVwap20) / lastVwap20) * 100.0
        } else null

        var accScore = 0
        if (lastCmf20 != null) {
            if (lastCmf20 >= 0.06) accScore += 2
            else if (lastCmf20 <= -0.06) accScore -= 2
        }
        if (lastVwap20 != null) {
            if (lastBar.close >= lastVwap20) accScore += 1 else accScore -= 1
        }
        if (upDownVolRatio >= 1.2) accScore += 1 else if (upDownVolRatio <= 0.85) accScore -= 1
        if (obvTrend == "NAIK") accScore += 1 else if (obvTrend == "TURUN") accScore -= 1

        val phase = when {
            accScore >= 2 -> "AKUMULASI"
            accScore <= -2 -> "DISTRIBUSI"
            else -> "NETRAL"
        }

        val note = when (phase) {
            "AKUMULASI" -> "Aliran dana & volume beli mendominasi di atas VWAP 20H"
            "DISTRIBUSI" -> "Tekanan distribusi terlihat (CMF negatif / di bawah VWAP 20H)"
            else -> "Arus volume seimbang antara akumulasi dan distribusi"
        }

        return BandarmologiProxyDto(
            phase = phase,
            vwap20 = lastVwap20?.let { BeiPricing.roundToBeiFraction(it) },
            vwap60 = lastVwap60?.let { BeiPricing.roundToBeiFraction(it) },
            priceVsVwapPct = priceVsVwapPct,
            cmf20 = lastCmf20,
            volumeSpikeRatio = spikeRatio,
            upDownVolRatio = upDownVolRatio,
            obvTrend = obvTrend,
            summaryNote = note
        )
    }

    data class SimulatedBacktestTrade(
        val entryDate: String,
        val exitDate: String,
        val entryPrice: Double,
        val stopLossPrice: Double,
        val takeProfitPrice: Double,
        val exitPrice: Double,
        val exitReason: String,
        val holdingDays: Int,
        val netReturnPct: Double,
        val isWin: Boolean
    )

    data class DetailedBacktestSimulationResult(
        val summary: BacktestSummaryDto,
        val trades: List<SimulatedBacktestTrade>
    )

    /**
     * Walk-forward historical backtest on device without look-ahead bias,
     * applying Peraturan II-A BEI tick rounding and 0.15% buy + 0.25% sell transaction fees.
     */
    fun runWalkForwardBacktest(
        bars: List<RawBar>,
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): BacktestSummaryDto = runDetailedWalkForwardBacktest(bars, tradingProfile).summary

    fun runDetailedWalkForwardBacktest(
        bars: List<RawBar>,
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): DetailedBacktestSimulationResult {
        if (bars.size < 75) {
            return DetailedBacktestSimulationResult(
                summary = BacktestSummaryDto(
                    sampleDays = bars.size,
                    strategyNote = "Minimal 75 hari bursa untuk simulasi backtest ${tradingProfile.label}"
                ),
                trades = emptyList()
            )
        }
        val closes = bars.map { it.close }
        val sma20 = computeSma(closes, 20)
        val sma50 = computeSma(closes, 50)
        val sma200 = computeSma(closes, 200)
        val rsi14 = computeRsi14(closes, 14)
        val atr14 = computeAtr14(bars, 14)
        val macd = computeMacd(closes)
        val adx = computeAdx14(bars, 14)
        val volSma20 = computeSma(bars.map { it.volume.toDouble() }, 20)

        val slAtrMult = when (tradingProfile) {
            TradingProfile.DEFENSIVE -> 1.0
            TradingProfile.SWING -> 1.0
            TradingProfile.AGGRESSIVE -> 0.9
        }
        val tpAtrMult = when (tradingProfile) {
            TradingProfile.DEFENSIVE -> 1.8
            TradingProfile.SWING -> 1.5
            TradingProfile.AGGRESSIVE -> 1.3
        }
        val maxHorizon = when (tradingProfile) {
            TradingProfile.DEFENSIVE -> 20
            TradingProfile.SWING -> 15
            TradingProfile.AGGRESSIVE -> 10
        }

        var wins = 0
        var losses = 0
        var grossWinPct = 0.0
        var grossLossPct = 0.0
        val tradeReturns = mutableListOf<Double>()
        val trades = mutableListOf<SimulatedBacktestTrade>()

        var equity = 1.0
        var peakEquity = 1.0
        var maxDrawdownPct = 0.0

        var i = 50
        while (i < bars.size - 2) {
            val c = closes[i]
            val s20 = sma20[i]
            val s50 = sma50[i]
            val s200 = sma200[i]
            val r = rsi14[i]
            val atr = atr14[i]
            val mHist = macd.hist[i]
            val adxVal = adx.adx[i]
            val pDi = adx.plusDi[i]
            val mDi = adx.minusDi[i]
            val vAvg = volSma20[i]
            val volRatio = if (vAvg != null && vAvg > 0.0) bars[i].volume.toDouble() / vAvg else 1.0

            val entryTriggered = when (tradingProfile) {
                TradingProfile.DEFENSIVE -> {
                    val trendOk = s20 != null && s50 != null && c >= s20 && c >= s50 && (s200 == null || c >= s200)
                    val momOk = r != null && r in 42.0..70.0 &&
                        (mHist != null && mHist > 0.0) &&
                        (adxVal != null && adxVal >= 18.0 && pDi != null && mDi != null && pDi > mDi)
                    trendOk && momOk
                }
                TradingProfile.SWING -> {
                    val trendOk = s20 != null && c >= s20 && (s50 == null || c >= s50 * 0.98)
                    val momOk = r != null && r in 40.0..74.0 &&
                        ((mHist != null && mHist > 0.0) || (adxVal != null && adxVal >= 18.0 && pDi != null && mDi != null && pDi > mDi))
                    trendOk && momOk
                }
                TradingProfile.AGGRESSIVE -> {
                    val trendOk = s20 != null && c >= s20 * 0.99
                    val momOk = r != null && r in 44.0..78.0 &&
                        ((mHist != null && mHist > 0.0) || volRatio >= 1.35)
                    trendOk && momOk
                }
            }

            if (entryTriggered && atr != null && atr > 0.0) {
                val entryIdx = i + 1
                val entryPrice = BeiPricing.roundToBeiFraction(bars[entryIdx].open, BeiRoundingMode.NEAREST)
                if (entryPrice > 0.0) {
                    val sl = BeiPricing.roundToBeiFraction(
                        (entryPrice - slAtrMult * atr).coerceAtLeast(entryPrice * 0.85),
                        BeiRoundingMode.FLOOR
                    )
                    val tp1 = BeiPricing.roundToBeiFraction(entryPrice + tpAtrMult * atr, BeiRoundingMode.CEIL)

                    var exitIdx = min(i + maxHorizon, bars.lastIndex)
                    var exitPrice = bars[exitIdx].close
                    var exitReason = "HORIZON"

                    for (j in entryIdx..exitIdx) {
                        val b = bars[j]
                        if (b.low <= sl) {
                            exitPrice = min(b.open, sl)
                            exitIdx = j
                            exitReason = "SL"
                            break
                        } else if (b.high >= tp1) {
                            exitPrice = max(b.open, tp1)
                            exitIdx = j
                            exitReason = "TP1"
                            break
                        }
                    }

                    val buyCost = entryPrice * (1.0 + BeiPricing.BUY_FEE_RATE)
                    val sellProceeds = exitPrice * (1.0 - BeiPricing.SELL_FEE_RATE)
                    val netRetPct = ((sellProceeds - buyCost) / buyCost) * 100.0
                    val isWin = netRetPct > 0.0

                    tradeReturns.add(netRetPct)
                    trades.add(
                        SimulatedBacktestTrade(
                            entryDate = bars[entryIdx].timestamp,
                            exitDate = bars[exitIdx].timestamp,
                            entryPrice = entryPrice,
                            stopLossPrice = sl,
                            takeProfitPrice = tp1,
                            exitPrice = BeiPricing.roundToBeiFraction(exitPrice, BeiRoundingMode.NEAREST),
                            exitReason = exitReason,
                            holdingDays = (exitIdx - entryIdx + 1).coerceAtLeast(1),
                            netReturnPct = netRetPct,
                            isWin = isWin
                        )
                    )

                    if (isWin) {
                        wins++
                        grossWinPct += netRetPct
                    } else {
                        losses++
                        grossLossPct += abs(netRetPct)
                    }

                    equity *= (1.0 + netRetPct / 100.0)
                    if (equity > peakEquity) peakEquity = equity
                    val dd = ((peakEquity - equity) / peakEquity) * 100.0
                    if (dd > maxDrawdownPct) maxDrawdownPct = dd

                    i = exitIdx + 1
                    continue
                }
            }
            i++
        }

        val totalTrades = tradeReturns.size
        val winRatePct = if (totalTrades > 0) (wins.toDouble() / totalTrades) * 100.0 else null
        val profitFactor = when {
            totalTrades == 0 -> null
            grossLossPct <= 1e-6 -> if (grossWinPct > 0.0) 9.99 else 0.0
            else -> (grossWinPct / grossLossPct).coerceAtMost(9.99)
        }
        val avgReturn = if (totalTrades > 0) tradeReturns.average() else null
        val cumReturn = if (totalTrades > 0) (equity - 1.0) * 100.0 else null
        val expectancyPct = if (totalTrades > 0) {
            val avgWin = if (wins > 0) grossWinPct / wins else 0.0
            val avgLoss = if (losses > 0) grossLossPct / losses else 0.0
            ((wins.toDouble() / totalTrades) * avgWin) - ((losses.toDouble() / totalTrades) * avgLoss)
        } else null

        val note = if (totalTrades == 0) {
            "Tidak ada setup ${tradingProfile.label} valid pada rentang historis ini"
        } else {
            "Walk-forward ${tradingProfile.label} ${bars.size}H (TP1 ${tpAtrMult}×ATR / SL ${slAtrMult}×ATR / maks ${maxHorizon}H, net fee BEI 0.40%)"
        }

        val summary = BacktestSummaryDto(
            totalTrades = totalTrades,
            wins = wins,
            losses = losses,
            winRatePct = winRatePct,
            profitFactor = profitFactor,
            avgReturnNetPct = avgReturn,
            cumulativeReturnPct = cumReturn,
            maxDrawdownPct = if (totalTrades > 0) maxDrawdownPct else null,
            expectancyPct = expectancyPct,
            sampleDays = bars.size,
            strategyNote = note
        )
        return DetailedBacktestSimulationResult(summary = summary, trades = trades)
    }

    fun analyzeRegime(ihsgBars: List<RawBar>): RegimeResponse {
        if (ihsgBars.isEmpty()) {
            return RegimeResponse(
                status = "DEFENSIVE",
                label = "Data IHSG belum tersedia",
                exposureScale = 0.5,
                reason = "Data IHSG tidak tersedia — mode defensif diterapkan"
            )
        }
        val closes = ihsgBars.map { it.close }
        val sma50 = computeSma(closes, 50).lastOrNull()
        val sma200 = computeSma(closes, 200).lastOrNull()
        val lastClose = closes.last()
        val gapPct = if (sma50 != null && sma50 > 0.0) {
            ((((lastClose - sma50) / sma50) * 100.0) * 100.0).roundToInt() / 100.0
        } else null

        // LIVE_EVAL_V1.1: 20-day annualized volatility % (population variance over last 20 daily returns)
        var vol20Pct: Double? = null
        if (closes.size >= 21) {
            val rets = mutableListOf<Double>()
            for (i in (closes.size - 20) until closes.size) {
                val prev = closes[i - 1]
                if (prev > 0.0) rets.add((closes[i] - prev) / prev)
            }
            if (rets.isNotEmpty()) {
                val meanR = rets.average()
                val varR = rets.sumOf { (it - meanR) * (it - meanR) } / rets.size.toDouble()
                val rawVol = sqrt(varR) * sqrt(252.0) * 100.0
                if (rawVol.isFinite()) {
                    vol20Pct = (rawVol * 100.0).roundToInt() / 100.0
                }
            }
        }

        var status: String
        var label: String
        var scale: Double
        var reason: String

        if (sma50 != null && sma200 != null) {
            if (lastClose > sma50 && sma50 > sma200) {
                status = "BULLISH"
                label = "Pasar Aman"
                scale = 1.0
                reason = "IHSG tren naik (di atas SMA50 & SMA200)."
            } else if (lastClose < sma50 && sma50 < sma200) {
                status = "BEARISH"
                label = "Pasar Turun"
                scale = 0.35
                reason = "IHSG tren turun — batasi belanja saham."
            } else {
                status = "NEUTRAL"
                label = "Hati-hati"
                scale = 0.65
                reason = "IHSG fase transisi — pilih selektif."
            }
        } else if (sma50 != null) {
            if (lastClose >= sma50) {
                status = "BULLISH"
                label = "Pasar Aman"
                scale = 0.85
                reason = "IHSG di atas SMA50."
            } else {
                status = "BEARISH"
                label = "Pasar Turun"
                scale = 0.45
                reason = "IHSG di bawah SMA50."
            }
        } else {
            status = "NEUTRAL"
            label = "Data Terbatas"
            scale = 0.50
            reason = "Data IHSG belum cukup."
        }

        if (vol20Pct != null && vol20Pct > 25.0) {
            scale = (max(0.25, scale * 0.75) * 100.0).roundToInt() / 100.0
            reason += " Gejolak tinggi (${String.format(Locale.US, "%.1f", vol20Pct)}%)."
        }

        return RegimeResponse(
            status = status,
            label = label,
            exposureScale = scale,
            close = lastClose,
            sma50 = sma50,
            sma200 = sma200,
            gapPct = gapPct,
            vol20Pct = vol20Pct,
            asOf = ihsgBars.last().timestamp,
            reason = reason
        )
    }

    /**
     * Computes actual net-of-fee Risk:Reward ratio from current price against SL and TP1
     * using BEI all-in fees (0.15% buy + 0.25% sell). Returns 0.0 if price >= tp1 or price <= sl.
     */
    fun computeNetRrNow(currentPrice: Double, stopLoss: Double, tp1: Double): Double {
        if (!currentPrice.isFinite() || !stopLoss.isFinite() || !tp1.isFinite()) return 0.0
        if (currentPrice <= 0.0 || currentPrice >= tp1 || currentPrice <= stopLoss) return 0.0
        return BeiPricing.calculateNetRiskReward(currentPrice, stopLoss, tp1)
    }

    /**
     * Counts how many of the 9 Piotroski F-Score criteria actually have non-null input metrics
     * in [fundamental] so sparse 1-3 field payloads do not trigger false weak-Piotroski vetoes.
     */
    fun countPiotroskiCriteriaWithInputs(
        fundamental: FundamentalDto?,
        sector: IdxIcSector
    ): Int {
        if (fundamental == null) return 0
        val roe = fundamental.roePct?.takeIf { it.isFinite() }
        val npm = fundamental.npmPct?.takeIf { it.isFinite() }
        val fcf = fundamental.fcfYieldPct?.takeIf { it.isFinite() }
        val der = fundamental.derRatio?.takeIf { it.isFinite() && it >= 0.0 }
        val per = fundamental.per?.takeIf { it.isFinite() }
        val forwardPer = fundamental.forwardPer?.takeIf { it.isFinite() && it > 0.0 }
        val pbv = fundamental.pbv?.takeIf { it.isFinite() && it > 0.0 }
        val dy = fundamental.dividendYieldPct?.takeIf { it.isFinite() && it >= 0.0 }
        val bank = fundamental.bankRatios
        val latestQ = fundamental.quarterly.firstOrNull()
        val priorQ = fundamental.quarterly.getOrNull(1)
        val isFinancial = sector == IdxIcSector.FINANCIALS

        var count = 0
        if (roe != null) count++ // F1
        if (fcf != null || (isFinancial && bank?.nimPct != null) || npm != null) count++ // F2
        if (latestQ?.netIncomeGrowthPct?.isFinite() == true || (per != null && per > 0.0 && forwardPer != null) || roe != null) count++ // F3
        if ((per != null && per > 0.0 && fcf != null) || (isFinancial && bank?.npfGrossPct != null) || fcf != null) count++ // F4
        if ((isFinancial && bank?.carPct != null) || der != null) count++ // F5
        if ((isFinancial && bank?.casaPct != null) || (!isFinancial && der != null) || fcf != null) count++ // F6
        if (dy != null || roe != null) count++ // F7
        if ((latestQ?.npmPct?.isFinite() == true && priorQ?.npmPct?.isFinite() == true) || npm != null) count++ // F8
        if (latestQ?.revenueGrowthPct?.isFinite() == true || (roe != null && pbv != null)) count++ // F9
        return count
    }

    fun analyzeStock(
        ticker: String,
        name: String,
        sector: String,
        board: String,
        isSyariah: Boolean,
        bars: List<RawBar>,
        ihsgBars: List<RawBar>,
        regimeStatus: String,
        fundamental: FundamentalDto? = null,
        tradingProfile: TradingProfile = TradingProfile.SWING,
        nowMillis: Long = System.currentTimeMillis(),
        syariahOnly: Boolean = true
    ): AnalyzedStockResult {
        val cleanTicker = ticker.uppercase().trim().removeSuffix(".JK")
        if (bars.isEmpty()) {
            val emptyScreener = ScreenerItemDto(
                ticker = cleanTicker,
                name = name,
                sector = sector,
                board = board,
                isSyariah = isSyariah,
                price = null,
                changePercent = 0.0,
                verdict = "WAIT",
                powerScore = 0,
                rawPower = 0,
                vetoCapped = false,
                vetoReasons = emptyList()
            )
            val emptyDetail = StockDetailResponse(
                ticker = cleanTicker,
                name = name,
                sector = sector,
                board = board,
                isSyariah = isSyariah,
                price = null,
                changePercent = 0.0,
                powerScore = PowerScoreDto(pct = 0, rawPower = 0, rating = "NEUTRAL"),
                cek = CekDto(
                    verdict = "WAIT",
                    points = 0,
                    warnings = listOf("Data harga belum tersedia.")
                ),
                fundamental = fundamental,
                candles = emptyList()
            )
            return AnalyzedStockResult(emptyScreener, emptyDetail)
        }
        val closes = bars.map { it.close }
        val sma20 = computeSma(closes, 20)
        val sma50 = computeSma(closes, 50)
        val sma200 = computeSma(closes, 200)
        val bollinger = computeBollingerBands(closes, 20, 2.0)
        val rsi14 = computeRsi14(closes, 14)
        val atr14 = computeAtr14(bars, 14)
        val macdSeries = computeMacd(closes)
        val adxSeries = computeAdx14(bars, 14)
        val stochSeries = computeStochastic(bars, 14, 3, 3)
        val obvSeries = computeObv(bars)
        val vwap20 = computeRollingVwap(bars, 20)
        val vwap60 = computeRollingVwap(bars, 60)
        val cmf20 = computeCmf(bars, 20)

        val candleDtos = bars.mapIndexed { idx, bar ->
            CandleDto(
                timestamp = bar.timestamp,
                open = bar.open,
                high = bar.high,
                low = bar.low,
                close = bar.close,
                volume = bar.volume,
                sma20 = sma20[idx],
                sma50 = sma50[idx],
                sma200 = sma200[idx],
                rsi14 = rsi14[idx],
                macd = macdSeries.macd[idx],
                macdSignal = macdSeries.signal[idx],
                macdHist = macdSeries.hist[idx],
                bbUpper = bollinger.upper[idx],
                bbMiddle = bollinger.middle[idx],
                bbLower = bollinger.lower[idx],
                vwap20 = vwap20[idx],
                stochK = stochSeries.k[idx],
                stochD = stochSeries.d[idx],
                adx14 = adxSeries.adx[idx],
                plusDi14 = adxSeries.plusDi[idx],
                minusDi14 = adxSeries.minusDi[idx],
                obv = obvSeries[idx]
            )
        }

        val lastBar = bars.last()
        val prevClose = bars.getOrNull(bars.lastIndex - 1)?.close
        val changePct = if (prevClose != null && prevClose > 0.0) {
            ((lastBar.close - prevClose) / prevClose) * 100.0
        } else 0.0

        val lastSma20 = sma20.lastOrNull()
        val lastSma50 = sma50.lastOrNull()
        val lastSma200 = sma200.lastOrNull()
        val lastRsi = rsi14.lastOrNull()
        val lastAtr = (atr14.lastOrNull() ?: (lastBar.close * 0.025)).coerceAtLeast(
            BeiPricing.fractionForPrice(lastBar.close).toDouble()
        )
        val lastMacdHist = macdSeries.hist.lastOrNull()
        val prevMacdHist = macdSeries.hist.getOrNull(bars.lastIndex - 1)
        val lastAdx = adxSeries.adx.lastOrNull()
        val lastPlusDi = adxSeries.plusDi.lastOrNull()
        val lastMinusDi = adxSeries.minusDi.lastOrNull()
        val lastStochK = stochSeries.k.lastOrNull()
        val lastStochD = stochSeries.d.lastOrNull()
        val lastBbUpper = bollinger.upper.lastOrNull()
        val lastBbMid = bollinger.middle.lastOrNull()
        val lastBbLower = bollinger.lower.lastOrNull()

        val multiTimeframe = analyzeMultiTimeframeAndDivergence(bars, sma20, sma50, rsi14)
        val bandarmologi = analyzeBandarmologiProxy(bars, vwap20, vwap60, cmf20, obvSeries)
        val backtest = runWalkForwardBacktest(bars, tradingProfile)

        val bbWidthPct = if (lastBbUpper != null && lastBbLower != null && lastBbMid != null && lastBbMid > 0.0) {
            ((lastBbUpper - lastBbLower) / lastBbMid) * 100.0
        } else null
        val bbPositionPct = if (lastBbUpper != null && lastBbLower != null && (lastBbUpper - lastBbLower) > 1e-6) {
            (((lastBar.close - lastBbLower) / (lastBbUpper - lastBbLower)) * 100.0).coerceIn(0.0, 100.0)
        } else null

        val adxStrength = when {
            lastAdx == null -> "N/A"
            lastAdx >= 25.0 -> "TREN KUAT"
            lastAdx >= 20.0 -> "MULAI TREN"
            else -> "SIDEWAYS"
        }
        val stochZone = when {
            lastStochK == null -> "NETRAL"
            lastStochK <= 20.0 -> "OVERSOLD"
            lastStochK >= 80.0 -> "OVERBOUGHT"
            else -> "NETRAL"
        }
        val volRatio = bandarmologi.volumeSpikeRatio ?: 1.0
        val isBbSqueeze = detectBollingerSqueeze(bollinger)
        val (candlePattern, candleBias) = detectCandlePattern(bars, volRatio)

        val oscillatorsDto = ProOscillatorsDto(
            adx14 = lastAdx,
            plusDi14 = lastPlusDi,
            minusDi14 = lastMinusDi,
            trendStrength = adxStrength,
            stochK = lastStochK,
            stochD = lastStochD,
            stochZone = stochZone,
            bbUpper = lastBbUpper,
            bbMiddle = lastBbMid,
            bbLower = lastBbLower,
            bbWidthPct = bbWidthPct,
            bbPositionPct = bbPositionPct,
            obvTrend = bandarmologi.obvTrend,
            isBollingerSqueeze = isBbSqueeze,
            candlePattern = candlePattern,
            candlePatternBias = candleBias
        )

        val rsIhsg20d = computeRsVsIhsg20d(bars, ihsgBars)
        val poc60d = computePoc60d(bars)
        val recent20 = if (bars.size > 20) bars.takeLast(20) else bars
        val recent252 = if (bars.size > 252) bars.takeLast(252) else bars
        val high52w = recent252.maxOf { it.high }
        val low52w = recent252.minOf { it.low }
        val distFrom52wHighPct = if (high52w > 0.0) ((lastBar.close - high52w) / high52w) * 100.0 else null

        val swingSupport = BeiPricing.roundToBeiFraction(recent20.minOf { it.low }, BeiRoundingMode.FLOOR)
        val swingResistance = BeiPricing.roundToBeiFraction(recent20.maxOf { it.high }, BeiRoundingMode.CEIL)

        // --- STAGE 2: LIVE_EVAL_V1.1 Levels & Net Risk:Reward (Fraksi Tick BEI) ---
        val liveAtr = atr14.lastOrNull()?.takeIf { it.isFinite() && it > 0.0 }
            ?: max(lastBar.close * 0.02, 1.0)
        val entryMa20 = BeiPricing.roundToBeiFraction(lastSma20 ?: lastBar.close, BeiRoundingMode.NEAREST)
        val entryPrice = BeiPricing.roundToBeiFraction(
            min(lastBar.close, entryMa20),
            BeiRoundingMode.NEAREST
        )
        val slPrice = BeiPricing.roundToBeiFraction(
            max(entryPrice - 1.5 * liveAtr, 1.0),
            BeiRoundingMode.NEAREST
        )
        val riskPerShare = max(entryPrice - slPrice, 1.0)
        val tp1Price = BeiPricing.roundToBeiFraction(
            entryPrice + 2.0 * riskPerShare,
            BeiRoundingMode.NEAREST
        )
        val tp2Price = BeiPricing.roundToBeiFraction(
            entryPrice + 3.2 * riskPerShare,
            BeiRoundingMode.NEAREST
        )
        val bepPrice = BeiPricing.roundToBeiFraction(
            entryPrice * 1.005,
            BeiRoundingMode.NEAREST
        )
        val chandelierStop = computeChandelierExit(bars, liveAtr)
        val isFca = BeiPricing.isFcaBoard(board)
        val arbLimitPct = BeiPricing.arbLimitPctForPrice(entryPrice, isFca)
        val arbGapRisk = BeiPricing.isArbGapRisk(entryPrice, slPrice, isFca)

        // Net Risk:Reward aktual dengan biaya transaksi BEI all-in 0.40% dari harga sekarang C
        val netRrNow = if (lastBar.close >= tp1Price || lastBar.close <= slPrice) {
            0.0
        } else {
            val feeAllIn = lastBar.close * 0.004
            val netReward = (tp1Price - lastBar.close) - feeAllIn
            val netRisk = (lastBar.close - slPrice) + feeAllIn
            val rawRr = max(0.0, netReward / max(netRisk, 1e-6))
            if (rawRr.isFinite()) (rawRr * 100.0).roundToInt() / 100.0 else 0.0
        }

        val distAtr = abs(lastBar.close - entryMa20) / max(liveAtr, 1e-6)
        val fillProb = when {
            distAtr <= 0.75 -> "TINGGI"
            distAtr <= 1.50 -> "SEDANG"
            else -> "RENDAH"
        }

        // --- STAGE 3: LIVE_EVAL_V1.1 Raw Power Score (5 Pilar, Skala 0-100) ---
        // 3.1 Pilar Tren (MTF) — 25%
        val weeklyCloses = mutableListOf<Double>()
        var wi = 0
        while (wi < closes.size) {
            weeklyCloses.add(closes[wi])
            wi += 5
        }
        if (weeklyCloses.isEmpty() || weeklyCloses.last() != closes.last()) {
            weeklyCloses.add(closes.last())
        }
        val wSma10 = computeSma(weeklyCloses, 10).lastOrNull()
        val wTrendUp = wSma10 != null && weeklyCloses.last() > wSma10
        val dTrendUp = lastSma50 != null && lastBar.close > lastSma50
        val mtfAlignmentCode = when {
            wTrendUp && dTrendUp -> "ALIGNED_BULL"
            !wTrendUp && !dTrendUp -> "ALIGNED_BEAR"
            else -> "MIXED"
        }
        val mtfAlignmentLabel = when (mtfAlignmentCode) {
            "ALIGNED_BULL" -> "Tren mingguan & harian naik"
            "ALIGNED_BEAR" -> "Tren mingguan & harian turun"
            else -> "Tren belum searah"
        }
        val liveMultiTimeframe = multiTimeframe.copy(
            weeklyTrend = if (wTrendUp) "UPTREND" else "DOWNTREND",
            dailyTrend = if (dTrendUp) "UPTREND" else "DOWNTREND",
            alignment = mtfAlignmentCode,
            alignmentLabel = mtfAlignmentLabel
        )

        var trendPillar = when (mtfAlignmentCode) {
            "ALIGNED_BULL" -> 75
            "MIXED" -> 50
            else -> 25
        }
        if (lastSma20 != null && lastBar.close > lastSma20) {
            trendPillar = min(100, trendPillar + 15)
        }

        // 3.2 Pilar Momentum — 20%
        val rsiVal = lastRsi ?: 50.0
        var momentumPillar = when {
            rsiVal in 45.0..68.0 -> 75
            rsiVal >= 35.0 && rsiVal < 45.0 -> 55
            else -> 40
        }
        if ((lastMacdHist ?: 0.0) > 0.0) {
            momentumPillar = min(100, momentumPillar + 15)
        }

        // 3.3 Pilar Bandar / Volume — 20% (CMF20 & Up/Down Vol Ratio)
        var mfvSum20 = 0.0
        var vSum20 = 0.0
        var upVol20 = 0.0
        var downVol20 = 0.0
        recent20.forEach { b ->
            val rng = b.high - b.low
            val mfm = if (rng > 0.0) ((b.close - b.low) - (b.high - b.close)) / rng else 0.0
            mfvSum20 += mfm * b.volume.toDouble()
            vSum20 += b.volume.toDouble()
            if (b.close >= b.open) upVol20 += b.volume.toDouble() else downVol20 += b.volume.toDouble()
        }
        val cmf20Live = if (vSum20 > 0.0) mfvSum20 / vSum20 else 0.0
        val udRatioLive = upVol20 / max(downVol20, 1.0)
        val (bandarPhaseLive, bandarPillar, bandarNoteLive) = when {
            cmf20Live > 0.05 && udRatioLive >= 1.15 ->
                Triple("AKUMULASI", 80, "Dana masuk dominan (akumulasi).")
            cmf20Live < -0.05 && udRatioLive < 0.90 ->
                Triple("DISTRIBUSI", 30, "Tekanan jual dominan (distribusi).")
            else ->
                Triple("NETRAL", 55, "Volume beli dan jual seimbang.")
        }
        val liveBandarmologi = bandarmologi.copy(
            phase = bandarPhaseLive,
            cmf20 = cmf20Live,
            upDownVolRatio = udRatioLive,
            summaryNote = bandarNoteLive
        )

        // 3.4 Pilar Fundamental — 15% (skala 20-100; jika kosong dinormalisasi / 0.85)
        val hasFundData = fundamental != null && listOf(
            fundamental.roePct,
            fundamental.per,
            fundamental.pbv,
            fundamental.dividendYieldPct,
            fundamental.npmPct,
            fundamental.derRatio,
            fundamental.fcfYieldPct
        ).any { it != null && it.isFinite() }

        val fundPillarOpt: Int? = if (hasFundData) {
            var scoreF = 50
            fundamental.roePct?.takeIf { it.isFinite() }?.let { roe ->
                scoreF += when {
                    roe < 0.0 -> -18
                    roe < 5.0 -> -5
                    roe >= 20.0 -> 18
                    roe >= 12.0 -> 12
                    else -> 0
                }
            }
            fundamental.per?.takeIf { it.isFinite() }?.let { per ->
                scoreF += when {
                    per < 0.0 -> -15
                    per > 40.0 -> -12
                    per > 25.0 -> -5
                    per > 0.0 && per <= 15.0 -> 14
                    per > 15.0 && per <= 20.0 -> 5
                    else -> 0
                }
            }
            fundamental.pbv?.takeIf { it.isFinite() }?.let { pbv ->
                scoreF += when {
                    pbv > 5.0 -> -10
                    pbv > 0.0 && pbv <= 1.5 -> 10
                    pbv > 1.5 && pbv <= 2.5 -> 4
                    else -> 0
                }
            }
            fundamental.derRatio?.takeIf { it.isFinite() }?.let { der ->
                scoreF += when {
                    der > 2.0 -> -10
                    der >= 0.0 && der <= 0.8 -> 8
                    else -> 0
                }
            }
            fundamental.dividendYieldPct?.takeIf { it.isFinite() }?.let { dy ->
                scoreF += when {
                    dy >= 5.0 -> 10
                    dy >= 3.0 -> 7
                    else -> 0
                }
            }
            scoreF.coerceIn(20, 100)
        } else null

        // 3.5 Pilar Risk:Reward — 20%
        val rrPillar = when {
            netRrNow >= 2.0 -> 85
            netRrNow >= 1.5 -> 65
            else -> 40
        }

        val rawPowerScore = if (fundPillarOpt != null) {
            (0.25 * trendPillar +
                0.20 * momentumPillar +
                0.20 * bandarPillar +
                0.15 * fundPillarOpt +
                0.20 * rrPillar).roundToInt().coerceIn(0, 100)
        } else {
            ((0.25 * trendPillar +
                0.20 * momentumPillar +
                0.20 * bandarPillar +
                0.20 * rrPillar) / 0.85).roundToInt().coerceIn(0, 100)
        }

        val finalFundPillar = fundPillarOpt ?: 50
        val dominantPillar = listOf(
            "Tren" to trendPillar,
            "Momentum" to momentumPillar,
            "Volume" to bandarPillar,
            "Fundamental" to finalFundPillar,
            "Untung-Rugi" to rrPillar
        ).maxByOrNull { it.second }?.first

        val pillarScoresDto = PillarScoresDto(
            trendMtf = trendPillar,
            momentum = momentumPillar,
            bandarmologi = bandarPillar,
            fundamental = finalFundPillar,
            riskReward = rrPillar,
            profileName = tradingProfile.name,
            dominantSignal = dominantPillar
        )

        // --- STAGE 4: 7 Filter Veto Keras & Penentuan Sinyal Akhir (LIVE_EVAL_V1.1) ---
        val vetoReasons = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        val bullPoints = mutableListOf<String>()
        val bearPoints = mutableListOf<String>()

        // Veto 1 & 2: Harga vs Target / Zona Beli
        if (lastBar.close >= tp1Price) {
            vetoReasons.add("Sudah capai target (TP1)")
        } else if (lastBar.close > entryPrice * 1.02) {
            vetoReasons.add("Harga kelewat jauh (>2%)")
        }
        // Veto 3: Net R:R aktual < 1.2
        if (netRrNow < 1.2) {
            vetoReasons.add("Rasio untung-rugi kecil (<1.2x)")
        }
        // Veto 4: RSI14 >= 70 (overbought)
        if (rsiVal >= 70.0) {
            vetoReasons.add("Harga terlalu panas (RSI ${String.format(Locale.US, "%.0f", rsiVal)})")
        }
        // Veto 5: Falling Knife (Close < SMA50 < SMA200)
        val isFallingKnife = lastSma50 != null && lastSma200 != null &&
            lastBar.close < lastSma50 && lastSma50 < lastSma200
        if (isFallingKnife) {
            vetoReasons.add("Tren turun tajam (Falling Knife)")
        }
        // Veto 6: Likuiditas rendah (< Rp500 juta/hari)
        val avgValue20d = if (recent20.isNotEmpty()) {
            recent20.sumOf { it.close * it.volume.toDouble() } / recent20.size.toDouble()
        } else 0.0
        val isLowLiquidity = vSum20 > 0.0 && avgValue20d < 500_000_000.0
        if (isLowLiquidity) {
            vetoReasons.add("Transaksi sepi (<Rp500 jt/hari)")
        }
        // Veto 7: Rezim IHSG Defensif (BEARISH / DEFENSIVE / RISK_OFF)
        val regNorm = regimeStatus.trim().uppercase(Locale.US)
        val isDefensiveOrBearishRegime = regNorm == "BEARISH" ||
            regNorm == "DEFENSIVE" ||
            regNorm == "RISK_OFF" ||
            regNorm == "RISK-OFF"
        if (isDefensiveOrBearishRegime) {
            vetoReasons.add("Pasar IHSG sedang turun — tahan beli")
        }

        val vetoCapped = vetoReasons.isNotEmpty()
        val finalPowerScore = if (vetoCapped) min(rawPowerScore, 59) else rawPowerScore

        var (verdict, rating) = when {
            finalPowerScore >= 75 -> "BUY" to "STRONG"
            finalPowerScore >= 60 -> "ACCUMULATE" to "GOOD"
            finalPowerScore >= 45 -> "WAIT" to "NEUTRAL"
            else -> "AVOID" to "WEAK"
        }
        if (vetoCapped && (verdict == "BUY" || verdict == "ACCUMULATE")) {
            verdict = "WAIT"
            rating = "NEUTRAL"
        }
        if (syariahOnly && !isSyariah && (verdict == "BUY" || verdict == "ACCUMULATE")) {
            verdict = "WAIT"
            rating = "NEUTRAL"
        }

        // --- STAGE 6: Lapisan Kalibrasi Triple-Barrier (20H, non-veto) ---
        val tripleBarrier = TripleBarrierForecastEngine.evaluate(
            bars = bars,
            entryPrice = entryPrice,
            stopLoss = slPrice,
            takeProfit1 = tp1Price,
            currentAtr = liveAtr
        )

        // Concise beginner-friendly points & soft warnings
        warnings.addAll(vetoReasons)
        if (tripleBarrier.rawSampleCount >= 10 && tripleBarrier.expectedR < -0.10) {
            warnings.add(
                "Peluang historis 20H negatif (${String.format(Locale.US, "%+.2fR", tripleBarrier.expectedR)})"
            )
        }
        if (lastStochK != null && lastStochK >= 80.0) {
            warnings.add("Stochastic jenuh beli (%K >= 80)")
        }
        if (arbGapRisk) {
            warnings.add("Jarak batas rugi dekat batas ARB")
        }
        if (!isSyariah) {
            warnings.add("Non-Syariah")
        }

        if (mtfAlignmentCode == "ALIGNED_BULL") bullPoints.add("Tren mingguan & harian naik")
        if (bandarPhaseLive == "AKUMULASI") bullPoints.add("Dana masuk dominan (akumulasi)")
        if ((lastMacdHist ?: 0.0) > 0.0) bullPoints.add("Momentum mulai menguat")
        if (netRrNow >= 1.5) bullPoints.add("Untung-rugi sepadan (${BeiPricing.formatDecimal(netRrNow)}x)")
        if (rsIhsg20d != null && rsIhsg20d > 2.0) bullPoints.add("Lebih kuat dari IHSG (${BeiPricing.formatPercent(rsIhsg20d)})")

        if (!dTrendUp) bearPoints.add("Harga masih di bawah SMA50")
        if (bandarPhaseLive == "DISTRIBUSI") bearPoints.add("Tekanan jual dominan")
        if (isFallingKnife) bearPoints.add("Tren turun tajam")

        val isIntraday = detectIsIntradayBar(lastBar.timestamp, nowMillis)
        val asOf = lastBar.timestamp

        val screenerItem = ScreenerItemDto(
            ticker = cleanTicker,
            name = name,
            sector = sector,
            board = board,
            isSyariah = isSyariah,
            price = lastBar.close,
            changePercent = changePct,
            asOf = asOf,
            isIntradayBar = isIntraday,
            verdict = verdict,
            powerScore = finalPowerScore,
            rawPower = rawPowerScore,
            vetoCapped = vetoCapped,
            vetoReasons = vetoReasons,
            entryPrice = entryPrice,
            stopLoss = slPrice,
            takeProfit1 = tp1Price,
            rsIhsg20d = rsIhsg20d,
            netRiskReward = netRrNow,
            candlePattern = candlePattern,
            probTpPct = tripleBarrier.probTpPct,
            probSlPct = tripleBarrier.probSlPct,
            expectedR = tripleBarrier.expectedR,
            sparklinePrices = closes.takeLast(20)
        )

        val detailResponse = StockDetailResponse(
            ticker = cleanTicker,
            name = name,
            sector = sector,
            board = board,
            isSyariah = isSyariah,
            asOf = asOf,
            isIntradayBar = isIntraday,
            price = lastBar.close,
            changePercent = changePct,
            powerScore = PowerScoreDto(
                pct = finalPowerScore,
                rawPower = rawPowerScore,
                rating = rating,
                vetoCapped = vetoCapped,
                vetoReasons = vetoReasons
            ),
            pillarScores = pillarScoresDto,
            fiftyTwoWeekHigh = high52w,
            fiftyTwoWeekLow = low52w,
            distFrom52wHighPct = distFrom52wHighPct,
            cek = CekDto(
                verdict = verdict,
                points = finalPowerScore,
                bullPoints = bullPoints,
                bearPoints = bearPoints,
                warnings = warnings
            ),
            levels = LevelsDto(
                swingSupport = swingSupport,
                swingResistance = swingResistance,
                poc60d = poc60d,
                entryPullbackMa20 = entryPrice,
                sl1xAtr = slPrice,
                tp1 = tp1Price,
                tp2 = tp2Price,
                bepAfterTp1 = bepPrice,
                trailingStopChandelier = chandelierStop,
                netRiskRewardRatio = netRrNow,
                arbLimitPct = arbLimitPct,
                arbGapRisk = arbGapRisk,
                entryFillOdds = EntryFillOddsDto(
                    targetEntry = entryPrice,
                    distAtr = distAtr,
                    probability = fillProb,
                    expiryDays = 5
                ),
                tripleBarrier = tripleBarrier.toDto()
            ),
            fundamental = fundamental,
            multiTimeframe = liveMultiTimeframe,
            oscillators = oscillatorsDto,
            bandarmologi = liveBandarmologi,
            backtest = backtest,
            candles = candleDtos
        )

        return AnalyzedStockResult(screenerItem, detailResponse)
    }

    internal fun computeRsVsIhsg20d(stockBars: List<RawBar>, ihsgBars: List<RawBar>): Double? {
        if (stockBars.size < 21 || ihsgBars.size < 21) return null
        val ihsgByDate = HashMap<String, Double>(ihsgBars.size * 2)
        ihsgBars.forEach { bar ->
            val dateKey = bar.timestamp.take(10)
            if (dateKey.isNotBlank() && bar.close.isFinite() && bar.close > 0.0) {
                ihsgByDate[dateKey] = bar.close
            }
        }
        val aligned = stockBars.mapNotNull { sb ->
            val dateKey = sb.timestamp.take(10)
            val ihsgClose = ihsgByDate[dateKey]
            if (ihsgClose != null && sb.close.isFinite() && sb.close > 0.0) {
                sb.close to ihsgClose
            } else {
                null
            }
        }
        val stockNow: Double
        val stock20Ago: Double
        val ihsgNow: Double
        val ihsg20Ago: Double
        if (aligned.size >= 21) {
            val nowPair = aligned.last()
            val agoPair = aligned[aligned.size - 21]
            stockNow = nowPair.first
            ihsgNow = nowPair.second
            stock20Ago = agoPair.first
            ihsg20Ago = agoPair.second
        } else {
            stockNow = stockBars.last().close
            stock20Ago = stockBars[stockBars.size - 21].close
            ihsgNow = ihsgBars.last().close
            ihsg20Ago = ihsgBars[ihsgBars.size - 21].close
        }
        if (!stockNow.isFinite() || !stock20Ago.isFinite() || !ihsgNow.isFinite() || !ihsg20Ago.isFinite()) return null
        if (stock20Ago <= 0.0 || ihsg20Ago <= 0.0) return null
        val stockRet = ((stockNow - stock20Ago) / stock20Ago) * 100.0
        val ihsgRet = ((ihsgNow - ihsg20Ago) / ihsg20Ago) * 100.0
        val diff = stockRet - ihsgRet
        return if (diff.isFinite()) diff else null
    }
}
