package com.example.domain

import com.example.data.local.PortfolioPositionEntity
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Hasil simulasi satu skenario uji stres (stress test) terhadap portofolio BEI.
 */
data class StressScenarioResult(
    val id: String,
    val title: String,
    val shockDescription: String,
    val estimatedPnlIdr: Double,
    val estimatedDrawdownPct: Double,
    val postShockValueIdr: Double,
    val mostVulnerableTicker: String,
    val severity: String
)

/**
 * Laporan lengkap ketahanan (resilience) portofolio terhadap 5 skenario guncangan pasar BEI.
 */
data class PortfolioStressTestReport(
    val portfolioValueIdr: Double,
    val resilienceScore: Int,
    val resilienceGrade: String,
    val scenarios: List<StressScenarioResult>,
    val mitigationHint: String
)

/**
 * 100% Pure-Kotlin JVM Portfolio Stress Test & Scenario Shock Simulator untuk pasar saham BEI.
 *
 * Menggunakan [PortfolioPositionEntity], [PortfolioRiskAnalytics], [IdxIcSector], dan
 * [IdxSyariahUniverse] tanpa ketergantungan Android SDK.
 */
object PortfolioStressTestEngine {

    private const val TAIL_CORRELATION_MULTIPLIER = 1.25
    private const val TOP_SECTOR_SHOCK = -0.12
    private const val OTHER_SECTOR_SPILLOVER_SHOCK = -0.02
    private const val SIMULTANEOUS_ARB_SHOCK = -0.07

    private data class AggregatedHolding(
        val ticker: String,
        val sector: IdxIcSector,
        val markPrice: Double,
        val valueIdr: Double,
        val weight: Double,
        val effectiveBeta: Double
    )

    private data class TickerShockImpact(
        val ticker: String,
        val pnlIdr: Double
    )

