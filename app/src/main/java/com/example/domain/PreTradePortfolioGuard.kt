package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.local.PortfolioPositionEntity
import com.example.data.remote.RegimeResponse
import java.util.Locale

@Immutable
data class PreTradeGuardWarning(
    val code: String,
    val title: String,
    val explanation: String,
    val severity: String = "MEDIUM"
)

@Immutable
data class PreTradePortfolioGuardResult(
    val candidateTicker: String,
    val candidateSector: IdxIcSector,
    val isRiskOff: Boolean,
    val betaLimit: Double,
    val currentInvestedPct: Double,
    val currentBetaExposure: Double,
    val marginalDeltaBeta: Double,
    val postTradeBetaExposure: Double,
    val isBetaExposureBreached: Boolean,
    val maxPairwiseCorrelation: Double? = null,
    val correlatedTicker: String? = null,
    val isCorrelationWarning: Boolean = false,
    val currentSectorWeightPct: Double,
    val postTradeSectorWeightPct: Double,
    val isSectorCapBreached: Boolean,
    val warnings: List<PreTradeGuardWarning> = emptyList(),
    val summaryLine: String,
    val portfolioDrawdownPct: Double = 0.0,
    val isKillSwitchTriggered: Boolean = false
) {
    val hasAnyWarning: Boolean
        get() = warnings.isNotEmpty()
}

/**
 * Pure-JVM Pre-Trade Portfolio Risk Guard (Master Plan Workstream 3B, v23.3).
 *
 * Evaluates a candidate buy against active matched portfolio positions, total capital,
 * IHSG regime, and optional pairwise correlations/betas:
 * - Beta-Adjusted Exposure: sum(w_i * beta_i) * investedPct + marginal delta-beta > 1.0x (Risk-On) or > 0.5x (Risk-Off).
 * - Pairwise Correlation Warning: max(corr(candidate, held_i)) >= 0.70 (with correlatedTicker).
 * - Post-Trade Sector Cap: postTradeSectorWeightPct > 40.0%.
 */
object PreTradePortfolioGuard {

    const val BETA_LIMIT_RISK_ON = 1.0
    const val BETA_LIMIT_RISK_OFF = 0.5
    const val CORRELATION_WARNING_THRESHOLD = 0.70
    const val SECTOR_CAP_PCT = 40.0
    const val KILL_SWITCH_DRAWDOWN_PCT = 15.0
    const val DEFAULT_BETA = 1.0

    const val CODE_DRAWDOWN_KILL_SWITCH = "DRAWDOWN_KILL_SWITCH"
    const val CODE_BETA_EXPOSURE = "BETA_EXPOSURE"
    const val CODE_PAIRWISE_CORRELATION = "PAIRWISE_CORRELATION"
    const val CODE_SECTOR_CAP = "SECTOR_CAP"

