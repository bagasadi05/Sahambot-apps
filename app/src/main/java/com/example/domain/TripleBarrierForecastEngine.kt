package com.example.domain

import com.example.data.remote.TripleBarrierForecastDto
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class TripleBarrierConfidenceTier(val code: String, val labelId: String) {
    TERKALIBRASI("TERKALIBRASI", "Terkalibrasi"),
    MODEST("MODEST", "Moderat"),
    SAMPEL_MINIM("SAMPEL_MINIM", "Sampel minim");

    companion object {
        fun fromCode(raw: String?): TripleBarrierConfidenceTier =
            entries.firstOrNull { it.code.equals(raw?.trim(), ignoreCase = true) } ?: SAMPEL_MINIM
    }
}

enum class TripleBarrierMatchTier(val code: String) {
    STRICT("STRICT"),
    TREND("TREND"),
    BASELINE("BASELINE")
}

data class TripleBarrierForecast(
    val horizonDays: Int,
    val probTpPct: Int,
    val probSlPct: Int,
    val probTimeoutPct: Int,
    val expectedR: Double,
    val rawSampleCount: Int,
    val tpHitCount: Int,
    val slHitCount: Int,
    val timeoutCount: Int,
    val medianResolveDays: Int,
    val matchTier: TripleBarrierMatchTier,
    val confidenceTier: TripleBarrierConfidenceTier
) {
    fun toDto(): TripleBarrierForecastDto = TripleBarrierForecastDto(
        horizonDays = horizonDays,
        probTpPct = probTpPct,
        probSlPct = probSlPct,
        probTimeoutPct = probTimeoutPct,
        expectedR = expectedR,
        rawSampleCount = rawSampleCount,
        medianResolveDays = medianResolveDays,
        matchTier = matchTier.code,
        confidenceTier = confidenceTier.code
    )
}

/**
 * Pure-JVM Swing (5-20 trading days) Triple-Barrier Calibrated Probability & Expected Value Engine.
 *
 * Evaluates strictly historical non-overlapping setups with zero look-ahead bias:
 * - Upper barrier: TP1 (proportional to current ATR-normalized TP distance, BEI tick rounded)
 * - Lower barrier: SL (proportional to current ATR-normalized SL distance, gap-down min(open, SL))
 * - Vertical barrier: Time-stop at [horizonDays] trading days (default 20 trading days)
 * - Conservative intraday tie-breaker: if a single candle touches both SL and TP1, SL wins.
 * - All returns net of official BEI transaction fees (0.15% buy + 0.25% sell).
 * - Bayesian Dirichlet shrinkage (k = 10) toward a neutral BEI swing prior prevents noisy 0%/100% flukes.
 */
object TripleBarrierForecastEngine {

    const val DEFAULT_SWING_HORIZON_DAYS = 20
    const val MIN_REQUIRED_BARS = 75
    const val PRIOR_STRENGTH_K = 10.0
    const val MIN_MODEST_SAMPLES = 6
    const val MIN_CALIBRATED_SAMPLES = 15

    private const val RSI_TOLERANCE = 14.0
    private const val VOL_TOLERANCE_PCT = 12.0
    private const val TRADING_DAYS_PER_YEAR = 252.0

    private enum class SwingTrendState {
        BULL_ALIGNED,
        PULLBACK_UPTREND,
        REBOUND_DOWNTREND,
        BEAR_ALIGNED
    }

    private enum class BarrierOutcome {
        TP,
        SL,
        TIMEOUT
    }

    private data class BarrierObservation(
        val outcome: BarrierOutcome,
        val netR: Double,
        val resolveDays: Int
    )

    private data class MartingalePrior(
        val pTp: Double,
        val pSl: Double,
        val pTimeout: Double
    )