    /**
     * Menjalankan 5 skenario stress test BEI terhadap posisi portofolio aktif (`MATCHED`):
     * 1. Koreksi Cepat IHSG -5%
     * 2. Krisis Pasar IHSG -10% (beta + 1.25x tail correlation)
     * 3. Rupiah Melemah USD/IDR +4% (tekanan Keuangan/Konsumer impor, bantalan eksportir Energi/Barang Baku)
     * 4. Guncangan Sektor Terbesar -12% (menargetkan sektor IDX-IC dengan bobot terbesar)
     * 5. Gap ARB Serentak -7%
     */
    fun runStressTests(
        positions: List<PortfolioPositionEntity>,
        riskAnalytics: PortfolioRiskAnalytics? = null,
        useFullBeiArbLimits: Boolean = false
    ): PortfolioStressTestReport {
        val activePositions = positions.filter {
            it.status.equals("MATCHED", ignoreCase = true) && it.lots > 0
        }
        if (activePositions.isEmpty()) {
            return emptyReport()
        }

        // Agregasi nilai & harga mark per ticker (menangani potensi beberapa entri lot pada emiten yang sama)
        val valueByTicker = linkedMapOf<String, Double>()
        val sharesByTicker = linkedMapOf<String, Double>()
        for (pos in activePositions) {
            val cleanTicker = pos.ticker.uppercase(Locale.US).trim().removeSuffix(".JK")
            if (cleanTicker.isEmpty()) continue
            val markPrice = pos.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
                ?: pos.entryPrice.takeIf { it.isFinite() && it > 0.0 }
                ?: 0.0
            val shares = pos.lots * BeiPricing.SHARES_PER_LOT.toDouble()
            val positionValue = shares * markPrice
            if (positionValue.isFinite() && positionValue > 0.0) {
                valueByTicker[cleanTicker] = (valueByTicker[cleanTicker] ?: 0.0) + positionValue
                sharesByTicker[cleanTicker] = (sharesByTicker[cleanTicker] ?: 0.0) + shares
            }
        }

        val portfolioValueIdr = valueByTicker.values.sum()
        if (portfolioValueIdr <= 0.0 || valueByTicker.isEmpty()) {
            return emptyReport()
        }

        val markPriceByTicker = valueByTicker.mapValues { (ticker, totalVal) ->
            val shares = sharesByTicker[ticker] ?: 0.0
            if (shares > 0.0) totalVal / shares else 0.0
        }
        val holdings = buildHoldings(valueByTicker, markPriceByTicker, portfolioValueIdr, riskAnalytics)

        val sectorWeights = holdings
            .groupBy { it.sector }
            .mapValues { (_, list) -> list.sumOf { it.weight } }

        val topSectorEntry = sectorWeights.maxByOrNull { it.value }
        val topSector = topSectorEntry?.key ?: IdxIcSector.INDUSTRIALS
        val topSectorWeightPct = (topSectorEntry?.value ?: 0.0) * 100.0

        val topHolding = holdings.maxByOrNull { it.weight }
        val topTicker = topHolding?.ticker ?: "-"
        val topTickerWeightPct = (topHolding?.weight ?: 0.0) * 100.0

        val portfolioBeta = holdings.sumOf { it.weight * it.effectiveBeta }

        // Skenario 1: Koreksi Cepat IHSG -5%
        val scenario1 = evaluateScenario(
            id = "IHSG_CORRECTION_5",
            title = "Koreksi Cepat IHSG -5%",
            shockDescription = "IHSG turun -5% dalam koreksi singkat; dampak per saham diskalakan berdasarkan beta portofolio & sektor IDX-IC.",
            holdings = holdings,
            portfolioValueIdr = portfolioValueIdr
        ) { h ->
            (-0.05 * h.effectiveBeta).coerceIn(-0.35, 0.0)
        }

        // Skenario 2: Krisis Pasar IHSG -10% (beta + 1.25x tail correlation)
        val scenario2 = evaluateScenario(
            id = "IHSG_CRISIS_10",
            title = "Krisis Pasar IHSG -10%",
            shockDescription = "IHSG anjlok -10% disertai konvergensi korelasi ekor (tail correlation 1,25x) saat tekanan jual panik serentak.",
            holdings = holdings,
            portfolioValueIdr = portfolioValueIdr
        ) { h ->
            val tailBeta = max(h.effectiveBeta, 0.80) * TAIL_CORRELATION_MULTIPLIER
            (-0.10 * tailBeta).coerceIn(-0.50, 0.0)
        }

        // Skenario 3: Rupiah Melemah USD/IDR +4%
        val scenario3 = evaluateScenario(
            id = "USD_IDR_DEPRECIATION_4",
            title = "Rupiah Melemah USD/IDR +4%",
            shockDescription = "USD/IDR menguat +4% (depresiasi Rupiah); tekanan ekstra pada Keuangan & Konsumer impor, bantalan parsial pada eksportir Energi & Barang Baku.",
            holdings = holdings,
            portfolioValueIdr = portfolioValueIdr
        ) { h ->
            fxShockForSector(h.sector)
        }

        // Skenario 4: Guncangan Sektor Terbesar -12%
        val scenario4 = evaluateScenario(
            id = "TOP_SECTOR_SHOCK_12",
            title = "Guncangan Sektor Terbesar -12%",
            shockDescription = "Sektor terbesar portofolio (${topSector.labelId}, bobot ${formatPct(topSectorWeightPct)}) anjlok -12% disertai limpahan sentimen -2% ke sektor lain.",
            holdings = holdings,
            portfolioValueIdr = portfolioValueIdr
        ) { h ->
            if (h.sector == topSector) TOP_SECTOR_SHOCK else OTHER_SECTOR_SPILLOVER_SHOCK
        }

        // Skenario 5: Gap ARB Serentak dengan batas ARB dinamis BEI via BeiPricing.arbLimitPctForPrice()
        val weightedDynamicArbPct = holdings.sumOf { h ->
            h.weight * BeiPricing.arbLimitPctForPrice(h.markPrice)
        }
        val scenario5Title = if (useFullBeiArbLimits) {
            "Gap ARB Simetris BEI (-${formatPct(weightedDynamicArbPct)})"
        } else {
            "Gap ARB Serentak -7% (Batas BEI -${formatPct(weightedDynamicArbPct)})"
        }
        val scenario5Desc = if (useFullBeiArbLimits) {
            "Simulasi gap ARB simetris penuh BEI per tier harga emiten (rata-rata tertimbang -${formatPct(weightedDynamicArbPct)}) di seluruh posisi aktif portofolio."
        } else {
            "Simulasi gap turun serentak -7% pada pembukaan bursa (batas ARB simetris penuh BEI portofolio: -${formatPct(weightedDynamicArbPct)} sesuai tier harga per emiten)."
        }
        val scenario5 = evaluateScenario(
            id = "SIMULTANEOUS_ARB_7",
            title = scenario5Title,
            shockDescription = scenario5Desc,
            holdings = holdings,
            portfolioValueIdr = portfolioValueIdr
        ) { h ->
            val dynamicArbPct = BeiPricing.arbLimitPctForPrice(h.markPrice)
            if (useFullBeiArbLimits) {
                -(dynamicArbPct / 100.0)
            } else {
                -(minOf(abs(SIMULTANEOUS_ARB_SHOCK) * 100.0, dynamicArbPct) / 100.0)
            }
        }

        val scenarios = listOf(scenario1, scenario2, scenario3, scenario4, scenario5)

        val resilienceScore = computeResilienceScore(
            scenarios = scenarios,
            topSectorWeightPct = topSectorWeightPct,
            topTickerWeightPct = topTickerWeightPct,
            distinctSectorCount = sectorWeights.size
        )
        val resilienceGrade = gradeForScore(resilienceScore)

        val mitigationHint = buildMitigationHint(
            topTicker = topTicker,
            topTickerWeightPct = topTickerWeightPct,
            topSector = topSector,
            topSectorWeightPct = topSectorWeightPct,
            fxDrawdownPct = scenario3.estimatedDrawdownPct,
            portfolioBeta = portfolioBeta,
            distinctSectorCount = sectorWeights.size
        )

        return PortfolioStressTestReport(
            portfolioValueIdr = portfolioValueIdr,
            resilienceScore = resilienceScore,
            resilienceGrade = resilienceGrade,
            scenarios = scenarios,
            mitigationHint = mitigationHint
        )
    }

