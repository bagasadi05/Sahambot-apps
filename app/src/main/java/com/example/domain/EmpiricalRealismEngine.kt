package com.example.domain

import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ============================================================================
// MODULE 1: EMPIRICAL HISTORICAL ANALOG MATCHING
// ============================================================================

data class EmpiricalAnalogResult(
    val forwardDays: Int,
    val sampleCount: Int,
    val hitRatePct: Double,
    val medianReturnPct: Double,
    val avgReturnPct: Double,
    val worstDrawdownPct: Double,
    val bestReturnPct: Double,
    val currentTrendRegime: String,
    val currentRsi14: Double?,
    val currentVolatilityPct: Double?,
    val confidenceLabel: String,
    val evidenceSentence: String
)

// ============================================================================
// MODULE 2: DATA CONFIDENCE & TRANSPARENCY AUDIT
// ============================================================================

enum class DataConfidenceTier(val code: String, val labelId: String) {
    TINGGI("TINGGI", "Tinggi (Data Utama Lengkap)"),
    SEDANG("SEDANG", "Sedang (Sebagian Parsial/Proxy)"),
    RENDAH("RENDAH", "Rendah (Banyak Data Kosong/Proxy)")
}

data class DataConfidenceAudit(
    val completenessPct: Int,
    val actualFieldsCount: Int,
    val totalFieldsCount: Int,
    val missingOrProxyFields: List<String>,
    val tier: DataConfidenceTier,
    val tierLabel: String,
    val honestyNote: String
)

// ============================================================================
// MODULE 3: INTRA-SECTOR PEER COMPARISON (IDX-IC)
// ============================================================================

data class SectorPeerRow(
    val ticker: String,
    val name: String,
    val price: Double?,
    val changePercent: Double?,
    val powerScore: Int?,
    val rsIhsg20d: Double?,
    val netRiskReward: Double?,
    val verdict: String?,
    val isTarget: Boolean = false
)

data class IntraSectorPeerReport(
    val targetTicker: String,
    val sector: IdxIcSector,
    val rankInSector: Int,
    val sectorTotal: Int,
    val targetPowerScore: Int?,
    val sectorMedianPowerScore: Double?,
    val peers: List<SectorPeerRow>,
    val leadershipSummary: String
)

// ============================================================================
// MODULE 4: BEI EXECUTION REALISM & LIQUIDITY PROFILE
// ============================================================================

enum class LiquidityGrade(val labelId: String) {
    SANGAT_LIKUID("SANGAT LIKUID"),
    LIKUID("LIKUID"),
    SEDANG("SEDANG"),
    TIPIS("TIPIS")
}

data class BeiExecutionRealismReport(
    val priceIdr: Double,
    val tickFractionIdr: Int,
    val isFcaBoard: Boolean,
    val boardLabel: String,
    val araLimitPct: Double,
    val arbLimitPct: Double,
    val araPriceIdr: Double,
    val arbPriceIdr: Double,
    val adtv20dIdr: Double,
    val orderValueIdr: Double,
    val orderToAdtvPct: Double,
    val liquidityGrade: LiquidityGrade,
    val liquidityGradeLabel: String,
    val distTo52wHighPct: Double?,
    val estimatedSlippagePct: Double,
    val roundTripCostPct: Double,
    val warnings: List<String>
)

// ============================================================================
// MODULE 5: PRE-MORTEM RISK ASSESSMENT ("KENAPA SKENARIO INI BISA GAGAL?")
// ============================================================================

enum class RiskSeverity(val labelId: String, val priority: Int) {
    TINGGI("TINGGI", 3),
    SEDANG("SEDANG", 2),
    RENDAH("RENDAH", 1)
}

data class PreMortemRiskItem(
    val category: String,
    val title: String,
    val severity: RiskSeverity,
    val evidence: String,
    val mitigation: String
)

// ============================================================================
// UNIFIED EMPIRICAL REALISM REPORT
// ============================================================================

data class EmpiricalRealismReport(
    val ticker: String,
    val sector: IdxIcSector,
    val analog: EmpiricalAnalogResult,
    val dataConfidence: DataConfidenceAudit,
    val intraSectorPeers: IntraSectorPeerReport,
    val beiExecution: BeiExecutionRealismReport,
    val preMortemTitle: String = "Kenapa Skenario Ini Bisa Gagal?",
    val preMortemRisks: List<PreMortemRiskItem>,
    val overallCredibilityScore: Int,
    val executiveSummary: String
)

/**
 * Pure-Kotlin JVM Empirical Realism & Credibility Engine for IDX (BEI) stocks.
 * Zero Android dependencies. Delivers 5 quantitative credibility modules:
 * 1. Historical Non-Overlapping Empirical Analog Matching
 * 2. Data Completeness & Proxy Honesty Audit
 * 3. IDX-IC Intra-Sector Peer Comparison & Leadership Ranking
 * 4. BEI Execution Realism (Official ARA/ARB Tiers, 20D ADTV, Slippage, 52W Distance)
 * 5. Data-Backed Pre-Mortem Failure Modes ("Kenapa Skenario Ini Bisa Gagal?")
 */
object EmpiricalRealismEngine {

    private const val RSI_TOLERANCE = 12.0
    private const val VOL_TOLERANCE_PCT = 10.0
    private const val TRADING_DAYS_PER_YEAR = 252.0

    private enum class TrendRegime(val code: String, val labelId: String) {
        BULL_ALIGNED("BULL_ALIGNED", "Bullish Alignment (Close >= SMA20 >= SMA50)"),
        PULLBACK_UPTREND("PULLBACK_UPTREND", "Pullback di Uptrend (Close < SMA20, SMA20 >= SMA50)"),
        REBOUND_DOWNTREND("REBOUND_DOWNTREND", "Rebound di Downtrend (Close >= SMA20, SMA20 < SMA50)"),
        BEAR_ALIGNED("BEAR_ALIGNED", "Bearish Alignment (Close < SMA20 < SMA50)")
    }

    private enum class VolatilityBand(val labelId: String) {
        LOW("rendah (<25%)"),
        MODERATE("moderat (25%-45%)"),
        HIGH("tinggi (>45%)")
    }

    private data class AnalogSample(
        val forwardReturnPct: Double,
        val maxDrawdownPct: Double
    )

    // ------------------------------------------------------------------------
    // MODULE 1: EMPIRICAL ANALOG MATCHING
    // ------------------------------------------------------------------------

