package com.example.data.remote

import java.util.LinkedHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

enum class CircuitBreakerState(val label: String) {
    CLOSED("Normal"),
    OPEN_COOLDOWN("Cooldown Rate-Limit"),
    HALF_OPEN("Uji Pemulihan")
}

data class MarketDataHealthSnapshot(
    val cacheHits: Int,
    val cacheMisses: Int,
    val staleFallbacks: Int,
    val networkErrors: Int,
    val circuitState: CircuitBreakerState,
    val cooldownRemainingSec: Long,
    val lastSuccessAtMillis: Long?,
    val lastErrorSummary: String?
) {
    val cacheHitRatePct: Int
        get() {
            val total = cacheHits + cacheMisses
            return if (total <= 0) 0 else ((cacheHits * 100.0) / total).toInt().coerceIn(0, 100)
        }
}

/**
 * Thread-safe bounded LRU cache supporting both fresh TTL reads and stale-if-error fallback
 * so transient upstream rate limits (HTTP 429) or network blips never blank out the UI.
 */
class TtlStaleCache<K, V>(
    private val maxEntries: Int,
    private val freshTtlMs: Long,
    private val staleTtlMs: Long,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private data class Entry<V>(
        val value: V,
        val storedAtMs: Long
    )

    private val lock = Any()
    private val map = object : LinkedHashMap<K, Entry<V>>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>?): Boolean {
            return size > maxEntries
        }
    }

    fun getFresh(key: K): V? = synchronized(lock) {
        val entry = map[key] ?: return null
        val age = (clock() - entry.storedAtMs).coerceAtLeast(0L)
        if (age <= freshTtlMs) entry.value else null
    }

    fun getStaleIfAvailable(key: K): V? = synchronized(lock) {
        val entry = map[key] ?: return null
        val age = (clock() - entry.storedAtMs).coerceAtLeast(0L)
        if (age <= staleTtlMs) {
            entry.value
        } else {
            map.remove(key)
            null
        }
    }

    fun put(key: K, value: V) = synchronized(lock) {
        map[key] = Entry(value = value, storedAtMs = clock())
    }

    fun size(): Int = synchronized(lock) { map.size }

    fun clear() = synchronized(lock) { map.clear() }
}

/**
 * Lightweight rate-limit circuit breaker for upstream Yahoo Finance endpoints.
 * Prevents hammering the host during HTTP 429 / 5xx bursts and allows graceful stale-cache serving.
 */
class RateLimitCircuitBreaker(
    private val failureThreshold: Int = 3,
    private val baseCooldownMs: Long = 25_000L,
    private val maxCooldownMs: Long = 120_000L,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val consecutiveFailures = AtomicInteger(0)
    private val openUntilMs = AtomicLong(0L)
    private val tripCount = AtomicInteger(0)

    fun state(): CircuitBreakerState {
        val until = openUntilMs.get()
        if (until <= 0L) return CircuitBreakerState.CLOSED
        val now = clock()
        return if (now < until) CircuitBreakerState.OPEN_COOLDOWN else CircuitBreakerState.HALF_OPEN
    }

    fun cooldownRemainingSec(): Long {
        val remaining = openUntilMs.get() - clock()
        return if (remaining > 0L) (remaining + 999L) / 1000L else 0L
    }

    fun allowRequest(): Boolean {
        return state() != CircuitBreakerState.OPEN_COOLDOWN
    }

    fun recordSuccess() {
        consecutiveFailures.set(0)
        tripCount.set(0)
        openUntilMs.set(0L)
    }

    fun recordRateLimitOrServerFailure(retryAfterSec: Long? = null) {
        val failures = consecutiveFailures.incrementAndGet()
        if (retryAfterSec != null && retryAfterSec > 0L) {
            val cappedMs = min(retryAfterSec * 1000L, maxCooldownMs)
            openUntilMs.set(clock() + cappedMs)
            return
        }
        if (failures >= failureThreshold) {
            val trips = tripCount.incrementAndGet()
            val multiplier = 1L shl (trips - 1).coerceAtMost(3)
            val cooldown = min(baseCooldownMs * multiplier, maxCooldownMs)
            openUntilMs.set(clock() + cooldown)
        }
    }

    fun reset() {
        consecutiveFailures.set(0)
        tripCount.set(0)
        openUntilMs.set(0L)
    }
}
