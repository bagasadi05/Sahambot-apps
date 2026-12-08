package com.example.domain

import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class IdxMarketSession(val label: String, val isOpen: Boolean) {
    PRE_OPEN("Pra-Pembukaan", false),
    SESSION_1("Bursa Buka • Sesi I", true),
    LUNCH_BREAK("Istirahat Siang", false),
    SESSION_2("Bursa Buka • Sesi II", true),
    CLOSED("Bursa Tutup • EOD", false)
}

object IdxMarketHours {
    val WIB_ZONE_ID: ZoneId = ZoneId.of("Asia/Jakarta")
    private val wibTimeZone: TimeZone = TimeZone.getTimeZone("Asia/Jakarta")

    /**
     * Kalender hari libur bursa BEI (XIDX) 2025-2027 (Hari Libur Nasional & Cuti Bersama Bursa).
     */
    private val idxHolidays: Set<String> = setOf(
        // 2025
        "2025-01-01", "2025-01-27", "2025-01-28", "2025-01-29",
        "2025-03-28", "2025-03-31", "2025-04-01", "2025-04-02", "2025-04-03", "2025-04-04", "2025-04-07",
        "2025-04-18", "2025-05-01", "2025-05-12", "2025-05-13", "2025-05-29", "2025-05-30",
        "2025-06-06", "2025-06-09", "2025-06-27", "2025-08-18", "2025-09-05", "2025-12-25", "2025-12-26",
        // 2026
        "2026-01-01", "2026-01-16", "2026-02-16", "2026-02-17",
        "2026-03-18", "2026-03-19", "2026-03-20", "2026-03-23", "2026-03-24",
        "2026-04-03", "2026-05-01", "2026-05-14", "2026-05-15", "2026-05-27", "2026-05-28",
        "2026-06-01", "2026-06-16", "2026-08-17", "2026-08-25", "2026-12-24", "2026-12-25",
        // 2027
        "2027-01-01", "2027-02-08", "2027-03-09", "2027-03-10", "2027-03-11", "2027-03-12",
        "2027-03-26", "2027-05-06", "2027-05-17", "2027-06-01", "2027-08-17", "2027-12-24", "2027-12-25"
    )

