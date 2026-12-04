package com.example.domain

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

data class IntermarketAssetSnapshot(
    val symbol: String,
    val label: String,
    val unit: String,
    val lastPrice: Double,
    val change1dPct: Double,
    val change20dPct: Double,
    val trend: String
)

data class SectorMacroImpact(
    val sector: IdxIcSector,
    val bias: String,
    val note: String
)

data class IntermarketMacroSummary(
    val assets: List<IntermarketAssetSnapshot>,
    val macroScore: Int,
    val regimeLabel: String,
    val summaryLine: String,
    val sectorImpacts: List<SectorMacroImpact>
)

/**
 * Pure Kotlin JVM Intermarket Macro Analyzer untuk pasar saham Indonesia (BEI / IHSG).
 * Menganalisis 5 indikator lintas-pasar utama:
 * - IDR=X (USD/IDR)
 * - ^TNX (US 10Y Treasury Yield)
 * - GC=F (Emas / Gold Futures)
 * - BZ=F (Minyak Mentah Brent)
 * - ^GSPC (Indeks S&P 500)
 */
object IntermarketMacroEngine {

    const val SYMBOL_USD_IDR = "IDR=X"
    const val SYMBOL_US10Y = "^TNX"
    const val SYMBOL_GOLD = "GC=F"
    const val SYMBOL_BRENT = "BZ=F"
    const val SYMBOL_SP500 = "^GSPC"

    const val REGIME_TAILWIND = "TAILWIND"
    const val REGIME_NETRAL = "NETRAL"
    const val REGIME_HEADWIND = "HEADWIND"

    const val TREND_UP = "NAIK"
    const val TREND_FLAT = "DATAR"
    const val TREND_DOWN = "TURUN"

    const val BIAS_POSITIVE = "POSITIF"
    const val BIAS_NEUTRAL = "NETRAL"
    const val BIAS_NEGATIVE = "NEGATIF"

    val TRACKED_SYMBOLS: List<String> = listOf(
        SYMBOL_USD_IDR,
        SYMBOL_US10Y,
        SYMBOL_GOLD,
        SYMBOL_BRENT,
        SYMBOL_SP500
    )

    private data class AssetSpec(
        val symbol: String,
        val label: String,
        val unit: String,
        val weight: Double,
        val smaThresholdPct: Double
    )

    private val assetSpecs: List<AssetSpec> = listOf(
        AssetSpec(SYMBOL_USD_IDR, "USD/IDR", "IDR", weight = 0.30, smaThresholdPct = 0.35),
        AssetSpec(SYMBOL_US10Y, "US 10Y Yield", "%", weight = 0.25, smaThresholdPct = 0.50),
        AssetSpec(SYMBOL_GOLD, "Emas", "USD/oz", weight = 0.12, smaThresholdPct = 0.50),
        AssetSpec(SYMBOL_BRENT, "Minyak Brent", "USD/bbl", weight = 0.13, smaThresholdPct = 0.50),
        AssetSpec(SYMBOL_SP500, "S&P 500", "pts", weight = 0.20, smaThresholdPct = 0.50)
    )

    private data class EvaluatedAsset(
        val spec: AssetSpec,
        val snapshot: IntermarketAssetSnapshot,
        val distFromSma20Pct: Double,
        val ihsgSignal: Double
    )

