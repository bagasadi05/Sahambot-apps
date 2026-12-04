package com.example.domain

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 11 Sektor Resmi IDX-IC (Indonesia Stock Exchange Industrial Classification)
 * lengkap dengan median valuasi referensi untuk Nilai Wajar & Rotasi Sektor.
 */
enum class IdxIcSector(
    val code: String,
    val labelId: String,
    val medianPer: Double,
    val medianPbv: Double,
    val medianRoePct: Double
) {
    ENERGY("IDXENERGY", "Energi", 8.5, 1.4, 16.0),
    BASIC_MATERIALS("IDXBASIC", "Barang Baku", 14.5, 1.6, 10.5),
    INDUSTRIALS("IDXINDUST", "Perindustrian", 11.5, 1.5, 13.0),
    CONSUMER_NON_CYCLICALS("IDXNONCYC", "Konsumer Primer", 16.5, 2.6, 15.5),
    CONSUMER_CYCLICALS("IDXCYCLIC", "Konsumer Non-Primer", 15.0, 1.9, 12.0),
    HEALTHCARE("IDXHEALTH", "Kesehatan", 21.0, 3.2, 14.5),
    FINANCIALS("IDXFINANCE", "Keuangan", 13.0, 1.9, 14.0),
    PROPERTIES("IDXPROPERT", "Properti & Real Estat", 12.0, 0.95, 8.5),
    TECHNOLOGY("IDXTECHNO", "Teknologi", 24.0, 2.4, 6.0),
    INFRASTRUCTURE("IDXINFRA", "Infrastruktur", 16.0, 2.0, 12.5),
    TRANSPORTATION("IDXTRANS", "Transportasi & Logistik", 11.0, 1.3, 11.5);

    companion object {
        fun fromRawSector(raw: String?): IdxIcSector {
            val s = raw?.lowercase().orEmpty()
            return when {
                s.contains("energy") || s.contains("energi") || s.contains("oil") || s.contains("coal") -> ENERGY
                s.contains("basic") || s.contains("material") || s.contains("baku") || s.contains("mining") -> BASIC_MATERIALS
                s.contains("indust") || s.contains("perindustrian") -> INDUSTRIALS
                s.contains("non-cyc") || s.contains("noncyc") || s.contains("non cyc") || s.contains("defensive") || s.contains("staple") -> CONSUMER_NON_CYCLICALS
                s.contains("non-primer") || s.contains("non primer") || s.contains("cyclical") || s.contains("discretionary") -> CONSUMER_CYCLICALS
                s.contains("primer") -> CONSUMER_NON_CYCLICALS
                s.contains("health") || s.contains("kesehatan") || s.contains("pharma") -> HEALTHCARE
                s.contains("financ") || s.contains("bank") || s.contains("keuangan") -> FINANCIALS
                s.contains("real estate") || s.contains("propert") -> PROPERTIES
                s.contains("tech") || s.contains("teknologi") -> TECHNOLOGY
                s.contains("comm") || s.contains("util") || s.contains("infra") || s.contains("telecom") -> INFRASTRUCTURE
                s.contains("trans") || s.contains("logistik") -> TRANSPORTATION
                else -> INDUSTRIALS
            }
        }
    }
}

/**
 * 12 Faktor Mentah per Emiten (Layer 2) sebelum standarisasi cross-sectional & intra-sektor.
 */
data class RawTwelveFactors(
    val ticker: String,
    val sector: IdxIcSector,
    val closeSma50: Double,
    val closeSma200: Double,
    val sma20Sma50: Double,
    val sma50Sma200: Double,
    val macd: Double,
    val rsi: Double,
    val breakout: Double,
    val volume: Double,
    val mom20: Double,
    val mom1: Double,
    /** Inverted volatility: lower realized volatility yields higher score */
    val volat: Double,
    /** Inverted ATR%: lower ATR% yields higher score */
    val atr: Double
)

