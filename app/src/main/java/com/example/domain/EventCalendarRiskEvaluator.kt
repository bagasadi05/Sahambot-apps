package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.remote.StockCalendarEventsDto
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.Locale

enum class CalendarEventSeverity(val labelId: String) {
    HIGH("Risiko Tinggi"),
    CAUTION("Perhatian"),
    INFO("Info")
}

@Immutable
data class CalendarRiskFlag(
    val type: String,
    val title: String,
    val dateWib: String? = null,
    val tradingDaysDelta: Int? = null,
    val severity: CalendarEventSeverity,
    val explanation: String
)

@Immutable
data class EventCalendarRiskResult(
    val dataStatus: DataAvailabilityStatus,
    val hasHighRiskEvent: Boolean,
    val hasCautionEvent: Boolean,
    val exDividendDateWib: String? = null,
    val exDividendTradingDays: Int? = null,
    val earningsDateWib: String? = null,
    val earningsTradingDays: Int? = null,
    val flags: List<CalendarRiskFlag> = emptyList(),
    val statusNote: String,
    val topWarningTitle: String? = null,
    val topWarningExplanation: String? = null
)

/**
 * Pure-JVM Event & Calendar Risk evaluator using IDX trading days in WIB (Asia/Jakarta).
 * Implements Master Plan Workstream 2C, Section 3.1, and Section 5.1 Level 2.
 */
object EventCalendarRiskEvaluator {

    const val EX_DIVIDEND_LOOKAHEAD_TRADING_DAYS = 5
    const val EX_DIVIDEND_LOOKBACK_TRADING_DAYS = -1
    const val EARNINGS_LOOKAHEAD_TRADING_DAYS = 7
    const val CALENDAR_FRESHNESS_MAX_AGE_MS = 24L * 60L * 60L * 1000L
    const val PARTIAL_SYNC_NOTE = "Kalender Yahoo belum tersinkron — cek pengumuman IDX"

    private val HMETD_REGEX = Regex("""\b(hmetd|pmhmetd|rights?\s+issue)\b""", RegexOption.IGNORE_CASE)
    private val REVERSE_SPLIT_REGEX = Regex("""\b(reverse\s+(stock\s+)?split|penggabungan\s+saham)\b""", RegexOption.IGNORE_CASE)
    private val TENDER_OFFER_REGEX = Regex("""\b(tender\s+offer|penawaran\s+tender)\b""", RegexOption.IGNORE_CASE)
    private val STOCK_SPLIT_REGEX = Regex("""\b(stock\s+split|pemecahan\s+saham)\b""", RegexOption.IGNORE_CASE)
    private val WARRANT_REGEX = Regex("""\b(waran|warrants?)\b""", RegexOption.IGNORE_CASE)

