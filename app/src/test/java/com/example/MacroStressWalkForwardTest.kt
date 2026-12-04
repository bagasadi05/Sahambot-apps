package com.example

import com.example.data.local.PortfolioPositionEntity
import com.example.domain.IdxIcSector
import com.example.domain.IntermarketMacroEngine
import com.example.domain.InverseVolAllocation
import com.example.domain.PortfolioRiskAnalytics
import com.example.domain.PortfolioStressTestEngine
import com.example.domain.RawBar
import com.example.domain.WalkForwardPortfolioBacktestEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.sin

class MacroStressWalkForwardTest {

    // =========================================================================
    // 1. IntermarketMacroEngine Tests
    // =========================================================================

    @Test
    fun intermarketMacro_idrWeakeningAndUs10ySpike_triggersHeadwindWithSectorDivergence() {
        val barsBySymbol = mapOf(
            // USD/IDR naik +5.5% (Rupiah melemah signifikan)
            IntermarketMacroEngine.SYMBOL_USD_IDR to linearBars(
                startPrice = 15_600.0,
                endPrice = 16_458.0,
                days = 30
            ),
            // US 10Y Yield melonjak +14%
            IntermarketMacroEngine.SYMBOL_US10Y to linearBars(
                startPrice = 4.00,
                endPrice = 4.56,
                days = 30
            ),
            // S&P 500 terkoreksi moderat -2%
            IntermarketMacroEngine.SYMBOL_SP500 to linearBars(
                startPrice = 5_800.0,
                endPrice = 5_684.0,
                days = 30
            ),
            // Brent & Emas menguat moderat (menopang eksportir komoditas bersama IDR lemah)
            IntermarketMacroEngine.SYMBOL_BRENT to linearBars(
                startPrice = 74.0,
                endPrice = 78.0,
                days = 30
            ),
            IntermarketMacroEngine.SYMBOL_GOLD to linearBars(
                startPrice = 2_600.0,
                endPrice = 2_720.0,
                days = 30
            )
        )

        val summary = IntermarketMacroEngine.analyze(barsBySymbol)

        assertEquals(5, summary.assets.size)
        assertEquals(IntermarketMacroEngine.REGIME_HEADWIND, summary.regimeLabel)
        assertTrue("Expected macroScore <= 40 for HEADWIND, got ${summary.macroScore}", summary.macroScore <= 40)
        assertTrue(summary.macroScore in 0..100)
        assertTrue(summary.summaryLine.contains("Tekanan makro"))

        val usdIdrSnap = summary.assets.first { it.symbol == IntermarketMacroEngine.SYMBOL_USD_IDR }
        assertEquals(IntermarketMacroEngine.TREND_UP, usdIdrSnap.trend)
        assertTrue(usdIdrSnap.change20dPct > 0.0)

        val sectorByEnum = summary.sectorImpacts.associateBy { it.sector }
        assertEquals(IntermarketMacroEngine.BIAS_NEGATIVE, sectorByEnum[IdxIcSector.FINANCIALS]?.bias)
        assertEquals(IntermarketMacroEngine.BIAS_NEGATIVE, sectorByEnum[IdxIcSector.CONSUMER_NON_CYCLICALS]?.bias)
        assertEquals(IntermarketMacroEngine.BIAS_POSITIVE, sectorByEnum[IdxIcSector.ENERGY]?.bias)
        assertEquals(IntermarketMacroEngine.BIAS_POSITIVE, sectorByEnum[IdxIcSector.BASIC_MATERIALS]?.bias)
    }