data class RelativeTwelveFactorRank(
    val ticker: String,
    val sector: IdxIcSector,
    /** Winsorized [-3..+3] cross-sectional composite Z-Score across market */
    val marketZScore12: Double,
    /** Winsorized [-3..+3] intra-sector composite Z-Score */
    val sectorZScore12: Double,
    /** 0..100 percentile across market */
    val marketPercentile: Int,
    /** 0..100 percentile within IDX-IC sector */
    val sectorPercentile: Int,
    /** Q1 (terlemah) .. Q5 (terkuat 20% teratas) */
    val quintile: String,
    val factorZScores: Map<String, Double>
)

/**
 * Layer 2 — Peringkat Relatif 12 Faktor Cross-Sectional & Intra-Sektor (Z-Score terpotong ±3, Q1–Q5).
 */
object TwelveFactorCrossSectionalEngine {

    private val factorNames = listOf(
        "close_sma50", "close_sma200", "sma20_sma50", "sma50_sma200",
        "macd", "rsi", "breakout", "volume", "mom20", "mom1", "volat", "atr"
    )

    fun extractRawFactors(
        ticker: String,
        rawSector: String?,
        bars: List<RawBar>
    ): RawTwelveFactors? {
        val validBars = bars.filter {
            it.open.isFinite() && it.high.isFinite() && it.low.isFinite() &&
                it.close.isFinite() && it.close > 0.0 && it.volume >= 0L
        }
        if (validBars.size < 30) return null
        val closes = validBars.map { it.close }
        val highs = validBars.map { it.high }
        val lows = validBars.map { it.low }
        val vols = validBars.map { it.volume.toDouble() }
        val n = closes.size
        val lastClose = closes.last().takeIf { it.isFinite() && it > 0.0 } ?: return null

        val sma20 = closes.takeLast(20).average()
        val sma50 = closes.takeLast(minOf(50, n)).average()
        val sma200 = closes.takeLast(minOf(200, n)).average()

        val closeSma50 = if (sma50.isFinite() && sma50 > 0.0) (lastClose - sma50) / sma50 else 0.0
        val closeSma200 = if (sma200.isFinite() && sma200 > 0.0) (lastClose - sma200) / sma200 else 0.0
        val sma20Sma50 = if (sma50.isFinite() && sma50 > 0.0) (sma20 - sma50) / sma50 else 0.0
        val sma50Sma200 = if (sma200.isFinite() && sma200 > 0.0) (sma50 - sma200) / sma200 else 0.0

        // MACD normalized by price
        val ema12 = emaLast(closes, 12)
        val ema26 = emaLast(closes, 26)
        val macdNorm = ((ema12 - ema26) / lastClose).takeIf { it.isFinite() } ?: 0.0

        // RSI(14) centered around 50
        val rsi14 = rsiLast(closes, 14)
        val rsiFactor = ((rsi14 - 50.0) / 50.0).takeIf { it.isFinite() } ?: 0.0

        // Breakout: position relative to 60D high
        val high60 = highs.takeLast(minOf(60, n)).maxOrNull() ?: lastClose
        val breakout = if (high60.isFinite() && high60 > 0.0) (lastClose - high60) / high60 else 0.0

        // Volume ratio: 5D avg vs 20D avg
        val vol5 = vols.takeLast(5).average()
        val vol20 = vols.takeLast(20).average().coerceAtLeast(1.0)
        val volRatio = ((vol5 / vol20) - 1.0).takeIf { it.isFinite() } ?: 0.0

        // Momentum 20D & 1D
        val c20 = closes[(n - 21).coerceAtLeast(0)].coerceAtLeast(1.0)
        val c1 = closes[(n - 2).coerceAtLeast(0)].coerceAtLeast(1.0)
        val mom20 = ((lastClose - c20) / c20).takeIf { it.isFinite() } ?: 0.0
        val mom1 = ((lastClose - c1) / c1).takeIf { it.isFinite() } ?: 0.0

        // 20D realized volatility (inverted so calmer trends rank higher)
        val returns20 = (maxOf(1, n - 20) until n).mapNotNull { i ->
            val prev = closes[i - 1]
            if (prev > 0.0) ((closes[i] - prev) / prev).takeIf { it.isFinite() } else null
        }
        val volatStd = stdDev(returns20)
        val volatInverted = (-volatStd).takeIf { it.isFinite() } ?: 0.0

        // 14D ATR% (inverted)
        val trs = (maxOf(1, n - 14) until n).map { i ->
            val h = highs[i]
            val l = lows[i]
            val pc = closes[i - 1]
            maxOf(h - l, abs(h - pc), abs(l - pc))
        }.filter { it.isFinite() }
        val atr14 = if (trs.isNotEmpty()) trs.average() else 0.0
        val atrInverted = (-(atr14 / lastClose)).takeIf { it.isFinite() } ?: 0.0

        return RawTwelveFactors(
            ticker = ticker.uppercase(),
            sector = IdxIcSector.fromRawSector(rawSector),
            closeSma50 = closeSma50.takeIf { it.isFinite() } ?: 0.0,
            closeSma200 = closeSma200.takeIf { it.isFinite() } ?: 0.0,
            sma20Sma50 = sma20Sma50.takeIf { it.isFinite() } ?: 0.0,
            sma50Sma200 = sma50Sma200.takeIf { it.isFinite() } ?: 0.0,
            macd = macdNorm,
            rsi = rsiFactor,
            breakout = breakout.takeIf { it.isFinite() } ?: 0.0,
            volume = volRatio,
            mom20 = mom20,
            mom1 = mom1,
            volat = volatInverted,
            atr = atrInverted
        )
    }

