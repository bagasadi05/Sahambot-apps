package com.example

import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.domain.BeiPricing
import com.example.domain.TacticalCandidateEvaluator
import com.example.domain.TacticalEvaluationSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TacticalCandidateEvaluatorTest {

    private val bearishRegimeVeto = "Regime IHSG BEARISH: mode defensif, tahan beli agresif"
    private val defensiveRegimeVeto = "Regime IHSG DEFENSIVE: mode defensif, tahan beli agresif"

    private fun riskOffRegime(
        status: String? = "BEARISH",
        label: String? = "Bearish / Defensif",
        exposureScale: Double? = 0.40,
        reason: String? = "IHSG di bawah SMA50 & SMA200"
    ) = RegimeResponse(
        status = status,
        label = label,
        exposureScale = exposureScale,
        reason = reason
    )

    private fun item(
        ticker: String,
        verdict: String? = "WAIT",
        powerScore: Int? = 58,
        rawPower: Int? = 72,
        vetoReasons: List<String> = listOf(bearishRegimeVeto),
        rsIhsg20d: Double? = 4.5,
        netRiskReward: Double? = 2.1,
        price: Double? = 1000.0,
        entryPrice: Double? = 1000.0,
        stopLoss: Double? = 950.0,
        takeProfit1: Double? = 1120.0
    ) = ScreenerItemDto(
        ticker = ticker,
        name = "PT $ticker Tbk",
        isSyariah = true,
        price = price,
        verdict = verdict,
        powerScore = powerScore,
        rawPower = rawPower,
        vetoCapped = vetoReasons.isNotEmpty(),
        vetoReasons = vetoReasons,
        entryPrice = entryPrice,
        stopLoss = stopLoss,
        takeProfit1 = takeProfit1,
        rsIhsg20d = rsIhsg20d,
        netRiskReward = netRiskReward
    )

    @Test
    fun isRiskOffRegime_detectsBearishRiskOffDefensiveCrashAndLowExposure() {
        assertTrue(TacticalCandidateEvaluator.isRiskOffRegime(riskOffRegime(status = "BEARISH", exposureScale = 0.70)))
        assertTrue(TacticalCandidateEvaluator.isRiskOffRegime(riskOffRegime(status = "RISK_OFF", label = null, exposureScale = 0.80)))
        assertTrue(TacticalCandidateEvaluator.isRiskOffRegime(riskOffRegime(status = "NEUTRAL", label = "Mode Risk-Off", exposureScale = 0.80)))
        assertTrue(TacticalCandidateEvaluator.isRiskOffRegime(riskOffRegime(status = "DEFENSIVE", label = null, exposureScale = 0.80)))
        assertTrue(TacticalCandidateEvaluator.isRiskOffRegime(riskOffRegime(status = "CRASH", label = null, exposureScale = 0.80)))
        assertTrue(TacticalCandidateEvaluator.isRiskOffRegime(riskOffRegime(status = "NEUTRAL", label = "Netral", exposureScale = 0.45)))
        assertTrue(TacticalCandidateEvaluator.isRiskOffRegime(null, screenerRegime = "BEARISH"))

        assertFalse(
            TacticalCandidateEvaluator.isRiskOffRegime(
                RegimeResponse(status = "BULLISH", label = "Risk-On", exposureScale = 1.0),
                screenerRegime = "BULLISH"
            )
        )
        assertFalse(
            TacticalCandidateEvaluator.isRiskOffRegime(
                RegimeResponse(status = "NEUTRAL", label = "Sideways", exposureScale = 0.65),
                screenerRegime = "NEUTRAL"
            )
        )
    }

    @Test
    fun evaluate_nonRiskOffRegime_returnsEmptyCandidatesAndPreservesCounts() {
        val bullRegime = RegimeResponse(status = "BULLISH", label = "Risk-On", exposureScale = 1.0)
        val items = listOf(
            item("TLKM", verdict = "BUY", rawPower = 80, vetoReasons = emptyList()),
            item("ICBP", verdict = "ACCUMULATE", rawPower = 74, vetoReasons = emptyList()),
            item("KLBF", verdict = "WAIT", rawPower = 72, vetoReasons = listOf(bearishRegimeVeto))
        )

        val summary = TacticalCandidateEvaluator.evaluate(items, bullRegime, screenerRegime = "BULLISH")

        assertFalse(summary.isRiskOffRegime)
        assertEquals(3, summary.totalUniverseCount)
        assertEquals(2, summary.regularBuyCount)
        assertEquals(0, summary.regimeVetoedHighPowerCount)
        assertEquals(0, summary.regimeOnlyVetoedHighPowerCount)
        assertTrue(summary.candidates.isEmpty())
        assertNull(summary.primaryRegimeVetoReason)
    }

    @Test
    fun hasOnlyRegimeVeto_acceptsRegimeOnlyAndRejectsAllNonRegimeVetoes() {
        val pureBearish = item("TLKM", vetoReasons = listOf(bearishRegimeVeto))
        val pureDefensive = item("ICBP", vetoReasons = listOf(defensiveRegimeVeto))
        val lowLiquidity = item("BUMI", vetoReasons = listOf(bearishRegimeVeto, "Likuiditas rendah (ADTV < Rp5M)"))
        val fallingKnife = item("GOTO", vetoReasons = listOf(bearishRegimeVeto, "Falling Knife: turun 3 hari berturut"))
        val overbought = item("BREN", vetoReasons = listOf(bearishRegimeVeto, "RSI14 overbought (78.4)"))
        val badRr = item("ANTM", vetoReasons = listOf(bearishRegimeVeto, "Net Risk:Reward aktual (0.9) < 1.2"))
        val aboveBuyZone = item("MDKA", vetoReasons = listOf(bearishRegimeVeto, "Harga di atas zona beli (>2% dari entry)"))
        val pastTp1 = item("ADRO", vetoReasons = listOf(bearishRegimeVeto, "Harga sudah mencapai/melewati TP1"))
        val noVeto = item("UNVR", vetoReasons = emptyList())

        assertTrue(TacticalCandidateEvaluator.hasOnlyRegimeVeto(pureBearish))
        assertTrue(TacticalCandidateEvaluator.hasOnlyRegimeVeto(pureDefensive))
        assertFalse(TacticalCandidateEvaluator.hasOnlyRegimeVeto(lowLiquidity))
        assertFalse(TacticalCandidateEvaluator.hasOnlyRegimeVeto(fallingKnife))
        assertFalse(TacticalCandidateEvaluator.hasOnlyRegimeVeto(overbought))
        assertFalse(TacticalCandidateEvaluator.hasOnlyRegimeVeto(badRr))
        assertFalse(TacticalCandidateEvaluator.hasOnlyRegimeVeto(aboveBuyZone))
        assertFalse(TacticalCandidateEvaluator.hasOnlyRegimeVeto(pastTp1))
        assertFalse(TacticalCandidateEvaluator.hasOnlyRegimeVeto(noVeto))

        val summary = TacticalCandidateEvaluator.evaluate(
            items = listOf(
                pureBearish,
                pureDefensive,
                lowLiquidity,
                fallingKnife,
                overbought,
                badRr,
                aboveBuyZone,
                pastTp1,
                noVeto
            ),
            regime = riskOffRegime()
        )

        assertTrue(summary.isRiskOffRegime)
        assertEquals(9, summary.totalUniverseCount)
        assertEquals(0, summary.regularBuyCount)
        assertEquals(8, summary.regimeVetoedHighPowerCount)
        assertEquals(2, summary.regimeOnlyVetoedHighPowerCount)
        assertEquals(listOf("ICBP", "TLKM"), summary.candidates.map { it.item.ticker })
        assertEquals(bearishRegimeVeto, summary.primaryRegimeVetoReason)
    }

    @Test
    fun evaluate_enforcesRawPower65AndPositiveRsIhsg20dThresholds() {
        val boundaryPass = item("PASS", rawPower = 65, rsIhsg20d = 0.01)
        val rawPowerTooLow = item("LOWP", rawPower = 64, rsIhsg20d = 8.0)
        val fallbackPowerPass = item("FALL", rawPower = null, powerScore = 67, rsIhsg20d = 2.0)
        val rsZero = item("RS00", rawPower = 75, rsIhsg20d = 0.0)
        val rsNegative = item("RSNG", rawPower = 80, rsIhsg20d = -1.2)
        val rsNull = item("RSNL", rawPower = 80, rsIhsg20d = null)
        val rsNan = item("RSNN", rawPower = 80, rsIhsg20d = Double.NaN)

        val summary = TacticalCandidateEvaluator.evaluate(
            items = listOf(boundaryPass, rawPowerTooLow, fallbackPowerPass, rsZero, rsNegative, rsNull, rsNan),
            regime = riskOffRegime()
        )

        assertEquals(listOf("FALL", "PASS"), summary.candidates.map { it.item.ticker })
        assertEquals(67, summary.candidates[0].effectiveRawPower)
        assertEquals(65, summary.candidates[1].effectiveRawPower)
    }

    @Test
    fun evaluate_preservesOriginalVerdictUntouchedAndExcludesBuyAndAvoid() {
        val waitStock = item("TLKM", verdict = "WAIT", rawPower = 74, rsIhsg20d = 3.5)
        val tungguStock = item("ICBP", verdict = "TUNGGU", rawPower = 70, rsIhsg20d = 2.5)
        val buyStock = item("BRIS", verdict = "BUY", rawPower = 82, rsIhsg20d = 6.0)
        val layakStock = item("INDF", verdict = "LAYAK", rawPower = 80, rsIhsg20d = 5.0)
        val avoidStock = item("GOTO", verdict = "HINDARI", rawPower = 78, rsIhsg20d = 4.0)
        val sellStock = item("WIKA", verdict = "SELL", rawPower = 76, rsIhsg20d = 4.0)

        val summary = TacticalCandidateEvaluator.evaluate(
            items = listOf(waitStock, tungguStock, buyStock, layakStock, avoidStock, sellStock),
            regime = riskOffRegime()
        )

        assertEquals(2, summary.regularBuyCount)
        assertEquals(2, summary.candidates.size)

        val first = summary.candidates[0]
        assertSame(waitStock, first.item)
        assertEquals("WAIT", first.item.verdict)
        assertEquals(TacticalCandidateEvaluator.SIGNAL_LABEL_TACTICAL, first.signalLabel)

        val second = summary.candidates[1]
        assertSame(tungguStock, second.item)
        assertEquals("TUNGGU", second.item.verdict)
        assertEquals(TacticalCandidateEvaluator.SIGNAL_LABEL_TACTICAL, second.signalLabel)
        assertEquals(TacticalEvaluationSummary.DEFAULT_DISCLAIMER, summary.disclaimer)
    }

    @Test
    fun evaluate_ranksDeterministicallyAndCapsAtTopFive() {
        val candidatesPool = listOf(
            item("ZZZ1", rawPower = 72, rsIhsg20d = 3.0, netRiskReward = 2.0),
            item("AAA1", rawPower = 72, rsIhsg20d = 3.0, netRiskReward = 2.0),
            item("TOP1", rawPower = 80, rsIhsg20d = 4.0, netRiskReward = 1.8),
            item("TOP2", rawPower = 76, rsIhsg20d = 6.0, netRiskReward = 1.5),
            item("TOP3", rawPower = 76, rsIhsg20d = 2.5, netRiskReward = 2.5),
            item("MID1", rawPower = 72, rsIhsg20d = 3.0, netRiskReward = 2.8),
            item("LOW1", rawPower = 66, rsIhsg20d = 9.0, netRiskReward = 3.5)
        )

        val summary = TacticalCandidateEvaluator.evaluate(
            items = candidatesPool,
            regime = riskOffRegime()
        )

        assertEquals(5, summary.candidates.size)
        assertEquals(
            listOf("TOP1", "TOP2", "TOP3", "MID1", "AAA1"),
            summary.candidates.map { it.item.ticker }
        )
    }

    @Test
    fun computeRecommendedLotScale_andTightStopLossNote_followContract() {
        assertEquals(0.50, TacticalCandidateEvaluator.computeRecommendedLotScale(75, 5.0, 0.40), 1e-6)
        assertEquals(0.40, TacticalCandidateEvaluator.computeRecommendedLotScale(75, 4.9, 0.40), 1e-6)
        assertEquals(0.35, TacticalCandidateEvaluator.computeRecommendedLotScale(70, 8.0, 0.40), 1e-6)
        assertEquals(0.25, TacticalCandidateEvaluator.computeRecommendedLotScale(65, 8.0, 0.40), 1e-6)

        // Deep risk-off exposureScale < 0.35 caps lot scale at 0.35
        assertEquals(0.35, TacticalCandidateEvaluator.computeRecommendedLotScale(82, 9.0, 0.30), 1e-6)
        assertEquals(0.25, TacticalCandidateEvaluator.computeRecommendedLotScale(66, 2.0, 0.20), 1e-6)

        val withSl = item("TLKM", rawPower = 78, rsIhsg20d = 6.2, entryPrice = 3000.0, stopLoss = 2880.0)
        val withoutSl = item("ICBP", rawPower = 68, rsIhsg20d = 1.5, entryPrice = 10000.0, stopLoss = null)

        val summary = TacticalCandidateEvaluator.evaluate(
            items = listOf(withSl, withoutSl),
            regime = riskOffRegime(exposureScale = 0.40)
        )

        val c1 = summary.candidates[0]
        assertEquals(0.50, c1.recommendedLotScale, 1e-6)
        assertEquals("50% LOT", c1.lotScaleLabel)
        assertTrue(c1.tightStopLossNote.contains(BeiPricing.formatPriceIdr(2880.0)))

        val c2 = summary.candidates[1]
        assertEquals(0.25, c2.recommendedLotScale, 1e-6)
        assertEquals("25% LOT", c2.lotScaleLabel)
        assertNotNull(c2.tightStopLossNote)
        assertTrue(c2.tightStopLossNote.contains("SL ketat"))
    }
}