    private fun buildHoldings(
        valueByTicker: Map<String, Double>,
        markPriceByTicker: Map<String, Double>,
        portfolioValueIdr: Double,
        riskAnalytics: PortfolioRiskAnalytics?
    ): List<AggregatedHolding> {
        val volByTicker = riskAnalytics?.targetInvVolWeights
            ?.associate { it.ticker.uppercase(Locale.US).trim().removeSuffix(".JK") to it.annualizedVolPct }
            .orEmpty()

        val validVols = volByTicker.values.filter { it > 0.0 }
        val avgVolPct = if (validVols.isNotEmpty()) validVols.average() else 0.0

        val rawHoldings = valueByTicker.map { (ticker, valueIdr) ->
            val sector = IdxIcSector.fromRawSector(IdxSyariahUniverse.findMeta(ticker)?.sector)
            val baseBeta = sectorBaselineBeta(sector)
            val tickerVol = volByTicker[ticker]
            val volAdjustedBeta = if (tickerVol != null && tickerVol > 0.0 && avgVolPct > 0.0) {
                val volRatio = (tickerVol / avgVolPct).coerceIn(0.75, 1.40)
                (baseBeta * (0.65 + 0.35 * volRatio)).coerceIn(0.45, 2.00)
            } else {
                baseBeta
            }
            AggregatedHolding(
                ticker = ticker,
                sector = sector,
                markPrice = markPriceByTicker[ticker] ?: 0.0,
                valueIdr = valueIdr,
                weight = valueIdr / portfolioValueIdr,
                effectiveBeta = volAdjustedBeta
            )
        }

        // Kalibrasi rata-rata beta tertimbang ke betaVsIhsg aktual jika tersedia dan valid
        val observedPortfolioBeta = riskAnalytics?.betaVsIhsg
        if (observedPortfolioBeta != null && observedPortfolioBeta.isFinite() && observedPortfolioBeta > 0.15) {
            val rawWeightedBeta = rawHoldings.sumOf { it.weight * it.effectiveBeta }
            if (rawWeightedBeta > 0.0) {
                val scale = (observedPortfolioBeta / rawWeightedBeta).coerceIn(0.65, 1.50)
                return rawHoldings.map { h ->
                    h.copy(effectiveBeta = (h.effectiveBeta * scale).coerceIn(0.40, 2.20))
                }
            }
        }

        return rawHoldings
    }