    fun analyze(barsBySymbol: Map<String, List<RawBar>>): IntermarketMacroSummary {
        val normalizedMap = LinkedHashMap<String, List<RawBar>>(barsBySymbol.size)
        for ((k, v) in barsBySymbol) {
            normalizedMap[k.trim().uppercase()] = v
        }

        val evaluated = mutableListOf<EvaluatedAsset>()
        for (spec in assetSpecs) {
            val rawBars = normalizedMap[spec.symbol.uppercase()].orEmpty()
            val cleanBars = rawBars
                .filter { it.close.isFinite() && it.close > 0.0 }
                .sortedBy { it.timestamp }
            if (cleanBars.isEmpty()) continue

            val lastClose = cleanBars.last().close
            val change1dPct = if (cleanBars.size >= 2) {
                val prevClose = cleanBars[cleanBars.size - 2].close
                ((lastClose - prevClose) / prevClose) * 100.0
            } else {
                0.0
            }

            val change20dPct = if (cleanBars.size >= 2) {
                val lookbackIdx = (cleanBars.size - 1 - 20).coerceAtLeast(0)
                val baseClose = cleanBars[lookbackIdx].close
                ((lastClose - baseClose) / baseClose) * 100.0
            } else {
                0.0
            }

            val smaWindow = cleanBars.takeLast(min(20, cleanBars.size))
            val sma20 = smaWindow.sumOf { it.close } / smaWindow.size
            val distFromSma20Pct = if (sma20 > 0.0) {
                ((lastClose - sma20) / sma20) * 100.0
            } else {
                0.0
            }

            val trend = when {
                distFromSma20Pct > spec.smaThresholdPct -> TREND_UP
                distFromSma20Pct < -spec.smaThresholdPct -> TREND_DOWN
                else -> TREND_FLAT
            }

            val snapshot = IntermarketAssetSnapshot(
                symbol = spec.symbol,
                label = spec.label,
                unit = spec.unit,
                lastPrice = round2(lastClose),
                change1dPct = round2(change1dPct),
                change20dPct = round2(change20dPct),
                trend = trend
            )

            val signal = computeIhsgSignal(
                symbol = spec.symbol,
                change1dPct = change1dPct,
                change20dPct = change20dPct,
                distFromSma20Pct = distFromSma20Pct,
                smaThresholdPct = spec.smaThresholdPct
            )

            evaluated.add(
                EvaluatedAsset(
                    spec = spec,
                    snapshot = snapshot,
                    distFromSma20Pct = distFromSma20Pct,
                    ihsgSignal = signal
                )
            )
        }

        val totalWeight = evaluated.sumOf { it.spec.weight }
        val weightedSignal = if (totalWeight > 0.0) {
            evaluated.sumOf { it.ihsgSignal * it.spec.weight } / totalWeight
        } else {
            0.0
        }

        val macroScore = (50.0 + weightedSignal * 50.0).roundToInt().coerceIn(0, 100)
        val regimeLabel = when {
            macroScore >= 60 -> REGIME_TAILWIND
            macroScore <= 40 -> REGIME_HEADWIND
            else -> REGIME_NETRAL
        }

        val bySymbol = evaluated.associateBy { it.spec.symbol }
        val summaryLine = buildSummaryLine(evaluated, regimeLabel, macroScore)
        val sectorImpacts = buildSectorImpacts(bySymbol)

        return IntermarketMacroSummary(
            assets = evaluated.map { it.snapshot },
            macroScore = macroScore,
            regimeLabel = regimeLabel,
            summaryLine = summaryLine,
            sectorImpacts = sectorImpacts
        )
    }

    private fun computeIhsgSignal(
        symbol: String,
        change1dPct: Double,
        change20dPct: Double,
        distFromSma20Pct: Double,
        smaThresholdPct: Double
    ): Double {
        val smaNudge = when {
            distFromSma20Pct > smaThresholdPct -> 0.15
            distFromSma20Pct < -smaThresholdPct -> -0.15
            else -> 0.0
        }

        return when (symbol) {
            // Rupiah melemah (USD/IDR naik) = headwind bagi IHSG; Rupiah menguat = tailwind
            SYMBOL_USD_IDR -> {
                val composite = 0.65 * change20dPct + 0.35 * (change1dPct * 3.0)
                ((-composite / 3.0) - smaNudge).coerceIn(-1.0, 1.0)
            }
            // US 10Y Yield melonjak = headwind bagi emerging market & IHSG; yield melandai = tailwind
            SYMBOL_US10Y -> {
                val composite = 0.70 * change20dPct + 0.30 * (change1dPct * 2.5)
                ((-composite / 8.0) - smaNudge).coerceIn(-1.0, 1.0)
            }
            // S&P 500 menguat = risk-on global (tailwind bagi IHSG)
            SYMBOL_SP500 -> {
                val composite = 0.70 * change20dPct + 0.30 * (change1dPct * 2.5)
                ((composite / 5.0) + smaNudge).coerceIn(-1.0, 1.0)
            }
            // Minyak Brent menguat = tailwind bagi emiten energi & komoditas BEI
            SYMBOL_BRENT -> {
                val composite = 0.70 * change20dPct + 0.30 * (change1dPct * 2.0)
                ((composite / 10.0) + smaNudge * 0.7).coerceIn(-1.0, 1.0)
            }
            // Emas menguat = tailwind bagi emiten tambang logam & barang baku BEI
            SYMBOL_GOLD -> {
                val composite = 0.70 * change20dPct + 0.30 * (change1dPct * 2.0)
                ((composite / 6.0) + smaNudge * 0.7).coerceIn(-1.0, 1.0)
            }
            else -> 0.0
        }
    }