    /**
     * Computes a zero-edge (martingale / Gambler's Ruin) prior matching asymmetric TP vs SL barriers:
     *   pTp0 = (1 - pTo0) * (1 / (1 + netRr))
     *   pSl0 = (1 - pTo0) * (netRr / (1 + netRr))
     * Guarantees E[R]_prior = pTp0 * netRr + pSl0 * (-1) + pTo0 * 0 = 0.00R exactly when n = 0.
     */
    private fun computeMartingalePrior(
        netRr: Double,
        slAtrMult: Double,
        tpAtrMult: Double,
        horizonDays: Int
    ): MartingalePrior {
        val safeRr = netRr.takeIf { it.isFinite() && it > 0.1 }?.coerceIn(0.3, 5.0) ?: 1.5
        val geoBarrierAtr = sqrt((slAtrMult * tpAtrMult).coerceAtLeast(0.5))
        val timeScale = (sqrt(horizonDays.toDouble().coerceAtLeast(5.0)) / 2.5).coerceAtLeast(0.5)
        val pTimeout = (0.28 * (geoBarrierAtr / timeScale)).coerceIn(0.12, 0.45)
        val resolveMass = 1.0 - pTimeout
        val pTp = resolveMass * (1.0 / (1.0 + safeRr))
        val pSl = resolveMass * (safeRr / (1.0 + safeRr))
        return MartingalePrior(pTp = pTp, pSl = pSl, pTimeout = pTimeout)
    }

    fun evaluate(
        bars: List<RawBar>,
        entryPrice: Double,
        stopLoss: Double,
        takeProfit1: Double,
        currentAtr: Double? = null,
        horizonDays: Int = DEFAULT_SWING_HORIZON_DAYS
    ): TripleBarrierForecast {
        val safeHorizon = horizonDays.coerceIn(5, 30)
        val cleanBars = bars.filter {
            it.open.isFinite() && it.open > 0.0 &&
                it.high.isFinite() && it.high > 0.0 &&
                it.low.isFinite() && it.low > 0.0 &&
                it.close.isFinite() && it.close > 0.0
        }

        val fallbackNetRr = computeSafeNetRr(entryPrice, stopLoss, takeProfit1)
        if (cleanBars.size < MIN_REQUIRED_BARS || !entryPrice.isFinite() || entryPrice <= 0.0) {
            val defaultPrior = computeMartingalePrior(
                netRr = fallbackNetRr,
                slAtrMult = 1.0,
                tpAtrMult = fallbackNetRr.coerceIn(1.0, 4.5),
                horizonDays = safeHorizon
            )
            return buildCalibratedResult(
                observations = emptyList(),
                horizonDays = safeHorizon,
                netRr = fallbackNetRr,
                prior = defaultPrior,
                matchTier = TripleBarrierMatchTier.BASELINE
            )
        }

        val closes = cleanBars.map { it.close }
        val sma20 = LocalAnalyticsEngine.computeSma(closes, 20)
        val sma50 = LocalAnalyticsEngine.computeSma(closes, 50)
        val rsi14 = LocalAnalyticsEngine.computeRsi14(closes, 14)
        val atr14 = LocalAnalyticsEngine.computeAtr14(cleanBars, 14)
        val vol20 = computeRollingVol20Pct(closes)

        val lastIdx = cleanBars.lastIndex
        val activeAtr = (currentAtr?.takeIf { it.isFinite() && it > 0.0 }
            ?: atr14[lastIdx]?.takeIf { it.isFinite() && it > 0.0 }
            ?: (entryPrice * 0.025))
            .coerceAtLeast(entryPrice * 0.005)

        val slAtrMult = if (stopLoss.isFinite() && stopLoss > 0.0 && stopLoss < entryPrice) {
            ((entryPrice - stopLoss) / activeAtr).coerceIn(0.6, 2.5)
        } else {
            1.0
        }
        val tpAtrMult = if (takeProfit1.isFinite() && takeProfit1 > entryPrice) {
            ((takeProfit1 - entryPrice) / activeAtr).coerceIn(1.0, 4.5)
        } else {
            2.0
        }

        val prior = computeMartingalePrior(
            netRr = fallbackNetRr,
            slAtrMult = slAtrMult,
            tpAtrMult = tpAtrMult,
            horizonDays = safeHorizon
        )

        val currentState = classifyTrend(closes[lastIdx], sma20[lastIdx], sma50[lastIdx])
        val currentRsi = rsi14[lastIdx]
        val currentVol = vol20[lastIdx]

        // Tier 1: Strict regime + RSI + Volatility similarity
        val strictObs = collectObservations(
            bars = cleanBars,
            sma20 = sma20,
            sma50 = sma50,
            rsi14 = rsi14,
            atr14 = atr14,
            vol20 = vol20,
            slAtrMult = slAtrMult,
            tpAtrMult = tpAtrMult,
            horizonDays = safeHorizon
        ) { idx ->
            val state = classifyTrend(cleanBars[idx].close, sma20[idx], sma50[idx])
            if (state != currentState) return@collectObservations false
            val r = rsi14[idx]
            val rsiOk = currentRsi == null || r == null || abs(r - currentRsi) <= RSI_TOLERANCE
            val v = vol20[idx]
            val volOk = currentVol == null || v == null || abs(v - currentVol) <= VOL_TOLERANCE_PCT
            rsiOk && volOk
        }

        if (strictObs.size >= MIN_MODEST_SAMPLES) {
            return buildCalibratedResult(
                observations = strictObs,
                horizonDays = safeHorizon,
                netRr = fallbackNetRr,
                prior = prior,
                matchTier = TripleBarrierMatchTier.STRICT
            )
        }

        // Tier 2: Same structural trend regime
        val trendObs = collectObservations(
            bars = cleanBars,
            sma20 = sma20,
            sma50 = sma50,
            rsi14 = rsi14,
            atr14 = atr14,
            vol20 = vol20,
            slAtrMult = slAtrMult,
            tpAtrMult = tpAtrMult,
            horizonDays = safeHorizon
        ) { idx ->
            classifyTrend(cleanBars[idx].close, sma20[idx], sma50[idx]) == currentState
        }

        if (trendObs.size >= MIN_MODEST_SAMPLES) {
            return buildCalibratedResult(
                observations = trendObs,
                horizonDays = safeHorizon,
                netRr = fallbackNetRr,
                prior = prior,
                matchTier = TripleBarrierMatchTier.TREND
            )
        }

        // Tier 3: Full non-overlapping stock baseline (still shrunk cleanly toward martingale prior)
        val baselineObs = collectObservations(
            bars = cleanBars,
            sma20 = sma20,
            sma50 = sma50,
            rsi14 = rsi14,
            atr14 = atr14,
            vol20 = vol20,
            slAtrMult = slAtrMult,
            tpAtrMult = tpAtrMult,
            horizonDays = safeHorizon
        ) { true }

        return buildCalibratedResult(
            observations = baselineObs,
            horizonDays = safeHorizon,
            netRr = fallbackNetRr,
            prior = prior,
            matchTier = TripleBarrierMatchTier.BASELINE
        )
    }

