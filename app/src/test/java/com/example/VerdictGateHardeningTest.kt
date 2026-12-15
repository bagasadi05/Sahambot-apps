package com.example

import com.example.ai.AiStockDecision
import com.example.ai.AiVerdict
import com.example.ai.GeminiStockAnalyzer
import com.example.ai.AiScreenerBriefing
import com.example.ai.AiScreenerPick
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.remote.CandleDto
import com.example.data.remote.FundamentalDto
import com.example.data.remote.LevelsDto
import com.example.data.remote.MultiTimeframeDto
import com.example.data.remote.PowerScoreDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.StockbitBandarDto
import com.example.data.remote.StockbitEnrichmentDto
import com.example.data.remote.StockbitKeystatsDto
import com.example.data.remote.StockbitOrderbookDto
import com.example.data.remote.PillarScoresDto
import com.example.data.remote.ProOscillatorsDto
import com.example.domain.CorporateActionTag
import com.example.domain.IndonesianNewsNlpEngine
import com.example.domain.LocalAnalyticsEngine
import com.example.domain.RawBar
import com.example.domain.RawNewsArticle
import com.example.domain.SevenLayerProEngine
import com.example.ui.viewmodel.PortfolioSummary
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VerdictGateHardeningTest {

    private val analyzer = GeminiStockAnalyzer()

    private fun buildWeekdayDates(count: Int): List<String> {
        val tz = TimeZone.getTimeZone("Asia/Jakarta")
        val cal = Calendar.getInstance(tz).apply { set(2025, Calendar.JUNE, 2, 12, 0, 0) }
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = tz }
        return List(count) {
            val dateStr = sdf.format(cal.time)
            cal.add(Calendar.DAY_OF_MONTH, 1)
            while (cal.get(Calendar.DAY_OF_WEEK) in listOf(Calendar.SATURDAY, Calendar.SUNDAY)) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
            }
            dateStr
        }
    }

    private fun buildIhsgUptrend(dates: List<String>): List<RawBar> =
        dates.mapIndexed { i, d ->
            val p = 6900.0 + i * 2.0
            RawBar(d, p - 5.0, p + 15.0, p - 15.0, p, 1_000_000_000L)
        }

    private fun sampleBuyDecision(ticker: String = "BRIS"): AiStockDecision = AiStockDecision(
        ticker = ticker,
        verdict = AiVerdict.STRONG_BUY,
        confidencePct = 86,
        horizonLabel = "Swing 5-12 Hari",
        executiveSummary = "Setup momentum kuat.",
        buySellActionPlan = "Beli bertahap.",
        entryGuidance = "Rp 2.000",
        stopLossGuidance = "Rp 1.900",
        takeProfitGuidance = "Rp 2.250",
        bullishDrivers = listOf("Tren naik"),
        riskWarnings = emptyList(),
        generatedAtWib = "15:00 WIB"
    )

    @Test
    fun `price at or above TP1 yields netRrNow zero and blocks LAYAK and BUY`() {
        // Direct unit check on LocalAnalyticsEngine.computeNetRrNow
        assertEquals(0.0, LocalAnalyticsEngine.computeNetRrNow(2250.0, 1900.0, 2250.0), 1e-9)
        assertEquals(0.0, LocalAnalyticsEngine.computeNetRrNow(2300.0, 1900.0, 2250.0), 1e-9)
        assertEquals(0.0, LocalAnalyticsEngine.computeNetRrNow(1900.0, 1900.0, 2250.0), 1e-9)
        assertEquals(0.0, LocalAnalyticsEngine.computeNetRrNow(1850.0, 1900.0, 2250.0), 1e-9)

        // End-to-end StockDetailResponse check in GeminiStockAnalyzer guardrails & on-device engine
        val detailAtTp1 = StockDetailResponse(
            ticker = "BRIS",
            isSyariah = true,
            board = "Utama",
            price = 2250.0,
            powerScore = PowerScoreDto(pct = 84, rating = "KUAT", vetoCapped = false),
            multiTimeframe = MultiTimeframeDto(weeklyTrend = "BULLISH", dailyTrend = "BULLISH", alignment = "BULLISH_ALIGNED"),
            levels = LevelsDto(
                entryPullbackMa20 = 2000.0,
                sl1xAtr = 1900.0,
                tp1 = 2250.0,
                netRiskRewardRatio = 2.1 // stale/pullback value must NOT bypass current price check
            )
        )
        val regime = RegimeResponse(status = "RISK_ON", exposureScale = 1.0)
        val settings = UserSettings(syariahOnlyDefault = true, tradingProfile = TradingProfile.SWING)

        val guarded = analyzer.applyStrictGuardrails(sampleBuyDecision("BRIS"), detailAtTp1, regime, settings)
        assertEquals(0.0, guarded.netRiskRewardRatio, 1e-9)
        assertTrue(guarded.guardrailApplied)
        assertEquals(AiVerdict.HOLD, guarded.verdict)
        assertEquals(0, guarded.recommendedLots)

        val onDevice = analyzer.synthesizeOnDeviceStockDecision(detailAtTp1, regime, emptyList(), settings)
        assertEquals(0.0, onDevice.netRiskRewardRatio, 1e-9)
        assertNotEquals(AiVerdict.BUY, onDevice.verdict)
        assertNotEquals(AiVerdict.STRONG_BUY, onDevice.verdict)
    }

    @Test
    fun `price more than 2 percent above entry zone blocks LAYAK and adds clear veto reason`() {
        val dates = buildWeekdayDates(220)
        val ihsg = buildIhsgUptrend(dates)

        // Volatile uptrend + final 3-bar breakout so close is >5% above SMA20 AND >2.5% above (close - 0.35*ATR)
        val bars = dates.mapIndexed { i, d ->
            val base = 1000.0 + i * 3.0
            val surgeFactor = when (i) {
                dates.lastIndex - 2 -> 1.03
                dates.lastIndex - 1 -> 1.06
                dates.lastIndex -> 1.10
                else -> 1.0
            }
            val c = base * surgeFactor
            val spread = c * 0.05
            RawBar(d, c - spread * 0.2, c + spread, c - spread, c, 20_000_000L)
        }

        val analyzed = LocalAnalyticsEngine.analyzeStock(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk",
            sector = "Keuangan Syariah",
            board = "Utama",
            isSyariah = true,
            bars = bars,
            ihsgBars = ihsg,
            regimeStatus = "RISK_ON",
            tradingProfile = TradingProfile.SWING,
            nowMillis = 0L
        )

        val entry = analyzed.detailResponse.levels!!.entryPullbackMa20!!
        val lastClose = bars.last().close
        assertTrue("Expected lastClose ($lastClose) > entry*1.02 (${entry * 1.02})", lastClose > entry * 1.02)
        assertNotEquals("BUY", analyzed.screenerItem.verdict)
        assertNotEquals("ACCUMULATE", analyzed.screenerItem.verdict)
        assertEquals("WAIT", analyzed.screenerItem.verdict)
        assertTrue(analyzed.screenerItem.vetoCapped)
        assertTrue(
            analyzed.screenerItem.vetoReasons.any {
                it.contains(">2%") || it.contains("target", ignoreCase = true)
            }
        )

        // Also verify GeminiStockAnalyzer blocks BUY when price > entry * 1.02 even if R:R looks high
        val detailOverextended = StockDetailResponse(
            ticker = "BRIS",
            isSyariah = true,
            board = "Utama",
            price = 2100.0, // +5% above entry 2000 (> 2040)
            powerScore = PowerScoreDto(pct = 85, rating = "KUAT", vetoCapped = false),
            levels = LevelsDto(
                entryPullbackMa20 = 2000.0,
                sl1xAtr = 1900.0,
                tp1 = 2600.0,
                netRiskRewardRatio = 2.4
            )
        )
        val guarded = analyzer.applyStrictGuardrails(
            sampleBuyDecision("BRIS"),
            detailOverextended,
            RegimeResponse(status = "RISK_ON", exposureScale = 1.0),
            UserSettings(syariahOnlyDefault = true, tradingProfile = TradingProfile.SWING)
        )
        assertTrue(guarded.guardrailApplied)
        assertEquals(AiVerdict.HOLD, guarded.verdict)
        assertEquals(0, guarded.recommendedLots)
    }

    @Test
    fun `rsi at or above 70 blocks LAYAK in LocalAnalyticsEngine and BUY in GeminiStockAnalyzer`() {
        val dates = buildWeekdayDates(220)
        val ihsg = buildIhsgUptrend(dates)

        // Monotonic uptrend drives RSI14 well above 70
        val overboughtBars = dates.mapIndexed { i, d ->
            val c = 1000.0 + i * 5.0
            RawBar(d, c - 3.0, c + 6.0, c - 4.0, c, 20_000_000L)
        }

        val analyzed = LocalAnalyticsEngine.analyzeStock(
            ticker = "TLKM",
            name = "Telkom Indonesia Tbk",
            sector = "Infrastruktur",
            board = "Utama",
            isSyariah = true,
            bars = overboughtBars,
            ihsgBars = ihsg,
            regimeStatus = "RISK_ON",
            tradingProfile = TradingProfile.SWING,
            nowMillis = 0L
        )
        val lastRsi = analyzed.detailResponse.candles.last().rsi14 ?: 0.0
        assertTrue("Expected RSI14 >= 70, got $lastRsi", lastRsi >= 70.0)
        assertNotEquals("BUY", analyzed.screenerItem.verdict)
        assertNotEquals("ACCUMULATE", analyzed.screenerItem.verdict)
        assertTrue(analyzed.screenerItem.vetoCapped)
        assertTrue(analyzed.screenerItem.vetoReasons.any { it.contains("RSI", ignoreCase = true) })

        // GeminiStockAnalyzer must also block BUY when RSI >= 70 even with clean levels & no pre-populated veto
        val detailRsi72 = StockDetailResponse(
            ticker = "TLKM",
            isSyariah = true,
            board = "Utama",
            price = 3000.0,
            powerScore = PowerScoreDto(pct = 82, rating = "KUAT", vetoCapped = false),
            levels = LevelsDto(entryPullbackMa20 = 2980.0, sl1xAtr = 2850.0, tp1 = 3350.0, netRiskRewardRatio = 2.1),
            candles = listOf(CandleDto("2026-12-01", 2960.0, 3020.0, 2950.0, 3000.0, 15_000_000L, rsi14 = 72.4))
        )
        val guarded = analyzer.applyStrictGuardrails(
            sampleBuyDecision("TLKM"),
            detailRsi72,
            RegimeResponse(status = "RISK_ON", exposureScale = 1.0),
            UserSettings(syariahOnlyDefault = true, tradingProfile = TradingProfile.SWING)
        )
        assertTrue(guarded.guardrailApplied)
        assertEquals(AiVerdict.HOLD, guarded.verdict)
        assertEquals(0, guarded.recommendedLots)
    }

    @Test
    fun `weak piotroski f-score 2 or below blocks LAYAK and BUY`() {
        val weakFundamental = FundamentalDto(
            per = -12.0,
            pbv = 3.5,
            roePct = -8.0,
            derRatio = 3.2,
            dividendYieldPct = 0.0,
            npmPct = -5.0,
            fcfYieldPct = -4.0,
            scorePct = 20,
            forensicPenalty = 15
        )
        val detailWeakFund = StockDetailResponse(
            ticker = "WIKA",
            sector = "Infrastruktur",
            isSyariah = true,
            board = "Utama",
            price = 1000.0,
            powerScore = PowerScoreDto(pct = 80, rating = "KUAT", vetoCapped = false),
            levels = LevelsDto(entryPullbackMa20 = 1000.0, sl1xAtr = 940.0, tp1 = 1150.0, netRiskRewardRatio = 2.2),
            fundamental = weakFundamental
        )
        val guarded = analyzer.applyStrictGuardrails(
            sampleBuyDecision("WIKA"),
            detailWeakFund,
            RegimeResponse(status = "RISK_ON", exposureScale = 1.0),
            UserSettings(syariahOnlyDefault = true, tradingProfile = TradingProfile.SWING)
        )
        assertTrue(guarded.guardrailApplied)
        assertEquals(AiVerdict.HOLD, guarded.verdict)
        assertEquals(0, guarded.recommendedLots)
        assertTrue(guarded.guardrailReason.orEmpty().contains("Piotroski", ignoreCase = true))
    }

    @Test
    fun `non syariah low rr and overextended stocks are excluded from Top Buy and fallback stays empty honestly`() {
        val regime = RegimeResponse(status = "RISK_ON", exposureScale = 1.0)

        val nonSyariahHighScore = ScreenerItemDto(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk",
            sector = "Keuangan",
            isSyariah = false,
            price = 9500.0,
            verdict = "TUNGGU",
            powerScore = 90,
            vetoCapped = false,
            entryPrice = 9500.0,
            stopLoss = 9100.0,
            takeProfit1 = 10300.0,
            netRiskReward = 1.85
        )
        val lowRrSyariah = ScreenerItemDto(
            ticker = "ASII",
            name = "Astra International Tbk",
            sector = "Perindustrian",
            isSyariah = true,
            price = 5000.0,
            verdict = "TUNGGU",
            powerScore = 78,
            vetoCapped = false,
            entryPrice = 4950.0,
            stopLoss = 4700.0,
            takeProfit1 = 5250.0, // actual net R:R from 5000 is ~0.7x < 1.5x
            netRiskReward = 0.70
        )
        val aboveTp1Syariah = ScreenerItemDto(
            ticker = "ANTM",
            name = "Aneka Tambang Tbk",
            sector = "Barang Baku",
            isSyariah = true,
            price = 1800.0,
            verdict = "TUNGGU",
            powerScore = 82,
            vetoCapped = false,
            entryPrice = 1600.0,
            stopLoss = 1520.0,
            takeProfit1 = 1780.0, // price >= tp1
            netRiskReward = 0.0
        )
        val overextendedSyariah = ScreenerItemDto(
            ticker = "ICBP",
            name = "Indofood CBP Tbk",
            sector = "Barang Konsumen Primer",
            isSyariah = true,
            price = 10500.0, // +5% above entry 10000 (> 1.02)
            verdict = "TUNGGU",
            powerScore = 85,
            vetoCapped = false,
            entryPrice = 10000.0,
            stopLoss = 9500.0,
            takeProfit1 = 12500.0,
            netRiskReward = 1.9
        )

        // 1. When NO stock passes strict filters, topBuyPicks MUST stay empty (no unfiltered fallback)
        val emptyBriefing = analyzer.synthesizeOnDeviceScreenerBriefing(
            regime = regime,
            items = listOf(nonSyariahHighScore, lowRrSyariah, aboveTp1Syariah, overextendedSyariah),
            syariahOnly = true,
            tradingProfile = TradingProfile.SWING
        )
        assertTrue(
            "Expected empty topBuyPicks when no stock passes strict filters, got ${emptyBriefing.topBuyPicks.map { it.ticker }}",
            emptyBriefing.topBuyPicks.isEmpty()
        )

        // 2. When one genuinely valid Syariah stock is present, ONLY that stock enters topBuyPicks
        val validSyariah = ScreenerItemDto(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk",
            sector = "Keuangan Syariah",
            isSyariah = true,
            price = 2800.0,
            verdict = "LAYAK",
            powerScore = 80,
            vetoCapped = false,
            entryPrice = 2780.0, // 2800 <= 2780 * 1.02 (2835.6)
            stopLoss = 2660.0,
            takeProfit1 = 3080.0, // netRrNow ~ 1.78 >= 1.5
            netRiskReward = 1.78
        )
        val validBriefing = analyzer.synthesizeOnDeviceScreenerBriefing(
            regime = regime,
            items = listOf(nonSyariahHighScore, lowRrSyariah, aboveTp1Syariah, overextendedSyariah, validSyariah),
            syariahOnly = true,
            tradingProfile = TradingProfile.SWING
        )
        assertEquals(listOf("BRIS"), validBriefing.topBuyPicks.map { it.ticker })
    }

    @Test
    fun `backend DOWNTREND AVOID and BEARISH contract values are normalized consistently`() {
        val settings = UserSettings(syariahOnlyDefault = true, tradingProfile = TradingProfile.SWING)
        val bearishRegime = RegimeResponse(status = "BEARISH", exposureScale = 0.5)

        // 1. weeklyTrend = DOWNTREND under BEARISH regime blocks BUY & keeps on-device horizon/entry consistent with HOLD
        val downtrendDetail = StockDetailResponse(
            ticker = "BRIS",
            isSyariah = true,
            board = "Utama",
            price = 2800.0,
            powerScore = PowerScoreDto(pct = 82, rating = "KUAT", vetoCapped = false),
            multiTimeframe = MultiTimeframeDto(weeklyTrend = "DOWNTREND", dailyTrend = "BULLISH", alignment = "COUNTER_TREND"),
            levels = LevelsDto(entryPullbackMa20 = 2780.0, sl1xAtr = 2660.0, tp1 = 3100.0, netRiskRewardRatio = 2.0)
        )
        val guardedDowntrend = analyzer.applyStrictGuardrails(sampleBuyDecision("BRIS"), downtrendDetail, bearishRegime, settings)
        assertTrue(guardedDowntrend.guardrailApplied)
        assertEquals(AiVerdict.HOLD, guardedDowntrend.verdict)
        assertEquals(0, guardedDowntrend.recommendedLots)

        val onDeviceDowntrend = analyzer.synthesizeOnDeviceStockDecision(downtrendDetail, bearishRegime, emptyList(), settings)
        assertEquals(AiVerdict.HOLD, onDeviceDowntrend.verdict)
        assertTrue(onDeviceDowntrend.horizonLabel.contains("Tunggu", ignoreCase = true))
        assertTrue(onDeviceDowntrend.entryGuidance.contains("Tunggu", ignoreCase = true))

        // 2. alignment = ALIGNED_BEAR is also treated as weekly bearish
        val alignedBearDetail = downtrendDetail.copy(
            multiTimeframe = MultiTimeframeDto(weeklyTrend = "SIDEWAYS", dailyTrend = "BEARISH", alignment = "ALIGNED_BEAR")
        )
        val guardedAlignedBear = analyzer.applyStrictGuardrails(sampleBuyDecision("BRIS"), alignedBearDetail, bearishRegime, settings)
        assertTrue(guardedAlignedBear.guardrailApplied)
        assertEquals(AiVerdict.HOLD, guardedAlignedBear.verdict)

        // 3. verdict = AVOID and SELL are normalized identically to HINDARI in screener & portfolio audit
        val avoidItem = ScreenerItemDto(
            ticker = "GOTO",
            name = "GoTo Gojek Tokopedia Tbk",
            isSyariah = true,
            price = 70.0,
            verdict = "AVOID",
            powerScore = 20,
            vetoCapped = false
        )
        val sellItem = ScreenerItemDto(
            ticker = "WIKA",
            name = "Wijaya Karya Tbk",
            isSyariah = true,
            price = 400.0,
            verdict = "SELL",
            powerScore = 10,
            vetoCapped = false
        )
        val briefing = analyzer.synthesizeOnDeviceScreenerBriefing(
            regime = bearishRegime,
            items = listOf(avoidItem, sellItem),
            syariahOnly = true,
            tradingProfile = TradingProfile.SWING
        )
        assertTrue(briefing.watchCandidates.isEmpty())
        assertEquals(setOf("GOTO", "WIKA"), briefing.avoidOrSellPicks.map { it.ticker }.toSet())

        // 4. BEARISH regime in synthesizeOnDevicePortfolioAudit cancels weak/AVOID open orders
        val openOrder = PortfolioPositionEntity(
            id = 10L,
            ticker = "TLKM",
            name = "Telkom Indonesia Tbk",
            isSyariah = true,
            status = "OPEN",
            orderValidity = "GTC",
            lots = 5,
            entryPrice = 3000.0,
            stopLoss = 2850.0,
            takeProfit1 = 3300.0,
            orderDateWib = "2026-12-01",
            lastPrice = 3020.0
        )
        val weakLookup = mapOf(
            "TLKM" to ScreenerItemDto(ticker = "TLKM", isSyariah = true, price = 3020.0, verdict = "TUNGGU", powerScore = 40)
        )
        val audit = analyzer.synthesizeOnDevicePortfolioAudit(
            summary = PortfolioSummary(activeOpenOrders = listOf(openOrder)),
            regime = bearishRegime,
            screenerLookup = weakLookup,
            tradingProfile = TradingProfile.SWING
        )
        assertEquals("BATALKAN_ANTREAN", audit.positionAdvices.first().action)
    }

    @Test
    fun `stockbit big dist downgrades BUY to HOLD and enriches Gemini prompt`() {
        val cleanDetail = StockDetailResponse(
            ticker = "BRIS",
            isSyariah = true,
            board = "Utama",
            price = 2800.0,
            powerScore = PowerScoreDto(pct = 84, rating = "KUAT", vetoCapped = false),
            multiTimeframe = MultiTimeframeDto(weeklyTrend = "BULLISH", dailyTrend = "BULLISH", alignment = "BULLISH_ALIGNED"),
            levels = LevelsDto(entryPullbackMa20 = 2780.0, sl1xAtr = 2660.0, tp1 = 3100.0, netRiskRewardRatio = 2.1)
        )
        val regime = RegimeResponse(status = "RISK_ON", exposureScale = 1.0)
        val settings = UserSettings(syariahOnlyDefault = true, tradingProfile = TradingProfile.SWING)

        val bigDistStockbit = StockbitEnrichmentDto(
            ticker = "BRIS",
            available = true,
            bandar = StockbitBandarDto(
                brokerAccDist = "Big Dist",
                top1AccDist = "Dist",
                top3AccDist = "Big Dist",
                top5AccDist = "Dist",
                netForeignValue = -45_000_000_000.0
            ),
            orderbook = StockbitOrderbookDto(
                lastPrice = 2800.0,
                ara = 3500.0,
                arb = 2380.0,
                netForeign = -45_000_000_000.0
            ),
            keystats = StockbitKeystatsDto(
                peRatio = 16.5,
                pbv = 2.6,
                roe = 17.2,
                der = 0.75
            ),
            overlayWarning = "Broker Big Dist (-45M foreign outflow)"
        )

        // Prompt includes live Stockbit Bandarmology, Orderbook, Keystats, and overlayWarning
        val prompt = analyzer.buildStockAnalysisPrompt(cleanDetail, regime, emptyList(), settings, bigDistStockbit)
        assertTrue(prompt.contains("DATA LIVE STOCKBIT"))
        assertTrue(prompt.contains("Big Dist"))
        assertTrue(prompt.contains("ARA=3500.00"))
        assertTrue(prompt.contains("PER=16.50x"))
        assertTrue(prompt.contains("Broker Big Dist (-45M foreign outflow)"))

        // Guardrail downgrades STRONG_BUY -> HOLD with clear Stockbit Big Dist reason
        val guarded = analyzer.applyStrictGuardrails(sampleBuyDecision("BRIS"), cleanDetail, regime, settings, bigDistStockbit)
        assertTrue(guarded.guardrailApplied)
        assertEquals(AiVerdict.HOLD, guarded.verdict)
        assertEquals(0, guarded.recommendedLots)
        assertTrue(guarded.guardrailReason.orEmpty().contains("Distribusi Bandar Stockbit (Big Dist)"))

        // On-device synthesis also respects Stockbit Big Dist
        val onDevice = analyzer.synthesizeOnDeviceStockDecision(cleanDetail, regime, emptyList(), settings, bigDistStockbit)
        assertEquals(AiVerdict.HOLD, onDevice.verdict)
        assertEquals(0, onDevice.recommendedLots)
        assertTrue(onDevice.riskWarnings.any { it.contains("Distribusi Bandar Stockbit (Big Dist)") })
    }

    @Test
    fun `isItemEligibleForTopBuy rejects TUNGGU accepts LAYAK or BUY and cloud post-filter enforces syariahOnly`() {
        val baseItem = ScreenerItemDto(
            ticker = "BRIS",
            isSyariah = true,
            price = 2800.0,
            verdict = "TUNGGU",
            powerScore = 85,
            vetoCapped = false,
            entryPrice = 2780.0,
            stopLoss = 2660.0,
            takeProfit1 = 3100.0,
            netRiskReward = 2.1
        )
        assertFalse(analyzer.isItemEligibleForTopBuy(baseItem, syariahOnly = true, minScore = 60, minRr = 1.5))
        assertTrue(analyzer.isItemEligibleForTopBuy(baseItem.copy(verdict = "LAYAK"), syariahOnly = true, minScore = 60, minRr = 1.5))
        assertTrue(analyzer.isItemEligibleForTopBuy(baseItem.copy(verdict = "BUY"), syariahOnly = true, minScore = 60, minRr = 1.5))
        assertFalse(analyzer.isItemEligibleForTopBuy(baseItem.copy(verdict = "AVOID"), syariahOnly = true, minScore = 60, minRr = 1.5))

        // Cloud screener post-filtering strips non-Syariah tickers from watchCandidates and avoidOrSellPicks too
        val rawCloudBriefing = AiScreenerBriefing(
            marketTone = "Selektif",
            regimeAdvice = "Disiplin",
            sectorFocus = "Keuangan",
            topBuyPicks = listOf(
                AiScreenerPick("BRIS", "BELI", "Valid"),
                AiScreenerPick("BBCA", "BELI", "Non-Syariah")
            ),
            watchCandidates = listOf(
                AiScreenerPick("TLKM", "PANTAU", "Syariah"),
                AiScreenerPick("BMRI", "PANTAU", "Non-Syariah")
            ),
            avoidOrSellPicks = listOf(
                AiScreenerPick("WIKA", "HINDARI", "Syariah"),
                AiScreenerPick("BBRI", "HINDARI", "Non-Syariah")
            ),
            generatedAtWib = "15:00 WIB"
        )
        val filtered = analyzer.postFilterCloudScreenerBriefing(
            briefing = rawCloudBriefing,
            eligibleBuyTickers = setOf("BRIS"),
            allowedTickers = setOf("BRIS", "TLKM", "WIKA")
        )
        assertEquals(listOf("BRIS"), filtered.topBuyPicks.map { it.ticker })
        assertEquals(listOf("TLKM"), filtered.watchCandidates.map { it.ticker })
        assertEquals(listOf("WIKA"), filtered.avoidOrSellPicks.map { it.ticker })
    }

    @Test
    fun `sparse 1-field FundamentalDto does not trigger false weakPiotroski veto and syariahOnly is respected`() {
        val dates = buildWeekdayDates(220)
        val ihsg = buildIhsgUptrend(dates)
        // Mild uptrend with pullback near SMA20 so RSI stays healthy (<70) and price stays inside entry zone
        val bars = dates.mapIndexed { i, d ->
            val trend = 1000.0 + i * 2.0
            val pullback = if (i >= dates.lastIndex - 3) -25.0 else 0.0
            val c = trend + pullback
            RawBar(d, c - 6.0, c + 14.0, c - 14.0, c, 20_000_000L)
        }

        val sparseFund = FundamentalDto(per = 15.0) // Only 1 field populated (< 4 Piotroski criteria)
        val analyzedSparse = LocalAnalyticsEngine.analyzeStock(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk",
            sector = "Keuangan Syariah",
            board = "Utama",
            isSyariah = true,
            bars = bars,
            ihsgBars = ihsg,
            regimeStatus = "RISK_ON",
            fundamental = sparseFund,
            tradingProfile = TradingProfile.SWING,
            nowMillis = 0L
        )
        assertFalse(
            "Sparse 1-field FundamentalDto must NOT trigger Piotroski veto, got ${analyzedSparse.screenerItem.vetoReasons}",
            analyzedSparse.screenerItem.vetoReasons.any { it.contains("Piotroski", ignoreCase = true) }
        )

        // GeminiStockAnalyzer guardrail also must not trigger false weakPiotroski on sparse 1-field FundamentalDto
        val detailSparse = StockDetailResponse(
            ticker = "BRIS",
            sector = "Keuangan Syariah",
            isSyariah = true,
            board = "Utama",
            price = 2800.0,
            powerScore = PowerScoreDto(pct = 82, rating = "KUAT", vetoCapped = false),
            levels = LevelsDto(entryPullbackMa20 = 2780.0, sl1xAtr = 2660.0, tp1 = 3100.0, netRiskRewardRatio = 2.1),
            fundamental = sparseFund
        )
        val guardedSparse = analyzer.applyStrictGuardrails(
            sampleBuyDecision("BRIS"),
            detailSparse,
            RegimeResponse(status = "RISK_ON", exposureScale = 1.0),
            UserSettings(syariahOnlyDefault = true, tradingProfile = TradingProfile.SWING)
        )
        assertFalse(guardedSparse.guardrailApplied)
        assertEquals(AiVerdict.STRONG_BUY, guardedSparse.verdict)

        // LocalAnalyticsEngine respects syariahOnly = false vs syariahOnly = true for non-Syariah stocks
        val strongFund = FundamentalDto(
            roePct = 20.0,
            per = 11.5,
            pbv = 1.6,
            derRatio = 0.45,
            dividendYieldPct = 4.2
        )
        val nonSyariahCapped = LocalAnalyticsEngine.analyzeStock(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk",
            sector = "Keuangan",
            board = "Utama",
            isSyariah = false,
            bars = bars,
            ihsgBars = ihsg,
            regimeStatus = "RISK_ON",
            fundamental = strongFund,
            tradingProfile = TradingProfile.SWING,
            nowMillis = 0L,
            syariahOnly = true
        )
        assertNotEquals("LAYAK", nonSyariahCapped.screenerItem.verdict)

        val syariahBaseline = LocalAnalyticsEngine.analyzeStock(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk",
            sector = "Keuangan",
            board = "Utama",
            isSyariah = true,
            bars = bars,
            ihsgBars = ihsg,
            regimeStatus = "RISK_ON",
            fundamental = strongFund,
            tradingProfile = TradingProfile.SWING,
            nowMillis = 0L,
            syariahOnly = true
        )
        val nonSyariahAllowed = LocalAnalyticsEngine.analyzeStock(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk",
            sector = "Keuangan",
            board = "Utama",
            isSyariah = false,
            bars = bars,
            ihsgBars = ihsg,
            regimeStatus = "RISK_ON",
            fundamental = strongFund,
            tradingProfile = TradingProfile.SWING,
            nowMillis = 0L,
            syariahOnly = false
        )
        // When syariahOnly == false, non-Syariah stock matches the exact same verdict as a Syariah stock (no Syariah cap)
        assertEquals(syariahBaseline.screenerItem.verdict, nonSyariahAllowed.screenerItem.verdict)
        assertEquals(syariahBaseline.screenerItem.powerScore, nonSyariahAllowed.screenerItem.powerScore)
    }

    @Test
    fun `rsi 68 and stochastic 100 blocked from LAYAK and downgraded by GeminiStockAnalyzer`() {
        val dates = buildWeekdayDates(220)
        val ihsg = buildIhsgUptrend(dates)

        // Uptrend with gentle oscillation then closing at the 14-day high so RSI ~66..69 and StochK >= 80
        val bars = dates.mapIndexed { i, d ->
            val trend = 1000.0 + i * 2.5
            val wave = when {
                i in (dates.lastIndex - 12)..(dates.lastIndex - 7) -> -30.0
                i == dates.lastIndex - 6 -> -15.0
                i == dates.lastIndex - 5 -> -5.0
                i == dates.lastIndex - 4 -> 5.0
                i == dates.lastIndex - 3 -> 15.0
                i == dates.lastIndex - 2 -> 25.0
                i == dates.lastIndex - 1 -> 35.0
                i == dates.lastIndex -> 42.0
                else -> if (i % 4 == 0) -12.0 else 0.0
            }
            val c = trend + wave
            RawBar(d, c - 4.0, c + 4.0, c - 6.0, c, 20_000_000L)
        }

        val analyzed = LocalAnalyticsEngine.analyzeStock(
            ticker = "TLKM",
            name = "Telkom Indonesia Tbk",
            sector = "Infrastruktur",
            board = "Utama",
            isSyariah = true,
            bars = bars,
            ihsgBars = ihsg,
            regimeStatus = "RISK_ON",
            tradingProfile = TradingProfile.SWING,
            nowMillis = 0L
        )
        val lastStochK = analyzed.detailResponse.oscillators?.stochK ?: 0.0
        val lastRsi = analyzed.detailResponse.candles.last().rsi14 ?: 0.0
        assertTrue("Expected StochK >= 80, got $lastStochK (RSI=$lastRsi)", lastStochK >= 80.0)
        assertNotEquals("LAYAK", analyzed.screenerItem.verdict)
        assertTrue(
            "Expected Stochastic overbought warning, got ${analyzed.detailResponse.cek?.warnings}",
            analyzed.detailResponse.cek?.warnings.orEmpty().any {
                it.contains("Stochastic jenuh beli (%K >= 80)", ignoreCase = true)
            }
        )

        // Explicit RSI 68 + STOCH 100 payload in GeminiStockAnalyzer guardrails & on-device synthesis
        val detailRsi68Stoch100 = StockDetailResponse(
            ticker = "TLKM",
            isSyariah = true,
            board = "Utama",
            price = 3000.0,
            powerScore = PowerScoreDto(pct = 82, rating = "KUAT", vetoCapped = false),
            multiTimeframe = MultiTimeframeDto(weeklyTrend = "BULLISH", dailyTrend = "BULLISH", alignment = "BULLISH_ALIGNED"),
            levels = LevelsDto(entryPullbackMa20 = 2980.0, sl1xAtr = 2850.0, tp1 = 3350.0, netRiskRewardRatio = 2.1),
            oscillators = ProOscillatorsDto(stochK = 100.0, stochD = 96.0, stochZone = "OVERBOUGHT"),
            candles = listOf(CandleDto("2026-12-01", 2960.0, 3000.0, 2950.0, 3000.0, 15_000_000L, rsi14 = 68.0, stochK = 100.0))
        )
        val regime = RegimeResponse(status = "RISK_ON", exposureScale = 1.0)
        val settings = UserSettings(syariahOnlyDefault = true, tradingProfile = TradingProfile.SWING)

        val guarded = analyzer.applyStrictGuardrails(sampleBuyDecision("TLKM"), detailRsi68Stoch100, regime, settings)
        assertTrue(guarded.guardrailApplied)
        assertEquals(AiVerdict.HOLD, guarded.verdict)
        assertEquals(0, guarded.recommendedLots)
        assertTrue(
            "Expected Stochastic %K >= 80 guardrail reason, got ${guarded.guardrailReason}",
            guarded.guardrailReason.orEmpty().contains("Pengaman Overbought: Stochastic %K >= 80")
        )

        val onDevice = analyzer.synthesizeOnDeviceStockDecision(detailRsi68Stoch100, regime, emptyList(), settings)
        assertEquals(AiVerdict.HOLD, onDevice.verdict)
        assertEquals(0, onDevice.recommendedLots)

        // SevenLayerProEngine notFomo tightens RSI gate to < 70.0
        val reportRsi71 = SevenLayerProEngine.buildSevenLayerReport(
            detail = detailRsi68Stoch100.copy(
                candles = listOf(CandleDto("2026-12-01", 2960.0, 3000.0, 2950.0, 3000.0, 15_000_000L, rsi14 = 71.0))
            ),
            bars = bars,
            regime = regime,
            newsSummary = IndonesianNewsNlpEngine.analyzeBatch(emptyList())
        )
        assertFalse(reportRsi71.fiveSecondCheck.items[1].passed)
    }

    @Test
    fun `corporate action tag RUPS detects RUPSLB ganti direksi and applies non-veto warning penalty`() {
        val tags = IndonesianNewsNlpEngine.detectCorporateActions("RUPSLB ganti direksi")
        assertTrue("Expected CorporateActionTag.RUPS, got $tags", tags.contains(CorporateActionTag.RUPS))
        assertTrue(CorporateActionTag.RUPS.isWarning)

        val now = 1_760_000_000_000L
        val newsSummary = IndonesianNewsNlpEngine.analyzeBatch(
            listOf(RawNewsArticle("Emiten gelar RUPSLB ganti direksi pekan depan", "Kontan", "", now)),
            now
        )
        assertTrue(newsSummary.corporateActionTags.contains(CorporateActionTag.RUPS))

        val bars = (0 until 40).map { d ->
            val close = 2000.0 + d * 5.0
            RawBar("2026-08-${(d % 28) + 1}", close - 5.0, close + 10.0, close - 10.0, close, 3_000_000L)
        }
        val detail = StockDetailResponse(
            ticker = "TLKM",
            name = "Telkom Indonesia Tbk",
            sector = "Infrastruktur",
            board = "Utama",
            isSyariah = true,
            price = 2195.0,
            powerScore = PowerScoreDto(pct = 72, rating = "KUAT"),
            pillarScores = PillarScoresDto(72, 68, 66, 70, 72),
            levels = LevelsDto(sl1xAtr = 2050.0, tp1 = 2480.0, tp2 = 2640.0, netRiskRewardRatio = 1.9),
            fundamental = FundamentalDto(per = 12.0, pbv = 2.0, roePct = 18.0, derRatio = 0.7, scorePct = 74)
        )
        val report = SevenLayerProEngine.buildSevenLayerReport(
            detail = detail,
            bars = bars,
            regime = RegimeResponse(status = "RISK_ON", label = "Risk-On"),
            newsSummary = newsSummary
        )
        assertTrue("RUPS must NOT add a hard VETO", report.powerScore3Pin.hardVetoes.isEmpty())
        assertEquals((newsSummary.newsPinScore - 10).coerceIn(0, 100), report.powerScore3Pin.newsPin)
        val newsPart = report.sixPartChecklist.first { it.partNumber == 5 }
        assertEquals("PERHATIAN", newsPart.status)
        assertTrue(newsPart.summary.contains("Peringatan Katalis: Agenda RUPS/RUPSLB terdeteksi di berita"))
    }

    @Test
    fun `buildBuyPackage caps each position weight at 25 percent`() {
        val candidates = listOf(
            ScreenerItemDto(ticker = "TLKM", sector = "Infrastructure", price = 3000.0, powerScore = 86, entryPrice = 3000.0, stopLoss = 2850.0, takeProfit1 = 3350.0, vetoCapped = false),
            ScreenerItemDto(ticker = "ASII", sector = "Industrials", price = 5000.0, powerScore = 82, entryPrice = 5000.0, stopLoss = 4750.0, takeProfit1 = 5550.0, vetoCapped = false),
            ScreenerItemDto(ticker = "ICBP", sector = "Consumer Non-Cyclicals", price = 10000.0, powerScore = 79, entryPrice = 10000.0, stopLoss = 9500.0, takeProfit1 = 11200.0, vetoCapped = false),
            ScreenerItemDto(ticker = "ADRO", sector = "Energy", price = 2500.0, powerScore = 76, entryPrice = 2500.0, stopLoss = 2300.0, takeProfit1 = 2900.0, vetoCapped = false)
        )
        val regime = RegimeResponse(status = "RISK_ON", exposureScale = 1.0)

        val twoStockPkg = SevenLayerProEngine.buildBuyPackage(candidates.take(2), 100_000_000.0, regime, maxStocks = 4)
        assertEquals(2, twoStockPkg.size)
        twoStockPkg.forEach { alloc ->
            assertTrue("Expected weight <= 25% for ${alloc.ticker}, got ${alloc.targetWeightPct}%", alloc.targetWeightPct <= 25.001)
        }

        val fourStockPkg = SevenLayerProEngine.buildBuyPackage(candidates, 100_000_000.0, regime, maxStocks = 4)
        assertEquals(4, fourStockPkg.size)
        fourStockPkg.forEach { alloc ->
            assertTrue("Expected weight <= 25% for ${alloc.ticker}, got ${alloc.targetWeightPct}%", alloc.targetWeightPct <= 25.001)
        }
    }
}
