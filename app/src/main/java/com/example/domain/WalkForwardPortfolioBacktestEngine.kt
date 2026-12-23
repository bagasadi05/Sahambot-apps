package com.example.domain

import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Catatan hasil satu periode rebalancing out-of-sample pada mesin walk-forward.
 */
data class WalkForwardPeriodLog(
    val rebalanceDate: String,
    val regime: String,
    val selectedTickers: List<String>,
    val periodReturnPct: Double,
    val ihsgPeriodReturnPct: Double
)

/**
 * Ringkasan lengkap performa simulasi walk-forward portofolio multi-saham BEI
 * dibandingkan benchmark IHSG, lengkap dengan kurva ekuitas dan rasio risiko.
 */
data class WalkForwardBacktestResult(
    val initialCapitalIdr: Double,
    val finalCapitalIdr: Double,
    val totalReturnPct: Double,
    val cagrPct: Double,
    val ihsgTotalReturnPct: Double,
    val alphaPct: Double,
    val sharpeRatio: Double,
    val sortinoRatio: Double,
    val maxDrawdownPct: Double,
    val winRateRebalancesPct: Double,
    val totalRebalances: Int,
    val equityCurvePortfolio: List<Double>,
    val equityCurveIhsg: List<Double>,
    val periodLogs: List<WalkForwardPeriodLog>,
    val summaryNote: String,
    val tStat: Double = 0.0,
    val isStatisticallySignificant: Boolean = false,
    val holdoutReturnPct: Double? = null,
    val holdoutSharpeRatio: Double? = null,
    val holdoutMaxDrawdownPct: Double? = null,
    val doubleCostReturnPct: Double? = null,
    val doubleCostSurvivesEdge: Boolean = false
)

/**
 * Mesin Backtest Portofolio Walk-Forward Out-of-Sample Multi-Saham BEI (100% Pure Kotlin JVM).
 *
 * Prinsip kausalitas ketat (zero lookahead):
 * - Pada setiap tanggal rebalance t, seluruh indikator (SMA50/SMA200 IHSG, 12 faktor
 *   cross-sectional, dan volatilitas realisasi untuk bobot inverse-volatility) dihitung
 *   hanya menggunakan bar historis sampai dengan tanggal t.
 * - Rezim IHSG menentukan eksposur portofolio: RISK-ON (SMA50 >= SMA200) -> 90% saham / 10% kas;
 *   DEFENSIVE (SMA50 < SMA200) -> 45% saham / 55% kas.
 * - Biaya transaksi BEI (buy fee + sell fee + slippage) dikenakan proporsional terhadap turnover
 *   aktual setiap kali rebalancing.
 */
object WalkForwardPortfolioBacktestEngine {

    private const val TRADING_DAYS_PER_YEAR = 252.0
    private const val MIN_WARMUP_BARS = 30
    private const val FULL_SMA200_WARMUP = 200
    private const val SHORT_SERIES_WARMUP = 60
    private const val VOL_LOOKBACK_DAYS = 60
    private const val MAX_STALE_SESSIONS = 10
    private const val RISK_ON_EXPOSURE = 0.90
    private const val DEFENSIVE_EXPOSURE = 0.45
    private const val DEFAULT_RISK_FREE_ANNUAL = 0.055

