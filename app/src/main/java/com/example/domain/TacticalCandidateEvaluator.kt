package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import kotlin.math.roundToInt

@Immutable
data class TacticalCandidate(
    val item: ScreenerItemDto,
    val signalLabel: String = TacticalCandidateEvaluator.SIGNAL_LABEL_TACTICAL,
    val recommendedLotScale: Double,
    val lotScaleLabel: String,
    val tightStopLossNote: String,
    val regimeVetoReason: String,
    val effectiveRawPower: Int,
    val rsIhsg20d: Double
)

@Immutable
data class TacticalEvaluationSummary(
    val isRiskOffRegime: Boolean = false,
    val regimeStatus: String? = null,
    val regimeLabel: String? = null,
    val regimeExposureScale: Double? = null,
    val primaryRegimeVetoReason: String? = null,
    val totalUniverseCount: Int = 0,
    val regularBuyCount: Int = 0,
    val regimeVetoedHighPowerCount: Int = 0,
    val regimeOnlyVetoedHighPowerCount: Int = 0,
    val candidates: List<TacticalCandidate> = emptyList(),
    val disclaimer: String = DEFAULT_DISCLAIMER
) {
    companion object {
        const val DEFAULT_DISCLAIMER =
            "Beli Berisiko (Pasar Turun): pakai 25–50% lot normal dan disiplin batas rugi ketat."
        val EMPTY = TacticalEvaluationSummary()
    }
}

object TacticalCandidateEvaluator {
    const val SIGNAL_LABEL_TACTICAL = "TACTICAL"
    const val DEFAULT_MIN_RAW_POWER = 65
    const val DEFAULT_MAX_CANDIDATES = 5
    const val MIN_LOT_SCALE = 0.25
    const val MAX_LOT_SCALE = 0.50

    private const val RISK_OFF_EXPOSURE_THRESHOLD = 0.45

    fun isRiskOffRegime(
        regime: RegimeResponse?,
        screenerRegime: String? = null
    ): Boolean {
        val exposure = regime?.exposureScale
        if (exposure != null && exposure.isFinite() && exposure <= RISK_OFF_EXPOSURE_THRESHOLD) {
            return true
        }
        val textFields = listOfNotNull(regime?.status, regime?.label, screenerRegime)
        return textFields.any { raw ->
            val upper = raw.trim().uppercase()
            upper.contains("BEAR") ||
                upper.contains("RISK_OFF") ||
                upper.contains("RISK-OFF") ||
                upper.contains("DEFENSIVE") ||
                upper.contains("DEFENSIF") ||
                upper.contains("PASAR TURUN") ||
                upper.contains("CRASH")
        }
    }

    fun isRegimeVetoReason(reason: String): Boolean {
        val norm = reason.trim().lowercase()
        if (norm.isEmpty()) return false
        val mentionsRegime = norm.contains("regime") ||
            norm.contains("rezim") ||
            norm.contains("ihsg")
        val mentionsRiskOff = norm.contains("bearish") ||
            norm.contains("defensif") ||
            norm.contains("defensive") ||
            norm.contains("risk-off") ||
            norm.contains("risk_off") ||
            norm.contains("tahan beli") ||
            norm.contains("turun")
        return mentionsRegime && mentionsRiskOff
    }

    fun hasOnlyRegimeVeto(item: ScreenerItemDto): Boolean {
        val reasons = item.vetoReasons
        if (reasons.isEmpty()) return false
        return reasons.all { isRegimeVetoReason(it) }
    }

    fun computeRecommendedLotScale(
        rawPower: Int,
        rsIhsg20d: Double,
        regimeExposureScale: Double? = null
    ): Double {
        val safeRs = if (rsIhsg20d.isFinite()) rsIhsg20d else 0.0
        var scale = when {
            rawPower >= 75 && safeRs >= 5.0 -> 0.50
            rawPower >= 75 -> 0.40
            rawPower >= 70 -> 0.35
            else -> 0.25
        }
        if (regimeExposureScale != null && regimeExposureScale.isFinite() && regimeExposureScale < 0.35) {
            scale = minOf(scale, 0.35)
        }
        return scale.coerceIn(MIN_LOT_SCALE, MAX_LOT_SCALE)
    }

