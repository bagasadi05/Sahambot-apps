package com.example

import com.example.data.remote.FundamentalDto
import com.example.data.remote.LevelsDto
import com.example.data.remote.PowerScoreDto
import com.example.data.remote.QuarterlyMetricDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.domain.DataConfidenceTier
import com.example.domain.EmpiricalRealismEngine
import com.example.domain.IdxIcSector
import com.example.domain.IdxStockMeta
import com.example.domain.IdxSyariahUniverse
import com.example.domain.LiquidityGrade
import com.example.domain.RawBar
import com.example.domain.RiskSeverity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.sin

class EmpiricalRealismAndUniverseTest {

    // =========================================================================
    // 1. IdxSyariahUniverse Tests
    // =========================================================================

    @Test
    fun universe_hasAtLeast220UniqueStocksAcrossBundledAndEffectiveUniverse() {
        val bundledAll = IdxSyariahUniverse.liquidSyariahStocks + IdxSyariahUniverse.liquidNonSyariahStocks
        val bundledUniqueTickers = bundledAll.map { it.ticker.uppercase().trim() }.toSet()

        assertTrue(
            "Expected >= 220 unique bundled stocks, got ${bundledUniqueTickers.size}",
            bundledUniqueTickers.size >= 220
        )

        val effectiveFull = IdxSyariahUniverse.effectiveFullIdxUniverse()
        val effectiveUniqueTickers = effectiveFull.map { it.ticker.uppercase().trim() }.toSet()
        assertTrue(
            "Expected >= 220 unique effective universe stocks, got ${effectiveUniqueTickers.size}",
            effectiveUniqueTickers.size >= 220
        )
        assertEquals(
            "effectiveFullIdxUniverse() must not contain duplicate tickers",
            effectiveFull.size,
            effectiveUniqueTickers.size
        )
    }

    @Test
    fun universe_hasZeroDuplicateTickersAcrossSyariahAndNonSyariah() {
        val syariahTickers = IdxSyariahUniverse.liquidSyariahStocks.map { it.ticker.uppercase().trim() }
        val nonSyariahTickers = IdxSyariahUniverse.liquidNonSyariahStocks.map { it.ticker.uppercase().trim() }

        val syariahDuplicates = syariahTickers.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        assertTrue("Duplicate tickers inside liquidSyariahStocks: $syariahDuplicates", syariahDuplicates.isEmpty())

        val nonSyariahDuplicates = nonSyariahTickers.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        assertTrue("Duplicate tickers inside liquidNonSyariahStocks: $nonSyariahDuplicates", nonSyariahDuplicates.isEmpty())

        val crossOverlap = syariahTickers.toSet().intersect(nonSyariahTickers.toSet())
        assertTrue("Overlap between Syariah and Non-Syariah lists: $crossOverlap", crossOverlap.isEmpty())

        assertTrue("All liquidSyariahStocks must have isSyariah = true", IdxSyariahUniverse.liquidSyariahStocks.all { it.isSyariah })
        assertTrue("All liquidNonSyariahStocks must have isSyariah = false", IdxSyariahUniverse.liquidNonSyariahStocks.all { !it.isSyariah })
    }

    @Test
    fun universe_representsAllElevenIdxIcSectors() {
        val bundledAll = IdxSyariahUniverse.liquidSyariahStocks + IdxSyariahUniverse.liquidNonSyariahStocks
        val representedSectors = bundledAll.map { IdxIcSector.fromRawSector(it.sector) }.toSet()

        assertEquals("Expected 11 IDX-IC sectors enum entries", 11, IdxIcSector.values().size)
        val missingSectors = IdxIcSector.values().toSet() - representedSectors
        assertTrue("Missing IDX-IC sectors in bundled universe: $missingSectors", missingSectors.isEmpty())
    }