    fun run(
        barsByTicker: Map<String, List<RawBar>>,
        ihsgBars: List<RawBar>,
        sectorByTicker: Map<String, IdxIcSector>,
        initialCapitalIdr: Double = 10_000_000.0,
        rebalanceEveryTradingDays: Int = 20,
        topN: Int = 3,
        buyFeePct: Double = 0.15,
        sellFeePct: Double = 0.25,
        slippagePct: Double = 0.10,
        computeCostStress: Boolean = true
    ): WalkForwardBacktestResult {
        val safeCapital = if (initialCapitalIdr.isFinite() && initialCapitalIdr > 0.0) {
            initialCapitalIdr
        } else {
            10_000_000.0
        }
        val step = rebalanceEveryTradingDays.coerceAtLeast(1)
        val kTopN = topN.coerceAtLeast(1)
        val safeBuyFee = buyFeePct.takeIf { it.isFinite() && it >= 0.0 } ?: 0.15
        val safeSellFee = sellFeePct.takeIf { it.isFinite() && it >= 0.0 } ?: 0.25
        val safeSlippage = slippagePct.takeIf { it.isFinite() && it >= 0.0 } ?: 0.10

        val cleanIhsg = sanitizeAndSortBars(ihsgBars)
        if (cleanIhsg.size < MIN_WARMUP_BARS + 2) {
            return emptyResult(
                initialCapitalIdr = safeCapital,
                summaryNote = "Data IHSG belum mencukupi untuk simulasi walk-forward (butuh minimal ${MIN_WARMUP_BARS + 2} hari bursa, tersedia ${cleanIhsg.size})."
            )
        }

        val normalizedSectors = HashMap<String, IdxIcSector>(sectorByTicker.size)
        sectorByTicker.forEach { (ticker, sector) ->
            normalizedSectors[normalizeTicker(ticker)] = sector
        }

        val cleanTickers = LinkedHashMap<String, List<RawBar>>()
        barsByTicker.forEach { (rawTicker, bars) ->
            val tk = normalizeTicker(rawTicker)
            val cleaned = sanitizeAndSortBars(bars)
            if (tk.isNotEmpty() && cleaned.size >= MIN_WARMUP_BARS) {
                cleanTickers[tk] = cleaned
            }
        }

        if (cleanTickers.isEmpty()) {
            return emptyResult(
                initialCapitalIdr = safeCapital,
                summaryNote = "Belum ada emiten dengan histori minimal $MIN_WARMUP_BARS hari bursa untuk simulasi walk-forward."
            )
        }

        val warmupIdx = if (cleanIhsg.size >= 300) {
            FULL_SMA200_WARMUP
        } else {
            min(SHORT_SERIES_WARMUP, cleanIhsg.size - 2).coerceAtLeast(MIN_WARMUP_BARS)
        }

        val ihsgCloses = cleanIhsg.map { it.close }
        val tickerDateIndex: Map<String, Map<String, Double>> = cleanTickers.mapValues { (_, bars) ->
            val map = HashMap<String, Double>(bars.size * 2)
            bars.forEach { bar -> map[bar.timestamp] = bar.close }
            map
        }

        val equityCurvePortfolio = mutableListOf(safeCapital)
        val equityCurveIhsg = mutableListOf(safeCapital)
        val dailyNetReturns = mutableListOf<Double>()
        val periodLogs = mutableListOf<WalkForwardPeriodLog>()

        var portfolioEquity = safeCapital
        var ihsgEquity = safeCapital
        var peakEquity = safeCapital
        var maxDrawdownPct = 0.0
        var currentWeights = mutableMapOf<String, Double>()

        var t = warmupIdx
        while (t < cleanIhsg.size - 1) {
            val nextT = min(t + step, cleanIhsg.size - 1)
            val rebalanceDate = cleanIhsg[t].timestamp
            val staleCutoffDate = cleanIhsg[max(0, t - MAX_STALE_SESSIONS)].timestamp

            // 1. Rezim IHSG kausal (hanya memakai bar IHSG 0..t; hindari sma50 == sma200 pada seri pendek)
            val isRiskOn = when {
                t >= 199 -> {
                    val sma50 = sliceAverage(ihsgCloses, t - 49, t)
                    val sma200 = sliceAverage(ihsgCloses, t - 199, t)
                    sma50 >= sma200
                }
                t >= 49 -> {
                    val sma20 = sliceAverage(ihsgCloses, t - 19, t)
                    val sma50 = sliceAverage(ihsgCloses, t - 49, t)
                    sma20 >= sma50
                }
                else -> {
                    val sma20 = sliceAverage(ihsgCloses, max(0, t - 19), t)
                    ihsgCloses[t] >= sma20
                }
            }
            val regime = if (isRiskOn) "RISK-ON" else "DEFENSIVE"
            val targetExposure = if (isRiskOn) RISK_ON_EXPOSURE else DEFENSIVE_EXPOSURE

            // 2. Peringkat 12 faktor cross-sectional kausal (hanya bar <= rebalanceDate)
            val causalBarsByTicker = HashMap<String, List<RawBar>>()
            val rawFactors = mutableListOf<RawTwelveFactors>()

            for ((ticker, allBars) in cleanTickers) {
                val endExclusive = countBarsUpToDate(allBars, rebalanceDate)
                if (endExclusive < MIN_WARMUP_BARS) continue
                val lastBar = allBars[endExclusive - 1]
                if (lastBar.timestamp < staleCutoffDate) continue

                val causalSlice = allBars.subList(0, endExclusive)
                val sector = normalizedSectors[ticker]
                    ?: IdxIcSector.fromRawSector(IdxSyariahUniverse.findMeta(ticker)?.sector)
                val extracted = TwelveFactorCrossSectionalEngine
                    .extractRawFactors(ticker, sector.labelId, causalSlice)
                    ?.copy(sector = sector)
                if (extracted != null) {
                    causalBarsByTicker[ticker] = causalSlice
                    rawFactors.add(extracted)
                }
            }

            val rankedMap = TwelveFactorCrossSectionalEngine.rankUniverse(rawFactors)
            val selectedRanks = rankedMap.values
                .sortedWith(
                    compareByDescending<RelativeTwelveFactorRank> { it.marketZScore12 }
                        .thenByDescending { it.sectorZScore12 }
                        .thenBy { it.ticker }
                )
                .take(kTopN)
            val selectedTickers = selectedRanks.map { it.ticker }

            // 3. Pembobotan Two-Layer Inverse-Volatility kausal via SevenLayerProEngine
            val targetWeights: Map<String, Double> = if (selectedTickers.isNotEmpty()) {
                val volMap = selectedTickers.associateWith { tk ->
                    computeCausalAnnualizedVol(causalBarsByTicker[tk].orEmpty())
                }
                val secMap = selectedRanks.associate { it.ticker to it.sector }
                val perPosCap = if (selectedTickers.size <= 2) {
                    0.55
                } else {
                    max(0.35, 1.0 / selectedTickers.size.toDouble())
                }
                val perSecCap = if (selectedTickers.size <= 2) 0.60 else 0.50
                val normalizedWeights = SevenLayerProEngine.computeTwoLayerInverseVolWeights(
                    tickers = selectedTickers,
                    annualizedVolByTicker = volMap,
                    sectorByTicker = secMap,
                    perPositionCap = perPosCap,
                    perSectorCap = perSecCap
                )
                normalizedWeights.mapValues { (_, w) -> w * targetExposure }
            } else {
                emptyMap()
            }

            // 4. Biaya transaksi BEI & slippage proporsional terhadap turnover aktual
            val equityBeforeRebalance = portfolioEquity
            val ihsgBeforeRebalance = ihsgEquity

            var buyTurnover = 0.0
            var sellTurnover = 0.0
            val allInvolvedTickers = LinkedHashSet<String>(currentWeights.size + targetWeights.size)
            allInvolvedTickers.addAll(currentWeights.keys)
            allInvolvedTickers.addAll(targetWeights.keys)
            for (tk in allInvolvedTickers) {
                val oldW = currentWeights[tk] ?: 0.0
                val newW = targetWeights[tk] ?: 0.0
                val delta = newW - oldW
                if (delta > 0.0) {
                    buyTurnover += delta
                } else if (delta < 0.0) {
                    sellTurnover += -delta
                }
            }

            val costFraction = buyTurnover * ((safeBuyFee + safeSlippage) / 100.0) +
                sellTurnover * ((safeSellFee + safeSlippage) / 100.0)
            portfolioEquity = (portfolioEquity * (1.0 - costFraction).coerceIn(0.0, 1.0)).coerceAtLeast(0.0)
            currentWeights = targetWeights.toMutableMap()

            // Track harga penutupan terakhir yang diketahui per emiten untuk holding period (t, nextT]
            val lastKnownClose = HashMap<String, Double>(currentWeights.size)
            for (tk in currentWeights.keys) {
                val causal = causalBarsByTicker[tk]
                val closeAtT = causal?.lastOrNull()?.close
                if (closeAtT != null && closeAtT > 0.0) {
                    lastKnownClose[tk] = closeAtT
                }
            }

            // 5. Simulasi harian out-of-sample pada rentang (t + 1)..nextT
            for (dayIdx in (t + 1)..nextT) {
                val dateStr = cleanIhsg[dayIdx].timestamp
                val prevCurveEquity = equityCurvePortfolio.last()

                var portfolioDayReturn = 0.0
                val tickerDayReturns = HashMap<String, Double>(currentWeights.size)

                for ((tk, weight) in currentWeights) {
                    val prevClose = lastKnownClose[tk]
                    val currClose = tickerDateIndex[tk]?.get(dateStr)
                    val ret = if (prevClose != null && prevClose > 0.0 && currClose != null && currClose > 0.0) {
                        lastKnownClose[tk] = currClose
                        (currClose - prevClose) / prevClose
                    } else {
                        0.0
                    }
                    tickerDayReturns[tk] = ret
                    portfolioDayReturn += weight * ret
                }

                portfolioEquity = (portfolioEquity * (1.0 + portfolioDayReturn)).coerceAtLeast(0.0)

                // Perbarui drift bobot posisi agar perhitungan turnover rebalance berikutnya akurat
                val grossFactor = 1.0 + portfolioDayReturn
                if (grossFactor > 1e-9 && currentWeights.isNotEmpty()) {
                    val updated = mutableMapOf<String, Double>()
                    for ((tk, weight) in currentWeights) {
                        val r = tickerDayReturns[tk] ?: 0.0
                        val driftedW = (weight * (1.0 + r)) / grossFactor
                        if (driftedW > 1e-9) {
                            updated[tk] = driftedW
                        }
                    }
                    currentWeights = updated
                }

                val prevIhsgClose = cleanIhsg[dayIdx - 1].close
                val currIhsgClose = cleanIhsg[dayIdx].close
                val ihsgDayRet = if (prevIhsgClose > 0.0) (currIhsgClose - prevIhsgClose) / prevIhsgClose else 0.0
                ihsgEquity = (ihsgEquity * (1.0 + ihsgDayRet)).coerceAtLeast(0.0)

                val netDailyRet = if (prevCurveEquity > 1e-9) {
                    (portfolioEquity - prevCurveEquity) / prevCurveEquity
                } else {
                    0.0
                }
                dailyNetReturns.add(netDailyRet)
                equityCurvePortfolio.add(portfolioEquity)
                equityCurveIhsg.add(ihsgEquity)

                if (portfolioEquity > peakEquity) {
                    peakEquity = portfolioEquity
                }
                if (peakEquity > 1e-9) {
                    val ddPct = ((peakEquity - portfolioEquity) / peakEquity) * 100.0
                    if (ddPct > maxDrawdownPct) {
                        maxDrawdownPct = ddPct
                    }
                }
            }

            val periodReturnPct = if (equityBeforeRebalance > 1e-9) {
                ((portfolioEquity - equityBeforeRebalance) / equityBeforeRebalance) * 100.0
            } else {
                0.0
            }
            val ihsgPeriodReturnPct = if (ihsgBeforeRebalance > 1e-9) {
                ((ihsgEquity - ihsgBeforeRebalance) / ihsgBeforeRebalance) * 100.0
            } else {
                0.0
            }

            periodLogs.add(
                WalkForwardPeriodLog(
                    rebalanceDate = rebalanceDate,
                    regime = regime,
                    selectedTickers = selectedTickers,
                    periodReturnPct = periodReturnPct,
                    ihsgPeriodReturnPct = ihsgPeriodReturnPct
                )
            )

            t = nextT
        }

        if (periodLogs.isEmpty()) {
            return emptyResult(
                initialCapitalIdr = safeCapital,
                summaryNote = "Periode out-of-sample terlalu singkat untuk menjalankan rebalancing walk-forward."
            )
        }

        val finalCapital = portfolioEquity
        val totalReturnPct = ((finalCapital - safeCapital) / safeCapital) * 100.0
        val ihsgTotalReturnPct = ((ihsgEquity - safeCapital) / safeCapital) * 100.0
        val alphaPct = totalReturnPct - ihsgTotalReturnPct

        val oosDays = dailyNetReturns.size
        val years = oosDays.toDouble() / TRADING_DAYS_PER_YEAR
        val cagrPct = if (years > 0.0 && finalCapital > 0.0) {
            val raw = ((finalCapital / safeCapital).pow(1.0 / years) - 1.0) * 100.0
            if (raw.isFinite()) raw.coerceIn(-99.9, 999.9) else totalReturnPct
        } else {
            totalReturnPct
        }

        val (sharpeRatio, sortinoRatio) = computeSharpeAndSortino(dailyNetReturns)
        val tStat = if (years > 0.0 && sharpeRatio.isFinite()) sharpeRatio * sqrt(years) else 0.0
        val isStatisticallySignificant = tStat >= 2.0

        // Hold-out 30% terakhir OOS (adaptasi disiplin qtlib.py untuk deteksi edge decay)
        val (holdoutReturnPct, holdoutSharpeRatio, holdoutMaxDrawdownPct) = if (oosDays >= 20) {
            val splitIdx = (oosDays * 0.70).toInt().coerceIn(1, oosDays - 1)
            val holdoutReturns = dailyNetReturns.subList(splitIdx, oosDays)
            var hEq = 1.0
            var hPeak = 1.0
            var hMaxDd = 0.0
            for (r in holdoutReturns) {
                hEq *= (1.0 + r)
                if (hEq > hPeak) hPeak = hEq
                if (hPeak > 1e-9) {
                    val dd = ((hPeak - hEq) / hPeak) * 100.0
                    if (dd > hMaxDd) hMaxDd = dd
                }
            }
            val (hSharpe, _) = computeSharpeAndSortino(holdoutReturns)
            Triple((hEq - 1.0) * 100.0, hSharpe, hMaxDd)
        } else {
            Triple(null, null, null)
        }

        // 2x Cost Stress Test (apakah edge bertahan jika fee BEI + slippage didobel)
        val doubleCostReturnPct: Double? = if (computeCostStress && (safeBuyFee + safeSellFee + safeSlippage) > 0.0) {
            run(
                barsByTicker = barsByTicker,
                ihsgBars = ihsgBars,
                sectorByTicker = sectorByTicker,
                initialCapitalIdr = safeCapital,
                rebalanceEveryTradingDays = step,
                topN = kTopN,
                buyFeePct = safeBuyFee * 2.0,
                sellFeePct = safeSellFee * 2.0,
                slippagePct = safeSlippage * 2.0,
                computeCostStress = false
            ).totalReturnPct
        } else {
            null
        }
        val doubleCostSurvivesEdge = doubleCostReturnPct != null &&
            doubleCostReturnPct > 0.0 &&
            doubleCostReturnPct >= ihsgTotalReturnPct

        val winRateRebalancesPct = (periodLogs.count { it.periodReturnPct > 0.0 }.toDouble() / periodLogs.size.toDouble()) * 100.0

        val alphaPrefix = if (alphaPct >= 0.0) "+" else ""
        val retPrefix = if (totalReturnPct >= 0.0) "+" else ""
        val ihsgPrefix = if (ihsgTotalReturnPct >= 0.0) "+" else ""
        val summaryNote = "Walk-Forward OOS (${periodLogs.size}x rebalance, $oosDays hari bursa): " +
            "Portofolio $retPrefix${fmt2(totalReturnPct)}% vs IHSG $ihsgPrefix${fmt2(ihsgTotalReturnPct)}% " +
            "(Alpha $alphaPrefix${fmt2(alphaPct)}%, Sharpe ${fmt2(sharpeRatio)}, t-stat ${fmt2(tStat)}, MaxDD ${fmt2(maxDrawdownPct)}%)."

        return WalkForwardBacktestResult(
            initialCapitalIdr = safeCapital,
            finalCapitalIdr = finalCapital,
            totalReturnPct = totalReturnPct,
            cagrPct = cagrPct,
            ihsgTotalReturnPct = ihsgTotalReturnPct,
            alphaPct = alphaPct,
            sharpeRatio = sharpeRatio,
            sortinoRatio = sortinoRatio,
            maxDrawdownPct = maxDrawdownPct,
            winRateRebalancesPct = winRateRebalancesPct,
            totalRebalances = periodLogs.size,
            equityCurvePortfolio = equityCurvePortfolio,
            equityCurveIhsg = equityCurveIhsg,
            periodLogs = periodLogs,
            summaryNote = summaryNote,
            tStat = tStat,
            isStatisticallySignificant = isStatisticallySignificant,
            holdoutReturnPct = holdoutReturnPct,
            holdoutSharpeRatio = holdoutSharpeRatio,
            holdoutMaxDrawdownPct = holdoutMaxDrawdownPct,
            doubleCostReturnPct = doubleCostReturnPct,
            doubleCostSurvivesEdge = doubleCostSurvivesEdge
        )
    }