    fun computeEmpiricalAnalog(
        bars: List<RawBar>,
        forwardDays: Int = 20
    ): EmpiricalAnalogResult {
        val horizon = forwardDays.coerceIn(5, 60)
        val cleanBars = bars.filter {
            it.close.isFinite() && it.close > 0.0 &&
                it.low.isFinite() && it.low > 0.0 &&
                it.high.isFinite() && it.high > 0.0
        }

        val minRequired = 50 + horizon + 2
        if (cleanBars.size < minRequired) {
            return EmpiricalAnalogResult(
                forwardDays = horizon,
                sampleCount = 0,
                hitRatePct = 0.0,
                medianReturnPct = 0.0,
                avgReturnPct = 0.0,
                worstDrawdownPct = 0.0,
                bestReturnPct = 0.0,
                currentTrendRegime = "DATA_TERBATAS",
                currentRsi14 = null,
                currentVolatilityPct = null,
                confidenceLabel = "TIDAK CUKUP DATA",
                evidenceSentence = "Riwayat harga hanya ${cleanBars.size} bar (minimal $minRequired bar untuk uji analog $horizon hari bursa)."
            )
        }

        val closes = cleanBars.map { it.close }
        val sma20 = LocalAnalyticsEngine.computeSma(closes, 20)
        val sma50 = LocalAnalyticsEngine.computeSma(closes, 50)
        val rsi14 = LocalAnalyticsEngine.computeRsi14(closes, 14)
        val annVol20 = computeRollingAnnualizedVolPct(closes, 20)

        val lastIdx = cleanBars.lastIndex
        val curClose = closes[lastIdx]
        val curSma20 = sma20[lastIdx]
        val curSma50 = sma50[lastIdx]
        val curRsi = rsi14[lastIdx]
        val curVol = annVol20[lastIdx]

        if (curSma20 == null || curSma50 == null || curRsi == null || curVol == null) {
            return EmpiricalAnalogResult(
                forwardDays = horizon,
                sampleCount = 0,
                hitRatePct = 0.0,
                medianReturnPct = 0.0,
                avgReturnPct = 0.0,
                worstDrawdownPct = 0.0,
                bestReturnPct = 0.0,
                currentTrendRegime = "DATA_TERBATAS",
                currentRsi14 = curRsi,
                currentVolatilityPct = curVol,
                confidenceLabel = "TIDAK CUKUP DATA",
                evidenceSentence = "Indikator SMA20/SMA50/RSI14/Volatilitas terkini belum lengkap untuk pencocokan analog historis."
            )
        }

        val curRegime = classifyTrendRegime(curClose, curSma20, curSma50)
        val curVolBand = classifyVolatilityBand(curVol)

        val samples = mutableListOf<AnalogSample>()
        var idx = 49
        val maxStartIdx = lastIdx - horizon
        while (idx <= maxStartIdx) {
            val s20 = sma20[idx]
            val s50 = sma50[idx]
            val r = rsi14[idx]
            val v = annVol20[idx]

            if (s20 != null && s50 != null && r != null && v != null) {
                val regime = classifyTrendRegime(closes[idx], s20, s50)
                val volBand = classifyVolatilityBand(v)
                val rsiMatch = abs(r - curRsi) <= RSI_TOLERANCE
                val volMatch = (volBand == curVolBand) || (abs(v - curVol) <= VOL_TOLERANCE_PCT)

                if (regime == curRegime && rsiMatch && volMatch) {
                    val entryClose = closes[idx]
                    val exitClose = closes[idx + horizon]
                    val fwdRetPct = ((exitClose - entryClose) / entryClose) * 100.0

                    var worstDdPct = 0.0
                    for (k in (idx + 1)..(idx + horizon)) {
                        val ddPct = ((cleanBars[k].low - entryClose) / entryClose) * 100.0
                        if (ddPct < worstDdPct) worstDdPct = ddPct
                    }

                    if (fwdRetPct.isFinite() && worstDdPct.isFinite()) {
                        samples += AnalogSample(
                            forwardReturnPct = fwdRetPct,
                            maxDrawdownPct = worstDdPct
                        )
                        // Enforce strictly non-overlapping forward windows
                        idx += horizon
                        continue
                    }
                }
            }
            idx++
        }

        if (samples.isEmpty()) {
            return EmpiricalAnalogResult(
                forwardDays = horizon,
                sampleCount = 0,
                hitRatePct = 0.0,
                medianReturnPct = 0.0,
                avgReturnPct = 0.0,
                worstDrawdownPct = 0.0,
                bestReturnPct = 0.0,
                currentTrendRegime = curRegime.labelId,
                currentRsi14 = curRsi,
                currentVolatilityPct = curVol,
                confidenceLabel = "TIDAK CUKUP DATA",
                evidenceSentence = "Tidak ditemukan setup historis non-overlapping yang cocok dengan rezim ${curRegime.labelId}, RSI ${fmt1(curRsi)} (±12), dan volatilitas ${curVolBand.labelId}."
            )
        }

        val returns = samples.map { it.forwardReturnPct }
        val sortedReturns = returns.sorted()
        val hitRate = (samples.count { it.forwardReturnPct > 0.0 } * 100.0) / samples.size.toDouble()
        val medianRet = computeMedian(sortedReturns)
        val avgRet = returns.average()
        val worstDd = samples.minOf { it.maxDrawdownPct }
        val bestRet = sortedReturns.last()

        val confidenceLabel = when {
            samples.size >= 12 -> "TINGGI"
            samples.size >= 6 -> "SEDANG"
            else -> "TERBATAS"
        }

        val evidenceSentence =
            "Dari ${samples.size} setup historis non-overlapping serupa (${curRegime.labelId}, " +
                "RSI ${fmt1(curRsi)} ±12, volatilitas ${curVolBand.labelId}), " +
                "${fmt1(hitRate)}% berakhir positif dalam $horizon hari bursa " +
                "dengan median ${fmtSigned(medianRet)}, rata-rata ${fmtSigned(avgRet)}, " +
                "terbaik ${fmtSigned(bestRet)}, dan drawdown terburuk ${fmtSigned(worstDd)}."

        return EmpiricalAnalogResult(
            forwardDays = horizon,
            sampleCount = samples.size,
            hitRatePct = hitRate,
            medianReturnPct = medianRet,
            avgReturnPct = avgRet,
            worstDrawdownPct = worstDd,
            bestReturnPct = bestRet,
            currentTrendRegime = curRegime.labelId,
            currentRsi14 = curRsi,
            currentVolatilityPct = curVol,
            confidenceLabel = confidenceLabel,
            evidenceSentence = evidenceSentence
        )
    }

