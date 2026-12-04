package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.ai.AiVerdict
import com.example.ai.GeminiStockAnalyzer
import com.example.ai.clearAppCheckCloudDegraded
import com.example.ai.getAppCheckStatus
import com.example.ai.isAppCheckCloudDegraded
import com.example.ai.markAppCheckCloudDegraded
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.remote.BacktestSummaryDto
import com.example.data.remote.BandarmologiProxyDto
import com.example.data.remote.CandleDto
import com.example.data.remote.CekDto
import com.example.data.remote.FundamentalDto
import com.example.data.remote.LevelsDto
import com.example.data.remote.MultiTimeframeDto
import com.example.data.remote.PillarScoresDto
import com.example.data.remote.PowerScoreDto
import com.example.data.remote.ProOscillatorsDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.ui.viewmodel.PortfolioSummary
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class OfflineQuantAiFallbackTest {

    private lateinit var analyzer: GeminiStockAnalyzer

    @Before
    fun setUp() {
        clearAppCheckCloudDegraded()
        analyzer = GeminiStockAnalyzer()
    }

    @After
    fun tearDown() {
        clearAppCheckCloudDegraded()
    }

    private fun sampleCandles(basePrice: Double = 2700.0, count: Int = 35): List<CandleDto> {
        return (0 until count).map { idx ->
            val open = basePrice + idx * 4.5
            val close = open + 6.0
            CandleDto(
                timestamp = "2026-10-%02d".format((idx % 28) + 1),
                open = open,
                high = close + 12.0,
                low = open - 8.0,
                close = close,
                volume = 18_000_000L + idx * 450_000L,
                rsi14 = 58.0 + (idx % 7)
            )
        }
    }

    private fun sampleStockDetail(
        ticker: String = "BRIS",
        isSyariah: Boolean = true,
        powerScorePct: Int = 84,
        vetoCapped: Boolean = false,
        vetoReasons: List<String> = emptyList()
    ): StockDetailResponse {
        return StockDetailResponse(
            ticker = ticker,
            name = "Bank Syariah Indonesia Tbk",
            sector = "Financials",
            board = "Main",
            isSyariah = isSyariah,
            asOf = "2026-12-01 15:00 WIB",
            price = 2800.0,
            changePercent = 2.15,
            powerScore = PowerScoreDto(
                pct = powerScorePct,
                rating = if (powerScorePct >= 75) "STRONG" else "NEUTRAL",
                vetoCapped = vetoCapped,
                vetoReasons = vetoReasons
            ),
            pillarScores = PillarScoresDto(
                trendMtf = 86,
                momentum = 80,
                bandarmologi = 84,
                fundamental = 78,
                riskReward = 82,
                profileName = "SWING",
                dominantSignal = "Tren & Bandarmologi"
            ),
            cek = CekDto(
                verdict = "LAYAK",
                points = 80,
                bullPoints = listOf("Tren 1W dan 1D searah naik"),
                bearPoints = listOf("Waspadai resisten Rp 2.950")
            ),
            levels = LevelsDto(
                entryPullbackMa20 = 2780.0,
                sl1xAtr = 2660.0,
                bepAfterTp1 = 2795.0,
                trailingStopChandelier = 2710.0,
                tp1 = 3080.0,
                tp2 = 3240.0,
                netRiskRewardRatio = 1.78,
                swingSupport = 2640.0,
                swingResistance = 2950.0,
                arbLimitPct = 20.0,
                arbGapRisk = false
            ),
            fundamental = FundamentalDto(
                per = 15.2,
                pbv = 2.4,
                roePct = 17.5,
                derRatio = 0.55,
                dividendYieldPct = 1.8,
                npmPct = 21.0,
                fcfYieldPct = 4.2,
                scorePct = 82
            ),
            multiTimeframe = MultiTimeframeDto(
                weeklyTrend = "BULLISH",
                weeklyRsi14 = 61.2,
                weeklyMacdHist = 14.5,
                dailyTrend = "BULLISH",
                alignment = "ALIGNED_BULLISH",
                alignmentLabel = "Konfluensi Bullish 1W+1D"
            ),
            oscillators = ProOscillatorsDto(
                adx14 = 30.5,
                plusDi14 = 29.0,
                minusDi14 = 12.0,
                trendStrength = "KUAT",
                stochK = 60.0,
                stochD = 54.0,
                stochZone = "NETRAL",
                bbWidthPct = 8.4,
                isBollingerSqueeze = false,
                obvTrend = "AKUMULASI"
            ),
            bandarmologi = BandarmologiProxyDto(
                phase = "AKUMULASI",
                vwap20 = 2790.0,
                vwap60 = 2710.0,
                cmf20 = 0.21,
                volumeSpikeRatio = 1.75,
                obvTrend = "AKUMULASI"
            ),
            backtest = BacktestSummaryDto(
                totalTrades = 15,
                wins = 10,
                losses = 5,
                winRatePct = 66.7,
                profitFactor = 2.05,
                sampleDays = 250
            ),
            candles = sampleCandles()
        )
    }

    private fun sampleRegime(): RegimeResponse = RegimeResponse(
        status = "RISK_ON",
        label = "IHSG Bullish Konstruktif",
        exposureScale = 1.0,
        close = 7420.5,
        gapPct = 2.4,
        reason = "IHSG bertahan solid di atas SMA50 dengan partisipasi sektor perbankan."
    )

    @Test
    fun analyzeStockDecision_fallsBackToOnDeviceQuantAiWithZero403Error() = runTest {
        val detail = sampleStockDetail()
        val regime = sampleRegime()
        val settings = UserSettings(
            defaultCapitalIdr = 50_000_000.0,
            defaultRiskPct = 1.5,
            syariahOnlyDefault = true,
            tradingProfile = TradingProfile.SWING
        )

        // 1) Simulate App Check cloud degraded state (HTTP 403)
        markAppCheckCloudDegraded("HTTP 403: Firebase App Check attestation failed")
        assertTrue(isAppCheckCloudDegraded())

        val decision = analyzer.analyzeStockDecision(
            detail = detail,
            regime = regime,
            portfolioPositions = emptyList(),
            userSettings = settings
        )

        assertEquals("BRIS", decision.ticker)
        assertTrue(decision.verdict == AiVerdict.STRONG_BUY || decision.verdict == AiVerdict.BUY)
        assertTrue(decision.confidencePct in 35..95)
        assertTrue(decision.executiveSummary.isNotBlank())
        assertTrue(decision.executiveSummary.contains("BRIS"))
        assertTrue(decision.executiveSummary.contains("PowerScore"))
        assertTrue(decision.buySellActionPlan.isNotBlank())
        assertTrue(decision.entryGuidance.isNotBlank())
        assertTrue(decision.stopLossGuidance.contains("SL"))
        assertTrue(decision.takeProfitGuidance.contains("TP1"))
        assertTrue(decision.bullScenario.isNotBlank())
        assertTrue(decision.baseScenario.isNotBlank())
        assertTrue(decision.bearScenario.isNotBlank())
        assertTrue(decision.bullishDrivers.isNotEmpty())
        assertTrue(decision.generatedAtWib.contains("SahamBot Quant-AI Engine (On-Device)"))
        assertFalse(decision.executiveSummary.contains("403", ignoreCase = true))
        assertFalse(decision.buySellActionPlan.contains("App Check", ignoreCase = true))

        // 2) Also verify automatic fallback when cloud is not pre-marked degraded (Firebase uninitialized in JVM)
        clearAppCheckCloudDegraded()
        val autoFallbackDecision = analyzer.analyzeStockDecision(
            detail = detail,
            regime = regime,
            portfolioPositions = emptyList(),
            userSettings = settings
        )
        assertEquals("BRIS", autoFallbackDecision.ticker)
        assertTrue(autoFallbackDecision.executiveSummary.isNotBlank())
        assertTrue(autoFallbackDecision.generatedAtWib.contains("SahamBot Quant-AI Engine (On-Device)"))
    }

    @Test
    fun synthesizeOnDeviceStockDecision_enforcesSyariahGuardrail() {
        val nonSyariah = sampleStockDetail(ticker = "BBCA", isSyariah = false, powerScorePct = 86)
        val settings = UserSettings(syariahOnlyDefault = true, tradingProfile = TradingProfile.SWING)

        val decision = analyzer.synthesizeOnDeviceStockDecision(
            detail = nonSyariah,
            regime = sampleRegime(),
            portfolioPositions = emptyList(),
            userSettings = settings
        )

        // v13 blocks non-Syariah natively inside synthesizeOnDeviceStockDecision before guardrails
        assertEquals(AiVerdict.HOLD, decision.verdict)
        assertEquals(0, decision.recommendedLots)
        val guarded = analyzer.applyStrictGuardrails(
            decision = decision.copy(verdict = AiVerdict.BUY),
            detail = nonSyariah,
            regime = sampleRegime(),
            userSettings = settings
        )
        assertTrue(guarded.guardrailApplied)
        assertEquals(AiVerdict.HOLD, guarded.verdict)
        assertEquals(0, guarded.recommendedLots)
        assertTrue(guarded.guardrailReason.orEmpty().contains("Syariah", ignoreCase = true))
    }

    @Test
    fun analyzeScreenerTopPicks_fallsBackToOnDeviceQuantAiWithZero403Error() = runTest {
        markAppCheckCloudDegraded("HTTP 403 App Check rejected")

        val items = listOf(
            ScreenerItemDto(
                ticker = "BRIS",
                name = "Bank Syariah Indonesia Tbk",
                sector = "Financials",
                isSyariah = true,
                price = 2800.0,
                changePercent = 2.1,
                verdict = "LAYAK",
                powerScore = 84,
                vetoCapped = false,
                entryPrice = 2780.0,
                stopLoss = 2660.0,
                takeProfit1 = 3080.0,
                rsIhsg20d = 6.4,
                netRiskReward = 1.78
            ),
            ScreenerItemDto(
                ticker = "TLKM",
                name = "Telkom Indonesia Tbk",
                sector = "Infrastructures",
                isSyariah = true,
                price = 3120.0,
                changePercent = 0.6,
                verdict = "TUNGGU",
                powerScore = 62,
                vetoCapped = false,
                entryPrice = 3080.0,
                stopLoss = 2960.0,
                takeProfit1 = 3240.0,
                rsIhsg20d = 1.2,
                netRiskReward = 1.25
            ),
            ScreenerItemDto(
                ticker = "GOTO",
                name = "GoTo Gojek Tokopedia Tbk",
                sector = "Technology",
                isSyariah = false,
                price = 64.0,
                changePercent = -4.5,
                verdict = "HINDARI",
                powerScore = 22,
                vetoCapped = true,
                vetoReasons = listOf("Falling Knife"),
                rsIhsg20d = -11.3,
                netRiskReward = 0.7
            )
        )

        val briefing = analyzer.analyzeScreenerTopPicks(
            regime = sampleRegime(),
            items = items,
            syariahOnly = false,
            portfolioPositions = emptyList(),
            tradingProfile = TradingProfile.SWING
        )

        assertTrue(briefing.marketTone.isNotBlank())
        assertTrue(briefing.marketTone.contains("IHSG"))
        assertTrue(briefing.regimeAdvice.isNotBlank())
        assertTrue(briefing.sectorFocus.isNotBlank())
        assertTrue(briefing.topBuyPicks.any { it.ticker == "BRIS" })
        assertTrue(briefing.watchCandidates.any { it.ticker == "TLKM" })
        assertTrue(briefing.avoidOrSellPicks.any { it.ticker == "GOTO" })
        assertTrue(briefing.generatedAtWib.contains("SahamBot Quant-AI Engine (On-Device)"))
        assertFalse(briefing.marketTone.contains("403", ignoreCase = true))
    }

    @Test
    fun analyzePortfolioHealth_fallsBackToOnDeviceQuantAiWithZero403Error() = runTest {
        markAppCheckCloudDegraded("HTTP 403 App Check token invalid")

        val matchedTp = PortfolioPositionEntity(
            id = 1L,
            ticker = "BRIS",
            name = "Bank Syariah Indonesia",
            isSyariah = true,
            status = "MATCHED",
            orderValidity = "GTC",
            lots = 10,
            entryPrice = 2700.0,
            stopLoss = 2580.0,
            takeProfit1 = 2950.0,
            orderDateWib = "2026-11-20",
            lastPrice = 2980.0
        )
        val matchedSl = PortfolioPositionEntity(
            id = 2L,
            ticker = "ASII",
            name = "Astra International",
            isSyariah = true,
            status = "MATCHED",
            orderValidity = "GTC",
            lots = 5,
            entryPrice = 5100.0,
            stopLoss = 4900.0,
            takeProfit1 = 5450.0,
            orderDateWib = "2026-11-22",
            lastPrice = 4870.0
        )
        val openVetoed = PortfolioPositionEntity(
            id = 3L,
            ticker = "GOTO",
            name = "GoTo Gojek Tokopedia",
            isSyariah = false,
            status = "OPEN",
            orderValidity = "DAY",
            lots = 20,
            entryPrice = 62.0,
            stopLoss = 58.0,
            takeProfit1 = 72.0,
            orderDateWib = "2026-12-01",
            lastPrice = 64.0
        )

        val summary = PortfolioSummary(
            matchedPositions = listOf(matchedTp, matchedSl),
            activeOpenOrders = listOf(openVetoed),
            totalInvestedIdr = 5_250_000.0,
            totalMarketValueNetIdr = 5_395_000.0,
            totalNetPnlIdr = 145_000.0,
            totalNetPnlPct = 2.76,
            realizedWins = 3,
            realizedLosses = 1,
            totalRealizedPnlIdr = 620_000.0
        )
        val screenerLookup = mapOf(
            "BRIS" to ScreenerItemDto(ticker = "BRIS", price = 2980.0, powerScore = 82, verdict = "LAYAK"),
            "ASII" to ScreenerItemDto(ticker = "ASII", price = 4870.0, powerScore = 38, verdict = "TUNGGU"),
            "GOTO" to ScreenerItemDto(
                ticker = "GOTO",
                price = 64.0,
                powerScore = 20,
                verdict = "HINDARI",
                vetoCapped = true,
                vetoReasons = listOf("Falling Knife")
            )
        )

        val audit = analyzer.analyzePortfolioHealth(
            summary = summary,
            regime = sampleRegime(),
            screenerLookup = screenerLookup,
            tradingProfile = TradingProfile.SWING
        )

        assertTrue(audit.overallHealth.isNotBlank())
        assertTrue(audit.overallHealth.contains("Portofolio"))
        assertTrue(audit.riskAlert.isNotBlank())
        assertEquals(3, audit.positionAdvices.size)
        assertEquals("TAKE_PROFIT", audit.positionAdvices.first { it.ticker == "BRIS" }.action)
        assertEquals("CUT_LOSS", audit.positionAdvices.first { it.ticker == "ASII" }.action)
        assertEquals("BATALKAN_ANTREAN", audit.positionAdvices.first { it.ticker == "GOTO" }.action)
        assertTrue(audit.generatedAtWib.contains("SahamBot Quant-AI Engine (On-Device)"))
        assertFalse(audit.overallHealth.contains("403", ignoreCase = true))
    }

    @Test
    fun answerStockQuestionOnDevice_answersAllInteractiveTopicsInIndonesianWithZero403() {
        val detail = sampleStockDetail()
        val regime = sampleRegime()
        val settings = UserSettings(syariahOnlyDefault = true, tradingProfile = TradingProfile.SWING)
        val decision = analyzer.synthesizeOnDeviceStockDecision(detail, regime, emptyList(), settings)
        val positions = listOf(
            PortfolioPositionEntity(
                id = 10L,
                ticker = "BRIS",
                name = "Bank Syariah Indonesia",
                isSyariah = true,
                status = "MATCHED",
                orderValidity = "GTC",
                lots = 8,
                entryPrice = 2760.0,
                stopLoss = 2640.0,
                takeProfit1 = 3020.0,
                orderDateWib = "2026-11-25",
                lastPrice = 2850.0
            )
        )

        val questionsAndKeywords = listOf(
            "Berapa area entry, SL, dan TP1 terbaik?" to "Rencana Eksekusi BRIS",
            "Bagaimana fundamental PER, PBV, dan fair value BRIS?" to "Fundamental & Valuasi BRIS",
            "Cek teknikal SMC, Wyckoff, dan bandarmologi BRIS" to "Teknikal, Bandarmologi & SMC BRIS",
            "Apakah BRIS masuk daftar syariah DES OJK?" to "Status Syariah BRIS",
            "Bagaimana kondisi posisi portofolio saya di BRIS?" to "Posisi Portofolio Anda pada BRIS",
            "Bagaimana rezim pasar IHSG saat ini?" to "Rezim Pasar IHSG",
            "Apa kesimpulan utamanya hari ini?" to "Ringkasan Kuantitatif BRIS"
        )

        questionsAndKeywords.forEach { (question, expectedHeader) ->
            val reply = analyzer.answerStockQuestionOnDevice(
                question = question,
                detail = detail,
                regime = regime,
                decision = decision,
                portfolioPositions = positions,
                userSettings = settings
            )
            assertTrue("Expected reply to contain '$expectedHeader' for '$question', got: $reply", reply.contains(expectedHeader))
            assertTrue("Expected Quant-AI footer for '$question'", reply.contains("SahamBot Quant-AI Engine (On-Device)"))
            assertFalse("Unexpected 403 error in reply for '$question'", reply.contains("403", ignoreCase = true))
        }
    }

    @Test
    fun appCheckStatus_reportsQuantAiOnDeviceWhenDegraded() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        markAppCheckCloudDegraded("HTTP 403 App Check failed")

        val status = getAppCheckStatus(context)
        assertTrue(status.isConfigured)
        assertTrue(status.modeLabel.contains("Quant-AI On-Device"))
        assertTrue(status.detail.contains("otomatis", ignoreCase = true))
    }
}
