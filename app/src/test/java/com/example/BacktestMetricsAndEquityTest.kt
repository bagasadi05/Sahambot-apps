package com.example

import com.example.data.local.BacktestTradeEntity
import com.example.ui.viewmodel.BacktestViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BacktestMetricsAndEquityTest {

    @Test
    fun buildEquityCurve_compoundsChronologicallyAndTracksDrawdown() {
        val trades = listOf(
            BacktestTradeEntity(
                id = 2,
                runId = "r1",
                ticker = "TLKM",
                strategyProfile = "SWING",
                entryDate = "2025-02-01",
                exitDate = "2025-02-10",
                entryPrice = 3000.0,
                stopLossPrice = 2850.0,
                takeProfitPrice = 3300.0,
                exitPrice = 2700.0,
                exitReason = "SL",
                holdingDays = 7,
                netReturnPct = -10.0,
                isWin = false
            ),
            BacktestTradeEntity(
                id = 1,
                runId = "r1",
                ticker = "BRIS",
                strategyProfile = "SWING",
                entryDate = "2025-01-05",
                exitDate = "2025-01-15",
                entryPrice = 2000.0,
                stopLossPrice = 1900.0,
                takeProfitPrice = 2200.0,
                exitPrice = 2200.0,
                exitReason = "TP1",
                holdingDays = 6,
                netReturnPct = 10.0,
                isWin = true
            ),
            BacktestTradeEntity(
                id = 3,
                runId = "r1",
                ticker = "ICBP",
                strategyProfile = "SWING",
                entryDate = "2025-03-01",
                exitDate = "2025-03-12",
                entryPrice = 10000.0,
                stopLossPrice = 9500.0,
                takeProfitPrice = 11000.0,
                exitPrice = 11000.0,
                exitReason = "TP1",
                holdingDays = 8,
                netReturnPct = 10.0,
                isWin = true
            )
        )

        val curve = BacktestViewModel.buildEquityCurve(trades)
        assertEquals(4, curve.size)
        // Step 0: START at 0%
        assertEquals(0.0, curve[0].equityPct, 1e-6)
        assertEquals(0.0, curve[0].drawdownPct, 1e-6)
        // Step 1: BRIS +10% -> 1.10 (+10%)
        assertEquals("BRIS", curve[1].ticker)
        assertEquals(10.0, curve[1].equityPct, 1e-4)
        assertEquals(0.0, curve[1].drawdownPct, 1e-4)
        // Step 2: TLKM -10% -> 1.10 * 0.90 = 0.99 (-1.0%), DD from peak 1.10 = -10.0%
        assertEquals("TLKM", curve[2].ticker)
        assertEquals(-1.0, curve[2].equityPct, 1e-4)
        assertEquals(-10.0, curve[2].drawdownPct, 1e-4)
        // Step 3: ICBP +10% -> 0.99 * 1.10 = 1.089 (+8.9%), DD from peak 1.10 = -1.0%
        assertEquals("ICBP", curve[3].ticker)
        assertEquals(8.9, curve[3].equityPct, 1e-4)
        assertEquals(-1.0, curve[3].drawdownPct, 1e-4)

        val metrics = BacktestViewModel.computeStrategyMetrics(emptyList(), trades, curve)
        assertEquals(3, metrics.totalTrades)
        assertEquals(2, metrics.wins)
        assertEquals(1, metrics.losses)
        assertEquals(8.9, metrics.cumulativeReturnPct, 1e-4)
        assertEquals(10.0, metrics.maxDrawdownPct, 1e-4)
        assertTrue(metrics.profitFactor > 1.9)
    }
}