    // ------------------------------------------------------------------------
    // MODULE 2: DATA CONFIDENCE & TRANSPARENCY AUDIT
    // ------------------------------------------------------------------------

    fun auditDataConfidence(
        detail: StockDetailResponse,
        bars: List<RawBar>,
        hasNews: Boolean = false
    ): DataConfidenceAudit {
        val missingOrProxy = mutableListOf<String>()
        var actualCount = 0
        val totalFields = 13

        val validBars = bars.filter { it.close.isFinite() && it.close > 0.0 }
        val hasPriceHistory = validBars.size >= 60 && (detail.price?.let { it.isFinite() && it > 0.0 } == true)
        if (hasPriceHistory) actualCount++ else missingOrProxy += "Riwayat Harga OHLCV (<60 bar atau harga kosong)"

        val activeVolDays = validBars.takeLast(20).count { it.volume > 0L }
        if (activeVolDays >= 15) actualCount++ else missingOrProxy += "Data Volume 20H Tidak Lengkap ($activeVolDays/20 hari)"

        val has52w = (detail.fiftyTwoWeekHigh?.let { it.isFinite() && it > 0.0 } == true) &&
            (detail.fiftyTwoWeekLow?.let { it.isFinite() && it > 0.0 } == true)
        if (has52w) actualCount++ else missingOrProxy += "Rentang Harga 52 Minggu"

        val fund = detail.fundamental
        if (fund?.per?.let { it.isFinite() && it > 0.0 } == true) actualCount++ else missingOrProxy += "PER (Price-to-Earnings)"
        if (fund?.pbv?.let { it.isFinite() && it > 0.0 } == true) actualCount++ else missingOrProxy += "PBV (Price-to-Book)"
        if (fund?.roePct?.isFinite() == true) actualCount++ else missingOrProxy += "ROE (Return on Equity)"
        if (fund?.derRatio?.isFinite() == true) actualCount++ else missingOrProxy += "DER (Debt-to-Equity)"
        if (fund?.marketCapIdr?.let { it.isFinite() && it > 0.0 } == true) actualCount++ else missingOrProxy += "Kapitalisasi Pasar (Market Cap)"

        val hasMarginOrCashFlow = (fund?.npmPct?.isFinite() == true) || (fund?.fcfYieldPct?.isFinite() == true)
        if (hasMarginOrCashFlow) actualCount++ else missingOrProxy += "Margin / Arus Kas (NPM & FCF Yield)"

        if (fund?.quarterly?.isNotEmpty() == true) actualCount++ else missingOrProxy += "Laporan Pertumbuhan Kuartalan"

        val hasLevels = (detail.levels?.sl1xAtr?.let { it.isFinite() && it > 0.0 } == true) &&
            (detail.levels.tp1?.let { it.isFinite() && it > 0.0 } == true)
        if (hasLevels) actualCount++ else missingOrProxy += "Level Eksekusi Teknikal (Entry/SL/TP)"

        if (hasNews) actualCount++ else missingOrProxy += "Berita & Sentimen Emiten Terkini"

        // Honest institutional disclosure: standalone feed lacks official IDX Broker Summary / Foreign Flow tape
        missingOrProxy += "Broker Summary & Aliran Dana Asing Resmi BEI (Proxy VWAP/CMF)"

        val completenessPct = ((actualCount * 100.0) / totalFields.toDouble()).roundToInt().coerceIn(0, 100)
        val tier = when {
            completenessPct >= 75 -> DataConfidenceTier.TINGGI
            completenessPct >= 50 -> DataConfidenceTier.SEDANG
            else -> DataConfidenceTier.RENDAH
        }

        val intradayClause = if (detail.isIntradayBar) " Bar terakhir masih intraday (belum final penutupan 16:00 WIB)." else ""
        val honestyNote = when (tier) {
            DataConfidenceTier.TINGGI ->
                "$actualCount dari $totalFields dimensi data aktual terverifikasi ($completenessPct%). " +
                    "Catatan jujur: analisis bandarmologi tetap memakai proxy VWAP/CMF tanpa broker summary resmi BEI.$intradayClause"
            DataConfidenceTier.SEDANG ->
                "$actualCount dari $totalFields dimensi data aktual tersedia ($completenessPct%); " +
                    "${missingOrProxy.size} komponen kosong/proxy. Validasi ulang laporan keuangan terbaru sebelum eksekusi.$intradayClause"
            DataConfidenceTier.RENDAH ->
                "Hanya $actualCount dari $totalFields dimensi data aktual tersedia ($completenessPct%). " +
                    "Skor sangat bergantung pada teknikal/proxy; jangan jadikan keputusan tunggal tanpa cek keterbukaan informasi IDX.$intradayClause"
        }

        return DataConfidenceAudit(
            completenessPct = completenessPct,
            actualFieldsCount = actualCount,
            totalFieldsCount = totalFields,
            missingOrProxyFields = missingOrProxy,
            tier = tier,
            tierLabel = tier.code,
            honestyNote = honestyNote
        )
    }

    // ------------------------------------------------------------------------
    // MODULE 3: INTRA-SECTOR PEER COMPARISON
    // ------------------------------------------------------------------------

