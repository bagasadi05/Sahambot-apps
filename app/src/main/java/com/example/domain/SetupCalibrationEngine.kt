package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.local.RealizedTradeEntity
import java.util.Locale

enum class CalibrationConfidenceTier(val labelId: String) {
    INSUFFICIENT_SAMPLE("Sampel Belum Cukup"),
    LOW_CONFIDENCE("Keyakinan Rendah"),
    CALIBRATED("Terkalibrasi")
}

@Immutable
data class SetupCalibrationBucket(
    val setupType: String,
    val regime: String? = null,
    val sampleCount: Int,
    val wins: Int,
    val rawWinRate: Double? = null,
    val winRateShrunk: Double,
    val rawAvgR: Double? = null,
    val expectedRShrunk: Double,
    val confidenceTier: CalibrationConfidenceTier,
    val canAdjustSizing: Boolean,
    val statusLabel: String
)

@Immutable
data class SetupCalibrationReport(
    val totalTradesEvaluated: Int,
    val buckets: List<SetupCalibrationBucket>,
    val setupRegimeBuckets: List<SetupCalibrationBucket> = emptyList(),
    val counterfactualObservedN: Int = 0,
    val minCounterfactualN: Int = SetupCalibrationEngine.MIN_COUNTERFACTUAL_N,
    val isEnforcementReady: Boolean = false,
    val counterfactualStatusLabel: String = "Shadow Mode (0/${SetupCalibrationEngine.MIN_COUNTERFACTUAL_N} observasi counterfactual)"
) {
    fun bucketFor(setupType: String, regime: String? = null): SetupCalibrationBucket? {
        val normSetup = SetupCalibrationEngine.normalizeSetupType(setupType)
        val normRegime = SetupCalibrationEngine.normalizeRegime(regime)
        if (normRegime != null) {
            val sliced = setupRegimeBuckets.firstOrNull {
                it.setupType == normSetup &&
                    it.regime == normRegime &&
                    it.sampleCount >= SetupCalibrationEngine.MIN_CALIBRATED_N
            }
            if (sliced != null) return sliced
        }
        return buckets.firstOrNull { it.setupType == normSetup }
    }
}

/**
 * Pure-JVM Conservative Probabilistic Calibration Engine (Master Plan Workstream 3A, v23.3).
 *
 * - Pooled prior: p0 = 0.45, shrinkage k = 15.
 * - N < 15: INSUFFICIENT_SAMPLE, winRateShrunk = p0, expectedRShrunk = 0.0, canAdjustSizing = false,
 *   label "Sampel belum cukup (N/15) — kalibrasi belum aktif".
 * - 15 <= N < 30: Beta-Binomial shrinkage p_shrunk = (wins + p0 * k) / (N + k), expectedRShrunk,
 *   confidenceTier = LOW_CONFIDENCE, canAdjustSizing = false (forbidden to increase lot size).
 * - N >= 30: confidenceTier = CALIBRATED (supports setup & setup x regime slicing), canAdjustSizing = true.
 * - Counterfactual readiness: counts unique RealizedTradeEntity rows with non-blank
 *   activeOverlayWarningsJson and finite rMultiple (isEnforcementReady = counterfactualObservedN >= 30).
 */
object SetupCalibrationEngine {

    const val POOLED_PRIOR_WIN_RATE = 0.45
    const val POOLED_PRIOR_EXPECTED_R = 0.0
    const val SHRINKAGE_K = 15.0
    const val MIN_LOW_CONFIDENCE_N = 15
    const val MIN_CALIBRATED_N = 30
    const val MIN_COUNTERFACTUAL_N = 30

    const val SETUP_LAYAK = "LAYAK"
    const val SETUP_TAKTIS = "TAKTIS"
    const val SETUP_MANUAL = "MANUAL"

    private val ORDERED_SETUPS = listOf(SETUP_LAYAK, SETUP_TAKTIS, SETUP_MANUAL)

    fun normalizeSetupType(raw: String?): String {
        val u = raw.orEmpty().trim().uppercase(Locale.US)
        return when {
            u.contains("TAKTIS") || u.contains("TACTICAL") -> SETUP_TAKTIS
            u.contains("LAYAK") || u == "BUY" || u.contains("REGULAR") || u.contains("ACCUMULATE") -> SETUP_LAYAK
            else -> SETUP_MANUAL
        }
    }

