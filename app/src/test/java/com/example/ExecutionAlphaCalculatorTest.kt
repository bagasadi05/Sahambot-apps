package com.example

import com.example.data.remote.CandleDto
import com.example.domain.ExecutionAlphaCalculator
import com.example.domain.RawBar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ExecutionAlphaCalculatorTest {

    private fun bar(date: String, close: Double): RawBar = RawBar(
        timestamp = date,
        open = close,
        high = close,
        low = close,
        close = close,
        volume = 1_000_000L
    )

    @Test
    fun computeAlphaVsIhsgPct_exactTradingDates_computesOutperformance() {
        val ihsg = listOf(
            bar("2026-11-20", 7200.0),
            bar("2026-11-25", 7250.0),
            bar("2026-12-05", 7344.0) // +2.0%
        )
        val alpha = ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
            realizedPnlPct = 8.5,
            buyDateWib = "2026-11-20",
            sellDateWib = "2026-12-05",
            ihsgBars = ihsg
        )
        assertNotNull(alpha)
        assertEquals(6.5, alpha!!, 1e-6)
    }

    @Test
    fun computeAlphaVsIhsgPct_stockUnderperformsIhsg_returnsNegativeAlpha() {
        val ihsg = listOf(
            bar("2026-11-10", 7000.0),
            bar("2026-12-01", 7350.0) // +5.0%
        )
        val alpha = ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
            realizedPnlPct = 1.25,
            buyDateWib = "2026-11-10",
            sellDateWib = "2026-12-01",
            ihsgBars = ihsg
        )
        assertNotNull(alpha)
        assertEquals(-3.75, alpha!!, 1e-6)
    }

    @Test
    fun computeAlphaVsIhsgPct_weekendDates_usesNearestTradingBarOnOrBefore() {
        // 2026-11-21 (Sat) -> uses 2026-11-20 (7000.0)
        // 2026-12-06 (Sun) -> uses 2026-12-04 (7210.0, +3.0%)
        val ihsg = listOf(
            bar("2026-11-19", 6950.0),
            bar("2026-11-20", 7000.0),
            bar("2026-11-23", 7050.0),
            bar("2026-12-04", 7210.0),
            bar("2026-12-07", 7280.0)
        )
        val alpha = ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
            realizedPnlPct = 9.0,
            buyDateWib = "2026-11-21",
            sellDateWib = "2026-12-06",
            ihsgBars = ihsg
        )
        assertNotNull(alpha)
        assertEquals(6.0, alpha!!, 1e-6)
    }

    @Test
    fun computeAlphaVsIhsgPct_unsortedBarsAndIsoTimestamps_normalizesCleanly() {
        val ihsg = listOf(
            bar("2026-12-04T09:00:00+07:00", 7700.0), // +10% vs 7000
            bar("2026-11-18T09:00:00+07:00", 7000.0),
            bar("2026-11-25T09:00:00+07:00", 7300.0)
        )
        val alpha = ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
            realizedPnlPct = 12.5,
            buyDateWib = "2026-11-18T10:15:00+07:00",
            sellDateWib = "2026-12-04T15:50:00+07:00",
            ihsgBars = ihsg
        )
        assertNotNull(alpha)
        assertEquals(2.5, alpha!!, 1e-6)
    }

    @Test
    fun computeAlphaVsIhsgPct_sameDayTrade_returnsRealizedPctWhenBarExists() {
        val ihsg = listOf(bar("2026-12-08", 7300.0))
        val alpha = ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
            realizedPnlPct = 3.2,
            buyDateWib = "2026-12-08",
            sellDateWib = "2026-12-08",
            ihsgBars = ihsg
        )
        assertNotNull(alpha)
        assertEquals(3.2, alpha!!, 1e-6)
    }

    @Test
    fun computeAlphaVsIhsgPct_insufficientCandlesOrInvalidDates_returnsNull() {
        // Empty candles
        assertNull(
            ExecutionAlphaCalculator.computeAlphaVsIhsgPct(5.0, "2026-11-20", "2026-12-05", emptyList())
        )
        // Only 1 candle for a multi-day holding window
        assertNull(
            ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
                5.0,
                "2026-11-20",
                "2026-12-05",
                listOf(bar("2026-11-20", 7200.0))
            )
        )
        // Buy date precedes earliest available candle
        assertNull(
            ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
                5.0,
                "2026-11-01",
                "2026-12-05",
                listOf(bar("2026-11-20", 7200.0), bar("2026-12-05", 7300.0))
            )
        )
        // Inverted dates (sell < buy)
        assertNull(
            ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
                5.0,
                "2026-12-05",
                "2026-11-20",
                listOf(bar("2026-11-20", 7200.0), bar("2026-12-05", 7300.0))
            )
        )
        // Malformed date
        assertNull(
            ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
                5.0,
                "invalid",
                "2026-12-05",
                listOf(bar("2026-11-20", 7200.0), bar("2026-12-05", 7300.0))
            )
        )
    }

    @Test
    fun computeAlphaVsIhsgPct_nonFiniteOrNonPositiveGuards_andCandleDtoOverload() {
        val mixedBars = listOf(
            bar("2026-11-20", 7000.0),
            bar("2026-11-25", Double.NaN),
            bar("2026-12-01", 0.0),
            bar("2026-12-05", 7140.0) // +2.0%
        )
        assertNull(
            ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
                realizedPnlPct = Double.NaN,
                buyDateWib = "2026-11-20",
                sellDateWib = "2026-12-05",
                ihsgBars = mixedBars
            )
        )
        assertNull(
            ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
                realizedPnlPct = Double.POSITIVE_INFINITY,
                buyDateWib = "2026-11-20",
                sellDateWib = "2026-12-05",
                ihsgBars = mixedBars
            )
        )
        // Invalid middle bars are skipped cleanly
        val alphaFromBars = ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
            realizedPnlPct = 5.0,
            buyDateWib = "2026-11-20",
            sellDateWib = "2026-12-05",
            ihsgBars = mixedBars
        )
        assertNotNull(alphaFromBars)
        assertEquals(3.0, alphaFromBars!!, 1e-6)

        // CandleDto overload produces identical result and ignores null/non-positive closes
        val candles = listOf(
            CandleDto(timestamp = "2026-11-20", close = 7000.0),
            CandleDto(timestamp = "2026-11-28", close = null),
            CandleDto(timestamp = "2026-12-01", close = -10.0),
            CandleDto(timestamp = "2026-12-05", close = 7140.0)
        )
        val alphaFromCandles = ExecutionAlphaCalculator.computeAlphaVsIhsgPctFromCandles(
            realizedPnlPct = 5.0,
            buyDateWib = "2026-11-20",
            sellDateWib = "2026-12-05",
            ihsgCandles = candles
        )
        assertNotNull(alphaFromCandles)
        assertEquals(3.0, alphaFromCandles!!, 1e-6)
    }

    @Test
    fun computeAlphaVsIhsgPct_staleIhsgSameBarFallbackForMultiDayTrade_returnsNull() {
        // IHSG cache ends on 2026-12-04, while multi-day trade spans 2026-12-05..2026-12-08.
        // Both buyBar and sellBar resolve to 2026-12-04 -> must return null instead of fabricating 0% IHSG return.
        val staleIhsg = listOf(
            bar("2026-12-03", 7100.0),
            bar("2026-12-04", 7150.0)
        )
        assertNull(
            ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
                realizedPnlPct = 4.5,
                buyDateWib = "2026-12-05",
                sellDateWib = "2026-12-08",
                ihsgBars = staleIhsg
            )
        )

        // Same-day trade (buyIso == sellIso) on 2026-12-05 still resolves cleanly
        val sameDayAlpha = ExecutionAlphaCalculator.computeAlphaVsIhsgPct(
            realizedPnlPct = 4.5,
            buyDateWib = "2026-12-05",
            sellDateWib = "2026-12-05",
            ihsgBars = staleIhsg
        )
        assertNotNull(sameDayAlpha)
        assertEquals(4.5, sameDayAlpha!!, 1e-6)
    }
}