    @Test
    fun universe_registerDynamicStock_normalizesAndDoesNotOverwriteBundled() {
        val syariahTicker = "ZYXSYR"
        val nonSyariahTicker = "ZYXCON"

        IdxSyariahUniverse.registerDynamicStock(
            IdxStockMeta(
                ticker = "  zyxsyr.jk ",
                name = "  PT Dynamic Syariah Tbk. ",
                sector = "Technology",
                board = "Pengembangan",
                isSyariah = true
            )
        )
        IdxSyariahUniverse.registerDynamicStock(
            IdxStockMeta(
                ticker = "zyxcon.JK",
                name = "PT Dynamic Conventional Tbk.",
                sector = "Financial Services",
                board = "Utama",
                isSyariah = false
            )
        )

        val syrMeta = IdxSyariahUniverse.findMeta("zyxsyr.jk")
        assertNotNull(syrMeta)
        assertEquals(syariahTicker, syrMeta!!.ticker)
        assertEquals("PT Dynamic Syariah Tbk.", syrMeta.name)
        assertEquals("Pengembangan", syrMeta.board)
        assertTrue(syrMeta.isSyariah)
        assertTrue(IdxSyariahUniverse.isKnownSyariah(syariahTicker))
        assertTrue(IdxSyariahUniverse.effectiveSyariahUniverse().any { it.ticker == syariahTicker })
        assertTrue(IdxSyariahUniverse.effectiveFullIdxUniverse().any { it.ticker == syariahTicker })

        val conMeta = IdxSyariahUniverse.findMeta(nonSyariahTicker)
        assertNotNull(conMeta)
        assertFalse(conMeta!!.isSyariah)
        assertFalse(IdxSyariahUniverse.isKnownSyariah(nonSyariahTicker))
        assertFalse(IdxSyariahUniverse.effectiveSyariahUniverse().any { it.ticker == nonSyariahTicker })
        assertTrue(IdxSyariahUniverse.effectiveFullIdxUniverse().any { it.ticker == nonSyariahTicker })

        // Attempt to overwrite existing bundled ticker BBCA must be ignored
        val originalBbca = IdxSyariahUniverse.findMeta("BBCA")
        assertNotNull(originalBbca)
        IdxSyariahUniverse.registerDynamicStock(
            IdxStockMeta("BBCA.JK", "Fake Override", "Energy", isSyariah = true)
        )
        val afterAttemptBbca = IdxSyariahUniverse.findMeta("BBCA")
        assertEquals(originalBbca!!.name, afterAttemptBbca!!.name)
        assertEquals(originalBbca.sector, afterAttemptBbca.sector)
        assertFalse(afterAttemptBbca.isSyariah)

        // Invalid short/long tickers should be ignored
        IdxSyariahUniverse.registerDynamicStock(IdxStockMeta("A", "Too Short", "Energy"))
        IdxSyariahUniverse.registerDynamicStock(IdxStockMeta("VERYLONGTICKER123", "Too Long", "Energy"))
        assertNull(IdxSyariahUniverse.findMeta("A"))
        assertNull(IdxSyariahUniverse.findMeta("VERYLONGTICKER123"))
    }

    // =========================================================================
    // 2. EmpiricalRealismEngine - Module 1: Empirical Analog Matching
    // =========================================================================

    @Test
    fun empiricalAnalog_on300BarSyntheticHistory_enforcesNonOverlappingWindowsAndValidMetrics() {
        val bars = syntheticTrendingOscillatingBars(count = 300, startPrice = 2_000.0, dailyDrift = 0.0014, ampPct = 0.025)
        val horizon = 20

        val result = EmpiricalRealismEngine.computeEmpiricalAnalog(bars = bars, forwardDays = horizon)

        // Maximum mathematically possible non-overlapping windows from idx=49 to maxStartIdx=(299-20)=279
        val maxNonOverlapping = ((bars.lastIndex - horizon - 49) / horizon) + 1
        assertEquals(horizon, result.forwardDays)
        assertTrue("Expected at least 1 analog sample on 300-bar history, got ${result.sampleCount}", result.sampleCount > 0)
        assertTrue(
            "Sample count ${result.sampleCount} exceeded non-overlapping ceiling $maxNonOverlapping",
            result.sampleCount <= maxNonOverlapping
        )
        assertTrue("hitRatePct must be in 0..100, got ${result.hitRatePct}", result.hitRatePct in 0.0..100.0)
        assertTrue("worstDrawdownPct must be <= 0.0, got ${result.worstDrawdownPct}", result.worstDrawdownPct <= 0.0)
        assertTrue("bestReturnPct (${result.bestReturnPct}) must be >= medianReturnPct (${result.medianReturnPct})", result.bestReturnPct >= result.medianReturnPct)
        assertNotNull(result.currentRsi14)
        assertNotNull(result.currentVolatilityPct)
        assertTrue(result.evidenceSentence.isNotBlank())
        assertTrue("evidenceSentence should cite non-overlapping samples", result.evidenceSentence.contains("non-overlapping"))
        assertTrue("evidenceSentence should cite sampleCount", result.evidenceSentence.contains("${result.sampleCount}"))
    }