    private fun buildSummaryLine(
        evaluated: List<EvaluatedAsset>,
        regimeLabel: String,
        macroScore: Int
    ): String {
        if (evaluated.isEmpty()) {
            return "Data makro intermarket belum tersedia; pantau teknikal dan fundamental domestik."
        }

        val topDrivers = evaluated
            .sortedByDescending { abs(it.ihsgSignal * it.spec.weight) }
            .take(2)
            .map { driverPhrase(it) }

        val driverText = topDrivers.joinToString(" dan ")
        return when (regimeLabel) {
            REGIME_TAILWIND -> "Makro global mendukung IHSG (Skor $macroScore/100): $driverText."
            REGIME_HEADWIND -> "Tekanan makro membayangi IHSG (Skor $macroScore/100): $driverText."
            else -> "Sentimen makro relatif netral bagi IHSG (Skor $macroScore/100): $driverText."
        }
    }

    private fun driverPhrase(item: EvaluatedAsset): String {
        val snap = item.snapshot
        val pct20 = formatSignedPct(snap.change20dPct)
        return when (snap.symbol) {
            SYMBOL_USD_IDR -> when {
                snap.change20dPct > 0.5 -> "Rupiah melemah (USD/IDR $pct20 20H)"
                snap.change20dPct < -0.5 -> "Rupiah menguat (USD/IDR $pct20 20H)"
                else -> "USD/IDR relatif stabil ($pct20 20H)"
            }
            SYMBOL_US10Y -> when {
                snap.change20dPct > 1.5 -> "Yield US 10Y naik ($pct20 20H)"
                snap.change20dPct < -1.5 -> "Yield US 10Y melandai ($pct20 20H)"
                else -> "Yield US 10Y stabil ($pct20 20H)"
            }
            SYMBOL_SP500 -> when {
                snap.change20dPct > 1.0 -> "S&P 500 menguat ($pct20 20H)"
                snap.change20dPct < -1.0 -> "S&P 500 terkoreksi ($pct20 20H)"
                else -> "S&P 500 bergerak datar ($pct20 20H)"
            }
            SYMBOL_BRENT -> when {
                snap.change20dPct > 2.0 -> "Minyak Brent menguat ($pct20 20H)"
                snap.change20dPct < -2.0 -> "Minyak Brent melemah ($pct20 20H)"
                else -> "Minyak Brent stabil ($pct20 20H)"
            }
            SYMBOL_GOLD -> when {
                snap.change20dPct > 1.5 -> "Emas reli ($pct20 20H)"
                snap.change20dPct < -1.5 -> "Emas terkoreksi ($pct20 20H)"
                else -> "Emas stabil ($pct20 20H)"
            }
            else -> "${snap.label} ($pct20 20H)"
        }
    }

