package com.example

import com.example.data.remote.BankRatiosDto
import com.example.data.remote.FundamentalDto
import com.example.data.remote.QuarterlyMetricDto
import com.example.domain.AltmanZone
import com.example.domain.BeiPricing
import com.example.domain.EarningsQualityGrade
import com.example.domain.IdxIcSector
import com.example.domain.InstitutionalQuantEngine
import com.example.domain.MarketStructureBias
import com.example.domain.RawBar
import com.example.domain.StructureEventType
import com.example.domain.VolatilityRegime
import com.example.domain.WyckoffPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

class InstitutionalQuantEngineTest {

    // =========================================================================
    // HELPER BUILDERS
    // =========================================================================

    private fun bar(
        dayIndex: Int,
        open: Double,
        high: Double,
        low: Double,
        close: Double,
        volume: Long = 5_000_000L
    ): RawBar {
        val month = (dayIndex / 28) + 1
        val day = (dayIndex % 28) + 1
        val ts = String.format("2026-%02d-%02d", month.coerceAtMost(12), day)
        return RawBar(
            timestamp = ts,
            open = open,
            high = high,
            low = low,
            close = close,
            volume = volume
        )
    }

    private fun assertValidBeiTick(price: Double) {
        assertTrue("Price must be positive: $price", price > 0.0)
        val tick = BeiPricing.fractionForPrice(price).toDouble()
        val remainder = abs(price % tick)
        assertTrue(
            "Price $price is not aligned to BEI tick $tick (rem=$remainder)",
            remainder < 1e-6 || abs(remainder - tick) < 1e-6
        )
    }

    private fun buildWaveBars(
        count: Int,
        startPrice: Double,
        slopePerBar: Double,
        waveAmp: Double,
        wavePeriod: Double = 12.0,
        upVolume: Long = 8_000_000L,
        downVolume: Long = 4_000_000L
    ): List<RawBar> {
        return (0 until count).map { i ->
            val center = (startPrice + i * slopePerBar + waveAmp * sin(2.0 * Math.PI * i / wavePeriod))
                .coerceAtLeast(100.0)
            val prevCenter = (startPrice + (i - 1) * slopePerBar + waveAmp * sin(2.0 * Math.PI * (i - 1) / wavePeriod))
                .coerceAtLeast(100.0)
            val isUp = center >= prevCenter
            val open = if (isUp) center - 15.0 else center + 15.0
            val close = center
            val high = maxOf(open, close) + 12.0
            val low = (minOf(open, close) - 12.0).coerceAtLeast(50.0)
            bar(i, open, high, low, close, if (isUp) upVolume else downVolume)
        }
    }

    // =========================================================================
    // PILLAR 1: PIOTROSKI F-SCORE, ALTMAN Z''-SCORE & EARNINGS QUALITY
    // =========================================================================

    @Test
    fun `null fundamental returns safe NA quality report`() {
        val report = InstitutionalQuantEngine.evaluateFundamentalQuality(
            fundamental = null,
            sector = IdxIcSector.INDUSTRIALS
        )

        assertEquals(0, report.piotroskiFScore)
        assertEquals("N/A", report.piotroskiLabel)
        assertTrue(report.piotroskiCriteria.isEmpty())
        assertNull(report.altmanZScoreProxy)
        assertEquals(AltmanZone.NOT_APPLICABLE, report.altmanZone)
        assertEquals(EarningsQualityGrade.N_A, report.earningsQualityGrade)
        assertNull(report.accrualsSpreadPct)
    }

    @Test
    fun `strong non-financial company achieves 9 of 9 Piotroski safe Altman Z and A-plus grade`() {
        val strongFundamental = FundamentalDto(
            per = 10.0, // Earnings yield = 10%
            forwardPer = 8.5,
            pbv = 2.2,
            roePct = 22.0,
            derRatio = 0.45,
            dividendYieldPct = 4.5, // Payout proxy = 45% (in 10..85)
            npmPct = 18.0,
            fcfYieldPct = 9.5, // Accruals spread = 10.0 - 9.5 = 0.5% (<= 2.0%)
            forensicPenalty = 0,
            quarterly = listOf(
                QuarterlyMetricDto("2026Q3", revenueGrowthPct = 14.0, netIncomeGrowthPct = 18.0, npmPct = 18.5),
                QuarterlyMetricDto("2026Q2", revenueGrowthPct = 11.0, netIncomeGrowthPct = 12.0, npmPct = 17.0)
            )
        )

        val report = InstitutionalQuantEngine.evaluateFundamentalQuality(
            fundamental = strongFundamental,
            sector = IdxIcSector.CONSUMER_NON_CYCLICALS
        )

        assertEquals(9, report.piotroskiCriteria.size)
        assertEquals(9, report.piotroskiFScore)
        assertTrue(report.piotroskiLabel.startsWith("KUAT"))
        assertNotNull(report.altmanZScoreProxy)
        assertTrue("Expected Safe Altman Z > 2.60, got ${report.altmanZScoreProxy}", report.altmanZScoreProxy!! > 2.60)
        assertEquals(AltmanZone.SAFE, report.altmanZone)
        assertEquals(EarningsQualityGrade.A_PLUS, report.earningsQualityGrade)
        assertEquals(0.5, report.accrualsSpreadPct!!, 1e-6)
    }

