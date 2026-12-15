package com.example

import com.example.data.local.BacktestRunEntity
import com.example.data.local.BacktestTradeEntity
import com.example.data.local.TradingProfile
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.YahooChartResponse
import com.example.domain.IdxSyariahUniverse
import com.example.data.remote.RegimeResponse
import com.example.data.repository.StockRepository
import com.example.domain.LocalAnalyticsEngine
import com.example.domain.RawBar
import com.example.domain.TacticalCandidateEvaluator
import com.example.ui.viewmodel.BacktestViewModel
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAnalyticsEngineTest {

    @Test
    fun `yahoo chart json with null bars sanitizes without dropping arrays out of sync`() {
        val json = """
            {
              "chart": {
                "result": [
                  {
                    "meta": { "symbol": "BRIS.JK", "shortName": "Bank Syariah Indonesia" },
                    "timestamp": [1732492800, 1732579200, 1732665600],
                    "indicators": {
                      "quote": [
                        {
                          "open": [1150.0, null, 1175.0],
                          "high": [1180.0, null, 1190.0],
                          "low": [1140.0, null, 1160.0],
                          "close": [1170.0, null, 1185.0],
                          "volume": [10000000, null, 25000000]
                        }
                      ]
                    }
                  }
                ]
              }
            }
        """.trimIndent()

        val adapter = DynamicServerClient.moshi.adapter(YahooChartResponse::class.java)
        val parsed = adapter.fromJson(json)
        assertNotNull(parsed)
        val r = parsed!!.chart!!.result!!.first()
        val q = r.indicators!!.quote!!.first()
        val bars = LocalAnalyticsEngine.sanitizeYahooSeries(
            timestampsSec = r.timestamp,
            opens = q.open,
            highs = q.high,
            lows = q.low,
            closes = q.close,
            volumes = q.volume
        )
        assertEquals(2, bars.size)
        assertTrue(bars[0].timestamp < bars[1].timestamp)
        assertEquals(1185.0, bars[1].close, 0.01)
    }

    @Test
    fun `ihsg regime detects defensive when sma50 below sma200`() {
        // Build 220 bars trending downwards so SMA50 < SMA200
        val downtrendBars = (0 until 220).map { i ->
            val price = 7500.0 - (i * 8.0)
            RawBar(
                timestamp = String.format("2026-%02d-%02d", (i / 28) + 1, (i % 28) + 1),
                open = price + 10,
                high = price + 20,
                low = price - 20,
                close = price,
                volume = 1_000_000_000L
            )
        }
        val regime = LocalAnalyticsEngine.analyzeRegime(downtrendBars)
        assertEquals("BEARISH", regime.status)
        assertEquals(0.35, regime.exposureScale ?: 0.0, 0.01)
        assertTrue((regime.gapPct ?: 0.0) < 0.0)
    }

    @Test
    fun `ihsg regime detects risk_on when uptrend and low volatility`() {
        val uptrendBars = (0 until 220).map { i ->
            val price = 6200.0 + (i * 4.0)
            RawBar(
                timestamp = String.format("2026-%02d-%02d", (i / 28) + 1, (i % 28) + 1),
                open = price - 5,
                high = price + 10,
                low = price - 10,
                close = price,
                volume = 1_000_000_000L
            )
        }
        val regime = LocalAnalyticsEngine.analyzeRegime(uptrendBars)
        assertEquals("BULLISH", regime.status)
        assertEquals(1.0, regime.exposureScale ?: 0.0, 0.01)
    }

    @Test
    fun `stock analysis triggers falling knife veto and computes poc60d and bei levels`() {
        val ihsg = (0 until 220).map { i ->
            RawBar("2026-01-${(i % 28) + 1}", 7000.0, 7020.0, 6980.0, 7000.0 + i * 2.0, 10_000_000L)
        }
        val fallingBars = (0 until 220).map { i ->
            val price = 2500.0 - (i * 6.0)
            RawBar(
                timestamp = String.format("2026-%02d-%02d", (i / 28) + 1, (i % 28) + 1),
                open = price + 10,
                high = price + 20,
                low = price - 20,
                close = price,
                volume = 5_000_000L
            )
        }

        val analyzed = LocalAnalyticsEngine.analyzeStock(
            ticker = "TEST",
            name = "Test Syariah Tbk.",
            sector = "Healthcare",
            board = "Utama",
            isSyariah = true,
            bars = fallingBars,
            ihsgBars = ihsg,
            regimeStatus = "RISK_ON",
            nowMillis = 0L
        )
        assertTrue(analyzed.screenerItem.vetoCapped)
        assertTrue(analyzed.screenerItem.vetoReasons.any { it.contains("Falling Knife") })
        assertTrue((analyzed.screenerItem.powerScore ?: 100) <= 59)
        assertTrue(analyzed.screenerItem.verdict == "WAIT" || analyzed.screenerItem.verdict == "AVOID")
        assertNotNull(analyzed.detailResponse.levels?.poc60d)
        assertNotNull(analyzed.detailResponse.levels?.entryPullbackMa20)
        assertNotNull(analyzed.detailResponse.levels?.sl1xAtr)
        assertNotNull(analyzed.detailResponse.levels?.tp1)
        assertEquals(220, analyzed.detailResponse.candles.size)
    }

    @Test
    fun `detectIsIntradayBar distinguishes before and after 16_15 WIB on weekday`() {
        val tz = TimeZone.getTimeZone("Asia/Jakarta")
        val cal = Calendar.getInstance(tz).apply {
            set(2026, Calendar.NOVEMBER, 26, 11, 30, 0) // Thursday 11:30 WIB
        }
        assertTrue(LocalAnalyticsEngine.detectIsIntradayBar("2026-11-26", cal.timeInMillis))

        cal.set(Calendar.HOUR_OF_DAY, 16)
        cal.set(Calendar.MINUTE, 20) // Thursday 16:20 WIB (after settlement buffer)
        assertFalse(LocalAnalyticsEngine.detectIsIntradayBar("2026-11-26", cal.timeInMillis))
        assertFalse(LocalAnalyticsEngine.detectIsIntradayBar("2026-11-25", cal.timeInMillis))
    }

    @Test
    fun `idx syariah universe classifies syariah and non syariah accurately`() {
        assertTrue(IdxSyariahUniverse.liquidSyariahStocks.size >= 55)
        assertTrue(IdxSyariahUniverse.isKnownSyariah("BRIS"))
        assertTrue(IdxSyariahUniverse.isKnownSyariah("KLBF.JK"))
        assertFalse(IdxSyariahUniverse.isKnownSyariah("BBCA"))
        assertFalse(IdxSyariahUniverse.isKnownSyariah("UNKNOWN"))
    }

    @Test
    fun `pro technical indicators compute bollinger adx14 stochastic obv vwap and cmf accurately`() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta")).apply {
            set(2026, Calendar.JANUARY, 5, 12, 0, 0)
        }
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
        val bars = mutableListOf<RawBar>()
        for (i in 0 until 90) {
            val base = 1000.0 + i * 12.0 + kotlin.math.sin(i * 0.4) * 15.0
            bars.add(
                RawBar(
                    timestamp = sdf.format(cal.time),
                    open = base - 5.0,
                    high = base + 14.0,
                    low = base - 8.0,
                    close = base + 8.0,
                    volume = if (i == 89) 25_000_000L else 10_000_000L
                )
            )
            cal.add(Calendar.DAY_OF_MONTH, 1)
            while (cal.get(Calendar.DAY_OF_WEEK) in listOf(Calendar.SATURDAY, Calendar.SUNDAY)) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
            }
        }

        val closes = bars.map { it.close }
        val bb = LocalAnalyticsEngine.computeBollingerBands(closes, 20, 2.0)
        assertNotNull(bb.upper.last())
        assertTrue(bb.upper.last()!! > bb.middle.last()!!)
        assertTrue(bb.middle.last()!! > bb.lower.last()!!)

        val adx = LocalAnalyticsEngine.computeAdx14(bars, 14)
        assertNotNull(adx.adx.last())
        assertTrue(adx.adx.last()!! > 20.0)
        assertTrue(adx.plusDi.last()!! > adx.minusDi.last()!!)

        val stoch = LocalAnalyticsEngine.computeStochastic(bars, 14, 3, 3)
        assertNotNull(stoch.k.last())
        assertNotNull(stoch.d.last())
        assertTrue(stoch.k.last()!! in 0.0..100.0)
        assertTrue(stoch.d.last()!! in 0.0..100.0)

        val obv = LocalAnalyticsEngine.computeObv(bars)
        assertEquals(bars.size, obv.size)
        assertTrue(obv.last() > obv.first())

        val vwap20 = LocalAnalyticsEngine.computeRollingVwap(bars, 20)
        val vwap60 = LocalAnalyticsEngine.computeRollingVwap(bars, 60)
        val cmf20 = LocalAnalyticsEngine.computeCmf(bars, 20)
        val bandarmologi = LocalAnalyticsEngine.analyzeBandarmologiProxy(bars, vwap20, vwap60, cmf20, obv)
        assertEquals("AKUMULASI", bandarmologi.phase)
        assertTrue((bandarmologi.volumeSpikeRatio ?: 0.0) > 2.0)
        assertTrue((bandarmologi.cmf20 ?: 0.0) > 0.0)
    }

    @Test
    fun `resampleWeeklyBars aligns 1W and 1D uptrends and walkForwardBacktest runs with BEI fees`() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta")).apply {
            set(2025, Calendar.JUNE, 2, 12, 0, 0)
        }
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
        val bars = mutableListOf<RawBar>()
        var prevClose = 1500.0
        for (i in 0 until 200) {
            // Uptrend with rhythmic pullbacks so RSI oscillates between ~40 and ~70
            val wave = kotlin.math.sin(i * 0.35) * 130.0
            val closePrice = (1500.0 + i * 4.5 + wave).coerceAtLeast(500.0)
            val openPrice = prevClose
            bars.add(
                RawBar(
                    timestamp = sdf.format(cal.time),
                    open = openPrice,
                    high = maxOf(openPrice, closePrice) + 18.0,
                    low = minOf(openPrice, closePrice) - 14.0,
                    close = closePrice,
                    volume = 12_000_000L
                )
            )
            prevClose = closePrice
            cal.add(Calendar.DAY_OF_MONTH, 1)
            while (cal.get(Calendar.DAY_OF_WEEK) in listOf(Calendar.SATURDAY, Calendar.SUNDAY)) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
            }
        }

        val weekly = LocalAnalyticsEngine.resampleWeeklyBars(bars)
        assertTrue(weekly.size in 36..44)

        val closes = bars.map { it.close }
        val mtf = LocalAnalyticsEngine.analyzeMultiTimeframeAndDivergence(
            dailyBars = bars,
            dailySma20 = LocalAnalyticsEngine.computeSma(closes, 20),
            dailySma50 = LocalAnalyticsEngine.computeSma(closes, 50),
            dailyRsi14 = LocalAnalyticsEngine.computeRsi14(closes, 14)
        )
        assertEquals("BULLISH", mtf.weeklyTrend)

        val backtest = LocalAnalyticsEngine.runWalkForwardBacktest(bars)
        assertEquals(200, backtest.sampleDays)
        assertTrue(backtest.totalTrades > 0)
        assertNotNull(backtest.winRatePct)
        assertTrue((backtest.maxDrawdownPct ?: -1.0) >= 0.0)
    }

    @Test
    fun `detectRsiDivergence identifies bullish divergence when price makes lower low but rsi makes higher low`() {
        val bars = mutableListOf<RawBar>()
        // Create 35 baseline bars around 2000, then drop sharply to 1500 (low 1), bounce to 1800,
        // then drift slightly to 1470 (lower low 2) with mild selling so RSI stays higher.
        val closes = listOf(
            2000.0, 2005.0, 1998.0, 2002.0, 2000.0, 1995.0, 2000.0, 2004.0, 1999.0, 2001.0,
            2000.0, 1998.0, 2002.0, 2000.0, 1996.0, 1990.0, 1940.0, 1860.0, 1740.0, 1620.0,
            1510.0, 1600.0, 1680.0, 1740.0, 1780.0, 1730.0, 1670.0, 1600.0, 1550.0, 1515.0,
            1480.0, 1525.0, 1560.0
        )
        closes.forEachIndexed { i, c ->
            val low = if (i == 20) 1500.0 else if (i == 30) 1470.0 else c - 15.0
            bars.add(
                RawBar(
                    timestamp = String.format("2026-03-%02d", (i % 28) + 1),
                    open = c,
                    high = c + 15.0,
                    low = low,
                    close = c,
                    volume = 5_000_000L
                )
            )
        }
        val rsi = LocalAnalyticsEngine.computeRsi14(bars.map { it.close }, 14)
        val (div, note) = LocalAnalyticsEngine.detectRsiDivergence(bars, rsi, lookback = 35)
        assertEquals("BULLISH_DIVERGENCE", div)
        assertNotNull(note)
    }

    @Test
    fun `analyzeStock populates five pillar scores multi profile differences chandelier stop and weekly chart candles`() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta")).apply {
            set(2025, Calendar.JUNE, 2, 12, 0, 0)
        }
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
        val stockBars = mutableListOf<RawBar>()
        val ihsgBars = mutableListOf<RawBar>()
        var prevClose = 1200.0
        for (i in 0 until 210) {
            val wave = kotlin.math.sin(i * 0.3) * 40.0
            val closePrice = (1200.0 + i * 3.5 + wave).coerceAtLeast(600.0)
            val openPrice = prevClose
            val dateStr = sdf.format(cal.time)
            stockBars.add(
                RawBar(
                    timestamp = dateStr,
                    open = openPrice,
                    high = maxOf(openPrice, closePrice) + 15.0,
                    low = minOf(openPrice, closePrice) - 10.0,
                    close = closePrice,
                    volume = 18_000_000L
                )
            )
            ihsgBars.add(
                RawBar(
                    timestamp = dateStr,
                    open = 7000.0 + i * 1.5,
                    high = 7020.0 + i * 1.5,
                    low = 6980.0 + i * 1.5,
                    close = 7005.0 + i * 1.5,
                    volume = 1_000_000_000L
                )
            )
            prevClose = closePrice
            cal.add(Calendar.DAY_OF_MONTH, 1)
            while (cal.get(Calendar.DAY_OF_WEEK) in listOf(Calendar.SATURDAY, Calendar.SUNDAY)) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
            }
        }

        val defensive = LocalAnalyticsEngine.analyzeStock(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk.",
            sector = "Keuangan Syariah",
            board = "Utama",
            isSyariah = true,
            bars = stockBars,
            ihsgBars = ihsgBars,
            regimeStatus = "RISK_ON",
            tradingProfile = TradingProfile.DEFENSIVE,
            nowMillis = 0L
        )
        val aggressive = LocalAnalyticsEngine.analyzeStock(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk.",
            sector = "Keuangan Syariah",
            board = "Utama",
            isSyariah = true,
            bars = stockBars,
            ihsgBars = ihsgBars,
            regimeStatus = "RISK_ON",
            tradingProfile = TradingProfile.AGGRESSIVE,
            nowMillis = 0L
        )

        val pillars = defensive.detailResponse.pillarScores
        assertNotNull(pillars)
        assertTrue(pillars!!.trendMtf in 0..100)
        assertTrue(pillars.momentum in 0..100)
        assertTrue(pillars.bandarmologi in 0..100)
        assertTrue(pillars.fundamental in 0..100)
        assertTrue(pillars.riskReward in 0..100)
        assertEquals(TradingProfile.DEFENSIVE.name, pillars.profileName)
        assertEquals(TradingProfile.AGGRESSIVE.name, aggressive.detailResponse.pillarScores?.profileName)

        assertNotNull(defensive.detailResponse.fiftyTwoWeekHigh)
        assertNotNull(defensive.detailResponse.fiftyTwoWeekLow)
        assertNotNull(defensive.detailResponse.levels?.trailingStopChandelier)
        assertNotNull(defensive.detailResponse.levels?.netRiskRewardRatio)
        assertEquals(15.0, defensive.detailResponse.levels?.arbLimitPct ?: 0.0, 0.01)
        assertNotNull(defensive.detailResponse.backtest?.expectancyPct)

        val weeklyCandles = LocalAnalyticsEngine.buildWeeklyChartCandles(stockBars)
        assertTrue(weeklyCandles.size in 38..46)
        assertTrue((weeklyCandles.last().close ?: 0.0) > 0.0)
    }

    @Test
    fun `detectCandlePattern identifies bullish engulfing and breakout volume`() {
        val engulfBars = listOf(
            RawBar("2026-11-24", 1020.0, 1030.0, 1000.0, 1010.0, 5_000_000L),
            RawBar("2026-11-25", 1010.0, 1015.0, 985.0, 990.0, 5_000_000L),
            RawBar("2026-11-26", 988.0, 1030.0, 985.0, 1025.0, 8_000_000L)
        )
        val (pattern1, bias1) = LocalAnalyticsEngine.detectCandlePattern(engulfBars, volRatio = 1.2)
        assertEquals("Bullish Engulfing", pattern1)
        assertEquals("BULLISH", bias1)

        val breakoutBars = (0 until 20).map { i ->
            RawBar(String.format("2026-10-%02d", (i % 28) + 1), 1000.0, 1050.0, 990.0, 1020.0, 5_000_000L)
        } + RawBar("2026-11-26", 1030.0, 1085.0, 1025.0, 1080.0, 12_000_000L)
        val (pattern2, bias2) = LocalAnalyticsEngine.detectCandlePattern(breakoutBars, volRatio = 2.1)
        assertEquals("Breakout Volume", pattern2)
        assertEquals("BULLISH", bias2)
    }

    @Test
    fun `runDetailedWalkForwardBacktest records trade ledger and BacktestViewModel aggregates win rate accurately`() {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta")).apply {
            set(2025, Calendar.MAY, 1, 12, 0, 0)
        }
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
        val bars = mutableListOf<RawBar>()
        var prevClose = 1000.0
        for (i in 0 until 200) {
            val wave = kotlin.math.sin(i * 0.35) * 90.0
            val closePrice = (1000.0 + i * 4.0 + wave).coerceAtLeast(500.0)
            bars.add(
                RawBar(
                    timestamp = sdf.format(cal.time),
                    open = prevClose,
                    high = maxOf(prevClose, closePrice) + 16.0,
                    low = minOf(prevClose, closePrice) - 12.0,
                    close = closePrice,
                    volume = if (i % 7 == 0) 20_000_000L else 10_000_000L
                )
            )
            prevClose = closePrice
            cal.add(Calendar.DAY_OF_MONTH, 1)
            while (cal.get(Calendar.DAY_OF_WEEK) in listOf(Calendar.SATURDAY, Calendar.SUNDAY)) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
            }
        }

        val simSwing = LocalAnalyticsEngine.runDetailedWalkForwardBacktest(bars, TradingProfile.SWING)
        assertEquals(simSwing.summary.totalTrades, simSwing.trades.size)
        assertTrue(simSwing.trades.isNotEmpty())
        assertTrue(simSwing.trades.all { it.holdingDays >= 1 && it.exitReason in listOf("TP1", "SL", "HORIZON") })

        val sampleRuns = listOf(
            BacktestRunEntity(
                runId = "run1",
                ticker = "BRIS",
                strategyProfile = TradingProfile.SWING.name,
                sampleDays = 200,
                totalTrades = 4,
                wins = 3,
                losses = 1,
                winRatePct = 75.0,
                profitFactor = 3.0,
                avgReturnNetPct = 2.5,
                cumulativeReturnPct = 10.0,
                maxDrawdownPct = 3.2,
                expectancyPct = 2.5
            )
        )
        val sampleTrades = listOf(
            BacktestTradeEntity(1, "run1", "BRIS", "SWING", "2026-01-05", "2026-01-12", 1000.0, 950.0, 1080.0, 1080.0, "TP1", 6, 7.5, true),
            BacktestTradeEntity(2, "run1", "BRIS", "SWING", "2026-01-20", "2026-01-25", 1050.0, 1000.0, 1120.0, 1000.0, "SL", 4, -5.0, false),
            BacktestTradeEntity(3, "run1", "BRIS", "SWING", "2026-02-02", "2026-02-10", 1100.0, 1040.0, 1180.0, 1180.0, "TP1", 7, 6.8, true),
            BacktestTradeEntity(4, "run1", "BRIS", "SWING", "2026-02-18", "2026-03-04", 1150.0, 1090.0, 1230.0, 1170.0, "HORIZON", 11, 1.3, true)
        )

        val metrics = BacktestViewModel.computeStrategyMetrics(sampleRuns, sampleTrades)
        assertEquals(1, metrics.totalRuns)
        assertEquals(4, metrics.totalTrades)
        assertEquals(3, metrics.wins)
        assertEquals(1, metrics.losses)
        assertEquals(75.0, metrics.winRatePct, 0.01)
        assertEquals(2, metrics.tp1HitCount)
        assertEquals(1, metrics.slHitCount)
        assertEquals(1, metrics.horizonExitCount)
        assertTrue(metrics.profitFactor > 3.0)
        assertEquals(7.5, metrics.bestTradePct ?: 0.0, 0.01)
        assertEquals(-5.0, metrics.worstTradePct ?: 0.0, 0.01)
        assertEquals(7.0, metrics.avgHoldingDays, 0.01)
    }

    @Test
    fun `computeSma recovers cleanly after NaN exits window and empty bars are guarded`() {
        val values = listOf(10.0, 20.0, Double.NaN, 40.0, 50.0, 60.0)
        val sma3 = LocalAnalyticsEngine.computeSma(values, 3)
        assertEquals(null, sma3[0])
        assertEquals(null, sma3[1])
        assertEquals(null, sma3[2])
        assertEquals(null, sma3[3])
        assertEquals(null, sma3[4])
        assertEquals(50.0, sma3[5] ?: 0.0, 1e-6)

        val emptyAnalysis = LocalAnalyticsEngine.analyzeStock(
            ticker = "BBCA",
            name = "BCA",
            sector = "Financials",
            board = "Utama",
            isSyariah = false,
            bars = emptyList(),
            ihsgBars = emptyList(),
            regimeStatus = "RISK_ON"
        )
        assertEquals("WAIT", emptyAnalysis.screenerItem.verdict)
        assertEquals(0, emptyAnalysis.screenerItem.rawPower)
        assertEquals(0, emptyAnalysis.detailResponse.powerScore?.rawPower)
        assertTrue(emptyAnalysis.detailResponse.candles.isEmpty())
    }

    @Test
    fun `analyzeStock populates rawPower and emits TacticalCandidateEvaluator compatible regime veto`() {
        val regimeVetoDef = LocalAnalyticsEngine.buildRegimeVetoReason("DEFENSIVE")
        val regimeVetoBear = LocalAnalyticsEngine.buildRegimeVetoReason("BEARISH")
        assertTrue(TacticalCandidateEvaluator.isRegimeVetoReason(regimeVetoDef))
        assertTrue(TacticalCandidateEvaluator.isRegimeVetoReason(regimeVetoBear))

        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Jakarta")).apply {
            set(2025, Calendar.JUNE, 2, 12, 0, 0)
        }
        val sdf = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
        val stockBars = mutableListOf<RawBar>()
        val ihsgBars = mutableListOf<RawBar>()
        var prevClose = 1200.0
        for (i in 0 until 210) {
            val wave = kotlin.math.sin(i * 0.3) * 40.0
            val closePrice = (1200.0 + i * 3.5 + wave).coerceAtLeast(600.0)
            val dateStr = sdf.format(cal.time)
            stockBars.add(
                RawBar(
                    timestamp = dateStr,
                    open = prevClose,
                    high = maxOf(prevClose, closePrice) + 15.0,
                    low = minOf(prevClose, closePrice) - 10.0,
                    close = closePrice,
                    volume = 18_000_000L
                )
            )
            ihsgBars.add(
                RawBar(
                    timestamp = dateStr,
                    open = 7400.0 - i * 2.0,
                    high = 7420.0 - i * 2.0,
                    low = 7380.0 - i * 2.0,
                    close = 7395.0 - i * 2.0,
                    volume = 1_000_000_000L
                )
            )
            prevClose = closePrice
            cal.add(Calendar.DAY_OF_MONTH, 1)
            while (cal.get(Calendar.DAY_OF_WEEK) in listOf(Calendar.SATURDAY, Calendar.SUNDAY)) {
                cal.add(Calendar.DAY_OF_MONTH, 1)
            }
        }

        val riskOn = LocalAnalyticsEngine.analyzeStock(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk.",
            sector = "Keuangan Syariah",
            board = "Utama",
            isSyariah = true,
            bars = stockBars,
            ihsgBars = ihsgBars,
            regimeStatus = "RISK_ON",
            tradingProfile = TradingProfile.DEFENSIVE,
            nowMillis = 0L
        )
        assertNotNull(riskOn.screenerItem.rawPower)
        assertEquals(riskOn.screenerItem.rawPower, riskOn.detailResponse.powerScore?.rawPower)

        val defensive = LocalAnalyticsEngine.analyzeStock(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk.",
            sector = "Keuangan Syariah",
            board = "Utama",
            isSyariah = true,
            bars = stockBars,
            ihsgBars = ihsgBars,
            regimeStatus = "DEFENSIVE",
            tradingProfile = TradingProfile.DEFENSIVE,
            nowMillis = 0L
        )
        assertNotNull(defensive.screenerItem.rawPower)
        assertEquals(defensive.screenerItem.rawPower, defensive.detailResponse.powerScore?.rawPower)
        if (riskOn.screenerItem.verdict == "LAYAK" && defensive.screenerItem.verdict != "LAYAK") {
            assertTrue(defensive.screenerItem.vetoReasons.any { TacticalCandidateEvaluator.isRegimeVetoReason(it) })
        }

        // Verify standalone regime-vetoed item integrates cleanly with TacticalCandidateEvaluator
        val tacticalItem = defensive.screenerItem.copy(
            verdict = "TUNGGU",
            powerScore = 59,
            rawPower = 74,
            vetoCapped = true,
            vetoReasons = listOf(regimeVetoDef),
            rsIhsg20d = 6.5
        )
        val summary = TacticalCandidateEvaluator.evaluate(
            items = listOf(tacticalItem),
            regime = RegimeResponse(status = "DEFENSIVE", label = "Defensif", exposureScale = 0.4),
            screenerRegime = "DEFENSIVE"
        )
        assertTrue(summary.isRiskOffRegime)
        assertEquals(1, summary.candidates.size)
        assertEquals(74, summary.candidates.first().effectiveRawPower)

        // Verify exposed StockRepository cache key helpers for batched detail-cache lookup
        val prefix = StockRepository.serverCachePrefix("https://api.example.com/")
        assertTrue(prefix.isNotBlank())
        assertEquals(
            "server_${prefix}_BRIS_1y_1d",
            StockRepository.detailCacheKey(ticker = "bris.jk", isServerMode = true, baseUrl = "https://api.example.com/")
        )
        assertEquals(
            "standalone_BRIS_1y_1d_SWING_syariah",
            StockRepository.detailCacheKey(
                ticker = "BRIS",
                isServerMode = false,
                tradingProfileName = TradingProfile.SWING.name,
                syariahOnly = true
            )
        )
    }
}