    private fun evaluateScenario(
        id: String,
        title: String,
        shockDescription: String,
        holdings: List<AggregatedHolding>,
        portfolioValueIdr: Double,
        shockRateForHolding: (AggregatedHolding) -> Double
    ): StressScenarioResult {
        val impacts = holdings.map { h ->
            val shockRate = shockRateForHolding(h).coerceIn(-0.95, 0.50)
            TickerShockImpact(
                ticker = h.ticker,
                pnlIdr = h.valueIdr * shockRate
            )
        }

        val totalPnlIdr = impacts.sumOf { it.pnlIdr }
        val postShockValueIdr = (portfolioValueIdr + totalPnlIdr).coerceAtLeast(0.0)
        val drawdownPct = if (totalPnlIdr < 0.0 && portfolioValueIdr > 0.0) {
            (abs(totalPnlIdr) / portfolioValueIdr) * 100.0
        } else {
            0.0
        }

        val mostVulnerableTicker = impacts.minByOrNull { it.pnlIdr }?.ticker ?: "-"

        return StressScenarioResult(
            id = id,
            title = title,
            shockDescription = shockDescription,
            estimatedPnlIdr = totalPnlIdr,
            estimatedDrawdownPct = drawdownPct,
            postShockValueIdr = postShockValueIdr,
            mostVulnerableTicker = mostVulnerableTicker,
            severity = severityForDrawdown(drawdownPct)
        )
    }

    private fun sectorBaselineBeta(sector: IdxIcSector): Double = when (sector) {
        IdxIcSector.TECHNOLOGY -> 1.35
        IdxIcSector.PROPERTIES -> 1.20
        IdxIcSector.BASIC_MATERIALS -> 1.18
        IdxIcSector.FINANCIALS -> 1.15
        IdxIcSector.ENERGY -> 1.10
        IdxIcSector.CONSUMER_CYCLICALS -> 1.05
        IdxIcSector.TRANSPORTATION -> 1.05
        IdxIcSector.INDUSTRIALS -> 1.00
        IdxIcSector.INFRASTRUCTURE -> 0.90
        IdxIcSector.CONSUMER_NON_CYCLICALS -> 0.78
        IdxIcSector.HEALTHCARE -> 0.72
    }

    /**
     * Sensitivitas sektoral BEI terhadap pelemahan Rupiah (USD/IDR +4%):
     * - Financials & Consumer (impor bahan baku / daya beli) menerima tekanan tambahan.
     * - Energy & Basic Materials (eksportir berbasis pendapatan USD) memperoleh bantalan parsial positif.
     */
    private fun fxShockForSector(sector: IdxIcSector): Double = when (sector) {
        IdxIcSector.FINANCIALS -> -0.065
        IdxIcSector.CONSUMER_CYCLICALS -> -0.060
        IdxIcSector.CONSUMER_NON_CYCLICALS -> -0.055
        IdxIcSector.PROPERTIES -> -0.055
        IdxIcSector.HEALTHCARE -> -0.050
        IdxIcSector.TECHNOLOGY -> -0.050
        IdxIcSector.TRANSPORTATION -> -0.045
        IdxIcSector.INDUSTRIALS -> -0.035
        IdxIcSector.INFRASTRUCTURE -> -0.035
        IdxIcSector.BASIC_MATERIALS -> 0.015
        IdxIcSector.ENERGY -> 0.020
    }

