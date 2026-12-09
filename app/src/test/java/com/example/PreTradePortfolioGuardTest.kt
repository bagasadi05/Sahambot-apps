package com.example

import com.example.data.local.PortfolioPositionEntity
import com.example.data.remote.RegimeResponse
import com.example.domain.IdxIcSector
import com.example.domain.PortfolioRiskAnalytics
import com.example.domain.PreTradePortfolioGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreTradePortfolioGuardTest {

    private fun matchedPosition(
        ticker: String,
        lots: Int,
        price: Double
    ) = PortfolioPositionEntity(
        id = ticker.hashCode().toLong(),
        ticker = ticker,
        name = "$ticker Tbk",
        isSyariah = true,
        status = "MATCHED",
        orderValidity = "DAY",
        lots = lots,
        entryPrice = price,
        stopLoss = price * 0.95,
        takeProfit1 = price * 1.10,
        orderDateWib = "2026-12-01",
        lastPrice = price
    )

    private fun riskOnRegime() = RegimeResponse(status = "RISK_ON", label = "RISK-ON / BULLISH")
    private fun riskOffRegime() = RegimeResponse(status = "RISK_OFF", label = "RISK-OFF / DEFENSIF")

    @Test
    fun evaluate_betaAdjustedExposure_triggersAbove1xInRiskOnAndAbove05xInRiskOff() {
        // Capital = 10,000,000 IDR.
        // Open position: 70 lots @ 1000 = 7,000,000 IDR (70% invested), beta = 1.2 -> currentBetaExposure = 0.84
        // Candidate order: 2,000,000 IDR (20% of capital), beta = 1.2 -> marginalDeltaBeta = 0.24
        // Post-trade beta exposure = 1.08 (> 1.0x Risk-On limit)
        val open = listOf(matchedPosition("TLKM", lots = 70, price = 1000.0))

        val riskOnRes = PreTradePortfolioGuard.evaluate(
            candidateTicker = "ASII",
            candidateSectorRaw = "Industrials",
            candidateOrderValueIdr = 2_000_000.0,
            openPositions = open,
            totalCapitalIdr = 10_000_000.0,
            regime = riskOnRegime(),
            candidateBeta = 1.2,
            tickerBetas = mapOf("TLKM" to 1.2)
        )
        assertEquals(0.84, riskOnRes.currentBetaExposure, 1e-4)
        assertEquals(0.24, riskOnRes.marginalDeltaBeta, 1e-4)
        assertEquals(1.08, riskOnRes.postTradeBetaExposure, 1e-4)
        assertTrue(riskOnRes.isBetaExposureBreached)
        assertTrue(riskOnRes.warnings.any { it.code == PreTradePortfolioGuard.CODE_BETA_EXPOSURE && it.explanation.isNotBlank() })

        // Smaller exposure: 40% invested @ beta 1.0 + 20% candidate @ beta 1.0 = 0.60x
        // Safe in Risk-On (<= 1.0x), breached in Risk-Off (> 0.5x)
        val smallerOpen = listOf(matchedPosition("TLKM", lots = 40, price = 1000.0))
        val safeRiskOn = PreTradePortfolioGuard.evaluate(
            candidateTicker = "ASII",
            candidateSectorRaw = "Industrials",
            candidateOrderValueIdr = 2_000_000.0,
            openPositions = smallerOpen,
            totalCapitalIdr = 10_000_000.0,
            regime = riskOnRegime(),
            candidateBeta = 1.0,
            tickerBetas = mapOf("TLKM" to 1.0)
        )
        assertFalse(safeRiskOn.isBetaExposureBreached)

        val breachedRiskOff = PreTradePortfolioGuard.evaluate(
            candidateTicker = "ASII",
            candidateSectorRaw = "Industrials",
            candidateOrderValueIdr = 2_000_000.0,
            openPositions = smallerOpen,
            totalCapitalIdr = 10_000_000.0,
            regime = riskOffRegime(),
            candidateBeta = 1.0,
            tickerBetas = mapOf("TLKM" to 1.0)
        )
        assertTrue(breachedRiskOff.isRiskOff)
        assertEquals(0.5, breachedRiskOff.betaLimit, 1e-6)
        assertTrue(breachedRiskOff.isBetaExposureBreached)
    }

    @Test
    fun evaluate_pairwiseCorrelation_triggersAtOrAbove070AndSupportsMatrixFallback() {
        val open = listOf(
            matchedPosition("BBRI", lots = 10, price = 1000.0),
            matchedPosition("TLKM", lots = 10, price = 1000.0)
        )

        val directHigh = PreTradePortfolioGuard.evaluate(
            candidateTicker = "BMRI",
            candidateSectorRaw = "Financials",
            candidateOrderValueIdr = 1_000_000.0,
            openPositions = open,
            totalCapitalIdr = 10_000_000.0,
            regime = riskOnRegime(),
            pairwiseCorrelations = mapOf("BBRI" to 0.78, "TLKM" to 0.35)
        )
        assertTrue(directHigh.isCorrelationWarning)
        assertEquals(0.78, directHigh.maxPairwiseCorrelation!!, 1e-6)
        assertEquals("BBRI", directHigh.correlatedTicker)
        assertTrue(directHigh.warnings.any { it.code == PreTradePortfolioGuard.CODE_PAIRWISE_CORRELATION && it.explanation.contains("BBRI") })

        val belowThreshold = PreTradePortfolioGuard.evaluate(
            candidateTicker = "ICBP",
            candidateSectorRaw = "Consumer Non-Cyclicals",
            candidateOrderValueIdr = 1_000_000.0,
            openPositions = open,
            totalCapitalIdr = 10_000_000.0,
            regime = riskOnRegime(),
            pairwiseCorrelations = mapOf("BBRI" to 0.69, "TLKM" to 0.20)
        )
        assertFalse(belowThreshold.isCorrelationWarning)

        // Fallback to PortfolioRiskAnalytics.correlationMatrix
        val riskAnalytics = PortfolioRiskAnalytics(
            annualizedVolPct = 18.0,
            runningDrawdownPct = 2.0,
            historicalVar95Pct = 2.5,
            expectedShortfall95Pct = 3.2,
            betaVsIhsg = 1.0,
            correlationTickers = listOf("BMRI", "BBRI", "TLKM"),
            correlationMatrix = listOf(
                listOf(1.0, 0.74, 0.25),
                listOf(0.74, 1.0, 0.30),
                listOf(0.25, 0.30, 1.0)
            ),
            targetInvVolWeights = emptyList(),
            equityCurvePortfolio = emptyList(),
            equityCurveIhsg = emptyList()
        )
        val matrixRes = PreTradePortfolioGuard.evaluate(
            candidateTicker = "BMRI",
            candidateSectorRaw = "Financials",
            candidateOrderValueIdr = 1_000_000.0,
            openPositions = open,
            totalCapitalIdr = 10_000_000.0,
            regime = riskOnRegime(),
            portfolioRisk = riskAnalytics
        )
        assertTrue(matrixRes.isCorrelationWarning)
        assertEquals("BBRI", matrixRes.correlatedTicker)
        assertEquals(0.74, matrixRes.maxPairwiseCorrelation!!, 1e-6)
    }

    @Test
    fun evaluate_postTradeSectorCap_triggersAbove40Percent() {
        // Capital = 10,000,000. Existing Financials = 3,000,000 (30%).
        // Candidate Financials = 1,500,000 -> post-trade Financials = 45% (> 40%).
        val open = listOf(matchedPosition("BBCA", lots = 30, price = 1000.0))

        val breached = PreTradePortfolioGuard.evaluate(
            candidateTicker = "BBRI",
            candidateSectorRaw = "Financials",
            candidateOrderValueIdr = 1_500_000.0,
            openPositions = open,
            totalCapitalIdr = 10_000_000.0,
            regime = riskOnRegime(),
            sectorByTicker = mapOf("BBCA" to IdxIcSector.FINANCIALS, "BBRI" to IdxIcSector.FINANCIALS)
        )
        assertEquals(30.0, breached.currentSectorWeightPct, 1e-4)
        assertEquals(45.0, breached.postTradeSectorWeightPct, 1e-4)
        assertTrue(breached.isSectorCapBreached)
        assertTrue(breached.warnings.any { it.code == PreTradePortfolioGuard.CODE_SECTOR_CAP && it.explanation.contains("45.0%") })

        // Different sector candidate (Energy = 15% <= 40%) -> no sector cap breach
        val diversified = PreTradePortfolioGuard.evaluate(
            candidateTicker = "ADRO",
            candidateSectorRaw = "Energy",
            candidateOrderValueIdr = 1_500_000.0,
            openPositions = open,
            totalCapitalIdr = 10_000_000.0,
            regime = riskOnRegime(),
            sectorByTicker = mapOf("BBCA" to IdxIcSector.FINANCIALS, "ADRO" to IdxIcSector.ENERGY)
        )
        assertFalse(diversified.isSectorCapBreached)
        assertEquals(15.0, diversified.postTradeSectorWeightPct, 1e-4)
    }
}
