package com.example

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
import com.example.domain.IdxIcSector
import com.example.domain.PersonalAssistantEngine
import com.example.domain.PreTradePortfolioGuard
import com.example.domain.RawBar
import com.example.domain.WalkForwardPortfolioBacktestEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class QuantRigorUpgradeTest {

    private fun buildTrendBars(totalBars: Int, basePrice: Double, dailyDrift: Double): List<RawBar> {
        val list = ArrayList<RawBar>(totalBars)
        var price = basePrice
        for (i in 0 until totalBars) {
            val wave = 1.0 + dailyDrift + 0.004 * sin(i / 4.0)
            price = (price * wave).coerceAtLeast(100.0)
            val date = String.format("2025-%02d-%02d", ((i / 22) % 12) + 1, (i % 22) + 1)
            list += RawBar(
                timestamp = String.format("%04d-%s", 2024 + (i / 264), date.substring(5)),
                open = price * 0.996,
                high = price * 1.012,
                low = price * 0.988,
                close = price,
                volume = 5_000_000L + (i * 10_000L)
            )
        }
        return list
    }

    @Test
    fun walkForward_computesTStatHoldout30PctAndDoubleCostStress() {
        val ihsg = buildTrendBars(totalBars = 260, basePrice = 7000.0, dailyDrift = 0.0004)
        val barsByTicker = mapOf(
            "BBCA" to buildTrendBars(260, 9000.0, 0.0012),
            "BBRI" to buildTrendBars(260, 4500.0, 0.0008),
            "TLKM" to buildTrendBars(260, 3200.0, 0.0006),
            "ASII" to buildTrendBars(260, 5000.0, 0.0002)
        )
        val sectors = mapOf(
            "BBCA" to IdxIcSector.FINANCIALS,
            "BBRI" to IdxIcSector.FINANCIALS,
            "TLKM" to IdxIcSector.INFRASTRUCTURE,
            "ASII" to IdxIcSector.INDUSTRIALS
        )

        val res = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = barsByTicker,
            ihsgBars = ihsg,
            sectorByTicker = sectors,
            initialCapitalIdr = 25_000_000.0,
            rebalanceEveryTradingDays = 20,
            topN = 2
        )

        assertTrue(res.tStat.isFinite())
        assertNotNull("Hold-out 30% return must be populated on 260-bar series", res.holdoutReturnPct)
        assertNotNull("Hold-out 30% Sharpe must be populated", res.holdoutSharpeRatio)
        assertNotNull("Hold-out 30% MaxDD must be populated", res.holdoutMaxDrawdownPct)
        assertNotNull("2x cost stress return must be populated when fees > 0", res.doubleCostReturnPct)
        assertTrue(
            "2x cost stress return (${res.doubleCostReturnPct}) must not exceed base return (${res.totalReturnPct})",
            res.doubleCostReturnPct!! <= res.totalReturnPct + 1e-6
        )
        assertTrue(res.summaryNote.contains("t-stat"))

        // Zero-fee run skips 2x cost stress cleanly
        val zeroFee = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = barsByTicker,
            ihsgBars = ihsg,
            sectorByTicker = sectors,
            buyFeePct = 0.0,
            sellFeePct = 0.0,
            slippagePct = 0.0
        )
        assertNull(zeroFee.doubleCostReturnPct)
        assertFalse(zeroFee.doubleCostSurvivesEdge)
    }

    @Test
    fun preTradePortfolioGuard_triggersCriticalKillSwitchAt15PctDrawdown_andFlowsToAssistant() {
        // Capital Rp 100jt, open position cost Rp 50jt now worth Rp 30jt -> -20% unrealized drawdown on capital
        val distressedPosition = PortfolioPositionEntity(
            id = 1L,
            ticker = "BBRI",
            name = "Bank Rakyat Indonesia Tbk",
            isSyariah = false,
            lots = 100, // 10,000 shares * Rp 5,000 = Rp 50,000,000
            entryPrice = 5000.0,
            stopLoss = 4500.0,
            takeProfit1 = 5800.0,
            status = "MATCHED",
            orderValidity = "GTC",
            orderDateWib = "2026-12-10",
            lastPrice = 3000.0 // Rp 30,000,000 -> -Rp 20,000,000 = -20% of Rp 100jt
        )

        val guard = PreTradePortfolioGuard.evaluate(
            candidateTicker = "TLKM",
            candidateOrderValueIdr = 10_000_000.0,
            openPositions = listOf(distressedPosition),
            totalCapitalIdr = 100_000_000.0
        )

        assertTrue("Kill-switch must trigger at 20% drawdown >= 15%", guard.isKillSwitchTriggered)
        assertEquals(20.0, guard.portfolioDrawdownPct, 0.05)
        val ksWarning = guard.warnings.firstOrNull { it.code == PreTradePortfolioGuard.CODE_DRAWDOWN_KILL_SWITCH }
        assertNotNull(ksWarning)
        assertEquals("CRITICAL", ksWarning!!.severity)

        // Verify it surfaces in PersonalAssistantEngine Level-5 PORTFOLIO warnings
        val detail = StockDetailResponse(
            ticker = "TLKM",
            name = "Telkom Indonesia Tbk",
            price = 3200.0,
            powerScore = PowerScoreDto(pct = 76, rating = "STRONG", vetoCapped = false),
            cek = CekDto(verdict = "BUY", points = 76)
        )
        val directive = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            portfolioGuard = guard
        )
        assertTrue(
            "Assistant overlay warnings must include CRITICAL kill-switch",
            directive.overlayWarnings.any { it.category == "PORTFOLIO" && it.severity == "CRITICAL" && it.title.contains("Kill-Switch") }
        )

        // Healthy portfolio (drawdown < 15%) must NOT trigger kill-switch
        val healthyPos = distressedPosition.copy(lastPrice = 4700.0) // -3% of capital
        val healthyGuard = PreTradePortfolioGuard.evaluate(
            candidateTicker = "TLKM",
            candidateOrderValueIdr = 10_000_000.0,
            openPositions = listOf(healthyPos),
            totalCapitalIdr = 100_000_000.0
        )
        assertFalse(healthyGuard.isKillSwitchTriggered)
    }

    @Test
    fun geminiStockAnalyzer_includesHostileQuantReviewerMandateInPromptAndFallback() {
        val analyzer = GeminiStockAnalyzer()
        val settings = UserSettings(tradingProfile = TradingProfile.SWING)
        val bullishRegime = RegimeResponse(status = "BULLISH", exposureScale = 1.0)
        val detail = StockDetailResponse(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk",
            sector = "Financials",
            isSyariah = true,
            price = 9500.0,
            powerScore = PowerScoreDto(pct = 82, rating = "STRONG", vetoCapped = false),
            cek = CekDto(verdict = "BUY", points = 82),
            bandarmologi = BandarmologiProxyDto(
                phase = "ACCUMULATION",
                cmf20 = 0.08,
                volumeSpikeRatio = 1.4,
                vwap20 = 9450.0
            ),
            levels = LevelsDto(
                entryPullbackMa20 = 9450.0,
                sl1xAtr = 9000.0,
                tp1 = 10400.0,
                netRiskRewardRatio = 2.1
            )
        )

        val prompt = analyzer.buildStockAnalysisPrompt(
            detail = detail,
            regime = bullishRegime,
            userSettings = settings,
            portfolioPositions = emptyList()
        )
        assertTrue(
            "Prompt must include Hostile Quant Reviewer mandate",
            prompt.contains("MANDAT HOSTILE QUANT REVIEWER (SKEPTIS)")
        )

        val fallback = analyzer.synthesizeOnDeviceStockDecision(
            detail = detail,
            regime = bullishRegime,
            userSettings = settings,
            portfolioPositions = emptyList()
        )
        assertTrue(
            "BUY fallback must include explicit skeptic invalidation warning",
            fallback.riskWarnings.any { it.contains("Skeptis (Pembatal Sinyal)") }
        )
    }

    @Test
    fun personalAssistant_killSwitchGetsLevel1Priority_andNegatedVerdictsAreRejected() {
        val distressedPosition = PortfolioPositionEntity(
            id = 2L,
            ticker = "BBRI",
            name = "Bank Rakyat Indonesia Tbk",
            isSyariah = false,
            lots = 100,
            entryPrice = 5000.0,
            stopLoss = 4500.0,
            takeProfit1 = 5800.0,
            status = "MATCHED",
            orderValidity = "GTC",
            orderDateWib = "2026-12-10",
            lastPrice = 3000.0
        )
        val guard = PreTradePortfolioGuard.evaluate(
            candidateTicker = "TLKM",
            candidateOrderValueIdr = 10_000_000.0,
            openPositions = listOf(distressedPosition),
            totalCapitalIdr = 100_000_000.0
        )
        val detail = StockDetailResponse(
            ticker = "TLKM",
            name = "Telkom Indonesia Tbk",
            price = 3200.0,
            powerScore = PowerScoreDto(pct = 76, rating = "STRONG", vetoCapped = false),
            cek = CekDto(verdict = "BUY", points = 76)
        )
        val directive = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            portfolioGuard = guard
        )
        val ksOverlay = directive.overlayWarnings.firstOrNull { it.title.contains("Kill-Switch") }
        assertNotNull("Kill-Switch warning must be surfaced", ksOverlay)
        assertEquals("Kill-Switch must have Level-1 priority so .take(3) never drops it", 1, ksOverlay!!.level)

        // Adversarial: negated Indonesian/English verdicts must NEVER be promoted to BELI
        val negatedVerdicts = listOf("TIDAK LAYAK", "BELUM LAYAK", "NOT BUY", "NON-BUY")
        for (neg in negatedVerdicts) {
            val negDetail = detail.copy(
                powerScore = PowerScoreDto(pct = 72, rating = "NEUTRAL", vetoCapped = false),
                cek = CekDto(verdict = neg, points = 72)
            )
            val negDir = PersonalAssistantEngine.evaluateStockDirective(
                detail = negDetail,
                openPosition = null
            )
            assertFalse(
                "Negated verdict '$neg' must not produce BUY action (got ${negDir.action})",
                negDir.action.name.contains("BUY")
            )
        }
    }

    @Test
    fun walkForward_shortSeriesDowntrend_doesNotForceRiskOnWhenTBelow50() {
        val bearishIhsg = buildTrendBars(totalBars = 70, basePrice = 7500.0, dailyDrift = -0.008)
        val barsByTicker = mapOf(
            "BBCA" to buildTrendBars(70, 9500.0, -0.006),
            "BBRI" to buildTrendBars(70, 4800.0, -0.007)
        )
        val sectors = mapOf(
            "BBCA" to IdxIcSector.FINANCIALS,
            "BBRI" to IdxIcSector.FINANCIALS
        )
        val res = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = barsByTicker,
            ihsgBars = bearishIhsg,
            sectorByTicker = sectors,
            rebalanceEveryTradingDays = 10,
            topN = 1
        )
        assertTrue(res.periodLogs.isNotEmpty())
        assertTrue(
            "Downtrend short series must detect DEFENSIVE regime instead of clamped RISK-ON",
            res.periodLogs.any { it.regime == "DEFENSIVE" }
        )
    }
}