    /**
     * Maps calibrated Triple-Barrier probabilities into Bear (SL / downside drift) / Base (konsolidasi / TP1) / Bull (TP2)
     * scenario probabilities guaranteed to sum to 100 without inflating upside from sideways timeouts.
     */
    fun toScenarioProbabilities(
        forecast: TripleBarrierForecastDto?,
        fallbackTotal3Pin: Int
    ): Triple<Int, Int, Int> {
        if (forecast == null || forecast.rawSampleCount < MIN_MODEST_SAMPLES) {
            val bearProb = when {
                fallbackTotal3Pin >= 70 -> 20
                fallbackTotal3Pin >= 55 -> 30
                else -> 45
            }
            val bullProb = when {
                fallbackTotal3Pin >= 70 -> 35
                fallbackTotal3Pin >= 55 -> 25
                else -> 15
            }
            val baseProb = (100 - bearProb - bullProb).coerceAtLeast(0)
            return Triple(bearProb, baseProb, bullProb)
        }

        // Split timeout mass conservatively (40% downside drift into BEAR, 60% neutral/positive into BASE)
        val timeoutDownside = (forecast.probTimeoutPct.coerceAtLeast(0) * 0.40).roundToInt()
        val bearProb = (forecast.probSlPct + timeoutDownside).coerceIn(5, 85)
        val tpTotal = forecast.probTpPct.coerceIn(5, (95 - bearProb).coerceAtLeast(5))
        // Bull (TP2 extension) is a conservative conditional subset of TP1 hits (~42% of TP1 hits)
        val bullProb = (tpTotal * 0.42).roundToInt().coerceIn(5, (100 - bearProb - 5).coerceAtLeast(5))
        val baseProb = (100 - bearProb - bullProb).coerceAtLeast(0)
        return Triple(bearProb, baseProb, bullProb)
    }