    private fun severityForDrawdown(drawdownPct: Double): String = when {
        drawdownPct >= 10.0 -> "KRITIS"
        drawdownPct >= 6.0 -> "TINGGI"
        drawdownPct >= 3.0 -> "SEDANG"
        else -> "RENDAH"
    }

    private fun computeResilienceScore(
        scenarios: List<StressScenarioResult>,
        topSectorWeightPct: Double,
        topTickerWeightPct: Double,
        distinctSectorCount: Int
    ): Int {
        if (scenarios.isEmpty()) return 0
        val avgDrawdown = scenarios.map { it.estimatedDrawdownPct }.average()
        val worstDrawdown = scenarios.maxOfOrNull { it.estimatedDrawdownPct } ?: 0.0

        val avgPenalty = avgDrawdown * 3.2
        val tailPenalty = max(0.0, worstDrawdown - 7.0) * 2.2
        val sectorConcPenalty = max(0.0, topSectorWeightPct - 40.0) * 0.35
        val tickerConcPenalty = max(0.0, topTickerWeightPct - 25.0) * 0.40
        val diversificationBonus = when {
            distinctSectorCount >= 4 -> 6.0
            distinctSectorCount == 3 -> 4.0
            distinctSectorCount == 2 -> 2.0
            else -> 0.0
        }

        val rawScore = 100.0 - avgPenalty - tailPenalty - sectorConcPenalty - tickerConcPenalty + diversificationBonus
        return if (rawScore.isFinite()) rawScore.roundToInt().coerceIn(0, 100) else 0
    }

    private fun gradeForScore(score: Int): String = when {
        score >= 85 -> "A"
        score >= 75 -> "B+"
        score >= 65 -> "B"
        score >= 50 -> "C"
        score >= 35 -> "D"
        else -> "E"
    }

    private fun buildMitigationHint(
        topTicker: String,
        topTickerWeightPct: Double,
        topSector: IdxIcSector,
        topSectorWeightPct: Double,
        fxDrawdownPct: Double,
        portfolioBeta: Double,
        distinctSectorCount: Int
    ): String = when {
        topTickerWeightPct > 30.0 ->
            "Konsentrasi emiten $topTicker mencapai ${formatPct(topTickerWeightPct)}. Pertimbangkan memangkas bobot ke <=25% per saham agar risiko gap ARB terkendali."
        topSectorWeightPct > 45.0 ->
            "Eksposur sektor ${topSector.labelId} terlalu dominan (${formatPct(topSectorWeightPct)}). Diversifikasi ke sektor defensif/eksportir untuk menahan guncangan sektoral."
        fxDrawdownPct >= 4.5 ->
            "Portofolio sensitif terhadap pelemahan Rupiah (estimasi turun ${formatPct(fxDrawdownPct)}). Tambah porsi eksportir Energi/Barang Baku atau cadangan kas sebagai bantalan."
        portfolioBeta > 1.15 ->
            "Beta portofolio relatif agresif (${formatDec(portfolioBeta)}x IHSG). Imbangi dengan saham defensif (Konsumer Primer/Kesehatan) atau siapkan buffer kas."
        distinctSectorCount <= 1 ->
            "Seluruh posisi masih berada pada 1 sektor (${topSector.labelId}). Sebar alokasi minimal ke 3 sektor IDX-IC untuk meningkatkan skor ketahanan."
        else ->
            "Struktur portofolio cukup seimbang lintas $distinctSectorCount sektor. Pertahankan batas maks 25%/emiten, 40%/sektor, serta disiplin Stop Loss."
    }

    private fun emptyReport(): PortfolioStressTestReport = PortfolioStressTestReport(
        portfolioValueIdr = 0.0,
        resilienceScore = 0,
        resilienceGrade = "N/A",
        scenarios = emptyList(),
        mitigationHint = "Belum ada posisi portofolio aktif (MATCHED) untuk disimulasikan. Tambahkan posisi untuk menjalankan uji stres BEI."
    )

    private fun formatPct(value: Double): String =
        String.format(Locale.US, "%.1f%%", value)

    private fun formatDec(value: Double): String =
        String.format(Locale.US, "%.2f", value)
}