    fun evaluate(
        calendarEvents: StockCalendarEventsDto? = null,
        newsTitles: List<String> = emptyList(),
        warnings: List<String> = emptyList(),
        vetoReasons: List<String> = emptyList(),
        todayWib: LocalDate = LocalDate.now(IdxMarketHours.WIB_ZONE_ID),
        nowEpochMs: Long = System.currentTimeMillis()
    ): EventCalendarRiskResult {
        val flags = mutableListOf<CalendarRiskFlag>()
        val seenTypes = mutableSetOf<String>()

        // 1. Ex-Date Dividend check (H-5..H+1 trading days WIB -> delta in -1..5)
        val exDivDate = IdxMarketHours.parseIsoDateWib(calendarEvents?.exDividendDate)
        val exDivDelta = exDivDate?.let { IdxMarketHours.tradingDaysBetweenWib(todayWib, it) }
        val exDivIso = exDivDate?.toString()
        if (exDivDate != null && exDivDelta != null &&
            exDivDelta in EX_DIVIDEND_LOOKBACK_TRADING_DAYS..EX_DIVIDEND_LOOKAHEAD_TRADING_DAYS
        ) {
            val explanation = when {
                exDivDelta > 0 ->
                    "Waspada dividend trap: Ex-Date dividen tinggal $exDivDelta hari bursa lagi ($exDivIso WIB) — harga rawan gap turun saat ex-date."
                exDivDelta == 0 ->
                    "Waspada dividend trap: hari ini adalah Ex-Date dividen ($exDivIso WIB) — harga rawan gap turun mengikuti besaran dividen."
                else ->
                    "Waspada dividend trap: Ex-Date dividen baru lewat 1 hari bursa ($exDivIso WIB) — tekanan jual pasca-dividen masih rawan."
            }
            val countdownLabel = formatTradingDayBadge(exDivDelta)
            flags += CalendarRiskFlag(
                type = "EX_DIVIDEND",
                title = "Ex-Date Dividen ($countdownLabel WIB)",
                dateWib = exDivIso,
                tradingDaysDelta = exDivDelta,
                severity = CalendarEventSeverity.HIGH,
                explanation = explanation
            )
            seenTypes += "EX_DIVIDEND"
        }

        // 2. Earnings Date check (H-7..H0 trading days WIB -> delta in 0..7)
        val earningsDate = IdxMarketHours.parseIsoDateWib(calendarEvents?.earningsDateStart)
            ?: IdxMarketHours.parseIsoDateWib(calendarEvents?.earningsDateEnd)
        val earningsDelta = earningsDate?.let { IdxMarketHours.tradingDaysBetweenWib(todayWib, it) }
        val earningsIso = earningsDate?.toString()
        if (earningsDate != null && earningsDelta != null &&
            earningsDelta in 0..EARNINGS_LOOKAHEAD_TRADING_DAYS
        ) {
            val explanation = if (earningsDelta == 0) {
                "Waspada volatilitas rilis kinerja: jadwal earnings jatuh hari ini ($earningsIso WIB) — harga rawan lonjakan atau gap mendadak."
            } else {
                "Waspada volatilitas rilis kinerja: jadwal earnings tinggal $earningsDelta hari bursa lagi ($earningsIso WIB) — rawan gap harga pasca-rilis."
            }
            val countdownLabel = formatTradingDayBadge(earningsDelta)
            flags += CalendarRiskFlag(
                type = "EARNINGS",
                title = "Jadwal Earnings ($countdownLabel WIB)",
                dateWib = earningsIso,
                tradingDaysDelta = earningsDelta,
                severity = CalendarEventSeverity.HIGH,
                explanation = explanation
            )
            seenTypes += "EARNINGS"
        }

        // 3. Structured corporate actions from calendarEvents
        calendarEvents?.corporateActions.orEmpty().forEach { action ->
            val rawType = action.type?.trim()?.uppercase(Locale.US).orEmpty()
            val rawTitle = action.title?.trim().orEmpty()
            val combined = "$rawType $rawTitle"
            val actionDate = IdxMarketHours.parseIsoDateWib(action.date)
            val actionDelta = actionDate?.let { IdxMarketHours.tradingDaysBetweenWib(todayWib, it) }
            if (actionDelta != null && actionDelta < -10) return@forEach
            val actionIso = actionDate?.toString() ?: action.date?.trim()?.takeIf { it.isNotEmpty() }

            val classified = classifyCorporateAction(rawType, combined)
            if (classified != null && classified.typeKey !in seenTypes) {
                val (typeKey, defaultTitle, severity, baseExplanation) = classified
                val datePart = actionIso?.let { " ($it WIB)" }.orEmpty()
                flags += CalendarRiskFlag(
                    type = typeKey,
                    title = rawTitle.ifBlank { defaultTitle },
                    dateWib = actionIso,
                    tradingDaysDelta = actionDelta,
                    severity = severity,
                    explanation = "$baseExplanation$datePart"
                )
                seenTypes += typeKey
            }
        }

        // 4. Non-dividend corporate actions parsed from news titles, warnings, and vetoReasons
        val fallbackTexts = buildList {
            addAll(newsTitles)
            addAll(warnings)
            addAll(vetoReasons)
        }.map { it.trim() }.filter { it.isNotEmpty() }

        for (text in fallbackTexts) {
            val classified = classifyCorporateAction("", text)
            if (classified != null && classified.typeKey !in seenTypes) {
                val (typeKey, defaultTitle, severity, baseExplanation) = classified
                flags += CalendarRiskFlag(
                    type = typeKey,
                    title = defaultTitle,
                    dateWib = null,
                    tradingDaysDelta = null,
                    severity = severity,
                    explanation = "$baseExplanation Terdeteksi dari headline/peringatan: \"${text.take(90)}\"."
                )
                seenTypes += typeKey
            }
        }

        // 5. Determine explicit DataAvailabilityStatus (Section 3.1)
        val rawStatus = calendarEvents?.dataStatus?.trim()?.uppercase(Locale.US).orEmpty()
        val isCalendarFresh = calendarEvents != null && isFetchedWithin24h(calendarEvents.fetchedAt, nowEpochMs)
        val hasFallbackContext = fallbackTexts.isNotEmpty()

        val dataStatus = when {
            calendarEvents != null && rawStatus == "COMPLETE" && isCalendarFresh ->
                DataAvailabilityStatus.COMPLETE
            calendarEvents != null && rawStatus == "PARTIAL" && isCalendarFresh ->
                DataAvailabilityStatus.PARTIAL
            hasFallbackContext ->
                DataAvailabilityStatus.PARTIAL
            else ->
                DataAvailabilityStatus.UNAVAILABLE
        }

        val sortedFlags = flags.sortedWith(
            compareBy<CalendarRiskFlag> { severityRank(it.severity) }
                .thenBy { it.tradingDaysDelta ?: Int.MAX_VALUE }
                .thenBy { it.type }
        )

        val hasHigh = sortedFlags.any { it.severity == CalendarEventSeverity.HIGH }
        val hasCaution = sortedFlags.any { it.severity == CalendarEventSeverity.CAUTION }
        val topFlag = sortedFlags.firstOrNull {
            it.severity == CalendarEventSeverity.HIGH || it.severity == CalendarEventSeverity.CAUTION
        }

        val statusNote = when (dataStatus) {
            DataAvailabilityStatus.COMPLETE -> {
                if (sortedFlags.isEmpty()) {
                    "Kalender event tersinkron (WIB) — tidak ada jadwal dividen/earnings/aksi korporasi dekat."
                } else {
                    "Kalender event tersinkron (WIB) — ${sortedFlags.size} jadwal/aksi korporasi perlu diwaspadai."
                }
            }
            DataAvailabilityStatus.PARTIAL -> PARTIAL_SYNC_NOTE
            DataAvailabilityStatus.INSUFFICIENT_HISTORY,
            DataAvailabilityStatus.UNAVAILABLE ->
                "Kalender event tidak tersedia saat ini — cek keterbukaan informasi IDX secara manual."
        }

        return EventCalendarRiskResult(
            dataStatus = dataStatus,
            hasHighRiskEvent = hasHigh,
            hasCautionEvent = hasCaution,
            exDividendDateWib = exDivIso,
            exDividendTradingDays = exDivDelta,
            earningsDateWib = earningsIso,
            earningsTradingDays = earningsDelta,
            flags = sortedFlags,
            statusNote = statusNote,
            topWarningTitle = topFlag?.title,
            topWarningExplanation = topFlag?.explanation
        )
    }