    fun computeIntraSectorPeers(
        targetTicker: String,
        targetSector: IdxIcSector,
        universeItems: List<ScreenerItemDto>
    ): IntraSectorPeerReport {
        val cleanTarget = normalizeTicker(targetTicker)

        // Deduplicate by normalized ticker and filter to target IDX-IC sector
        val dedupedSector = LinkedHashMap<String, ScreenerItemDto>()
        for (item in universeItems) {
            val tk = normalizeTicker(item.ticker)
            if (tk.isEmpty()) continue
            if (IdxIcSector.fromRawSector(item.sector) == targetSector) {
                val existing = dedupedSector[tk]
                if (existing == null || (item.powerScore ?: -1) > (existing.powerScore ?: -1)) {
                    dedupedSector[tk] = item
                }
            }
        }

        val sortedSector = dedupedSector.values.sortedWith(
            compareByDescending<ScreenerItemDto> { it.powerScore ?: Int.MIN_VALUE }
                .thenByDescending { it.rsIhsg20d?.takeIf { v -> v.isFinite() } ?: Double.NEGATIVE_INFINITY }
                .thenByDescending { it.changePercent?.takeIf { v -> v.isFinite() } ?: Double.NEGATIVE_INFINITY }
                .thenBy { normalizeTicker(it.ticker) }
        )

        val sectorTotal = sortedSector.size
        val targetIndex = sortedSector.indexOfFirst { normalizeTicker(it.ticker) == cleanTarget }
        val rankInSector = if (targetIndex >= 0) targetIndex + 1 else 0
        val targetItem = if (targetIndex >= 0) sortedSector[targetIndex] else null

        val validScores = sortedSector.mapNotNull { it.powerScore?.toDouble() }.sorted()
        val sectorMedianScore = if (validScores.isNotEmpty()) computeMedian(validScores) else null

        val nonTargetItems = sortedSector.filter { normalizeTicker(it.ticker) != cleanTarget }
        val closestPeersRaw = if (targetItem != null && nonTargetItems.size > 5) {
            val targetScore = targetItem.powerScore?.toDouble()
            val targetRs = targetItem.rsIhsg20d?.takeIf { it.isFinite() }
            nonTargetItems
                .sortedWith(
                    compareBy<ScreenerItemDto> { peer ->
                        val peerScore = peer.powerScore?.toDouble()
                        if (targetScore != null && peerScore != null) {
                            abs(peerScore - targetScore)
                        } else {
                            val peerIdx = sortedSector.indexOf(peer)
                            abs(peerIdx - targetIndex).toDouble() * 10.0
                        }
                    }.thenBy { peer ->
                        val peerRs = peer.rsIhsg20d?.takeIf { it.isFinite() }
                        if (targetRs != null && peerRs != null) abs(peerRs - targetRs) else Double.MAX_VALUE
                    }.thenByDescending { it.powerScore ?: Int.MIN_VALUE }
                )
                .take(5)
                .sortedByDescending { it.powerScore ?: Int.MIN_VALUE }
        } else {
            nonTargetItems.take(5)
        }

        val peerRows = closestPeersRaw.map { item ->
            SectorPeerRow(
                ticker = normalizeTicker(item.ticker),
                name = item.name?.takeIf { it.isNotBlank() } ?: normalizeTicker(item.ticker),
                price = item.price?.takeIf { it.isFinite() && it > 0.0 },
                changePercent = item.changePercent?.takeIf { it.isFinite() },
                powerScore = item.powerScore,
                rsIhsg20d = item.rsIhsg20d?.takeIf { it.isFinite() },
                netRiskReward = item.netRiskReward?.takeIf { it.isFinite() },
                verdict = item.verdict,
                isTarget = false
            )
        }

        val leadershipSummary = buildLeadershipSummary(
            cleanTarget = cleanTarget,
            sector = targetSector,
            rankInSector = rankInSector,
            sectorTotal = sectorTotal,
            targetPowerScore = targetItem?.powerScore,
            sectorMedianPowerScore = sectorMedianScore,
            topLeader = sortedSector.firstOrNull()
        )

        return IntraSectorPeerReport(
            targetTicker = cleanTarget,
            sector = targetSector,
            rankInSector = rankInSector,
            sectorTotal = sectorTotal,
            targetPowerScore = targetItem?.powerScore,
            sectorMedianPowerScore = sectorMedianScore,
            peers = peerRows,
            leadershipSummary = leadershipSummary
        )
    }

    // ------------------------------------------------------------------------
    // MODULE 4: BEI EXECUTION REALISM
    // ------------------------------------------------------------------------

    fun computeBeiExecutionRealism(
        price: Double,
        bars: List<RawBar>,
        orderValueIdr: Double,
        board: String?,
        fiftyTwoWeekHigh: Double?
    ): BeiExecutionRealismReport {
        val safePrice = if (price.isFinite() && price > 0.0) price else 0.0
        val safeOrderValue = if (orderValueIdr.isFinite() && orderValueIdr > 0.0) orderValueIdr else 0.0
        val normBoard = board?.trim().orEmpty()
        val isFca = BeiPricing.isFcaBoard(normBoard) || normBoard.lowercase(Locale.US).contains("ppk")
        val boardLabel = when {
            isFca -> "Papan Pemantauan Khusus (FCA/PPK)"
            normBoard.isNotEmpty() -> "Papan $normBoard"
            else -> "Papan Reguler BEI"
        }

        val tickFraction = if (safePrice > 0.0) BeiPricing.fractionForPrice(safePrice) else 1
        // Official BEI asymmetric ARA/ARB limits (eff. 8 Apr 2025): 10% FCA/PPK; ARA 35%/25%/20%, ARB 15% flat
        val arbLimitPct = BeiPricing.arbLimitPctForPrice(safePrice, isFca)
        val araLimitPct = if (safePrice > 0.0) BeiPricing.araLimitPctForPrice(safePrice, isFca) else {
            if (isFca) BeiPricing.ARB_FCA_LIMIT_PCT else BeiPricing.ARA_MID_TIER_PCT
        }

        val araPriceIdr = if (safePrice > 0.0) {
            BeiPricing.roundToBeiFraction(safePrice * (1.0 + araLimitPct / 100.0), BeiRoundingMode.FLOOR)
        } else 0.0

        val minBoardFloor = if (isFca) 1.0 else 50.0
        val arbPriceIdr = if (safePrice > 0.0) {
            val rawArb = max(minBoardFloor, safePrice * (1.0 - arbLimitPct / 100.0))
            BeiPricing.roundToBeiFraction(rawArb, BeiRoundingMode.CEIL)
        } else 0.0

        val validBars = bars.filter { it.close.isFinite() && it.close > 0.0 }
        val recent20 = validBars.takeLast(20)
        val adtv20dIdr = if (recent20.isNotEmpty()) {
            recent20.map { it.close * it.volume.coerceAtLeast(0L).toDouble() }.average()
        } else 0.0

        val orderToAdtvPct = when {
            safeOrderValue <= 0.0 -> 0.0
            adtv20dIdr > 0.0 -> (safeOrderValue / adtv20dIdr) * 100.0
            else -> 100.0
        }

        val liquidityGrade = when {
            adtv20dIdr >= 50_000_000_000.0 -> LiquidityGrade.SANGAT_LIKUID
            adtv20dIdr >= 10_000_000_000.0 -> LiquidityGrade.LIKUID
            adtv20dIdr >= 2_000_000_000.0 -> LiquidityGrade.SEDANG
            else -> LiquidityGrade.TIPIS
        }

        val resolved52wHigh = fiftyTwoWeekHigh?.takeIf { it.isFinite() && it > 0.0 }
            ?: validBars.takeLast(252).maxOfOrNull { it.high }?.takeIf { it.isFinite() && it > 0.0 }

        val distTo52wHighPct = if (safePrice > 0.0 && resolved52wHigh != null) {
            ((safePrice - resolved52wHigh) / resolved52wHigh) * 100.0
        } else null

        val tickSpreadPct = if (safePrice > 0.0) (tickFraction.toDouble() / safePrice) * 100.0 else 0.50
        val baseImpactPct = when (liquidityGrade) {
            LiquidityGrade.SANGAT_LIKUID -> 0.08
            LiquidityGrade.LIKUID -> 0.18
            LiquidityGrade.SEDANG -> 0.40
            LiquidityGrade.TIPIS -> 0.90
        }
        val participationImpactPct = min(4.5, 0.65 * sqrt(orderToAdtvPct.coerceAtLeast(0.0)))
        val fcaSurchargePct = if (isFca) 0.75 else 0.0
        val estimatedSlippagePct = (max(tickSpreadPct, baseImpactPct) + participationImpactPct + fcaSurchargePct)
            .coerceIn(0.05, 10.0)
        val roundTripCostPct = (BeiPricing.BEP_BUFFER_RATE * 100.0) + estimatedSlippagePct

        val warnings = mutableListOf<String>()
        if (isFca) {
            warnings += "Emiten berada di Papan Pemantauan Khusus (FCA/PPK): batas ARA/ARB ±10% dengan mekanisme periodic call auction sehingga antrean bisa tidak terisi."
        }
        if (liquidityGrade == LiquidityGrade.TIPIS) {
            warnings += "Likuiditas TIPIS (ADTV 20H ${BeiPricing.formatIdr(adtv20dIdr)}): risiko bid-ask spread lebar dan sulit keluar cepat saat koreksi."
        }
        if (orderToAdtvPct >= 1.0) {
            warnings += "Nilai order (${BeiPricing.formatIdr(safeOrderValue)}) setara ${fmt2(orderToAdtvPct)}% dari ADTV 20H (>1%): pecah eksekusi ke beberapa termin."
        }
        if (!isFca && safePrice in 1.0..55.0) {
            warnings += "Harga mendekati batas bawah Rp50 (gocap): risiko saham tidur/illikuid sangat tinggi."
        }
        if (distTo52wHighPct != null) {
            when {
                distTo52wHighPct >= -2.5 ->
                    warnings += "Harga hanya ${fmt1(abs(distTo52wHighPct))}% di bawah 52W High: waspadai aksi profit-taking di area resistance."
                distTo52wHighPct <= -40.0 ->
                    warnings += "Harga sudah terkoreksi ${fmt1(abs(distTo52wHighPct))}% dari 52W High: konfirmasi pembalikan tren agar tidak menangkap pisau jatuh."
            }
        }
        if (roundTripCostPct >= 1.25) {
            warnings += "Total gesekan eksekusi (fee BEI 0.40% + estimasi slippage ${fmt2(estimatedSlippagePct)}%) mencapai ${fmt2(roundTripCostPct)}%."
        }

        return BeiExecutionRealismReport(
            priceIdr = safePrice,
            tickFractionIdr = tickFraction,
            isFcaBoard = isFca,
            boardLabel = boardLabel,
            araLimitPct = araLimitPct,
            arbLimitPct = arbLimitPct,
            araPriceIdr = araPriceIdr,
            arbPriceIdr = arbPriceIdr,
            adtv20dIdr = adtv20dIdr,
            orderValueIdr = safeOrderValue,
            orderToAdtvPct = orderToAdtvPct,
            liquidityGrade = liquidityGrade,
            liquidityGradeLabel = liquidityGrade.labelId,
            distTo52wHighPct = distTo52wHighPct,
            estimatedSlippagePct = estimatedSlippagePct,
            roundTripCostPct = roundTripCostPct,
            warnings = warnings
        )
    }

