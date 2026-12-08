package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.remote.CandleDto
import com.example.data.remote.ScreenerItemDto
import java.util.Locale
import kotlin.math.abs

/**
 * Pure-market sector regime classification (Master Plan Section 4.4).
 * Strictly zero dependency on v1 verdict or powerScore to eliminate circularity.
 */
enum class SectorRegimeLabel(val labelId: String) {
    AKUMULASI("Akumulasi"),
    NETRAL("Netral"),
    DISTRIBUSI("Distribusi")
}

@Immutable
data class SectorStockSnapshot(
    val ticker: String,
    val sector: IdxIcSector,
    val price: Double? = null,
    val ma20: Double? = null,
    val rs20d: Double? = null,
    val rs60d: Double? = null,
    val volumeRatio: Double? = null,
    val isRedSession: Boolean = false
)

@Immutable
data class SectorRegimeSummary(
    val sector: IdxIcSector,
    val dataStatus: DataAvailabilityStatus,
    val regime: SectorRegimeLabel,
    val stockCount: Int,
    val minSampleRequired: Int = SectorRegimeEvaluator.MIN_SECTOR_SAMPLE,
    val pctAboveMa20: Double? = null,
    val pctRs20dPositive: Double? = null,
    val medianRs20d: Double? = null,
    val medianRs60d: Double? = null,
    val medianVolumeRatio: Double? = null,
    val redSessionCount: Int = 0,
    val note: String
)

@Immutable
data class StockRelativeStrengthResult(
    val stockReturn20dPct: Double? = null,
    val stockReturn60dPct: Double? = null,
    val ihsgReturn20dPct: Double? = null,
    val ihsgReturn60dPct: Double? = null,
    val rs20dVsIhsgPct: Double? = null,
    val rs60dVsIhsgPct: Double? = null,
    val sectorMedianRs20dPct: Double? = null,
    val sectorMedianRs60dPct: Double? = null,
    val rs20dVsSectorPct: Double? = null,
    val rs60dVsSectorPct: Double? = null
)

/**
 * Pure-JVM Pure-Market Sector Regime & Relative Strength (20D/60D) evaluator
 * implementing Master Plan Workstream 2A & Section 4.4.
 */
object SectorRegimeEvaluator {

    const val MIN_SECTOR_SAMPLE = 5
    const val AKUMULASI_MIN_PCT_ABOVE_MA20 = 60.0
    const val AKUMULASI_MIN_PCT_RS20D_POS = 55.0
    const val DISTRIBUSI_MAX_PCT_ABOVE_MA20 = 35.0
    const val DISTRIBUSI_MAX_PCT_RS20D_POS = 35.0
    const val DISTRIBUSI_MEDIAN_RS20D_THRESHOLD = -1.5
    const val DISTRIBUSI_MEDIAN_VOL_RATIO_THRESHOLD = 1.2

    /**
     * Converts ScreenerItemDto list into pure-market [SectorStockSnapshot]s without touching
     * v1 verdict or powerScore. Uses [IdxSyariahUniverse.findMeta] as sector fallback.
     */
    fun fromScreenerItems(items: List<ScreenerItemDto>): List<SectorStockSnapshot> {
        return items.mapNotNull { item ->
            val cleanTicker = item.ticker.trim().uppercase(Locale.US).removeSuffix(".JK")
            if (cleanTicker.isEmpty()) return@mapNotNull null
            val rawSector = item.sector?.takeIf { it.isNotBlank() }
                ?: IdxSyariahUniverse.findMeta(cleanTicker)?.sector
            val sector = IdxIcSector.fromRawSector(rawSector)
            val price = item.price?.takeIf { it.isFinite() && it > 0.0 }
            val ma20 = item.entryPrice?.takeIf { it.isFinite() && it > 0.0 }
            val rs20d = item.rsIhsg20d?.takeIf { it.isFinite() }
            val isRed = (item.changePercent?.takeIf { it.isFinite() } ?: 0.0) < 0.0
            SectorStockSnapshot(
                ticker = cleanTicker,
                sector = sector,
                price = price,
                ma20 = ma20,
                rs20d = rs20d,
                rs60d = null,
                volumeRatio = null,
                isRedSession = isRed
            )
        }
    }

    /**
     * Evaluates pure-market sector regime for all IDX-IC sectors present in [snapshots].
     * Sorted by regime priority (AKUMULASI -> NETRAL -> DISTRIBUSI) then median RS 20D descending.
     */
    fun evaluateSectorRegimes(snapshots: List<SectorStockSnapshot>): List<SectorRegimeSummary> {
        val grouped = snapshots.groupBy { it.sector }
        return grouped.entries
            .map { (sector, list) -> evaluateSectorRegime(sector, list) }
            .sortedWith(
                compareBy<SectorRegimeSummary> { regimeSortRank(it.regime, it.dataStatus) }
                    .thenByDescending { it.medianRs20d ?: Double.NEGATIVE_INFINITY }
                    .thenBy { it.sector.labelId }
            )
    }