    @Test
    fun empiricalAnalog_onInsufficientHistory_returnsTidakCukupData() {
        val shortBars = syntheticTrendingOscillatingBars(count = 40, startPrice = 1_500.0, dailyDrift = 0.001, ampPct = 0.01)
        val result = EmpiricalRealismEngine.computeEmpiricalAnalog(bars = shortBars, forwardDays = 20)

        assertEquals(0, result.sampleCount)
        assertEquals(0.0, result.hitRatePct, 1e-6)
        assertEquals("DATA_TERBATAS", result.currentTrendRegime)
        assertEquals("TIDAK CUKUP DATA", result.confidenceLabel)
        assertTrue(result.evidenceSentence.contains("40 bar"))
    }

    // =========================================================================
    // 3. EmpiricalRealismEngine - Module 2: Data Confidence Audit
    // =========================================================================

    @Test
    fun dataConfidence_highCompletenessVsSparseFundamental_assignsAccurateTiersAndDisclosesProxy() {
        val richBars = syntheticTrendingOscillatingBars(count = 120, startPrice = 4_500.0, volume = 25_000_000L)
        val richDetail = buildRichDetail(ticker = "TLKM", price = 4_800.0, sector = "Communication Services")

        val highAudit = EmpiricalRealismEngine.auditDataConfidence(
            detail = richDetail,
            bars = richBars,
            hasNews = true
        )

        assertEquals(13, highAudit.totalFieldsCount)
        assertEquals(12, highAudit.actualFieldsCount)
        assertEquals(92, highAudit.completenessPct)
        assertEquals(DataConfidenceTier.TINGGI, highAudit.tier)
        assertEquals("TINGGI", highAudit.tierLabel)
        assertTrue(
            "Must honestly disclose missing official IDX Broker Summary / Foreign Flow",
            highAudit.missingOrProxyFields.any { it.contains("Broker Summary", ignoreCase = true) }
        )

        // Sparse detail: missing fundamental, 52W range, levels, news, and short/zero-volume bars
        val sparseBars = syntheticTrendingOscillatingBars(count = 20, startPrice = 500.0, volume = 0L)
        val sparseDetail = StockDetailResponse(
            ticker = "SPARSE",
            price = 500.0,
            isIntradayBar = true,
            fundamental = null,
            levels = null
        )

        val lowAudit = EmpiricalRealismEngine.auditDataConfidence(
            detail = sparseDetail,
            bars = sparseBars,
            hasNews = false
        )

        assertEquals(DataConfidenceTier.RENDAH, lowAudit.tier)
        assertTrue("Sparse completeness (${lowAudit.completenessPct}%) must be < high (${highAudit.completenessPct}%)", lowAudit.completenessPct < highAudit.completenessPct)
        assertTrue("Expected completeness < 50%, got ${lowAudit.completenessPct}%", lowAudit.completenessPct < 50)
        assertTrue(lowAudit.missingOrProxyFields.any { it.contains("PER") })
        assertTrue(lowAudit.missingOrProxyFields.any { it.contains("PBV") })
        assertTrue(lowAudit.missingOrProxyFields.any { it.contains("ROE") })
        assertTrue("Intraday flag should be noted in honestyNote", lowAudit.honestyNote.contains("intraday", ignoreCase = true))
    }

