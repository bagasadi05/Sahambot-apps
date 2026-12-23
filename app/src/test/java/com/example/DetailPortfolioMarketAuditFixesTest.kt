package com.example

import com.example.ui.viewmodel.computeAverageDownResult
import com.example.ui.viewmodel.isNegatedOrAvoidScreenerVerdict
import com.example.ui.viewmodel.isPositiveScreenerBuyVerdict
import com.example.ui.viewmodel.runCatchingNonCancellation
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class DetailPortfolioMarketAuditFixesTest {

    @Test
    fun `stock detail negated verdicts never evaluate as buy or accum`() {
        val negated = listOf(
            "TIDAK LAYAK",
            "TIDAK LAYAK BELI",
            "BELUM LAYAK",
            "NOT BUY",
            "NON-BUY / ACCUM",
            "JANGAN BELI",
            "HINDARI",
            "AVOID",
            "SELL"
        )
        for (raw in negated) {
            val upper = raw.uppercase(Locale.US)
            assertTrue("Expected negated/avoid for $raw", isNegatedOrAvoidScreenerVerdict(upper))
            assertFalse("Expected NOT positive buy for $raw", isPositiveScreenerBuyVerdict(upper))
            val isPositiveAccum = isPositiveScreenerBuyVerdict(upper) && upper.contains("ACCUM")
            assertFalse("Expected NOT positive accum for $raw", isPositiveAccum)
        }
    }

    @Test
    fun `runCatchingNonCancellation rethrows CancellationException and captures normal exceptions`() {
        var rethrown = false
        try {
            runCatchingNonCancellation {
                throw CancellationException("job cancelled")
            }
        } catch (_: CancellationException) {
            rethrown = true
        }
        assertTrue("CancellationException must never be swallowed", rethrown)

        val failure = runCatchingNonCancellation<Int> {
            throw IllegalStateException("network boom")
        }
        assertTrue(failure.isFailure)
        assertEquals("network boom", failure.exceptionOrNull()?.message)

        val success = runCatchingNonCancellation { 42 }
        assertEquals(42, success.getOrNull())
    }

    @Test
    fun `computeAverageDownResult guards invalid lots, non-finite inputs, and integer overflow`() {
        assertNull(computeAverageDownResult(existingLots = -1, existingEntryPrice = 1000.0, addedLots = 10, rawBuyPrice = 900.0))
        assertNull(computeAverageDownResult(existingLots = 10, existingEntryPrice = 1000.0, addedLots = 0, rawBuyPrice = 900.0))
        assertNull(computeAverageDownResult(existingLots = 10, existingEntryPrice = 1000.0, addedLots = 5, rawBuyPrice = Double.NaN))
        assertNull(computeAverageDownResult(existingLots = 10, existingEntryPrice = Double.NaN, addedLots = 5, rawBuyPrice = 900.0))
        assertNull(computeAverageDownResult(existingLots = Int.MAX_VALUE, existingEntryPrice = 1000.0, addedLots = 10, rawBuyPrice = 900.0))

        val valid = computeAverageDownResult(
            existingLots = 10,
            existingEntryPrice = 1000.0,
            addedLots = 10,
            rawBuyPrice = 800.0
        )
        assertNotNull(valid)
        assertEquals(20, valid!!.totalLots)
        assertEquals(900.0, valid.weightedAveragePrice, 0.001)
        assertEquals(800.0, valid.roundedBuyPrice, 0.001)
    }

    @Test
    fun `locale US formatting keeps dot decimal separator regardless of default locale`() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("id-ID"))
            assertEquals("R:R 2.5x", String.format(Locale.US, "R:R %.1fx", 2.5))
            assertEquals("+3.4% di atas entry", String.format(Locale.US, "+%.1f%% di atas entry", 3.4))
        } finally {
            Locale.setDefault(prev)
        }
    }
}