    fun evaluate(
        items: List<ScreenerItemDto>,
        regime: RegimeResponse?,
        screenerRegime: String? = null,
        minRawPower: Int = DEFAULT_MIN_RAW_POWER,
        maxCandidates: Int = DEFAULT_MAX_CANDIDATES
    ): TacticalEvaluationSummary {
        val totalUniverseCount = items.size
        val regularBuyCount = items.count { isRegularBuyVerdict(it.verdict) }
        val effectiveRegimeStatus = regime?.status?.takeIf { it.isNotBlank() }
            ?: screenerRegime?.takeIf { it.isNotBlank() }

        if (!isRiskOffRegime(regime, screenerRegime)) {
            return TacticalEvaluationSummary(
                isRiskOffRegime = false,
                regimeStatus = effectiveRegimeStatus,
                regimeLabel = regime?.label,
                regimeExposureScale = regime?.exposureScale,
                primaryRegimeVetoReason = null,
                totalUniverseCount = totalUniverseCount,
                regularBuyCount = regularBuyCount,
                regimeVetoedHighPowerCount = 0,
                regimeOnlyVetoedHighPowerCount = 0,
                candidates = emptyList()
            )
        }

        val regimeVetoReasonCounts = LinkedHashMap<String, Int>()
        var regimeVetoedHighPowerCount = 0
        var regimeOnlyVetoedHighPowerCount = 0

        for (item in items) {
            val matchedReasons = item.vetoReasons
                .map { it.trim() }
                .filter { isRegimeVetoReason(it) }
            for (reason in matchedReasons) {
                regimeVetoReasonCounts[reason] = (regimeVetoReasonCounts[reason] ?: 0) + 1
            }
            val rawPower = effectiveRawPower(item)
            if (rawPower >= minRawPower && matchedReasons.isNotEmpty()) {
                regimeVetoedHighPowerCount++
                if (hasOnlyRegimeVeto(item)) {
                    regimeOnlyVetoedHighPowerCount++
                }
            }
        }

        val primaryRegimeVetoReason = regimeVetoReasonCounts.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, Int>> { it.value }
                    .thenBy { it.key }
            )
            .firstOrNull()
            ?.key
            ?: regime?.reason?.takeIf { it.isNotBlank() }

        val cap = maxCandidates.coerceIn(1, DEFAULT_MAX_CANDIDATES)
        val candidates = items
            .asSequence()
            .filter { item ->
                val rawPower = effectiveRawPower(item)
                val rs = item.rsIhsg20d
                hasOnlyRegimeVeto(item) &&
                    !isAvoidVerdict(item.verdict) &&
                    !isRegularBuyVerdict(item.verdict) &&
                    rawPower >= minRawPower &&
                    rs != null &&
                    rs.isFinite() &&
                    rs > 0.0
            }
            .sortedWith(
                compareByDescending<ScreenerItemDto> { effectiveRawPower(it) }
                    .thenByDescending { it.rsIhsg20d ?: Double.NEGATIVE_INFINITY }
                    .thenByDescending { it.netRiskReward?.takeIf { rr -> rr.isFinite() } ?: Double.NEGATIVE_INFINITY }
                    .thenBy { it.ticker.uppercase() }
            )
            .take(cap)
            .map { item ->
                val rawPower = effectiveRawPower(item)
                val rs = item.rsIhsg20d ?: 0.0
                val lotScale = computeRecommendedLotScale(
                    rawPower = rawPower,
                    rsIhsg20d = rs,
                    regimeExposureScale = regime?.exposureScale
                )
                val lotPct = (lotScale * 100.0).roundToInt()
                val matchedReason = item.vetoReasons
                    .firstOrNull { isRegimeVetoReason(it) }
                    ?.trim()
                    .orEmpty()
                TacticalCandidate(
                    item = item,
                    signalLabel = SIGNAL_LABEL_TACTICAL,
                    recommendedLotScale = lotScale,
                    lotScaleLabel = "$lotPct% LOT",
                    tightStopLossNote = buildTightStopLossNote(item),
                    regimeVetoReason = matchedReason,
                    effectiveRawPower = rawPower,
                    rsIhsg20d = rs
                )
            }
            .toList()

        return TacticalEvaluationSummary(
            isRiskOffRegime = true,
            regimeStatus = effectiveRegimeStatus,
            regimeLabel = regime?.label,
            regimeExposureScale = regime?.exposureScale,
            primaryRegimeVetoReason = primaryRegimeVetoReason,
            totalUniverseCount = totalUniverseCount,
            regularBuyCount = regularBuyCount,
            regimeVetoedHighPowerCount = regimeVetoedHighPowerCount,
            regimeOnlyVetoedHighPowerCount = regimeOnlyVetoedHighPowerCount,
            candidates = candidates
        )
    }

    private fun effectiveRawPower(item: ScreenerItemDto): Int {
        return item.rawPower ?: item.powerScore ?: 0
    }

    private fun isRegularBuyVerdict(verdict: String?): Boolean {
        val u = verdict.orEmpty().uppercase()
        return u.contains("BUY") || u.contains("LAYAK") || u.contains("ACCUMULATE")
    }

    private fun isAvoidVerdict(verdict: String?): Boolean {
        val u = verdict.orEmpty().uppercase()
        return u.contains("HINDARI") || u.contains("AVOID") || u.contains("SELL")
    }

    private fun buildTightStopLossNote(item: ScreenerItemDto): String {
        val sl = item.stopLoss?.takeIf { it.isFinite() && it > 0.0 }
            ?: return "Terapkan SL ketat 3-5% di bawah harga beli; disiplin cut loss"
        val slText = BeiPricing.formatPriceIdr(sl)
        val refPrice = item.entryPrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: item.price?.takeIf { it.isFinite() && it > 0.0 }
        if (refPrice != null && refPrice > sl) {
            val distPct = ((refPrice - sl) / refPrice) * 100.0
            if (distPct.isFinite() && distPct > 0.0) {
                return "SL ketat $slText (-${BeiPricing.formatDecimal(distPct, "%")}); disiplin cut loss"
            }
        }
        return "SL ketat $slText; disiplin cut loss"
    }
}
