package com.example

import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.remote.FundamentalDto
import com.example.data.remote.GoogleNewsRssClient
import com.example.data.remote.LevelsDto
import com.example.data.remote.PillarScoresDto
import com.example.data.remote.PowerScoreDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.domain.BeginnerEducationCatalog
import com.example.domain.CorporateActionTag
import com.example.domain.IdxIcSector
import com.example.domain.IdxMarketHours
import com.example.domain.IndonesianNewsNlpEngine
import com.example.domain.NewsSentimentLabel
import com.example.domain.RawBar
import com.example.domain.RawNewsArticle
import com.example.domain.SevenLayerProEngine
import com.example.domain.SignalEvaluationPoint
import com.example.domain.ThesisStatus
import com.example.domain.TwelveFactorCrossSectionalEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SevenLayerEngineTest {

    @Test
    fun `indonesian news nlp handles compound phrases negation time decay and corporate actions`() {
        val now = 1_760_000_000_000L
        val xml = """
            <rss><channel>
              <item>
                <title>BBCA cetak rekor laba bersih naik 15% dan bagikan dividen jumbo - Kontan</title>
                <link>https://example.com/1</link>
                <pubDate>Mon, 12 Oct 2026 08:00:00 +0700</pubDate>
              </item>
              <item>
                <title>Emiten X tidak mencatat rugi bersih namun waspada rights issue dilutif - Bisnis</title>
                <link>https://example.com/2</link>
                <pubDate>Mon, 12 Oct 2026 07:00:00 +0700</pubDate>
              </item>
            </channel></rss>
        """.trimIndent()

        val parsed = GoogleNewsRssClient.parseRssXml(xml, fallbackNowMillis = now)
        assertEquals(2, parsed.size)
        assertEquals("Kontan", parsed[0].source)

        val posArticle = IndonesianNewsNlpEngine.analyzeArticle(parsed[0], now)
        assertEquals(NewsSentimentLabel.POSITIF, posArticle.sentiment)
        assertTrue(posArticle.corporateActions.contains(CorporateActionTag.DIVIDEND))

        // Negation flips positive phrase "laba bersih naik" -> negative
        val negated = IndonesianNewsNlpEngine.analyzeArticle(
            RawNewsArticle("Emiten tidak mencatatkan laba bersih naik tahun ini", "CNBC", "", now),
            now
        )
        assertEquals(NewsSentimentLabel.NEGATIF, negated.sentiment)

        val caWarning = IndonesianNewsNlpEngine.detectCorporateActions("BEI kenakan status UMA dan suspensi saham")
        assertTrue(caWarning.contains(CorporateActionTag.UMA_SUSPENSION))
        assertTrue(IndonesianNewsNlpEngine.computeTimeDecayWeight(0.0) > IndonesianNewsNlpEngine.computeTimeDecayWeight(7.0))
    }

    @Test
    fun `twelve factor cross sectional engine ranks Q1 to Q5 with clipped z-scores`() {
        val tickers = listOf("T1", "T2", "T3", "T4", "T5", "T6")
        val rawFactors = tickers.mapIndexed { idx, t ->
            val slope = (idx - 2.5) * 1.5
            val bars = (0 until 65).map { d ->
                val base = 1000.0 + d * slope + (if (d % 2 == 0) 3.0 else -2.0)
                RawBar("2026-01-${(d % 28) + 1}", base, base + 12.0, base - 10.0, base.coerceAtLeast(100.0), 5_000_000L + idx * 1_000_000L)
            }
            TwelveFactorCrossSectionalEngine.extractRawFactors(t, "Energy", bars)!!
        }

        val ranked = TwelveFactorCrossSectionalEngine.rankUniverse(rawFactors)
        assertEquals(6, ranked.size)
        assertEquals("Q5", ranked["T6"]?.quintile)
        assertEquals("Q1", ranked["T1"]?.quintile)
        ranked.values.forEach { r ->
            assertTrue(r.marketZScore12 in -3.0..3.0)
            assertTrue(r.marketPercentile in 1..99)
        }
    }

    @Test
    fun `seven layer report computes 3-pin powerscore forensic audit fair value and 5-sec checklist`() {
        val bars = (0 until 60).map { d ->
            val close = 2000.0 + d * 8.0
            RawBar("2026-08-${(d % 28) + 1}", close - 10, close + 15, close - 15, close, 3_000_000L)
        }
        val detail = StockDetailResponse(
            ticker = "TLKM",
            name = "Telkom Indonesia Tbk.",
            sector = "Communication Services",
            board = "Utama",
            isSyariah = true,
            price = 2480.0,
            powerScore = PowerScoreDto(pct = 68, rating = "KUAT"),
            pillarScores = PillarScoresDto(75, 70, 68, 72, 74),
            levels = LevelsDto(sl1xAtr = 2320.0, tp1 = 2780.0, tp2 = 2960.0, netRiskRewardRatio = 1.9),
            fundamental = FundamentalDto(per = 11.0, pbv = 1.8, roePct = 18.0, derRatio = 0.7, dividendYieldPct = 4.5, fcfYieldPct = 6.2, npmPct = 16.0, scorePct = 76)
        )
        val news = IndonesianNewsNlpEngine.analyzeBatch(
            listOf(RawNewsArticle("TLKM laba bersih naik dan tebar dividen jumbo", "Kontan", "", System.currentTimeMillis()))
        )
        val report = SevenLayerProEngine.buildSevenLayerReport(
            detail = detail,
            bars = bars,
            regime = RegimeResponse(status = "RISK_ON", label = "Risk-On"),
            newsSummary = news
        )

        assertTrue(report.powerScore3Pin.totalScore >= 65)
        assertTrue(report.powerScore3Pin.hardVetoes.isEmpty())
        assertEquals("SIAP LANJUT", report.fiveSecondCheck.verdictBadge)
        assertEquals(6, report.sixPartChecklist.size)
        assertEquals(6, report.sixPillarMatrix.size)
        assertEquals(3, report.scenarios.size)
        assertNotNull(report.fairValue.fairValueIdr)
        assertEquals("BERSIH (A)", report.forensicAudit.healthGrade)
    }

    @Test
    fun `portfolio risk computes VaR95 ES95 two-layer inverse-vol weights and stockbit ticket`() {
        val returns = listOf(-0.045, -0.032, -0.018, -0.005, 0.002, 0.010, 0.015, 0.022, -0.011, 0.008, 0.004, -0.025, 0.012, 0.019, -0.008, 0.003, 0.006, -0.002, 0.011, 0.007)
        val (var95, es95) = SevenLayerProEngine.computeHistoricalVarAndEs95(returns)
        assertTrue(var95 > 0.0)
        assertTrue(es95 >= var95)

        val weights = SevenLayerProEngine.computeTwoLayerInverseVolWeights(
            tickers = listOf("BBCA", "BBRI", "TLKM", "ADRO"),
            annualizedVolByTicker = mapOf("BBCA" to 0.18, "BBRI" to 0.22, "TLKM" to 0.25, "ADRO" to 0.40),
            sectorByTicker = mapOf(
                "BBCA" to IdxIcSector.FINANCIALS,
                "BBRI" to IdxIcSector.FINANCIALS,
                "TLKM" to IdxIcSector.INFRASTRUCTURE,
                "ADRO" to IdxIcSector.ENERGY
            ),
            perPositionCap = 0.35,
            perSectorCap = 0.45
        )
        assertEquals(1.0, weights.values.sum(), 0.01)
        assertTrue((weights["BBCA"] ?: 0.0) + (weights["BBRI"] ?: 0.0) <= 0.46)

        val ticket = SevenLayerProEngine.formatStockbitOrderTicket("BBCA", 5, 9500.0, 9100.0, 10200.0)
        assertTrue(ticket.contains("TIKET ORDER SIAP STOCKBIT"))
        assertTrue(ticket.contains("BBCA"))
    }

    @Test
    fun `live scorecard computes spearman IC and newey-west t_hac accurately`() {
        val points = listOf(
            SignalEvaluationPoint("A", 1.8, "Q5", 12.0, 2.0),
            SignalEvaluationPoint("B", 1.2, "Q5", 9.0, 2.0),
            SignalEvaluationPoint("C", 0.6, "Q4", 5.5, 1.5),
            SignalEvaluationPoint("D", 0.1, "Q3", 2.0, 1.0),
            SignalEvaluationPoint("E", -0.8, "Q2", -1.5, 1.0),
            SignalEvaluationPoint("F", -1.5, "Q1", -5.0, 1.0)
        )
        val scorecard = SevenLayerProEngine.computeLiveScorecard(totalLogged = 8, maturedPoints = points)
        assertEquals(6, scorecard.maturedCount)
        assertEquals(2, scorecard.pendingCount)
        assertTrue(scorecard.spearmanRankIc > 0.9)
        assertTrue(scorecard.q5VsQ1SpreadPct > 10.0)
        assertTrue(scorecard.neweyWestTHac > 0.0)
    }

    @Test
    fun `thesis tracker journal analytics market calendar and beginner catalog work`() {
        val pos = PortfolioPositionEntity(
            id = 1L, ticker = "BRIS", name = "BSI", isSyariah = true, status = "MATCHED",
            orderValidity = "GTC", lots = 10, entryPrice = 2500.0, stopLoss = 2350.0, takeProfit1 = 2800.0,
            orderDateWib = "2026-10-01", lastPrice = 2300.0
        )
        val thesis = SevenLayerProEngine.evaluatePositionThesis(pos, ScreenerItemDto("BRIS", price = 2300.0, verdict = "TUNGGU", powerScore = 40))
        assertEquals(ThesisStatus.GUGUR, thesis.status)

        val journal = SevenLayerProEngine.computeJournalAnalytics(
            listOf(
                RealizedTradeEntity(
                    ticker = "BBCA", name = "BCA", isSyariah = false, lots = 5, entryPrice = 9000.0, exitPrice = 9600.0,
                    buyCostIdr = 4_506_750.0, sellProceedsNetIdr = 4_788_000.0, realizedPnlIdr = 281_250.0,
                    realizedPnlPct = 6.24, buyDateWib = "2026-10-01", sellDateWib = "2026-10-15",
                    signalPrice = 8950.0, slippagePct = 0.56, maePct = -1.2, mfePct = 7.4, rMultiple = 1.8, alphaVsIhsgPct = 4.1
                )
            )
        )
        assertEquals(100.0, journal.winRatePct, 0.01)
        assertEquals(1.8, journal.avgRMultiple, 0.01)

        // XIDX holiday & 20-trading-day calculation
        assertTrue(IdxMarketHours.isHolidayWib("2026-08-17"))
        assertFalse(IdxMarketHours.isTradingDayWib("2026-08-17"))
        val after20 = IdxMarketHours.addTradingDaysWib("2026-10-01", 20)
        assertEquals(20, IdxMarketHours.tradingDaysBetween("2026-10-01", after20))

        assertEquals(6, BeginnerEducationCatalog.capitalPresets.size)
        assertEquals(5, BeginnerEducationCatalog.fiveStepBeginnerGuide.size)
        assertTrue(BeginnerEducationCatalog.glossaryEntries.size >= 20)
    }

    @Test
    fun `computePortfolioRisk aggregates multi-tranche weights deduplicates allocations and renormalizes missing returns`() {
        val bbcaTranche1 = PortfolioPositionEntity(
            id = 1L, ticker = "BBCA", name = "BCA", isSyariah = false, status = "MATCHED",
            orderValidity = "GTC", lots = 10, entryPrice = 9000.0, stopLoss = 8600.0, takeProfit1 = 9800.0,
            orderDateWib = "2026-10-01", lastPrice = 9500.0
        )
        val bbcaTranche2 = PortfolioPositionEntity(
            id = 2L, ticker = "BBCA", name = "BCA", isSyariah = false, status = "MATCHED",
            orderValidity = "GTC", lots = 10, entryPrice = 9200.0, stopLoss = 8500.0, takeProfit1 = 10000.0,
            orderDateWib = "2026-10-05", lastPrice = 9500.0
        )
        val tlkm = PortfolioPositionEntity(
            id = 3L, ticker = "TLKM", name = "Telkom", isSyariah = true, status = "MATCHED",
            orderValidity = "GTC", lots = 20, entryPrice = 3000.0, stopLoss = 2850.0, takeProfit1 = 3300.0,
            orderDateWib = "2026-10-05", lastPrice = 3000.0
        )
        val bbcaReturns = List(15) { 0.01 }
        val ihsgReturns = List(15) { 0.005 }

        // Only 2 tranches of BBCA -> targetAllocations deduplicated to size 1
        val singleTickerRisk = SevenLayerProEngine.computePortfolioRisk(
            positions = listOf(bbcaTranche1, bbcaTranche2),
            returnsByTicker = mapOf("BBCA" to bbcaReturns),
            ihsgReturns = ihsgReturns,
            totalCapitalIdr = 100_000_000.0
        )
        assertEquals(1, singleTickerRisk.targetInvVolWeights.size)
        assertEquals("BBCA", singleTickerRisk.targetInvVolWeights.first().ticker)
        assertTrue(singleTickerRisk.missingReturnTickers.isEmpty())
        assertEquals(100.0 * Math.pow(1.01, 15.0), singleTickerRisk.equityCurvePortfolio.last(), 1e-4)

        // Multi-tranche BBCA + TLKM where TLKM has no return history -> renormalized to BBCA 100% + missingReturnTickers populated
        val mixedRisk = SevenLayerProEngine.computePortfolioRisk(
            positions = listOf(bbcaTranche1, bbcaTranche2, tlkm),
            returnsByTicker = mapOf("BBCA" to bbcaReturns),
            ihsgReturns = ihsgReturns,
            totalCapitalIdr = 100_000_000.0
        )
        assertEquals(2, mixedRisk.targetInvVolWeights.size)
        assertEquals(listOf("TLKM"), mixedRisk.missingReturnTickers)
        assertNotNull(mixedRisk.coverageNote)
        assertEquals(100.0 * Math.pow(1.01, 15.0), mixedRisk.equityCurvePortfolio.last(), 1e-4)
    }

    @Test
    fun `buildBuyPackage guards zero or NaN entryPrice and never overflows to Int MAX_VALUE`() {
        val zeroEntry = ScreenerItemDto(
            ticker = "BBCA", price = 9500.0, entryPrice = 0.0, stopLoss = 9000.0, takeProfit1 = 10300.0,
            powerScore = 80, verdict = "LAYAK", vetoCapped = false, sector = "Financials"
        )
        val nanEntry = ScreenerItemDto(
            ticker = "TLKM", price = 3000.0, entryPrice = Double.NaN, stopLoss = 2850.0, takeProfit1 = 3300.0,
            powerScore = 75, verdict = "LAYAK", vetoCapped = false, sector = "Infrastructure"
        )
        val pkg = SevenLayerProEngine.buildBuyPackage(
            candidates = listOf(zeroEntry, nanEntry),
            capitalIdr = 50_000_000.0,
            regime = RegimeResponse(status = "RISK_ON", label = "Risk-On")
        )
        assertEquals(2, pkg.size)
        pkg.forEach { alloc ->
            assertTrue("entryPrice must be > 0", alloc.entryPrice > 0.0)
            assertTrue("lots must not overflow to Int.MAX_VALUE", alloc.recommendedLots in 1 until 10_000)
        }
        assertEquals(9500.0, pkg.first { it.ticker == "BBCA" }.entryPrice, 0.01)
        assertEquals(3000.0, pkg.first { it.ticker == "TLKM" }.entryPrice, 0.01)
    }

    @Test
    fun `computeTwoLayerInverseVolWeights never breaches caps keeps cash buffer and guards NaN volatility`() {
        val weights = SevenLayerProEngine.computeTwoLayerInverseVolWeights(
            tickers = listOf("BBCA", "BBRI"),
            annualizedVolByTicker = mapOf("BBCA" to Double.NaN, "BBRI" to 0.20),
            sectorByTicker = mapOf("BBCA" to IdxIcSector.FINANCIALS, "BBRI" to IdxIcSector.FINANCIALS),
            perPositionCap = 0.25,
            perSectorCap = 0.40
        )
        weights.values.forEach { w ->
            assertTrue("weight must be finite", w.isFinite())
            assertTrue("weight $w must not exceed perPositionCap 0.25", w <= 0.25 + 1e-6)
        }
        val sectorSum = weights.values.sum()
        assertTrue("sector sum $sectorSum must not exceed perSectorCap 0.40", sectorSum <= 0.40 + 1e-6)
        assertEquals(0.40, sectorSum, 1e-4)
    }

    @Test
    fun `evaluatePositionThesis ignores zero stopLoss and zero takeProfit1`() {
        val pos = PortfolioPositionEntity(
            id = 9L, ticker = "ASII", name = "Astra", isSyariah = true, status = "MATCHED",
            orderValidity = "GTC", lots = 10, entryPrice = 5000.0, stopLoss = 0.0, takeProfit1 = 0.0,
            orderDateWib = "2026-10-01", lastPrice = 5050.0
        )
        val thesis = SevenLayerProEngine.evaluatePositionThesis(
            pos,
            ScreenerItemDto("ASII", price = 5050.0, verdict = "TUNGGU", powerScore = 50)
        )
        assertEquals(ThesisStatus.TETAP, thesis.status)
    }
}