    // ------------------------------------------------------------------------
    // MODULE 5: PRE-MORTEM FAILURE MODES ("KENAPA SKENARIO INI BISA GAGAL?")
    // ------------------------------------------------------------------------

    fun buildPreMortemRisks(
        detail: StockDetailResponse,
        bars: List<RawBar>,
        regime: RegimeResponse? = null,
        analog: EmpiricalAnalogResult? = null,
        dataAudit: DataConfidenceAudit? = null,
        peerReport: IntraSectorPeerReport? = null,
        executionReport: BeiExecutionRealismReport? = null
    ): List<PreMortemRiskItem> {
        val candidates = mutableListOf<PreMortemRiskItem>()

        // 1. IHSG / Macro Regime Risk
        val exposure = regime?.exposureScale?.takeIf { it.isFinite() }
        val regimeLabel = regime?.label?.takeIf { it.isNotBlank() } ?: regime?.status.orEmpty()
        val regimeNorm = regimeLabel.lowercase(Locale.US)
        val isDefensiveRegime = (exposure != null && exposure < 0.75) ||
            regimeNorm.contains("bear") ||
            regimeNorm.contains("defens") ||
            regimeNorm.contains("risk-off") ||
            regimeNorm.contains("down")
        val ihsgVol = regime?.vol20Pct?.takeIf { it.isFinite() }
        if (isDefensiveRegime || (ihsgVol != null && ihsgVol >= 20.0)) {
            val sev = if (exposure != null && exposure <= 0.5) RiskSeverity.TINGGI else RiskSeverity.SEDANG
            val expText = exposure?.let { "skala eksposur ${(it * 100).roundToInt()}%" } ?: "rezim defensif"
            val volText = ihsgVol?.let { ", volatilitas IHSG 20H ${fmt1(it)}%" } ?: ""
            candidates += PreMortemRiskItem(
                category = "REGIME_IHSG",
                title = "Tekanan Rezim Pasar IHSG ($regimeLabel)",
                severity = sev,
                evidence = "IHSG berada pada kondisi ${regimeLabel.ifBlank { "defensif" }} ($expText$volText), di mana korelasi penurunan pasar sering menyeret saham individual.",
                mitigation = "Kurangi ukuran posisi mengikuti skala eksposur IHSG dan hindari mengejar breakout tanpa konfirmasi volume."
            )
        }

        // 2. Liquidity, FCA & Execution Friction Risk
        if (executionReport != null) {
            when {
                executionReport.isFcaBoard -> {
                    candidates += PreMortemRiskItem(
                        category = "BEI_EXECUTION",
                        title = "Risiko Papan Pemantauan Khusus (FCA/PPK)",
                        severity = RiskSeverity.TINGGI,
                        evidence = "Saham tercatat di ${executionReport.boardLabel} dengan batas ARA/ARB ±${fmt0(executionReport.araLimitPct)}% dan estimasi slippage ${fmt2(executionReport.estimatedSlippagePct)}%.",
                        mitigation = "Gunakan limit order ketat pada sesi periodic call auction dan batasi alokasi modal risiko tinggi."
                    )
                }
                executionReport.liquidityGrade == LiquidityGrade.TIPIS || executionReport.orderToAdtvPct >= 1.0 -> {
                    candidates += PreMortemRiskItem(
                        category = "BEI_EXECUTION",
                        title = "Risiko Likuiditas & Dampak Pasar",
                        severity = RiskSeverity.TINGGI,
                        evidence = "ADTV 20H hanya ${BeiPricing.formatIdr(executionReport.adtv20dIdr)} (${executionReport.liquidityGradeLabel}); order mencapai ${fmt2(executionReport.orderToAdtvPct)}% ADTV dengan estimasi biaya gesekan ${fmt2(executionReport.roundTripCostPct)}%.",
                        mitigation = "Pecah order menjadi beberapa termin kecil dan pastikan jarak target profit jauh melampaui biaya gesekan."
                    )
                }
            }
        }

        // 3. Empirical Analog / Historical Edge Risk
        if (analog != null) {
            if (analog.sampleCount == 0 || analog.sampleCount < 5) {
                candidates += PreMortemRiskItem(
                    category = "EMPIRICAL_ANALOG",
                    title = "Bukti Historis Setup Masih Tipis",
                    severity = RiskSeverity.SEDANG,
                    evidence = "Hanya ditemukan ${analog.sampleCount} setup analog non-overlapping dalam riwayat harga (${analog.confidenceLabel}).",
                    mitigation = "Perlakukan probabilitas sebagai estimasi awal; terapkan stop-loss disiplin tanpa menambah posisi saat rugi."
                )
            } else if (analog.hitRatePct < 52.0 || analog.worstDrawdownPct <= -10.0) {
                val sev = if (analog.hitRatePct < 45.0 || analog.worstDrawdownPct <= -15.0) {
                    RiskSeverity.TINGGI
                } else {
                    RiskSeverity.SEDANG
                }
                candidates += PreMortemRiskItem(
                    category = "EMPIRICAL_ANALOG",
                    title = "Edge Historis Lemah / Risiko Drawdown Dalam",
                    severity = sev,
                    evidence = "Dari ${analog.sampleCount} analog ${analog.forwardDays}H, hit rate ${fmt1(analog.hitRatePct)}%, median ${fmtSigned(analog.medianReturnPct)}, dan drawdown terburuk ${fmtSigned(analog.worstDrawdownPct)}.",
                    mitigation = "Hanya ambil entry di area support kuat dengan Risk:Reward bersih minimal 1:2 dan patuhi batas cut-loss."
                )
            }
        }

        // 4. PowerScore Veto / Fundamental / Risk-Reward Risk
        val vetoReasons = detail.powerScore?.vetoReasons.orEmpty()
        val netRr = detail.levels?.netRiskRewardRatio?.takeIf { it.isFinite() }
        val der = detail.fundamental?.derRatio?.takeIf { it.isFinite() }
        val roe = detail.fundamental?.roePct?.takeIf { it.isFinite() }
        when {
            detail.powerScore?.vetoCapped == true && vetoReasons.isNotEmpty() -> {
                candidates += PreMortemRiskItem(
                    category = "VETO_FUNDAMENTAL",
                    title = "Terkena Veto Risiko Sistem",
                    severity = RiskSeverity.TINGGI,
                    evidence = "PowerScore dibatasi oleh veto: ${vetoReasons.take(2).joinToString("; ")}.",
                    mitigation = "Tunggu hingga pemicu veto mereda sebelum melakukan entry penuh."
                )
            }
            detail.levels?.arbGapRisk == true -> {
                candidates += PreMortemRiskItem(
                    category = "ARB_GAP_RISK",
                    title = "Risiko Gap ARB Melewati Stop Loss",
                    severity = RiskSeverity.TINGGI,
                    evidence = "Jarak Stop Loss (${BeiPricing.formatPriceIdr(detail.levels.sl1xAtr)}) mendekati batas ARB harian (${fmt0(executionReport?.arbLimitPct ?: 25.0)}%), rawan terkunci antrean jual.",
                    mitigation = "Kecilkan ukuran lot (risk-based sizing) agar kerugian maksimum tetap dalam batas toleransi jika terjadi gap ARB."
                )
            }
            netRr != null && netRr < 1.5 -> {
                candidates += PreMortemRiskItem(
                    category = "RISK_REWARD",
                    title = "Rasio Risk:Reward Bersih Kurang Menarik",
                    severity = RiskSeverity.SEDANG,
                    evidence = "Net Risk:Reward setelah fee BEI hanya ${fmt2(netRr)}x (di bawah ambang ideal 1.50x).",
                    mitigation = "Tunggu pullback mendekati support/MA20 untuk memperbaiki rasio imbal hasil terhadap risiko."
                )
            }
            der != null && der > 2.5 && IdxIcSector.fromRawSector(detail.sector) != IdxIcSector.FINANCIALS -> {
                candidates += PreMortemRiskItem(
                    category = "LEVERAGE",
                    title = "Struktur Utang Tinggi (DER > 2.5x)",
                    severity = RiskSeverity.SEDANG,
                    evidence = "DER tercatat ${fmt2(der)}x${roe?.let { " dengan ROE ${fmt1(it)}%" } ?: ""}, rentan terhadap kenaikan biaya bunga.",
                    mitigation = "Batasi horizon ke swing teknikal jangka pendek dan pantau rilis laporan keuangan kuartalan."
                )
            }
        }

        // 5. Intra-Sector Laggard Risk
        if (peerReport != null && peerReport.sectorTotal >= 3 && peerReport.rankInSector > (peerReport.sectorTotal / 2)) {
            candidates += PreMortemRiskItem(
                category = "SECTOR_LAGGARD",
                title = "Relatif Tertinggal di Sektor ${peerReport.sector.labelId}",
                severity = RiskSeverity.SEDANG,
                evidence = "Peringkat #${peerReport.rankInSector} dari ${peerReport.sectorTotal} emiten sektor ${peerReport.sector.labelId} (skor ${peerReport.targetPowerScore ?: "n/a"} vs median ${peerReport.sectorMedianPowerScore?.let { fmt1(it) } ?: "n/a"}).",
                mitigation = "Bandingkan dengan pemimpin sektor sebelum mengalokasikan modal; saham laggard cenderung lebih lambat pulih."
            )
        }

        // 6. Data Blind-Spot Risk
        if (dataAudit != null && (dataAudit.tier != DataConfidenceTier.TINGGI || dataAudit.missingOrProxyFields.size >= 4)) {
            val sampleMissing = dataAudit.missingOrProxyFields.take(3).joinToString(", ")
            candidates += PreMortemRiskItem(
                category = "DATA_BLINDSPOT",
                title = "Celah Kelengkapan Data (${dataAudit.completenessPct}%)",
                severity = if (dataAudit.tier == DataConfidenceTier.RENDAH) RiskSeverity.TINGGI else RiskSeverity.SEDANG,
                evidence = "Status kepercayaan data ${dataAudit.tierLabel}; komponen belum aktual/proxy meliputi: $sampleMissing.",
                mitigation = "Verifikasi manual laporan keuangan terbaru & aksi korporasi di situs IDX sebelum entry."
            )
        }

        // 7. Technical Overextension / 52W Resistance Risk
        val latestRsi = analog?.currentRsi14 ?: detail.candles.lastOrNull()?.rsi14
        val dist52w = executionReport?.distTo52wHighPct ?: detail.distFrom52wHighPct
        if ((latestRsi != null && latestRsi >= 70.0) || (dist52w != null && dist52w >= -2.5)) {
            val detailParts = buildList {
                if (latestRsi != null && latestRsi >= 70.0) add("RSI14 sudah overbought di ${fmt1(latestRsi)}")
                if (dist52w != null && dist52w >= -2.5) add("harga hanya ${fmt1(abs(dist52w))}% dari 52W High")
            }.joinToString(" dan ")
            candidates += PreMortemRiskItem(
                category = "OVEREXTENDED",
                title = "Area Jenuh Beli / Dekat Resistance 52 Minggu",
                severity = RiskSeverity.SEDANG,
                evidence = "Kondisi teknikal menunjukkan $detailParts, meningkatkan peluang pullback jangka pendek.",
                mitigation = "Hindari beli saat lonjakan intraday; tunggu konsolidasi atau retest support terdekat."
            )
        }

        // Ensure at least 3 concrete data-backed items with realistic IDX baseline failure modes
        val deduplicated = candidates
            .sortedByDescending { it.severity.priority }
            .distinctBy { it.category }
            .toMutableList()

        if (deduplicated.size < 3) {
            val volPct = analog?.currentVolatilityPct ?: computeLatestAnnualizedVolPct(bars)
            val volText = volPct?.let { "${fmt1(it)}% per tahun" } ?: "fluktuatif"
            if (deduplicated.none { it.category == "VOLATILITY_TAIL" }) {
                deduplicated += PreMortemRiskItem(
                    category = "VOLATILITY_TAIL",
                    title = "Risiko Volatilitas & False Breakout",
                    severity = RiskSeverity.SEDANG,
                    evidence = "Volatilitas historis 20H berada di $volText${analog?.takeIf { it.sampleCount > 0 }?.let { " dengan drawdown terburuk analog ${fmtSigned(it.worstDrawdownPct)}" } ?: ""}.",
                    mitigation = "Gunakan entry bertahap (scaling 40/60) dan pasang stop-loss berbasis ATR agar tidak tersapu noise harian."
                )
            }
        }
        if (deduplicated.size < 3) {
            val arbPct = executionReport?.arbLimitPct ?: BeiPricing.arbLimitPctForPrice(detail.price ?: 1000.0, BeiPricing.isFcaBoard(detail.board))
            if (deduplicated.none { it.category == "OVERNIGHT_GAP" }) {
                deduplicated += PreMortemRiskItem(
                    category = "OVERNIGHT_GAP",
                    title = "Risiko Gap Pembukaan & Sentimen Global",
                    severity = RiskSeverity.RENDAH,
                    evidence = "Sentimen makro global/komoditas di luar jam bursa dapat memicu gap pembukaan hingga batas ARB ±${fmt0(arbPct)}%.",
                    mitigation = "Batasi risiko per transaksi maksimal 1%–2% dari total ekuitas portofolio."
                )
            }
        }
        if (deduplicated.size < 3) {
            if (deduplicated.none { it.category == "FLOW_OPACITY" }) {
                deduplicated += PreMortemRiskItem(
                    category = "FLOW_OPACITY",
                    title = "Keterbatasan Visibilitas Broker Summary Asli",
                    severity = RiskSeverity.RENDAH,
                    evidence = "Indikator bandarmologi menggunakan proxy harga-volume (VWAP/CMF), bukan data net buy/sell broker atau investor asing real-time BEI.",
                    mitigation = "Konfirmasi akumulasi dengan kestabilan penutupan di atas VWAP20 dan volume di atas rata-rata."
                )
            }
        }

        return deduplicated
            .sortedByDescending { it.severity.priority }
            .take(5)
    }