    private fun collectObservations(
        bars: List<RawBar>,
        sma20: List<Double?>,
        sma50: List<Double?>,
        rsi14: List<Double?>,
        atr14: List<Double?>,
        vol20: List<Double?>,
        slAtrMult: Double,
        tpAtrMult: Double,
        horizonDays: Int,
        predicate: (Int) -> Boolean
    ): List<BarrierObservation> {
        val observations = mutableListOf<BarrierObservation>()
        // Ensure full forward horizon exists strictly before the current bar (zero look-ahead)
        val maxSignalIdx = bars.lastIndex - horizonDays - 1
        var idx = 50
        while (idx <= maxSignalIdx) {
            val atr = atr14[idx]
            if (sma20[idx] != null && sma50[idx] != null && atr != null && atr.isFinite() && atr > 0.0 && predicate(idx)) {
                val entryIdx = idx + 1
                val entryPx = BeiPricing.roundToBeiFraction(bars[entryIdx].open, BeiRoundingMode.NEAREST)
                if (entryPx > 0.0) {
                    val slPx = BeiPricing.roundToBeiFraction(
                        (entryPx - slAtrMult * atr).coerceAtLeast(entryPx * 0.85),
                        BeiRoundingMode.FLOOR
                    )
                    val tpPx = BeiPricing.roundToBeiFraction(
                        entryPx + tpAtrMult * atr,
                        BeiRoundingMode.CEIL
                    )
                    if (slPx < entryPx && tpPx > entryPx) {
                        val endIdx = min(entryIdx + horizonDays - 1, bars.lastIndex - 1)
                        var outcome = BarrierOutcome.TIMEOUT
                        var exitIdx = endIdx
                        var exitPx = bars[endIdx].close

                        for (j in entryIdx..endIdx) {
                            val b = bars[j]
                            // Conservative tie-breaker: SL checked first if same candle hits both SL & TP
                            if (b.low <= slPx) {
                                outcome = BarrierOutcome.SL
                                exitIdx = j
                                exitPx = min(b.open, slPx)
                                break
                            } else if (b.high >= tpPx) {
                                outcome = BarrierOutcome.TP
                                exitIdx = j
                                exitPx = tpPx
                                break
                            }
                        }

                        val buyCost = entryPx * (1.0 + BeiPricing.BUY_FEE_RATE)
                        val slProceeds = slPx * (1.0 - BeiPricing.SELL_FEE_RATE)
                        val riskPerShare = (buyCost - slProceeds).coerceAtLeast(entryPx * 0.005)
                        val exitProceeds = exitPx * (1.0 - BeiPricing.SELL_FEE_RATE)
                        val netR = ((exitProceeds - buyCost) / riskPerShare).coerceIn(-3.0, 5.0)
                        val resolveDays = (exitIdx - entryIdx + 1).coerceAtLeast(1)

                        observations.add(
                            BarrierObservation(
                                outcome = outcome,
                                netR = netR,
                                resolveDays = resolveDays
                            )
                        )
                        // Strictly non-overlapping: next setup can only start after barrier resolves
                        idx = exitIdx + 1
                        continue
                    }
                }
            }
            idx++
        }
        return observations
    }