    @Test
    fun intermarketMacro_sp500GoldOilRally_triggersTailwindAndPositiveCommoditySectors() {
        val barsBySymbol = mapOf(
            // Rupiah menguat (USD/IDR turun -2.5%)
            IntermarketMacroEngine.SYMBOL_USD_IDR to linearBars(
                startPrice = 16_200.0,
                endPrice = 15_795.0,
                days = 30
            ),
            // US 10Y Yield melandai -8%
            IntermarketMacroEngine.SYMBOL_US10Y to linearBars(
                startPrice = 4.50,
                endPrice = 4.14,
                days = 30
            ),
            // S&P 500 reli +7%
            IntermarketMacroEngine.SYMBOL_SP500 to linearBars(
                startPrice = 5_500.0,
                endPrice = 5_885.0,
                days = 30
            ),
            // Emas reli +8%
            IntermarketMacroEngine.SYMBOL_GOLD to linearBars(
                startPrice = 2_500.0,
                endPrice = 2_700.0,
                days = 30
            ),
            // Minyak Brent reli +11%
            IntermarketMacroEngine.SYMBOL_BRENT to linearBars(
                startPrice = 70.0,
                endPrice = 77.7,
                days = 30
            )
        )

        val summary = IntermarketMacroEngine.analyze(barsBySymbol)

        assertEquals(5, summary.assets.size)
        assertEquals(IntermarketMacroEngine.REGIME_TAILWIND, summary.regimeLabel)
        assertTrue("Expected macroScore >= 60 for TAILWIND, got ${summary.macroScore}", summary.macroScore >= 60)
        assertTrue(summary.summaryLine.contains("Makro global mendukung IHSG"))

        val sp500Snap = summary.assets.first { it.symbol == IntermarketMacroEngine.SYMBOL_SP500 }
        val goldSnap = summary.assets.first { it.symbol == IntermarketMacroEngine.SYMBOL_GOLD }
        val brentSnap = summary.assets.first { it.symbol == IntermarketMacroEngine.SYMBOL_BRENT }
        assertEquals(IntermarketMacroEngine.TREND_UP, sp500Snap.trend)
        assertEquals(IntermarketMacroEngine.TREND_UP, goldSnap.trend)
        assertEquals(IntermarketMacroEngine.TREND_UP, brentSnap.trend)

        val sectorByEnum = summary.sectorImpacts.associateBy { it.sector }
        assertEquals(IntermarketMacroEngine.BIAS_POSITIVE, sectorByEnum[IdxIcSector.FINANCIALS]?.bias)
        assertEquals(IntermarketMacroEngine.BIAS_POSITIVE, sectorByEnum[IdxIcSector.ENERGY]?.bias)
        assertEquals(IntermarketMacroEngine.BIAS_POSITIVE, sectorByEnum[IdxIcSector.BASIC_MATERIALS]?.bias)
    }

    @Test
    fun intermarketMacro_emptyMap_returnsNeutralGracefully() {
        val summary = IntermarketMacroEngine.analyze(emptyMap())

        assertTrue(summary.assets.isEmpty())
        assertEquals(50, summary.macroScore)
        assertEquals(IntermarketMacroEngine.REGIME_NETRAL, summary.regimeLabel)
        assertTrue(summary.summaryLine.isNotBlank())
        assertEquals(4, summary.sectorImpacts.size)
        assertTrue(summary.sectorImpacts.all { it.bias == IntermarketMacroEngine.BIAS_NEUTRAL })
    }

    @Test
    fun intermarketMacro_partialMapAndDirtyBars_handledGracefully() {
        val dirtyIdrBars = listOf(
            RawBar("2025-02-01", 15_800.0, 15_850.0, 15_750.0, 15_800.0, 1000L),
            RawBar("2025-02-02", 0.0, 0.0, 0.0, Double.NaN, 0L),
            RawBar("2025-02-03", -1.0, -1.0, -1.0, -5.0, 0L),
            RawBar("2025-02-15", 16_300.0, 16_350.0, 16_250.0, 16_300.0, 1000L)
        ).reversed() // sengaja tidak terurut

        val partialMap = mapOf(
            " idr=x " to dirtyIdrBars, // lowercase & spasi
            "^TNX" to listOf(RawBar("2025-02-15", 4.5, 4.5, 4.5, 4.5, 500L)), // single bar
            "UNKNOWN_SYM" to linearBars(100.0, 120.0, 25) // tidak masuk TRACKED_SYMBOLS
        )

        val summary = IntermarketMacroEngine.analyze(partialMap)

        assertEquals(2, summary.assets.size)
        assertEquals(
            listOf(IntermarketMacroEngine.SYMBOL_USD_IDR, IntermarketMacroEngine.SYMBOL_US10Y),
            summary.assets.map { it.symbol }
        )
        assertTrue(summary.macroScore in 0..100)
        assertEquals(4, summary.sectorImpacts.size)

        // IDR melemah sendirian tetap memberikan bantalan eksportir positif pada Energy & Basic Materials
        val sectorByEnum = summary.sectorImpacts.associateBy { it.sector }
        assertEquals(IntermarketMacroEngine.BIAS_POSITIVE, sectorByEnum[IdxIcSector.ENERGY]?.bias)
        assertEquals(IntermarketMacroEngine.BIAS_POSITIVE, sectorByEnum[IdxIcSector.BASIC_MATERIALS]?.bias)
    }

    // =========================================================================
    // 2. PortfolioStressTestEngine Tests
    // =========================================================================