    @Test
    fun `distressed non-financial company triggers low Piotroski Altman distress and grade D`() {
        val distressed = FundamentalDto(
            per = -15.0,
            pbv = 0.4,
            roePct = -18.0,
            derRatio = 4.5,
            dividendYieldPct = 0.0,
            npmPct = -12.0,
            fcfYieldPct = -8.0,
            forensicPenalty = 25,
            quarterly = listOf(
                QuarterlyMetricDto("2026Q3", revenueGrowthPct = -15.0, netIncomeGrowthPct = -40.0, npmPct = -12.0),
                QuarterlyMetricDto("2026Q2", revenueGrowthPct = -5.0, netIncomeGrowthPct = -10.0, npmPct = -6.0)
            )
        )

        val report = InstitutionalQuantEngine.evaluateFundamentalQuality(
            fundamental = distressed,
            sector = IdxIcSector.BASIC_MATERIALS
        )

        assertEquals(9, report.piotroskiCriteria.size)
        assertTrue("Expected low F-Score <= 2, got ${report.piotroskiFScore}", report.piotroskiFScore <= 2)
        assertTrue(report.piotroskiLabel.startsWith("LEMAH"))
        assertNotNull(report.altmanZScoreProxy)
        assertTrue("Expected Distress Altman Z < 1.10, got ${report.altmanZScoreProxy}", report.altmanZScoreProxy!! < 1.10)
        assertEquals(AltmanZone.DISTRESS, report.altmanZone)
        assertEquals(EarningsQualityGrade.D, report.earningsQualityGrade)
    }

    @Test
    fun `financials sector marks Altman Z-Score as N-A and evaluates bank ratios`() {
        val bankFundamental = FundamentalDto(
            per = 18.0,
            forwardPer = 16.0,
            pbv = 3.8,
            roePct = 21.0,
            derRatio = 5.5,
            dividendYieldPct = 3.0, // Payout proxy = 54%
            npmPct = 38.0,
            fcfYieldPct = null, // Banks rely on NIM/NPF/CAR/CASA
            forensicPenalty = 0,
            bankRatios = BankRatiosDto(
                nimPct = 5.8,
                npfGrossPct = 1.8,
                carPct = 26.5,
                casaPct = 81.0
            ),
            quarterly = listOf(
                QuarterlyMetricDto("2026Q3", revenueGrowthPct = 9.5, netIncomeGrowthPct = 12.0, npmPct = 38.5),
                QuarterlyMetricDto("2026Q2", revenueGrowthPct = 8.0, netIncomeGrowthPct = 10.0, npmPct = 37.5)
            )
        )

        val report = InstitutionalQuantEngine.evaluateFundamentalQuality(
            fundamental = bankFundamental,
            sector = IdxIcSector.FINANCIALS
        )

        assertNull("Altman Z must be null for FINANCIALS", report.altmanZScoreProxy)
        assertEquals(AltmanZone.NOT_APPLICABLE, report.altmanZone)
        assertEquals(9, report.piotroskiFScore)
        assertEquals(EarningsQualityGrade.A_PLUS, report.earningsQualityGrade)
        assertTrue(report.summaryNote.contains("Altman Z N/A"))
    }

    @Test
    fun `non-finite fundamental values are sanitized without NaN propagation`() {
        val corrupted = FundamentalDto(
            per = Double.NaN,
            forwardPer = Double.POSITIVE_INFINITY,
            pbv = Double.NaN,
            roePct = Double.NEGATIVE_INFINITY,
            derRatio = Double.NaN,
            dividendYieldPct = Double.NaN,
            npmPct = Double.NaN,
            fcfYieldPct = Double.NaN
        )

        val report = InstitutionalQuantEngine.evaluateFundamentalQuality(corrupted, IdxIcSector.ENERGY)
        assertEquals(9, report.piotroskiCriteria.size)
        assertTrue(report.piotroskiFScore in 0..9)
        assertNull(report.altmanZScoreProxy)
        assertEquals(AltmanZone.NOT_APPLICABLE, report.altmanZone)
        assertNull(report.accrualsSpreadPct)
    }

    // =========================================================================
    // PILLAR 2: MULTI-MODEL INTRINSIC VALUATION & BEI TICK ROUNDING
    // =========================================================================

    @Test
    fun `null fundamental or non-positive or NaN price returns NA valuation report`() {
        val sampleFundamental = FundamentalDto(per = 10.0, pbv = 1.5, roePct = 16.0)

        val nullPrice = InstitutionalQuantEngine.evaluateIntrinsicValuation(null, sampleFundamental, IdxIcSector.ENERGY)
        val zeroPrice = InstitutionalQuantEngine.evaluateIntrinsicValuation(0.0, sampleFundamental, IdxIcSector.ENERGY)
        val negPrice = InstitutionalQuantEngine.evaluateIntrinsicValuation(-2500.0, sampleFundamental, IdxIcSector.ENERGY)
        val nanPrice = InstitutionalQuantEngine.evaluateIntrinsicValuation(Double.NaN, sampleFundamental, IdxIcSector.ENERGY)
        val nullFund = InstitutionalQuantEngine.evaluateIntrinsicValuation(2500.0, null, IdxIcSector.ENERGY)

        listOf(nullPrice, zeroPrice, negPrice, nanPrice, nullFund).forEach { r ->
            assertEquals("N/A", r.valuationStatus)
            assertNull(r.blendedIntrinsicValueIdr)
            assertNull(r.dcf3StageValueIdr)
            assertNull(r.grahamNumberIdr)
            assertNull(r.marginOfSafetyPct)
            assertTrue(r.modelBreakdown.isEmpty())
        }
    }