    // ------------------------------------------------------------------------
    // UNIFIED EVALUATION ENTRYPOINT
    // ------------------------------------------------------------------------

    fun evaluate(
        detail: StockDetailResponse,
        bars: List<RawBar>,
        universeItems: List<ScreenerItemDto> = emptyList(),
        regime: RegimeResponse? = null,
        orderValueIdr: Double = 10_000_000.0,
        hasNews: Boolean = false,
        forwardDays: Int = 20
    ): EmpiricalRealismReport {
        val cleanTicker = normalizeTicker(detail.ticker)
        val sector = IdxIcSector.fromRawSector(detail.sector)
        val effectivePrice = detail.price?.takeIf { it.isFinite() && it > 0.0 }
            ?: bars.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0

        val analog = computeEmpiricalAnalog(bars = bars, forwardDays = forwardDays)
        val dataConfidence = auditDataConfidence(detail = detail, bars = bars, hasNews = hasNews)
        val intraSectorPeers = computeIntraSectorPeers(
            targetTicker = cleanTicker,
            targetSector = sector,
            universeItems = universeItems
        )
        val beiExecution = computeBeiExecutionRealism(
            price = effectivePrice,
            bars = bars,
            orderValueIdr = orderValueIdr,
            board = detail.board,
            fiftyTwoWeekHigh = detail.fiftyTwoWeekHigh
        )
        val preMortemRisks = buildPreMortemRisks(
            detail = detail,
            bars = bars,
            regime = regime,
            analog = analog,
            dataAudit = dataConfidence,
            peerReport = intraSectorPeers,
            executionReport = beiExecution
        )

        val liquidityScore = when (beiExecution.liquidityGrade) {
            LiquidityGrade.SANGAT_LIKUID -> 100.0
            LiquidityGrade.LIKUID -> 82.0
            LiquidityGrade.SEDANG -> 60.0
            LiquidityGrade.TIPIS -> 30.0
        } - (if (beiExecution.isFcaBoard) 25.0 else 0.0)

        val analogScore = when {
            analog.sampleCount == 0 -> 35.0
            analog.sampleCount < 5 -> (45.0 + (analog.hitRatePct * 0.25)).coerceIn(30.0, 75.0)
            else -> ((analog.hitRatePct * 0.7) + (if (analog.medianReturnPct > 0.0) 25.0 else 5.0)).coerceIn(20.0, 100.0)
        }

        val overallCredibilityScore = (
            (dataConfidence.completenessPct * 0.40) +
                (liquidityScore.coerceIn(0.0, 100.0) * 0.30) +
                (analogScore * 0.30)
            ).roundToInt().coerceIn(0, 100)

        val highRiskCount = preMortemRisks.count { it.severity == RiskSeverity.TINGGI }
        val executiveSummary =
            "$cleanTicker (${sector.labelId}): Kredibilitas data ${dataConfidence.tierLabel} (${dataConfidence.completenessPct}%), " +
                "likuiditas ${beiExecution.liquidityGradeLabel} (ADTV 20H ${BeiPricing.formatIdr(beiExecution.adtv20dIdr)}, " +
                "ARA/ARB ±${fmt0(beiExecution.arbLimitPct)}%), " +
                "analog ${analog.forwardDays}H ${analog.sampleCount} sampel (hit rate ${fmt1(analog.hitRatePct)}%), " +
                "dengan $highRiskCount risiko pre-mortem prioritas tinggi."

        return EmpiricalRealismReport(
            ticker = cleanTicker,
            sector = sector,
            analog = analog,
            dataConfidence = dataConfidence,
            intraSectorPeers = intraSectorPeers,
            beiExecution = beiExecution,
            preMortemTitle = "Kenapa Skenario Ini Bisa Gagal?",
            preMortemRisks = preMortemRisks,
            overallCredibilityScore = overallCredibilityScore,
            executiveSummary = executiveSummary
        )
    }