    fun evaluate(
        candidateTicker: String,
        candidateSectorRaw: String? = null,
        candidateOrderValueIdr: Double,
        openPositions: List<PortfolioPositionEntity>,
        totalCapitalIdr: Double,
        regime: RegimeResponse? = null,
        portfolioRisk: PortfolioRiskAnalytics? = null,
        candidateBeta: Double? = null,
        tickerBetas: Map<String, Double> = emptyMap(),
        pairwiseCorrelations: Map<String, Double> = emptyMap(),
        sectorByTicker: Map<String, IdxIcSector> = emptyMap()
    ): PreTradePortfolioGuardResult {
        val normCandidate = normalizeTicker(candidateTicker)
        val normBetas = tickerBetas.entries
            .mapNotNull { (k, v) ->
                val nk = normalizeTicker(k)
                if (nk.isNotEmpty() && v.isFinite() && v > 0.0) nk to v else null
            }
            .toMap()
        val normCorrs = pairwiseCorrelations.entries
            .mapNotNull { (k, v) ->
                val nk = normalizeTicker(k)
                if (nk.isNotEmpty() && v.isFinite()) nk to v.coerceIn(-1.0, 1.0) else null
            }
            .toMap()
        val normSectors = sectorByTicker.entries
            .mapNotNull { (k, v) ->
                val nk = normalizeTicker(k)
                if (nk.isNotEmpty()) nk to v else null
            }
            .toMap()

        val candidateSector = candidateSectorRaw
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { IdxIcSector.fromRawSector(it) }
            ?: normSectors[normCandidate]
            ?: IdxIcSector.fromRawSector(IdxSyariahUniverse.findMeta(normCandidate)?.sector)

        val matchedPositions = openPositions.filter { pos ->
            pos.status.equals("MATCHED", ignoreCase = true) &&
                pos.lots > 0 &&
                pos.entryPrice.isFinite() &&
                pos.entryPrice > 0.0
        }

        val positionValues = matchedPositions.map { pos ->
            val t = normalizeTicker(pos.ticker)
            val markPrice = pos.lastPrice?.takeIf { it.isFinite() && it > 0.0 } ?: pos.entryPrice
            val valueIdr = pos.lots.toDouble() * BeiPricing.SHARES_PER_LOT.toDouble() * markPrice
            val sector = normSectors[t]
                ?: IdxIcSector.fromRawSector(IdxSyariahUniverse.findMeta(t)?.sector)
            Triple(t, valueIdr.coerceAtLeast(0.0), sector)
        }

        val currentInvestedIdr = positionValues.sumOf { it.second }
        val safeOrderValueIdr = candidateOrderValueIdr.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val safeCapitalIdr = totalCapitalIdr.takeIf { it.isFinite() && it > 0.0 }
            ?: maxOf(currentInvestedIdr + safeOrderValueIdr, 1.0)

        val currentInvestedFrac = currentInvestedIdr / safeCapitalIdr
        val currentInvestedPct = currentInvestedFrac * 100.0

        val fallbackPortfolioBeta = portfolioRisk?.betaVsIhsg
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?: DEFAULT_BETA

        // Beta-Adjusted Exposure = sum(w_i * beta_i) * investedFrac + marginalDeltaBeta
        val weightedPortfolioBeta = if (currentInvestedIdr > 0.0) {
            positionValues.sumOf { (ticker, valueIdr, _) ->
                val weightInInvested = valueIdr / currentInvestedIdr
                val beta = normBetas[ticker] ?: fallbackPortfolioBeta
                weightInInvested * beta
            }
        } else {
            0.0
        }
        val currentBetaExposure = weightedPortfolioBeta * currentInvestedFrac

        val resolvedCandidateBeta = candidateBeta?.takeIf { it.isFinite() && it > 0.0 }
            ?: normBetas[normCandidate]
            ?: DEFAULT_BETA
        val marginalDeltaBeta = (safeOrderValueIdr / safeCapitalIdr) * resolvedCandidateBeta
        val postTradeBetaExposure = currentBetaExposure + marginalDeltaBeta

        val isRiskOff = TacticalCandidateEvaluator.isRiskOffRegime(regime)
        val betaLimit = if (isRiskOff) BETA_LIMIT_RISK_OFF else BETA_LIMIT_RISK_ON
        val isBetaExposureBreached = postTradeBetaExposure > betaLimit

        // Pairwise Correlation Warning against active held tickers (excluding candidate itself)
        val heldTickers = positionValues
            .map { it.first }
            .filter { it.isNotEmpty() && it != normCandidate }
            .distinct()

        var maxCorr: Double? = null
        var maxCorrTicker: String? = null
        for (held in heldTickers) {
            val corr = normCorrs[held] ?: lookupMatrixCorrelation(portfolioRisk, normCandidate, held)
            if (corr != null && corr.isFinite()) {
                if (maxCorr == null || corr > maxCorr) {
                    maxCorr = corr
                    maxCorrTicker = held
                }
            }
        }
        val isCorrelationWarning = maxCorr != null && maxCorr >= CORRELATION_WARNING_THRESHOLD

        // Post-Trade Sector Cap (> 40%)
        val currentSectorValueIdr = positionValues
            .filter { it.third == candidateSector }
            .sumOf { it.second }
        val preDenominator = maxOf(safeCapitalIdr, currentInvestedIdr)
        val postDenominator = maxOf(safeCapitalIdr, currentInvestedIdr + safeOrderValueIdr)
        val currentSectorWeightPct = if (preDenominator > 0.0) {
            (currentSectorValueIdr / preDenominator) * 100.0
        } else {
            0.0
        }
        val postTradeSectorWeightPct = if (postDenominator > 0.0) {
            ((currentSectorValueIdr + safeOrderValueIdr) / postDenominator) * 100.0
        } else {
            0.0
        }
        val isSectorCapBreached = postTradeSectorWeightPct > SECTOR_CAP_PCT

        // Portfolio Drawdown Kill-Switch (hard limit in code: unrealized drawdown >= 15% of capital)
        val totalCostBasisIdr = matchedPositions.sumOf { pos ->
            pos.lots.toDouble() * BeiPricing.SHARES_PER_LOT.toDouble() * pos.entryPrice
        }
        val unrealizedPnlIdr = currentInvestedIdr - totalCostBasisIdr
        val portfolioDrawdownPct = if (unrealizedPnlIdr < 0.0 && safeCapitalIdr > 0.0) {
            ((-unrealizedPnlIdr) / safeCapitalIdr) * 100.0
        } else {
            0.0
        }
        val isKillSwitchTriggered = portfolioDrawdownPct >= KILL_SWITCH_DRAWDOWN_PCT

        val warnings = buildList {
            if (isKillSwitchTriggered) {
                add(
                    PreTradeGuardWarning(
                        code = CODE_DRAWDOWN_KILL_SWITCH,
                        title = "Kill-Switch Portofolio Aktif (Drawdown -${fmt1(portfolioDrawdownPct)}%)",
                        explanation = "Unrealized drawdown portofolio mencapai -${fmt1(portfolioDrawdownPct)}% " +
                            "(melewati batas keras ${fmt1(KILL_SWITCH_DRAWDOWN_PCT)}%) — tahan seluruh entry baru, " +
                            "evaluasi posisi terbuka, dan perkecil ukuran lot sebelum masuk kembali.",
                        severity = "CRITICAL"
                    )
                )
            }
            if (isBetaExposureBreached) {
                val regimeText = if (isRiskOff) "Risk-Off" else "Risk-On"
                add(
                    PreTradeGuardWarning(
                        code = CODE_BETA_EXPOSURE,
                        title = "Beta-Adjusted Exposure Tinggi (${fmt2(postTradeBetaExposure)}x > ${fmt1(betaLimit)}x)",
                        explanation = "Paparan risiko beta portofolio pasca-beli mencapai ${fmt2(postTradeBetaExposure)}x (batas ${fmt1(betaLimit)}x pada rezim $regimeText) — pertimbangkan memangkas lot atau menahan entry baru."
                    )
                )
            }
            if (isCorrelationWarning && maxCorrTicker != null) {
                add(
                    PreTradeGuardWarning(
                        code = CODE_PAIRWISE_CORRELATION,
                        title = "Korelasi Tinggi dengan $maxCorrTicker (${fmt2(maxCorr)})",
                        explanation = "Korelasi $normCandidate dengan posisi aktif $maxCorrTicker mencapai ${fmt2(maxCorr)} (>= 0.70) — risiko portofolio bergerak searah dan terkonsentrasi terlalu tinggi."
                    )
                )
            }
            if (isSectorCapBreached) {
                add(
                    PreTradeGuardWarning(
                        code = CODE_SECTOR_CAP,
                        title = "Konsentrasi Sektor ${candidateSector.labelId} (${fmt1(postTradeSectorWeightPct)}% > 40%)",
                        explanation = "Bobot sektor ${candidateSector.labelId} pasca-beli mencapai ${fmt1(postTradeSectorWeightPct)}% (> 40%) — batasi penambahan agar risiko sektoral tetap terdiversifikasi."
                    )
                )
            }
        }

        val corrSummary = if (maxCorr != null && maxCorrTicker != null) {
            "Korelasi maks ${fmt2(maxCorr)} ($maxCorrTicker)"
        } else {
            "Korelasi N/A"
        }
        val summaryLine = "Beta pasca-beli ${fmt2(postTradeBetaExposure)}x (batas ${fmt1(betaLimit)}x) • " +
            "$corrSummary • Sektor ${candidateSector.labelId} ${fmt1(postTradeSectorWeightPct)}%"

        return PreTradePortfolioGuardResult(
            candidateTicker = normCandidate,
            candidateSector = candidateSector,
            isRiskOff = isRiskOff,
            betaLimit = betaLimit,
            currentInvestedPct = currentInvestedPct,
            currentBetaExposure = currentBetaExposure,
            marginalDeltaBeta = marginalDeltaBeta,
            postTradeBetaExposure = postTradeBetaExposure,
            isBetaExposureBreached = isBetaExposureBreached,
            maxPairwiseCorrelation = maxCorr,
            correlatedTicker = maxCorrTicker,
            isCorrelationWarning = isCorrelationWarning,
            currentSectorWeightPct = currentSectorWeightPct,
            postTradeSectorWeightPct = postTradeSectorWeightPct,
            isSectorCapBreached = isSectorCapBreached,
            warnings = warnings,
            summaryLine = summaryLine,
            portfolioDrawdownPct = portfolioDrawdownPct,
            isKillSwitchTriggered = isKillSwitchTriggered
        )
    }

    private fun lookupMatrixCorrelation(
        portfolioRisk: PortfolioRiskAnalytics?,
        tickerA: String,
        tickerB: String
    ): Double? {
        if (portfolioRisk == null) return null
        val normTickers = portfolioRisk.correlationTickers.map { normalizeTicker(it) }
        val idxA = normTickers.indexOf(tickerA)
        val idxB = normTickers.indexOf(tickerB)
        if (idxA < 0 || idxB < 0) return null
        return portfolioRisk.correlationMatrix
            .getOrNull(idxA)
            ?.getOrNull(idxB)
            ?.takeIf { it.isFinite() }
            ?.coerceIn(-1.0, 1.0)
    }

    private fun normalizeTicker(ticker: String): String {
        return ticker.trim().uppercase(Locale.US).removeSuffix(".JK")
    }

    private fun fmt1(value: Double): String = String.format(Locale.US, "%.1f", value)
    private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)
}