    internal fun isFetchedWithin24h(fetchedAt: String?, nowEpochMs: Long): Boolean {
        val raw = fetchedAt?.trim().orEmpty()
        if (raw.isEmpty()) return true // Accept freshly-built DTOs without explicit timestamp
        val parsedMs = runCatching { OffsetDateTime.parse(raw).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
            ?: return false
        val ageMs = nowEpochMs - parsedMs
        return ageMs in -3_600_000L..CALENDAR_FRESHNESS_MAX_AGE_MS
    }

    private data class ActionMatch(
        val typeKey: String,
        val title: String,
        val severity: CalendarEventSeverity,
        val explanation: String
    )

    private fun classifyCorporateAction(rawType: String, text: String): ActionMatch? {
        return when {
            rawType == "HMETD" || rawType == "RIGHTS_ISSUE" || rawType == "HMETD_RIGHTS_ISSUE" ||
                HMETD_REGEX.containsMatchIn(text) ->
                ActionMatch(
                    typeKey = "HMETD_RIGHTS_ISSUE",
                    title = "Aksi Korporasi: HMETD / Rights Issue",
                    severity = CalendarEventSeverity.HIGH,
                    explanation = "Waspada dilusi & volatilitas harga teoritis akibat aksi HMETD / Rights Issue."
                )

            rawType == "REVERSE_SPLIT" || REVERSE_SPLIT_REGEX.containsMatchIn(text) ->
                ActionMatch(
                    typeKey = "REVERSE_SPLIT",
                    title = "Aksi Korporasi: Reverse Split",
                    severity = CalendarEventSeverity.HIGH,
                    explanation = "Reverse stock split sering memicu tekanan jual dan perubahan likuiditas signifikan."
                )

            rawType == "TENDER_OFFER" || TENDER_OFFER_REGEX.containsMatchIn(text) ->
                ActionMatch(
                    typeKey = "TENDER_OFFER",
                    title = "Aksi Korporasi: Tender Offer",
                    severity = CalendarEventSeverity.HIGH,
                    explanation = "Harga saham dapat bergerak ekstrem mendekati atau menjauhi harga penawaran tender offer."
                )

            rawType == "STOCK_SPLIT" || STOCK_SPLIT_REGEX.containsMatchIn(text) ->
                ActionMatch(
                    typeKey = "STOCK_SPLIT",
                    title = "Aksi Korporasi: Stock Split",
                    severity = CalendarEventSeverity.CAUTION,
                    explanation = "Perhatikan tanggal cum/ex stock split karena penyesuaian fraksi harga dapat memicu volatilitas jangka pendek."
                )

            rawType == "WARRANT" || WARRANT_REGEX.containsMatchIn(text) ->
                ActionMatch(
                    typeKey = "WARRANT",
                    title = "Aksi Korporasi: Waran",
                    severity = CalendarEventSeverity.CAUTION,
                    explanation = "Penerbitan atau jatuh tempo waran berpotensi menimbulkan dilusi saham dan tekanan suplai."
                )

            else -> null
        }
    }

    private fun formatTradingDayBadge(delta: Int): String = when {
        delta > 0 -> "H-$delta"
        delta == 0 -> "H0"
        else -> "H+${-delta}"
    }

    private fun severityRank(severity: CalendarEventSeverity): Int = when (severity) {
        CalendarEventSeverity.HIGH -> 0
        CalendarEventSeverity.CAUTION -> 1
        CalendarEventSeverity.INFO -> 2
    }
}