    @Test
    fun stressTest_allFiveBeiScenarios_computedWithValidMathAndOrdering() {
        val positions = listOf(
            // 70% Keuangan (BBCA = 70_000_000 IDR)
            matchedPosition("BBCA", lots = 70, entryPrice = 9_800.0, lastPrice = 10_000.0),
            // 30% Kesehatan (KLBF = 30_000_000 IDR)
            matchedPosition("KLBF", lots = 200, entryPrice = 1_450.0, lastPrice = 1_500.0)
        )

        val report = PortfolioStressTestEngine.runStressTests(positions)

        assertEquals(100_000_000.0, report.portfolioValueIdr, 1e-6)
        assertTrue("Resilience score must be in 0..100, got ${report.resilienceScore}", report.resilienceScore in 0..100)
        assertTrue(report.resilienceGrade in setOf("A", "B+", "B", "C", "D", "E"))
        assertTrue(report.mitigationHint.isNotBlank())

        assertEquals(5, report.scenarios.size)
        val byId = report.scenarios.associateBy { it.id }
        val expectedIds = listOf(
            "IHSG_CORRECTION_5",
            "IHSG_CRISIS_10",
            "USD_IDR_DEPRECIATION_4",
            "TOP_SECTOR_SHOCK_12",
            "SIMULTANEOUS_ARB_7"
        )
        assertEquals(expectedIds, report.scenarios.map { it.id })

        for (sc in report.scenarios) {
            assertTrue(sc.title.isNotBlank())
            assertTrue(sc.shockDescription.isNotBlank())
            assertTrue(sc.mostVulnerableTicker in setOf("BBCA", "KLBF"))
            assertTrue(sc.severity in setOf("RENDAH", "SEDANG", "TINGGI", "KRITIS"))
            assertEquals(
                (report.portfolioValueIdr + sc.estimatedPnlIdr).coerceAtLeast(0.0),
                sc.postShockValueIdr,
                1e-6
            )
        }

        // Krisis -10% (dengan tail correlation 1.25x) harus jauh lebih dalam daripada koreksi -5%
        val corr5 = byId.getValue("IHSG_CORRECTION_5")
        val crisis10 = byId.getValue("IHSG_CRISIS_10")
        assertTrue(crisis10.estimatedDrawdownPct > corr5.estimatedDrawdownPct * 2.0)
        assertEquals("KRITIS", crisis10.severity)

        // Sektor terbesar (70% Keuangan * -12% + 30% Kesehatan * -2% = -9.0%)
        val topSectorShock = byId.getValue("TOP_SECTOR_SHOCK_12")
        assertEquals(9.0, topSectorShock.estimatedDrawdownPct, 1e-6)
        assertEquals(-9_000_000.0, topSectorShock.estimatedPnlIdr, 1e-4)
        assertEquals("BBCA", topSectorShock.mostVulnerableTicker)

        // Gap ARB serentak tepat -7.0%
        val arb7 = byId.getValue("SIMULTANEOUS_ARB_7")
        assertEquals(7.0, arb7.estimatedDrawdownPct, 1e-6)
        assertEquals(-7_000_000.0, arb7.estimatedPnlIdr, 1e-4)
        assertEquals("TINGGI", arb7.severity)
    }

    @Test
    fun stressTest_exporterBufferVsFinancialsShock_inUsdIdrScenario() {
        val financialsOnly = listOf(
            matchedPosition("BBCA", lots = 50, entryPrice = 10_000.0, lastPrice = 10_000.0),
            matchedPosition("BBRI", lots = 100, entryPrice = 5_000.0, lastPrice = 5_000.0)
        )
        val exportersOnly = listOf(
            matchedPosition("ADRO", lots = 250, entryPrice = 2_000.0, lastPrice = 2_000.0),
            matchedPosition("ANTM", lots = 250, entryPrice = 2_000.0, lastPrice = 2_000.0)
        )
        val mixedPortfolio = listOf(
            matchedPosition("BBCA", lots = 50, entryPrice = 10_000.0, lastPrice = 10_000.0),
            matchedPosition("ADRO", lots = 250, entryPrice = 2_000.0, lastPrice = 2_000.0)
        )

        val finFx = PortfolioStressTestEngine.runStressTests(financialsOnly)
            .scenarios.first { it.id == "USD_IDR_DEPRECIATION_4" }
        val expFx = PortfolioStressTestEngine.runStressTests(exportersOnly)
            .scenarios.first { it.id == "USD_IDR_DEPRECIATION_4" }
        val mixFx = PortfolioStressTestEngine.runStressTests(mixedPortfolio)
            .scenarios.first { it.id == "USD_IDR_DEPRECIATION_4" }

        // Keuangan menerima tekanan -6.5%
        assertEquals(6.5, finFx.estimatedDrawdownPct, 1e-6)
        assertTrue(finFx.estimatedPnlIdr < 0.0)
        assertEquals("TINGGI", finFx.severity)

        // Eksportir (50% Energy +2.0%, 50% Basic Materials +1.5% => +1.75% PnL, 0% drawdown)
        assertTrue(expFx.estimatedPnlIdr > 0.0)
        assertEquals(1_750_000.0, expFx.estimatedPnlIdr, 1e-4)
        assertEquals(0.0, expFx.estimatedDrawdownPct, 1e-6)
        assertTrue(expFx.postShockValueIdr > 100_000_000.0)
        assertEquals("RENDAH", expFx.severity)

        // Portofolio campuran memiliki drawdown FX jauh lebih rendah dibanding murni Keuangan
        assertTrue(mixFx.estimatedDrawdownPct < finFx.estimatedDrawdownPct)
        assertEquals(2.25, mixFx.estimatedDrawdownPct, 1e-6)
    }

