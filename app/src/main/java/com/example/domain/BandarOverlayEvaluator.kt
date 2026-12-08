package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.remote.StockbitBandarDto
import com.example.data.remote.StockbitBrokerTrendDto
import java.util.Locale
import kotlin.math.abs

/**
 * Explicit data completeness contract for v23.1+ additive analysis overlays (Zero Silent Null).
 */
enum class DataAvailabilityStatus(val labelId: String) {
    COMPLETE("Lengkap"),
    PARTIAL("Parsial"),
    INSUFFICIENT_HISTORY("Data Belum Cukup"),
    UNAVAILABLE("Tidak Tersedia")
}

/**
 * Quantitative 3D/5D Bandarmologi trend labels (Master Plan Section 4.1).
 */
enum class BandarTrendLabel(val labelId: String) {
    AKUMULASI_KONSISTEN("Akumulasi Konsisten"),
    AKUMULASI_AWAL("Akumulasi Awal"),
    DISTRIBUSI_BERAT("Distribusi Berat"),
    NETRAL("Netral")
}

@Immutable
data class BandarOverlayResult(
    val dataStatus: DataAvailabilityStatus,
    val trendLabel: BandarTrendLabel? = null,
    val sessionsAvailable: Int = 0,
    val daysRequested: Int = 5,
    val accSessionsCount: Int = 0,
    val distSessionsCount: Int = 0,
    val cumulativeNetForeignIdr: Double? = null,
    val top3ConsistencyPct: Double? = null,
    val latestBrokerAvgPrice: Double? = null,
    val avgBrokerPriceGapPct: Double? = null,
    val isProfitTakingRisk: Boolean = false,
    val isSevereDistribution: Boolean = false,
    val statusBadgeText: String,
    val explanation: String,
    val avgPriceCautionNote: String? = null
)

/**
 * Pure-JVM 3D/5D Bandarmologi overlay evaluator implementing Master Plan Section 3.1 & 4.1.
 * Never fabricates NETRAL or penalizes a stock when broker history is missing or < 3 sessions.
 */
object BandarOverlayEvaluator {

    const val MIN_SESSIONS_COMPLETE = 3
    const val ACC_KONSISTEN_MIN_RATIO = 0.75
    const val ACC_KONSISTEN_MIN_TOP3_PCT = 60.0
    const val DIST_BERAT_MIN_RATIO = 0.60
    const val AVG_PRICE_PROFIT_TAKING_GAP_PCT = 8.0