    @Test
    fun `multi-model valuation computes exact Graham Sector PER normalized weights and BEI tick rounding`() {
        val price = 3_250.0
        val sector = IdxIcSector.INFRASTRUCTURE // medianPer = 16.0, medianPbv = 2.0, medianRoePct = 12.5
        val fundamental = FundamentalDto(
            per = 10.0,        // EPS = 325.0
            forwardPer = 8.5,
            pbv = 1.6,         // BVPS = 2031.25
            roePct = 18.0,
            derRatio = 0.65,
            dividendYieldPct = 4.0,
            fcfYieldPct = 7.5,
            quarterly = listOf(QuarterlyMetricDto("2026Q3", revenueGrowthPct = 10.0, netIncomeGrowthPct = 14.0, npmPct = 15.0))
        )

        val report = InstitutionalQuantEngine.evaluateIntrinsicValuation(price, fundamental, sector)

        assertNotNull(report.dcf3StageValueIdr)
        assertNotNull(report.grahamNumberIdr)
        assertNotNull(report.pegFairValueIdr)
        assertNotNull(report.sectorPerValueIdr)
        assertNotNull(report.pbvRoeValueIdr)
        assertNotNull(report.blendedIntrinsicValueIdr)
        assertNotNull(report.targetLowIdr)
        assertNotNull(report.targetHighIdr)
        assertEquals(5, report.modelBreakdown.size)

        // Exact Graham Number = sqrt(22.5 * EPS * BVPS) rounded to BEI tick
        val eps = price / 10.0
        val bvps = price / 1.6
        val expectedGraham = BeiPricing.roundToBeiFraction(sqrt(22.5 * eps * bvps))
        assertEquals(expectedGraham, report.grahamNumberIdr!!, 1e-6)

        // Exact Sector PER = EPS * sector.medianPer rounded to BEI tick
        val expectedSectorPer = BeiPricing.roundToBeiFraction(eps * sector.medianPer)
        assertEquals(expectedSectorPer, report.sectorPerValueIdr!!, 1e-6)

        // Weights sum to 1.0
        assertEquals(1.0, report.modelBreakdown.sumOf { it.weight }, 1e-6)

        // Range ordering & MoS / Upside formulas
        val blended = report.blendedIntrinsicValueIdr!!
        assertTrue(report.targetLowIdr!! <= blended)
        assertTrue(blended <= report.targetHighIdr!!)
        assertEquals(((blended - price) / blended) * 100.0, report.marginOfSafetyPct!!, 1e-6)
        assertEquals(((blended - price) / price) * 100.0, report.upsidePct!!, 1e-6)

        // Every output price must obey BEI Peraturan II-A tick fractions
        listOf(
            report.dcf3StageValueIdr!!,
            report.grahamNumberIdr,
            report.pegFairValueIdr!!,
            report.sectorPerValueIdr,
            report.pbvRoeValueIdr!!,
            blended,
            report.targetLowIdr,
            report.targetHighIdr
        ).forEach { assertValidBeiTick(it) }
    }

    @Test
    fun `valuation statuses accurately distinguish DEEP_VALUE from OVERVALUED`() {
        val cheapFund = FundamentalDto(
            per = 5.5,
            pbv = 0.7,
            roePct = 18.0,
            derRatio = 0.4,
            dividendYieldPct = 6.0,
            fcfYieldPct = 12.0
        )
        val expensiveFund = FundamentalDto(
            per = 55.0,
            pbv = 9.0,
            roePct = 12.0,
            derRatio = 2.5,
            dividendYieldPct = 0.5,
            fcfYieldPct = 1.0
        )

        val deepValue = InstitutionalQuantEngine.evaluateIntrinsicValuation(1_500.0, cheapFund, IdxIcSector.CONSUMER_NON_CYCLICALS)
        val overvalued = InstitutionalQuantEngine.evaluateIntrinsicValuation(8_500.0, expensiveFund, IdxIcSector.INDUSTRIALS)

        assertEquals("DEEP_VALUE", deepValue.valuationStatus)
        assertTrue(deepValue.marginOfSafetyPct!! >= 30.0)
        assertTrue(deepValue.upsidePct!! > 0.0)

        assertEquals("OVERVALUED", overvalued.valuationStatus)
        assertTrue(overvalued.marginOfSafetyPct!! <= -15.0)
        assertTrue(overvalued.upsidePct!! < 0.0)
    }

    @Test
    fun `BEI tick rounding aligns valuation prices across all five Peraturan II-A tiers`() {
        val testPrices = listOf(120.0, 340.0, 1_150.0, 3_400.0, 9_500.0)
        val fund = FundamentalDto(per = 11.0, pbv = 1.5, roePct = 16.0, derRatio = 0.6, fcfYieldPct = 7.0)

        for (p in testPrices) {
            val report = InstitutionalQuantEngine.evaluateIntrinsicValuation(p, fund, IdxIcSector.INDUSTRIALS)
            assertNotNull(report.blendedIntrinsicValueIdr)
            assertValidBeiTick(report.blendedIntrinsicValueIdr!!)
            assertValidBeiTick(report.targetLowIdr!!)
            assertValidBeiTick(report.targetHighIdr!!)
        }
    }

    // =========================================================================
    // PILLAR 3: SMART MONEY CONCEPTS (SMC) & WYCKOFF PHASE
    // =========================================================================

    @Test
    fun `short OHLCV list returns safe default SMC report`() {
        val emptyReport = InstitutionalQuantEngine.analyzeSmartMoneyStructure(emptyList())
        val shortBars = (0 until 10).map { i -> bar(i, 1000.0, 1020.0, 990.0, 1010.0) }
        val shortReport = InstitutionalQuantEngine.analyzeSmartMoneyStructure(shortBars, pivotLookback = 3)

        listOf(emptyReport, shortReport).forEach { r ->
            assertEquals(MarketStructureBias.RANGING, r.structureBias)
            assertTrue(r.swingHighs.isEmpty())
            assertTrue(r.swingLows.isEmpty())
            assertNull(r.latestStructureEvent)
            assertTrue(r.activeBullishFvgs.isEmpty())
            assertTrue(r.activeBearishFvgs.isEmpty())
            assertNull(r.latestBullishOrderBlock)
            assertNull(r.latestBearishOrderBlock)
            assertEquals(WyckoffPhase.ACCUMULATION, r.wyckoffPhase)
            assertEquals(20, r.wyckoffConfidencePct)
        }
    }

    @Test
    fun `flat price series produces no false swing highs or lows`() {
        val flatBars = (0 until 40).map { i -> bar(i, 2000.0, 2000.0, 2000.0, 2000.0, 1_000_000L) }
        val report = InstitutionalQuantEngine.analyzeSmartMoneyStructure(flatBars)

        assertTrue(report.swingHighs.isEmpty())
        assertTrue(report.swingLows.isEmpty())
        assertTrue(report.recentEvents.isEmpty())
        assertEquals(MarketStructureBias.RANGING, report.structureBias)
    }

