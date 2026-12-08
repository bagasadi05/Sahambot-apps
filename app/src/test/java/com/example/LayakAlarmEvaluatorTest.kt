package com.example

import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.domain.LayakAlarmEvaluator
import com.example.domain.SignalAlarmTier
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LayakAlarmEvaluatorTest {

    private val wibTz: TimeZone = TimeZone.getTimeZone("Asia/Jakarta")
    private val bearishRegimeVeto = "Regime IHSG BEARISH: mode defensif, tahan beli agresif"

    private fun wibMillis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        return Calendar.getInstance(wibTz).apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month - 1)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun item(
        ticker: String,
        verdict: String? = "BUY",
        powerScore: Int? = 78,
        rawPower: Int? = 78,
        vetoReasons: List<String> = emptyList(),
        rsIhsg20d: Double? = 4.2,
        price: Double? = 3200.0
    ) = ScreenerItemDto(
        ticker = ticker,
        name = "PT $ticker Tbk",
        isSyariah = true,
        price = price,
        verdict = verdict,
        powerScore = powerScore,
        rawPower = rawPower,
        vetoCapped = vetoReasons.isNotEmpty(),
        vetoReasons = vetoReasons,
        entryPrice = price,
        stopLoss = price?.times(0.95),
        takeProfit1 = price?.times(1.10),
        rsIhsg20d = rsIhsg20d,
        netRiskReward = 2.0
    )

    @Test
    fun isIdxLiveMonitorWindowWib_enforcesTradingDaysAnd0845To1615Wib() {
        // Tuesday 2026-12-08 (normal IDX trading day)
        assertFalse(LayakAlarmEvaluator.isIdxLiveMonitorWindowWib(wibMillis(2026, 12, 8, 8, 44)))
        assertTrue(LayakAlarmEvaluator.isIdxLiveMonitorWindowWib(wibMillis(2026, 12, 8, 8, 45)))
        assertTrue(LayakAlarmEvaluator.isIdxLiveMonitorWindowWib(wibMillis(2026, 12, 8, 12, 30)))
        assertTrue(LayakAlarmEvaluator.isIdxLiveMonitorWindowWib(wibMillis(2026, 12, 8, 16, 15)))
        assertFalse(LayakAlarmEvaluator.isIdxLiveMonitorWindowWib(wibMillis(2026, 12, 8, 16, 16)))

        // Saturday 2026-12-12 & Sunday 2026-12-13
        assertFalse(LayakAlarmEvaluator.isIdxLiveMonitorWindowWib(wibMillis(2026, 12, 12, 10, 0)))
        assertFalse(LayakAlarmEvaluator.isIdxLiveMonitorWindowWib(wibMillis(2026, 12, 13, 10, 0)))

        // Official IDX Holiday: 2026-12-25 (Friday, Christmas)
        assertFalse(LayakAlarmEvaluator.isIdxLiveMonitorWindowWib(wibMillis(2026, 12, 25, 10, 0)))
    }

    @Test
    fun millisUntilNextMonitorWindowWib_returnsZeroInsideWindowAndSkipsWeekendAndHolidays() {
        // Inside window -> 0L
        assertEquals(0L, LayakAlarmEvaluator.millisUntilNextMonitorWindowWib(wibMillis(2026, 12, 8, 10, 15)))

        // Same trading day before 08:45 -> 30 minutes
        val tuesday0815 = wibMillis(2026, 12, 8, 8, 15)
        assertEquals(30L * 60_000L, LayakAlarmEvaluator.millisUntilNextMonitorWindowWib(tuesday0815))

        // Friday 2026-12-11 16:45 WIB -> next is Monday 2026-12-14 08:45 WIB (64 hours)
        val friday1645 = wibMillis(2026, 12, 11, 16, 45)
        val monday0845 = wibMillis(2026, 12, 14, 8, 45)
        assertEquals(monday0845 - friday1645, LayakAlarmEvaluator.millisUntilNextMonitorWindowWib(friday1645))

        // Wednesday 2026-12-23 17:00 WIB -> skips 2026-12-24 & 2026-12-25 (holidays) & 26-27 (weekend) -> Monday 2026-12-28 08:45
        val wedDec23 = wibMillis(2026, 12, 23, 17, 0)
        val monDec28 = wibMillis(2026, 12, 28, 8, 45)
        assertEquals(monDec28 - wedDec23, LayakAlarmEvaluator.millisUntilNextMonitorWindowWib(wedDec23))
    }

    @Test
    fun isLayakBuyVerdict_acceptsBuyAccumulateLayakAndRejectsWaitAvoidSell() {
        assertTrue(LayakAlarmEvaluator.isLayakBuyVerdict("BUY"))
        assertTrue(LayakAlarmEvaluator.isLayakBuyVerdict("STRONG BUY"))
        assertTrue(LayakAlarmEvaluator.isLayakBuyVerdict("ACCUMULATE"))
        assertTrue(LayakAlarmEvaluator.isLayakBuyVerdict("LAYAK"))
        assertTrue(LayakAlarmEvaluator.isLayakBuyVerdict("LAYAK BELI"))

        assertFalse(LayakAlarmEvaluator.isLayakBuyVerdict("WAIT"))
        assertFalse(LayakAlarmEvaluator.isLayakBuyVerdict("WAIT / BUY ON WEAKNESS"))
        assertFalse(LayakAlarmEvaluator.isLayakBuyVerdict("HINDARI"))
        assertFalse(LayakAlarmEvaluator.isLayakBuyVerdict("AVOID"))
        assertFalse(LayakAlarmEvaluator.isLayakBuyVerdict("SELL"))
        assertFalse(LayakAlarmEvaluator.isLayakBuyVerdict("TIDAK LAYAK"))
        assertFalse(LayakAlarmEvaluator.isLayakBuyVerdict("BELUM LAYAK"))
        assertFalse(LayakAlarmEvaluator.isLayakBuyVerdict(""))
        assertFalse(LayakAlarmEvaluator.isLayakBuyVerdict(null))
    }

    @Test
    fun ledgerSerializeAndParse_roundTripsDeterministicallyAndHandlesMalformedInput() {
        assertEquals(emptySet<String>(), LayakAlarmEvaluator.parseLedgerEntries(null))
        assertEquals(emptySet<String>(), LayakAlarmEvaluator.parseLedgerEntries(""))
        assertEquals(emptySet<String>(), LayakAlarmEvaluator.parseLedgerEntries("{invalid}"))
        assertEquals("[]", LayakAlarmEvaluator.serializeLedgerEntries(emptySet()))

        val entries = setOf("2026-12-08|TLKM|LAYAK", "2026-12-08|BBCA|LAYAK", "2026-12-08|ICBP|TACTICAL")
        val json = LayakAlarmEvaluator.serializeLedgerEntries(entries)
        assertEquals(
            """["2026-12-08|BBCA|LAYAK","2026-12-08|ICBP|TACTICAL","2026-12-08|TLKM|LAYAK"]""",
            json
        )
        assertEquals(entries, LayakAlarmEvaluator.parseLedgerEntries(json))
    }

    @Test
    fun evaluate_detectsNewLayakDeduplicatesSameDayAndPrunesStaleDates() {
        val bullRegime = RegimeResponse(status = "BULLISH", label = "Risk-On", exposureScale = 1.0)
        val items = listOf(
            item("TLKM.JK", verdict = "BUY", powerScore = 82),
            item("ICBP", verdict = "ACCUMULATE", powerScore = 74),
            item("ASII", verdict = "WAIT", powerScore = 60),
            item("BUMI", verdict = "HINDARI", powerScore = 30)
        )
        val yesterdayLedger = LayakAlarmEvaluator.serializeLedgerEntries(
            setOf("2026-12-07|TLKM|LAYAK", "2026-12-07|OLD1|LAYAK")
        )

        val pass1 = LayakAlarmEvaluator.evaluate(
            items = items,
            regime = bullRegime,
            screenerRegime = "BULLISH",
            includeTactical = false,
            previousLedgerJson = yesterdayLedger,
            dateWib = "2026-12-08"
        )
        assertEquals("2026-12-08", pass1.dateWib)
        assertEquals(2, pass1.totalQualifyingToday)
        assertEquals(listOf("TLKM", "ICBP"), pass1.newlyQualified.map { it.ticker })
        assertTrue(pass1.newlyQualified.all { it.tier == SignalAlarmTier.LAYAK })
        // Stale 2026-12-07 entries must be pruned
        val parsedLedger1 = LayakAlarmEvaluator.parseLedgerEntries(pass1.updatedLedgerJson)
        assertFalse(parsedLedger1.any { it.startsWith("2026-12-07|") })
        assertEquals(setOf("2026-12-08|TLKM|LAYAK", "2026-12-08|ICBP|LAYAK"), parsedLedger1)

        // Second pass on same day with same items -> zero newly qualified (no spam)
        val pass2 = LayakAlarmEvaluator.evaluate(
            items = items,
            regime = bullRegime,
            screenerRegime = "BULLISH",
            includeTactical = false,
            previousLedgerJson = pass1.updatedLedgerJson,
            dateWib = "2026-12-08"
        )
        assertEquals(2, pass2.totalQualifyingToday)
        assertTrue(pass2.newlyQualified.isEmpty())

        // Third pass on same day with one new BUY -> only new ticker fires
        val pass3 = LayakAlarmEvaluator.evaluate(
            items = items + item("KLBF", verdict = "LAYAK BELI", powerScore = 79),
            regime = bullRegime,
            screenerRegime = "BULLISH",
            includeTactical = false,
            previousLedgerJson = pass2.updatedLedgerJson,
            dateWib = "2026-12-08"
        )
        assertEquals(3, pass3.totalQualifyingToday)
        assertEquals(listOf("KLBF"), pass3.newlyQualified.map { it.ticker })
    }

    @Test
    fun evaluate_includesTacticalCandidatesOnlyWhenEnabledInRiskOffRegime() {
        val bearRegime = RegimeResponse(status = "BEARISH", label = "Bearish / Defensif", exposureScale = 0.40)
        val items = listOf(
            item("TLKM", verdict = "BUY", powerScore = 80, rawPower = 80, vetoReasons = emptyList()),
            item("ICBP", verdict = "WAIT", powerScore = 58, rawPower = 76, vetoReasons = listOf(bearishRegimeVeto), rsIhsg20d = 6.0)
        )

        val withoutTactical = LayakAlarmEvaluator.evaluate(
            items = items,
            regime = bearRegime,
            screenerRegime = "BEARISH",
            includeTactical = false,
            previousLedgerJson = null,
            dateWib = "2026-12-08"
        )
        assertEquals(1, withoutTactical.totalQualifyingToday)
        assertEquals(listOf("TLKM"), withoutTactical.newlyQualified.map { it.ticker })

        val withTactical = LayakAlarmEvaluator.evaluate(
            items = items,
            regime = bearRegime,
            screenerRegime = "BEARISH",
            includeTactical = true,
            previousLedgerJson = withoutTactical.updatedLedgerJson,
            dateWib = "2026-12-08"
        )
        assertEquals(2, withTactical.totalQualifyingToday)
        assertEquals(1, withTactical.newlyQualified.size)
        assertEquals("ICBP", withTactical.newlyQualified.first().ticker)
        assertEquals(SignalAlarmTier.TACTICAL, withTactical.newlyQualified.first().tier)
        assertEquals("50% LOT", withTactical.newlyQualified.first().lotScaleLabel)
    }

    @Test
    fun isFcmAlarmEligible_routesLayakAndExplicitAlarmWhileExcludingReports() {
        assertTrue(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("alarm" to "true"), "Info", "Body"))
        assertFalse(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("alarm" to "false", "verdict" to "BUY"), "BUY TLKM", "Body"))
        assertTrue(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("type" to "layak_alarm"), "SahamBot", "Body"))
        assertTrue(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("type" to "signal_alarm"), "SahamBot", "Body"))
        assertTrue(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("type" to "buy_signal"), "SahamBot", "Body"))
        assertTrue(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("verdict" to "BUY"), "Alert", "Body"))
        assertTrue(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("signal" to "ACCUMULATE"), "Alert", "Body"))

        // Scheduled brief reports should NOT trigger insistent alarm even if title mentions BUY
        assertFalse(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("type" to "morning_brief"), "Laporan Pagi BUY", "Body"))
        assertFalse(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("type" to "closing_brief"), "Penutupan LAYAK", "Body"))
        assertFalse(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("type" to "report"), "Laporan", "Body"))

        // Regular non-buy alert
        assertFalse(LayakAlarmEvaluator.isFcmAlarmEligible(mapOf("type" to "sl_tp_breach", "verdict" to "WAIT"), "Stop Loss", "Body"))
    }
}