    /**
     * Menjalankan pass kedua cross-sectional (seluruh pasar) dan intra-sektor (per IDX-IC)
     * dengan pemotongan outlier Z-Score pada ±3.0 lalu menghasilkan persentil & kuintil Q1–Q5.
     */
    fun rankUniverse(rawList: List<RawTwelveFactors>): Map<String, RelativeTwelveFactorRank> {
        if (rawList.isEmpty()) return emptyMap()

        val marketVectors = standardizeGroup(rawList)
        val sectorGroups = rawList.groupBy { it.sector }
        val sectorVectors = mutableMapOf<String, Pair<Double, Map<String, Double>>>()
        sectorGroups.values.forEach { group ->
            if (group.size >= 2) {
                sectorVectors.putAll(standardizeGroup(group))
            } else {
                val only = group.first()
                sectorVectors[only.ticker] = marketVectors[only.ticker] ?: (0.0 to emptyMap())
            }
        }

        // Compute market percentiles & Q1-Q5
        val sortedMarket = rawList.sortedBy { marketVectors[it.ticker]?.first ?: 0.0 }
        val marketRankIndex = sortedMarket.mapIndexed { idx, item -> item.ticker to idx }.toMap()
        val total = sortedMarket.size.coerceAtLeast(1)

        // Compute intra-sector percentiles
        val sectorRankPct = mutableMapOf<String, Int>()
        sectorGroups.values.forEach { group ->
            val sortedSec = group.sortedBy { sectorVectors[it.ticker]?.first ?: 0.0 }
            val secTotal = sortedSec.size.coerceAtLeast(1)
            sortedSec.forEachIndexed { idx, item ->
                val pct = if (secTotal == 1) 50 else ((idx.toDouble() / (secTotal - 1)) * 100.0).toInt().coerceIn(1, 99)
                sectorRankPct[item.ticker] = pct
            }
        }

        return rawList.associate { raw ->
            val (mZ, zMap) = marketVectors[raw.ticker] ?: (0.0 to emptyMap())
            val sZ = sectorVectors[raw.ticker]?.first ?: mZ
            val idx = marketRankIndex[raw.ticker] ?: 0
            val mPct = if (total == 1) 50 else ((idx.toDouble() / (total - 1)) * 100.0).toInt().coerceIn(1, 99)
            val sPct = sectorRankPct[raw.ticker] ?: mPct
            val quintile = when {
                mPct >= 80 -> "Q5"
                mPct >= 60 -> "Q4"
                mPct >= 40 -> "Q3"
                mPct >= 20 -> "Q2"
                else -> "Q1"
            }
            raw.ticker to RelativeTwelveFactorRank(
                ticker = raw.ticker,
                sector = raw.sector,
                marketZScore12 = mZ.coerceIn(-3.0, 3.0),
                sectorZScore12 = sZ.coerceIn(-3.0, 3.0),
                marketPercentile = mPct,
                sectorPercentile = sPct,
                quintile = quintile,
                factorZScores = zMap
            )
        }
    }