    @Test
    fun `uptrend detects bullish BOS bullish order block and Wyckoff MARKUP`() {
        val bars = buildWaveBars(
            count = 80,
            startPrice = 2000.0,
            slopePerBar = 18.0,
            waveAmp = 90.0,
            wavePeriod = 14.0,
            upVolume = 9_000_000L,
            downVolume = 3_000_000L
        )

        val report = InstitutionalQuantEngine.analyzeSmartMoneyStructure(bars, pivotLookback = 3)

        assertEquals(MarketStructureBias.BULLISH, report.structureBias)
        assertTrue(report.swingHighs.isNotEmpty())
        assertTrue(report.swingLows.isNotEmpty())
        assertTrue(report.recentEvents.any { it.type == StructureEventType.BOS_BULLISH })
        assertNotNull("Expected bullish order block before bullish BOS", report.latestBullishOrderBlock)
        assertTrue(report.latestBullishOrderBlock!!.isBullish)
        assertEquals(WyckoffPhase.MARKUP, report.wyckoffPhase)
        assertTrue(report.wyckoffConfidencePct >= 60)
    }

    @Test
    fun `downtrend detects bearish BOS bearish order block and Wyckoff MARKDOWN`() {
        val bars = buildWaveBars(
            count = 80,
            startPrice = 5000.0,
            slopePerBar = -22.0,
            waveAmp = 90.0,
            wavePeriod = 14.0,
            upVolume = 3_000_000L,
            downVolume = 9_000_000L
        )

        val report = InstitutionalQuantEngine.analyzeSmartMoneyStructure(bars, pivotLookback = 3)

        assertEquals(MarketStructureBias.BEARISH, report.structureBias)
        assertTrue(report.recentEvents.any { it.type == StructureEventType.BOS_BEARISH })
        assertNotNull("Expected bearish order block before bearish BOS", report.latestBearishOrderBlock)
        assertFalse(report.latestBearishOrderBlock!!.isBullish)
        assertEquals(WyckoffPhase.MARKDOWN, report.wyckoffPhase)
    }

    @Test
    fun `trend reversal from bearish to bullish triggers CHOCH_BULLISH and bullish to bearish triggers CHOCH_BEARISH`() {
        // Phase 1: downtrend -> establishes BEARISH bias
        // Phase 2: strong rally -> breaks active swing high -> CHOCH_BULLISH
        val downThenUp = mutableListOf<RawBar>()
        val pricesDownUp = listOf(
            // Initial swing high around idx 3 (3200), then drop to swing low around idx 9 (2700),
            // bounce to lower swing high around idx 15 (3000), break below 2700 at idx 20 (BOS_BEARISH),
            // form swing low around idx 22 (2400), then rally above 3000 at idx 28 (CHOCH_BULLISH)
            3000.0, 3050.0, 3120.0, 3200.0, 3100.0, 3000.0, 2900.0, 2820.0, 2750.0, 2700.0,
            2760.0, 2830.0, 2890.0, 2940.0, 2980.0, 3000.0, 2920.0, 2840.0, 2760.0, 2680.0,
            2600.0, 2500.0, 2400.0, 2520.0, 2660.0, 2800.0, 2920.0, 3060.0, 3180.0, 3250.0,
            3300.0, 3340.0
        )
        pricesDownUp.forEachIndexed { i, c ->
            val prev = if (i == 0) c else pricesDownUp[i - 1]
            val o = prev
            downThenUp.add(bar(i, o, maxOf(o, c) + 10.0, minOf(o, c) - 10.0, c))
        }

        val revBull = InstitutionalQuantEngine.analyzeSmartMoneyStructure(downThenUp, pivotLookback = 2)
        assertTrue(
            "Expected CHOCH_BULLISH in events: ${revBull.recentEvents.map { it.type }}",
            revBull.recentEvents.any { it.type == StructureEventType.CHOCH_BULLISH }
        )
        assertEquals(MarketStructureBias.BULLISH, revBull.structureBias)

        // Mirror: uptrend -> BOS_BULLISH -> reversal breakdown -> CHOCH_BEARISH
        val upThenDown = mutableListOf<RawBar>()
        val pricesUpDown = listOf(
            2000.0, 1960.0, 1920.0, 1880.0, 1950.0, 2020.0, 2100.0, 2180.0, 2240.0, 2300.0,
            2240.0, 2180.0, 2120.0, 2060.0, 2020.0, 2000.0, 2080.0, 2180.0, 2260.0, 2360.0,
            2440.0, 2520.0, 2600.0, 2480.0, 2340.0, 2200.0, 2080.0, 1940.0, 1820.0, 1760.0,
            1720.0, 1680.0
        )
        pricesUpDown.forEachIndexed { i, c ->
            val prev = if (i == 0) c else pricesUpDown[i - 1]
            val o = prev
            upThenDown.add(bar(i, o, maxOf(o, c) + 10.0, minOf(o, c) - 10.0, c))
        }

        val revBear = InstitutionalQuantEngine.analyzeSmartMoneyStructure(upThenDown, pivotLookback = 2)
        assertTrue(
            "Expected CHOCH_BEARISH in events: ${revBear.recentEvents.map { it.type }}",
            revBear.recentEvents.any { it.type == StructureEventType.CHOCH_BEARISH }
        )
        assertEquals(MarketStructureBias.BEARISH, revBear.structureBias)
    }