    private fun buildCalibratedResult(
        observations: List<BarrierObservation>,
        horizonDays: Int,
        netRr: Double,
        prior: MartingalePrior,
        matchTier: TripleBarrierMatchTier
    ): TripleBarrierForecast {
        val n = observations.size
        val tpObs = observations.filter { it.outcome == BarrierOutcome.TP }
        val slObs = observations.filter { it.outcome == BarrierOutcome.SL }
        val toObs = observations.filter { it.outcome == BarrierOutcome.TIMEOUT }

        val denom = n.toDouble() + PRIOR_STRENGTH_K
        val pTp = (tpObs.size.toDouble() + prior.pTp * PRIOR_STRENGTH_K) / denom
        val pSl = (slObs.size.toDouble() + prior.pSl * PRIOR_STRENGTH_K) / denom
        val pTo = (toObs.size.toDouble() + prior.pTimeout * PRIOR_STRENGTH_K) / denom

        val probTpPct = (pTp * 100.0).roundToInt().coerceIn(1, 98)
        val probSlPct = (pSl * 100.0).roundToInt().coerceIn(1, (99 - probTpPct).coerceAtLeast(1))
        val probTimeoutPct = (100 - probTpPct - probSlPct).coerceAtLeast(0)

        // Shrunk per-outcome net R multiples (captures gap-down slippage on SL and drift on Timeout)
        val avgTpR = (tpObs.sumOf { it.netR } + 3.0 * netRr) / (tpObs.size.toDouble() + 3.0)
        val avgSlR = (slObs.sumOf { it.netR } + 3.0 * (-1.0)) / (slObs.size.toDouble() + 3.0)
        val avgTimeoutR = toObs.sumOf { it.netR } / (toObs.size.toDouble() + 4.0)
        val expectedR = (pTp * avgTpR + pSl * avgSlR + pTo * avgTimeoutR)
            .takeIf { it.isFinite() }
            ?.coerceIn(-2.0, 3.0)
            ?: 0.0

        val medianResolveDays = if (observations.isNotEmpty()) {
            val sortedDays = observations.map { it.resolveDays }.sorted()
            sortedDays[sortedDays.size / 2].coerceIn(1, horizonDays)
        } else {
            (horizonDays / 2).coerceAtLeast(5)
        }

        val confidenceTier = when {
            n >= MIN_CALIBRATED_SAMPLES -> TripleBarrierConfidenceTier.TERKALIBRASI
            n >= MIN_MODEST_SAMPLES -> TripleBarrierConfidenceTier.MODEST
            else -> TripleBarrierConfidenceTier.SAMPEL_MINIM
        }

        return TripleBarrierForecast(
            horizonDays = horizonDays,
            probTpPct = probTpPct,
            probSlPct = probSlPct,
            probTimeoutPct = probTimeoutPct,
            expectedR = expectedR,
            rawSampleCount = n,
            tpHitCount = tpObs.size,
            slHitCount = slObs.size,
            timeoutCount = toObs.size,
            medianResolveDays = medianResolveDays,
            matchTier = matchTier,
            confidenceTier = confidenceTier
        )
    }

    private fun computeSafeNetRr(entryPrice: Double, stopLoss: Double, takeProfit1: Double): Double {
        if (!entryPrice.isFinite() || !stopLoss.isFinite() || !takeProfit1.isFinite()) return 1.5
        if (entryPrice <= 0.0 || stopLoss <= 0.0 || stopLoss >= entryPrice || takeProfit1 <= entryPrice) return 1.5
        val rr = BeiPricing.calculateNetRiskReward(entryPrice, stopLoss, takeProfit1)
        return if (rr.isFinite() && rr > 0.1) rr.coerceIn(0.3, 5.0) else 1.5
    }

    private fun classifyTrend(close: Double, sma20: Double?, sma50: Double?): SwingTrendState {
        if (sma20 == null || sma50 == null) return SwingTrendState.PULLBACK_UPTREND
        return when {
            close >= sma20 && sma20 >= sma50 -> SwingTrendState.BULL_ALIGNED
            close < sma20 && sma20 >= sma50 -> SwingTrendState.PULLBACK_UPTREND
            close >= sma20 && sma20 < sma50 -> SwingTrendState.REBOUND_DOWNTREND
            else -> SwingTrendState.BEAR_ALIGNED
        }
    }

    private fun computeRollingVol20Pct(closes: List<Double>, window: Int = 20): List<Double?> {
        val result = MutableList<Double?>(closes.size) { null }
        if (closes.size <= window) return result
        val returns = DoubleArray(closes.size)
        for (i in 1 until closes.size) {
            val prev = closes[i - 1]
            returns[i] = if (prev > 0.0) (closes[i] - prev) / prev else 0.0
        }
        for (i in window until closes.size) {
            var sum = 0.0
            for (k in (i - window + 1)..i) sum += returns[k]
            val mean = sum / window.toDouble()
            var sqSum = 0.0
            for (k in (i - window + 1)..i) {
                val d = returns[k] - mean
                sqSum += d * d
            }
            val sd = sqrt(sqSum / (window - 1).coerceAtLeast(1).toDouble())
            val annPct = sd * sqrt(TRADING_DAYS_PER_YEAR) * 100.0
            if (annPct.isFinite()) result[i] = annPct
        }
        return result
    }
}
