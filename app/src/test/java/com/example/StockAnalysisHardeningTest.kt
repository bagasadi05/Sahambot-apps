package com.example

import com.example.ai.AiVerdict
import com.example.ai.GeminiStockAnalyzer
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.remote.BandarmologiProxyDto
import com.example.data.remote.CekDto
import com.example.data.remote.LevelsDto
import com.example.data.remote.PowerScoreDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.TripleBarrierForecastDto
import com.example.domain.PersonalAssistantEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StockAnalysisHardeningTest {

    private fun sampleDetail(
        bandarPhase: String = "ACCUMULATION",
        tripleBarrier: TripleBarrierForecastDto? = null
    ): StockDetailResponse = StockDetailResponse(
        ticker = "BBCA",
        name = "Bank Central Asia Tbk",
        sector = "Financials",
        board = "Main",
        isSyariah = true,
        price = 9500.0,
        changePercent = 1.5,
        powerScore = PowerScoreDto(pct = 82, rating = "STRONG", vetoCapped = false),
        cek = CekDto(verdict = "BUY", points = 82),
        bandarmologi = BandarmologiProxyDto(
            phase = bandarPhase,
            cmf20 = if (bandarPhase == "DISTRIBUTION") -0.12 else 0.08,
            volumeSpikeRatio = 1.4,
            vwap20 = 9450.0
        ),
        levels = LevelsDto(
            entryPullbackMa20 = 9450.0,
            sl1xAtr = 9000.0,
            tp1 = 10350.0,
            tp2 = 10900.0,
            netRiskRewardRatio = 2.0,
            tripleBarrier = tripleBarrier
        )
    )

    @Test
    fun `gemini deterministic analyzer recognizes English ACCUMULATION and DISTRIBUTION phases from backend providers`() {
        val analyzer = GeminiStockAnalyzer()
        val settings = UserSettings(tradingProfile = TradingProfile.SWING)
        val bullishRegime = RegimeResponse(status = "BULLISH", exposureScale = 1.0)

        // English ACCUMULATION from backend/providers.py should qualify for STRONG_BUY & bullish driver
        val accumDecision = analyzer.synthesizeOnDeviceStockDecision(
            detail = sampleDetail(bandarPhase = "ACCUMULATION"),
            regime = bullishRegime,
            portfolioPositions = emptyList(),
            userSettings = settings
        )
        assertEquals(AiVerdict.STRONG_BUY, accumDecision.verdict)
        assertTrue(
            accumDecision.bullishDrivers.any { it.contains("ACCUMULATION", ignoreCase = true) }
        )

        // English DISTRIBUTION on a >= +8% matched position should trigger TAKE_PROFIT
        val matchedProfitPos = PortfolioPositionEntity(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk",
            isSyariah = true,
            lots = 10,
            entryPrice = 8500.0,
            stopLoss = 8000.0,
            takeProfit1 = 10500.0,
            status = "MATCHED",
            orderValidity = "GTC",
            orderDateWib = "2026-12-10"
        )
        val distribDecision = analyzer.synthesizeOnDeviceStockDecision(
            detail = sampleDetail(bandarPhase = "DISTRIBUTION"),
            regime = bullishRegime,
            portfolioPositions = listOf(matchedProfitPos),
            userSettings = settings
        )
        assertEquals(AiVerdict.TAKE_PROFIT, distribDecision.verdict)
    }

    @Test
    fun `gemini prompt includes Triple-Barrier 20H calibration and exit_partial 2-segment rule`() {
        val analyzer = GeminiStockAnalyzer()
        val tb = TripleBarrierForecastDto(
            horizonDays = 20,
            probTpPct = 62,
            probSlPct = 24,
            probTimeoutPct = 14,
            expectedR = 0.42,
            rawSampleCount = 28,
            medianResolveDays = 8,
            matchTier = "STRICT",
            confidenceTier = "TERKALIBRASI"
        )
        val prompt = analyzer.buildStockAnalysisPrompt(
            detail = sampleDetail(tripleBarrier = tb),
            regime = RegimeResponse(status = "BULLISH", exposureScale = 1.0),
            portfolioPositions = emptyList(),
            userSettings = UserSettings()
        )
        assertTrue(prompt.contains("KALIBRASI PROBABILITAS TRIPLE-BARRIER"))
        assertTrue(prompt.contains("P(TP)=62%"))
        assertTrue(prompt.contains("E[R]=+0.42R"))
        assertTrue(prompt.contains("exit_partial"))
    }

    @Test
    fun `gemini deterministic analyzer dampens confidence on calibrated negative Triple-Barrier but ignores tiny sample`() {
        val analyzer = GeminiStockAnalyzer()
        val settings = UserSettings(tradingProfile = TradingProfile.SWING)
        val regime = RegimeResponse(status = "BULLISH", exposureScale = 1.0)

        val baseline = analyzer.synthesizeOnDeviceStockDecision(
            detail = sampleDetail(tripleBarrier = null),
            regime = regime,
            portfolioPositions = emptyList(),
            userSettings = settings
        )
        val negativeCalibrated = analyzer.synthesizeOnDeviceStockDecision(
            detail = sampleDetail(
                tripleBarrier = TripleBarrierForecastDto(
                    horizonDays = 20,
                    probTpPct = 25,
                    probSlPct = 58,
                    probTimeoutPct = 17,
                    expectedR = -0.35,
                    rawSampleCount = 20,
                    confidenceTier = "TERKALIBRASI"
                )
            ),
            regime = regime,
            portfolioPositions = emptyList(),
            userSettings = settings
        )
        val negativeTinySample = analyzer.synthesizeOnDeviceStockDecision(
            detail = sampleDetail(
                tripleBarrier = TripleBarrierForecastDto(
                    horizonDays = 20,
                    probTpPct = 20,
                    probSlPct = 60,
                    probTimeoutPct = 20,
                    expectedR = -0.40,
                    rawSampleCount = 4,
                    confidenceTier = "SAMPEL_MINIM"
                )
            ),
            regime = regime,
            portfolioPositions = emptyList(),
            userSettings = settings
        )

        assertTrue(negativeCalibrated.confidencePct < baseline.confidencePct)
        assertTrue(negativeCalibrated.riskWarnings.any { it.contains("Triple-Barrier 20H negatif") })
        assertEquals(baseline.confidencePct, negativeTinySample.confidencePct)
        assertFalse(negativeTinySample.riskWarnings.any { it.contains("Triple-Barrier 20H negatif") })
    }

    @Test
    fun `personal assistant emits Level-6 PROBABILITY warning on calibrated negative Triple-Barrier and suppresses when sample is tiny`() {
        val calibratedNeg = TripleBarrierForecastDto(
            horizonDays = 20,
            probTpPct = 28,
            probSlPct = 55,
            probTimeoutPct = 17,
            expectedR = -0.25,
            rawSampleCount = 18,
            confidenceTier = "TERKALIBRASI"
        )
        val directiveWarn = PersonalAssistantEngine.evaluateStockDirective(
            detail = sampleDetail(tripleBarrier = calibratedNeg),
            openPosition = null
        )
        assertTrue(
            directiveWarn.overlayWarnings.any { it.category == "PROBABILITY" && it.level == 6 }
        )

        // Adversarial: tiny sample (N=5 < 10) must NOT emit noisy probability warning
        val tinyNeg = calibratedNeg.copy(rawSampleCount = 5, confidenceTier = "SAMPEL_MINIM")
        val directiveClean = PersonalAssistantEngine.evaluateStockDirective(
            detail = sampleDetail(tripleBarrier = tinyNeg),
            openPosition = null
        )
        assertFalse(
            directiveClean.overlayWarnings.any { it.category == "PROBABILITY" }
        )
    }
}