    @Test
    fun `bullish and bearish Fair Value Gaps are detected and filtered when mitigated`() {
        // Bullish FVG series:
        // 1) Mitigated bullish FVG at index 4 (bar[2].high=2000, bar[4].low=2100), filled at index 6 (low=1980)
        // 2) Active bullish FVG at index 11 (bar[9].high=2200, bar[11].low=2320), never filled
        val bullBars = listOf(
            bar(0, 1950.0, 2000.0, 1940.0, 1970.0),
            bar(1, 1970.0, 2000.0, 1960.0, 1980.0),
            bar(2, 1980.0, 2000.0, 1970.0, 1990.0),
            bar(3, 2000.0, 2110.0, 1990.0, 2100.0),
            bar(4, 2110.0, 2160.0, 2100.0, 2150.0), // Bullish FVG #1: 2000..2100
            bar(5, 2140.0, 2150.0, 2060.0, 2070.0),
            bar(6, 2060.0, 2110.0, 1980.0, 2050.0), // Mitigates FVG #1 (low 1980 <= 2000)
            bar(7, 2050.0, 2150.0, 2040.0, 2140.0),
            bar(8, 2140.0, 2180.0, 2100.0, 2170.0),
            bar(9, 2170.0, 2200.0, 2140.0, 2190.0),
            bar(10, 2200.0, 2330.0, 2170.0, 2320.0),
            bar(11, 2330.0, 2400.0, 2320.0, 2390.0), // Bullish FVG #2: 2200..2320 (active)
            bar(12, 2390.0, 2410.0, 2325.0, 2400.0),
            bar(13, 2400.0, 2420.0, 2390.0, 2410.0),
            bar(14, 2410.0, 2430.0, 2400.0, 2420.0),
            bar(15, 2420.0, 2440.0, 2410.0, 2430.0)
        )

        val bullReport = InstitutionalQuantEngine.analyzeSmartMoneyStructure(bullBars, pivotLookback = 2)
        assertEquals(1, bullReport.activeBullishFvgs.size)
        val activeBull = bullReport.activeBullishFvgs.first()
        assertEquals(11, activeBull.index)
        assertTrue(activeBull.isBullish)
        assertEquals(2200.0, activeBull.lowerPrice, 1e-6)
        assertEquals(2320.0, activeBull.upperPrice, 1e-6)
        assertFalse(activeBull.mitigated)

        // Bearish FVG series:
        // 1) Mitigated bearish FVG at index 4 (bar[2].low=3000, bar[4].high=2900), filled at index 6 (high=3020)
        // 2) Active bearish FVG at index 11 (bar[9].low=2800, bar[11].high=2680), never filled
        val bearBars = listOf(
            bar(0, 3050.0, 3060.0, 3000.0, 3030.0),
            bar(1, 3030.0, 3040.0, 3000.0, 3020.0),
            bar(2, 3020.0, 3030.0, 3000.0, 3010.0),
            bar(3, 3000.0, 3010.0, 2890.0, 2900.0),
            bar(4, 2890.0, 2900.0, 2840.0, 2850.0), // Bearish FVG #1: 2900..3000
            bar(5, 2860.0, 2940.0, 2850.0, 2930.0),
            bar(6, 2940.0, 3020.0, 2890.0, 2950.0), // Mitigates FVG #1 (high 3020 >= 3000)
            bar(7, 2950.0, 2960.0, 2850.0, 2860.0),
            bar(8, 2860.0, 2900.0, 2820.0, 2830.0),
            bar(9, 2830.0, 2860.0, 2800.0, 2810.0),
            bar(10, 2800.0, 2830.0, 2670.0, 2680.0),
            bar(11, 2670.0, 2680.0, 2600.0, 2610.0), // Bearish FVG #2: 2680..2800 (active)
            bar(12, 2610.0, 2675.0, 2590.0, 2600.0),
            bar(13, 2600.0, 2610.0, 2580.0, 2590.0),
            bar(14, 2590.0, 2600.0, 2570.0, 2580.0),
            bar(15, 2580.0, 2590.0, 2560.0, 2570.0)
        )

        val bearReport = InstitutionalQuantEngine.analyzeSmartMoneyStructure(bearBars, pivotLookback = 2)
        assertEquals(1, bearReport.activeBearishFvgs.size)
        val activeBear = bearReport.activeBearishFvgs.first()
        assertEquals(11, activeBear.index)
        assertFalse(activeBear.isBullish)
        assertEquals(2680.0, activeBear.lowerPrice, 1e-6)
        assertEquals(2800.0, activeBear.upperPrice, 1e-6)
        assertFalse(activeBear.mitigated)
    }

    // =========================================================================
    // PILLAR 4: HALF-KELLY POSITION SIZING
    // =========================================================================

    @Test
    fun `half-Kelly sizing computes exact Kelly fraction cap and BEI lot count`() {
        // p = 0.60, avgWin = 10%, avgLoss = 5% -> b = 2.0
        // Full Kelly = 0.60 - (0.40 / 2.0) = 0.40 (40%)
        // Half Kelly = 20%, capped at maxAllocationPct = 15%
        val report = InstitutionalQuantEngine.computeHalfKellySizing(
            winRatePct = 60.0,
            avgWinPct = 10.0,
            avgLossPct = 5.0,
            capitalIdr = 100_000_000.0,
            entryPrice = 2_000.0,
            stopLoss = null,
            maxAllocationPct = 15.0
        )

        assertTrue(report.hasPositiveEdge)
        assertEquals(2.0, report.payoffRatio, 1e-6)
        assertEquals(40.0, report.fullKellyPct, 1e-6)
        assertEquals(20.0, report.halfKellyPct, 1e-6)
        assertEquals(15.0, report.cappedAllocationPct, 1e-6)
        assertEquals(15_000_000.0, report.recommendedCapitalIdr, 1e-3)

        val expectedCostPerLot = 2_000.0 * BeiPricing.SHARES_PER_LOT * (1.0 + BeiPricing.BUY_FEE_RATE)
        val expectedLots = floor(15_000_000.0 / expectedCostPerLot).toInt()
        assertEquals(expectedLots, report.recommendedLots)
    }

