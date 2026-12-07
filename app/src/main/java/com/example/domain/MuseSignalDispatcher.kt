package com.example.domain

import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.TrackerRecordRequest
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure selection, deduplication, and payload-building rules for asynchronous
 * SahamBot APK -> Backend (/api/tracker/record) -> Muse cloud agent polling.
 *
 * Dispatch rule (Brief 5 Des 2026):
 * - Select top [DEFAULT_TOP_N] (8, within 5..10) candidates by descending PowerScore
 *   regardless of verdict, PLUS every BUY-verdict signal even if outside top N.
 * - Dispatch ONLY when a signal is new, its verdict changed, or a fresh trading bar
 *   (`priceTime` date) arrived — never re-send identical scan results.
 */
object MuseSignalDispatcher {
    const val DEFAULT_TOP_N: Int = 8
    const val MAX_LEDGER_ENTRIES: Int = 500
    const val LEDGER_RETENTION_MS: Long = 14L * 24L * 60L * 60L * 1000L

    private val BUY_VERDICTS: Set<String> = setOf(
        "BUY",
        "STRONG_BUY",
        "STRONG BUY",
        "BELI",
        "LAYAK"
    )

    private val moshi: Moshi = Moshi.Builder().build()

    @JsonClass(generateAdapter = true)
    data class SentEntry(
        val verdict: String,
        val priceDate: String,
        val sentAtMillis: Long
    )

    enum class DispatchReason {
        NEW_TICKER,
        VERDICT_CHANGED,
        NEW_PRICE_DATE
    }

    sealed class DetailDedupDecision {
        data class Dispatch(
            val reason: DispatchReason,
            val previousEntry: SentEntry? = null
        ) : DetailDedupDecision()

        data class AlreadySent(val entry: SentEntry) : DetailDedupDecision()
    }

    fun normalizeTicker(raw: String?): String =
        raw.orEmpty().trim().uppercase(Locale.US).removeSuffix(".JK")

    fun normalizeVerdict(raw: String?): String =
        raw.orEmpty().trim().uppercase(Locale.US)

    fun isBuyVerdict(verdict: String?): Boolean =
        normalizeVerdict(verdict) in BUY_VERDICTS

    /**
     * Extract canonical YYYY-MM-DD date portion from ISO/date priceTime strings
     * so intraday timestamp jitter on the same bar does not cause duplicate sends.
     */
    fun normalizePriceDate(priceTime: String?): String {
        val cleaned = priceTime.orEmpty().trim()
        if (cleaned.isEmpty()) return ""
        return if (cleaned.length >= 10 && cleaned[4] == '-' && cleaned[7] == '-') {
            cleaned.substring(0, 10)
        } else {
            cleaned
        }
    }

    /**
     * Format epoch milliseconds as ISO-8601 WIB (+07:00), e.g. 2026-12-05T10:15:00+07:00.
     * Compatible with Android API 24+.
     */
    fun formatWibIso(epochMillis: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
        return "${sdf.format(Date(epochMillis))}+07:00"
    }