    @Test
    fun dataConfidence_partialFundamental_assignsSedangTier() {
        val bars = syntheticTrendingOscillatingBars(count = 80, startPrice = 2_500.0, volume = 5_000_000L)
        val partialDetail = StockDetailResponse(
            ticker = "PARTIAL",
            price = 2_500.0,
            fiftyTwoWeekHigh = 3_000.0,
            fiftyTwoWeekLow = 2_000.0,
            fundamental = FundamentalDto(
                per = 12.0,
                pbv = 1.5,
                roePct = 14.0,
                derRatio = null,
                marketCapIdr = 25_000_000_000_000.0,
                npmPct = null,
                fcfYieldPct = null,
                quarterly = emptyList()
            ),
            levels = LevelsDto(sl1xAtr = 2_350.0, tp1 = 2_750.0)
        )

        val audit = EmpiricalRealismEngine.auditDataConfidence(detail = partialDetail, bars = bars, hasNews = false)
        // 8 of 13 fields -> 62% -> SEDANG
        assertEquals(8, audit.actualFieldsCount)
        assertEquals(DataConfidenceTier.SEDANG, audit.tier)
        assertTrue(audit.completenessPct in 50..74)
    }

    // =========================================================================
    // 4. EmpiricalRealismEngine - Module 3: Intra-Sector Peers (IDX-IC)
    // =========================================================================

    @Test
    fun intraSectorPeers_ranksWithinSectorDeduplicatesAndOrdersPeers() {
        val universeItems = listOf(
            // Financials (7 unique tickers + 1 duplicate with lower score)
            ScreenerItemDto(ticker = "BBCA", name = "BCA", sector = "Financial Services", price = 10_000.0, powerScore = 88, rsIhsg20d = 6.2, changePercent = 1.2, verdict = "BUY"),
            ScreenerItemDto(ticker = "BMRI", name = "Mandiri", sector = "Financial Services", price = 6_800.0, powerScore = 82, rsIhsg20d = 4.1, changePercent = 0.8, verdict = "BUY"),
            ScreenerItemDto(ticker = "BRIS.JK", name = "BSI", sector = "Financial Services", price = 2_900.0, powerScore = 76, rsIhsg20d = 3.5, changePercent = 1.5, verdict = "BUY"),
            ScreenerItemDto(ticker = "BRIS", name = "BSI Dup Lower", sector = "Financial Services", price = 2_900.0, powerScore = 60, rsIhsg20d = 1.0, changePercent = 0.0, verdict = "WAIT"),
            ScreenerItemDto(ticker = "BBRI", name = "BRI", sector = "Financial Services", price = 4_800.0, powerScore = 74, rsIhsg20d = 2.0, changePercent = 0.4, verdict = "HOLD"),
            ScreenerItemDto(ticker = "BBNI", name = "BNI", sector = "Financial Services", price = 5_200.0, powerScore = 70, rsIhsg20d = 1.1, changePercent = -0.2, verdict = "HOLD"),
            ScreenerItemDto(ticker = "BNGA", name = "CIMB", sector = "Financial Services", price = 1_800.0, powerScore = 65, rsIhsg20d = 0.5, changePercent = 0.0, verdict = "WAIT"),
            ScreenerItemDto(ticker = "BBTN", name = "BTN", sector = "Financial Services", price = 1_300.0, powerScore = 52, rsIhsg20d = -2.4, changePercent = -1.1, verdict = "AVOID"),
            // Other sectors (must be excluded)
            ScreenerItemDto(ticker = "ADRO", name = "Alamtri", sector = "Energy", price = 3_600.0, powerScore = 95, rsIhsg20d = 10.0),
            ScreenerItemDto(ticker = "TLKM", name = "Telkom", sector = "Communication Services", price = 3_200.0, powerScore = 90, rsIhsg20d = 5.0)
        )

        val report = EmpiricalRealismEngine.computeIntraSectorPeers(
            targetTicker = "bris.jk",
            targetSector = IdxIcSector.FINANCIALS,
            universeItems = universeItems
        )

        assertEquals("BRIS", report.targetTicker)
        assertEquals(IdxIcSector.FINANCIALS, report.sector)
        assertEquals(7, report.sectorTotal)
        assertEquals(3, report.rankInSector) // BBCA (88), BMRI (82), BRIS (76)
        assertEquals(76, report.targetPowerScore)
        assertEquals(74.0, report.sectorMedianPowerScore!!, 1e-6) // median of [52, 65, 70, 74, 76, 82, 88]
        assertEquals(5, report.peers.size)
        assertTrue("Peers list must exclude target ticker", report.peers.none { it.ticker == "BRIS" })
        assertTrue("Peers must exclude other sectors", report.peers.none { it.ticker == "ADRO" || it.ticker == "TLKM" })

        // Verify peer ordering: descending by powerScore
        val peerScores = report.peers.mapNotNull { it.powerScore }
        assertEquals(peerScores.sortedDescending(), peerScores)
        assertTrue(report.leadershipSummary.contains("BRIS"))
        assertTrue(report.leadershipSummary.contains("#3"))
    }