    /**
     * Evaluates pure-market sector regime for a single [IdxIcSector].
     */
    fun evaluateSectorRegime(
        sector: IdxIcSector,
        snapshots: List<SectorStockSnapshot>
    ): SectorRegimeSummary {
        val valid = snapshots
            .filter { it.sector == sector }
            .distinctBy { it.ticker.trim().uppercase(Locale.US).removeSuffix(".JK") }
            .filter {
                (it.price != null && it.price.isFinite() && it.price > 0.0) ||
                    (it.rs20d != null && it.rs20d.isFinite())
            }

        val count = valid.size
        val ma20Eligible = valid.filter {
            it.price != null && it.price.isFinite() && it.price > 0.0 &&
                it.ma20 != null && it.ma20.isFinite() && it.ma20 > 0.0
        }
        val pctAboveMa20 = if (ma20Eligible.isNotEmpty()) {
            (ma20Eligible.count { it.price!! > it.ma20!! }.toDouble() / ma20Eligible.size.toDouble()) * 100.0
        } else {
            null
        }

        val rs20Values = valid.mapNotNull { it.rs20d?.takeIf { v -> v.isFinite() } }
        val pctRs20dPositive = if (rs20Values.isNotEmpty()) {
            (rs20Values.count { it > 0.0 }.toDouble() / rs20Values.size.toDouble()) * 100.0
        } else {
            null
        }
        val medianRs20d = computeMedian(rs20Values)
        val medianRs60d = computeMedian(valid.mapNotNull { it.rs60d?.takeIf { v -> v.isFinite() } })
        val medianVolRatio = computeMedian(valid.mapNotNull { it.volumeRatio?.takeIf { v -> v.isFinite() && v > 0.0 } })
        val redSessionCount = valid.count { it.isRedSession }

        if (count < MIN_SECTOR_SAMPLE) {
            return SectorRegimeSummary(
                sector = sector,
                dataStatus = DataAvailabilityStatus.INSUFFICIENT_HISTORY,
                regime = SectorRegimeLabel.NETRAL,
                stockCount = count,
                minSampleRequired = MIN_SECTOR_SAMPLE,
                pctAboveMa20 = pctAboveMa20,
                pctRs20dPositive = pctRs20dPositive,
                medianRs20d = medianRs20d,
                medianRs60d = medianRs60d,
                medianVolumeRatio = medianVolRatio,
                redSessionCount = redSessionCount,
                note = "Sampel sektor kecil ($count/$MIN_SECTOR_SAMPLE emiten)"
            )
        }

        val isAkumulasi = pctAboveMa20 != null &&
            pctAboveMa20 >= AKUMULASI_MIN_PCT_ABOVE_MA20 &&
            pctRs20dPositive != null &&
            pctRs20dPositive >= AKUMULASI_MIN_PCT_RS20D_POS &&
            medianRs20d != null &&
            medianRs20d > 0.0

        val isDistribusi = pctAboveMa20 != null &&
            pctAboveMa20 <= DISTRIBUSI_MAX_PCT_ABOVE_MA20 &&
            pctRs20dPositive != null &&
            pctRs20dPositive <= DISTRIBUSI_MAX_PCT_RS20D_POS &&
            (
                (medianRs20d != null && medianRs20d < DISTRIBUSI_MEDIAN_RS20D_THRESHOLD) ||
                    (redSessionCount > 0 && medianVolRatio != null && medianVolRatio >= DISTRIBUSI_MEDIAN_VOL_RATIO_THRESHOLD)
                )

        val regime = when {
            isAkumulasi -> SectorRegimeLabel.AKUMULASI
            isDistribusi -> SectorRegimeLabel.DISTRIBUSI
            else -> SectorRegimeLabel.NETRAL
        }

        val maText = pctAboveMa20?.let { "${formatDecimal1(it)}% > MA20" } ?: "MA20 N/A"
        val rsText = medianRs20d?.let {
            val sign = if (it > 0.0) "+" else ""
            "median RS20D $sign${formatDecimal1(it)}%"
        } ?: "RS20D N/A"

        val note = when (regime) {
            SectorRegimeLabel.AKUMULASI ->
                "Sektor ${sector.labelId} dalam fase akumulasi ($maText, $rsText dari $count emiten) — momentum sektor mendukung."
            SectorRegimeLabel.DISTRIBUSI ->
                "Hindari agresif di sektor ${sector.labelId}: hanya $maText dengan $rsText ($count emiten) — sektor sedang distribusi."
            SectorRegimeLabel.NETRAL ->
                "Sektor ${sector.labelId} bergerak netral ($maText, $rsText dari $count emiten) — selektif pada leader sektor."
        }

        return SectorRegimeSummary(
            sector = sector,
            dataStatus = DataAvailabilityStatus.COMPLETE,
            regime = regime,
            stockCount = count,
            minSampleRequired = MIN_SECTOR_SAMPLE,
            pctAboveMa20 = pctAboveMa20,
            pctRs20dPositive = pctRs20dPositive,
            medianRs20d = medianRs20d,
            medianRs60d = medianRs60d,
            medianVolumeRatio = medianVolRatio,
            redSessionCount = redSessionCount,
            note = note
        )
    }

