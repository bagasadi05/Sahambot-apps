package com.example.domain

import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class SignalAlarmTier {
    LAYAK,
    TACTICAL
}

data class LayakAlarmCandidate(
    val ticker: String,
    val name: String,
    val tier: SignalAlarmTier,
    val verdict: String,
    val price: Double?,
    val powerScore: Int,
    val entryPrice: Double?,
    val stopLoss: Double?,
    val takeProfit1: Double?,
    val lotScaleLabel: String? = null,
    val isSyariah: Boolean = false
)

data class LayakAlarmEvaluationResult(
    val dateWib: String,
    val newlyQualified: List<LayakAlarmCandidate>,
    val updatedLedgerJson: String,
    val totalQualifyingToday: Int
)

object LayakAlarmEvaluator {
    private val wibTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Jakarta")
    private const val MONITOR_START_MINUTE = 8 * 60 + 45 // 08:45 WIB
    private const val MONITOR_END_MINUTE = 16 * 60 + 15  // 16:15 WIB

    private val alarmEligibleFcmTypes = setOf(
        "layak_alarm",
        "signal_alarm",
        "buy_signal"
    )

    private val nonAlarmReportFcmTypes = setOf(
        "morning_brief",
        "closing_brief",
        "report"
    )

    fun isIdxLiveMonitorWindowWib(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!IdxMarketHours.isTradingDayWib(nowMillis)) return false
        val cal = Calendar.getInstance(wibTimeZone).apply { timeInMillis = nowMillis }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return minuteOfDay in MONITOR_START_MINUTE..MONITOR_END_MINUTE
    }

    fun millisUntilNextMonitorWindowWib(nowMillis: Long = System.currentTimeMillis()): Long {
        if (isIdxLiveMonitorWindowWib(nowMillis)) return 0L
        val cal = Calendar.getInstance(wibTimeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, 8)
            set(Calendar.MINUTE, 45)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMillis) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        var guard = 0
        while (!IdxMarketHours.isTradingDayWib(cal.timeInMillis) && guard < 30) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
            guard++
        }
        return (cal.timeInMillis - nowMillis).coerceAtLeast(1_000L)
    }

    fun isLayakBuyVerdict(verdict: String?): Boolean {
        val upper = verdict?.trim()?.uppercase(Locale.US).orEmpty()
        if (upper.isEmpty()) return false
        if (
            upper.contains("WAIT") ||
            upper.contains("HINDARI") ||
            upper.contains("AVOID") ||
            upper.contains("SELL") ||
            upper.contains("TIDAK LAYAK") ||
            upper.contains("BELUM LAYAK")
        ) {
            return false
        }
        return upper.contains("BUY") ||
            upper.contains("ACCUMULATE") ||
            upper.contains("LAYAK")
    }

    fun parseLedgerEntries(rawJson: String?): Set<String> {
        val raw = rawJson?.trim().orEmpty()
        if (raw.length < 2 || !raw.startsWith("[") || !raw.endsWith("]")) {
            return emptySet()
        }
        val result = LinkedHashSet<String>()
        var i = 1
        val end = raw.length - 1
        while (i < end) {
            val ch = raw[i]
            if (ch == '"') {
                val sb = StringBuilder()
                i++
                var closed = false
                while (i < end) {
                    val c = raw[i]
                    if (c == '\\' && i + 1 < end) {
                        val next = raw[i + 1]
                        when (next) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            else -> sb.append(next)
                        }
                        i += 2
                    } else if (c == '"') {
                        closed = true
                        i++
                        break
                    } else {
                        sb.append(c)
                        i++
                    }
                }
                if (closed) {
                    val entry = sb.toString().trim()
                    if (isValidLedgerEntry(entry)) {
                        result.add(entry)
                    }
                }
            } else {
                i++
            }
        }
        return result
    }

    fun serializeLedgerEntries(entries: Set<String>): String {
        val cleaned = entries
            .asSequence()
            .map { it.trim() }
            .filter { isValidLedgerEntry(it) }
            .distinct()
            .sorted()
            .toList()
        if (cleaned.isEmpty()) return "[]"
        return cleaned.joinToString(separator = ",", prefix = "[", postfix = "]") { entry ->
            "\"${escapeJsonString(entry)}\""
        }
    }

    fun evaluate(
        items: List<ScreenerItemDto>,
        regime: RegimeResponse?,
        screenerRegime: String? = null,
        includeTactical: Boolean = false,
        previousLedgerJson: String? = null,
        dateWib: String = IdxMarketHours.formatDateWib()
    ): LayakAlarmEvaluationResult {
        val cleanDate = dateWib.trim().ifEmpty { IdxMarketHours.formatDateWib() }
        val todayPrefix = "$cleanDate|"

        // Prune stale dates != dateWib so ledger stays bounded daily.
        val todayLedger = parseLedgerEntries(previousLedgerJson)
            .filter { it.startsWith(todayPrefix) }
            .toMutableSet()

        val layakByTicker = LinkedHashMap<String, LayakAlarmCandidate>()
        for (item in items) {
            if (!isLayakBuyVerdict(item.verdict)) continue
            val cleanTicker = normalizeTicker(item.ticker)
            if (cleanTicker.isEmpty()) continue
            val score = item.powerScore ?: item.rawPower ?: 0
            val candidate = LayakAlarmCandidate(
                ticker = cleanTicker,
                name = item.name?.trim()?.takeIf { it.isNotEmpty() } ?: cleanTicker,
                tier = SignalAlarmTier.LAYAK,
                verdict = item.verdict?.trim().orEmpty(),
                price = item.price,
                powerScore = score,
                entryPrice = item.entryPrice,
                stopLoss = item.stopLoss,
                takeProfit1 = item.takeProfit1,
                lotScaleLabel = null,
                isSyariah = item.isSyariah
            )
            val existing = layakByTicker[cleanTicker]
            if (existing == null || candidate.powerScore > existing.powerScore) {
                layakByTicker[cleanTicker] = candidate
            }
        }

        val sortedLayak = layakByTicker.values.sortedWith(
            compareByDescending<LayakAlarmCandidate> { it.powerScore }
                .thenBy { it.ticker }
        )

        val tacticalList = if (includeTactical) {
            val tacticalSummary = TacticalCandidateEvaluator.evaluate(
                items = items,
                regime = regime,
                screenerRegime = screenerRegime
            )
            tacticalSummary.candidates.mapNotNull { tc ->
                val cleanTicker = normalizeTicker(tc.item.ticker)
                if (cleanTicker.isEmpty() || layakByTicker.containsKey(cleanTicker)) {
                    null
                } else {
                    LayakAlarmCandidate(
                        ticker = cleanTicker,
                        name = tc.item.name?.trim()?.takeIf { it.isNotEmpty() } ?: cleanTicker,
                        tier = SignalAlarmTier.TACTICAL,
                        verdict = tc.signalLabel,
                        price = tc.item.price,
                        powerScore = tc.effectiveRawPower,
                        entryPrice = tc.item.entryPrice,
                        stopLoss = tc.item.stopLoss,
                        takeProfit1 = tc.item.takeProfit1,
                        lotScaleLabel = tc.lotScaleLabel,
                        isSyariah = tc.item.isSyariah
                    )
                }
            }
        } else {
            emptyList()
        }

        val allQualifying = sortedLayak + tacticalList
        val newlyQualified = ArrayList<LayakAlarmCandidate>()
        for (candidate in allQualifying) {
            val ledgerKey = "$cleanDate|${candidate.ticker}|${candidate.tier.name}"
            if (todayLedger.add(ledgerKey)) {
                newlyQualified.add(candidate)
            }
        }

        return LayakAlarmEvaluationResult(
            dateWib = cleanDate,
            newlyQualified = newlyQualified,
            updatedLedgerJson = serializeLedgerEntries(todayLedger),
            totalQualifyingToday = allQualifying.size
        )
    }

    fun isFcmAlarmEligible(
        data: Map<String, String>,
        title: String?,
        body: String?
    ): Boolean {
        val explicitAlarm = data["alarm"]?.trim()?.lowercase(Locale.US)
        if (explicitAlarm == "true" || explicitAlarm == "1") return true
        if (explicitAlarm == "false" || explicitAlarm == "0") return false

        val messageType = data["type"]?.trim()?.lowercase(Locale.US).orEmpty()
        if (messageType in nonAlarmReportFcmTypes) return false
        if (messageType in alarmEligibleFcmTypes) return true

        if (isLayakBuyVerdict(data["verdict"]) || isLayakBuyVerdict(data["signal"])) {
            return true
        }
        if (isLayakBuyVerdict(title)) {
            return true
        }
        return false
    }

    fun buildAlarmNotificationContent(candidates: List<LayakAlarmCandidate>): Pair<String, String> {
        if (candidates.isEmpty()) {
            return "Sinyal Saham Layak • SahamBot Pro" to "Buka Screener untuk melihat kandidat saham hari ini."
        }
        val first = candidates.first()
        if (candidates.size == 1) {
            val tierLabel = if (first.tier == SignalAlarmTier.TACTICAL) {
                "Kandidat Taktis (${first.lotScaleLabel ?: "Risk-Off"})"
            } else {
                "Sinyal LAYAK (${first.verdict})"
            }
            val title = "ALARM $tierLabel: ${first.ticker}"
            val priceText = first.price?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { BeiPricing.formatPriceIdr(it) }
                ?: "-"
            val slText = first.stopLoss?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { " • SL ${BeiPricing.formatPriceIdr(it)}" }
                .orEmpty()
            val tpText = first.takeProfit1?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { " • TP1 ${BeiPricing.formatPriceIdr(it)}" }
                .orEmpty()
            val body = "${first.ticker} (${first.name}) $priceText • Power ${first.powerScore}$slText$tpText"
            return title to body
        }

        val layakCount = candidates.count { it.tier == SignalAlarmTier.LAYAK }
        val tacticalCount = candidates.count { it.tier == SignalAlarmTier.TACTICAL }
        val title = when {
            layakCount > 0 && tacticalCount > 0 ->
                "ALARM $layakCount Saham LAYAK + $tacticalCount Taktis Baru!"
            layakCount > 0 ->
                "ALARM $layakCount Saham Baru LAYAK BELI!"
            else ->
                "ALARM $tacticalCount Kandidat Taktis Baru!"
        }
        val summaryTickers = candidates.take(4).joinToString(", ") { cand ->
            val tag = if (cand.tier == SignalAlarmTier.TACTICAL) "Taktis" else cand.verdict
            "${cand.ticker} ($tag, P${cand.powerScore})"
        }
        val overflow = if (candidates.size > 4) " +${candidates.size - 4} lainnya" else ""
        val body = "Baru lolos filter: $summaryTickers$overflow. Ketuk untuk cek detail & rencana entry."
        return title to body
    }

    private fun normalizeTicker(raw: String): String =
        raw.trim().uppercase(Locale.US).removeSuffix(".JK")

    private fun isValidLedgerEntry(entry: String): Boolean {
        val parts = entry.split('|')
        return parts.size == 3 &&
            parts[0].isNotBlank() &&
            parts[1].isNotBlank() &&
            parts[2].isNotBlank()
    }

    private fun escapeJsonString(value: String): String {
        val sb = StringBuilder(value.length)
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