    // =========================================================================
    // 5. EmpiricalRealismEngine - Module 4: BEI Execution Realism (ARA/ARB & ADTV)
    // =========================================================================

    @Test
    fun beiExecutionRealism_appliesOfficialBeiAraArbTiersAndFcaBoard() {
        val dummyBars = syntheticTrendingOscillatingBars(count = 30, startPrice = 1_000.0, volume = 50_000_000L)

        // Tier 1: Rp50..Rp200 -> 35%
        val tier35 = EmpiricalRealismEngine.computeBeiExecutionRealism(
            price = 100.0,
            bars = dummyBars,
            orderValueIdr = 10_000_000.0,
            board = "Utama",
            fiftyTwoWeekHigh = 140.0
        )
        assertFalse(tier35.isFcaBoard)
        assertEquals(35.0, tier35.araLimitPct, 1e-6)
        assertEquals(15.0, tier35.arbLimitPct, 1e-6)
        assertEquals(1, tier35.tickFractionIdr)
        assertEquals(135.0, tier35.araPriceIdr, 1e-6)
        assertEquals(85.0, tier35.arbPriceIdr, 1e-6)

        // Tier 2: >Rp200..Rp5000 -> ARA 25%, ARB 15% flat
        val tier25 = EmpiricalRealismEngine.computeBeiExecutionRealism(
            price = 1_000.0,
            bars = dummyBars,
            orderValueIdr = 10_000_000.0,
            board = "Utama",
            fiftyTwoWeekHigh = 1_200.0
        )
        assertFalse(tier25.isFcaBoard)
        assertEquals(25.0, tier25.araLimitPct, 1e-6)
        assertEquals(15.0, tier25.arbLimitPct, 1e-6)
        assertEquals(5, tier25.tickFractionIdr)
        assertEquals(1_250.0, tier25.araPriceIdr, 1e-6)
        assertEquals(850.0, tier25.arbPriceIdr, 1e-6)

        // Tier 3: >Rp5000 -> ARA 20%, ARB 15% flat
        val tier20 = EmpiricalRealismEngine.computeBeiExecutionRealism(
            price = 8_000.0,
            bars = dummyBars,
            orderValueIdr = 10_000_000.0,
            board = "Utama",
            fiftyTwoWeekHigh = 9_000.0
        )
        assertFalse(tier20.isFcaBoard)
        assertEquals(20.0, tier20.araLimitPct, 1e-6)
        assertEquals(15.0, tier20.arbLimitPct, 1e-6)
        assertEquals(25, tier20.tickFractionIdr)
        assertEquals(9_600.0, tier20.araPriceIdr, 1e-6)
        assertEquals(6_800.0, tier20.arbPriceIdr, 1e-6)

        // FCA / PPK Board -> 10% regardless of price tier
        val fcaReport = EmpiricalRealismEngine.computeBeiExecutionRealism(
            price = 1_000.0,
            bars = dummyBars,
            orderValueIdr = 10_000_000.0,
            board = "Pemantauan Khusus (FCA/PPK)",
            fiftyTwoWeekHigh = 1_500.0
        )
        assertTrue(fcaReport.isFcaBoard)
        assertEquals(10.0, fcaReport.araLimitPct, 1e-6)
        assertEquals(10.0, fcaReport.arbLimitPct, 1e-6)
        assertEquals(1_100.0, fcaReport.araPriceIdr, 1e-6)
        assertEquals(900.0, fcaReport.arbPriceIdr, 1e-6)
        assertTrue(
            "FCA board must trigger FCA/PPK warning",
            fcaReport.warnings.any { it.contains("FCA/PPK") || it.contains("Pemantauan Khusus") }
        )
    }