    @Test
    fun stressTest_diversificationAndRiskAnalyticsCalibration_affectScoreAndBeta() {
        val concentrated = listOf(
            matchedPosition("BBCA", lots = 100, entryPrice = 10_000.0, lastPrice = 10_000.0)
        )
        val diversified = listOf(
            matchedPosition("BBCA", lots = 25, entryPrice = 10_000.0, lastPrice = 10_000.0),
            matchedPosition("ADRO", lots = 125, entryPrice = 2_000.0, lastPrice = 2_000.0),
            matchedPosition("KLBF", lots = 125, entryPrice = 2_000.0, lastPrice = 2_000.0),
            matchedPosition("TLKM", lots = 83, entryPrice = 3_000.0, lastPrice = 3_000.0)
        )

        val concReport = PortfolioStressTestEngine.runStressTests(concentrated)
        val divReport = PortfolioStressTestEngine.runStressTests(diversified)

        assertTrue(divReport.resilienceScore in 0..100)
        assertTrue(concReport.resilienceScore in 0..100)
        assertTrue(
            "Diversified score (${divReport.resilienceScore}) should exceed concentrated (${concReport.resilienceScore})",
            divReport.resilienceScore > concReport.resilienceScore
        )

        val lowBetaAnalytics = sampleRiskAnalytics(betaVsIhsg = 0.70)
        val highBetaAnalytics = sampleRiskAnalytics(betaVsIhsg = 1.45)

        val lowBetaReport = PortfolioStressTestEngine.runStressTests(diversified, lowBetaAnalytics)
        val highBetaReport = PortfolioStressTestEngine.runStressTests(diversified, highBetaAnalytics)

        val lowBetaCorr = lowBetaReport.scenarios.first { it.id == "IHSG_CORRECTION_5" }
        val highBetaCorr = highBetaReport.scenarios.first { it.id == "IHSG_CORRECTION_5" }
        assertTrue(highBetaCorr.estimatedDrawdownPct > lowBetaCorr.estimatedDrawdownPct)
    }

    @Test
    fun stressTest_emptyAndNonMatchedPositions_returnSafeEmptyReport() {
        val emptyReport = PortfolioStressTestEngine.runStressTests(emptyList())
        assertEquals(0.0, emptyReport.portfolioValueIdr, 1e-6)
        assertEquals(0, emptyReport.resilienceScore)
        assertEquals("N/A", emptyReport.resilienceGrade)
        assertTrue(emptyReport.scenarios.isEmpty())
        assertTrue(emptyReport.mitigationHint.isNotBlank())

        val inactiveOnly = listOf(
            matchedPosition("BBCA", lots = 10, entryPrice = 9_500.0, lastPrice = 9_600.0, status = "OPEN"),
            matchedPosition("ADRO", lots = 0, entryPrice = 2_500.0, lastPrice = 2_600.0, status = "MATCHED"),
            matchedPosition("KLBF", lots = 5, entryPrice = 0.0, lastPrice = 0.0, status = "MATCHED")
        )
        val inactiveReport = PortfolioStressTestEngine.runStressTests(inactiveOnly)
        assertEquals(0.0, inactiveReport.portfolioValueIdr, 1e-6)
        assertEquals(0, inactiveReport.resilienceScore)
        assertEquals("N/A", inactiveReport.resilienceGrade)
        assertTrue(inactiveReport.scenarios.isEmpty())
    }

