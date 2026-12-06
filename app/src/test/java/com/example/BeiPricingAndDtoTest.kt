package com.example

import com.example.data.remote.DynamicServerClient
import com.example.data.remote.StockDetailResponse
import com.example.domain.BeiPricing
import com.example.domain.BeiRoundingMode
import com.example.domain.ScalingStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BeiPricingAndDtoTest {

    @Test
    fun `bei price fractions match Peraturan II-A tiers`() {
        assertEquals(1, BeiPricing.fractionForPrice(120.0))
        assertEquals(2, BeiPricing.fractionForPrice(340.0))
        assertEquals(5, BeiPricing.fractionForPrice(1165.0))
        assertEquals(10, BeiPricing.fractionForPrice(3250.0))
        assertEquals(25, BeiPricing.fractionForPrice(7850.0))

        assertEquals(1165.0, BeiPricing.roundToBeiFraction(1163.0, BeiRoundingMode.NEAREST), 0.01)
        assertEquals(1160.0, BeiPricing.roundToBeiFraction(1163.0, BeiRoundingMode.FLOOR), 0.01)
        assertEquals(1165.0, BeiPricing.roundToBeiFraction(1161.0, BeiRoundingMode.CEIL), 0.01)
        assertEquals(7850.0, BeiPricing.roundToBeiFraction(7842.0, BeiRoundingMode.NEAREST), 0.01)
    }

    @Test
    fun `lot calculator computes scaling 40-60 and single bullet with BEI fees`() {
        // Capital 2,000,000 IDR, 2% max risk = 40,000 IDR, entry 1000, SL 950 -> ~7 lots
        val scalingPlan = BeiPricing.calculateLotPlan(
            capitalIdr = 2_000_000.0,
            maxRiskPct = 2.0,
            rawEntry = 1000.0,
            rawStopLoss = 950.0,
            rawTp1 = 1100.0
        )
        assertNull(scalingPlan.validationError)
        assertTrue(scalingPlan.recommendedLots >= 2)
        assertEquals(ScalingStrategy.SCALING_40_60, scalingPlan.strategy)
        assertEquals(scalingPlan.recommendedLots, scalingPlan.tranche1Lots + scalingPlan.tranche2Lots)
        assertTrue(scalingPlan.buyFeeIdr > 0.0)
        assertTrue(scalingPlan.targetProfitNetIdr > 0.0)
        assertFalse(scalingPlan.arbGapRisk)

        // Small capital ~943,000 IDR at price 7950 -> 1 lot single bullet
        val singlePlan = BeiPricing.calculateLotPlan(
            capitalIdr = 943_000.0,
            maxRiskPct = 2.0,
            rawEntry = 7950.0,
            rawStopLoss = 7350.0,
            rawTp1 = 8600.0
        )
        assertEquals(1, singlePlan.recommendedLots)
        assertEquals(ScalingStrategy.SINGLE_BULLET, singlePlan.strategy)
        // Modern BEI >Rp5.000 regular board has 20% symmetric ARB (75% warning threshold = 15%), so 7.55% is NOT ARB gap risk
        assertFalse(singlePlan.arbGapRisk)

        // Same 7.55% SL distance on FCA 10% board (>= 7.5% warning threshold) triggers ARB gap risk
        val fcaPlan = BeiPricing.calculateLotPlan(
            capitalIdr = 943_000.0,
            maxRiskPct = 2.0,
            rawEntry = 7950.0,
            rawStopLoss = 7350.0,
            rawTp1 = 8600.0,
            isFca = true
        )
        assertTrue(fcaPlan.arbGapRisk)
    }

    @Test
    fun `modern BEI asymmetric ARB 15pct flat tiered ARA FCA PPK board and net risk reward compute accurately`() {
        // Asymmetric BEI ARB (eff. 8 Apr 2025): regular board 15% flat, FCA/PPK 10%
        assertEquals(15.0, BeiPricing.arbLimitPctForPrice(150.0, isFca = false), 0.01)
        assertEquals(15.0, BeiPricing.arbLimitPctForPrice(1200.0, isFca = false), 0.01)
        assertEquals(15.0, BeiPricing.arbLimitPctForPrice(7950.0, isFca = false), 0.01)
        assertEquals(10.0, BeiPricing.arbLimitPctForPrice(1200.0, isFca = true), 0.01)

        // ARA remains tiered: 35% / 25% / 20% regular, 10% FCA
        assertEquals(35.0, BeiPricing.araLimitPctForPrice(150.0, isFca = false), 0.01)
        assertEquals(25.0, BeiPricing.araLimitPctForPrice(1200.0, isFca = false), 0.01)
        assertEquals(20.0, BeiPricing.araLimitPctForPrice(7950.0, isFca = false), 0.01)
        assertEquals(10.0, BeiPricing.araLimitPctForPrice(1200.0, isFca = true), 0.01)

        assertTrue(BeiPricing.isFcaBoard("Pemantauan Khusus (FCA)"))
        assertTrue(BeiPricing.isFcaBoard("PPK"))
        assertTrue(BeiPricing.isFcaBoard("Papan PPK"))
        assertFalse(BeiPricing.isFcaBoard("Utama"))

        // Regular board (ARB 15%, 75% threshold = 11.25%): 16% SL triggers ARB gap risk, 10% does not
        assertTrue(BeiPricing.isArbGapRisk(entryPrice = 8000.0, stopLoss = 6720.0, isFca = false))
        assertFalse(BeiPricing.isArbGapRisk(entryPrice = 8000.0, stopLoss = 7200.0, isFca = false))

        // Net R:R accounts for 0.15% buy + 0.25% sell fee (lower than gross 2.0x)
        val netRr = BeiPricing.calculateNetRiskReward(entryPrice = 1000.0, stopLoss = 950.0, tp1 = 1100.0)
        assertTrue(netRr in 1.75..1.95)

        // Non-finite inputs to calculateMatchedNetPnl return safe 0.0 to 0.0
        assertEquals(0.0 to 0.0, BeiPricing.calculateMatchedNetPnl(10, Double.NaN, 1000.0))
        assertEquals(0.0 to 0.0, BeiPricing.calculateMatchedNetPnl(10, 1000.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun `matched net pnl includes buy and sell BEI fees`() {
        val (pnlIdr, pnlPct) = BeiPricing.calculateMatchedNetPnl(
            lots = 10,
            entryPrice = 1000.0,
            currentPrice = 1000.0
        )
        // Bought at 1,000,000 + 1,500 buy fee = 1,001,500; sold at 1,000,000 - 2,500 sell fee = 997,500 -> -4,000
        assertEquals(-4000.0, pnlIdr, 1.0)
        assertTrue(pnlPct < 0.0)
    }

    @Test
    fun `day order expires when order date is before today WIB`() {
        assertTrue(BeiPricing.isDayOrderExpired("2026-11-25", "2026-11-26"))
        assertFalse(BeiPricing.isDayOrderExpired("2026-11-26", "2026-11-26"))
    }

    @Test
    fun `moshi safe double adapter handles NaN Infinity and null gracefully`() {
        val json = """
            {
              "ticker": "BRIS",
              "name": "Bank Syariah Indonesia Tbk.",
              "isSyariah": true,
              "price": 1165.0,
              "changePercent": "NaN",
              "fundamental": {
                "currency": "IDR",
                "per": 7.0,
                "fcfYieldPct": null,
                "roePct": "Infinity"
              },
              "candles": [
                {
                  "timestamp": "2026-11-26",
                  "open": 1175.0,
                  "high": 1190.0,
                  "low": 1160.0,
                  "close": 1165.0,
                  "volume": 28091200,
                  "sma20": "NaN",
                  "rsi14": 48.5
                }
              ]
            }
        """.trimIndent()

        val adapter = DynamicServerClient.moshi.adapter(StockDetailResponse::class.java)
        val parsed = adapter.fromJson(json)
        assertNotNull(parsed)
        assertEquals("BRIS", parsed?.ticker)
        assertNull(parsed?.changePercent)
        assertNull(parsed?.fundamental?.fcfYieldPct)
        assertNull(parsed?.fundamental?.roePct)
        assertNull(parsed?.candles?.first()?.sma20)
        assertEquals(48.5, parsed?.candles?.first()?.rsi14 ?: 0.0, 0.01)
    }

    @Test
    fun `dynamic server client normalizes base url safely`() {
        assertEquals(
            "https://api.sahambot.id/",
            com.example.data.remote.DynamicServerClient.normalizeBaseUrl("api.sahambot.id")
        )
        assertEquals(
            "http://100.64.0.1:8000/",
            com.example.data.remote.DynamicServerClient.normalizeBaseUrl("http://100.64.0.1:8000")
        )
        assertNull(com.example.data.remote.DynamicServerClient.normalizeBaseUrl("   "))
    }

    @Test
    fun `screener and tracker dtos deserialize cleanly`() {
        val screenerJson = """
            {
              "updatedAt": "2026-11-27 09:50 WIB",
              "regime": "DEFENSIVE",
              "items": [
                {
                  "ticker": "KLBF",
                  "name": "Kalbe Farma Tbk.",
                  "isSyariah": true,
                  "price": 795.0,
                  "changePercent": 2.58,
                  "verdict": "TUNGGU",
                  "powerScore": 39,
                  "vetoCapped": false
                }
              ]
            }
        """.trimIndent()
        val screenerAdapter = DynamicServerClient.moshi.adapter(com.example.data.remote.ScreenerResponse::class.java)
        val screener = screenerAdapter.fromJson(screenerJson)
        assertNotNull(screener)
        assertEquals("DEFENSIVE", screener?.regime)
        assertEquals(1, screener?.items?.size)
        assertEquals("KLBF", screener?.items?.first()?.ticker)

        val trackerJson = """
            {
              "totalRecords": 12,
              "filledCount": 8,
              "fillRatePct": 80.0,
              "winRatePct": 60.0,
              "byRegime": {
                "DEFENSIVE": { "total": 12, "filled": 8, "tp1": 3, "sl": 2 }
              }
            }
        """.trimIndent()
        val trackerAdapter = DynamicServerClient.moshi.adapter(com.example.data.remote.TrackerReportResponse::class.java)
        val report = trackerAdapter.fromJson(trackerJson)
        assertNotNull(report)
        assertEquals(12, report?.totalRecords)
        assertEquals(3, report?.byRegime?.get("DEFENSIVE")?.tp1)
    }
}
