package com.example

import com.example.data.remote.FundamentalDto
import com.example.data.remote.RegimeResponse
import com.example.domain.BeiPricing
import com.example.domain.BeiRoundingMode
import com.example.domain.LocalAnalyticsEngine
import com.example.domain.RawBar
import com.example.domain.TacticalCandidateEvaluator
import com.example.ui.components.formatRegimeStatusLabel
import com.example.ui.components.formatVerdictLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class LiveEvalV11ParityTest {

    private fun weekdayDates(count: Int): List<String> = (0 until count).map { i ->
        val month = ((i / 20) % 12) + 1
        val day = (i % 20) + 1
        val year = 2025 + (i / 240)
        String.format("%04d-%02d-%02d", year, month, day)
    }

    @Test
    fun `stage 1 ihsg regime classifies BULLISH NEUTRAL BEARISH and applies Vol20 exposure cut`() {
        val dates = weekdayDates(220)

        // 1. BULLISH (Close > SMA50 > SMA200, low Vol20) -> 1.0
        val bullishBars = dates.mapIndexed { i, d ->
            val c = 6400.0 + i * 4.0
            RawBar(d, c - 4.0, c + 8.0, c - 8.0, c, 1_000_000_000L)
        }
        val bull = LocalAnalyticsEngine.analyzeRegime(bullishBars)
        assertEquals("BULLISH", bull.status)
        assertEquals(1.0, bull.exposureScale ?: 0.0, 1e-6)
        assertEquals("Pasar Aman", bull.label)

        // 2. BEARISH (Close < SMA50 < SMA200, low Vol20) -> 0.35
        val bearishBars = dates.mapIndexed { i, d ->
            val c = 7600.0 - i * 6.0
            RawBar(d, c + 4.0, c + 8.0, c - 8.0, c, 1_000_000_000L)
        }
        val bear = LocalAnalyticsEngine.analyzeRegime(bearishBars)
        assertEquals("BEARISH", bear.status)
        assertEquals(0.35, bear.exposureScale ?: 0.0, 1e-6)
        assertEquals("Pasar Turun", bear.label)

        // 3. NEUTRAL (transition: Close > SMA50 while SMA50 < SMA200) -> 0.65
        val neutralBars = dates.mapIndexed { i, d ->
            val c = if (i < 190) 7500.0 - i * 4.0 else 6740.0 + (i - 190) * 14.0
            RawBar(d, c - 4.0, c + 8.0, c - 8.0, c, 1_000_000_000L)
        }
        val neut = LocalAnalyticsEngine.analyzeRegime(neutralBars)
        assertEquals("NEUTRAL", neut.status)
        assertEquals(0.65, neut.exposureScale ?: 0.0, 1e-6)
        assertEquals("Hati-hati", neut.label)

        // 4. High volatility (Vol20 > 25%) cuts BEARISH exposure 0.35 * 0.75 = 0.2625 -> min 0.25
        val volatileBearBars = dates.mapIndexed { i, d ->
            val base = 7600.0 - i * 6.0
            val swing = if (i >= 195) (if (i % 2 == 0) 240.0 else -240.0) else 0.0
            val c = base + swing
            RawBar(d, c, c + 50.0, c - 50.0, c, 1_000_000_000L)
        }
        val volBear = LocalAnalyticsEngine.analyzeRegime(volatileBearBars)
        assertEquals("BEARISH", volBear.status)
        assertTrue("Expected Vol20 > 25%, got ${volBear.vol20Pct}", (volBear.vol20Pct ?: 0.0) > 25.0)
        assertEquals(0.26, volBear.exposureScale ?: 0.0, 0.01)
    }

    @Test
    fun `stage 2 computes exact BEI tick levels and Net RR with 0_40 percent all in fee`() {
        val dates = weekdayDates(220)
        val ihsg = dates.mapIndexed { i, d ->
            val c = 6800.0 + i * 2.0
            RawBar(d, c - 3.0, c + 6.0, c - 6.0, c, 1_000_000_000L)
        }
        // Gentle uptrend with mild pullback on the last bar so C <= SMA20
        val stockBars = dates.mapIndexed { i, d ->
            val base = 2000.0 + i * 3.0
            val pullback = if (i == dates.lastIndex) -15.0 else if (i % 5 == 0) -10.0 else 0.0
            val c = base + pullback
            RawBar(d, c - 10.0, c + 30.0, c - 30.0, c, 8_000_000L)
        }

        val result = LocalAnalyticsEngine.analyzeStock(
            ticker = "TLKM",
            name = "Telkom Indonesia Tbk.",
            sector = "Infrastruktur",
            board = "Utama",
            isSyariah = true,
            bars = stockBars,
            ihsgBars = ihsg,
            regimeStatus = "BULLISH",
            nowMillis = 0L
        )
        val levels = result.detailResponse.levels!!
        val lastClose = stockBars.last().close
        val sma20 = LocalAnalyticsEngine.computeSma(stockBars.map { it.close }, 20).last()!!
        val atr14 = LocalAnalyticsEngine.computeAtr14(stockBars).last()!!

        val expectedEntry = BeiPricing.roundToBeiFraction(min(lastClose, sma20), BeiRoundingMode.NEAREST)
        val expectedSl = BeiPricing.roundToBeiFraction(max(expectedEntry - 1.5 * atr14, 1.0), BeiRoundingMode.FLOOR)
        val expectedRisk = max(expectedEntry - expectedSl, 1.0)
        val expectedTp1 = BeiPricing.roundToBeiFraction(expectedEntry + 2.0 * expectedRisk, BeiRoundingMode.NEAREST)
        val expectedTp2 = BeiPricing.roundToBeiFraction(expectedEntry + 3.2 * expectedRisk, BeiRoundingMode.NEAREST)
        val expectedBep = BeiPricing.roundToBeiFraction(expectedEntry * 1.005, BeiRoundingMode.NEAREST)

        val fee = lastClose * 0.004
        val expectedNetRr = Math.round(((expectedTp1 - lastClose - fee) / (lastClose - expectedSl + fee)) * 100.0) / 100.0

        assertEquals(expectedEntry, levels.entryPullbackMa20 ?: 0.0, 0.01)
        assertEquals(expectedSl, levels.sl1xAtr ?: 0.0, 0.01)
        assertEquals(expectedTp1, levels.tp1 ?: 0.0, 0.01)
        assertEquals(expectedTp2, levels.tp2 ?: 0.0, 0.01)
        assertEquals(expectedBep, levels.bepAfterTp1 ?: 0.0, 0.01)
        assertEquals(expectedNetRr, levels.netRiskRewardRatio ?: -1.0, 0.02)
    }

    @Test
    fun `stage 3 reweights 4 technical pillars by 0_85 without fundamentals and includes 15 pct fundamental when present`() {
        val dates = weekdayDates(220)
        val ihsg = dates.mapIndexed { i, d ->
            val c = 6800.0 + i * 2.0
            RawBar(d, c - 3.0, c + 6.0, c - 6.0, c, 1_000_000_000L)
        }
        val stockBars = dates.mapIndexed { i, d ->
            val base = 3000.0 + i * 2.5 + if (i % 3 == 0) -15.0 else 5.0
            RawBar(d, base - 15.0, base + 25.0, base - 25.0, base, 10_000_000L)
        }

        val withoutFund = LocalAnalyticsEngine.analyzeStock(
            ticker = "ASII",
            name = "Astra International Tbk.",
            sector = "Industrials",
            board = "Utama",
            isSyariah = true,
            bars = stockBars,
            ihsgBars = ihsg,
            regimeStatus = "BULLISH",
            fundamental = null,
            nowMillis = 0L
        )
        val pNoFund = withoutFund.detailResponse.pillarScores!!
        val expectedRawNoFund = Math.round(
            (0.25 * pNoFund.trendMtf + 0.20 * pNoFund.momentum + 0.20 * pNoFund.bandarmologi + 0.20 * pNoFund.riskReward) / 0.85
        ).toInt()
        assertEquals(expectedRawNoFund, withoutFund.screenerItem.rawPower)

        val strongFund = FundamentalDto(
            roePct = 24.0,       // +18
            per = 10.5,          // +14
            pbv = 1.2,           // +10
            derRatio = 0.5,      // +8
            dividendYieldPct = 6.0 // +10 -> 50 + 60 = 100 (capped)
        )
        val withFund = LocalAnalyticsEngine.analyzeStock(
            ticker = "ASII",
            name = "Astra International Tbk.",
            sector = "Industrials",
            board = "Utama",
            isSyariah = true,
            bars = stockBars,
            ihsgBars = ihsg,
            regimeStatus = "BULLISH",
            fundamental = strongFund,
            nowMillis = 0L
        )
        val pWithFund = withFund.detailResponse.pillarScores!!
        assertEquals(100, pWithFund.fundamental)
        val expectedRawWithFund = Math.round(
            0.25 * pWithFund.trendMtf +
                0.20 * pWithFund.momentum +
                0.20 * pWithFund.bandarmologi +
                0.15 * 100 +
                0.20 * pWithFund.riskReward
        ).toInt()
        assertEquals(expectedRawWithFund, withFund.screenerItem.rawPower)
    }

    @Test
    fun `stage 4 low liquidity veto caps FinalPower at 59 and blocks BUY or ACCUMULATE`() {
        val dates = weekdayDates(220)
        val ihsg = dates.mapIndexed { i, d ->
            val c = 6800.0 + i * 2.0
            RawBar(d, c - 3.0, c + 6.0, c - 6.0, c, 1_000_000_000L)
        }
        // Good uptrend but tiny volume (~Rp 20M/day < Rp 500M/day)
        val illiquidBars = dates.mapIndexed { i, d ->
            val base = 1000.0 + i * 1.5 + if (i % 4 == 0) -10.0 else 4.0
            RawBar(d, base - 5.0, base + 12.0, base - 12.0, base, 15_000L)
        }

        val analyzed = LocalAnalyticsEngine.analyzeStock(
            ticker = "MINI",
            name = "Mini Emiten Tbk.",
            sector = "Basic",
            board = "Pengembangan",
            isSyariah = true,
            bars = illiquidBars,
            ihsgBars = ihsg,
            regimeStatus = "BULLISH",
            nowMillis = 0L
        )
        assertTrue(analyzed.screenerItem.vetoCapped)
        assertTrue((analyzed.screenerItem.powerScore ?: 100) <= 59)
        assertTrue(analyzed.screenerItem.vetoReasons.any { it.contains("Rp500", ignoreCase = true) })
        assertTrue(analyzed.screenerItem.verdict == "WAIT" || analyzed.screenerItem.verdict == "AVOID")

        // Heavy distribution downtrend (closing near low) scores < 45 -> AVOID
        val avoidBars = dates.mapIndexed { i, d ->
            val c = 2500.0 - i * 6.0
            RawBar(d, c + 15.0, c + 20.0, c - 2.0, c, 5_000_000L)
        }
        val avoidRes = LocalAnalyticsEngine.analyzeStock(
            ticker = "DROP",
            name = "Drop Emiten Tbk.",
            sector = "Basic",
            board = "Utama",
            isSyariah = true,
            bars = avoidBars,
            ihsgBars = ihsg,
            regimeStatus = "BULLISH",
            nowMillis = 0L
        )
        assertTrue("Expected FinalPower < 45, got ${avoidRes.screenerItem.powerScore}", (avoidRes.screenerItem.powerScore ?: 100) < 45)
        assertEquals("AVOID", avoidRes.screenerItem.verdict)
    }

    @Test
    fun `stage 5 and stage 6 risk off regime emits tactical candidate and non vetoing triple barrier overlay`() {
        val dates = weekdayDates(220)
        // IHSG falling gently so RS20d of uptrending stock is strongly positive
        val ihsgBear = dates.mapIndexed { i, d ->
            val c = 7600.0 - i * 4.5
            RawBar(d, c + 4.0, c + 8.0, c - 8.0, c, 1_000_000_000L)
        }
        // Clean pullback uptrending stock with healthy RSI (45..68), accumulation volume, and Net R:R >= 1.5
        val strongStock = dates.mapIndexed { i, d ->
            val base = 1800.0 + i * 2.2
            val pattern = when {
                i == dates.lastIndex -> -8.0 // near SMA20 pullback, not >2% above entry
                i % 5 == 0 -> -18.0
                else -> 4.0
            }
            val c = base + pattern
            val o = if (i % 5 == 0) c + 6.0 else c - 10.0
            val v = if (c >= o) 18_000_000L else 6_000_000L
            RawBar(d, o, c + 24.0, c - 24.0, c, v)
        }

        val regime = LocalAnalyticsEngine.analyzeRegime(ihsgBear)
        assertEquals("BEARISH", regime.status)

        val analyzed = LocalAnalyticsEngine.analyzeStock(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk.",
            sector = "Keuangan",
            board = "Utama",
            isSyariah = true,
            bars = strongStock,
            ihsgBars = ihsgBear,
            regimeStatus = regime.status ?: "BEARISH",
            nowMillis = 0L
        )
        // Regular signal is capped to WAIT because of BEARISH IHSG
        assertTrue(analyzed.screenerItem.vetoCapped)
        assertEquals("WAIT", analyzed.screenerItem.verdict)
        assertEquals(1, analyzed.screenerItem.vetoReasons.size)
        assertTrue(TacticalCandidateEvaluator.isRegimeVetoReason(analyzed.screenerItem.vetoReasons.first()))
        assertTrue("Expected RawPower >= 65, got ${analyzed.screenerItem.rawPower}", (analyzed.screenerItem.rawPower ?: 0) >= 65)

        // Tactical Risk-Off evaluation must pick it up with 25-50% lot scale
        val tactical = TacticalCandidateEvaluator.evaluate(
            items = listOf(analyzed.screenerItem),
            regime = regime
        )
        assertTrue(tactical.isRiskOffRegime)
        assertEquals(1, tactical.candidates.size)
        assertEquals("BRIS", tactical.candidates.first().item.ticker)
        assertTrue(tactical.candidates.first().recommendedLotScale in 0.25..0.50)

        // Stage 6 Triple-Barrier overlay is attached without altering vetoes
        val tb = analyzed.detailResponse.levels?.tripleBarrier
        assertNotNull(tb)
        assertEquals(20, tb?.horizonDays)
        assertFalse(analyzed.screenerItem.vetoReasons.any { it.contains("Triple-Barrier", ignoreCase = true) })

        // Real 20D sparkline data matches last 20 finite OHLCV closes
        val spark = analyzed.screenerItem.sparklinePrices
        assertEquals(20, spark.size)
        assertTrue(spark.all { it.isFinite() && it > 0.0 })
        assertEquals(strongStock.takeLast(20).map { it.close }, spark)
    }

    @Test
    fun `beginner friendly label dictionary maps internal LIVE_EVAL_V1_1 codes to plain Indonesian`() {
        assertEquals("Beli", formatVerdictLabel("BUY"))
        assertEquals("Cicil Beli", formatVerdictLabel("ACCUMULATE"))
        assertEquals("Tunggu", formatVerdictLabel("WAIT"))
        assertEquals("Hindari", formatVerdictLabel("AVOID"))
        assertEquals("Beli Berisiko", formatVerdictLabel("TACTICAL"))

        assertEquals("Pasar Aman", formatRegimeStatusLabel("BULLISH"))
        assertEquals("Pasar Aman", formatRegimeStatusLabel("RISK_ON"))
        assertEquals("Hati-hati", formatRegimeStatusLabel("NEUTRAL"))
        assertEquals("Pasar Turun", formatRegimeStatusLabel("BEARISH"))
        assertEquals("Pasar Turun", formatRegimeStatusLabel("DEFENSIVE"))
    }
}