    // ------------------------------------------------------------------------
    // PRIVATE HELPERS
    // ------------------------------------------------------------------------

    private fun normalizeTicker(raw: String): String =
        raw.uppercase(Locale.US).trim().removeSuffix(".JK")

    private fun classifyTrendRegime(close: Double, sma20: Double, sma50: Double): TrendRegime = when {
        close >= sma20 && sma20 >= sma50 -> TrendRegime.BULL_ALIGNED
        close < sma20 && sma20 >= sma50 -> TrendRegime.PULLBACK_UPTREND
        close >= sma20 && sma20 < sma50 -> TrendRegime.REBOUND_DOWNTREND
        else -> TrendRegime.BEAR_ALIGNED
    }

    private fun classifyVolatilityBand(annVolPct: Double): VolatilityBand = when {
        annVolPct < 25.0 -> VolatilityBand.LOW
        annVolPct <= 45.0 -> VolatilityBand.MODERATE
        else -> VolatilityBand.HIGH
    }

    private fun computeRollingAnnualizedVolPct(closes: List<Double>, period: Int = 20): List<Double?> {
        val result = MutableList<Double?>(closes.size) { null }
        if (closes.size <= period) return result
        val returns = DoubleArray(closes.size) { 0.0 }
        for (i in 1 until closes.size) {
            val prev = closes[i - 1]
            returns[i] = if (prev > 0.0) (closes[i] - prev) / prev else 0.0
        }
        for (i in period until closes.size) {
            var sum = 0.0
            for (k in (i - period + 1)..i) sum += returns[k]
            val mean = sum / period.toDouble()
            var sqSum = 0.0
            for (k in (i - period + 1)..i) {
                val d = returns[k] - mean
                sqSum += d * d
            }
            val stdDev = sqrt(sqSum / period.toDouble())
            result[i] = stdDev * sqrt(TRADING_DAYS_PER_YEAR) * 100.0
        }
        return result
    }