    fun formatDateWib(millis: Long = System.currentTimeMillis()): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = wibTimeZone }
        return sdf.format(millis)
    }

    fun isHolidayWib(dateWib: String): Boolean = idxHolidays.contains(dateWib.trim())

    fun isTradingDayWib(nowMillis: Long = System.currentTimeMillis()): Boolean {
        val cal = Calendar.getInstance(wibTimeZone).apply { timeInMillis = nowMillis }
        val day = cal.get(Calendar.DAY_OF_WEEK)
        if (day == Calendar.SATURDAY || day == Calendar.SUNDAY) return false
        return !isHolidayWib(formatDateWib(nowMillis))
    }

    fun isTradingDayWib(dateWib: String): Boolean {
        val millis = parseDateWibMillis(dateWib) ?: return false
        return isTradingDayWib(millis)
    }

    fun parseDateWibMillis(dateWib: String): Long? {
        return runCatching {
            val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = wibTimeZone
                isLenient = false
            }
            sdf.parse(dateWib.trim())?.time
        }.getOrNull()
    }

    /**
     * Menghitung jumlah hari bursa BEI (XIDX) antara startDateWib (eksklusif) hingga endDateWib (inklusif).
     */
    fun tradingDaysBetween(startDateWib: String, endDateWib: String): Int {
        val startMs = parseDateWibMillis(startDateWib) ?: return 0
        val endMs = parseDateWibMillis(endDateWib) ?: return 0
        if (endMs <= startMs) return 0
        val cal = Calendar.getInstance(wibTimeZone).apply { timeInMillis = startMs }
        var count = 0
        var guard = 0
        while (cal.timeInMillis < endMs && guard < 1500) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
            if (isTradingDayWib(cal.timeInMillis)) {
                count++
            }
            guard++
        }
        return count
    }

    fun isTradingDayWib(date: LocalDate): Boolean {
        val dow = date.dayOfWeek
        if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) return false
        return !idxHolidays.contains(date.toString())
    }

    fun parseIsoDateWib(raw: String?): LocalDate? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.length < 10) return null
        val datePart = trimmed.substring(0, 10)
        return runCatching { LocalDate.parse(datePart) }.getOrNull()
    }

    /**
     * Pure-JVM signed IDX trading days between [fromDate] and [toDate] in Asia/Jakarta (WIB),
     * skipping Saturdays, Sundays, and IDX market holidays (2025-2027).
     * Returns positive if [toDate] is in the future, 0 if same trading day, negative if in the past.
     */
    fun tradingDaysBetweenWib(fromDate: LocalDate, toDate: LocalDate): Int {
        if (fromDate == toDate) return 0
        val forward = toDate.isAfter(fromDate)
        var cursor = if (forward) fromDate else toDate
        val target = if (forward) toDate else fromDate
        var count = 0
        var guard = 0
        while (cursor.isBefore(target) && guard < 2000) {
            cursor = cursor.plusDays(1)
            if (isTradingDayWib(cursor)) {
                count++
            }
            guard++
        }
        return if (forward) count else -count
    }

    /**
     * Pure-JVM signed IDX trading days between [fromEpochMs] and [toEpochMs] converted to WIB (Asia/Jakarta).
     */
    fun tradingDaysBetweenWib(fromEpochMs: Long, toEpochMs: Long): Int {
        val fromDate = Instant.ofEpochMilli(fromEpochMs).atZone(WIB_ZONE_ID).toLocalDate()
        val toDate = Instant.ofEpochMilli(toEpochMs).atZone(WIB_ZONE_ID).toLocalDate()
        return tradingDaysBetweenWib(fromDate, toDate)
    }

    /**
     * Menambahkan [tradingDays] hari bursa XIDX dari [startDateWib].
     */
    fun addTradingDaysWib(startDateWib: String, tradingDays: Int): String {
        val startMs = parseDateWibMillis(startDateWib) ?: return startDateWib
        val cal = Calendar.getInstance(wibTimeZone).apply { timeInMillis = startMs }
        var added = 0
        var guard = 0
        while (added < tradingDays && guard < 1500) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
            if (isTradingDayWib(cal.timeInMillis)) {
                added++
            }
            guard++
        }
        return formatDateWib(cal.timeInMillis)
    }

    /**
     * Menghitung delay (ms) menuju jadwal laporan bursa berikutnya pada jam [hourWib]:[minuteWib] WIB,
     * otomatis melewati akhir pekan dan hari libur resmi BEI (XIDX).
     */
    fun nextTradingScheduleDelayMillis(
        hourWib: Int,
        minuteWib: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val cal = Calendar.getInstance(wibTimeZone).apply {
            timeInMillis = nowMillis
            set(Calendar.HOUR_OF_DAY, hourWib)
            set(Calendar.MINUTE, minuteWib)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        if (cal.timeInMillis <= nowMillis + 30_000L) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
        }
        var guard = 0
        while (!isTradingDayWib(cal.timeInMillis) && guard < 30) {
            cal.add(Calendar.DAY_OF_MONTH, 1)
            guard++
        }
        return (cal.timeInMillis - nowMillis).coerceAtLeast(60_000L)
    }

    fun currentSession(nowMillis: Long = System.currentTimeMillis()): IdxMarketSession {
        if (!isTradingDayWib(nowMillis)) return IdxMarketSession.CLOSED
        val cal = Calendar.getInstance(wibTimeZone).apply { timeInMillis = nowMillis }
        val isFriday = cal.get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val session1End = if (isFriday) (11 * 60 + 30) else (12 * 60)
        val session2Start = if (isFriday) (14 * 60) else (13 * 60 + 30)
        return when {
            minuteOfDay in (8 * 60 + 45) until (9 * 60) -> IdxMarketSession.PRE_OPEN
            minuteOfDay in (9 * 60) until session1End -> IdxMarketSession.SESSION_1
            minuteOfDay in session1End until session2Start -> IdxMarketSession.LUNCH_BREAK
            minuteOfDay in session2Start until (16 * 60) -> IdxMarketSession.SESSION_2
            else -> IdxMarketSession.CLOSED
        }
    }

    /**
     * Returns true during BEI regular market hours plus a 15-minute closing settlement window
     * (Mon-Fri 09:00..16:15 WIB on non-holiday XIDX trading days).
     */
    fun isAlertMonitoringWindowWib(nowMillis: Long = System.currentTimeMillis()): Boolean {
        if (!isTradingDayWib(nowMillis)) return false
        val cal = Calendar.getInstance(wibTimeZone).apply { timeInMillis = nowMillis }
        val minuteOfDay = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return minuteOfDay in (9 * 60)..(16 * 60 + 15)
    }

    fun isMarketOpenNow(nowMillis: Long = System.currentTimeMillis()): Boolean =
        currentSession(nowMillis).isOpen
}