    @Test
    fun `half-Kelly returns zero allocation on negative expectancy or invalid inputs`() {
        val negEdge = InstitutionalQuantEngine.computeHalfKellySizing(
            winRatePct = 30.0,
            avgWinPct = 5.0,
            avgLossPct = 10.0,
            capitalIdr = 100_000_000.0,
            entryPrice = 1_000.0
        )
        assertFalse(negEdge.hasPositiveEdge)
        assertEquals(0.0, negEdge.fullKellyPct, 1e-6)
        assertEquals(0.0, negEdge.halfKellyPct, 1e-6)
        assertEquals(0.0, negEdge.cappedAllocationPct, 1e-6)
        assertEquals(0, negEdge.recommendedLots)

        val zeroCap = InstitutionalQuantEngine.computeHalfKellySizing(60.0, 10.0, 5.0, capitalIdr = 0.0, entryPrice = 1_000.0)
        val negPrice = InstitutionalQuantEngine.computeHalfKellySizing(60.0, 10.0, 5.0, capitalIdr = 100_000_000.0, entryPrice = -500.0)
        val zeroWin = InstitutionalQuantEngine.computeHalfKellySizing(60.0, 0.0, 5.0, capitalIdr = 100_000_000.0, entryPrice = 1_000.0)

        assertEquals(0, zeroCap.recommendedLots)
        assertEquals(0, negPrice.recommendedLots)
        assertFalse(zeroWin.hasPositiveEdge)
    }

    @Test
    fun `half-Kelly handles negative avgLossPct sign and tightens lot sizing on FCA ARB gap risk`() {
        // Entry 1000, SL 910 => 9% distance. On FCA (10% ARB), 9% >= 7.5% triggers ARB gap risk (1% risk budget vs 2%).
        val regular = InstitutionalQuantEngine.computeHalfKellySizing(
            winRatePct = 65.0,
            avgWinPct = 12.0,
            avgLossPct = -6.0, // negative sign should be normalized via abs()
            capitalIdr = 100_000_000.0,
            entryPrice = 1_000.0,
            stopLoss = 910.0,
            isFca = false,
            maxAllocationPct = 20.0
        )
        val fca = InstitutionalQuantEngine.computeHalfKellySizing(
            winRatePct = 65.0,
            avgWinPct = 12.0,
            avgLossPct = -6.0,
            capitalIdr = 100_000_000.0,
            entryPrice = 1_000.0,
            stopLoss = 910.0,
            isFca = true,
            maxAllocationPct = 20.0
        )

        assertEquals(6.0, regular.avgLossPct, 1e-6)
        assertTrue(regular.hasPositiveEdge)
        assertTrue("FCA ARB gap risk should reduce lots (${fca.recommendedLots} < ${regular.recommendedLots})", fca.recommendedLots < regular.recommendedLots)
    }

    // =========================================================================
    // PILLAR 4: SHARPE, SORTINO & CALMAR RATIOS
    // =========================================================================

    @Test
    fun `short or non-positive bar series returns zeroed risk-adjusted ratios`() {
        val shortBars = (0 until 8).map { i -> bar(i, 1000.0, 1010.0, 990.0, 1000.0 + i * 5.0) }
        val zeroBars = (0 until 15).map { i -> bar(i, 0.0, 0.0, 0.0, 0.0) }

        val rShort = InstitutionalQuantEngine.computeRiskAdjustedRatios(shortBars)
        val rZero = InstitutionalQuantEngine.computeRiskAdjustedRatios(zeroBars)

        listOf(rShort, rZero).forEach { r ->
            assertEquals(0.0, r.annualizedReturnPct, 1e-9)
            assertEquals(0.0, r.annualizedVolatilityPct, 1e-9)
            assertEquals(0.0, r.maxDrawdownPct, 1e-9)
            assertEquals(0.0, r.sharpeRatio, 1e-9)
            assertEquals(0.0, r.sortinoRatio, 1e-9)
            assertEquals(0.0, r.calmarRatio, 1e-9)
        }
    }

    @Test
    fun `uptrend with controlled pullback yields positive Sharpe Sortino Calmar and exact max drawdown`() {
        // Construct 60 bars: steady growth from 1000 to 1500, with a known 10% pullback in the middle
        val closes = mutableListOf<Double>()
        var p = 1000.0
        for (i in 0 until 60) {
            p = when (i) {
                0 -> 1000.0
                in 1..25 -> p * 1.012
                26 -> p * 0.95
                27 -> p * (0.90 / 0.95) // exact 10% drawdown from bar 25 peak
                else -> p * 1.012
            }
            closes.add(p)
        }
        val bars = closes.mapIndexed { i, c -> bar(i, c * 0.995, c * 1.01, c * 0.99, c) }

        val ratios = InstitutionalQuantEngine.computeRiskAdjustedRatios(bars, riskFreeRateAnnualPct = 6.0)

        assertEquals(59, ratios.sampleDays)
        assertTrue("Expected positive CAGR, got ${ratios.annualizedReturnPct}", ratios.annualizedReturnPct > 20.0)
        assertTrue("Expected positive volatility, got ${ratios.annualizedVolatilityPct}", ratios.annualizedVolatilityPct > 0.0)
        assertEquals(10.0, ratios.maxDrawdownPct, 0.05)
        assertTrue("Expected positive Sharpe, got ${ratios.sharpeRatio}", ratios.sharpeRatio > 1.0)
        assertTrue("Expected positive Sortino, got ${ratios.sortinoRatio}", ratios.sortinoRatio > 1.0)
        val expectedCalmar = (ratios.annualizedReturnPct / 100.0) / (ratios.maxDrawdownPct / 100.0)
        assertEquals(expectedCalmar, ratios.calmarRatio, 1e-4)
    }