    private fun emptyResult(initialCapitalIdr: Double, summaryNote: String): WalkForwardBacktestResult {
        return WalkForwardBacktestResult(
            initialCapitalIdr = initialCapitalIdr,
            finalCapitalIdr = initialCapitalIdr,
            totalReturnPct = 0.0,
            cagrPct = 0.0,
            ihsgTotalReturnPct = 0.0,
            alphaPct = 0.0,
            sharpeRatio = 0.0,
            sortinoRatio = 0.0,
            maxDrawdownPct = 0.0,
            winRateRebalancesPct = 0.0,
            totalRebalances = 0,
            equityCurvePortfolio = listOf(initialCapitalIdr),
            equityCurveIhsg = listOf(initialCapitalIdr),
            periodLogs = emptyList(),
            summaryNote = summaryNote
        )
    }

    private fun sanitizeAndSortBars(bars: List<RawBar>): List<RawBar> {
        if (bars.isEmpty()) return emptyList()
        val byDate = LinkedHashMap<String, RawBar>(bars.size)
        for (bar in bars) {
            if (bar.timestamp.isBlank()) continue
            if (!bar.close.isFinite() || bar.close <= 0.0) continue
            byDate[bar.timestamp] = bar
        }
        return byDate.values.sortedBy { it.timestamp }
    }

