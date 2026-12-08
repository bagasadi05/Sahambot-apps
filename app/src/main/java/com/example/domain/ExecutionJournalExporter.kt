package com.example.domain

import com.example.data.local.RealizedTradeEntity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Ringkasan performa eksekusi bulanan dari Jurnal Realisasi (Execution Journal).
 * Seluruh metrik numerik dijaga dengan `.isFinite()` agar aman dari NaN/Infinity.
 */
data class MonthlyExecutionSummary(
    val monthLabel: String,
    val tradeCount: Int,
    val winCount: Int,
    val winRatePct: Double,
    val profitFactor: Double,
    val totalNetPnlIdr: Double,
    val avgRMultiple: Double?,
    val avgSlippagePct: Double?,
    val avgMaePct: Double?,
    val avgMfePct: Double?,
    val avgAlphaVsIhsgPct: Double?,
    val bestTicker: String?,
    val worstTicker: String?
)

/**
 * Pure Kotlin helper untuk analitik bulanan Execution Journal dan ekspor CSV RFC-4180.
 */
object ExecutionJournalExporter {

    const val UTF8_BOM: String = "\uFEFF"
    const val CRLF: String = "\r\n"
    private const val MAX_PROFIT_FACTOR: Double = 99.99
    private val MONTH_PREFIX_REGEX = Regex("^(\\d{4}-\\d{2})")
    private val WIB_TIMEZONE: TimeZone = TimeZone.getTimeZone("Asia/Jakarta")
    private val FORMULA_PREFIX_CHARS = charArrayOf('=', '+', '-', '@', '\t', '\r')

    val CSV_HEADERS: List<String> = listOf(
        "id",
        "ticker",
        "name",
        "is_syariah",
        "lots",
        "entry_price",
        "exit_price",
        "buy_cost_idr",
        "sell_proceeds_net_idr",
        "realized_pnl_idr",
        "realized_pnl_pct",
        "buy_date_wib",
        "sell_date_wib",
        "signal_price",
        "slippage_pct",
        "mae_pct",
        "mfe_pct",
        "r_multiple",
        "alpha_vs_ihsg_pct",
        "initial_stop_loss",
        "thesis_summary",
        "notes"
    )