    @Test
    fun `steady downtrend yields negative CAGR and negative Sharpe ratio`() {
        var p = 4000.0
        val bars = (0 until 40).map { i ->
            if (i > 0) p *= if (i % 5 == 0) 1.005 else 0.985
            bar(i, p * 1.005, p * 1.01, p * 0.99, p)
        }

        val ratios = InstitutionalQuantEngine.computeRiskAdjustedRatios(bars, riskFreeRateAnnualPct = 6.0)

        assertTrue(ratios.annualizedReturnPct < 0.0)
        assertTrue(ratios.sharpeRatio < 0.0)
        assertTrue(ratios.sortinoRatio < 0.0)
        assertTrue(ratios.calmarRatio < 0.0)
        assertTrue(ratios.maxDrawdownPct > 20.0)
    }

    // =========================================================================
    // PILLAR 4: PARKINSON, YANG-ZHANG VOLATILITY & 5D/20D VOLATILITY CONE
    // =========================================================================

    @Test
    fun `Parkinson volatility matches closed-form analytical formula and guards edge cases`() {
        // Every bar has H/L = 1.04 => Parkinson daily variance = ln(1.04)^2 / (4 * ln(2))
        val ratio = 1.04
        val bars = (0 until 10).map { i -> bar(i, 1020.0, 1000.0 * ratio, 1000.0, 1020.0) }

        val pk5 = InstitutionalQuantEngine.computeParkinsonVolatility(bars, window = 5)
        assertNotNull(pk5)
        val expected = sqrt((ln(ratio) * ln(ratio) / (4.0 * ln(2.0))) * 252.0) * 100.0
        assertEquals(expected, pk5!!, 1e-6)

        // Edge cases: window < 2, insufficient bars, non-positive or inverted H < L
        assertNull(InstitutionalQuantEngine.computeParkinsonVolatility(bars, window = 1))
        assertNull(InstitutionalQuantEngine.computeParkinsonVolatility(bars, window = 15))
        val badBars = bars.dropLast(1) + bar(9, 1000.0, 990.0, 1010.0, 1000.0) // high < low
        assertNull(InstitutionalQuantEngine.computeParkinsonVolatility(badBars, window = 5))
        val zeroLowBars = bars.dropLast(1) + bar(9, 1000.0, 1020.0, 0.0, 1000.0)
        assertNull(InstitutionalQuantEngine.computeParkinsonVolatility(zeroLowBars, window = 5))
    }

    @Test
    fun `Yang-Zhang volatility matches exact analytical formula and handles short or invalid bars`() {
        // 6 bars => window = 5 (needs window + 1 = 6 bars)
        val bars = listOf(
            bar(0, 1000.0, 1010.0, 990.0, 1000.0),
            bar(1, 1010.0, 1030.0, 1000.0, 1020.0),
            bar(2, 1015.0, 1035.0, 1005.0, 1010.0),
            bar(3, 1025.0, 1050.0, 1015.0, 1040.0),
            bar(4, 1030.0, 1045.0, 1010.0, 1020.0),
            bar(5, 1035.0, 1060.0, 1025.0, 1050.0)
        )

        val window = 5
        val actual = InstitutionalQuantEngine.computeYangZhangVolatility(bars, window)
        assertNotNull(actual)

        // Independent Yang-Zhang calculation
        val oRet = DoubleArray(window)
        val cRet = DoubleArray(window)
        var rsSum = 0.0
        for (i in 0 until window) {
            val prev = bars[i]
            val curr = bars[i + 1]
            oRet[i] = ln(curr.open / prev.close)
            cRet[i] = ln(curr.close / curr.open)
            rsSum += ln(curr.high / curr.close) * ln(curr.high / curr.open) +
                ln(curr.low / curr.close) * ln(curr.low / curr.open)
        }
        fun sVar(a: DoubleArray): Double {
            val m = a.average()
            return a.sumOf { (it - m) * (it - m) } / (a.size - 1).toDouble()
        }
        val k = 0.34 / (1.34 + (window + 1.0) / (window - 1.0))
        val yzVar = sVar(oRet) + k * sVar(cRet) + (1.0 - k) * (rsSum / window.toDouble())
        val expected = sqrt(yzVar * 252.0) * 100.0

        assertEquals(expected, actual!!, 1e-6)

        // Edge cases
        assertNull(InstitutionalQuantEngine.computeYangZhangVolatility(bars, window = 6)) // needs 7 bars
        assertNull(InstitutionalQuantEngine.computeYangZhangVolatility(bars, window = 1))
        val invalid = bars.dropLast(1) + bar(5, -10.0, 1060.0, 1025.0, 1050.0)
        assertNull(InstitutionalQuantEngine.computeYangZhangVolatility(invalid, window = 5))
    }

    @Test
    fun `volatility cone 5D and 20D maintains quantile monotonicity and detects volatility spike`() {
        // 50 quiet bars followed by 10 high-volatility bars -> 5D YZ > 20D YZ and elevated/extreme regime
        val bars = mutableListOf<RawBar>()
        var price = 2000.0
        for (i in 0 until 60) {
            val isSpike = i >= 50
            val rangePct = if (isSpike) 0.06 else 0.008
            val gapPct = if (isSpike) (if (i % 2 == 0) 0.025 else -0.022) else (if (i % 2 == 0) 0.002 else -0.002)
            val open = price * (1.0 + gapPct)
            val close = open * (1.0 + (if (i % 3 == 0) rangePct * 0.5 else -rangePct * 0.4))
            val high = maxOf(open, close) * (1.0 + rangePct * 0.5)
            val low = minOf(open, close) * (1.0 - rangePct * 0.5)
            bars.add(bar(i, open, high, low, close))
            price = close
        }

        val cone = InstitutionalQuantEngine.computeVolatilityCone(bars)

        listOf(cone.cone5d, cone.cone20d).forEach { w ->
            assertNotNull(w.currentYangZhangPct)
            assertNotNull(w.currentParkinsonPct)
            assertNotNull(w.yzMinPct)
            assertNotNull(w.yzP25Pct)
            assertNotNull(w.yzMedianPct)
            assertNotNull(w.yzP75Pct)
            assertNotNull(w.yzMaxPct)
            val yzMin = w.yzMinPct!!
            val yzP25 = w.yzP25Pct!!
            val yzMed = w.yzMedianPct!!
            val yzP75 = w.yzP75Pct!!
            val yzMax = w.yzMaxPct!!
            assertTrue(yzMin <= yzP25)
            assertTrue(yzP25 <= yzMed)
            assertTrue(yzMed <= yzP75)
            assertTrue(yzP75 <= yzMax)
            assertTrue(w.yzPercentileRankPct!! in 0.0..100.0)
        }

        assertNotNull(cone.termStructureSpreadPct)
        assertTrue(
            "Expected short-term volatility spike (5D > 20D), spread=${cone.termStructureSpreadPct}",
            cone.termStructureSpreadPct!! > 0.0
        )
        assertTrue(
            "Expected ELEVATED or EXTREME regime, got ${cone.volatilityRegime}",
            cone.volatilityRegime == VolatilityRegime.ELEVATED || cone.volatilityRegime == VolatilityRegime.EXTREME
        )

        // Short series -> UNKNOWN regime
        val shortCone = InstitutionalQuantEngine.computeVolatilityCone(bars.take(4))
        assertEquals(VolatilityRegime.UNKNOWN, shortCone.volatilityRegime)
        assertNull(shortCone.termStructureSpreadPct)
    }