    private fun normalizeTicker(ticker: String): String {
        return ticker.trim().uppercase(Locale.US).removeSuffix(".JK")
    }

    /**
     * Binary search: menghitung jumlah bar dengan timestamp <= targetDate (strictly causal).
     */
    private fun countBarsUpToDate(sortedBars: List<RawBar>, targetDate: String): Int {
        var low = 0
        var high = sortedBars.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sortedBars[mid].timestamp <= targetDate) {
                low = mid + 1
            } else {
                high = mid
            }
        }
        return low
    }

    private fun sliceAverage(values: List<Double>, startInclusive: Int, endInclusive: Int): Double {
        if (values.isEmpty() || startInclusive > endInclusive) return 0.0
        var sum = 0.0
        val count = endInclusive - startInclusive + 1
        for (i in startInclusive..endInclusive) {
            sum += values[i]
        }
        return sum / count.toDouble()
    }

    private fun computeCausalAnnualizedVol(causalBars: List<RawBar>): Double {
        if (causalBars.size < 6) return 0.28
        val start = max(1, causalBars.size - VOL_LOOKBACK_DAYS)
        val returns = ArrayList<Double>(causalBars.size - start)
        for (i in start until causalBars.size) {
            val prev = causalBars[i - 1].close
            val curr = causalBars[i].close
            if (prev > 0.0 && curr > 0.0) {
                returns.add((curr - prev) / prev)
            }
        }
        if (returns.size < 5) return 0.28
        val annVol = sampleStdDev(returns) * sqrt(TRADING_DAYS_PER_YEAR)
        return if (annVol.isFinite()) annVol.coerceIn(0.12, 1.50) else 0.28
    }

    private fun computeSharpeAndSortino(dailyReturns: List<Double>): Pair<Double, Double> {
        if (dailyReturns.size < 5) return 0.0 to 0.0
        val rfDaily = DEFAULT_RISK_FREE_ANNUAL / TRADING_DAYS_PER_YEAR
        val meanDaily = dailyReturns.average()
        val excessMean = meanDaily - rfDaily
        val dailyStd = sampleStdDev(dailyReturns)

        val sharpe = if (dailyStd > 1e-9) {
            ((excessMean / dailyStd) * sqrt(TRADING_DAYS_PER_YEAR)).coerceIn(-10.0, 10.0)
        } else {
            0.0
        }

        val downsideSqMean = dailyReturns.map { r ->
            val diff = min(0.0, r - rfDaily)
            diff * diff
        }.average()
        val downsideStd = sqrt(downsideSqMean.coerceAtLeast(0.0))

        val sortino = if (downsideStd > 1e-9) {
            ((excessMean / downsideStd) * sqrt(TRADING_DAYS_PER_YEAR)).coerceIn(-15.0, 15.0)
        } else if (excessMean > 0.0) {
            5.0
        } else {
            0.0
        }

        return sharpe to sortino
    }

    private fun sampleStdDev(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        val variance = values.sumOf { (it - mean) * (it - mean) } / (values.size - 1).toDouble()
        return sqrt(variance.coerceAtLeast(0.0))
    }

    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
}