    @Test
    fun beiExecutionRealism_triggersAdtvLiquidityImpactWarningWhenOrderExceedsOnePercentAdtv() {
        // Constant 20D ADTV = Rp1,000 * 5,000,000 shares = Rp5,000,000,000 (Rp5B -> SEDANG)
        val mediumLiquidityBars = constantPriceBars(count = 25, price = 1_000.0, volume = 5_000_000L)

        // Order Rp100,000,000 = 2.0% of Rp5B ADTV (> 1%)
        val heavyOrder = EmpiricalRealismEngine.computeBeiExecutionRealism(
            price = 1_000.0,
            bars = mediumLiquidityBars,
            orderValueIdr = 100_000_000.0,
            board = "Utama",
            fiftyTwoWeekHigh = 1_200.0
        )
        assertEquals(5_000_000_000.0, heavyOrder.adtv20dIdr, 1.0)
        assertEquals(LiquidityGrade.SEDANG, heavyOrder.liquidityGrade)
        assertEquals(2.0, heavyOrder.orderToAdtvPct, 1e-4)
        assertTrue(
            "Expected ADTV >1% impact warning, got: ${heavyOrder.warnings}",
            heavyOrder.warnings.any { it.contains("ADTV 20H (>1%)") }
        )

        // Order Rp20,000,000 = 0.4% of Rp5B ADTV (< 1%) -> no >1% warning
        val lightOrder = EmpiricalRealismEngine.computeBeiExecutionRealism(
            price = 1_000.0,
            bars = mediumLiquidityBars,
            orderValueIdr = 20_000_000.0,
            board = "Utama",
            fiftyTwoWeekHigh = 1_200.0
        )
        assertEquals(0.4, lightOrder.orderToAdtvPct, 1e-4)
        assertFalse(
            "Order < 1% ADTV must not trigger >1% ADTV warning",
            lightOrder.warnings.any { it.contains("ADTV 20H (>1%)") }
        )
    }

    // =========================================================================
    // 6. EmpiricalRealismEngine - Module 5: Pre-Mortem Risks & Unified evaluate()
    // =========================================================================

    @Test
    fun buildPreMortemRisks_prioritizesHighSeverityAndGuaranteesBaselineFloor() {
        val bars = constantPriceBars(count = 30, price = 500.0, volume = 1_000_000L) // ADTV Rp500M -> TIPIS
        val stressedDetail = StockDetailResponse(
            ticker = "RISK",
            sector = "Industrials",
            board = "PPK",
            price = 500.0,
            powerScore = PowerScoreDto(
                pct = 42,
                rating = "HOLD",
                vetoCapped = true,
                vetoReasons = listOf("DER tinggi", "Likuiditas tipis")
            ),
            levels = LevelsDto(sl1xAtr = 440.0, tp1 = 550.0, netRiskRewardRatio = 0.9)
        )
        val bearishRegime = RegimeResponse(
            status = "DEFENSIVE",
            label = "BEARISH / RISK-OFF",
            exposureScale = 0.4,
            vol20Pct = 24.5
        )
        val execReport = EmpiricalRealismEngine.computeBeiExecutionRealism(
            price = 500.0,
            bars = bars,
            orderValueIdr = 25_000_000.0,
            board = "PPK",
            fiftyTwoWeekHigh = 505.0
        )
        val dataAudit = EmpiricalRealismEngine.auditDataConfidence(stressedDetail, bars, hasNews = false)
        val analog = EmpiricalRealismEngine.computeEmpiricalAnalog(bars)

        val risks = EmpiricalRealismEngine.buildPreMortemRisks(
            detail = stressedDetail,
            bars = bars,
            regime = bearishRegime,
            analog = analog,
            dataAudit = dataAudit,
            peerReport = null,
            executionReport = execReport
        )

        assertTrue("Expected 3..5 pre-mortem risks, got ${risks.size}", risks.size in 3..5)
        assertEquals("Risks must have distinct categories", risks.size, risks.map { it.category }.toSet().size)
        // Sorted descending by severity priority
        val priorities = risks.map { it.severity.priority }
        assertEquals(priorities.sortedDescending(), priorities)
        assertEquals(RiskSeverity.TINGGI, risks.first().severity)
        assertTrue(risks.all { it.title.isNotBlank() && it.evidence.isNotBlank() && it.mitigation.isNotBlank() })

        // Even on a clean bullish setup, baseline floor guarantees >= 3 risks
        val cleanBars = syntheticTrendingOscillatingBars(count = 120, startPrice = 5_000.0, volume = 40_000_000L)
        val cleanDetail = buildRichDetail("BBCA", 5_500.0, "Financial Services")
        val cleanRisks = EmpiricalRealismEngine.buildPreMortemRisks(
            detail = cleanDetail,
            bars = cleanBars,
            regime = RegimeResponse(status = "BULL", label = "BULLISH", exposureScale = 1.0, vol20Pct = 11.0)
        )
        assertTrue("Clean setup must still return >= 3 baseline pre-mortem risks, got ${cleanRisks.size}", cleanRisks.size >= 3)
    }