    // =========================================================================
    // END-TO-END UNIFIED ANALYZE
    // =========================================================================

    @Test
    fun `unified analyze normalizes ticker integrates all four pillars and respects distress guard`() {
        val uptrendBars = buildWaveBars(
            count = 75,
            startPrice = 3000.0,
            slopePerBar = 15.0,
            waveAmp = 80.0,
            wavePeriod = 14.0
        )
        val strongFundamental = FundamentalDto(
            per = 8.0,
            forwardPer = 7.0,
            pbv = 1.4,
            roePct = 20.0,
            derRatio = 0.4,
            dividendYieldPct = 5.0,
            npmPct = 18.0,
            fcfYieldPct = 11.0,
            forensicPenalty = 0,
            quarterly = listOf(
                QuarterlyMetricDto("2026Q3", revenueGrowthPct = 15.0, netIncomeGrowthPct = 20.0, npmPct = 18.5),
                QuarterlyMetricDto("2026Q2", revenueGrowthPct = 12.0, netIncomeGrowthPct = 15.0, npmPct = 17.5)
            )
        )

        val strongReport = InstitutionalQuantEngine.analyze(
            ticker = "  tlkm.jk ",
            bars = uptrendBars,
            fundamental = strongFundamental,
            sector = IdxIcSector.INFRASTRUCTURE,
            capitalIdr = 100_000_000.0,
            winRatePct = 62.0,
            avgWinPct = 10.0,
            avgLossPct = 5.0
        )

        assertEquals("TLKM", strongReport.ticker)
        assertEquals(IdxIcSector.INFRASTRUCTURE, strongReport.sector)
        assertTrue(strongReport.institutionalScore in 76..100)
        assertEquals("STRONG_BUY", strongReport.institutionalConviction)
        assertTrue(strongReport.risk.kellySizing.recommendedLots > 0)

        // Distress safeguard: even with strong uptrend bars, distressed non-financial cannot be STRONG_BUY or ACCUMULATE
        val distressedFundamental = FundamentalDto(
            per = -10.0,
            pbv = 0.3,
            roePct = -25.0,
            derRatio = 5.0,
            npmPct = -15.0,
            fcfYieldPct = -10.0,
            forensicPenalty = 25
        )
        val distressReport = InstitutionalQuantEngine.analyze(
            ticker = "DIST.JK",
            bars = uptrendBars,
            fundamental = distressedFundamental,
            sector = IdxIcSector.INDUSTRIALS,
            winRatePct = 62.0,
            avgWinPct = 10.0,
            avgLossPct = 5.0
        )

        assertEquals(AltmanZone.DISTRESS, distressReport.quality.altmanZone)
        assertTrue(
            "Distressed stock must not be STRONG_BUY or ACCUMULATE, got ${distressReport.institutionalConviction}",
            distressReport.institutionalConviction == "HOLD" || distressReport.institutionalConviction == "AVOID"
        )
    }

    @Test
    fun `half-Kelly returns zero lots when slPlan riskBasedLots is zero and guards NaN inputs`() {
        // Capital 5,000,000 IDR, 2% risk budget = 100,000 IDR.
        // Entry 9,500, SL 8,000 -> 1 lot loss ~ 153,425 IDR > 100,000 -> riskBasedLots == 0.
        // Must return 0 lots (never fall back to uncapped allocLots).
        val zeroRiskLots = InstitutionalQuantEngine.computeHalfKellySizing(
            winRatePct = 65.0,
            avgWinPct = 15.0,
            avgLossPct = 5.0,
            capitalIdr = 5_000_000.0,
            entryPrice = 9_500.0,
            stopLoss = 8_000.0,
            isFca = false,
            maxAllocationPct = 25.0
        )
        assertTrue(zeroRiskLots.hasPositiveEdge)
        assertEquals(0, zeroRiskLots.recommendedLots)

        val nanWinRate = InstitutionalQuantEngine.computeHalfKellySizing(
            winRatePct = Double.NaN,
            avgWinPct = 10.0,
            avgLossPct = 5.0,
            capitalIdr = 100_000_000.0,
            entryPrice = 2_000.0
        )
        assertFalse(nanWinRate.hasPositiveEdge)
        assertEquals(0, nanWinRate.recommendedLots)
        assertTrue(nanWinRate.fullKellyPct.isFinite())

        val nanCapital = InstitutionalQuantEngine.computeHalfKellySizing(
            winRatePct = 60.0,
            avgWinPct = 10.0,
            avgLossPct = 5.0,
            capitalIdr = Double.NaN,
            entryPrice = 2_000.0
        )
        assertFalse(nanCapital.hasPositiveEdge)
        assertEquals(0, nanCapital.recommendedLots)
    }
}