    private fun buildSectorImpacts(bySymbol: Map<String, EvaluatedAsset>): List<SectorMacroImpact> {
        val usdIdr = bySymbol[SYMBOL_USD_IDR]
        val us10y = bySymbol[SYMBOL_US10Y]
        val gold = bySymbol[SYMBOL_GOLD]
        val brent = bySymbol[SYMBOL_BRENT]
        val sp500 = bySymbol[SYMBOL_SP500]

        // 1. Financials (Keuangan): sensitif terhadap kurs IDR & US 10Y Yield (arus dana asing & suku bunga)
        val finScore = combineSignals(
            usdIdr?.ihsgSignal to 0.55,
            us10y?.ihsgSignal to 0.45
        )
        val finBias = scoreToBias(finScore)
        val finNote = when (finBias) {
            BIAS_POSITIVE -> "Rupiah terjaga dan yield US melandai mendukung arus dana asing ke perbankan besar."
            BIAS_NEGATIVE -> "Tekanan pelemahan Rupiah dan kenaikan yield US berisiko memicu outflow di sektor perbankan."
            else -> "Stabilitas kurs IDR dan yield US menjaga valuasi sektor keuangan cenderung netral."
        }

        // 2. Energy (Energi): diuntungkan kenaikan Brent & sebagian terbantu pendapatan USD saat IDR melemah
        val idrExporterBoost = usdIdr?.let { (-it.ihsgSignal * 0.4).coerceIn(-0.4, 0.4) }
        val energyScore = combineSignals(
            brent?.ihsgSignal to 0.75,
            idrExporterBoost to 0.25
        )
        val energyBias = scoreToBias(energyScore)
        val energyNote = when (energyBias) {
            BIAS_POSITIVE -> "Penguatan minyak Brent menopang prospek margin emiten migas dan energi BEI."
            BIAS_NEGATIVE -> "Pelemahan harga minyak Brent menekan sentimen dan estimasi laba emiten energi."
            else -> "Harga energi global bergerak moderat sehingga katalis sektor energi cenderung selektif."
        }

        // 3. Basic Materials (Barang Baku): diuntungkan kenaikan Emas, risk-on global, & pendapatan ekspor USD
        val basicScore = combineSignals(
            gold?.ihsgSignal to 0.60,
            sp500?.ihsgSignal to 0.20,
            idrExporterBoost to 0.20
        )
        val basicBias = scoreToBias(basicScore)
        val basicNote = when (basicBias) {
            BIAS_POSITIVE -> "Kenaikan harga emas dan sentimen komoditas menopang emiten tambang logam & barang baku."
            BIAS_NEGATIVE -> "Koreksi emas dan pelemahan minat risiko global membebani sektor barang baku."
            else -> "Pergerakan emas dan komoditas logam yang terbatas menjaga sektor barang baku netral."
        }

        // 4. Consumer (Konsumer Primer): tertekan bila IDR melemah (bahan baku impor) atau Brent melonjak (biaya logistik)
        val brentCostImpact = brent?.let { -it.ihsgSignal }
        val consumerScore = combineSignals(
            usdIdr?.ihsgSignal to 0.65,
            brentCostImpact to 0.35
        )
        val consumerBias = scoreToBias(consumerScore)
        val consumerNote = when (consumerBias) {
            BIAS_POSITIVE -> "Penguatan Rupiah dan biaya energi yang terkendali meringankan beban bahan baku impor konsumer."
            BIAS_NEGATIVE -> "Pelemahan Rupiah atau lonjakan energi berpotensi menekan margin emiten konsumer berbasis impor."
            else -> "Biaya bahan baku impor dan energi relatif terkendali bagi emiten konsumer defensif."
        }

        return listOf(
            SectorMacroImpact(IdxIcSector.FINANCIALS, finBias, finNote),
            SectorMacroImpact(IdxIcSector.ENERGY, energyBias, energyNote),
            SectorMacroImpact(IdxIcSector.BASIC_MATERIALS, basicBias, basicNote),
            SectorMacroImpact(IdxIcSector.CONSUMER_NON_CYCLICALS, consumerBias, consumerNote)
        )
    }

    private fun combineSignals(vararg weightedSignals: Pair<Double?, Double>): Double {
        var sum = 0.0
        var totalWeight = 0.0
        for ((signal, weight) in weightedSignals) {
            if (signal != null && signal.isFinite()) {
                sum += signal * weight
                totalWeight += weight
            }
        }
        return if (totalWeight > 0.0) (sum / totalWeight).coerceIn(-1.0, 1.0) else 0.0
    }

    private fun scoreToBias(score: Double): String = when {
        score >= 0.20 -> BIAS_POSITIVE
        score <= -0.20 -> BIAS_NEGATIVE
        else -> BIAS_NEUTRAL
    }

    private fun round2(value: Double): Double {
        if (!value.isFinite()) return 0.0
        return (value * 100.0).roundToInt() / 100.0
    }

    private fun formatSignedPct(value: Double): String {
        val rounded = round2(value)
        val sign = if (rounded > 0.0) "+" else ""
        return "$sign$rounded%"
    }
}