    private fun standardizeGroup(group: List<RawTwelveFactors>): Map<String, Pair<Double, Map<String, Double>>> {
        if (group.size <= 1) {
            return group.associate { it.ticker to (0.0 to factorNames.associateWith { 0.0 }) }
        }
        val valuesByFactor: List<List<Double>> = listOf(
            group.map { it.closeSma50 },
            group.map { it.closeSma200 },
            group.map { it.sma20Sma50 },
            group.map { it.sma50Sma200 },
            group.map { it.macd },
            group.map { it.rsi },
            group.map { it.breakout },
            group.map { it.volume },
            group.map { it.mom20 },
            group.map { it.mom1 },
            group.map { it.volat },
            group.map { it.atr }
        )

        val finiteByFactor = valuesByFactor.map { col -> col.filter { it.isFinite() } }
        val means = finiteByFactor.map { col -> if (col.isNotEmpty()) col.average() else 0.0 }
        val stds = finiteByFactor.map { col -> stdDev(col) }

        return group.indices.associate { rowIdx ->
            val zMap = LinkedHashMap<String, Double>(12)
            var sumZ = 0.0
            for (fIdx in factorNames.indices) {
                val x = valuesByFactor[fIdx][rowIdx]
                val sd = stds[fIdx]
                val z = if (x.isFinite() && sd > 1e-9) {
                    ((x - means[fIdx]) / sd).coerceIn(-3.0, 3.0)
                } else {
                    0.0
                }
                zMap[factorNames[fIdx]] = z
                sumZ += z
            }
            val composite = (sumZ / factorNames.size.toDouble()).coerceIn(-3.0, 3.0)
            group[rowIdx].ticker to (composite to zMap)
        }
    }

    private fun emaLast(values: List<Double>, period: Int): Double {
        if (values.isEmpty()) return 0.0
        val k = 2.0 / (period + 1.0)
        var ema = values.first()
        for (i in 1 until values.size) {
            ema = values[i] * k + ema * (1.0 - k)
        }
        return ema
    }

    private fun rsiLast(closes: List<Double>, period: Int): Double {
        if (closes.size <= period) return 50.0
        var gain = 0.0
        var loss = 0.0
        for (i in (closes.size - period) until closes.size) {
            val diff = closes[i] - closes[i - 1]
            if (diff > 0.0) gain += diff else loss -= diff
        }
        val avgGain = gain / period
        val avgLoss = loss / period
        if (avgGain <= 1e-9 && avgLoss <= 1e-9) return 50.0
        if (avgLoss <= 1e-9) return 100.0
        val rs = avgGain / avgLoss
        return 100.0 - (100.0 / (1.0 + rs))
    }

    private fun stdDev(values: List<Double>): Double {
        val finite = values.filter { it.isFinite() }
        if (finite.size < 2) return 0.0
        val mean = finite.average()
        val variance = finite.sumOf { (it - mean) * (it - mean) } / finite.size.toDouble()
        return sqrt(variance.coerceAtLeast(0.0))
    }
}