    private fun computeLatestAnnualizedVolPct(bars: List<RawBar>): Double? {
        val closes = bars.mapNotNull { it.close.takeIf { c -> c.isFinite() && c > 0.0 } }
        return computeRollingAnnualizedVolPct(closes, 20).lastOrNull()
    }

    private fun computeMedian(sorted: List<Double>): Double {
        if (sorted.isEmpty()) return 0.0
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) {
            sorted[mid]
        } else {
            (sorted[mid - 1] + sorted[mid]) / 2.0
        }
    }

    private fun buildLeadershipSummary(
        cleanTarget: String,
        sector: IdxIcSector,
        rankInSector: Int,
        sectorTotal: Int,
        targetPowerScore: Int?,
        sectorMedianPowerScore: Double?,
        topLeader: ScreenerItemDto?
    ): String {
        if (sectorTotal == 0) {
            return "Belum ada data pembanding sektor ${sector.labelId} di universe screener saat ini."
        }
        if (rankInSector == 0) {
            val leaderStr = topLeader?.let {
                " Pemimpin sektor saat ini: ${normalizeTicker(it.ticker)} (skor ${it.powerScore ?: "n/a"})."
            }.orEmpty()
            return "$cleanTarget belum masuk daftar screener sektor ${sector.labelId} ($sectorTotal emiten terpantau).$leaderStr"
        }
        if (sectorTotal == 1) {
            return "$cleanTarget adalah satu-satunya emiten sektor ${sector.labelId} yang aktif di universe saat ini."
        }

        val scoreCmp = if (targetPowerScore != null && sectorMedianPowerScore != null) {
            " (skor $targetPowerScore vs median sektor ${fmt1(sectorMedianPowerScore)})"
        } else ""

        val pctRank = rankInSector.toDouble() / sectorTotal.toDouble()
        return when {
            rankInSector == 1 ->
                "$cleanTarget memimpin sektor ${sector.labelId} di peringkat #1 dari $sectorTotal emiten$scoreCmp."
            pctRank <= 0.25 ->
                "$cleanTarget berada di kuartil atas sektor ${sector.labelId} (peringkat #$rankInSector dari $sectorTotal$scoreCmp)."
            pctRank <= 0.65 ->
                "$cleanTarget berada di papan tengah sektor ${sector.labelId} (peringkat #$rankInSector dari $sectorTotal$scoreCmp)."
            else ->
                "$cleanTarget tertinggal di sektor ${sector.labelId} (peringkat #$rankInSector dari $sectorTotal$scoreCmp)."
        }
    }

    private fun fmt0(v: Double): String = String.format(Locale.US, "%.0f", v)
    private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun fmtSigned(v: Double): String {
        val prefix = if (v > 0.0) "+" else ""
        return String.format(Locale.US, "%s%.2f%%", prefix, v)
    }
}