    @Test
    fun unifiedEvaluate_integratesAllFiveModulesAndReflectsCredibilityGap() {
        val liquidBars = syntheticTrendingOscillatingBars(count = 300, startPrice = 4_000.0, dailyDrift = 0.0012, ampPct = 0.02, volume = 25_000_000L)
        val lastClose = liquidBars.last().close
        val highQualityDetail = buildRichDetail(ticker = "TLKM.JK", price = lastClose, sector = "Communication Services")

        val universe = listOf(
            ScreenerItemDto(ticker = "TLKM", name = "Telkom", sector = "Communication Services", price = lastClose, powerScore = 84, rsIhsg20d = 4.5, changePercent = 1.1, verdict = "BUY"),
            ScreenerItemDto(ticker = "ISAT", name = "Indosat", sector = "Communication Services", price = 2_400.0, powerScore = 79, rsIhsg20d = 3.2, changePercent = 0.5, verdict = "BUY"),
            ScreenerItemDto(ticker = "EXCL", name = "XL Axiata", sector = "Communication Services", price = 2_200.0, powerScore = 71, rsIhsg20d = 1.4, changePercent = -0.3, verdict = "HOLD"),
            ScreenerItemDto(ticker = "MTEL", name = "Mitratel", sector = "Communication Services", price = 650.0, powerScore = 66, rsIhsg20d = 0.2, changePercent = 0.0, verdict = "WAIT")
        )

        val bullReport = EmpiricalRealismEngine.evaluate(
            detail = highQualityDetail,
            bars = liquidBars,
            universeItems = universe,
            regime = RegimeResponse(status = "BULL", label = "BULLISH", exposureScale = 1.0, vol20Pct = 12.0),
            orderValueIdr = 25_000_000.0,
            hasNews = true,
            forwardDays = 20
        )

        assertEquals("TLKM", bullReport.ticker)
        assertEquals(IdxIcSector.INFRASTRUCTURE, bullReport.sector)
        assertEquals("Kenapa Skenario Ini Bisa Gagal?", bullReport.preMortemTitle)
        assertEquals(DataConfidenceTier.TINGGI, bullReport.dataConfidence.tier)
        assertEquals(1, bullReport.intraSectorPeers.rankInSector)
        assertEquals(4, bullReport.intraSectorPeers.sectorTotal)
        assertEquals(LiquidityGrade.SANGAT_LIKUID, bullReport.beiExecution.liquidityGrade)
        assertTrue(bullReport.analog.sampleCount > 0)
        assertTrue(bullReport.preMortemRisks.size in 3..5)
        assertTrue(bullReport.overallCredibilityScore in 0..100)
        assertTrue(bullReport.executiveSummary.contains("TLKM"))

        // Compare with low-credibility FCA illiquid sparse stock
        val weakBars = constantPriceBars(count = 25, price = 100.0, volume = 200_000L) // ADTV Rp20M
        val weakDetail = StockDetailResponse(
            ticker = "WEAK",
            sector = "Energy",
            board = "FCA",
            price = 100.0
        )
        val weakReport = EmpiricalRealismEngine.evaluate(
            detail = weakDetail,
            bars = weakBars,
            universeItems = emptyList(),
            regime = RegimeResponse(status = "BEAR", label = "BEARISH", exposureScale = 0.3, vol20Pct = 26.0),
            orderValueIdr = 10_000_000.0,
            hasNews = false
        )

        assertEquals(DataConfidenceTier.RENDAH, weakReport.dataConfidence.tier)
        assertTrue(weakReport.beiExecution.isFcaBoard)
        assertEquals(10.0, weakReport.beiExecution.araLimitPct, 1e-6)
        assertEquals(LiquidityGrade.TIPIS, weakReport.beiExecution.liquidityGrade)
        assertTrue(
            "High-quality liquid stock (${bullReport.overallCredibilityScore}) must score higher than weak FCA stock (${weakReport.overallCredibilityScore})",
            bullReport.overallCredibilityScore > weakReport.overallCredibilityScore
        )
    }