    /**
     * Format epoch milliseconds as compact WIB display string, e.g. "07 Dec 10:15 WIB".
     * Compatible with Android API 24+.
     */
    fun formatWibDisplay(epochMillis: Long): String {
        val sdf = SimpleDateFormat("dd MMM HH:mm 'WIB'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        }
        return sdf.format(Date(epochMillis))
    }

    /**
     * Select Top [topN] items by descending PowerScore (any verdict) UNION all BUY-verdict items
     * even outside top N. Deduplicated by normalized ticker and ordered by PowerScore descending.
     */
    fun selectCandidates(
        items: List<ScreenerItemDto>,
        topN: Int = DEFAULT_TOP_N
    ): List<ScreenerItemDto> {
        val safeTopN = topN.coerceIn(1, 50)
        val validUnique = linkedMapOf<String, ScreenerItemDto>()
        for (item in items) {
            val ticker = normalizeTicker(item.ticker)
            if (ticker.isBlank()) continue
            val existing = validUnique[ticker]
            if (existing == null || (item.powerScore ?: Int.MIN_VALUE) > (existing.powerScore ?: Int.MIN_VALUE)) {
                validUnique[ticker] = item
            }
        }

        val sorted = validUnique.values.sortedWith(
            compareByDescending<ScreenerItemDto> { it.powerScore ?: Int.MIN_VALUE }
                .thenBy { normalizeTicker(it.ticker) }
        )

        val topTickers = sorted
            .filter { it.powerScore != null }
            .take(safeTopN)
            .mapTo(linkedSetOf()) { normalizeTicker(it.ticker) }

        return sorted.filter { item ->
            val ticker = normalizeTicker(item.ticker)
            ticker in topTickers || isBuyVerdict(item.verdict)
        }
    }

    fun normalizeServerScope(serverScope: String?): String =
        serverScope.orEmpty().trim().trimEnd('/').lowercase(Locale.US)

    fun ledgerKey(ticker: String?, serverScope: String = ""): String {
        val cleanTicker = normalizeTicker(ticker)
        if (cleanTicker.isBlank()) return ""
        val cleanScope = normalizeServerScope(serverScope)
        return if (cleanScope.isEmpty()) cleanTicker else "$cleanScope|$cleanTicker"
    }

    /**
     * Return only candidates that are new, changed verdict, or have a newer price date
     * compared to [ledger] (scoped to [serverScope] when provided).
     */
    fun filterNewOrChanged(
        candidates: List<ScreenerItemDto>,
        ledger: Map<String, SentEntry>,
        fallbackPriceTime: String? = null,
        serverScope: String = ""
    ): List<ScreenerItemDto> {
        return candidates.filter { item ->
            val key = ledgerKey(item.ticker, serverScope)
            if (key.isBlank()) return@filter false
            val prev = ledger[key] ?: return@filter true
            val currentVerdict = normalizeVerdict(item.verdict)
            if (currentVerdict != prev.verdict) return@filter true
            val currentPriceDate = normalizePriceDate(item.asOf ?: fallbackPriceTime)
            if (currentPriceDate.isNotEmpty() && prev.priceDate.isNotEmpty() && currentPriceDate != prev.priceDate) {
                return@filter true
            }
            false
        }
    }

    /**
     * Evaluate whether a single [StockDetailResponse] should be dispatched to Muse or skipped
     * because an identical signal (same ticker, verdict, and trading bar date) is already in [ledger].
     */
    fun evaluateDetailDispatch(
        detail: StockDetailResponse,
        ledger: Map<String, SentEntry>,
        fallbackPriceTime: String? = null,
        serverScope: String = ""
    ): DetailDedupDecision {
        val key = ledgerKey(detail.ticker, serverScope)
        val prev = ledger[key]
            ?: return DetailDedupDecision.Dispatch(DispatchReason.NEW_TICKER)
        val currentVerdict = normalizeVerdict(detail.cek?.verdict)
        if (currentVerdict != prev.verdict) {
            return DetailDedupDecision.Dispatch(DispatchReason.VERDICT_CHANGED, prev)
        }
        val curDate = normalizePriceDate(detail.asOf ?: fallbackPriceTime)
        if (curDate.isNotEmpty() && prev.priceDate.isNotEmpty() && curDate != prev.priceDate) {
            return DetailDedupDecision.Dispatch(DispatchReason.NEW_PRICE_DATE, prev)
        }
        return DetailDedupDecision.AlreadySent(prev)
    }

    const val TRACKER_SCHEMA_VERSION: String = "1.1"

    fun buildRecordRequest(
        item: ScreenerItemDto,
        regime: String?,
        fallbackPriceTime: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): TrackerRecordRequest {
        val cleanTicker = normalizeTicker(item.ticker)
        val priceTime = item.asOf?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackPriceTime?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRegime = regime?.trim()?.takeIf { it.isNotEmpty() }
        val cleanVetoReasons = item.vetoReasons
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return TrackerRecordRequest(
            ticker = cleanTicker,
            verdict = item.verdict?.trim()?.takeIf { it.isNotEmpty() },
            powerScore = item.powerScore,
            currentPrice = item.price?.takeIf { it.isFinite() && it > 0.0 },
            entryPrice = (item.entryPrice ?: item.price)?.takeIf { it.isFinite() && it > 0.0 },
            stopLoss = item.stopLoss?.takeIf { it.isFinite() && it > 0.0 },
            takeProfit1 = item.takeProfit1?.takeIf { it.isFinite() && it > 0.0 },
            regime = cleanRegime,
            signalTime = formatWibIso(nowMillis),
            priceTime = priceTime,
            rawPower = item.rawPower,
            vetoReasons = cleanVetoReasons,
            appRegime = cleanRegime,
            schemaVersion = TRACKER_SCHEMA_VERSION
        )
    }

    fun buildRecordRequest(
        detail: StockDetailResponse,
        regime: String?,
        fallbackPriceTime: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): TrackerRecordRequest {
        val cleanTicker = normalizeTicker(detail.ticker)
        val priceTime = detail.asOf?.trim()?.takeIf { it.isNotEmpty() }
            ?: fallbackPriceTime?.trim()?.takeIf { it.isNotEmpty() }
        val cleanRegime = regime?.trim()?.takeIf { it.isNotEmpty() }
        val cleanVetoReasons = detail.powerScore?.vetoReasons
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
        return TrackerRecordRequest(
            ticker = cleanTicker,
            verdict = detail.cek?.verdict?.trim()?.takeIf { it.isNotEmpty() },
            powerScore = detail.powerScore?.pct,
            currentPrice = detail.price?.takeIf { it.isFinite() && it > 0.0 },
            entryPrice = (detail.levels?.entryPullbackMa20 ?: detail.price)?.takeIf { it.isFinite() && it > 0.0 },
            stopLoss = detail.levels?.sl1xAtr?.takeIf { it.isFinite() && it > 0.0 },
            takeProfit1 = detail.levels?.tp1?.takeIf { it.isFinite() && it > 0.0 },
            regime = cleanRegime,
            signalTime = formatWibIso(nowMillis),
            priceTime = priceTime,
            rawPower = detail.powerScore?.rawPower,
            vetoReasons = cleanVetoReasons,
            appRegime = cleanRegime,
            schemaVersion = TRACKER_SCHEMA_VERSION
        )
    }

    fun updateLedger(
        previous: Map<String, SentEntry>,
        sentItems: List<TrackerRecordRequest>,
        nowMillis: Long = System.currentTimeMillis(),
        serverScope: String = ""
    ): Map<String, SentEntry> {
        val cutoff = nowMillis - LEDGER_RETENTION_MS
        val merged = linkedMapOf<String, SentEntry>()
        for ((k, v) in previous) {
            if (v.sentAtMillis >= cutoff) {
                merged[k] = v
            }
        }
        for (req in sentItems) {
            val key = ledgerKey(req.ticker, serverScope)
            if (key.isBlank()) continue
            merged[key] = SentEntry(
                verdict = normalizeVerdict(req.verdict),
                priceDate = normalizePriceDate(req.priceTime),
                sentAtMillis = nowMillis
            )
        }
        if (merged.size <= MAX_LEDGER_ENTRIES) return merged
        return merged.entries
            .sortedByDescending { it.value.sentAtMillis }
            .take(MAX_LEDGER_ENTRIES)
            .associate { it.key to it.value }
    }

    fun parseLedgerJson(rawJson: String?): Map<String, SentEntry> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            val mapType = Types.newParameterizedType(Map::class.java, String::class.java, SentEntry::class.java)
            val adapter = moshi.adapter<Map<String, SentEntry>>(mapType)
            adapter.fromJson(rawJson).orEmpty()
        }.getOrDefault(emptyMap())
    }

    fun serializeLedgerJson(ledger: Map<String, SentEntry>): String {
        val mapType = Types.newParameterizedType(Map::class.java, String::class.java, SentEntry::class.java)
        val adapter = moshi.adapter<Map<String, SentEntry>>(mapType)
        return adapter.toJson(ledger)
    }
}
