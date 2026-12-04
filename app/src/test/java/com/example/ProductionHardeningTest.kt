package com.example

import com.example.data.remote.CircuitBreakerState
import com.example.data.remote.RateLimitCircuitBreaker
import com.example.data.remote.TtlStaleCache
import com.example.domain.IdxSyariahUniverse
import com.example.security.DiagnosticSanitizer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProductionHardeningTest {

    @After
    fun tearDown() {
        IdxSyariahUniverse.applyOverrides(emptyMap())
    }

    @Test
    fun ttlStaleCache_servesFreshThenStaleThenExpires() {
        var now = 1_000_000L
        val cache = TtlStaleCache<String, String>(
            maxEntries = 2,
            freshTtlMs = 5_000L,
            staleTtlMs = 30_000L,
            clock = { now }
        )

        cache.put("BBCA", "9800")
        assertEquals("9800", cache.getFresh("BBCA"))

        // Advance past fresh TTL but inside stale window
        now += 10_000L
        assertNull(cache.getFresh("BBCA"))
        assertEquals("9800", cache.getStaleIfAvailable("BBCA"))

        // Advance past stale TTL
        now += 25_000L
        assertNull(cache.getStaleIfAvailable("BBCA"))
    }

    @Test
    fun ttlStaleCache_evictsLeastRecentlyUsed() {
        var now = 1_000L
        val cache = TtlStaleCache<String, Int>(
            maxEntries = 2,
            freshTtlMs = 60_000L,
            staleTtlMs = 120_000L,
            clock = { now }
        )
        cache.put("A", 1)
        cache.put("B", 2)
        // Touch A so B becomes least recently used
        assertEquals(1, cache.getFresh("A"))
        cache.put("C", 3)

        assertEquals(2, cache.size())
        assertEquals(1, cache.getFresh("A"))
        assertNull(cache.getFresh("B"))
        assertEquals(3, cache.getFresh("C"))
    }

    @Test
    fun circuitBreaker_tripsAndRecoversViaHalfOpen() {
        var now = 100_000L
        val breaker = RateLimitCircuitBreaker(
            failureThreshold = 3,
            baseCooldownMs = 20_000L,
            maxCooldownMs = 60_000L,
            clock = { now }
        )

        assertEquals(CircuitBreakerState.CLOSED, breaker.state())
        assertTrue(breaker.allowRequest())

        breaker.recordRateLimitOrServerFailure()
        breaker.recordRateLimitOrServerFailure()
        assertEquals(CircuitBreakerState.CLOSED, breaker.state())

        // 3rd consecutive failure opens circuit
        breaker.recordRateLimitOrServerFailure()
        assertEquals(CircuitBreakerState.OPEN_COOLDOWN, breaker.state())
        assertFalse(breaker.allowRequest())
        assertEquals(20L, breaker.cooldownRemainingSec())

        // After cooldown elapses, enters HALF_OPEN and allows probe
        now += 21_000L
        assertEquals(CircuitBreakerState.HALF_OPEN, breaker.state())
        assertTrue(breaker.allowRequest())

        // Success closes circuit again
        breaker.recordSuccess()
        assertEquals(CircuitBreakerState.CLOSED, breaker.state())
        assertEquals(0L, breaker.cooldownRemainingSec())
    }

    @Test
    fun circuitBreaker_respectsCappedRetryAfter() {
        val now = 500_000L
        val breaker = RateLimitCircuitBreaker(
            failureThreshold = 3,
            baseCooldownMs = 20_000L,
            maxCooldownMs = 60_000L,
            clock = { now }
        )

        breaker.recordRateLimitOrServerFailure(retryAfterSec = 300L)
        assertEquals(CircuitBreakerState.OPEN_COOLDOWN, breaker.state())
        // Capped at maxCooldownMs = 60s
        assertEquals(60L, breaker.cooldownRemainingSec())
    }

    @Test
    fun diagnosticSanitizer_redactsSecretsTokensAndEmails() {
        val raw = "Auth failed Authorization: Bearer eyJhbGciOi.secretToken123 api_key=AIzaSySecret123 crumb=abc999 user=trader.test@example.com"
        val sanitized = DiagnosticSanitizer.sanitize(raw)

        assertFalse(sanitized.contains("eyJhbGciOi"))
        assertFalse(sanitized.contains("AIzaSySecret123"))
        assertFalse(sanitized.contains("abc999"))
        assertFalse(sanitized.contains("trader.test@example.com"))
        assertTrue(sanitized.contains("[REDACTED]"))
        assertTrue(sanitized.contains("[EMAIL_REDACTED]"))
    }

    @Test
    fun idxUniverse_fullUniverseContainsBothSyariahAndNonSyariahBlueChips() {
        val full = IdxSyariahUniverse.effectiveFullIdxUniverse()
        val syariahOnly = IdxSyariahUniverse.effectiveSyariahUniverse()

        val fullByTicker = full.associateBy { it.ticker }
        assertNotNull(fullByTicker["BBCA"])
        assertNotNull(fullByTicker["BBRI"])
        assertNotNull(fullByTicker["BMRI"])
        assertNotNull(fullByTicker["BBNI"])
        assertNotNull(fullByTicker["BRIS"])
        assertNotNull(fullByTicker["TLKM"])

        assertFalse(fullByTicker["BBCA"]!!.isSyariah)
        assertFalse(fullByTicker["BBRI"]!!.isSyariah)
        assertTrue(fullByTicker["BRIS"]!!.isSyariah)
        assertTrue(fullByTicker["TLKM"]!!.isSyariah)

        // Syariah-only universe must never include non-Syariah tickers
        assertTrue(syariahOnly.all { it.isSyariah })
        assertTrue(syariahOnly.none { it.ticker == "BBCA" })
        assertTrue(full.size > syariahOnly.size)

        // Verify user overrides apply consistently to both universes
        IdxSyariahUniverse.applyOverrides(mapOf("BBCA" to true, "BRIS" to false))
        assertTrue(IdxSyariahUniverse.effectiveFullIdxUniverse().first { it.ticker == "BBCA" }.isSyariah)
        assertFalse(IdxSyariahUniverse.effectiveFullIdxUniverse().first { it.ticker == "BRIS" }.isSyariah)
        assertTrue(IdxSyariahUniverse.effectiveSyariahUniverse().any { it.ticker == "BBCA" })
        assertTrue(IdxSyariahUniverse.effectiveSyariahUniverse().none { it.ticker == "BRIS" })
    }
}
