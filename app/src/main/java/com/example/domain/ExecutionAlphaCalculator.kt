package com.example.domain

import com.example.data.remote.CandleDto

/**
 * Pure Kotlin helper for computing trade execution Alpha vs IHSG (^JKSE):
 *   alphaVsIhsgPct = realizedPnlPct - ihsgReturnPct
 * over [buyDateWib, sellDateWib], matching the nearest available IHSG trading bar
 * on or before each date. Returns null cleanly when candles are insufficient or
 * any numeric input is non-finite / non-positive.
 */
object ExecutionAlphaCalculator {

    internal data class DatedClose(
        val dateIso: String,
        val close: Double
    )

    fun computeAlphaVsIhsgPct(
        realizedPnlPct: Double,
        buyDateWib: String,
        sellDateWib: String,
        ihsgBars: List<RawBar>
    ): Double? {
        if (!realizedPnlPct.isFinite() || ihsgBars.isEmpty()) return null
        val closes = ihsgBars.mapNotNull { bar ->
            val dateIso = normalizeIsoDate(bar.timestamp) ?: return@mapNotNull null
            val close = bar.close.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            DatedClose(dateIso = dateIso, close = close)
        }
        return computeFromCloses(realizedPnlPct, buyDateWib, sellDateWib, closes)
    }

    fun computeAlphaVsIhsgPctFromCandles(
        realizedPnlPct: Double,
        buyDateWib: String,
        sellDateWib: String,
        ihsgCandles: List<CandleDto>
    ): Double? {
        if (!realizedPnlPct.isFinite() || ihsgCandles.isEmpty()) return null
        val closes = ihsgCandles.mapNotNull { candle ->
            val dateIso = normalizeIsoDate(candle.timestamp) ?: return@mapNotNull null
            val close = candle.close?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            DatedClose(dateIso = dateIso, close = close)
        }
        return computeFromCloses(realizedPnlPct, buyDateWib, sellDateWib, closes)
    }

    private fun computeFromCloses(
        realizedPnlPct: Double,
        buyDateWib: String,
        sellDateWib: String,
        closes: List<DatedClose>
    ): Double? {
        if (!realizedPnlPct.isFinite()) return null
        val buyIso = normalizeIsoDate(buyDateWib) ?: return null
        val sellIso = normalizeIsoDate(sellDateWib) ?: return null
        if (sellIso < buyIso) return null
        if (closes.isEmpty()) return null

        val sorted = closes.sortedBy { it.dateIso }
        if (buyIso != sellIso && sorted.size < 2) return null

        val buyBar = sorted.lastOrNull { it.dateIso <= buyIso } ?: return null
        val sellBar = sorted.lastOrNull { it.dateIso <= sellIso } ?: return null
        if (buyIso != sellIso && sellBar.dateIso == buyBar.dateIso) return null
        if (!buyBar.close.isFinite() || buyBar.close <= 0.0) return null
        if (!sellBar.close.isFinite() || sellBar.close <= 0.0) return null

        val ihsgReturnPct = ((sellBar.close - buyBar.close) / buyBar.close) * 100.0
        if (!ihsgReturnPct.isFinite()) return null

        val alpha = realizedPnlPct - ihsgReturnPct
        return alpha.takeIf { it.isFinite() }
    }

    internal fun normalizeIsoDate(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.length < 10) return null
        val datePart = trimmed.substring(0, 10)
        if (datePart[4] != '-' || datePart[7] != '-') return null
        for (i in datePart.indices) {
            if (i == 4 || i == 7) continue
            if (!datePart[i].isDigit()) return null
        }
        return datePart
    }
}