    // =========================================================================
    // 3. WalkForwardPortfolioBacktestEngine Tests
    // =========================================================================

    @Test
    fun walkForward_260BarMultiStockUniverse_producesCompleteMetricsAndEquityCurves() {
        val (ihsgBars, barsByTicker, sectorByTicker) = buildSyntheticUniverse(totalBars = 260, bullishIhsg = true)
        val initialCapital = 50_000_000.0

        val result = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = barsByTicker,
            ihsgBars = ihsgBars,
            sectorByTicker = sectorByTicker,
            initialCapitalIdr = initialCapital,
            rebalanceEveryTradingDays = 20,
            topN = 3
        )

        assertEquals(initialCapital, result.initialCapitalIdr, 1e-6)
        assertTrue("Expected at least 5 rebalances on 260-bar series, got ${result.totalRebalances}", result.totalRebalances >= 5)
        assertEquals(result.totalRebalances, result.periodLogs.size)
        assertTrue(result.equityCurvePortfolio.size > 100)
        assertEquals(result.equityCurvePortfolio.size, result.equityCurveIhsg.size)
        assertEquals(initialCapital, result.equityCurvePortfolio.first(), 1e-6)
        assertEquals(initialCapital, result.equityCurveIhsg.first(), 1e-6)
        assertEquals(result.finalCapitalIdr, result.equityCurvePortfolio.last(), 1e-6)

        // Validasi semua metrik kuantitatif finite & konsisten
        assertTrue(result.totalReturnPct.isFinite())
        assertTrue(result.cagrPct.isFinite())
        assertTrue(result.ihsgTotalReturnPct.isFinite())
        assertTrue(result.alphaPct.isFinite())
        assertTrue(result.sharpeRatio.isFinite())
        assertTrue(result.sortinoRatio.isFinite())
        assertTrue(result.maxDrawdownPct.isFinite() && result.maxDrawdownPct >= 0.0)
        assertTrue(result.winRateRebalancesPct in 0.0..100.0)
        assertEquals(result.totalReturnPct - result.ihsgTotalReturnPct, result.alphaPct, 1e-6)

