package com.example

import com.example.domain.AnalyzedNewsArticle
import com.example.domain.CorporateActionTag
import com.example.domain.EvaluatedAlertSignal
import com.example.domain.IdxMarketHours
import com.example.domain.NewsSentimentLabel
import com.example.domain.NewsSentimentSummary
import com.example.domain.NineTypeAlertEvaluator
import com.example.domain.NineTypeAlertType
import com.example.domain.RawBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NineTypeAlertEvaluatorTest {

    // =========================================================================
    // Helper builders
    // =========================================================================

    private fun bar(
        dayIndex: Int,
        open: Double,
        high: Double,
        low: Double,
        close: Double,
        volume: Long = 1_000_000L
    ): RawBar {
        val month = 1 + (dayIndex / 28)
        val day = 1 + (dayIndex % 28)
        val ts = String.format("2026-%02d-%02d", month, day)
        return RawBar(
            timestamp = ts,
            open = open,
            high = high,
            low = low,
            close = close,
            volume = volume
        )
    }

    private fun barsFromCloses(
        closes: List<Double>,
        spread: Double = 2.0,
        volume: Long = 1_000_000L
    ): List<RawBar> = closes.mapIndexed { idx, c ->
        bar(
            dayIndex = idx,
            open = c,
            high = c + spread,
            low = (c - spread).coerceAtLeast(1.0),
            close = c,
            volume = volume
        )
    }

    private fun newsSummary(
        tags: List<CorporateActionTag>,
        headline: String? = null
    ): NewsSentimentSummary {
        val articles = if (headline != null && tags.isNotEmpty()) {
            listOf(
                AnalyzedNewsArticle(
                    title = headline,
                    source = "Kontan",
                    url = "https://example.com/news/1",
                    publishedAtMillis = 1_770_000_000_000L,
                    ageDays = 0.5,
                    decayWeight = 0.95,
                    rawPolarity = -1.0,
                    sentiment = NewsSentimentLabel.NEGATIF,
                    matchedTerms = listOf("uma"),
                    corporateActions = tags
                )
            )
        } else {
            emptyList()
        }
        return NewsSentimentSummary(
            articles = articles,
            weightedScoreRaw = 0.0,
            newsPinScore = 50,
            overallLabel = NewsSentimentLabel.NETRAL,
            corporateActionTags = tags,
            hasNegativeCorporateAction = tags.any { it.isWarning },
            positiveCount = 0,
            negativeCount = if (articles.isNotEmpty()) 1 else 0,
            neutralCount = 0,
            summaryNote = "test"
        )
    }

    // =========================================================================
    // Ticker normalization & Deduplication (shouldNotify / shouldPersistState)
    // =========================================================================

    @Test
    fun normalizeTicker_trimsUppercasesAndStripsJkSuffix() {
        assertEquals("BBCA", NineTypeAlertEvaluator.normalizeTicker(" bbca.jk "))
        assertEquals("TLKM", NineTypeAlertEvaluator.normalizeTicker("TLKM.JK"))
        assertEquals("BBRI", NineTypeAlertEvaluator.normalizeTicker("bbri"))
    }

    @Test
    fun deduplication_initialBaselineAndStateTransitions() {
        val notifyOnBaselineSignal = EvaluatedAlertSignal(
            statusKey = "PRICE_TARGET_BBCA_1",
            alertType = NineTypeAlertType.PRICE_TARGET,
            ticker = "BBCA",
            state = "ABOVE",
            isActionable = true,
            notifyOnInitialBaseline = true,
            title = "Hit",
            body = "Hit"
        )
        val silentBaselineSignal = EvaluatedAlertSignal(
            statusKey = "VERDICT_BBCA",
            alertType = NineTypeAlertType.VERDICT_CHANGE,
            ticker = "BBCA",
            state = "TUNGGU",
            isActionable = true,
            notifyOnInitialBaseline = false,
            title = "Verdict",
            body = "Verdict"
        )
        val nonActionableSignal = notifyOnBaselineSignal.copy(state = "PENDING", isActionable = false)
        val invalidSignal = notifyOnBaselineSignal.copy(state = "INVALID", isActionable = false)
        val unknownSignal = silentBaselineSignal.copy(state = "UNKNOWN", isActionable = false)

        // Initial baseline (previousState == null)
        assertTrue(NineTypeAlertEvaluator.shouldNotify(null, notifyOnBaselineSignal))
        assertTrue(NineTypeAlertEvaluator.shouldPersistState(null, notifyOnBaselineSignal))

        assertFalse(NineTypeAlertEvaluator.shouldNotify(null, silentBaselineSignal))
        assertTrue(NineTypeAlertEvaluator.shouldPersistState(null, silentBaselineSignal))

        // Same state -> deduplicated (no notify, no persist)
        assertFalse(NineTypeAlertEvaluator.shouldNotify("ABOVE", notifyOnBaselineSignal))
        assertFalse(NineTypeAlertEvaluator.shouldPersistState("ABOVE", notifyOnBaselineSignal))

        // Transition to a different actionable state -> notify & persist
        val upgradedVerdict = silentBaselineSignal.copy(state = "LAYAK")
        assertTrue(NineTypeAlertEvaluator.shouldNotify("TUNGGU", upgradedVerdict))
        assertTrue(NineTypeAlertEvaluator.shouldPersistState("TUNGGU", upgradedVerdict))

        // Initial non-actionable -> do not notify, do not pollute log
        assertFalse(NineTypeAlertEvaluator.shouldNotify(null, nonActionableSignal))
        assertFalse(NineTypeAlertEvaluator.shouldPersistState(null, nonActionableSignal))

        // Transition from actionable back to non-actionable -> do not notify, DO persist reset
        assertFalse(NineTypeAlertEvaluator.shouldNotify("ABOVE", nonActionableSignal))
        assertTrue(NineTypeAlertEvaluator.shouldPersistState("ABOVE", nonActionableSignal))

        // After reset to PENDING, hitting ABOVE again notifies
        assertTrue(NineTypeAlertEvaluator.shouldNotify("PENDING", notifyOnBaselineSignal))
        assertTrue(NineTypeAlertEvaluator.shouldPersistState("PENDING", notifyOnBaselineSignal))

        // INVALID and UNKNOWN never notify and never persist even with previousState
        assertFalse(NineTypeAlertEvaluator.shouldNotify("ABOVE", invalidSignal))
        assertFalse(NineTypeAlertEvaluator.shouldPersistState("ABOVE", invalidSignal))
        assertFalse(NineTypeAlertEvaluator.shouldNotify("TUNGGU", unknownSignal))
        assertFalse(NineTypeAlertEvaluator.shouldPersistState("TUNGGU", unknownSignal))
    }

    // =========================================================================
    // (1) PRICE_TARGET
    // =========================================================================

    @Test
    fun evaluatePriceTarget_aboveBelowPendingAndInvalid() {
        val aboveHit = NineTypeAlertEvaluator.evaluatePriceTarget(
            ticker = "bbca.jk",
            currentPrice = 10_000.0,
            targetPrice = 10_000.0,
            condition = "ABOVE",
            alertId = 42L,
            notes = "Breakout resistance"
        )
        assertEquals(NineTypeAlertType.PRICE_TARGET, aboveHit.alertType)
        assertEquals("BBCA", aboveHit.ticker)
        assertEquals("PRICE_TARGET_BBCA_42", aboveHit.statusKey)
        assertEquals("ABOVE", aboveHit.state)
        assertTrue(aboveHit.isActionable)
        assertTrue(aboveHit.notifyOnInitialBaseline)
        assertTrue(aboveHit.body.contains("Breakout resistance"))

        val abovePending = NineTypeAlertEvaluator.evaluatePriceTarget(
            ticker = "BBCA",
            currentPrice = 9_950.0,
            targetPrice = 10_000.0,
            condition = "ABOVE"
        )
        assertEquals("PRICE_TARGET_BBCA_ABOVE_10000", abovePending.statusKey)
        assertEquals("PENDING", abovePending.state)
        assertFalse(abovePending.isActionable)

        val belowHit = NineTypeAlertEvaluator.evaluatePriceTarget(
            ticker = "TLKM.JK",
            currentPrice = 2_800.0,
            targetPrice = 2_850.0,
            condition = "below",
            alertId = 7L
        )
        assertEquals("BELOW", belowHit.state)
        assertTrue(belowHit.isActionable)

        val belowPending = NineTypeAlertEvaluator.evaluatePriceTarget(
            ticker = "TLKM",
            currentPrice = 2_900.0,
            targetPrice = 2_850.0,
            condition = "BELOW"
        )
        assertEquals("PENDING", belowPending.state)
        assertFalse(belowPending.isActionable)

        val invalidZero = NineTypeAlertEvaluator.evaluatePriceTarget(
            ticker = "BBRI",
            currentPrice = 0.0,
            targetPrice = 5_000.0,
            condition = "ABOVE"
        )
        assertEquals("INVALID", invalidZero.state)
        assertFalse(invalidZero.isActionable)
        assertFalse(NineTypeAlertEvaluator.shouldPersistState("ABOVE", invalidZero))

        val invalidNaN = NineTypeAlertEvaluator.evaluatePriceTarget(
            ticker = "BBRI",
            currentPrice = 4_500.0,
            targetPrice = Double.NaN,
            condition = "BELOW"
        )
        assertEquals("INVALID", invalidNaN.state)
        assertFalse(invalidNaN.isActionable)
    }

    // =========================================================================
    // (2) SL_TP_BREACH
    // =========================================================================

    @Test
    fun evaluateSlTpBreach_slBreachedTp1ReachedNormalAndInvalidPrice() {
        val sl = NineTypeAlertEvaluator.evaluateSlTpBreach(
            ticker = "BMRI.JK",
            currentPrice = 5_800.0,
            stopLoss = 5_850.0,
            takeProfit1 = 6_500.0,
            positionId = 11L
        )
        assertEquals(NineTypeAlertType.SL_TP_BREACH, sl.alertType)
        assertEquals("SL_TP_BMRI_11", sl.statusKey)
        assertEquals("SL_BREACHED", sl.state)
        assertTrue(sl.isActionable)
        assertTrue(sl.notifyOnInitialBaseline)

        val tp1 = NineTypeAlertEvaluator.evaluateSlTpBreach(
            ticker = "BMRI",
            currentPrice = 6_500.0,
            stopLoss = 5_850.0,
            takeProfit1 = 6_500.0
        )
        assertEquals("SL_TP_BMRI", tp1.statusKey)
        assertEquals("TP1_REACHED", tp1.state)
        assertTrue(tp1.isActionable)

        val normal = NineTypeAlertEvaluator.evaluateSlTpBreach(
            ticker = "BMRI",
            currentPrice = 6_100.0,
            stopLoss = 5_850.0,
            takeProfit1 = 6_500.0
        )
        assertEquals("NORMAL", normal.state)
        assertFalse(normal.isActionable)

        val invalidPrice = NineTypeAlertEvaluator.evaluateSlTpBreach(
            ticker = "BMRI",
            currentPrice = -10.0,
            stopLoss = 5_850.0,
            takeProfit1 = 6_500.0
        )
        assertEquals("INVALID", invalidPrice.state)
        assertFalse(invalidPrice.isActionable)
        assertFalse(NineTypeAlertEvaluator.shouldPersistState("SL_BREACHED", invalidPrice))
    }

    // =========================================================================
    // (3) VERDICT_CHANGE
    // =========================================================================

    @Test
    fun evaluateVerdictChange_layakTungguHindariUnknownAndBaselineDedupe() {
        val layak = NineTypeAlertEvaluator.evaluateVerdictChange("asii.jk", " layak ", powerScore = 82)
        assertEquals(NineTypeAlertType.VERDICT_CHANGE, layak.alertType)
        assertEquals("VERDICT_ASII", layak.statusKey)
        assertEquals("ASII", layak.ticker)
        assertEquals("LAYAK", layak.state)
        assertTrue(layak.isActionable)
        assertFalse(layak.notifyOnInitialBaseline)
        assertTrue(layak.body.contains("Skor 82"))

        // Baseline establish -> persist, no notify; transition TUNGGU -> LAYAK -> notify
        assertFalse(NineTypeAlertEvaluator.shouldNotify(null, layak))
        assertTrue(NineTypeAlertEvaluator.shouldPersistState(null, layak))
        assertTrue(NineTypeAlertEvaluator.shouldNotify("TUNGGU", layak))

        val tunggu = NineTypeAlertEvaluator.evaluateVerdictChange("ASII", "TUNGGU")
        assertEquals("TUNGGU", tunggu.state)
        assertTrue(tunggu.isActionable)

        val hindari = NineTypeAlertEvaluator.evaluateVerdictChange("ASII", "hindari")
        assertEquals("HINDARI", hindari.state)
        assertTrue(hindari.isActionable)

        val unknown = NineTypeAlertEvaluator.evaluateVerdictChange("ASII", null)
        assertEquals("UNKNOWN", unknown.state)
        assertFalse(unknown.isActionable)
        assertFalse(NineTypeAlertEvaluator.shouldNotify("LAYAK", unknown))
        assertFalse(NineTypeAlertEvaluator.shouldPersistState("LAYAK", unknown))
    }

    // =========================================================================
    // (4) VCP_BREAKOUT
    // =========================================================================

    @Test
    fun evaluateVcpBreakout_shortHistoryReturnsNone() {
        val shortBars = barsFromCloses(List(20) { 1000.0 })
        val sig = NineTypeAlertEvaluator.evaluateVcpBreakout("BBCA", shortBars)
        assertEquals(NineTypeAlertType.VCP_BREAKOUT, sig.alertType)
        assertEquals("VCP_BREAKOUT_BBCA", sig.statusKey)
        assertEquals("UNKNOWN", sig.state)
        assertFalse(sig.isActionable)
        assertFalse(NineTypeAlertEvaluator.shouldPersistState("VCP_BREAKOUT", sig))
    }

    @Test
    fun evaluateVcpBreakout_detectsSqueezeAndVolumeConfirmedBreakout() {
        // Build 30 prior bars:
        // - Bars 0..24: wide range (+/- 60 around 1000 => 12% range) with high volume (1,000,000)
        // - Bars 25..29 (last 5 prior bars): tight contraction (+/- 10 around 1000 => 2% range, ratio ~0.167 <= 0.72)
        //   with dried-up volume (300,000 < 0.82 * vol20)
        val squeezeBars = mutableListOf<RawBar>()
        for (i in 0 until 25) {
            squeezeBars.add(bar(i, open = 1000.0, high = 1060.0, low = 940.0, close = 1000.0, volume = 1_000_000L))
        }
        for (i in 25 until 30) {
            squeezeBars.add(bar(i, open = 1000.0, high = 1010.0, low = 990.0, close = 1002.0, volume = 300_000L))
        }

        // Before breakout bar -> VCP_SQUEEZE (not yet actionable breakout)
        val squeezeOnly = NineTypeAlertEvaluator.evaluateVcpBreakout("ICBP.JK", squeezeBars)
        assertEquals("ICBP", squeezeOnly.ticker)
        assertEquals("VCP_SQUEEZE", squeezeOnly.state)
        assertFalse(squeezeOnly.isActionable)

        // Prior 10D high is max high of bars[20..29] = 1060.0
        // Prior 20D avg volume of bars[10..29] = (15*1_000_000 + 5*300_000)/20 = 825,000
        // Volume needed for 1.3x = 1,072,500
        val breakoutWithVol = squeezeBars + bar(
            dayIndex = 30,
            open = 1010.0,
            high = 1090.0,
            low = 1008.0,
            close = 1085.0, // > 1060.0
            volume = 1_500_000L // ~1.82x vol20
        )
        val breakoutSig = NineTypeAlertEvaluator.evaluateVcpBreakout("ICBP", breakoutWithVol)
        assertEquals("VCP_BREAKOUT", breakoutSig.state)
        assertTrue(breakoutSig.isActionable)
        assertTrue(breakoutSig.notifyOnInitialBaseline)

        // Close > prior10High WITHOUT volume confirmation -> stays VCP_SQUEEZE, not VCP_BREAKOUT
        val breakoutLowVol = squeezeBars + bar(
            dayIndex = 30,
            open = 1010.0,
            high = 1090.0,
            low = 1008.0,
            close = 1085.0,
            volume = 500_000L // < 1.3x vol20
        )
        val lowVolSig = NineTypeAlertEvaluator.evaluateVcpBreakout("ICBP", breakoutLowVol)
        assertEquals("VCP_SQUEEZE", lowVolSig.state)
        assertFalse(lowVolSig.isActionable)
    }

    // =========================================================================
    // (5) RSI_DIVERGENCE
    // =========================================================================

    @Test
    fun evaluateRsiDivergence_shortHistoryAndFlatSeriesReturnNone() {
        val shortSig = NineTypeAlertEvaluator.evaluateRsiDivergence("BBNI", barsFromCloses(List(20) { 4500.0 }))
        assertEquals("UNKNOWN", shortSig.state)
        assertFalse(shortSig.isActionable)
        assertFalse(NineTypeAlertEvaluator.shouldPersistState("BULLISH_DIV", shortSig))

        val flatSig = NineTypeAlertEvaluator.evaluateRsiDivergence("BBNI", barsFromCloses(List(40) { 4500.0 }))
        assertEquals("NONE", flatSig.state)
        assertFalse(flatSig.isActionable)
    }

    @Test
    fun evaluateRsiDivergence_detectsBullishAndBearishDivergence() {
        // Bullish divergence:
        // Sharp sell-off into pivot low 1 (low RSI < 48), strong rebound, then mild dip to a slightly lower low
        // at pivot low 2 (higher RSI by > 2 pts), followed by 3 confirmation bars.
        val bullishCloses = listOf(
            // 0..14: initial steady-high zone
            1000.0, 1005.0, 1010.0, 1008.0, 1012.0,
            1015.0, 1010.0, 1018.0, 1020.0, 1015.0,
            1010.0, 1005.0, 1000.0, 995.0, 990.0,
            // 15..22: sharp drop to pivot low 1 at idx 22 (820.0)
            960.0, 930.0, 900.0, 875.0, 855.0, 840.0, 830.0, 820.0,
            // 23..29: sharp rebound to lift RSI well up
            850.0, 885.0, 915.0, 940.0, 955.0, 945.0, 920.0,
            // 30..33: secondary pullback to lower low at idx 33 (810.0 < 820.0 * 0.995)
            890.0, 860.0, 835.0, 810.0,
            // 34..37: bounce confirming 2-bar pivot low
            835.0, 860.0, 880.0, 895.0
        )
        val bullishBars = barsFromCloses(bullishCloses, spread = 2.0)
        val bullSig = NineTypeAlertEvaluator.evaluateRsiDivergence("ANTM.JK", bullishBars)
        assertEquals(NineTypeAlertType.RSI_DIVERGENCE, bullSig.alertType)
        assertEquals("RSI_DIV_ANTM", bullSig.statusKey)
        assertEquals("BULLISH_DIV", bullSig.state)
        assertTrue(bullSig.isActionable)
        assertTrue(bullSig.title.contains("Bullish"))

        // Bearish divergence:
        // Sharp rally into pivot high 1 (high RSI > 55), deep pullback, then mild rally to a slightly higher high
        // at pivot high 2 (lower RSI by > 2 pts), followed by 3 confirmation bars.
        val bearishCloses = listOf(
            // 0..14: initial steady-low zone
            1000.0, 995.0, 990.0, 992.0, 988.0,
            985.0, 990.0, 982.0, 980.0, 985.0,
            990.0, 995.0, 1000.0, 1005.0, 1010.0,
            // 15..22: sharp rally to pivot high 1 at idx 22 (1200.0)
            1040.0, 1070.0, 1100.0, 1130.0, 1155.0, 1175.0, 1190.0, 1200.0,
            // 23..29: sharp pullback to pull RSI down
            1160.0, 1120.0, 1085.0, 1060.0, 1050.0, 1075.0, 1110.0,
            // 30..33: secondary push to higher high at idx 33 (1215.0 > 1200.0 * 1.005)
            1145.0, 1175.0, 1200.0, 1215.0,
            // 34..37: drop confirming 2-bar pivot high
            1185.0, 1155.0, 1135.0, 1120.0
        )
        val bearishBars = barsFromCloses(bearishCloses, spread = 2.0)
        val bearSig = NineTypeAlertEvaluator.evaluateRsiDivergence("ANTM", bearishBars)
        assertEquals("BEARISH_DIV", bearSig.state)
        assertTrue(bearSig.isActionable)
        assertTrue(bearSig.title.contains("Bearish"))
    }

    // =========================================================================
    // (6) MA_CROSS
    // =========================================================================

    @Test
    fun evaluateMaCross_shortHistoryAndFlatReturnsNone() {
        val shortSig = NineTypeAlertEvaluator.evaluateMaCross("UNTR", barsFromCloses(List(50) { 25_000.0 }))
        assertEquals("UNKNOWN", shortSig.state)
        assertFalse(shortSig.isActionable)
        assertFalse(NineTypeAlertEvaluator.shouldPersistState("GOLDEN_CROSS", shortSig))

        val flatSig = NineTypeAlertEvaluator.evaluateMaCross("UNTR", barsFromCloses(List(60) { 25_000.0 }))
        assertEquals("NONE", flatSig.state)
        assertFalse(flatSig.isActionable)
    }

    @Test
    fun evaluateMaCross_detectsSma20Sma50GoldenAndDeathCross() {
        // 50 bars at 100.0, then 10 bars at 100.0 -> SMA20 == SMA50 == 100.0 at prevIdx (59).
        // Final bar (idx 60) jumps to 150.0 -> SMA20 = 102.5 > SMA50 = 101.0 => GOLDEN_CROSS (SMA20/SMA50).
        val goldenCloses = List(60) { 100.0 } + listOf(150.0)
        val goldenSig = NineTypeAlertEvaluator.evaluateMaCross("ADRO.JK", barsFromCloses(goldenCloses))
        assertEquals(NineTypeAlertType.MA_CROSS, goldenSig.alertType)
        assertEquals("MA_CROSS_20_50_ADRO", goldenSig.statusKey)
        assertEquals("GOLDEN_CROSS", goldenSig.state)
        assertTrue(goldenSig.isActionable)
        assertTrue(goldenSig.title.contains("SMA20/SMA50"))

        // Final bar drops to 50.0 -> SMA20 = 97.5 < SMA50 = 99.0 => DEATH_CROSS (SMA20/SMA50).
        val deathCloses = List(60) { 100.0 } + listOf(50.0)
        val deathSig = NineTypeAlertEvaluator.evaluateMaCross("ADRO", barsFromCloses(deathCloses))
        assertEquals("MA_CROSS_20_50_ADRO", deathSig.statusKey)
        assertEquals("DEATH_CROSS", deathSig.state)
        assertTrue(deathSig.isActionable)
        assertTrue(deathSig.title.contains("SMA20/SMA50"))
    }

    @Test
    fun evaluateMaCross_prioritizesSma50Sma200GoldenAndDeathCross() {
        // 205 bars at 100.0 -> at prevIdx (204), SMA50 == SMA200 == 100.0.
        // Final bar (idx 205) jumps to 200.0 -> SMA50 = 102.0 > SMA200 = 100.5 => GOLDEN_CROSS (SMA50/SMA200).
        val majorGolden = List(205) { 100.0 } + listOf(200.0)
        val goldenSig = NineTypeAlertEvaluator.evaluateMaCross("BBCA", barsFromCloses(majorGolden))
        assertEquals("MA_CROSS_50_200_BBCA", goldenSig.statusKey)
        assertEquals("GOLDEN_CROSS", goldenSig.state)
        assertTrue(goldenSig.isActionable)
        assertTrue(goldenSig.title.contains("SMA50/SMA200"))

        // Final bar drops to 10.0 -> SMA50 = 98.2 < SMA200 = 99.55 => DEATH_CROSS (SMA50/SMA200).
        val majorDeath = List(205) { 100.0 } + listOf(10.0)
        val deathSig = NineTypeAlertEvaluator.evaluateMaCross("BBCA", barsFromCloses(majorDeath))
        assertEquals("MA_CROSS_50_200_BBCA", deathSig.statusKey)
        assertEquals("DEATH_CROSS", deathSig.state)
        assertTrue(deathSig.isActionable)
        assertTrue(deathSig.title.contains("SMA50/SMA200"))
    }

    // =========================================================================
    // (7) REGIME_SHIFT
    // =========================================================================

    @Test
    fun evaluateRegimeShift_riskOnDefensiveUnknownAndDeduplication() {
        val riskOn = NineTypeAlertEvaluator.evaluateRegimeShift(
            regimeStatus = "risk-on",
            regimeLabel = null,
            ihsgClose = 7350.4
        )
        assertEquals(NineTypeAlertType.REGIME_SHIFT, riskOn.alertType)
        assertEquals("REGIME_SHIFT_IHSG", riskOn.statusKey)
        assertEquals("IHSG", riskOn.ticker)
        assertEquals("RISK_ON", riskOn.state)
        assertTrue(riskOn.isActionable)
        assertFalse(riskOn.notifyOnInitialBaseline)
        assertTrue(riskOn.body.contains("IHSG 7350"))
        assertTrue(riskOn.body.contains("Porsi normal"))

        val bullishAlias = NineTypeAlertEvaluator.evaluateRegimeShift("BULLISH")
        assertEquals("RISK_ON", bullishAlias.state)

        val neutralAlias = NineTypeAlertEvaluator.evaluateRegimeShift("NEUTRAL")
        assertEquals("NEUTRAL", neutralAlias.state)
        assertTrue(neutralAlias.isActionable)

        val defensive = NineTypeAlertEvaluator.evaluateRegimeShift(
            regimeStatus = "DEFENSIVE",
            regimeLabel = "Mode Defensif",
            ihsgClose = 6820.0
        )
        assertEquals("DEFENSIVE", defensive.state)
        assertTrue(defensive.isActionable)
        assertTrue(defensive.title.contains("Mode Defensif"))
        assertTrue(defensive.body.contains("Porsi kecil"))

        // Baseline establish -> silent; transition RISK_ON -> DEFENSIVE -> notify
        assertFalse(NineTypeAlertEvaluator.shouldNotify(null, riskOn))
        assertTrue(NineTypeAlertEvaluator.shouldPersistState(null, riskOn))
        assertTrue(NineTypeAlertEvaluator.shouldNotify("RISK_ON", defensive))
        assertFalse(NineTypeAlertEvaluator.shouldNotify("DEFENSIVE", defensive))

        val unknown = NineTypeAlertEvaluator.evaluateRegimeShift("SIDEWAYS")
        assertEquals("UNKNOWN", unknown.state)
        assertFalse(unknown.isActionable)
        assertFalse(NineTypeAlertEvaluator.shouldPersistState("RISK_ON", unknown))
    }

    // =========================================================================
    // (8) CORPORATE_ACTION_NEWS
    // =========================================================================

    @Test
    fun evaluateCorporateActionNews_noneSingleAndPriorityOrderedMultiTags() {
        val empty = NineTypeAlertEvaluator.evaluateCorporateActionNews("TLKM", newsSummary(emptyList()))
        assertEquals(NineTypeAlertType.CORPORATE_ACTION_NEWS, empty.alertType)
        assertEquals("CA_NEWS_TLKM", empty.statusKey)
        assertEquals("NONE", empty.state)
        assertFalse(empty.isActionable)

        val single = NineTypeAlertEvaluator.evaluateCorporateActionNews(
            ticker = "tlkm.jk",
            newsSummary = newsSummary(
                tags = listOf(CorporateActionTag.DIVIDEND),
                headline = "TLKM Umumkan Dividen Tunai Rp178 per Saham"
            )
        )
        assertEquals("TLKM", single.ticker)
        assertEquals("DIVIDEND", single.state)
        assertTrue(single.isActionable)
        assertTrue(single.notifyOnInitialBaseline)
        assertTrue(single.body.contains("TLKM Umumkan Dividen Tunai"))

        // Multi-tag passed out of priority order must normalize deterministically:
        // UMA_SUSPENSION > RIGHTS_ISSUE_HMETD > INDEX_REBALANCING > DIVIDEND > BUYBACK_SPLIT
        val multi = NineTypeAlertEvaluator.evaluateCorporateActionNews(
            ticker = "BREN",
            newsSummary = newsSummary(
                tags = listOf(
                    CorporateActionTag.BUYBACK_SPLIT,
                    CorporateActionTag.RIGHTS_ISSUE_HMETD,
                    CorporateActionTag.UMA_SUSPENSION
                ),
                headline = "BEI Tetapkan UMA dan Suspensi Sementara"
            )
        )
        assertEquals("UMA_SUSPENSION+RIGHTS_ISSUE_HMETD+BUYBACK_SPLIT", multi.state)
        assertTrue(multi.isActionable)
        assertTrue(multi.title.contains(CorporateActionTag.UMA_SUSPENSION.labelId))
    }

    // =========================================================================
    // (9) DIVIDEND_EX_DATE
    // =========================================================================

    @Test
    fun evaluateDividendExDate_h3AndH1RemindersAndNonReminderDays() {
        val today = "2026-04-06" // Monday
        val h1Date = IdxMarketHours.addTradingDaysWib(today, 1)
        val h2Date = IdxMarketHours.addTradingDaysWib(today, 2)
        val h3Date = IdxMarketHours.addTradingDaysWib(today, 3)
        val h5Date = IdxMarketHours.addTradingDaysWib(today, 5)

        val sigH3 = NineTypeAlertEvaluator.evaluateDividendExDate(
            ticker = "bbca.jk",
            exOrPayDateWib = h3Date,
            dividendPerShare = 250.0,
            todayWib = today,
            dividendId = 99L
        )
        assertEquals(NineTypeAlertType.DIVIDEND_EX_DATE, sigH3.alertType)
        assertEquals("BBCA", sigH3.ticker)
        assertEquals("DIV_EX_BBCA_99", sigH3.statusKey)
        assertEquals("H-3:$h3Date", sigH3.state)
        assertTrue(sigH3.isActionable)
        assertTrue(sigH3.notifyOnInitialBaseline)
        assertTrue(sigH3.title.contains("H-3"))

        val sigH1 = NineTypeAlertEvaluator.evaluateDividendExDate(
            ticker = "BBCA",
            exOrPayDateWib = h1Date,
            dividendPerShare = 250.0,
            todayWib = today
        )
        assertEquals("DIV_EX_BBCA_$h1Date", sigH1.statusKey)
        assertEquals("H-1:$h1Date", sigH1.state)
        assertTrue(sigH1.isActionable)
        assertTrue(sigH1.title.contains("H-1"))

        // H-2, H-5, same-day (H-0), and past dates are non-actionable NONE
        val sigH2 = NineTypeAlertEvaluator.evaluateDividendExDate("BBCA", h2Date, 250.0, todayWib = today)
        assertEquals("NONE", sigH2.state)
        assertFalse(sigH2.isActionable)

        val sigH5 = NineTypeAlertEvaluator.evaluateDividendExDate("BBCA", h5Date, 250.0, todayWib = today)
        assertEquals("NONE", sigH5.state)
        assertFalse(sigH5.isActionable)

        val sigSameDay = NineTypeAlertEvaluator.evaluateDividendExDate("BBCA", today, 250.0, todayWib = today)
        assertEquals("NONE", sigSameDay.state)
        assertFalse(sigSameDay.isActionable)

        val sigPast = NineTypeAlertEvaluator.evaluateDividendExDate("BBCA", "2026-04-01", 250.0, todayWib = today)
        assertEquals("NONE", sigPast.state)
        assertFalse(sigPast.isActionable)

        // Weekend skip check: Friday 2026-04-10 -> Monday 2026-04-13 is 1 trading day (H-1)
        val fridayToMonday = NineTypeAlertEvaluator.evaluateDividendExDate(
            ticker = "BBRI",
            exOrPayDateWib = "2026-04-13",
            dividendPerShare = 319.0,
            todayWib = "2026-04-10"
        )
        assertEquals("H-1:2026-04-13", fridayToMonday.state)
        assertTrue(fridayToMonday.isActionable)
    }

    // =========================================================================
    // Batch OHLCV convenience helper
    // =========================================================================

    @Test
    fun evaluateOhlcvSignals_returnsAllThreeOhlcvAlertTypesInOrder() {
        val signals = NineTypeAlertEvaluator.evaluateOhlcvSignals("BBCA", barsFromCloses(List(60) { 9000.0 }))
        assertEquals(4, signals.size)
        assertEquals(NineTypeAlertType.VCP_BREAKOUT, signals[0].alertType)
        assertEquals(NineTypeAlertType.RSI_DIVERGENCE, signals[1].alertType)
        assertEquals(NineTypeAlertType.MA_CROSS, signals[2].alertType)
        assertEquals("MA_CROSS_50_200_BBCA", signals[2].statusKey)
        assertEquals(NineTypeAlertType.MA_CROSS, signals[3].alertType)
        assertEquals("MA_CROSS_20_50_BBCA", signals[3].statusKey)
    }

    @Test
    fun evaluateMaCrossPairs_resetsBothPairKeysOnNone() {
        val flat210 = barsFromCloses(List(210) { 9000.0 })
        val pairs = NineTypeAlertEvaluator.evaluateMaCrossPairs("bbca.jk", flat210)
        assertEquals(2, pairs.size)
        val major = pairs.first { it.statusKey == "MA_CROSS_50_200_BBCA" }
        val swing = pairs.first { it.statusKey == "MA_CROSS_20_50_BBCA" }

        assertEquals("NONE", major.state)
        assertFalse(major.isActionable)
        assertTrue(NineTypeAlertEvaluator.shouldPersistState("GOLDEN_CROSS", major))
        assertFalse(NineTypeAlertEvaluator.shouldNotify("GOLDEN_CROSS", major))

        assertEquals("NONE", swing.state)
        assertFalse(swing.isActionable)
        assertTrue(NineTypeAlertEvaluator.shouldPersistState("DEATH_CROSS", swing))
        assertFalse(NineTypeAlertEvaluator.shouldNotify("DEATH_CROSS", swing))
    }
}
