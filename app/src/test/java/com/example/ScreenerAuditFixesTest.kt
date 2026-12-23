package com.example

import com.example.ui.viewmodel.isNegatedOrAvoidScreenerVerdict
import com.example.ui.viewmodel.isPositiveScreenerBuyVerdict
import com.example.ui.viewmodel.sanitizeScreenerSearchQuery
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenerAuditFixesTest {

    @Test
    fun `negated verdicts never pass positive LAYAK filter and map to HINDARI`() {
        val negatedCases = listOf(
            "TIDAK LAYAK",
            "BELUM LAYAK BELI",
            "NOT BUY",
            "NON-BUY",
            "JANGAN BELI",
            "AVOID",
            "HINDARI",
            "SELL"
        )
        for (verdict in negatedCases) {
            assertFalse("Expected $verdict to be rejected by LAYAK filter", isPositiveScreenerBuyVerdict(verdict))
            assertTrue("Expected $verdict to match HINDARI/negated filter", isNegatedOrAvoidScreenerVerdict(verdict))
        }
    }

    @Test
    fun `positive buy verdicts pass LAYAK filter and are not flagged as negated`() {
        val positiveCases = listOf(
            "LAYAK BELI",
            "BUY",
            "STRONG BUY",
            "ACCUMULATE",
            "CICIL / ACCUM"
        )
        for (verdict in positiveCases) {
            assertTrue("Expected $verdict to pass LAYAK filter", isPositiveScreenerBuyVerdict(verdict))
            assertFalse("Expected $verdict not to be flagged as negated", isNegatedOrAvoidScreenerVerdict(verdict))
        }
    }

    @Test
    fun `wait and blank verdicts are neither positive buy nor negated avoid`() {
        for (verdict in listOf("", "   ", "TUNGGU", "WAIT", "HOLD")) {
            assertFalse(isPositiveScreenerBuyVerdict(verdict))
            assertFalse(isNegatedOrAvoidScreenerVerdict(verdict))
        }
    }

    @Test
    fun `search query sanitization preserves spaces for multi-word company names`() {
        assertEquals("BANK CENTRAL", sanitizeScreenerSearchQuery("  Bank   Central"))
        assertEquals("TELKOM INDONESIA", sanitizeScreenerSearchQuery("telkom indonesia!@#"))
        assertEquals("BBCA.JK", sanitizeScreenerSearchQuery("bbca.jk"))
        assertEquals(24, sanitizeScreenerSearchQuery("A".repeat(40)).length)
    }
}
