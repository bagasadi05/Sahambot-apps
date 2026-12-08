package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.remote.CandleDto
import com.example.data.remote.StockbitOrderbookDto
import java.util.Locale

enum class LiquiditySeverity {
    OK,
    CAUTION,
    CRITICAL
}

@Immutable
data class LiquidityGuardResult(
    val dataStatus: DataAvailabilityStatus,
    val severity: LiquiditySeverity,
    val adtv20dIdr: Double? = null,
    val bidAskSpreadPct: Double? = null,
    val isFcaOrPpk: Boolean = false,
    val isUmaOrSuspended: Boolean = false,
    val isArbGapRisk: Boolean = false,
    val criticalReasons: List<String> = emptyList(),
    val cautionReasons: List<String> = emptyList(),
    val hasMergedCriticalAlert: Boolean = false,
    val alertTitle: String? = null,
    val explanation: String
)

/**
 * Pure-JVM Liquidity & Tradeability Guard implementing Master Plan Section 4.3, 5.1 & 8.2–8.3.
 * - Canonical ADTV 20D = mean(close * volume) over last 20 valid daily candles.
 * - < Rp2B -> CRITICAL, Rp2B..Rp5B -> CAUTION.
 * - Stockbit orderbook bid-ask spread > 1.5% -> CAUTION.
 * - FCA/PPK, UMA/Suspensi, ARB Gap Risk -> Level-1 CRITICAL.
 * - Merges >= 2 Level-1 CRITICAL conditions into 1 unified "Tidak Layak Ditradingkan" alert.
 */
object LiquidityTradeabilityGuard {

    const val ADTV_WINDOW_DAYS = 20
    const val ADTV_CRITICAL_IDR = 2_000_000_000.0
    const val ADTV_CAUTION_IDR = 5_000_000_000.0
    const val SPREAD_CAUTION_PCT = 1.5
    const val MERGED_CRITICAL_TITLE = "Tidak Layak Ditradingkan"

    private val UMA_SUSPENSION_KEYWORDS = listOf(
        "uma",
        "unusual market activity",
        "suspensi",
        "suspend",
        "delisting"
    )

    fun computeAdtv20dIdr(candles: List<CandleDto>): Double? {
        val valid = candles.mapNotNull { c ->
            val close = c.close?.takeIf { it.isFinite() && it > 0.0 } ?: return@mapNotNull null
            val vol = c.volume?.takeIf { it >= 0L } ?: return@mapNotNull null
            close * vol.toDouble()
        }.takeLast(ADTV_WINDOW_DAYS)
        if (valid.isEmpty()) return null
        val avg = valid.average()
        return avg.takeIf { it.isFinite() }
    }

    fun computeBidAskSpreadPct(orderbook: StockbitOrderbookDto?): Double? {
        if (orderbook == null) return null
        val bestBid = orderbook.bids
            .mapNotNull { it.price.takeIf { p -> p.isFinite() && p > 0.0 } }
            .maxOrNull()
        val bestOffer = orderbook.offers
            .mapNotNull { it.price.takeIf { p -> p.isFinite() && p > 0.0 } }
            .minOrNull()
        if (bestBid == null || bestOffer == null || bestOffer < bestBid) return null
        val mid = (bestBid + bestOffer) / 2.0
        if (mid <= 0.0) return null
        val spread = ((bestOffer - bestBid) / mid) * 100.0
        return spread.takeIf { it.isFinite() }
    }

    fun isUmaOrSuspended(
        board: String?,
        warnings: List<String> = emptyList(),
        vetoReasons: List<String> = emptyList()
    ): Boolean {
        val corpus = (listOfNotNull(board) + warnings + vetoReasons)
            .joinToString(" ")
            .lowercase(Locale.US)
        if (corpus.isBlank()) return false
        return UMA_SUSPENSION_KEYWORDS.any { keyword ->
            if (keyword == "uma") {
                Regex("""\buma\b""").containsMatchIn(corpus)
            } else {
                corpus.contains(keyword)
            }
        }
    }