    fun normalizeRegime(raw: String?): String? {
        val u = raw.orEmpty().trim().uppercase(Locale.US)
        if (u.isEmpty()) return null
        return when {
            u.contains("RISK_OFF") || u.contains("RISK-OFF") || u.contains("BEAR") || u.contains("DEFENSIF") -> "RISK_OFF"
            u.contains("RISK_ON") || u.contains("RISK-ON") || u.contains("BULL") -> "RISK_ON"
            u.contains("NETRAL") || u.contains("NEUTRAL") -> "NETRAL"
            else -> u
        }
    }

    fun evaluate(
        trades: List<RealizedTradeEntity>,
        pooledPriorWinRate: Double = POOLED_PRIOR_WIN_RATE,
        shrinkageK: Double = SHRINKAGE_K
    ): SetupCalibrationReport {
        val safePrior = pooledPriorWinRate.takeIf { it.isFinite() }?.coerceIn(0.05, 0.95) ?: POOLED_PRIOR_WIN_RATE
        val safeK = shrinkageK.takeIf { it.isFinite() && it > 0.0 } ?: SHRINKAGE_K

        val bySetup = trades.groupBy { normalizeSetupType(it.setupType) }
        val setupBuckets = ORDERED_SETUPS.map { setup ->
            evaluateBucket(
                setupType = setup,
                trades = bySetup[setup].orEmpty(),
                regime = null,
                pooledPriorWinRate = safePrior,
                shrinkageK = safeK
            )
        }

        val bySetupRegime = trades
            .mapNotNull { trade ->
                val regime = normalizeRegime(trade.regimeAtEntry) ?: return@mapNotNull null
                (normalizeSetupType(trade.setupType) to regime) to trade
            }
            .groupBy({ it.first }, { it.second })

        val setupRegimeBuckets = bySetupRegime.entries
            .sortedWith(
                compareBy<Map.Entry<Pair<String, String>, List<RealizedTradeEntity>>> {
                    ORDERED_SETUPS.indexOf(it.key.first).let { idx -> if (idx >= 0) idx else 99 }
                }.thenBy { it.key.second }
            )
            .map { (key, groupTrades) ->
                evaluateBucket(
                    setupType = key.first,
                    trades = groupTrades,
                    regime = key.second,
                    pooledPriorWinRate = safePrior,
                    shrinkageK = safeK
                )
            }

        val counterfactualObservedN = countUniqueCounterfactualObservations(trades)
        val isEnforcementReady = counterfactualObservedN >= MIN_COUNTERFACTUAL_N
        val counterfactualStatusLabel = if (isEnforcementReady) {
            "Siap Enforcement ($counterfactualObservedN/$MIN_COUNTERFACTUAL_N trade)"
        } else {
            "Shadow Mode ($counterfactualObservedN/$MIN_COUNTERFACTUAL_N observasi counterfactual)"
        }

        return SetupCalibrationReport(
            totalTradesEvaluated = trades.size,
            buckets = setupBuckets,
            setupRegimeBuckets = setupRegimeBuckets,
            counterfactualObservedN = counterfactualObservedN,
            minCounterfactualN = MIN_COUNTERFACTUAL_N,
            isEnforcementReady = isEnforcementReady,
            counterfactualStatusLabel = counterfactualStatusLabel
        )
    }

