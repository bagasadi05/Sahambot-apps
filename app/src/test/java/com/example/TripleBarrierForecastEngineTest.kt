package com.example

import com.example.data.remote.TripleBarrierForecastDto
import com.example.domain.IndonesianNewsNlpEngine
import com.example.domain.LocalAnalyticsEngine
import com.example.domain.RawBar
import com.example.domain.SevenLayerProEngine
import com.example.domain.TripleBarrierConfidenceTier
import com.example.domain.TripleBarrierForecastEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class TripleBarrierForecastEngineTest {

    @Test
    fun `short history returns zero-edge martingale prior matching asymmetric RR with sum 100`() {
        val shortBars = (0 until 40).map { i ->
            val px = 1000.0 + i * 5.0
            RawBar(
                timestamp = String.format("2026-%02d-%02d", (i / 28) + 1, (i % 28) + 1),
                open = px,
                high = px + 15.0,
                low = px - 15.0,
                close = px + 5.0,
                volume = 5_000_000L
            )
        }

        // Asymmetric 2:1 setup (SL 50 below, TP 100 above): prior MUST have P(SL) > P(TP) and E[R] == 0.00R!
        val forecast2to1 = TripleBarrierForecastEngine.evaluate(
            bars = shortBars,
            entryPrice = 1200.0,
            stopLoss = 1150.0,
            takeProfit1 = 1300.0
        )

        assertEquals(0, forecast2to1.rawSampleCount)
        assertEquals(TripleBarrierConfidenceTier.SAMPEL_MINIM, forecast2to1.confidenceTier)
        assertEquals(100, forecast2to1.probTpPct + forecast2to1.probSlPct + forecast2to1.probTimeoutPct)
        assertTrue(
            "For 2:1 barrier with zero history, P(SL) must exceed P(TP) under Gambler's Ruin",
            forecast2to1.probSlPct > forecast2to1.probTpPct
        )
        assertEquals("Zero-data prior must produce exact 0.00R martingale expectation", 0.0, forecast2to1.expectedR, 1e-6)

        // Asymmetric 3:1 setup: still exact 0.00R with even lower P(TP)
        val forecast3to1 = TripleBarrierForecastEngine.evaluate(
            bars = shortBars,
            entryPrice = 1200.0,
            stopLoss = 1150.0,
            takeProfit1 = 1350.0
        )
        assertEquals(0.0, forecast3to1.expectedR, 1e-6)
        assertTrue(forecast3to1.probTpPct < forecast2to1.probTpPct)
    }

    @Test
    fun `strong uptrend produces calibrated positive expectedR and shrunk non-extreme probabilities`() {
        // 320 bars steady bullish swing trend with modest pullbacks
        val bars = (0 until 320).map { i ->
            val base = 1000.0 + i * 6.5 + sin(i * 0.35) * 18.0
            RawBar(
                timestamp = String.format("2025-%02d-%02d", ((i / 25) % 12) + 1, (i % 25) + 1),
                open = base - 4.0,
                high = base + 24.0,
                low = base - 10.0,
                close = base + 12.0,
                volume = 12_000_000L
            )
        }
        val last = bars.last()
        val forecast = TripleBarrierForecastEngine.evaluate(
            bars = bars,
            entryPrice = last.close,
            stopLoss = last.close - 50.0,
            takeProfit1 = last.close + 100.0
        )

        assertTrue("Expected positive sample count", forecast.rawSampleCount >= 6)
        assertEquals(100, forecast.probTpPct + forecast.probSlPct + forecast.probTimeoutPct)
        assertTrue("Expected P(TP) > P(SL) in steady uptrend, got TP=${forecast.probTpPct} SL=${forecast.probSlPct}", forecast.probTpPct > forecast.probSlPct)
        assertTrue("Expected positive E[R] in steady uptrend, got ${forecast.expectedR}", forecast.expectedR > 0.0)
        // Bayesian shrinkage (k=10) prevents noisy 100% or 0% extremes
        assertTrue("Shrinkage must prevent 100% extreme", forecast.probTpPct < 95)
        assertTrue("Shrinkage must keep P(SL) > 0", forecast.probSlPct >= 5)
        assertTrue("Non-overlapping 20-day windows on 320 bars cannot exceed ~250", forecast.rawSampleCount <= 250)
    }

    @Test
    fun `strong downtrend produces higher sl probability and negative expectedR`() {
        val bars = (0 until 320).map { i ->
            val base = 4000.0 - i * 7.5 + sin(i * 0.3) * 15.0
            RawBar(
                timestamp = String.format("2025-%02d-%02d", ((i / 25) % 12) + 1, (i % 25) + 1),
                open = base + 8.0,
                high = base + 14.0,
                low = base - 26.0,
                close = base - 12.0,
                volume = 10_000_000L
            )
        }
        val last = bars.last()
        val forecast = TripleBarrierForecastEngine.evaluate(
            bars = bars,
            entryPrice = last.close,
            stopLoss = last.close - 40.0,
            takeProfit1 = last.close + 80.0
        )

        assertTrue("Expected samples in downtrend", forecast.rawSampleCount >= 6)
        assertEquals(100, forecast.probTpPct + forecast.probSlPct + forecast.probTimeoutPct)
        assertTrue("Expected P(SL) > P(TP) in downtrend, got SL=${forecast.probSlPct} TP=${forecast.probTpPct}", forecast.probSlPct > forecast.probTpPct)
        assertTrue("Expected negative E[R] in downtrend, got ${forecast.expectedR}", forecast.expectedR < 0.0)
    }

    @Test
    fun `intraday tie-breaker counts simultaneous SL and TP candle as SL hit`() {
        // After warm-up bars, every bar has wide high/low touching both TP and SL on day 1
        val bars = (0 until 140).map { i ->
            if (i < 52) {
                RawBar(
                    timestamp = String.format("2026-%02d-%02d", ((i / 25) % 12) + 1, (i % 25) + 1),
                    open = 1000.0,
                    high = 1015.0,
                    low = 985.0,
                    close = 1000.0,
                    volume = 8_000_000L
                )
            } else {
                // Huge intraday wick breaching both SL and TP simultaneously on every single day
                RawBar(
                    timestamp = String.format("2026-%02d-%02d", ((i / 25) % 12) + 1, (i % 25) + 1),
                    open = 1000.0,
                    high = 1400.0,
                    low = 600.0,
                    close = 1000.0,
                    volume = 8_000_000L
                )
            }
        }

        val forecast = TripleBarrierForecastEngine.evaluate(
            bars = bars,
            entryPrice = 1000.0,
            stopLoss = 950.0,
            takeProfit1 = 1050.0
        )

        assertTrue("Expected simulated observations", forecast.rawSampleCount > 0)
        assertEquals("Simultaneous SL+TP bar must NEVER count as TP", 0, forecast.tpHitCount)
        assertEquals("Every simultaneous SL+TP bar must resolve as SL", forecast.rawSampleCount, forecast.slHitCount)
        assertTrue("P(SL) must dominate P(TP)", forecast.probSlPct > forecast.probTpPct)
    }

    @Test
    fun `toScenarioProbabilities sums to 100 and splits timeout conservatively`() {
        val dto = TripleBarrierForecastDto(
            horizonDays = 20,
            probTpPct = 54,
            probSlPct = 28,
            probTimeoutPct = 18,
            expectedR = 0.45,
            rawSampleCount = 18,
            medianResolveDays = 9,
            matchTier = "STRICT",
            confidenceTier = "TERKALIBRASI"
        )
        val (bearCal, baseCal, bullCal) = TripleBarrierForecastEngine.toScenarioProbabilities(dto, 60)
        assertEquals(100, bearCal + baseCal + bullCal)
        // 28% SL + 40% of 18% timeout (= 7%) = 35% BEAR
        assertEquals(35, bearCal)

        val (bearFb, baseFb, bullFb) = TripleBarrierForecastEngine.toScenarioProbabilities(null, 75)
        assertEquals(100, bearFb + baseFb + bullFb)
        assertEquals(20, bearFb)

        // Low-sample forecast (< 6) falls back cleanly instead of pretending to be calibrated
        val lowSampleDto = dto.copy(rawSampleCount = 2, confidenceTier = "SAMPEL_MINIM")
        val (bearLow, baseLow, bullLow) = TripleBarrierForecastEngine.toScenarioProbabilities(lowSampleDto, 75)
        assertEquals(100, bearLow + baseLow + bullLow)
        assertEquals(20, bearLow)
    }

    @Test
    fun `local analytics engine and seven layer engine wire calibrated triple barrier forecast`() {
        val ihsg = (0 until 240).map { i ->
            val p = 7000.0 + i * 2.5
            RawBar(
                timestamp = String.format("2025-%02d-%02d", ((i / 25) % 12) + 1, (i % 25) + 1),
                open = p - 5.0,
                high = p + 12.0,
                low = p - 12.0,
                close = p,
                volume = 1_000_000_000L
            )
        }
        val stockBars = (0 until 240).map { i ->
            val p = 1500.0 + i * 5.0 + sin(i * 0.25) * 20.0
            RawBar(
                timestamp = String.format("2025-%02d-%02d", ((i / 25) % 12) + 1, (i % 25) + 1),
                open = p - 5.0,
                high = p + 25.0,
                low = p - 15.0,
                close = p + 8.0,
                volume = 15_000_000L
            )
        }

        val regime = LocalAnalyticsEngine.analyzeRegime(ihsg)
        val result = LocalAnalyticsEngine.analyzeStock(
            ticker = "BBCA",
            name = "Bank Central Asia Tbk.",
            sector = "Keuangan",
            board = "Utama",
            isSyariah = false,
            bars = stockBars,
            ihsgBars = ihsg,
            regimeStatus = regime.status ?: "RISK_ON",
            nowMillis = 0L
        )

        val tb = result.detailResponse.levels?.tripleBarrier
        assertNotNull("Expected TripleBarrierForecastDto in StockDetailResponse.levels", tb)
        assertEquals(100, tb!!.probTpPct + tb.probSlPct + tb.probTimeoutPct)
        assertEquals(tb.probTpPct, result.screenerItem.probTpPct)
        assertEquals(tb.probSlPct, result.screenerItem.probSlPct)
        assertNotNull(result.screenerItem.expectedR)

        val report = SevenLayerProEngine.buildSevenLayerReport(
            detail = result.detailResponse,
            bars = stockBars,
            regime = regime,
            newsSummary = IndonesianNewsNlpEngine.analyzeBatch(emptyList())
        )
        assertTrue("SevenLayerProEngine should mark scenariosCalibrated=true", report.scenariosCalibrated)
        val scenarioSum = report.scenarios.sumOf { it.probabilityPct }
        assertEquals("Scenario probabilities must sum to 100", 100, scenarioSum)
    }
}
