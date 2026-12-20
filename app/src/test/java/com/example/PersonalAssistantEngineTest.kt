package com.example

import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.UserSettings
import com.example.data.remote.CandleDto
import com.example.data.remote.CekDto
import com.example.data.remote.ForensicFundamentalDto
import com.example.data.remote.StockbitBrokerTrendDto
import com.example.data.remote.LevelsDto
import com.example.data.remote.PowerScoreDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.BandarmologiProxyDto
import com.example.data.remote.HealthResponse
import com.example.data.remote.StockCalendarEventsDto
import com.example.data.remote.StockDetailResponse
import com.example.domain.DataAvailabilityStatus
import com.example.domain.EventCalendarRiskEvaluator
import com.example.domain.IdxIcSector
import com.example.domain.SectorRegimeLabel
import com.example.domain.SectorRegimeSummary
import com.example.domain.StockRelativeStrengthResult
import java.time.LocalDate
import com.example.domain.AssistantAction
import com.example.domain.BeiPricing
import com.example.domain.BeiRoundingMode
import com.example.domain.BandarOverlayEvaluator
import com.example.domain.ForensicQualityEvaluator
import com.example.domain.LiquidityTradeabilityGuard
import com.example.domain.CalibrationConfidenceTier
import com.example.domain.PersonalAssistantEngine
import com.example.domain.PreTradePortfolioGuard
import com.example.domain.SetupCalibrationBucket
import com.example.domain.TacticalCandidate
import com.example.domain.TacticalCandidateEvaluator
import com.example.domain.TacticalEvaluationSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalAssistantEngineTest {

    private val regimeVetoReason = "Regime IHSG BEARISH: mode defensif, tahan beli agresif"
    private val fatalFallingKnifeVeto = "Falling Knife: harga di bawah MA20 & distribusi kuat"

    private fun riskOffRegime() = RegimeResponse(
        status = "BEARISH",
        label = "Bearish / Defensif",
        exposureScale = 0.35,
        reason = "IHSG di bawah SMA50 & SMA200"
    )

    private fun riskOnRegime() = RegimeResponse(
        status = "BULLISH",
        label = "Bullish / Risk-On",
        exposureScale = 1.0,
        reason = "IHSG di atas SMA50 & SMA200"
    )

    private fun samplePosition(
        id: Long = 1L,
        ticker: String = "TLKM",
        status: String = "MATCHED",
        lots: Int = 10,
        entryPrice: Double = 3000.0,
        stopLoss: Double = 2850.0,
        takeProfit1: Double = 3300.0,
        lastPrice: Double? = 3050.0,
        createdAt: Long = 1000L
    ) = PortfolioPositionEntity(
        id = id,
        ticker = ticker,
        name = "PT $ticker Tbk",
        isSyariah = true,
        status = status,
        orderValidity = "GTC",
        lots = lots,
        entryPrice = entryPrice,
        stopLoss = stopLoss,
        takeProfit1 = takeProfit1,
        orderDateWib = "2026-12-08",
        lastPrice = lastPrice,
        createdAt = createdAt
    )

    private fun sampleDetail(
        ticker: String = "TLKM",
        price: Double? = 3000.0,
        verdict: String? = "BUY",
        powerPct: Int? = 82,
        rawPower: Int? = 82,
        vetoCapped: Boolean = false,
        vetoReasons: List<String> = emptyList(),
        entryPullbackMa20: Double? = 3003.0,
        sl1xAtr: Double? = 2854.0,
        tp1: Double? = 3304.0,
        trailingStopChandelier: Double? = null,
        swingSupport: Double? = 2840.0,
        arbGapRisk: Boolean = false,
        board: String? = "Utama",
        bullPoints: List<String> = listOf("Tren naik terkonfirmasi", "Akumulasi asing solid"),
        warnings: List<String> = emptyList()
    ) = StockDetailResponse(
        ticker = ticker,
        name = "PT $ticker Tbk",
        board = board,
        isSyariah = true,
        price = price,
        powerScore = PowerScoreDto(
            pct = powerPct,
            rawPower = rawPower,
            rating = "KUAT",
            vetoCapped = vetoCapped,
            vetoReasons = vetoReasons
        ),
        cek = CekDto(
            verdict = verdict,
            points = 8,
            bullPoints = bullPoints,
            warnings = warnings
        ),
        levels = LevelsDto(
            swingSupport = swingSupport,
            entryPullbackMa20 = entryPullbackMa20,
            sl1xAtr = sl1xAtr,
            tp1 = tp1,
            trailingStopChandelier = trailingStopChandelier,
            arbGapRisk = arbGapRisk
        )
    )

    private fun sampleTacticalCandidate(
        ticker: String = "ANTM",
        price: Double = 1500.0,
        sl: Double = 1430.0,
        tp1: Double = 1650.0,
        lotScale: Double = 0.40,
        rawPower: Int = 78,
        rsIhsg20d: Double = 6.5
    ): TacticalCandidate {
        val item = ScreenerItemDto(
            ticker = ticker,
            name = "PT $ticker Tbk",
            isSyariah = true,
            price = price,
            verdict = "WAIT",
            powerScore = 58,
            rawPower = rawPower,
            vetoCapped = true,
            vetoReasons = listOf(regimeVetoReason),
            entryPrice = price,
            stopLoss = sl,
            takeProfit1 = tp1,
            rsIhsg20d = rsIhsg20d,
            netRiskReward = 2.1
        )
        return TacticalCandidate(
            item = item,
            recommendedLotScale = lotScale,
            lotScaleLabel = "${(lotScale * 100).toInt()}% LOT",
            tightStopLossNote = "SL ketat Rp1.430 (-4.67%); disiplin cut loss",
            regimeVetoReason = regimeVetoReason,
            effectiveRawPower = rawPower,
            rsIhsg20d = rsIhsg20d
        )
    }

    @Test
    fun evaluateStockDirective_nonHoldingBuy_computesBeiRoundedLotPlanAndPreservesVerdict() {
        val detail = sampleDetail(
            ticker = "TLKM.JK",
            price = 3003.0,
            verdict = "LAYAK BELI",
            entryPullbackMa20 = 3003.0, // tick 10 -> NEAREST 3000.0
            sl1xAtr = 2854.0,           // tick 10 -> FLOOR 2850.0
            tp1 = 3304.0                // tick 10 -> CEIL 3310.0
        )

        val directive = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = 10_000_000.0,
            riskPerTradePct = 1.5,
            regime = riskOnRegime()
        )

        assertEquals("TLKM", directive.ticker)
        assertEquals(AssistantAction.BELI, directive.action)
        assertFalse(directive.hasOpenPosition)
        assertEquals("LAYAK BELI", directive.originalVerdict)
        assertEquals("LAYAK BELI", detail.cek?.verdict)
        assertEquals(3000.0, directive.entryPriceIdr!!, 0.001)
        assertEquals(2850.0, directive.stopLossIdr!!, 0.001)
        assertEquals(3310.0, directive.takeProfit1Idr!!, 0.001)
        assertTrue((directive.recommendedLots ?: 0) > 0)
        assertTrue(directive.actionSteps.isNotEmpty())
        assertTrue(directive.reasons.isNotEmpty())
    }

    @Test
    fun evaluateStockDirective_nonHoldingTactical_scalesLotsAndPreservesWaitVerdict() {
        val cand = sampleTacticalCandidate(ticker = "ANTM", price = 1500.0, sl = 1430.0, tp1 = 1650.0, lotScale = 0.40)
        val detail = sampleDetail(
            ticker = "ANTM",
            price = 1500.0,
            verdict = "WAIT",
            powerPct = 58,
            rawPower = 78,
            vetoCapped = true,
            vetoReasons = listOf(regimeVetoReason),
            entryPullbackMa20 = 1500.0,
            sl1xAtr = 1430.0,
            tp1 = 1650.0
        )

        val basePlan = BeiPricing.calculateLotPlan(20_000_000.0, 2.0, 1500.0, 1430.0, 1650.0, false)
        val expectedScaled = kotlin.math.floor(basePlan.recommendedLots * 0.40).toInt().coerceAtLeast(1)

        val directive = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            tacticalCandidate = cand,
            capitalIdr = 20_000_000.0,
            riskPerTradePct = 2.0,
            regime = riskOffRegime()
        )

        assertEquals(AssistantAction.BELI_TAKTIS, directive.action)
        assertFalse(directive.hasOpenPosition)
        assertEquals("WAIT", directive.originalVerdict)
        assertEquals(expectedScaled, directive.recommendedLots)
        assertTrue(directive.recommendedLots!! < basePlan.recommendedLots)
        assertTrue(directive.actionSteps.any { it.contains("WAIT", ignoreCase = true) })
    }

    @Test
    fun evaluateStockDirective_nonHoldingHindari_triggersOnAvoidOrNonRegimeFatalVetoOrArbGap() {
        val fatalVetoDetail = sampleDetail(
            ticker = "GOTO",
            price = 80.0,
            verdict = "WAIT",
            vetoCapped = true,
            vetoReasons = listOf(regimeVetoReason, fatalFallingKnifeVeto),
            entryPullbackMa20 = 80.0,
            sl1xAtr = 75.0,
            tp1 = 90.0
        )
        val fatalDirective = PersonalAssistantEngine.evaluateStockDirective(
            detail = fatalVetoDetail,
            openPosition = null,
            tacticalCandidate = sampleTacticalCandidate(ticker = "GOTO", price = 80.0, sl = 75.0, tp1 = 90.0)
        )
        assertEquals(AssistantAction.HINDARI, fatalDirective.action)
        assertEquals(0, fatalDirective.recommendedLots)
        assertTrue(fatalDirective.reasons.any { it.contains("Falling Knife", ignoreCase = true) })

        val arbDetail = sampleDetail(
            ticker = "BUMI",
            price = 200.0,
            verdict = "BUY",
            arbGapRisk = true
        )
        val arbDirective = PersonalAssistantEngine.evaluateStockDirective(detail = arbDetail, openPosition = null)
        assertEquals(AssistantAction.HINDARI, arbDirective.action)

        val avoidDetail = sampleDetail(ticker = "XYZ", verdict = "HINDARI")
        val avoidDirective = PersonalAssistantEngine.evaluateStockDirective(detail = avoidDetail, openPosition = null)
        assertEquals(AssistantAction.HINDARI, avoidDirective.action)
    }

    @Test
    fun evaluateStockDirective_nonHoldingRegimeOnlyVetoWithoutTactical_goesToTahanTungguNotHindari() {
        val detail = sampleDetail(
            ticker = "BBCA",
            price = 9500.0,
            verdict = "WAIT",
            vetoCapped = true,
            vetoReasons = listOf(regimeVetoReason),
            entryPullbackMa20 = 9480.0,
            sl1xAtr = 9100.0,
            tp1 = 10200.0
        )

        val directive = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            tacticalCandidate = null,
            regime = riskOffRegime()
        )

        assertEquals(AssistantAction.TAHAN_TUNGGU, directive.action)
        assertEquals("WAIT", directive.originalVerdict)
        assertEquals(0, directive.recommendedLots)
        assertTrue(directive.reasons.any { TacticalCandidateEvaluator.isRegimeVetoReason(it) })
    }

    @Test
    fun evaluateStockDirective_holdingCutLoss_triggersOnSlBreachOrNonRegimeFatalVetoOrAvoidVerdict() {
        val pos = samplePosition(ticker = "TLKM", lots = 10, entryPrice = 3000.0, stopLoss = 2850.0, takeProfit1 = 3300.0)

        val slBreachedDetail = sampleDetail(ticker = "TLKM", price = 2840.0, verdict = "WAIT")
        val slDir = PersonalAssistantEngine.evaluateStockDirective(slBreachedDetail, pos)
        assertEquals(AssistantAction.JUAL_CUT_LOSS, slDir.action)
        assertTrue(slDir.hasOpenPosition)
        assertEquals(10, slDir.sellLotsSuggested)

        val fatalVetoDetail = sampleDetail(
            ticker = "TLKM",
            price = 3050.0,
            verdict = "WAIT",
            vetoCapped = true,
            vetoReasons = listOf(fatalFallingKnifeVeto)
        )
        val fatalDir = PersonalAssistantEngine.evaluateStockDirective(fatalVetoDetail, pos)
        assertEquals(AssistantAction.JUAL_CUT_LOSS, fatalDir.action)
        assertEquals(10, fatalDir.sellLotsSuggested)

        val avoidDetail = sampleDetail(ticker = "TLKM", price = 3050.0, verdict = "AVOID")
        val avoidDir = PersonalAssistantEngine.evaluateStockDirective(avoidDetail, pos)
        assertEquals(AssistantAction.JUAL_CUT_LOSS, avoidDir.action)
    }

    @Test
    fun evaluateStockDirective_holdingRegimeOnlyVeto_doesNotFalseTriggerCutLossWhenProfitableOrHealthy() {
        val pos = samplePosition(ticker = "ANTM", lots = 10, entryPrice = 1500.0, stopLoss = 1420.0, takeProfit1 = 1700.0)

        // Profitable (+6%+) during Risk-Off with ONLY regime veto -> TAHAN_NAIKKAN_SL, NEVER JUAL_CUT_LOSS
        val profitableDetail = sampleDetail(
            ticker = "ANTM",
            price = 1600.0,
            verdict = "WAIT",
            vetoCapped = true,
            vetoReasons = listOf(regimeVetoReason),
            trailingStopChandelier = 1542.0
        )
        val profDir = PersonalAssistantEngine.evaluateStockDirective(
            detail = profitableDetail,
            openPosition = pos,
            regime = riskOffRegime()
        )
        assertEquals(AssistantAction.TAHAN_NAIKKAN_SL, profDir.action)
        assertNull(profDir.sellLotsSuggested)
        assertNotNull(profDir.trailingStopIdr)
        assertTrue(profDir.trailingStopIdr!! < 1600.0)

        // Mildly positive (+1%) during Risk-Off with ONLY regime veto and no higher chandelier -> TAHAN_PANTAU
        val healthyDetail = sampleDetail(
            ticker = "ANTM",
            price = 1520.0,
            verdict = "WAIT",
            vetoCapped = true,
            vetoReasons = listOf(regimeVetoReason),
            trailingStopChandelier = 1400.0
        )
        val healthyDir = PersonalAssistantEngine.evaluateStockDirective(
            detail = healthyDetail,
            openPosition = pos.copy(stopLoss = 1510.0),
            regime = riskOffRegime()
        )
        assertEquals(AssistantAction.TAHAN_PANTAU, healthyDir.action)
    }

    @Test
    fun evaluateStockDirective_holdingAmbilProfit_suggestsHalfLotsAndBeiCeilTrailingSlStrictlyBelowPrice() {
        val pos = samplePosition(ticker = "TLKM", lots = 10, entryPrice = 3000.0, stopLoss = 2850.0, takeProfit1 = 3300.0)
        val detail = sampleDetail(
            ticker = "TLKM",
            price = 3350.0,
            verdict = "BUY",
            trailingStopChandelier = 3183.0, // tick 10 -> CEIL 3190.0
            swingSupport = 3100.0
        )

        val dir = PersonalAssistantEngine.evaluateStockDirective(detail, pos)
        assertEquals(AssistantAction.JUAL_AMBIL_PROFIT, dir.action)
        assertEquals(5, dir.sellLotsSuggested)
        assertEquals(3190.0, dir.trailingStopIdr!!, 0.001)
        assertTrue(dir.trailingStopIdr < 3350.0)

        // Single-lot position sells all 1 lot
        val singleLotDir = PersonalAssistantEngine.evaluateStockDirective(detail, pos.copy(lots = 1))
        assertEquals(AssistantAction.JUAL_AMBIL_PROFIT, singleLotDir.action)
        assertEquals(1, singleLotDir.sellLotsSuggested)
        assertNull(singleLotDir.trailingStopIdr)
    }

    @Test
    fun evaluateStockDirective_holdingNaikkanSl_raisesSlToMaxBepOrChandelier() {
        val pos = samplePosition(ticker = "TLKM", lots = 6, entryPrice = 3000.0, stopLoss = 2850.0, takeProfit1 = 3400.0)
        val detail = sampleDetail(
            ticker = "TLKM",
            price = 3150.0, // ~+4.58% net PnL
            verdict = "HOLD",
            trailingStopChandelier = 3062.0 // tick 10 -> CEIL 3070.0 (> BEP 3020.0)
        )

        val dir = PersonalAssistantEngine.evaluateStockDirective(detail, pos)
        assertEquals(AssistantAction.TAHAN_NAIKKAN_SL, dir.action)
        assertEquals(3070.0, dir.trailingStopIdr!!, 0.001)
        assertTrue(dir.trailingStopIdr > pos.stopLoss)
        assertTrue(dir.trailingStopIdr < 3150.0)
    }

    @Test
    fun evaluateStockDirective_holdingPantau_warnsNoAverageDownWhenDrawdownExceedsMinus3Pct() {
        val pos = samplePosition(ticker = "TLKM", lots = 4, entryPrice = 3000.0, stopLoss = 2750.0, takeProfit1 = 3300.0)
        val detail = sampleDetail(
            ticker = "TLKM",
            price = 2880.0, // ~-4.38% net PnL, still above SL 2750
            verdict = "WAIT",
            trailingStopChandelier = 2700.0
        )

        val dir = PersonalAssistantEngine.evaluateStockDirective(detail, pos)
        assertEquals(AssistantAction.TAHAN_PANTAU, dir.action)
        assertTrue(dir.actionSteps.any { it.contains("average down", ignoreCase = true) })
        assertTrue((dir.unrealizedPnlPct ?: 0.0) <= -3.0)
    }

    @Test
    fun aggregatePositionsForTicker_mergesMultiTrancheMatchedAndIgnoresOpenOrInvalid() {
        val positions = listOf(
            samplePosition(id = 1, ticker = "BBCA.JK", status = "MATCHED", lots = 4, entryPrice = 9000.0, stopLoss = 8500.0, takeProfit1 = 10000.0, lastPrice = 9400.0, createdAt = 100L),
            samplePosition(id = 2, ticker = " bbca ", status = "MATCHED", lots = 6, entryPrice = 9500.0, stopLoss = 8800.0, takeProfit1 = 9800.0, lastPrice = 9600.0, createdAt = 200L),
            samplePosition(id = 3, ticker = "BBCA", status = "OPEN", lots = 10, entryPrice = 8000.0, stopLoss = 7500.0, takeProfit1 = 9000.0, createdAt = 300L),
            samplePosition(id = 4, ticker = "BBCA", status = "MATCHED", lots = 5, entryPrice = Double.NaN, stopLoss = 8000.0, takeProfit1 = 9000.0, createdAt = 400L)
        )

        val agg = PersonalAssistantEngine.aggregatePositionsForTicker(positions, "BBCA")
        assertNotNull(agg)
        assertEquals("BBCA", agg!!.ticker)
        assertEquals(10, agg.lots)
        // Weighted avg = (4*9000 + 6*9500) / 10 = 9300.0
        assertEquals(9300.0, agg.entryPrice, 0.001)
        // Max valid SL = 8800.0, Min valid TP1 = 9800.0, latest lastPrice = 9600.0
        assertEquals(8800.0, agg.stopLoss, 0.001)
        assertEquals(9800.0, agg.takeProfit1, 0.001)
        assertEquals(9600.0, agg.lastPrice!!, 0.001)
        assertEquals("Gabungan 2 tranche", agg.notes)
    }

    @Test
    fun evaluateStockDirective_guardsNaNAndInfinityInputsSafely() {
        val detail = sampleDetail(
            ticker = "ASII",
            price = Double.NaN,
            verdict = "BUY",
            entryPullbackMa20 = Double.POSITIVE_INFINITY,
            sl1xAtr = Double.NaN,
            tp1 = Double.NEGATIVE_INFINITY,
            swingSupport = Double.NaN
        )

        val directive = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = Double.NaN,
            riskPerTradePct = Double.POSITIVE_INFINITY
        )

        assertEquals(AssistantAction.BELI, directive.action)
        assertEquals(0, directive.recommendedLots)
        assertNull(directive.entryPriceIdr)
        assertNull(directive.stopLossIdr)
        assertNull(directive.takeProfit1Idr)
    }

    @Test
    fun buildDailyActionPlan_prioritizesUrgentPortfolioActionsAndExcludesHeldFromBuyOpportunities() {
        val openPositions = listOf(
            // Cut loss (priority 1): price <= SL
            samplePosition(id = 1, ticker = "GOTO", lots = 10, entryPrice = 100.0, stopLoss = 92.0, takeProfit1 = 115.0),
            // Ambil profit (priority 2): price >= TP1
            samplePosition(id = 2, ticker = "TLKM", lots = 4, entryPrice = 3000.0, stopLoss = 2850.0, takeProfit1 = 3300.0),
            // Naikkan SL (priority 3) during Risk-Off with regime-only veto (MUST NOT be Cut Loss!)
            samplePosition(id = 3, ticker = "BRIS", lots = 5, entryPrice = 2000.0, stopLoss = 1900.0, takeProfit1 = 2300.0)
        )

        val screenerItems = listOf(
            ScreenerItemDto(ticker = "GOTO", name = "GoTo", price = 90.0, verdict = "WAIT", powerScore = 40),
            ScreenerItemDto(ticker = "TLKM", name = "Telkom", price = 3350.0, verdict = "BUY", powerScore = 85, netRiskReward = 2.4),
            ScreenerItemDto(
                ticker = "BRIS",
                name = "BSI",
                price = 2120.0, // ~+5.58% net PnL
                verdict = "WAIT",
                powerScore = 58,
                rawPower = 75,
                vetoCapped = true,
                vetoReasons = listOf(regimeVetoReason)
            ),
            // Regular BUY candidate not held -> priority 4
            ScreenerItemDto(
                ticker = "BBCA",
                name = "BCA",
                price = 9500.0,
                verdict = "BUY",
                powerScore = 88,
                entryPrice = 9500.0,
                stopLoss = 9100.0,
                takeProfit1 = 10300.0,
                netRiskReward = 2.0
            )
        )

        val tacticalCand = sampleTacticalCandidate(ticker = "ANTM", price = 1500.0, sl = 1430.0, tp1 = 1650.0)
        val tacticalSummary = TacticalEvaluationSummary(
            isRiskOffRegime = true,
            regimeStatus = "BEARISH",
            regimeLabel = "Bearish / Defensif",
            candidates = listOf(tacticalCand)
        )

        val plan = PersonalAssistantEngine.buildDailyActionPlan(
            openPositions = openPositions,
            screenerItems = screenerItems,
            tacticalSummary = tacticalSummary,
            regime = riskOffRegime()
        )

        assertTrue(plan.isRiskOff)
        assertTrue(plan.hasAnyAction)
        assertEquals(3, plan.heldPositionsCount)

        // Portfolio actions sorted by priority: 1 (GOTO Cut Loss), 2 (TLKM Ambil Profit), 3 (BRIS Naikkan SL)
        assertEquals(3, plan.portfolioActions.size)
        assertEquals("GOTO", plan.portfolioActions[0].ticker)
        assertEquals(AssistantAction.JUAL_CUT_LOSS, plan.portfolioActions[0].action)
        assertEquals(1, plan.portfolioActions[0].priority)

        assertEquals("TLKM", plan.portfolioActions[1].ticker)
        assertEquals(AssistantAction.JUAL_AMBIL_PROFIT, plan.portfolioActions[1].action)
        assertEquals(2, plan.portfolioActions[1].priority)

        assertEquals("BRIS", plan.portfolioActions[2].ticker)
        assertEquals(AssistantAction.TAHAN_NAIKKAN_SL, plan.portfolioActions[2].action)
        assertEquals(3, plan.portfolioActions[2].priority)

        // Buy opportunities exclude held TLKM, include BBCA (priority 4) then ANTM tactical (priority 5)
        assertEquals(2, plan.buyOpportunities.size)
        assertEquals("BBCA", plan.buyOpportunities[0].ticker)
        assertEquals(AssistantAction.BELI, plan.buyOpportunities[0].action)
        assertEquals(4, plan.buyOpportunities[0].priority)

        assertEquals("ANTM", plan.buyOpportunities[1].ticker)
        assertEquals(AssistantAction.BELI_TAKTIS, plan.buyOpportunities[1].action)
        assertEquals(5, plan.buyOpportunities[1].priority)
        assertFalse(plan.buyOpportunities.any { it.ticker == "TLKM" })
    }

    @Test
    fun evaluateStockDirective_v231OverlayShadowMode_neverMutatesV1VerdictOrLotSizingAndOrdersWarnings() {
        val detail = sampleDetail(
            ticker = "TLKM",
            price = 3000.0,
            verdict = "LAYAK BELI",
            entryPullbackMa20 = 3000.0,
            sl1xAtr = 2850.0,
            tp1 = 3300.0
        )

        val baseline = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = 10_000_000.0,
            riskPerTradePct = 1.5,
            regime = riskOnRegime()
        )

        val liqCritical = LiquidityTradeabilityGuard.evaluate(
            candles = (1..20).map { CandleDto("2026-11-${it.toString().padStart(2, '0')}", close = 100.0, volume = 5_000_000L) },
            board = "Pemantauan Khusus (FCA)"
        )
        val bandarDist = BandarOverlayEvaluator.evaluate(
            StockbitBrokerTrendDto(
                ticker = "TLKM",
                dataStatus = "COMPLETE",
                sessionsAvailable = 5,
                accSessionsCount = 1,
                distSessionsCount = 4,
                cumulativeNetForeignIdr = -18_000_000_000.0,
                top3ConsistencyPct = 65.0
            )
        )
        val forensicBad = ForensicQualityEvaluator.evaluate(
            ticker = "TLKM",
            forensicDto = ForensicFundamentalDto(
                ticker = "TLKM",
                sector = "Communication Services",
                isFinancialSector = false,
                operatingCashflowIdr = -200_000_000_000.0,
                netIncomeTtmIdr = 100_000_000_000.0,
                payoutRatioPct = 140.0,
                interestCoverageRatio = 1.0
            )
        )

        val shadowed = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = 10_000_000.0,
            riskPerTradePct = 1.5,
            regime = riskOnRegime(),
            bandarOverlay = bandarDist,
            forensicReport = forensicBad,
            liquidityGuard = liqCritical,
            shadowMode = true
        )

        // Strict Shadow Mode invariant: zero mutation of v1 action, verdict, or lot sizing
        assertTrue(shadowed.overlayShadowMode)
        assertEquals(baseline.action, shadowed.action)
        assertEquals(baseline.originalVerdict, shadowed.originalVerdict)
        assertEquals(baseline.recommendedLots, shadowed.recommendedLots)
        assertEquals(baseline.entryPriceIdr, shadowed.entryPriceIdr)
        assertEquals(baseline.stopLossIdr, shadowed.stopLossIdr)
        assertEquals(baseline.takeProfit1Idr, shadowed.takeProfit1Idr)

        // Section 5.1 deterministic hierarchy: Level 1 -> Level 3 -> Level 4, capped at 3
        assertEquals(3, shadowed.overlayWarnings.size)
        assertEquals(1, shadowed.overlayWarnings[0].level)
        assertEquals("CRITICAL", shadowed.overlayWarnings[0].severity)
        assertEquals("Tidak Layak Ditradingkan", shadowed.overlayWarnings[0].title)
        assertEquals(3, shadowed.overlayWarnings[1].level)
        assertEquals("BANDAR", shadowed.overlayWarnings[1].category)
        assertEquals(4, shadowed.overlayWarnings[2].level)
        assertEquals("FORENSIC", shadowed.overlayWarnings[2].category)
    }

    @Test
    fun userSettings_releaseDefaults_enableAllOverlaysAndShadowModeTrue() {
        val defaults = UserSettings()
        assertTrue(defaults.overlayBandarEnabled)
        assertTrue(defaults.overlayForensicEnabled)
        assertTrue(defaults.overlayLiquidityEnabled)
        assertTrue(defaults.overlaySectorRegimeEnabled)
        assertTrue(defaults.overlayCalendarEnabled)
        assertTrue(defaults.overlayShadowMode)

        val health = HealthResponse(
            status = "ok",
            overlayFlags = mapOf(
                "overlaySectorRegime" to true,
                "overlayCalendar" to false,
                "overlayShadowMode" to true
            )
        )
        assertEquals(true, health.parsedOverlayFlags.overlaySectorRegime)
        assertEquals(false, health.parsedOverlayFlags.overlayCalendar)
        assertEquals(true, health.parsedOverlayFlags.overlayShadowMode)
    }

    @Test
    fun evaluateStockDirective_v232EntryRefinement_andLevel2Level5Warnings_zeroMutationInShadowMode() {
        // Price 3200 vs VWAP20 3000 -> +6.67% (> +5% chasing warning)
        // MA20 2980..VWAP20 3000 -> entry zone 2980..3000 (tick 10)
        // min(swingSupport=2850, vwap60=2820) = 2820 -> minus 1 tick (10) -> structuralInvalidationIdr = 2810
        val detail = sampleDetail(
            ticker = "TLKM",
            price = 3200.0,
            verdict = "LAYAK BELI",
            entryPullbackMa20 = 2980.0,
            sl1xAtr = 2850.0,
            tp1 = 3500.0,
            swingSupport = 2850.0
        ).copy(
            bandarmologi = BandarmologiProxyDto(
                vwap20 = 3000.0,
                vwap60 = 2820.0,
                priceVsVwapPct = 6.67
            )
        )

        val baseline = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = 10_000_000.0,
            riskPerTradePct = 1.5,
            regime = riskOnRegime()
        )

        val sectorDist = SectorRegimeSummary(
            sector = IdxIcSector.INFRASTRUCTURE,
            dataStatus = DataAvailabilityStatus.COMPLETE,
            regime = SectorRegimeLabel.DISTRIBUSI,
            stockCount = 8,
            pctAboveMa20 = 25.0,
            pctRs20dPositive = 25.0,
            medianRs20d = -2.4,
            note = "Sektor Infrastruktur sedang distribusi."
        )
        val calRisk = EventCalendarRiskEvaluator.evaluate(
            calendarEvents = StockCalendarEventsDto(
                ticker = "TLKM",
                dataStatus = "COMPLETE",
                exDividendDate = "2026-12-11",
                fetchedAt = "2026-12-09T08:00:00+07:00"
            ),
            todayWib = LocalDate.of(2026, 12, 9),
            nowEpochMs = java.time.ZonedDateTime.of(2026, 12, 9, 9, 0, 0, 0, com.example.domain.IdxMarketHours.WIB_ZONE_ID).toInstant().toEpochMilli()
        )
        val rs = StockRelativeStrengthResult(
            rs20dVsIhsgPct = 4.2,
            rs60dVsIhsgPct = 11.5,
            rs20dVsSectorPct = 2.1,
            rs60dVsSectorPct = 6.3
        )

        val directive = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = 10_000_000.0,
            riskPerTradePct = 1.5,
            regime = riskOnRegime(),
            shadowMode = true,
            sectorRegime = sectorDist,
            eventCalendarRisk = calRisk,
            stockRelativeStrength = rs
        )

        // Zero mutation in shadowMode=true
        assertTrue(directive.overlayShadowMode)
        assertEquals(baseline.action, directive.action)
        assertEquals(baseline.recommendedLots, directive.recommendedLots)
        assertEquals(baseline.entryPriceIdr, directive.entryPriceIdr)

        // Entry refinement & RS fields
        assertEquals(2980.0, directive.entryZoneLowIdr!!, 0.01)
        assertEquals(3000.0, directive.entryZoneHighIdr!!, 0.01)
        assertTrue(directive.priceVsVwap20Pct!! > 5.0)
        assertTrue(directive.isChasingWarning)
        assertEquals(2810.0, directive.structuralInvalidationIdr!!, 0.01)
        assertNotNull(directive.entryRefinementNote)
        assertEquals(11.5, directive.rs60dVsIhsgPct!!, 0.01)
        assertEquals(2.1, directive.rs20dVsSectorPct!!, 0.01)
        assertEquals(6.3, directive.rs60dVsSectorPct!!, 0.01)

        // Ordered warnings: Level 2 (CALENDAR) -> Level 5 (SECTOR, CHASING)
        assertEquals(3, directive.overlayWarnings.size)
        assertEquals(2, directive.overlayWarnings[0].level)
        assertEquals("CALENDAR", directive.overlayWarnings[0].category)
        assertEquals(5, directive.overlayWarnings[1].level)
        assertEquals(5, directive.overlayWarnings[2].level)
        assertTrue(directive.overlayWarnings.any { it.category == "SECTOR" })
        assertTrue(directive.overlayWarnings.any { it.category == "CHASING" })
    }

    @Test
    fun userSettings_v233PortfolioRiskDefaultTrue_andHealthOverlayFlagParsed() {
        val defaults = UserSettings()
        assertTrue(defaults.overlayPortfolioRiskEnabled)
        assertTrue(defaults.overlayShadowMode)

        val health = HealthResponse(
            status = "ok",
            overlayFlags = mapOf(
                "overlayPortfolioRisk" to true,
                "overlayShadowMode" to true
            )
        )
        assertEquals(true, health.parsedOverlayFlags.overlayPortfolioRisk)
    }

    @Test
    fun evaluateStockDirective_v233PortfolioGuardAndEnforcementGate() {
        val detail = sampleDetail(
            ticker = "BMRI",
            price = 5000.0,
            verdict = "LAYAK BELI",
            entryPullbackMa20 = 5000.0,
            sl1xAtr = 4800.0,
            tp1 = 5600.0
        )
        val openPositions = listOf(
            PortfolioPositionEntity(
                id = 1L,
                ticker = "BBRI",
                name = "Bank Rakyat Indonesia Tbk.",
                isSyariah = false,
                status = "MATCHED",
                orderValidity = "DAY",
                lots = 12,
                entryPrice = 5000.0,
                stopLoss = 4700.0,
                takeProfit1 = 5600.0,
                orderDateWib = "2026-12-01",
                lastPrice = 5000.0
            )
        )
        val guard = PreTradePortfolioGuard.evaluate(
            candidateTicker = "BMRI",
            candidateSectorRaw = "Financials",
            candidateOrderValueIdr = 3_000_000.0,
            openPositions = openPositions,
            totalCapitalIdr = 10_000_000.0,
            regime = riskOnRegime(),
            candidateBeta = 1.2,
            tickerBetas = mapOf("BBRI" to 1.2),
            pairwiseCorrelations = mapOf("BBRI" to 0.82),
            sectorByTicker = mapOf("BBRI" to IdxIcSector.FINANCIALS, "BMRI" to IdxIcSector.FINANCIALS)
        )
        val calibration = SetupCalibrationBucket(
            setupType = "LAYAK",
            regime = "RISK_ON",
            sampleCount = 32,
            wins = 20,
            rawWinRate = 20.0 / 32.0,
            winRateShrunk = (20.0 + 0.45 * 15.0) / (32.0 + 15.0),
            rawAvgR = 0.72,
            expectedRShrunk = 0.48,
            confidenceTier = CalibrationConfidenceTier.CALIBRATED,
            canAdjustSizing = true,
            statusLabel = "Terkalibrasi (32 trade) — estimasi probabilistik aktif"
        )

        val baseline = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = 50_000_000.0,
            riskPerTradePct = 1.5,
            regime = riskOnRegime()
        )
        assertTrue((baseline.recommendedLots ?: 0) >= 2)

        // 1. shadowMode = true, isEnforcementUnlocked = true -> strictly advisory-only (zero lot/verdict mutation)
        val shadowed = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = 50_000_000.0,
            riskPerTradePct = 1.5,
            regime = riskOnRegime(),
            shadowMode = true,
            portfolioGuard = guard,
            setupCalibration = calibration,
            isEnforcementUnlocked = true
        )
        assertEquals(baseline.recommendedLots, shadowed.recommendedLots)
        assertEquals(baseline.action, shadowed.action)
        assertNotNull(shadowed.portfolioGuardSummary)
        assertNotNull(shadowed.setupCalibrationSummary)
        assertTrue(shadowed.shadowModeAdvisoryNote!!.contains("Shadow Mode"))
        assertTrue(shadowed.overlayWarnings.any { it.level == 5 && it.category == "PORTFOLIO" })

        // 2. shadowMode = false, isEnforcementUnlocked = false -> strictly advisory-only (N < 30 counterfactual)
        val locked = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = 50_000_000.0,
            riskPerTradePct = 1.5,
            regime = riskOnRegime(),
            shadowMode = false,
            portfolioGuard = guard,
            setupCalibration = calibration,
            isEnforcementUnlocked = false
        )
        assertEquals(baseline.recommendedLots, locked.recommendedLots)
        assertEquals(baseline.action, locked.action)
        assertTrue(locked.shadowModeAdvisoryNote!!.contains("30"))

        // 3. shadowMode = false, isEnforcementUnlocked = true -> defensive sizing reduction applied
        val enforced = PersonalAssistantEngine.evaluateStockDirective(
            detail = detail,
            openPosition = null,
            capitalIdr = 50_000_000.0,
            riskPerTradePct = 1.5,
            regime = riskOnRegime(),
            shadowMode = false,
            portfolioGuard = guard,
            setupCalibration = calibration,
            isEnforcementUnlocked = true
        )
        assertEquals(baseline.action, enforced.action)
        assertTrue(enforced.recommendedLots!! < baseline.recommendedLots!!)
        assertTrue(enforced.recommendedLots >= 1)
        assertTrue(enforced.shadowModeAdvisoryNote!!.contains("Enforcement aktif"))
    }

    @Test
    fun evaluateStockDirective_microCopyGuardrail_keepsHeadlinesAndStepsConcise() {
        val pos = samplePosition(ticker = "TLKM", lots = 10, entryPrice = 3000.0, stopLoss = 2850.0, takeProfit1 = 3300.0)
        val cases = listOf(
            PersonalAssistantEngine.evaluateStockDirective(
                detail = sampleDetail(ticker = "TLKM", price = 3000.0, verdict = "LAYAK BELI", entryPullbackMa20 = 3000.0, sl1xAtr = 2850.0, tp1 = 3300.0),
                openPosition = null,
                capitalIdr = 20_000_000.0,
                riskPerTradePct = 1.5,
                regime = riskOnRegime()
            ),
            PersonalAssistantEngine.evaluateStockDirective(
                detail = sampleDetail(ticker = "TLKM", price = 2800.0, verdict = "WAIT"),
                openPosition = pos
            ),
            PersonalAssistantEngine.evaluateStockDirective(
                detail = sampleDetail(ticker = "TLKM", price = 3350.0, verdict = "BUY", trailingStopChandelier = 3180.0),
                openPosition = pos
            ),
            PersonalAssistantEngine.evaluateStockDirective(
                detail = sampleDetail(ticker = "TLKM", price = 2880.0, verdict = "WAIT"),
                openPosition = pos
            ),
            PersonalAssistantEngine.evaluateStockDirective(
                detail = sampleDetail(ticker = "ANTM", price = 1500.0, verdict = "WAIT", vetoCapped = true, vetoReasons = listOf(regimeVetoReason)),
                openPosition = null,
                tacticalCandidate = sampleTacticalCandidate(ticker = "ANTM", price = 1500.0, sl = 1430.0, tp1 = 1650.0),
                regime = riskOffRegime()
            ),
            PersonalAssistantEngine.evaluateStockDirective(
                detail = sampleDetail(ticker = "XYZ", price = 100.0, verdict = "HINDARI"),
                openPosition = null
            )
        )

        cases.forEach { d ->
            assertTrue("Headline too long (${d.headline.length}c): ${d.headline}", d.headline.length <= 70)
            assertTrue("Too many actionSteps (${d.actionSteps.size}) for ${d.action}", d.actionSteps.size <= 2)
            d.actionSteps.forEach { step ->
                assertTrue("Step too long (${step.length}c): $step", step.length <= 95)
            }
        }
    }
}