    fun evaluate(
        trendDto: StockbitBrokerTrendDto?,
        latestBandar: StockbitBandarDto? = null,
        currentPrice: Double? = null
    ): BandarOverlayResult {
        val daysRequested = trendDto?.daysRequested?.coerceIn(1, 20) ?: 5
        val brokerAvgPrice = trendDto?.latestBrokerAvgPrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: latestBandar?.average?.takeIf { it.isFinite() && it > 0.0 }
        val safePrice = currentPrice?.takeIf { it.isFinite() && it > 0.0 }
        val avgGapPct = if (brokerAvgPrice != null && safePrice != null) {
            ((safePrice - brokerAvgPrice) / brokerAvgPrice) * 100.0
        } else {
            null
        }
        val isProfitTakingRisk = avgGapPct != null && avgGapPct > AVG_PRICE_PROFIT_TAKING_GAP_PCT
        val avgPriceNote = if (isProfitTakingRisk) {
            "Harga sudah jauh di atas rata-rata akumulasi broker (+${formatDecimal1(avgGapPct!!)}%) — rawan profit taking."
        } else {
            null
        }

        val latestAccDist = latestBandar?.brokerAccDist?.trim().orEmpty()
        val latestIsBigDist = latestAccDist.contains("Big Dist", ignoreCase = true)
        val latestIsAcc = latestAccDist.contains("Acc", ignoreCase = true)

        val rawStatus = trendDto?.dataStatus?.trim()?.uppercase(Locale.US).orEmpty()
        val sessions = trendDto?.sessionsAvailable?.coerceAtLeast(0) ?: 0
        val netForeign = trendDto?.cumulativeNetForeignIdr?.takeIf { it.isFinite() }
            ?: latestBandar?.netForeignValue?.takeIf { it.isFinite() }
        val top3Pct = trendDto?.top3ConsistencyPct?.takeIf { it.isFinite() && it in 0.0..100.0 }

        // Gate 1: Unavailable trend DTO (Standalone / Stockbit offline / HTTP 402)
        if (trendDto == null || rawStatus == "UNAVAILABLE") {
            if (latestIsBigDist) {
                return BandarOverlayResult(
                    dataStatus = DataAvailabilityStatus.PARTIAL,
                    trendLabel = BandarTrendLabel.DISTRIBUSI_BERAT,
                    sessionsAvailable = 1,
                    daysRequested = daysRequested,
                    accSessionsCount = 0,
                    distSessionsCount = 1,
                    cumulativeNetForeignIdr = netForeign,
                    top3ConsistencyPct = top3Pct,
                    latestBrokerAvgPrice = brokerAvgPrice,
                    avgBrokerPriceGapPct = avgGapPct,
                    isProfitTakingRisk = isProfitTakingRisk,
                    isSevereDistribution = true,
                    statusBadgeText = "Distribusi Berat (Big Dist 1 sesi)",
                    explanation = "Hindari masuk agresif: sesi terakhir mencatat Big Dist pada broker summary Stockbit.",
                    avgPriceCautionNote = avgPriceNote
                )
            }
            return BandarOverlayResult(
                dataStatus = DataAvailabilityStatus.UNAVAILABLE,
                trendLabel = null,
                sessionsAvailable = 0,
                daysRequested = daysRequested,
                cumulativeNetForeignIdr = netForeign,
                top3ConsistencyPct = top3Pct,
                latestBrokerAvgPrice = brokerAvgPrice,
                avgBrokerPriceGapPct = avgGapPct,
                isProfitTakingRisk = isProfitTakingRisk,
                isSevereDistribution = false,
                statusBadgeText = "Stockbit tidak aktif — memakai proxy volume",
                explanation = "Data broker Stockbit tidak aktif saat ini; analisis sementara memakai proxy volume/VWAP tanpa penalti.",
                avgPriceCautionNote = avgPriceNote
            )
        }

        // Gate 2: Insufficient history (< 3 sessions)
        if (sessions < MIN_SESSIONS_COMPLETE || rawStatus == "INSUFFICIENT_HISTORY") {
            if (latestIsBigDist) {
                return BandarOverlayResult(
                    dataStatus = DataAvailabilityStatus.PARTIAL,
                    trendLabel = BandarTrendLabel.DISTRIBUSI_BERAT,
                    sessionsAvailable = sessions.coerceAtLeast(1),
                    daysRequested = daysRequested,
                    accSessionsCount = trendDto.accSessionsCount.coerceAtLeast(0),
                    distSessionsCount = trendDto.distSessionsCount.coerceAtLeast(1),
                    cumulativeNetForeignIdr = netForeign,
                    top3ConsistencyPct = top3Pct,
                    latestBrokerAvgPrice = brokerAvgPrice,
                    avgBrokerPriceGapPct = avgGapPct,
                    isProfitTakingRisk = isProfitTakingRisk,
                    isSevereDistribution = true,
                    statusBadgeText = "Distribusi Berat (Big Dist sesi terakhir)",
                    explanation = "Waspada tekanan jual besar: sesi terakhir mencatat Big Dist meski riwayat 3D/5D baru $sessions hari.",
                    avgPriceCautionNote = avgPriceNote
                )
            }
            if (sessions <= 0 && rawStatus != "INSUFFICIENT_HISTORY") {
                return BandarOverlayResult(
                    dataStatus = DataAvailabilityStatus.UNAVAILABLE,
                    trendLabel = null,
                    sessionsAvailable = 0,
                    daysRequested = daysRequested,
                    cumulativeNetForeignIdr = netForeign,
                    top3ConsistencyPct = top3Pct,
                    latestBrokerAvgPrice = brokerAvgPrice,
                    avgBrokerPriceGapPct = avgGapPct,
                    isProfitTakingRisk = isProfitTakingRisk,
                    isSevereDistribution = false,
                    statusBadgeText = "Stockbit tidak aktif — memakai proxy volume",
                    explanation = "Belum ada snapshot broker yang tersedia untuk saham ini; memakai proxy volume tanpa penalti.",
                    avgPriceCautionNote = avgPriceNote
                )
            }
            return BandarOverlayResult(
                dataStatus = DataAvailabilityStatus.INSUFFICIENT_HISTORY,
                trendLabel = null,
                sessionsAvailable = sessions,
                daysRequested = daysRequested,
                accSessionsCount = trendDto.accSessionsCount.coerceIn(0, sessions),
                distSessionsCount = trendDto.distSessionsCount.coerceIn(0, sessions),
                cumulativeNetForeignIdr = netForeign,
                top3ConsistencyPct = top3Pct,
                latestBrokerAvgPrice = brokerAvgPrice,
                avgBrokerPriceGapPct = avgGapPct,
                isProfitTakingRisk = isProfitTakingRisk,
                isSevereDistribution = false,
                statusBadgeText = "Data broker belum cukup ($sessions/$MIN_SESSIONS_COMPLETE hari)",
                explanation = "Riwayat broker baru tersedia $sessions dari minimal $MIN_SESSIONS_COMPLETE hari bursa; tren bandarmologi belum dievaluasi.",
                avgPriceCautionNote = avgPriceNote
            )
        }

        // Complete (>= 3 sessions): apply exact Section 4.1 quantitative thresholds
        val acc = trendDto.accSessionsCount.coerceIn(0, sessions)
        val dist = trendDto.distSessionsCount.coerceIn(0, sessions)
        val accRatio = acc.toDouble() / sessions.toDouble()
        val distRatio = dist.toDouble() / sessions.toDouble()

        val trendLabel = when {
            (distRatio >= DIST_BERAT_MIN_RATIO && netForeign != null && netForeign < 0.0) || latestIsBigDist ->
                BandarTrendLabel.DISTRIBUSI_BERAT

            accRatio >= ACC_KONSISTEN_MIN_RATIO &&
                netForeign != null && netForeign >= 0.0 &&
                top3Pct != null && top3Pct >= ACC_KONSISTEN_MIN_TOP3_PCT ->
                BandarTrendLabel.AKUMULASI_KONSISTEN

            acc > dist && (latestIsAcc || (netForeign != null && netForeign > 0.0)) ->
                BandarTrendLabel.AKUMULASI_AWAL

            else ->
                BandarTrendLabel.NETRAL
        }

        val foreignText = netForeign?.let { " dengan net foreign ${formatCompactIdr(it)}" }.orEmpty()
        val explanation = when (trendLabel) {
            BandarTrendLabel.DISTRIBUSI_BERAT -> {
                if (latestIsBigDist && !(distRatio >= DIST_BERAT_MIN_RATIO && (netForeign ?: 0.0) < 0.0)) {
                    "Hindari masuk agresif: sesi terakhir mencatat Big Dist pada broker summary Stockbit$foreignText."
                } else {
                    "Hindari masuk agresif: dalam $sessions sesi terakhir broker top mengalami distribusi $dist/$sessions hari$foreignText."
                }
            }
            BandarTrendLabel.AKUMULASI_KONSISTEN ->
                "Konfirmasi akumulasi kuat: broker top akumulasi $acc/$sessions sesi (konsistensi top-3 ${formatDecimal1(top3Pct!!)}%)$foreignText."
            BandarTrendLabel.AKUMULASI_AWAL ->
                "Konfirmasi awal: broker top mulai akumulasi ($acc beli vs $dist jual dalam $sessions sesi)$foreignText."
            BandarTrendLabel.NETRAL ->
                "Aliran broker $sessions sesi terakhir masih seimbang ($acc beli vs $dist jual) tanpa dominasi bandar yang jelas."
        }

        val badge = when (trendLabel) {
            BandarTrendLabel.AKUMULASI_KONSISTEN -> "${trendLabel.labelId} ($acc/$sessions hari)"
            BandarTrendLabel.AKUMULASI_AWAL -> "${trendLabel.labelId} ($acc/$sessions hari)"
            BandarTrendLabel.DISTRIBUSI_BERAT -> "${trendLabel.labelId} ($dist/$sessions hari)"
            BandarTrendLabel.NETRAL -> "${trendLabel.labelId} ($sessions hari)"
        }

        return BandarOverlayResult(
            dataStatus = DataAvailabilityStatus.COMPLETE,
            trendLabel = trendLabel,
            sessionsAvailable = sessions,
            daysRequested = daysRequested,
            accSessionsCount = acc,
            distSessionsCount = dist,
            cumulativeNetForeignIdr = netForeign,
            top3ConsistencyPct = top3Pct,
            latestBrokerAvgPrice = brokerAvgPrice,
            avgBrokerPriceGapPct = avgGapPct,
            isProfitTakingRisk = isProfitTakingRisk,
            isSevereDistribution = trendLabel == BandarTrendLabel.DISTRIBUSI_BERAT,
            statusBadgeText = badge,
            explanation = explanation,
            avgPriceCautionNote = avgPriceNote
        )
    }

    private fun formatDecimal1(value: Double): String =
        String.format(Locale.US, "%.1f", value)

    private fun formatCompactIdr(value: Double): String {
        val sign = if (value < 0.0) "-" else "+"
        val absVal = abs(value)
        return when {
            absVal >= 1_000_000_000_000.0 -> "${sign}Rp ${String.format(Locale.US, "%.2f", absVal / 1_000_000_000_000.0)} T"
            absVal >= 1_000_000_000.0 -> "${sign}Rp ${String.format(Locale.US, "%.1f", absVal / 1_000_000_000.0)} M"
            absVal >= 1_000_000.0 -> "${sign}Rp ${String.format(Locale.US, "%.0f", absVal / 1_000_000.0)} Jt"
            else -> "${sign}Rp ${String.format(Locale.US, "%.0f", absVal)}"
        }
    }
}