    /**
     * Mengelompokkan transaksi terealisasi per bulan (`YYYY-MM`, terbaru lebih dulu)
     * dan menghitung metrik eksekusi bulanan dengan proteksi `.isFinite()`.
     */
    fun computeMonthlySummaries(trades: List<RealizedTradeEntity>): List<MonthlyExecutionSummary> {
        if (trades.isEmpty()) return emptyList()

        val grouped = trades.groupBy { resolveMonthKey(it) }
        val sortedKeys = grouped.keys.sortedWith(
            compareBy<String> { it == "Unknown" }
                .thenByDescending { it }
        )

        return sortedKeys.map { monthKey ->
            val monthTrades = grouped[monthKey].orEmpty()
            val tradeCount = monthTrades.size
            var winCount = 0
            var grossProfitIdr = 0.0
            var grossLossIdr = 0.0
            var totalNetPnlIdr = 0.0

            val pnlByTicker = LinkedHashMap<String, Double>()

            for (trade in monthTrades) {
                val pnl = trade.realizedPnlIdr.finiteOr(0.0)
                totalNetPnlIdr += pnl
                if (pnl > 0.0) {
                    winCount++
                    grossProfitIdr += pnl
                } else if (pnl < 0.0) {
                    grossLossIdr += -pnl
                }
                val cleanTicker = trade.ticker.trim().uppercase(Locale.US)
                if (cleanTicker.isNotEmpty()) {
                    pnlByTicker[cleanTicker] = (pnlByTicker[cleanTicker] ?: 0.0) + pnl
                }
            }

            val winRatePct = if (tradeCount > 0) {
                ((winCount.toDouble() / tradeCount.toDouble()) * 100.0).finiteOr(0.0).coerceIn(0.0, 100.0)
            } else {
                0.0
            }

            val profitFactor = when {
                grossLossIdr <= 1e-6 -> if (grossProfitIdr > 0.0) MAX_PROFIT_FACTOR else 0.0
                else -> (grossProfitIdr / grossLossIdr).finiteOr(0.0).coerceIn(0.0, MAX_PROFIT_FACTOR)
            }

            val bestTicker = pnlByTicker.entries
                .sortedWith(compareByDescending<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
                .firstOrNull()
                ?.key
            val worstTicker = pnlByTicker.entries
                .sortedWith(compareBy<Map.Entry<String, Double>> { it.value }.thenBy { it.key })
                .firstOrNull()
                ?.key

            MonthlyExecutionSummary(
                monthLabel = monthKey,
                tradeCount = tradeCount,
                winCount = winCount,
                winRatePct = winRatePct,
                profitFactor = profitFactor,
                totalNetPnlIdr = totalNetPnlIdr.finiteOr(0.0),
                avgRMultiple = finiteAverageOrNull(monthTrades.map { it.rMultiple }),
                avgSlippagePct = finiteAverageOrNull(monthTrades.map { it.slippagePct }),
                avgMaePct = finiteAverageOrNull(monthTrades.map { it.maePct }),
                avgMfePct = finiteAverageOrNull(monthTrades.map { it.mfePct }),
                avgAlphaVsIhsgPct = finiteAverageOrNull(monthTrades.map { it.alphaVsIhsgPct }),
                bestTicker = bestTicker,
                worstTicker = worstTicker
            )
        }
    }

    /**
     * Mengekspor daftar [RealizedTradeEntity] menjadi string CSV RFC-4180 lengkap dengan
     * UTF-8 BOM dan seluruh 8 field Execution Journal (signal_price, slippage_pct, mae_pct,
     * mfe_pct, r_multiple, alpha_vs_ihsg_pct, initial_stop_loss, thesis_summary).
     */
    fun exportToCsv(
        trades: List<RealizedTradeEntity>,
        includeBom: Boolean = true
    ): String {
        val sb = StringBuilder()
        if (includeBom) {
            sb.append(UTF8_BOM)
        }
        sb.append(CSV_HEADERS.joinToString(",") { escapeCsvField(it) })
        sb.append(CRLF)

        for (trade in trades) {
            val row = listOf(
                trade.id.toString(),
                sanitizeCsvFormula(trade.ticker),
                sanitizeCsvFormula(trade.name),
                trade.isSyariah.toString(),
                trade.lots.toString(),
                formatFiniteDecimal(trade.entryPrice, 2),
                formatFiniteDecimal(trade.exitPrice, 2),
                formatFiniteDecimal(trade.buyCostIdr, 2),
                formatFiniteDecimal(trade.sellProceedsNetIdr, 2),
                formatFiniteDecimal(trade.realizedPnlIdr, 2),
                formatFiniteDecimal(trade.realizedPnlPct, 4),
                sanitizeCsvFormula(trade.buyDateWib),
                sanitizeCsvFormula(trade.sellDateWib),
                formatNullableFiniteDecimal(trade.signalPrice, 2),
                formatNullableFiniteDecimal(trade.slippagePct, 4),
                formatNullableFiniteDecimal(trade.maePct, 4),
                formatNullableFiniteDecimal(trade.mfePct, 4),
                formatNullableFiniteDecimal(trade.rMultiple, 4),
                formatNullableFiniteDecimal(trade.alphaVsIhsgPct, 4),
                formatNullableFiniteDecimal(trade.initialStopLoss, 2),
                sanitizeCsvFormula(trade.thesisSummary),
                sanitizeCsvFormula(trade.notes)
            )
            sb.append(row.joinToString(",") { escapeCsvField(it) })
            sb.append(CRLF)
        }
        return sb.toString()
    }

    /**
     * Mengubah label bulan `YYYY-MM` menjadi format ringkas Bahasa Indonesia (mis. `Des 2026`).
     */
    fun formatMonthLabelId(monthKey: String): String {
        val parts = monthKey.split("-")
        if (parts.size != 2) return monthKey
        val year = parts[0]
        val monthName = when (parts[1]) {
            "01" -> "Jan"
            "02" -> "Feb"
            "03" -> "Mar"
            "04" -> "Apr"
            "05" -> "Mei"
            "06" -> "Jun"
            "07" -> "Jul"
            "08" -> "Agu"
            "09" -> "Sep"
            "10" -> "Okt"
            "11" -> "Nov"
            "12" -> "Des"
            else -> return monthKey
        }
        return "$monthName $year"
    }

    /**
     * Memfilter daftar transaksi terealisasi agar hanya menyertakan transaksi pada bulan [monthLabel],
     * konsisten dengan pengelompokan pada [computeMonthlySummaries].
     */
    fun filterTradesForMonth(
        trades: List<RealizedTradeEntity>,
        monthLabel: String
    ): List<RealizedTradeEntity> = trades.filter { resolveMonthKey(it) == monthLabel }

    /**
     * Netralisasi CSV Formula Injection (CWE-1236) untuk kolom teks bebas.
     * Menambahkan awalan single-quote (`'`) jika karakter pertama atau karakter pertama setelah
     * whitespace adalah `=`, `+`, `-`, `@`, `\t`, atau `\r`.
     */
    fun sanitizeCsvFormula(value: String): String {
        if (value.isEmpty()) return value
        val first = value[0]
        val afterSpaces = value.trimStart(' ').firstOrNull()
        val firstNonWhitespace = value.firstOrNull { !it.isWhitespace() }
        val isDangerous = first in FORMULA_PREFIX_CHARS ||
            (afterSpaces != null && afterSpaces in FORMULA_PREFIX_CHARS) ||
            (firstNonWhitespace != null && firstNonWhitespace in FORMULA_PREFIX_CHARS)
        return if (isDangerous) "'$value" else value
    }

    /**
     * Escaping RFC-4180: bungkus dengan tanda kutip ganda jika mengandung koma, kutip ganda,
     * CR, atau LF, serta gandakan tanda kutip ganda di dalamnya.
     */
    fun escapeCsvField(value: String): String {
        val needsQuoting = value.any { it == ',' || it == '"' || it == '\r' || it == '\n' }
        if (!needsQuoting) return value
        return buildString(value.length + 2) {
            append('"')
            for (ch in value) {
                if (ch == '"') append("\"\"") else append(ch)
            }
            append('"')
        }
    }

    private fun resolveMonthKey(trade: RealizedTradeEntity): String {
        extractMonthPrefix(trade.sellDateWib)?.let { return it }
        extractMonthPrefix(trade.buyDateWib)?.let { return it }
        if (trade.closedAt > 0L) {
            return runCatching {
                SimpleDateFormat("yyyy-MM", Locale.US).apply {
                    timeZone = WIB_TIMEZONE
                }.format(Date(trade.closedAt))
            }.getOrDefault("Unknown")
        }
        return "Unknown"
    }

    private fun extractMonthPrefix(dateStr: String?): String? {
        val trimmed = dateStr?.trim().orEmpty()
        if (trimmed.length < 7) return null
        val match = MONTH_PREFIX_REGEX.find(trimmed) ?: return null
        val monthNum = match.groupValues[1].substring(5, 7).toIntOrNull() ?: return null
        return if (monthNum in 1..12) match.groupValues[1] else null
    }

    private fun finiteAverageOrNull(values: List<Double?>): Double? {
        var sum = 0.0
        var count = 0
        for (value in values) {
            if (value != null && value.isFinite()) {
                sum += value
                count++
            }
        }
        if (count == 0) return null
        val avg = sum / count.toDouble()
        return avg.takeIf { it.isFinite() }
    }

    private fun Double.finiteOr(fallback: Double): Double = if (this.isFinite()) this else fallback

    private fun formatFiniteDecimal(value: Double, decimals: Int): String {
        if (!value.isFinite()) return ""
        return String.format(Locale.US, "%.${decimals}f", value)
    }

    private fun formatNullableFiniteDecimal(value: Double?, decimals: Int): String {
        if (value == null || !value.isFinite()) return ""
        return String.format(Locale.US, "%.${decimals}f", value)
    }
}
