package com.example

import com.example.ai.AiStockDecision
import com.example.ai.AiVerdict
import com.example.ai.GeminiStockAnalyzer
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
import com.example.data.remote.PowerScoreDto
import com.example.data.remote.ProOscillatorsDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.StockDetailResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiStockAnalyzerTest {

    private val analyzer = GeminiStockAnalyzer()

    @Test
    fun buildStockAnalysisPrompt_includesAllMetricsAndPortfolioPosition() {
        val detail = StockDetailResponse(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk",
            sector = "Keuangan Syariah",
            board = "Main",
            isSyariah = true,
            asOf = "2026-11-26 15:00 WIB",
            price = 2850.0,
            changePercent = 2.15,
            powerScore = PowerScoreDto(pct = 82, rating = "STRONG", vetoCapped = false),
            cek = CekDto(verdict = "LAYAK", points = 78, bullPoints = listOf("Tren naik 1D+1W")),
            levels = LevelsDto(entryPullbackMa20 = 2780.0, sl1xAtr = 2660.0, tp1 = 2980.0, tp2 = 3100.0),
            fundamental = FundamentalDto(per = 18.4, pbv = 2.9, roePct = 16.5, derRatio = 0.6, dividendYieldPct = 1.2, scorePct = 80),
            multiTimeframe = MultiTimeframeDto(weeklyTrend = "BULLISH", dailyTrend = "BULLISH", alignment = "ALIGNED_BULLISH"),
            oscillators = ProOscillatorsDto(adx14 = 29.4, stochK = 62.0, stochD = 54.0, bbWidthPct = 8.5, obvTrend = "AKUMULASI"),
            bandarmologi = BandarmologiProxyDto(phase = "AKUMULASI", vwap20 = 2790.0, cmf20 = 0.19, volumeSpikeRatio = 1.8),
            backtest = BacktestSummaryDto(totalTrades = 14, wins = 9, losses = 5, winRatePct = 64.3, profitFactor = 1.92),
            candles = listOf(CandleDto(timestamp = "2026-11-26", open = 2800.0, high = 2870.0, low = 2790.0, close = 2850.0, volume = 25_000_000L))
        )
        val regime = RegimeResponse(status = "RISK_ON", label = "Bullish", exposureScale = 1.0, close = 7350.0)
        val positions = listOf(
            PortfolioPositionEntity(
                id = 1L,
                ticker = "BRIS",
                name = "Bank Syariah Indonesia",
                isSyariah = true,
                status = "MATCHED",
                orderValidity = "GTC",
                lots = 5,
                entryPrice = 2750.0,
                stopLoss = 2650.0,
                takeProfit1 = 2980.0,
                orderDateWib = "2026-11-24",
                lastPrice = 2850.0
            )
        )

        val prompt = analyzer.buildStockAnalysisPrompt(detail, regime, positions, UserSettings())

        assertTrue(prompt.contains("BRIS"))
        assertTrue(prompt.contains("RISK_ON"))
        assertTrue(prompt.contains("PowerScore: 82/100"))
        assertTrue(prompt.contains("ALIGNED_BULLISH"))
        assertTrue(prompt.contains("ADX14: 29.40"))
        assertTrue(prompt.contains("BANDARMOLOGI PROXY"))
        assertTrue(prompt.contains("Profit Factor: 1.92"))
        assertTrue(prompt.contains("PER TTM: 18.40x"))
        assertTrue(prompt.contains("MATCHED"))
    }

    @Test
    fun parseStockDecisionJson_parsesStructuredFields() {
        val rawJson = """
            {
              "verdict": "BUY",
              "confidencePct": 81,
              "horizonLabel": "Swing 5-12 Hari",
              "executiveSummary": "Konfluensi 1W dan 1D bullish disertai akumulasi VWAP dan CMF positif.",
              "buySellActionPlan": "Cicil beli di area pullback Rp 2.780 - Rp 2.820 dengan SL ketat Rp 2.660.",
              "entryGuidance": "Rp 2.780 - 2.820",
              "stopLossGuidance": "Rp 2.660",
              "takeProfitGuidance": "Rp 2.980 / 3.100",
              "bullishDrivers": ["MTF 1W+1D searah naik", "CMF20 +0.19"],
              "riskWarnings": ["Waspadai resisten Rp 2.900"]
            }
        """.trimIndent()

        val decision = analyzer.parseStockDecisionJson("BRIS", rawJson, "15:10 WIB")
        assertEquals("BRIS", decision.ticker)
        assertEquals(AiVerdict.BUY, decision.verdict)
        assertEquals(81, decision.confidencePct)
        assertEquals("Rp 2.780 - 2.820", decision.entryGuidance)
        assertEquals(2, decision.bullishDrivers.size)
        assertEquals(1, decision.riskWarnings.size)
    }

    @Test
    fun parseScreenerAndPortfolioJson_parseProperly() {
        val screenerJson = """
            {
              "marketTone": "IHSG konstruktif di atas SMA50.",
              "regimeAdvice": "Fokus saham syariah likuid ber-RS positif.",
              "topBuyPicks": [{"ticker":"BRIS","verdictTag":"BELI","rationale":"PowerScore 82"}],
              "watchCandidates": [{"ticker":"TLKM","verdictTag":"PANTAU","rationale":"Menunggu breakout"}],
              "avoidOrSellPicks": [{"ticker":"GOTO","verdictTag":"HINDARI","rationale":"Veto tren turun"}]
            }
        """.trimIndent()
        val briefing = analyzer.parseScreenerBriefingJson(screenerJson, "15:15 WIB")
        assertEquals(1, briefing.topBuyPicks.size)
        assertEquals("BRIS", briefing.topBuyPicks.first().ticker)
        assertEquals("GOTO", briefing.avoidOrSellPicks.first().ticker)

        val portfolioJson = """
            {
              "overallHealth": "Portofolio sehat dengan risiko terkendali.",
              "riskAlert": "Pantau jarak SL posisi BBCA.",
              "positionAdvices": [
                {"ticker":"BRIS","action":"HOLD","rationale":"Masih di atas VWAP20 dan jauh dari SL."}
              ]
            }
        """.trimIndent()
        val audit = analyzer.parsePortfolioAuditJson(portfolioJson, "15:20 WIB")
        assertEquals(1, audit.positionAdvices.size)
        assertEquals("HOLD", audit.positionAdvices.first().action)
    }

    @Test
    fun parseStockDecisionAndScreenerJson_parsesScenariosAndSectorFocus() {
        val rawJson = """
            {
              "verdict": "STRONG_BUY",
              "confidencePct": 86,
              "horizonLabel": "Swing 5-14 Hari",
              "executiveSummary": "Konfluensi tren kuat.",
              "buySellActionPlan": "Cicil beli area pullback.",
              "entryGuidance": "Rp 2.780",
              "stopLossGuidance": "Rp 2.660",
              "takeProfitGuidance": "Rp 2.980",
              "bullScenario": "Breakout di atas Rp 2.900 membuka jalan ke Rp 3.100.",
              "baseScenario": "Konsolidasi sehat di atas MA20 menuju TP1 Rp 2.980.",
              "bearScenario": "Jebol di bawah Rp 2.660 membatalkan setup swing.",
              "bullishDrivers": ["MTF Bullish"],
              "riskWarnings": ["Resisten 2.900"]
            }
        """.trimIndent()
        val decision = analyzer.parseStockDecisionJson("BRIS", rawJson, "15:30 WIB")
        assertTrue(decision.bullScenario.contains("3.100"))
        assertTrue(decision.baseScenario.contains("2.980"))
        assertTrue(decision.bearScenario.contains("2.660"))

        val screenerJson = """
            {
              "marketTone": "IHSG solid.",
              "regimeAdvice": "Fokus saham ber-RS positif.",
              "sectorFocus": "Keuangan Syariah dan Kesehatan memimpin rotasi sektor.",
              "topBuyPicks": [],
              "watchCandidates": [],
              "avoidOrSellPicks": []
            }
        """.trimIndent()
        val briefing = analyzer.parseScreenerBriefingJson(screenerJson, "15:35 WIB")
        assertTrue(briefing.sectorFocus.contains("Keuangan Syariah"))
    }

    @Test
    fun applyStrictGuardrails_blocksBuyOnSyariahViolationAndFallingKnifeVeto_andAllowsValidSetup() {
        val rawBuy = AiStockDecision(
            ticker = "BBCA",
            verdict = AiVerdict.STRONG_BUY,
            confidencePct = 88,
            horizonLabel = "Swing 7 Hari",
            executiveSummary = "Tren bagus.",
            buySellActionPlan = "Beli bertahap.",
            entryGuidance = "Rp 9.500",
            stopLossGuidance = "Rp 9.100",
            takeProfitGuidance = "Rp 10.300",
            bullishDrivers = listOf("RS kuat"),
            riskWarnings = emptyList(),
            generatedAtWib = "15:40 WIB"
        )
        val regime = RegimeResponse(status = "RISK_ON", exposureScale = 1.0)
        val settings = UserSettings(
            defaultCapitalIdr = 20_000_000.0,
            defaultRiskPct = 2.0,
            syariahOnlyDefault = true,
            tradingProfile = TradingProfile.SWING
        )

        // 1. Non-Syariah stock while Syariah Only is enabled -> auto downgrade & 0 lots
        val nonSyariahDetail = StockDetailResponse(
            ticker = "BBCA",
            isSyariah = false,
            price = 9500.0,
            powerScore = PowerScoreDto(pct = 80, vetoCapped = false),
            levels = LevelsDto(entryPullbackMa20 = 9500.0, sl1xAtr = 9100.0, tp1 = 10300.0, netRiskRewardRatio = 1.85)
        )
        val syariahBlocked = analyzer.applyStrictGuardrails(rawBuy, nonSyariahDetail, regime, settings)
        assertTrue(syariahBlocked.guardrailApplied)
        assertEquals(AiVerdict.HOLD, syariahBlocked.verdict)
        assertEquals(0, syariahBlocked.recommendedLots)
        assertTrue(syariahBlocked.confidencePct <= 55)
        assertNotNull(syariahBlocked.guardrailReason)

        // 2. Falling Knife Veto on Syariah stock -> auto downgrade to SELL & 0 lots
        val fallingKnifeDetail = StockDetailResponse(
            ticker = "BRIS",
            isSyariah = true,
            price = 2400.0,
            powerScore = PowerScoreDto(pct = -40, vetoCapped = true, vetoReasons = listOf("Falling Knife (di bawah SMA50)")),
            levels = LevelsDto(entryPullbackMa20 = 2400.0, sl1xAtr = 2280.0, tp1 = 2650.0, netRiskRewardRatio = 1.9)
        )
        val vetoBlocked = analyzer.applyStrictGuardrails(rawBuy.copy(ticker = "BRIS"), fallingKnifeDetail, regime, settings)
        assertTrue(vetoBlocked.guardrailApplied)
        assertEquals(AiVerdict.SELL, vetoBlocked.verdict)
        assertEquals(0, vetoBlocked.recommendedLots)
        assertTrue(vetoBlocked.confidencePct <= 55)

        // 3. Valid Syariah stock with no Veto and R:R >= 1.5 -> preserves STRONG_BUY and computes auto lots > 0
        val cleanDetail = StockDetailResponse(
            ticker = "BRIS",
            isSyariah = true,
            board = "Utama",
            price = 2800.0,
            powerScore = PowerScoreDto(pct = 82, vetoCapped = false),
            levels = LevelsDto(entryPullbackMa20 = 2780.0, sl1xAtr = 2660.0, tp1 = 3080.0, netRiskRewardRatio = 1.78)
        )
        val allowed = analyzer.applyStrictGuardrails(rawBuy.copy(ticker = "BRIS"), cleanDetail, regime, settings)
        assertFalse(allowed.guardrailApplied)
        assertEquals(AiVerdict.STRONG_BUY, allowed.verdict)
        assertTrue(allowed.recommendedLots > 0)
        assertTrue(allowed.estimatedCapitalIdr > 0.0)
        assertEquals(TradingProfile.SWING.label, allowed.profileLabel)
    }

    @Test
    fun tradingProfiles_adjustGeminiRiskDirectivesGuardrailsAndLotSizing() {
        val rawBuy = AiStockDecision(
            ticker = "BRIS",
            verdict = AiVerdict.BUY,
            confidencePct = 80,
            horizonLabel = "Swing 5-10 Hari",
            executiveSummary = "Momentum mulai membaik.",
            buySellActionPlan = "Beli bertahap.",
            entryGuidance = "Rp 2.800",
            stopLossGuidance = "Rp 2.660",
            takeProfitGuidance = "Rp 3.000",
            bullishDrivers = listOf("Volume naik"),
            riskWarnings = emptyList(),
            generatedAtWib = "15:45 WIB"
        )
        val regime = RegimeResponse(status = "RISK_ON", exposureScale = 1.0)
        val detail = StockDetailResponse(
            ticker = "BRIS",
            isSyariah = true,
            board = "Utama",
            price = 2800.0,
            powerScore = PowerScoreDto(pct = 42, vetoCapped = false),
            multiTimeframe = MultiTimeframeDto(weeklyTrend = "BEARISH", dailyTrend = "BULLISH"),
            levels = LevelsDto(entryPullbackMa20 = 2800.0, sl1xAtr = 2660.0, tp1 = 3000.0, netRiskRewardRatio = 1.35)
        )
        val baseSettings = UserSettings(
            defaultCapitalIdr = 30_000_000.0,
            defaultRiskPct = 2.0,
            syariahOnlyDefault = true
        )

        val defensivePrompt = analyzer.buildStockAnalysisPrompt(detail, regime, emptyList(), baseSettings.copy(tradingProfile = TradingProfile.DEFENSIVE))
        val swingPrompt = analyzer.buildStockAnalysisPrompt(detail, regime, emptyList(), baseSettings.copy(tradingProfile = TradingProfile.SWING))
        val aggressivePrompt = analyzer.buildStockAnalysisPrompt(detail, regime, emptyList(), baseSettings.copy(tradingProfile = TradingProfile.AGGRESSIVE))

        assertTrue(defensivePrompt.contains("Min Net R:R=1.8x") && defensivePrompt.contains("perlindungan modal"))
        assertTrue(swingPrompt.contains("Min Net R:R=1.5x") && swingPrompt.contains("konfluensi 5 pilar"))
        assertTrue(aggressivePrompt.contains("Min Net R:R=1.2x") && aggressivePrompt.contains("akselerasi momentum"))

        // Defensive blocks BUY because 1W trend is BEARISH (counter-trend)
        val defensiveRes = analyzer.applyStrictGuardrails(rawBuy, detail, regime, baseSettings.copy(tradingProfile = TradingProfile.DEFENSIVE))
        assertTrue(defensiveRes.guardrailApplied)
        assertEquals(AiVerdict.HOLD, defensiveRes.verdict)
        assertEquals(0, defensiveRes.recommendedLots)

        // Swing blocks BUY because Net R:R 1.35 < 1.5
        val swingRes = analyzer.applyStrictGuardrails(rawBuy, detail, regime, baseSettings.copy(tradingProfile = TradingProfile.SWING))
        assertTrue(swingRes.guardrailApplied)
        assertEquals(AiVerdict.HOLD, swingRes.verdict)
        assertEquals(0, swingRes.recommendedLots)

        // Aggressive allows BUY because Net R:R 1.35 >= 1.2 and no Veto/Syariah violation
        val aggressiveRes = analyzer.applyStrictGuardrails(rawBuy, detail, regime, baseSettings.copy(tradingProfile = TradingProfile.AGGRESSIVE))
        assertFalse(aggressiveRes.guardrailApplied)
        assertEquals(AiVerdict.BUY, aggressiveRes.verdict)
        assertTrue(aggressiveRes.recommendedLots > 0)
        assertEquals(TradingProfile.AGGRESSIVE.label, aggressiveRes.profileLabel)
    }

    @Test
    fun parseJson_handlesNullArraysAndNormalizesOrFiltersTickersSafely() {
        val nullArrayDecisionJson = """
            {
              "verdict": "HOLD",
              "confidencePct": 60,
              "executiveSummary": "Menunggu konfirmasi volume.",
              "bullishDrivers": null,
              "riskWarnings": null
            }
        """.trimIndent()
        val decision = analyzer.parseStockDecisionJson("IDX:BBCA.JK", nullArrayDecisionJson, "15:50 WIB")
        assertEquals("BBCA", decision.ticker)
        assertTrue(decision.bullishDrivers.isEmpty())
        assertTrue(decision.riskWarnings.isEmpty())

        val screenerJsonWithHallucination = """
            {
              "marketTone": "Selektif.",
              "regimeAdvice": "Jaga porsi kas.",
              "topBuyPicks": [
                {"ticker": "IDX:BRIS.JK", "verdictTag": "BELI", "rationale": "PowerScore kuat"},
                {"ticker": "FAKE99 (Hallucinated)", "verdictTag": "BELI", "rationale": "Tidak ada di data"}
              ],
              "watchCandidates": null,
              "avoidOrSellPicks": [
                {"ticker": "GOTO.JK", "verdictTag": "HINDARI", "rationale": "Veto aktif"}
              ]
            }
        """.trimIndent()
        val briefing = analyzer.parseScreenerBriefingJson(
            jsonString = screenerJsonWithHallucination,
            generatedAtWib = "15:55 WIB",
            validTickers = setOf("BRIS", "GOTO", "TLKM")
        )
        assertEquals(1, briefing.topBuyPicks.size)
        assertEquals("BRIS", briefing.topBuyPicks.first().ticker)
        assertTrue(briefing.watchCandidates.isEmpty())
        assertEquals(1, briefing.avoidOrSellPicks.size)
        assertEquals("GOTO", briefing.avoidOrSellPicks.first().ticker)
    }

    @Test
    fun errorMappingAndRetryClassifier_handleRealWorldFailureModesCleanly() {
        val offlineErr = java.net.UnknownHostException("Unable to resolve host")
        assertFalse(analyzer.isTransientRetryableError(offlineErr))
        assertTrue(analyzer.mapFriendlyAiError(offlineErr, "fallback").contains("koneksi internet", ignoreCase = true))

        val appCheckErr = IllegalStateException("HTTP 403 Firebase App Check attestation failed")
        assertFalse(analyzer.isTransientRetryableError(appCheckErr))
        assertTrue(analyzer.mapFriendlyAiError(appCheckErr, "fallback").contains("App Check", ignoreCase = true))

        val quotaErr = IllegalStateException("HTTP 429 RESOURCE_EXHAUSTED")
        assertTrue(analyzer.isTransientRetryableError(quotaErr))
        assertTrue(analyzer.mapFriendlyAiError(quotaErr, "fallback").contains("padat", ignoreCase = true))

        val busyErr = IllegalStateException("503 Service Unavailable - model overloaded")
        assertTrue(analyzer.isTransientRetryableError(busyErr))
        assertTrue(analyzer.mapFriendlyAiError(busyErr, "fallback").contains("sibuk", ignoreCase = true))
    }

    @Test
    fun buildSafePriorChatPairs_guaranteesStrictlyAlternatingUserModelTurns() {
        val messages = listOf(
            com.example.ai.AiChatMessage(id = "1", isUser = true, text = "Layak beli?"),
            com.example.ai.AiChatMessage(id = "2", isUser = false, text = "Tunggu pullback ke MA20."),
            com.example.ai.AiChatMessage(id = "3", isUser = true, text = "Pesan gagal tanpa balasan"),
            com.example.ai.AiChatMessage(id = "4", isUser = false, text = "", isStreaming = true)
        )
        val pairs = analyzer.buildSafePriorChatPairs(messages)
        assertEquals(1, pairs.size)
        assertEquals("Layak beli?", pairs.first().first)
        assertEquals("Tunggu pullback ke MA20.", pairs.first().second)
    }

    @Test
    fun shouldAttemptFallbackModel_switchesOnSlowOrTransientErrors_butStopsOnOfflineOrAppCheck() {
        assertFalse(analyzer.shouldAttemptFallbackModel(java.net.UnknownHostException("Unable to resolve host")))
        assertFalse(analyzer.shouldAttemptFallbackModel(java.net.ConnectException("Failed to connect")))
        assertFalse(analyzer.shouldAttemptFallbackModel(IllegalStateException("HTTP 403 Firebase App Check attestation failed")))
        assertFalse(analyzer.shouldAttemptFallbackModel(kotlinx.coroutines.CancellationException("cancelled")))

        assertTrue(analyzer.shouldAttemptFallbackModel(java.net.SocketTimeoutException("Read timed out")))
        assertTrue(analyzer.shouldAttemptFallbackModel(IllegalStateException("503 Service Unavailable")))
        assertTrue(analyzer.shouldAttemptFallbackModel(IllegalStateException("429 RESOURCE_EXHAUSTED")))
        assertTrue(analyzer.shouldAttemptFallbackModel(IllegalStateException("400 Invalid argument: thinkingConfig")))
    }

    @Test
    fun parseStockDecisionJson_handlesFloatConfidencePctAndMarkdownFences() {
        val fencedFloatJson = """
            Berikut analisis terstruktur:
            ```json
            {
              "verdict": "BUY",
              "confidencePct": 78.5,
              "horizonLabel": "Swing 5-10 Hari",
              "executiveSummary": "Momentum kuat.",
              "buySellActionPlan": "Cicil beli.",
              "entryGuidance": "Rp 2.800",
              "stopLossGuidance": "Rp 2.660",
              "takeProfitGuidance": "Rp 3.000",
              "bullishDrivers": ["Tren naik"],
              "riskWarnings": ["Resisten dekat"]
            }
            ```
        """.trimIndent()

        val decision = analyzer.parseStockDecisionJson("BRIS", fencedFloatJson, "15:55 WIB")
        assertEquals(AiVerdict.BUY, decision.verdict)
        assertEquals(79, decision.confidencePct)

        val fencedScreener = """
            ```json
            {
              "marketTone": "Konstruktif.",
              "regimeAdvice": "Selektif.",
              "topBuyPicks": [{"ticker": "BRIS", "verdictTag": "BELI", "rationale": "Kuat"}]
            }
            ```
        """.trimIndent()
        val briefing = analyzer.parseScreenerBriefingJson(fencedScreener, "15:56 WIB")
        assertEquals(1, briefing.topBuyPicks.size)
        assertEquals("BRIS", briefing.topBuyPicks.first().ticker)

        val fencedPortfolio = """
            ```json
            {
              "overallHealth": "Sehat.",
              "riskAlert": "Aman.",
              "positionAdvices": [{"ticker": "BRIS", "action": "HOLD", "rationale": "Di atas SL"}]
            }
            ```
        """.trimIndent()
        val audit = analyzer.parsePortfolioAuditJson(fencedPortfolio, "15:57 WIB")
        assertEquals(1, audit.positionAdvices.size)
        assertEquals("HOLD", audit.positionAdvices.first().action)
    }
}
