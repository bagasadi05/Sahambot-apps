package com.example

import com.example.data.remote.CandleDto
import com.example.data.remote.StockbitOrderbookDto
import com.example.data.remote.StockbitOrderbookLevelDto
import com.example.domain.DataAvailabilityStatus
import com.example.domain.LiquiditySeverity
import com.example.domain.LiquidityTradeabilityGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquidityTradeabilityGuardTest {

    private fun candlesWithTurnover(count: Int, close: Double, volume: Long): List<CandleDto> =
        (1..count).map { idx ->
            CandleDto(
                timestamp = "2026-11-${idx.toString().padStart(2, '0')}",
                close = close,
                volume = volume
            )
        }

    @Test
    fun evaluate_canonicalAdtv20dThresholds_classifiesCriticalCautionAndOk() {
        // Rp 1.5B -> CRITICAL (< Rp 2B)
        val lowAdtv = LiquidityTradeabilityGuard.evaluate(
            candles = candlesWithTurnover(25, close = 1000.0, volume = 1_500_000L),
            board = "Utama"
        )
        assertEquals(LiquiditySeverity.CRITICAL, lowAdtv.severity)
        assertEquals(1_500_000_000.0, lowAdtv.adtv20dIdr!!, 1.0)
        assertFalse(lowAdtv.hasMergedCriticalAlert)
        assertEquals(1, lowAdtv.criticalReasons.size)

        // Rp 3.5B -> CAUTION (Rp 2B .. < Rp 5B)
        val midAdtv = LiquidityTradeabilityGuard.evaluate(
            candles = candlesWithTurnover(20, close = 1000.0, volume = 3_500_000L),
            board = "Utama"
        )
        assertEquals(LiquiditySeverity.CAUTION, midAdtv.severity)
        assertEquals(1, midAdtv.cautionReasons.size)

        // Rp 20B + tight spread -> OK & COMPLETE
        val obTight = StockbitOrderbookDto(
            bids = listOf(StockbitOrderbookLevelDto(price = 2000.0, volume = 1000)),
            offers = listOf(StockbitOrderbookLevelDto(price = 2010.0, volume = 1000))
        )
        val highAdtv = LiquidityTradeabilityGuard.evaluate(
            candles = candlesWithTurnover(20, close = 2000.0, volume = 10_000_000L),
            board = "Utama",
            orderbook = obTight
        )
        assertEquals(DataAvailabilityStatus.COMPLETE, highAdtv.dataStatus)
        assertEquals(LiquiditySeverity.OK, highAdtv.severity)
        assertTrue(highAdtv.bidAskSpreadPct!! < 1.5)
    }

    @Test
    fun evaluate_wideOrderbookSpreadAbove1Point5Pct_triggersCaution() {
        val wideOb = StockbitOrderbookDto(
            bids = listOf(StockbitOrderbookLevelDto(price = 1000.0, volume = 500)),
            offers = listOf(StockbitOrderbookLevelDto(price = 1025.0, volume = 500)) // ~2.47% spread
        )
        val res = LiquidityTradeabilityGuard.evaluate(
            candles = candlesWithTurnover(20, close = 1000.0, volume = 10_000_000L), // Rp 10B ADTV OK
            board = "Utama",
            orderbook = wideOb
        )
        assertEquals(LiquiditySeverity.CAUTION, res.severity)
        assertTrue(res.bidAskSpreadPct!! > 1.5)
        assertTrue(res.cautionReasons.any { it.contains("Spread", ignoreCase = true) })
    }

    @Test
    fun evaluate_twoOrMoreLevel1Criticals_mergesIntoSingleTidakLayakDitradingkanAlert() {
        val res = LiquidityTradeabilityGuard.evaluate(
            candles = candlesWithTurnover(20, close = 100.0, volume = 5_000_000L), // Rp 0.5B (< Rp 2B)
            board = "Pemantauan Khusus (FCA)",
            warnings = listOf("Saham masuk pengawasan UMA BEI"),
            arbGapRisk = false
        )
        assertEquals(LiquiditySeverity.CRITICAL, res.severity)
        assertTrue(res.isFcaOrPpk)
        assertTrue(res.isUmaOrSuspended)
        assertTrue(res.hasMergedCriticalAlert)
        assertEquals(LiquidityTradeabilityGuard.MERGED_CRITICAL_TITLE, res.alertTitle)
        assertEquals(3, res.criticalReasons.size)
        assertTrue(res.explanation.contains("Tidak layak ditradingkan", ignoreCase = true))
    }

    @Test
    fun evaluate_emptyCandlesAndNullOrderbook_returnsUnavailableSafely() {
        val res = LiquidityTradeabilityGuard.evaluate(
            candles = emptyList(),
            board = "Utama",
            orderbook = null
        )
        assertEquals(DataAvailabilityStatus.UNAVAILABLE, res.dataStatus)
        assertEquals(LiquiditySeverity.OK, res.severity)
        assertNull(res.adtv20dIdr)
        assertNull(res.bidAskSpreadPct)
    }
}