    /**
     * Computes RS 20D/60D vs IHSG and RS 20D/60D vs Median Sector Peers from OHLCV candles.
     */
    fun computeRelativeStrength(
        candles: List<CandleDto>,
        ihsgCandles: List<CandleDto> = emptyList(),
        sectorPeerRs20dList: List<Double> = emptyList(),
        sectorPeerRs60dList: List<Double> = emptyList(),
        fallbackRs20dVsIhsgPct: Double? = null
    ): StockRelativeStrengthResult {
        val stockCloses = candles.mapNotNull { it.close?.takeIf { c -> c.isFinite() && c > 0.0 } }
        val ihsgCloses = ihsgCandles.mapNotNull { it.close?.takeIf { c -> c.isFinite() && c > 0.0 } }

        val stockRet20 = computeTrailingReturnPct(stockCloses, 20)
        val stockRet60 = computeTrailingReturnPct(stockCloses, 60)
        val ihsgRet20 = computeTrailingReturnPct(ihsgCloses, 20)
        val ihsgRet60 = computeTrailingReturnPct(ihsgCloses, 60)

        val rs20VsIhsg = when {
            stockRet20 != null && ihsgRet20 != null -> stockRet20 - ihsgRet20
            fallbackRs20dVsIhsgPct != null && fallbackRs20dVsIhsgPct.isFinite() -> fallbackRs20dVsIhsgPct
            else -> null
        }
        val rs60VsIhsg = if (stockRet60 != null && ihsgRet60 != null) {
            stockRet60 - ihsgRet60
        } else {
            null
        }

        val sectorMed20 = computeMedian(sectorPeerRs20dList.filter { it.isFinite() })
        val sectorMed60 = computeMedian(sectorPeerRs60dList.filter { it.isFinite() })

        val rs20VsSector = if (rs20VsIhsg != null && sectorMed20 != null) {
            rs20VsIhsg - sectorMed20
        } else {
            null
        }
        val rs60VsSector = if (rs60VsIhsg != null && sectorMed60 != null) {
            rs60VsIhsg - sectorMed60
        } else {
            null
        }

        return StockRelativeStrengthResult(
            stockReturn20dPct = stockRet20,
            stockReturn60dPct = stockRet60,
            ihsgReturn20dPct = ihsgRet20,
            ihsgReturn60dPct = ihsgRet60,
            rs20dVsIhsgPct = rs20VsIhsg,
            rs60dVsIhsgPct = rs60VsIhsg,
            sectorMedianRs20dPct = sectorMed20,
            sectorMedianRs60dPct = sectorMed60,
            rs20dVsSectorPct = rs20VsSector,
            rs60dVsSectorPct = rs60VsSector
        )
    }

    internal fun computeTrailingReturnPct(closes: List<Double>, lookbackBars: Int): Double? {
        if (lookbackBars <= 0 || closes.size <= lookbackBars) return null
        val latest = closes.last()
        val past = closes[closes.size - 1 - lookbackBars]
        if (!latest.isFinite() || !past.isFinite() || past <= 0.0 || abs(past) < 1e-9) return null
        return ((latest / past) - 1.0) * 100.0
    }

    internal fun computeMedian(values: List<Double>): Double? {
        val sorted = values.filter { it.isFinite() }.sorted()
        if (sorted.isEmpty()) return null
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
    }

    private fun regimeSortRank(regime: SectorRegimeLabel, status: DataAvailabilityStatus): Int {
        if (status != DataAvailabilityStatus.COMPLETE) return 3
        return when (regime) {
            SectorRegimeLabel.AKUMULASI -> 0
            SectorRegimeLabel.NETRAL -> 1
            SectorRegimeLabel.DISTRIBUSI -> 2
        }
    }

    private fun formatDecimal1(value: Double): String =
        String.format(Locale.US, "%.1f", value)
}