    fun evaluate(
        candles: List<CandleDto>,
        board: String? = null,
        orderbook: StockbitOrderbookDto? = null,
        warnings: List<String> = emptyList(),
        vetoReasons: List<String> = emptyList(),
        arbGapRisk: Boolean = false
    ): LiquidityGuardResult {
        val adtv = computeAdtv20dIdr(candles)
        val spreadPct = computeBidAskSpreadPct(orderbook)
        val isFca = BeiPricing.isFcaBoard(board)
        val isUmaSusp = isUmaOrSuspended(board, warnings, vetoReasons)

        val criticalReasons = mutableListOf<String>()
        val cautionReasons = mutableListOf<String>()

        if (isFca) {
            criticalReasons += "Masuk Papan Pemantauan Khusus (FCA/PPK, batas ARB 10%)"
        }
        if (isUmaSusp) {
            criticalReasons += "Status UMA / Suspensi bursa terdeteksi"
        }
        if (adtv != null && adtv < ADTV_CRITICAL_IDR) {
            criticalReasons += "Likuiditas sangat rendah (ADTV 20D ${formatBillions(adtv)} < Rp 2 M)"
        } else if (adtv != null && adtv < ADTV_CAUTION_IDR) {
            cautionReasons += "Likuiditas tipis (ADTV 20D ${formatBillions(adtv)} < Rp 5 M) — rawan slippage"
        }
        if (arbGapRisk) {
            criticalReasons += "Risiko ARB Gap (jarak Stop Loss mendekati batas ARB)"
        }
        if (spreadPct != null && spreadPct > SPREAD_CAUTION_PCT) {
            cautionReasons += "Bid-Ask Spread lebar (${String.format(Locale.US, "%.2f%%", spreadPct)} > 1,5%)"
        }

        val dataStatus = when {
            adtv != null && spreadPct != null -> DataAvailabilityStatus.COMPLETE
            adtv != null || isFca || isUmaSusp || arbGapRisk -> DataAvailabilityStatus.PARTIAL
            else -> DataAvailabilityStatus.UNAVAILABLE
        }

        val severity = when {
            criticalReasons.isNotEmpty() -> LiquiditySeverity.CRITICAL
            cautionReasons.isNotEmpty() -> LiquiditySeverity.CAUTION
            else -> LiquiditySeverity.OK
        }

        val hasMerged = criticalReasons.size >= 2
        val alertTitle = when {
            hasMerged -> MERGED_CRITICAL_TITLE
            criticalReasons.size == 1 -> when {
                isFca -> "Papan Pemantauan Khusus (FCA/PPK)"
                isUmaSusp -> "Status UMA / Suspensi Bursa"
                adtv != null && adtv < ADTV_CRITICAL_IDR -> "Likuiditas Sangat Rendah (< Rp 2 M)"
                else -> "Risiko ARB Gap Kritis"
            }
            cautionReasons.isNotEmpty() -> "Waspada Likuiditas & Spread"
            else -> null
        }

        val explanation = when {
            hasMerged -> {
                val bullets = criticalReasons.joinToString("; ")
                "Tidak layak ditradingkan karena ${criticalReasons.size} risiko kritis aktif bersamaan: $bullets."
            }
            criticalReasons.size == 1 ->
                "Peringatan kritis likuiditas/papan: ${criticalReasons.first()}."
            cautionReasons.isNotEmpty() ->
                "Perhatikan eksekusi order: ${cautionReasons.joinToString("; ")}."
            dataStatus == DataAvailabilityStatus.UNAVAILABLE ->
                "Data likuiditas 20 hari belum tersedia; pastikan volume harian memadai sebelum entry."
            else ->
                "Likuiditas transaksi memadai (ADTV 20D ${adtv?.let { formatBillions(it) } ?: "N/A"}) tanpa bendera FCA/UMA."
        }

        return LiquidityGuardResult(
            dataStatus = dataStatus,
            severity = severity,
            adtv20dIdr = adtv,
            bidAskSpreadPct = spreadPct,
            isFcaOrPpk = isFca,
            isUmaOrSuspended = isUmaSusp,
            isArbGapRisk = arbGapRisk,
            criticalReasons = criticalReasons,
            cautionReasons = cautionReasons,
            hasMergedCriticalAlert = hasMerged,
            alertTitle = alertTitle,
            explanation = explanation
        )
    }

    private fun formatBillions(idr: Double): String {
        val m = idr / 1_000_000_000.0
        return if (m >= 10.0) {
            "Rp ${String.format(Locale.US, "%.1f", m)} M"
        } else {
            "Rp ${String.format(Locale.US, "%.2f", m)} M"
        }
    }
}