    fun evaluateBucket(
        setupType: String,
        trades: List<RealizedTradeEntity>,
        regime: String? = null,
        pooledPriorWinRate: Double = POOLED_PRIOR_WIN_RATE,
        shrinkageK: Double = SHRINKAGE_K
    ): SetupCalibrationBucket {
        val normSetup = normalizeSetupType(setupType)
        val normRegime = normalizeRegime(regime)
        val safePrior = pooledPriorWinRate.takeIf { it.isFinite() }?.coerceIn(0.05, 0.95) ?: POOLED_PRIOR_WIN_RATE
        val safeK = shrinkageK.takeIf { it.isFinite() && it > 0.0 } ?: SHRINKAGE_K

        val n = trades.size
        val wins = trades.count { isWinningTrade(it) }
        val rawWinRate = if (n > 0) wins.toDouble() / n.toDouble() else null

        val finiteRs = trades.mapNotNull { it.rMultiple?.takeIf { r -> r.isFinite() } }
        val rawAvgR = if (finiteRs.isNotEmpty()) finiteRs.average() else null

        return when {
            n < MIN_LOW_CONFIDENCE_N -> {
                SetupCalibrationBucket(
                    setupType = normSetup,
                    regime = normRegime,
                    sampleCount = n,
                    wins = wins,
                    rawWinRate = rawWinRate,
                    winRateShrunk = safePrior,
                    rawAvgR = rawAvgR,
                    expectedRShrunk = POOLED_PRIOR_EXPECTED_R,
                    confidenceTier = CalibrationConfidenceTier.INSUFFICIENT_SAMPLE,
                    canAdjustSizing = false,
                    statusLabel = "Sampel belum cukup ($n/$MIN_LOW_CONFIDENCE_N) — kalibrasi belum aktif"
                )
            }

            n < MIN_CALIBRATED_N -> {
                val winRateShrunk = ((wins.toDouble() + safePrior * safeK) / (n.toDouble() + safeK))
                    .coerceIn(0.0, 1.0)
                val expectedRShrunk = if (finiteRs.isNotEmpty()) {
                    (finiteRs.sum() + POOLED_PRIOR_EXPECTED_R * safeK) / (finiteRs.size.toDouble() + safeK)
                } else {
                    POOLED_PRIOR_EXPECTED_R
                }
                SetupCalibrationBucket(
                    setupType = normSetup,
                    regime = normRegime,
                    sampleCount = n,
                    wins = wins,
                    rawWinRate = rawWinRate,
                    winRateShrunk = winRateShrunk,
                    rawAvgR = rawAvgR,
                    expectedRShrunk = expectedRShrunk,
                    confidenceTier = CalibrationConfidenceTier.LOW_CONFIDENCE,
                    canAdjustSizing = false,
                    statusLabel = "Keyakinan Rendah ($n/$MIN_CALIBRATED_N) — estimasi tersusut aktif, dilarang naikkan lot"
                )
            }

            else -> {
                val winRateShrunk = ((wins.toDouble() + safePrior * safeK) / (n.toDouble() + safeK))
                    .coerceIn(0.0, 1.0)
                val expectedRShrunk = if (finiteRs.isNotEmpty()) {
                    (finiteRs.sum() + POOLED_PRIOR_EXPECTED_R * safeK) / (finiteRs.size.toDouble() + safeK)
                } else {
                    POOLED_PRIOR_EXPECTED_R
                }
                SetupCalibrationBucket(
                    setupType = normSetup,
                    regime = normRegime,
                    sampleCount = n,
                    wins = wins,
                    rawWinRate = rawWinRate,
                    winRateShrunk = winRateShrunk,
                    rawAvgR = rawAvgR,
                    expectedRShrunk = expectedRShrunk,
                    confidenceTier = CalibrationConfidenceTier.CALIBRATED,
                    canAdjustSizing = true,
                    statusLabel = "Terkalibrasi ($n trade) — estimasi probabilistik aktif"
                )
            }
        }
    }

    fun countUniqueCounterfactualObservations(trades: List<RealizedTradeEntity>): Int {
        val seenKeys = HashSet<String>()
        for (trade in trades) {
            val hasOverlaySnapshot = !trade.activeOverlayWarningsJson.isNullOrBlank()
            val hasFiniteR = trade.rMultiple != null && trade.rMultiple.isFinite()
            if (!hasOverlaySnapshot || !hasFiniteR) continue
            val key = if (trade.id > 0L) {
                "id:${trade.id}"
            } else {
                "${trade.ticker.trim().uppercase(Locale.US)}|${trade.buyDateWib}|${trade.sellDateWib}|${trade.closedAt}|${trade.entryPrice}|${trade.exitPrice}"
            }
            seenKeys += key
        }
        return seenKeys.size
    }

    private fun isWinningTrade(trade: RealizedTradeEntity): Boolean {
        val r = trade.rMultiple
        if (r != null && r.isFinite()) return r > 0.0
        return trade.realizedPnlIdr.isFinite() && trade.realizedPnlIdr > 0.0
    }
}