    // =========================================================================
    // Test Helpers
    // =========================================================================

    private fun syntheticTrendingOscillatingBars(
        count: Int,
        startPrice: Double,
        dailyDrift: Double = 0.001,
        ampPct: Double = 0.02,
        volume: Long = 10_000_000L
    ): List<RawBar> {
        val formatter = DateTimeFormatter.ISO_LOCAL_DATE
        val startDate = LocalDate.of(2024, 1, 2)
        val bars = ArrayList<RawBar>(count)
        var base = startPrice
        for (i in 0 until count) {
            base *= (1.0 + dailyDrift)
            val wave = 1.0 + ampPct * sin(i.toDouble() * 0.45)
            val close = (base * wave).coerceAtLeast(50.0)
            val open = close * (1.0 - 0.003 * sin(i.toDouble()))
            val high = maxOf(open, close) * 1.012
            val low = minOf(open, close) * 0.988
            bars += RawBar(
                timestamp = startDate.plusDays(i.toLong()).format(formatter),
                open = open,
                high = high,
                low = low,
                close = close,
                volume = volume
            )
        }
        return bars
    }

    private fun constantPriceBars(count: Int, price: Double, volume: Long): List<RawBar> {
        val formatter = DateTimeFormatter.ISO_LOCAL_DATE
        val startDate = LocalDate.of(2025, 1, 2)
        return (0 until count).map { i ->
            RawBar(
                timestamp = startDate.plusDays(i.toLong()).format(formatter),
                open = price,
                high = price * 1.01,
                low = price * 0.99,
                close = price,
                volume = volume
            )
        }
    }

    private fun buildRichDetail(ticker: String, price: Double, sector: String): StockDetailResponse {
        return StockDetailResponse(
            ticker = ticker,
            name = "$ticker Tbk.",
            sector = sector,
            board = "Utama",
            isSyariah = true,
            isIntradayBar = false,
            price = price,
            fiftyTwoWeekHigh = price * 1.18,
            fiftyTwoWeekLow = price * 0.78,
            distFrom52wHighPct = -abs(((price - price * 1.18) / (price * 1.18)) * 100.0),
            powerScore = PowerScoreDto(pct = 84, rating = "STRONG BUY", vetoCapped = false),
            levels = LevelsDto(
                sl1xAtr = price * 0.94,
                tp1 = price * 1.12,
                netRiskRewardRatio = 2.1,
                arbGapRisk = false
            ),
            fundamental = FundamentalDto(
                per = 13.5,
                pbv = 2.1,
                roePct = 18.4,
                derRatio = 0.65,
                npmPct = 15.2,
                fcfYieldPct = 6.8,
                marketCapIdr = 350_000_000_000_000.0,
                quarterly = listOf(
                    QuarterlyMetricDto(period = "2026Q2", revenueGrowthPct = 8.4, netIncomeGrowthPct = 11.2, npmPct = 15.2)
                )
            )
        )
    }
}
