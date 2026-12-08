package com.example

import com.example.data.remote.StockCalendarEventsDto
import com.example.data.remote.StockCorporateActionDto
import com.example.domain.CalendarEventSeverity
import com.example.domain.DataAvailabilityStatus
import com.example.domain.EventCalendarRiskEvaluator
import com.example.domain.IdxMarketHours
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EventCalendarRiskEvaluatorTest {

    @Test
    fun tradingDaysBetweenWib_skipsWeekendsAndIdxHolidaysAndReturnsSignedDelta() {
        // 2026-12-23 (Wed) -> 2026-12-28 (Mon): Dec 24 & Dec 25 are IDX holidays, Dec 26-27 weekend -> only Dec 28 = 1 trading day
        val wed = LocalDate.of(2026, 12, 23)
        val mon = LocalDate.of(2026, 12, 28)

        assertEquals(1, IdxMarketHours.tradingDaysBetweenWib(wed, mon))
        assertEquals(-1, IdxMarketHours.tradingDaysBetweenWib(mon, wed))
        assertEquals(0, IdxMarketHours.tradingDaysBetweenWib(wed, wed))

        // Epoch overload in Asia/Jakarta WIB
        val wedMs = ZonedDateTime.of(2026, 12, 23, 10, 0, 0, 0, IdxMarketHours.WIB_ZONE_ID).toInstant().toEpochMilli()
        val monMs = ZonedDateTime.of(2026, 12, 28, 15, 0, 0, 0, IdxMarketHours.WIB_ZONE_ID).toInstant().toEpochMilli()
        assertEquals(1, IdxMarketHours.tradingDaysBetweenWib(wedMs, monMs))
        assertEquals(-1, IdxMarketHours.tradingDaysBetweenWib(monMs, wedMs))
    }

    @Test
    fun evaluate_exDividendWithinH5ToHPlus1TradingDaysWib_flagsHighDividendTrap() {
        val today = LocalDate.of(2026, 12, 9) // Wednesday
        val nowMs = ZonedDateTime.of(2026, 12, 9, 9, 0, 0, 0, IdxMarketHours.WIB_ZONE_ID).toInstant().toEpochMilli()
        // 2 trading days ahead: Dec 10 (Thu), Dec 11 (Fri)
        val dto = StockCalendarEventsDto(
            ticker = "ITMG",
            dataStatus = "COMPLETE",
            exDividendDate = "2026-12-11",
            fetchedAt = "2026-12-09T08:00:00+07:00"
        )

        val result = EventCalendarRiskEvaluator.evaluate(
            calendarEvents = dto,
            todayWib = today,
            nowEpochMs = nowMs
        )

        assertEquals(DataAvailabilityStatus.COMPLETE, result.dataStatus)
        assertTrue(result.hasHighRiskEvent)
        assertEquals(2, result.exDividendTradingDays)
        val exFlag = result.flags.first { it.type == "EX_DIVIDEND" }
        assertEquals(CalendarEventSeverity.HIGH, exFlag.severity)
        assertTrue(exFlag.explanation.contains("dividend trap", ignoreCase = true))
    }

    @Test
    fun evaluate_earningsWithinH7TradingDaysWib_flagsHighRisk() {
        val today = LocalDate.of(2026, 12, 9) // Wed
        val nowMs = ZonedDateTime.of(2026, 12, 9, 9, 0, 0, 0, IdxMarketHours.WIB_ZONE_ID).toInstant().toEpochMilli()
        // 5 trading days ahead: Dec 10, 11, 14, 15, 16
        val dto = StockCalendarEventsDto(
            ticker = "BBCA",
            dataStatus = "COMPLETE",
            earningsDateStart = "2026-12-16",
            fetchedAt = "2026-12-09T08:30:00+07:00"
        )

        val result = EventCalendarRiskEvaluator.evaluate(
            calendarEvents = dto,
            todayWib = today,
            nowEpochMs = nowMs
        )

        assertEquals(DataAvailabilityStatus.COMPLETE, result.dataStatus)
        assertTrue(result.hasHighRiskEvent)
        assertEquals(5, result.earningsTradingDays)
        assertTrue(result.flags.any { it.type == "EARNINGS" && it.severity == CalendarEventSeverity.HIGH })
    }

    @Test
    fun evaluate_corporateActionsFromDtoAndNews_classifiesHighAndCautionAccurately() {
        val today = LocalDate.of(2026, 12, 9)
        val nowMs = ZonedDateTime.of(2026, 12, 9, 9, 0, 0, 0, IdxMarketHours.WIB_ZONE_ID).toInstant().toEpochMilli()
        val dto = StockCalendarEventsDto(
            ticker = "FREN",
            dataStatus = "COMPLETE",
            corporateActions = listOf(
                StockCorporateActionDto(type = "REVERSE_SPLIT", title = "Reverse Split 1:100", date = "2026-12-15", severity = "HIGH"),
                StockCorporateActionDto(type = "WARRANT", title = "Waran Seri III", date = "2026-12-20", severity = "CAUTION")
            ),
            fetchedAt = "2026-12-09T08:00:00+07:00"
        )

        val result = EventCalendarRiskEvaluator.evaluate(
            calendarEvents = dto,
            newsTitles = listOf("Emiten umumkan rencana Rights Issue HMETD bulan depan"),
            todayWib = today,
            nowEpochMs = nowMs
        )

        assertTrue(result.hasHighRiskEvent)
        assertTrue(result.hasCautionEvent)
        assertTrue(result.flags.any { it.type == "REVERSE_SPLIT" && it.severity == CalendarEventSeverity.HIGH })
        assertTrue(result.flags.any { it.type == "HMETD_RIGHTS_ISSUE" && it.severity == CalendarEventSeverity.HIGH })
        assertTrue(result.flags.any { it.type == "WARRANT" && it.severity == CalendarEventSeverity.CAUTION })
    }

    @Test
    fun evaluate_missingCalendarWithNewsFallback_returnsPartialWithHonestSyncNote() {
        val result = EventCalendarRiskEvaluator.evaluate(
            calendarEvents = null,
            newsTitles = listOf("Perseroan menjadwalkan Stock Split 1:5 pekan depan"),
            todayWib = LocalDate.of(2026, 12, 9)
        )

        assertEquals(DataAvailabilityStatus.PARTIAL, result.dataStatus)
        assertEquals(EventCalendarRiskEvaluator.PARTIAL_SYNC_NOTE, result.statusNote)
        assertFalse(result.hasHighRiskEvent)
        assertTrue(result.hasCautionEvent)
        assertTrue(result.flags.any { it.type == "STOCK_SPLIT" && it.severity == CalendarEventSeverity.CAUTION })
    }

    @Test
    fun evaluate_noCalendarAndNoNews_returnsUnavailable() {
        val result = EventCalendarRiskEvaluator.evaluate(
            calendarEvents = null,
            newsTitles = emptyList(),
            warnings = emptyList(),
            vetoReasons = emptyList(),
            todayWib = LocalDate.of(2026, 12, 9)
        )

        assertEquals(DataAvailabilityStatus.UNAVAILABLE, result.dataStatus)
        assertFalse(result.hasHighRiskEvent)
        assertFalse(result.hasCautionEvent)
        assertTrue(result.flags.isEmpty())
    }
}