        assertTrue(result.periodLogs.all { it.selectedTickers.isNotEmpty() && it.selectedTickers.size <= 3 })
        assertTrue(result.summaryNote.contains("Walk-Forward OOS"))
    }

    @Test
    fun walkForward_strictCausalRebalancing_noLookaheadWhenFutureBarsMutated() {
        val (ihsgBars, barsByTicker, sectorByTicker) = buildSyntheticUniverse(totalBars = 260, bullishIhsg = true)

        val baseline = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = barsByTicker,
            ihsgBars = ihsgBars,
            sectorByTicker = sectorByTicker,
            initialCapitalIdr = 10_000_000.0,
            rebalanceEveryTradingDays = 20,
            topN = 3
        )
        assertTrue(baseline.periodLogs.size >= 4)

        // Pilih tanggal rebalance ke-2 sebagai batas kausalitas (index 1)
        val cutoffDate = baseline.periodLogs[1].rebalanceDate

        // Ubah secara ekstrem semua bar STRICTLY AFTER cutoffDate (crash IHSG & balik arah saham)
        val mutatedIhsg = ihsgBars.map { bar ->
            if (bar.timestamp > cutoffDate) {
                bar.copy(
                    open = bar.open * 0.55,
                    high = bar.high * 0.57,
                    low = bar.low * 0.53,
                    close = bar.close * 0.55
                )
            } else {
                bar
            }
        }
        val mutatedTickers = barsByTicker.mapValues { (ticker, bars) ->
            val mult = if (ticker in setOf("BBCA", "ADRO", "ANTM")) 0.40 else 2.60
            bars.map { bar ->
                if (bar.timestamp > cutoffDate) {
                    bar.copy(
                        open = bar.open * mult,
                        high = bar.high * mult * 1.02,
                        low = bar.low * mult * 0.98,
                        close = bar.close * mult
                    )
                } else {
                    bar
                }
            }
        }

        val mutated = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = mutatedTickers,
            ihsgBars = mutatedIhsg,
            sectorByTicker = sectorByTicker,
            initialCapitalIdr = 10_000_000.0,
            rebalanceEveryTradingDays = 20,
            topN = 3
        )

        // Keputusan rebalance pada dan sebelum cutoffDate (index 0 dan 1) harus 100% identik
        for (idx in 0..1) {
            assertEquals(baseline.periodLogs[idx].rebalanceDate, mutated.periodLogs[idx].rebalanceDate)
            assertEquals(baseline.periodLogs[idx].regime, mutated.periodLogs[idx].regime)
            assertEquals(baseline.periodLogs[idx].selectedTickers, mutated.periodLogs[idx].selectedTickers)
        }

        // Return periode 0 (yang seluruh hari bursanya <= cutoffDate) harus 100% identik
        assertEquals(baseline.periodLogs[0].periodReturnPct, mutated.periodLogs[0].periodReturnPct, 1e-9)
        assertEquals(baseline.periodLogs[0].ihsgPeriodReturnPct, mutated.periodLogs[0].ihsgPeriodReturnPct, 1e-9)

        // Periode setelah cutoffDate memang berubah akibat mutasi masa depan
        assertFalse(
            kotlin.math.abs(baseline.finalCapitalIdr - mutated.finalCapitalIdr) < 1.0
        )
    }

    @Test
    fun walkForward_regimeScaling_riskOnUsesHigherExposureThanDefensive() {
        val totalBars = 260
        val dates = tradingDates(totalBars)

        // IHSG Bullish (SMA50 >= SMA200 sepanjang OOS) vs Bearish (SMA50 < SMA200 sepanjang OOS)
        val bullishIhsg = dates.mapIndexed { i, d ->
            val px = 6_800.0 + i * 4.0
            syntheticBar(d, px, 1_000_000_000L)
        }
        val bearishIhsg = dates.mapIndexed { i, d ->
            val px = 7_600.0 - i * 4.5
            syntheticBar(d, px, 1_000_000_000L)
        }

        // Semesta saham identik untuk kedua rezim: naik stabil sepanjang OOS
        val (_, stockBars, sectorMap) = buildSyntheticUniverse(totalBars = totalBars, bullishIhsg = true)

        val riskOnResult = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = stockBars,
            ihsgBars = bullishIhsg,
            sectorByTicker = sectorMap,
            initialCapitalIdr = 10_000_000.0,
            rebalanceEveryTradingDays = 20,
            topN = 3,
            buyFeePct = 0.0,
            sellFeePct = 0.0,
            slippagePct = 0.0
        )

        val defensiveResult = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = stockBars,
            ihsgBars = bearishIhsg,
            sectorByTicker = sectorMap,
            initialCapitalIdr = 10_000_000.0,
            rebalanceEveryTradingDays = 20,
            topN = 3,
            buyFeePct = 0.0,
            sellFeePct = 0.0,
            slippagePct = 0.0
        )

        assertTrue(riskOnResult.periodLogs.isNotEmpty())
        assertTrue(defensiveResult.periodLogs.isNotEmpty())
        assertTrue(riskOnResult.periodLogs.all { it.regime == "RISK-ON" })
        assertTrue(defensiveResult.periodLogs.all { it.regime == "DEFENSIVE" })

        // Karena eksposur RISK-ON (90%) = 2x DEFENSIVE (45%), return portofolio RISK-ON jauh lebih besar
        assertTrue(riskOnResult.totalReturnPct > 0.0)
        assertTrue(defensiveResult.totalReturnPct > 0.0)
        assertTrue(
            "RISK-ON return (${riskOnResult.totalReturnPct}%) should be substantially higher than DEFENSIVE (${defensiveResult.totalReturnPct}%)",
            riskOnResult.totalReturnPct > defensiveResult.totalReturnPct * 1.7
        )
    }

    @Test
    fun walkForward_beiFeesAndSlippage_monotonicallyReduceFinalCapital() {
        val (ihsgBars, barsByTicker, sectorByTicker) = buildSyntheticUniverse(totalBars = 260, bullishIhsg = true)

        val zeroFee = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = barsByTicker,
            ihsgBars = ihsgBars,
            sectorByTicker = sectorByTicker,
            initialCapitalIdr = 25_000_000.0,
            rebalanceEveryTradingDays = 20,
            topN = 3,
            buyFeePct = 0.0,
            sellFeePct = 0.0,
            slippagePct = 0.0
        )

        val beiDefaultFee = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = barsByTicker,
            ihsgBars = ihsgBars,
            sectorByTicker = sectorByTicker,
            initialCapitalIdr = 25_000_000.0,
            rebalanceEveryTradingDays = 20,
            topN = 3,
            buyFeePct = 0.15,
            sellFeePct = 0.25,
            slippagePct = 0.10
        )

        val highFee = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = barsByTicker,
            ihsgBars = ihsgBars,
            sectorByTicker = sectorByTicker,
            initialCapitalIdr = 25_000_000.0,
            rebalanceEveryTradingDays = 20,
            topN = 3,
            buyFeePct = 0.50,
            sellFeePct = 0.50,
            slippagePct = 0.50
        )

        assertTrue(zeroFee.finalCapitalIdr > beiDefaultFee.finalCapitalIdr)
        assertTrue(beiDefaultFee.finalCapitalIdr > highFee.finalCapitalIdr)
        assertTrue(zeroFee.totalReturnPct > beiDefaultFee.totalReturnPct)
        assertTrue(beiDefaultFee.totalReturnPct > highFee.totalReturnPct)
        // Benchmark IHSG tidak terpengaruh biaya transaksi portofolio
        assertEquals(zeroFee.ihsgTotalReturnPct, beiDefaultFee.ihsgTotalReturnPct, 1e-9)
        assertEquals(beiDefaultFee.ihsgTotalReturnPct, highFee.ihsgTotalReturnPct, 1e-9)
    }

    @Test
    fun walkForward_shortAndEmptyInputs_handledGracefullyByGuards() {
        val emptyResult = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = emptyMap(),
            ihsgBars = emptyList(),
            sectorByTicker = emptyMap(),
            initialCapitalIdr = 15_000_000.0
        )
        assertEquals(15_000_000.0, emptyResult.initialCapitalIdr, 1e-6)
        assertEquals(15_000_000.0, emptyResult.finalCapitalIdr, 1e-6)
        assertEquals(0, emptyResult.totalRebalances)
        assertTrue(emptyResult.periodLogs.isEmpty())
        assertEquals(listOf(15_000_000.0), emptyResult.equityCurvePortfolio)
        assertEquals(listOf(15_000_000.0), emptyResult.equityCurveIhsg)
        assertTrue(emptyResult.summaryNote.isNotBlank())

        // IHSG terlalu pendek (< 32 bar)
        val shortIhsg = linearBars(7_000.0, 7_100.0, days = 20)
        val shortIhsgResult = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = mapOf("BBCA" to linearBars(9_000.0, 9_500.0, days = 40)),
            ihsgBars = shortIhsg,
            sectorByTicker = mapOf("BBCA" to IdxIcSector.FINANCIALS),
            initialCapitalIdr = -100.0 // juga menguji fallback modal default
        )
        assertEquals(10_000_000.0, shortIhsgResult.initialCapitalIdr, 1e-6)
        assertEquals(0, shortIhsgResult.totalRebalances)
        assertTrue(shortIhsgResult.summaryNote.contains("Data IHSG belum mencukupi"))

        // IHSG cukup, tetapi emiten tidak memiliki cukup histori (< 30 bar)
        val validIhsg = linearBars(7_000.0, 7_300.0, days = 100)
        val shortTickersResult = WalkForwardPortfolioBacktestEngine.run(
            barsByTicker = mapOf("BBCA" to linearBars(9_000.0, 9_200.0, days = 15)),
            ihsgBars = validIhsg,
            sectorByTicker = mapOf("BBCA" to IdxIcSector.FINANCIALS),
            initialCapitalIdr = 10_000_000.0
        )
        assertEquals(0, shortTickersResult.totalRebalances)
        assertTrue(shortTickersResult.summaryNote.contains("Belum ada emiten"))
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    private fun tradingDates(count: Int, start: LocalDate = LocalDate.of(2025, 1, 2)): List<String> {
        val fmt = DateTimeFormatter.ISO_LOCAL_DATE
        val out = ArrayList<String>(count)
        var d = start
        while (out.size < count) {
            if (d.dayOfWeek.value <= 5) {
                out.add(d.format(fmt))
            }
            d = d.plusDays(1)
        }
        return out
    }

    private fun linearBars(startPrice: Double, endPrice: Double, days: Int): List<RawBar> {
        val dates = tradingDates(days)
        val denom = (days - 1).coerceAtLeast(1).toDouble()
        return dates.mapIndexed { idx, date ->
            val close = startPrice + (endPrice - startPrice) * (idx.toDouble() / denom)
            syntheticBar(date, close, 10_000_000L + idx * 50_000L)
        }
    }

    private fun syntheticBar(date: String, close: Double, volume: Long): RawBar {
        return RawBar(
            timestamp = date,
            open = close * 0.996,
            high = close * 1.008,
            low = close * 0.992,
            close = close,
            volume = volume
        )
    }

    private fun matchedPosition(
        ticker: String,
        lots: Int,
        entryPrice: Double,
        lastPrice: Double?,
        status: String = "MATCHED"
    ): PortfolioPositionEntity {
        return PortfolioPositionEntity(
            ticker = ticker,
            name = "$ticker Tbk.",
            isSyariah = true,
            status = status,
            orderValidity = "GTC",
            lots = lots,
            entryPrice = entryPrice,
            stopLoss = entryPrice * 0.93,
            takeProfit1 = entryPrice * 1.12,
            orderDateWib = "2025-11-01",
            lastPrice = lastPrice
        )
    }

    private fun sampleRiskAnalytics(betaVsIhsg: Double): PortfolioRiskAnalytics {
        return PortfolioRiskAnalytics(
            annualizedVolPct = 18.0,
            runningDrawdownPct = 2.5,
            historicalVar95Pct = 2.1,
            expectedShortfall95Pct = 3.0,
            betaVsIhsg = betaVsIhsg,
            correlationTickers = listOf("BBCA", "ADRO", "KLBF", "TLKM"),
            correlationMatrix = listOf(
                listOf(1.0, 0.3, 0.2, 0.4),
                listOf(0.3, 1.0, 0.1, 0.2),
                listOf(0.2, 0.1, 1.0, 0.2),
                listOf(0.4, 0.2, 0.2, 1.0)
            ),
            targetInvVolWeights = listOf(
                InverseVolAllocation("BBCA", IdxIcSector.FINANCIALS, 16.0, 25.0, 25_000_000.0, 25, 10_000.0, 9_300.0, 11_200.0),
                InverseVolAllocation("ADRO", IdxIcSector.ENERGY, 26.0, 25.0, 25_000_000.0, 125, 2_000.0, 1_860.0, 2_240.0),
                InverseVolAllocation("KLBF", IdxIcSector.HEALTHCARE, 14.0, 25.0, 25_000_000.0, 125, 2_000.0, 1_860.0, 2_240.0),
                InverseVolAllocation("TLKM", IdxIcSector.INFRASTRUCTURE, 18.0, 25.0, 25_000_000.0, 83, 3_000.0, 2_790.0, 3_360.0)
            ),
            equityCurvePortfolio = listOf(100_000_000.0, 102_000_000.0),
            equityCurveIhsg = listOf(100_000_000.0, 101_000_000.0)
        )
    }

    private fun buildSyntheticUniverse(
        totalBars: Int,
        bullishIhsg: Boolean
    ): Triple<List<RawBar>, Map<String, List<RawBar>>, Map<String, IdxIcSector>> {
        val dates = tradingDates(totalBars)

        val ihsgBars = dates.mapIndexed { i, d ->
            val trend = if (bullishIhsg) 7_000.0 + i * 2.5 else 7_600.0 - i * 3.0
            val wave = sin(i * 0.18) * 35.0
            syntheticBar(d, trend + wave, 1_200_000_000L + (i % 10) * 50_000_000L)
        }

        data class Spec(
            val ticker: String,
            val sector: IdxIcSector,
            val base: Double,
            val dailySlope: Double,
            val waveAmp: Double,
            val waveFreq: Double,
            val baseVol: Long
        )

        val specs = listOf(
            Spec("BBCA", IdxIcSector.FINANCIALS, 8_800.0, 9.5, 95.0, 0.22, 65_000_000L),
            Spec("ADRO", IdxIcSector.ENERGY, 2_200.0, 3.8, 45.0, 0.27, 90_000_000L),
            Spec("ANTM", IdxIcSector.BASIC_MATERIALS, 1_400.0, 2.6, 38.0, 0.31, 80_000_000L),
            Spec("ICBP", IdxIcSector.CONSUMER_NON_CYCLICALS, 10_500.0, 5.2, 80.0, 0.19, 25_000_000L),
            Spec("KLBF", IdxIcSector.HEALTHCARE, 1_550.0, 1.4, 22.0, 0.16, 40_000_000L),
            Spec("TLKM", IdxIcSector.INFRASTRUCTURE, 3_400.0, -1.2, 50.0, 0.24, 75_000_000L)
        )

        val barsByTicker = LinkedHashMap<String, List<RawBar>>()
        val sectorByTicker = LinkedHashMap<String, IdxIcSector>()

        for (spec in specs) {
            sectorByTicker[spec.ticker] = spec.sector
            barsByTicker[spec.ticker] = dates.mapIndexed { i, d ->
                val close = (spec.base + i * spec.dailySlope + sin(i * spec.waveFreq) * spec.waveAmp)
                    .coerceAtLeast(100.0)
                val vol = spec.baseVol + ((i * 7) % 13) * 1_500_000L
                syntheticBar(d, close, vol)
            }
        }

        return Triple(ihsgBars, barsByTicker, sectorByTicker)
    }
}
