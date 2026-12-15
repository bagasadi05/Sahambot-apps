package com.example.domain

import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.remote.FundamentalDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ============================================================================
// LAYER 1 EXTENSIONS: VCP, PIVOT POINTS, ANTI-TRAP
// ============================================================================

enum class TrapWarningType(val labelId: String, val detailId: String) {
    NONE("Aman dari Jebakan", "Struktur harga tidak menunjukkan pola falling-knife atau dead-cat bounce ekstrem."),
    FALLING_KNIFE("Jebakan Falling Knife", "Harga jatuh tajam di bawah SMA20/SMA50 dengan volume distribusi besar. Tunggu basis terbentuk."),
    DEAD_CAT_BOUNCE("Jebakan Dead-Cat Bounce", "Pantulan teknikal lemah di dalam tren turun mayor (di bawah SMA50 & SMA200) tanpa dukungan volume."),
    OVEREXTENDED_FOMO("Rawan FOMO / Overextended", "Harga sudah terlalu jauh di atas SMA20 (>12%) dan RSI jenuh beli. Tunggu pullback sehat.")
}

data class VcpAndPivotSummary(
    val isVcpSqueeze: Boolean,
    val contractionRatio: Double,
    val volumeDryUp: Boolean,
    val vcpNote: String,
    val pivotPoint: Double,
    val r1: Double,
    val r2: Double,
    val s1: Double,
    val s2: Double,
    val trapWarning: TrapWarningType
)

// ============================================================================
// LAYER 3: FORENSIC CASH FLOW AUDIT & FAIR VALUE / MARGIN OF SAFETY
// ============================================================================

data class ForensicCashFlowAudit(
    val ocfToNetIncomeNote: String,
    val fcfYieldPct: Double?,
    val currentRatioProxy: Double?,
    val payoutRatioEstimatePct: Double?,
    val redFlags: List<String>,
    val greenFlags: List<String>,
    val forensicPenaltyPts: Int,
    val healthGrade: String
)

data class FairValueAssessment(
    val fairValueIdr: Double?,
    val marginOfSafetyPct: Double?,
    val valuationStatus: String, // "UNDERVALUED", "FAIR", "OVERVALUED", "N/A"
    val methodLabel: String,
    val sectorMedianPer: Double,
    val sectorMedianPbv: Double,
    val sectorMedianRoePct: Double
)

// ============================================================================
// LAYER 5: POWERSCORE 3 PIN, 5-SECOND ANTI-FOMO, 6-PART CHECKLIST, 6-PILLAR, 3 SCENARIOS
// ============================================================================

data class FiveSecondCheckItem(
    val title: String,
    val passed: Boolean,
    val detail: String
)

data class FiveSecondAntiFomoResult(
    val items: List<FiveSecondCheckItem>,
    val passedCount: Int,
    val verdictBadge: String, // "SIAP LANJUT", "TAHAN DULU", "JANGAN FOMO"
    val plainAdvice: String
)

data class SixPartCheckSection(
    val partNumber: Int,
    val title: String,
    val status: String, // "LOLOS", "PERHATIAN", "VETO"
    val summary: String
)

data class PowerScoreThreePin(
    val technicalPin: Int,
    val fundamentalPin: Int,
    val newsPin: Int,
    val forensicPenaltyApplied: Int,
    val totalScore: Int,
    val rating: String,
    val hardVetoes: List<String>
)

data class SixPillarMatrixItem(
    val pillarName: String,
    val score: Int,
    val status: String, // "KUAT", "NETRAL", "LEMAH"
    val note: String
)

data class PriceScenario(
    val name: String, // "BEAR", "BASE", "BULL"
    val probabilityPct: Int,
    val targetPrice: Double,
    val expectedReturnPct: Double,
    val triggerNote: String
)

data class SevenLayerStockReport(
    val ticker: String,
    val sector: IdxIcSector,
    val vcpAndPivot: VcpAndPivotSummary,
    val forensicAudit: ForensicCashFlowAudit,
    val fairValue: FairValueAssessment,
    val newsSummary: NewsSentimentSummary,
    val powerScore3Pin: PowerScoreThreePin,
    val fiveSecondCheck: FiveSecondAntiFomoResult,
    val sixPartChecklist: List<SixPartCheckSection>,
    val sixPillarMatrix: List<SixPillarMatrixItem>,
    val scenarios: List<PriceScenario>,
    val scenariosCalibrated: Boolean = false,
    val killCriteria: List<String>,
    val relativeRank: RelativeTwelveFactorRank?
)

// ============================================================================
// LAYER 6: MACRO IHSG REGIME, BREADTH, 11 IDX-IC SECTOR ROTATION
// ============================================================================

enum class SectorQuadrant(val labelId: String) {
    LEADING("Memimpin (Leading)"),
    IMPROVING("Membaik (Improving)"),
    WEAKENING("Melemah (Weakening)"),
    LAGGING("Tertinggal (Lagging)")
}

data class SectorRotationRow(
    val sector: IdxIcSector,
    val stockCount: Int,
    val avgChangePct: Double,
    val avgRs20dPct: Double,
    val avgPowerScore: Int,
    val quadrant: SectorQuadrant,
    val topTicker: String?
)

data class MarketBreadthSummary(
    val advancing: Int,
    val declining: Int,
    val unchanged: Int,
    val breadthRatioPct: Double,
    val maxRiskPerTradePct: Double,
    val maxPortfolioAllocPct: Double,
    val regimeActionRule: String
)

// ============================================================================
// LAYER 7: PORTFOLIO RISK (VaR95/ES95/CORR/INV-VOL), JOURNAL, THESIS, LIVE SCORECARD
// ============================================================================

enum class ThesisStatus(val labelId: String) {
    MENGUAT("MENGUAT"),
    TETAP("TETAP"),
    MELEMAH("MELEMAH"),
    GUGUR("GUGUR")
}

data class PositionThesisEvaluation(
    val positionId: Long,
    val ticker: String,
    val status: ThesisStatus,
    val unrealizedPnlPct: Double,
    val reason: String,
    val actionHint: String
)

data class InverseVolAllocation(
    val ticker: String,
    val sector: IdxIcSector,
    val annualizedVolPct: Double,
    val targetWeightPct: Double,
    val allocationIdr: Double,
    val recommendedLots: Int,
    val entryPrice: Double,
    val stopLoss: Double,
    val takeProfit1: Double
)

data class PortfolioRiskAnalytics(
    val annualizedVolPct: Double,
    val runningDrawdownPct: Double,
    val historicalVar95Pct: Double,
    val expectedShortfall95Pct: Double,
    val betaVsIhsg: Double,
    val correlationTickers: List<String>,
    val correlationMatrix: List<List<Double>>,
    val targetInvVolWeights: List<InverseVolAllocation>,
    val equityCurvePortfolio: List<Double>,
    val equityCurveIhsg: List<Double>,
    val missingReturnTickers: List<String> = emptyList(),
    val coverageNote: String? = null
)

data class ExecutionJournalAnalytics(
    val totalClosedTrades: Int,
    val winRatePct: Double,
    val profitFactor: Double,
    val avgSlippagePct: Double,
    val avgMaePct: Double,
    val avgMfePct: Double,
    val avgRMultiple: Double,
    val avgAlphaVsIhsgPct: Double,
    val totalRealizedPnlIdr: Double
)

data class SignalEvaluationPoint(
    val ticker: String,
    val zScore12: Double,
    val quintile: String,
    val return20dPct: Double,
    val ihsgReturn20dPct: Double
)

data class LiveScorecardSummary(
    val totalLoggedSignals: Int,
    val maturedCount: Int,
    val pendingCount: Int,
    val liveWinRatePct: Double,
    val avgReturn20dPct: Double,
    val avgAlpha20dPct: Double,
    val q5VsQ1SpreadPct: Double,
    val spearmanRankIc: Double,
    val neweyWestTHac: Double,
    val reliabilityLabel: String
)

/**
 * Mesin Utama Lapisan 1, 3, 5, 6, dan 7 Standalone Android (100% Pure Kotlin JVM).
 */
object SevenLayerProEngine {

    fun computeVcpAndPivot(
        bars: List<RawBar>,
        isBollingerSqueeze: Boolean = false
    ): VcpAndPivotSummary {
        if (bars.size < 25) {
            val last = bars.lastOrNull()
            val p = last?.close ?: 0.0
            return VcpAndPivotSummary(
                isVcpSqueeze = false,
                contractionRatio = 1.0,
                volumeDryUp = false,
                vcpNote = "Histori bar belum cukup untuk deteksi VCP (<25 hari).",
                pivotPoint = p, r1 = p, r2 = p, s1 = p, s2 = p,
                trapWarning = TrapWarningType.NONE
            )
        }

        val n = bars.size
        val last = bars.last()
        val prev = bars[n - 2]

        val pivot = (prev.high + prev.low + prev.close) / 3.0
        val r1 = 2.0 * pivot - prev.low
        val s1 = 2.0 * pivot - prev.high
        val r2 = pivot + (prev.high - prev.low)
        val s2 = pivot - (prev.high - prev.low)

        fun avgRangePct(slice: List<RawBar>): Double =
            slice.map { if (it.close > 0) (it.high - it.low) / it.close else 0.0 }.average()

        val rRecent5 = avgRangePct(bars.takeLast(5))
        val rPrior15 = avgRangePct(bars.subList((n - 20).coerceAtLeast(0), (n - 5).coerceAtLeast(1)))
        val contractionRatio = if (rPrior15 > 1e-6) rRecent5 / rPrior15 else 1.0

        val vol5 = bars.takeLast(5).map { it.volume.toDouble() }.average()
        val vol20 = bars.takeLast(20).map { it.volume.toDouble() }.average().coerceAtLeast(1.0)
        val volumeDryUp = vol5 < vol20 * 0.82

        val isVcp = (contractionRatio <= 0.72 && volumeDryUp) || (isBollingerSqueeze && contractionRatio <= 0.85)
        val vcpNote = when {
            isVcp -> "VCP / Kontraksi Volatilitas terdeteksi (rasio rentang ${fmt2(contractionRatio)}x, volume mengering) — siap pantau breakout."
            contractionRatio <= 0.85 -> "Volatilitas mulai menyempit (${fmt2(contractionRatio)}x), belum konfirmasi dry-up penuh."
            else -> "Rentang harga normal (${fmt2(contractionRatio)}x), belum membentuk basis VCP ketat."
        }

        val closes = bars.map { it.close }
        val sma20 = closes.takeLast(20).average()
        val sma50 = closes.takeLast(minOf(50, n)).average()
        val sma200 = closes.takeLast(minOf(200, n)).average()
        val c5Ago = closes[(n - 6).coerceAtLeast(0)].coerceAtLeast(1.0)
        val ret5dPct = (last.close - c5Ago) / c5Ago * 100.0
        val distSma20Pct = if (sma20 > 0) (last.close - sma20) / sma20 * 100.0 else 0.0
        val dailyRetPct = if (prev.close > 0) (last.close - prev.close) / prev.close * 100.0 else 0.0

        val trap = when {
            ret5dPct <= -8.5 && last.close < sma20 && last.close < sma50 && vol5 >= vol20 * 1.15 ->
                TrapWarningType.FALLING_KNIFE
            last.close < sma50 && last.close < sma200 && dailyRetPct >= 2.0 && vol5 < vol20 * 0.9 ->
                TrapWarningType.DEAD_CAT_BOUNCE
            distSma20Pct >= 12.5 && ret5dPct >= 9.0 ->
                TrapWarningType.OVEREXTENDED_FOMO
            else -> TrapWarningType.NONE
        }

        return VcpAndPivotSummary(
            isVcpSqueeze = isVcp,
            contractionRatio = contractionRatio,
            volumeDryUp = volumeDryUp,
            vcpNote = vcpNote,
            pivotPoint = BeiPricing.roundToBeiFraction(pivot),
            r1 = BeiPricing.roundToBeiFraction(r1),
            r2 = BeiPricing.roundToBeiFraction(r2),
            s1 = BeiPricing.roundToBeiFraction(s1),
            s2 = BeiPricing.roundToBeiFraction(s2),
            trapWarning = trap
        )
    }

    fun runForensicAudit(fundamental: FundamentalDto?, sector: IdxIcSector): ForensicCashFlowAudit {
        if (fundamental == null) {
            return ForensicCashFlowAudit(
                ocfToNetIncomeNote = "Data fundamental belum tersedia dari Yahoo Finance.",
                fcfYieldPct = null,
                currentRatioProxy = null,
                payoutRatioEstimatePct = null,
                redFlags = listOf("Data laporan keuangan kuartalan belum termuat"),
                greenFlags = emptyList(),
                forensicPenaltyPts = 5,
                healthGrade = "NETRAL"
            )
        }

        val redFlags = mutableListOf<String>()
        val greenFlags = mutableListOf<String>()
        var penalty = (fundamental.forensicPenalty ?: 0).coerceIn(0, 15)

        val roe = fundamental.roePct
        val der = fundamental.derRatio
        val fcf = fundamental.fcfYieldPct
        val npm = fundamental.npmPct
        val dy = fundamental.dividendYieldPct
        val per = fundamental.per

        if (roe != null) {
            if (roe < 0.0) {
                redFlags.add("ROE negatif (${fmt1(roe)}%) — emiten masih membukukan rugi bersih.")
                penalty += 12
            } else if (roe >= 12.0) {
                greenFlags.add("ROE solid ${fmt1(roe)}% (di atas ambang sehat 12%).")
            }
        }

        if (fcf != null) {
            if (fcf < -2.0 && sector != IdxIcSector.FINANCIALS) {
                redFlags.add("Free Cash Flow negatif (${fmt1(fcf)}%) — arus kas bebas tertekan.")
                penalty += 8
            } else if (fcf >= 3.0) {
                greenFlags.add("Arus kas bebas positif (FCF Yield ${fmt1(fcf)}%).")
            }
        }

        val derLimit = if (sector == IdxIcSector.FINANCIALS) 8.0 else 2.0
        if (der != null) {
            if (der > derLimit) {
                redFlags.add("Utang tinggi (DER ${fmt2(der)}x melebihi batas wajar sektor ${fmt1(derLimit)}x).")
                penalty += 7
            } else if (der <= 1.0 && sector != IdxIcSector.FINANCIALS) {
                greenFlags.add("Neraca konservatif (DER ${fmt2(der)}x ≤ 1,0x).")
            }
        }

        val payoutEst = if (dy != null && per != null && per > 0) (dy * per) else null
        if (payoutEst != null && payoutEst > 95.0) {
            redFlags.add("Estimasi Payout Ratio tinggi (${fmt1(payoutEst)}%) — dividen berisiko tidak berkelanjutan.")
            penalty += 4
        } else if (payoutEst != null && payoutEst in 20.0..75.0) {
            greenFlags.add("Payout dividen sehat (~${fmt1(payoutEst)}% dari laba).")
        }

        if (npm != null && npm < 2.0) {
            redFlags.add("Margin laba bersih tipis (${fmt1(npm)}%).")
            penalty += 4
        }

        val finalPenalty = penalty.coerceIn(0, 30)
        val grade = when {
            finalPenalty == 0 && greenFlags.size >= 2 -> "BERSIH (A)"
            finalPenalty <= 8 -> "SEHAT (B)"
            finalPenalty <= 18 -> "WASPADA (C)"
            else -> "BERISIKO (D)"
        }

        val ocfNote = when {
            fcf != null && fcf >= 2.0 -> "Konversi laba ke kas kuat (FCF Yield ${fmt1(fcf)}%)."
            fcf != null && fcf < 0.0 -> "Perhatian: FCF negatif (${fmt1(fcf)}%), periksa capex/piutang."
            else -> "Audit berbasis rasio ROE, DER, NPM, dan estimasi payout."
        }

        val crProxy = if (der != null && der > 0.0 && sector != IdxIcSector.FINANCIALS) {
            (2.2 / (1.0 + der * 0.5)).coerceIn(0.6, 3.5)
        } else null

        return ForensicCashFlowAudit(
            ocfToNetIncomeNote = ocfNote,
            fcfYieldPct = fcf,
            currentRatioProxy = crProxy,
            payoutRatioEstimatePct = payoutEst,
            redFlags = redFlags,
            greenFlags = greenFlags,
            forensicPenaltyPts = finalPenalty,
            healthGrade = grade
        )
    }

    fun computeFairValue(
        price: Double?,
        fundamental: FundamentalDto?,
        sector: IdxIcSector
    ): FairValueAssessment {
        val valuation = InstitutionalQuantEngine.evaluateIntrinsicValuation(price, fundamental, sector)
        val methodLabel = valuation.modelBreakdown
            .takeIf { it.isNotEmpty() }
            ?.joinToString(" + ") { it.modelName }
            ?: valuation.summaryNote
        return FairValueAssessment(
            fairValueIdr = valuation.blendedIntrinsicValueIdr,
            marginOfSafetyPct = valuation.marginOfSafetyPct,
            valuationStatus = valuation.valuationStatus,
            methodLabel = methodLabel,
            sectorMedianPer = sector.medianPer,
            sectorMedianPbv = sector.medianPbv,
            sectorMedianRoePct = sector.medianRoePct
        )
    }

    fun buildSevenLayerReport(
        detail: StockDetailResponse,
        bars: List<RawBar>,
        regime: RegimeResponse?,
        newsSummary: NewsSentimentSummary,
        relativeRank: RelativeTwelveFactorRank? = null
    ): SevenLayerStockReport {
        val sector = IdxIcSector.fromRawSector(detail.sector)
        val vcpAndPivot = computeVcpAndPivot(bars, detail.oscillators?.isBollingerSqueeze == true)
        val forensic = runForensicAudit(detail.fundamental, sector)
        val fairValue = computeFairValue(detail.price, detail.fundamental, sector)

        val price = detail.price ?: bars.lastOrNull()?.close ?: 0.0
        val avgTurnoverIdr = if (bars.size >= 10) {
            bars.takeLast(20).map { it.close * it.volume }.average()
        } else 0.0

        val hardVetoes = mutableListOf<String>()
        val isFcaOrPpk = BeiPricing.isFcaBoard(detail.board) || detail.board?.contains("PPK", ignoreCase = true) == true
        if (price in 0.01..49.99) {
            hardVetoes.add("VETO Harga < Rp50 (Saham Gocap / Risiko Likuiditas)")
        }
        if (!avgTurnoverIdr.isFinite() || avgTurnoverIdr <= 0.0 || avgTurnoverIdr < 2_000_000_000.0) {
            hardVetoes.add("VETO Likuiditas < Rp2 Miliar/hari (${fmtTurnoverIdr(avgTurnoverIdr)})")
        }
        if (isFcaOrPpk) {
            hardVetoes.add("VETO Papan Pemantauan Khusus (PPK / FCA)")
        }
        if ((detail.fundamental?.roePct ?: 1.0) < 0.0) {
            hardVetoes.add("VETO Fundamental ROE Negatif (${fmt1(detail.fundamental?.roePct ?: 0.0)}%)")
        }
        if (newsSummary.corporateActionTags.contains(CorporateActionTag.UMA_SUSPENSION)) {
            hardVetoes.add("VETO Berita UMA / Suspensi BEI")
        }

        val pillars = detail.pillarScores
        val techPin = if (pillars != null) {
            ((pillars.trendMtf * 0.45 + pillars.momentum * 0.30 + pillars.bandarmologi * 0.25).roundToInt())
                .coerceIn(0, 100)
        } else {
            (((detail.powerScore?.pct ?: 0) + 100) / 2).coerceIn(0, 100)
        }
        val rawFundPin = (detail.fundamental?.scorePct ?: pillars?.fundamental ?: 55).coerceIn(0, 100)
        val fundPinNet = (rawFundPin - forensic.forensicPenaltyPts).coerceIn(0, 100)
        val hasRupsCatalyst = newsSummary.corporateActionTags.contains(CorporateActionTag.RUPS)
        val rupsWarning = "Peringatan Katalis: Agenda RUPS/RUPSLB terdeteksi di berita"
        val newsPin = (newsSummary.newsPinScore - if (hasRupsCatalyst) 10 else 0).coerceIn(0, 100)

        var total3Pin = (techPin * 0.50 + fundPinNet * 0.30 + newsPin * 0.20).roundToInt().coerceIn(0, 100)
        if (hardVetoes.isNotEmpty()) {
            total3Pin = minOf(total3Pin, 45)
        }
        val rating3Pin = when {
            hardVetoes.isNotEmpty() -> "VETO / HINDARI"
            total3Pin >= 72 -> "KUAT"
            total3Pin >= 56 -> "LAYAK PANTAU"
            total3Pin >= 42 -> "NETRAL"
            else -> "LEMAH"
        }

        val powerScore3Pin = PowerScoreThreePin(
            technicalPin = techPin,
            fundamentalPin = fundPinNet,
            newsPin = newsPin,
            forensicPenaltyApplied = forensic.forensicPenaltyPts,
            totalScore = total3Pin,
            rating = rating3Pin,
            hardVetoes = hardVetoes
        )

        val trendOk = (pillars?.trendMtf ?: 50) >= 55 && vcpAndPivot.trapWarning != TrapWarningType.FALLING_KNIFE
        val notFomo = vcpAndPivot.trapWarning != TrapWarningType.OVEREXTENDED_FOMO &&
            (detail.candles.lastOrNull()?.rsi14 ?: 55.0) < 70.0
        val liquidityOk = avgTurnoverIdr.isFinite() && avgTurnoverIdr >= 2_000_000_000.0
        val rrOk = (detail.levels?.netRiskRewardRatio ?: 0.0) >= 1.5
        val noVeto = hardVetoes.isEmpty() && vcpAndPivot.trapWarning == TrapWarningType.NONE

        val fiveItems = listOf(
            FiveSecondCheckItem(
                title = "1. Tren Sehat",
                passed = trendOk,
                detail = if (trendOk) "Harga di jalur naik, bukan pisau jatuh." else "Tren masih lemah atau turun."
            ),
            FiveSecondCheckItem(
                title = "2. Tidak FOMO",
                passed = notFomo,
                detail = if (notFomo) "Harga belum terlalu jauh dari rata-rata 20 hari." else "Harga sudah melesat terlalu tinggi, rawan koreksi."
            ),
            FiveSecondCheckItem(
                title = "3. Likuiditas Aman",
                passed = liquidityOk,
                detail = if (liquidityOk) "Nilai transaksi harian aman (≥ Rp2M)." else "Transaksi sepi (< Rp2M/hari), sulit keluar."
            ),
            FiveSecondCheckItem(
                title = "4. Rasio R:R Layak",
                passed = rrOk,
                detail = if (rrOk) "Potensi untung ≥ 1,5× risiko (bersih fee BEI)." else "Imbal hasil terlalu sempit dibanding risiko."
            ),
            FiveSecondCheckItem(
                title = "5. Bebas Veto & Jebakan",
                passed = noVeto,
                detail = if (noVeto) "Tidak ada veto keras atau pola jebakan." else (hardVetoes.firstOrNull() ?: vcpAndPivot.trapWarning.labelId)
            )
        )
        val passedCount = fiveItems.count { it.passed }
        val fiveBadge = when {
            !noVeto -> "JANGAN FOMO"
            passedCount >= 4 -> "SIAP LANJUT"
            passedCount == 3 -> "TAHAN DULU"
            else -> "JANGAN FOMO"
        }
        val fiveAdvice = when (fiveBadge) {
            "SIAP LANJUT" -> "Lolos $passedCount/5 pagar pengaman. Anda bisa lanjut menghitung lot aman sesuai modal."
            "TAHAN DULU" -> "Baru lolos $passedCount/5 syarat. Tunggu pullback ke area entry atau tunggu konfirmasi volume."
            else -> "Terdeteksi risiko tinggi ($passedCount/5 lolos). Hindari mengejar harga, cari kandidat Q5 lain."
        }
        val fiveSec = FiveSecondAntiFomoResult(fiveItems, passedCount, fiveBadge, fiveAdvice)

        val isDefensiveRegime = regime?.status?.equals("DEFENSIVE", ignoreCase = true) == true
        val sixChecklist = listOf(
            SixPartCheckSection(
                partNumber = 1,
                title = "Likuiditas & Papan BEI",
                status = if (price < 50.0 || !liquidityOk || isFcaOrPpk) "VETO" else "LOLOS",
                summary = "Harga ${BeiPricing.formatPriceIdr(price)} • Rata-rata nilai ${fmtTurnoverIdr(avgTurnoverIdr)}/hari • Papan ${detail.board ?: "Utama"}"
            ),
            SixPartCheckSection(
                partNumber = 2,
                title = "Tren Multi-Timeframe & Rezim IHSG",
                status = when {
                    vcpAndPivot.trapWarning == TrapWarningType.FALLING_KNIFE -> "VETO"
                    trendOk && !isDefensiveRegime -> "LOLOS"
                    else -> "PERHATIAN"
                },
                summary = "1W: ${detail.multiTimeframe?.weeklyTrend ?: "-"} • 1D: ${detail.multiTimeframe?.dailyTrend ?: "-"} • Rezim IHSG: ${regime?.label ?: "Netral"}"
            ),
            SixPartCheckSection(
                partNumber = 3,
                title = "Momentum, VCP & Aliran Dana",
                status = if ((pillars?.bandarmologi ?: 50) >= 55 || vcpAndPivot.isVcpSqueeze) "LOLOS" else "PERHATIAN",
                summary = "${detail.bandarmologi?.phase ?: "Netral"} • ${if (vcpAndPivot.isVcpSqueeze) "VCP Squeeze Aktif" else "Kontraksi ${fmt2(vcpAndPivot.contractionRatio)}x"}"
            ),
            SixPartCheckSection(
                partNumber = 4,
                title = "Fundamental & Audit Forensik Kas",
                status = when {
                    (detail.fundamental?.roePct ?: 1.0) < 0.0 -> "VETO"
                    forensic.forensicPenaltyPts <= 8 -> "LOLOS"
                    else -> "PERHATIAN"
                },
                summary = "Grade ${forensic.healthGrade} • Penalti -${forensic.forensicPenaltyPts} • Fair Value ${fairValue.fairValueIdr?.let { BeiPricing.formatPriceIdr(it) } ?: "N/A"}"
            ),
            run {
                val hasHardNegativeCa = newsSummary.corporateActionTags.any {
                    it == CorporateActionTag.UMA_SUSPENSION || it == CorporateActionTag.RIGHTS_ISSUE_HMETD
                }
                SixPartCheckSection(
                    partNumber = 5,
                    title = "Sentimen Berita NLP & Aksi Korporasi",
                    status = when {
                        hasHardNegativeCa -> "VETO"
                        hasRupsCatalyst -> "PERHATIAN"
                        newsPin >= 50 -> "LOLOS"
                        else -> "PERHATIAN"
                    },
                    summary = if (hasRupsCatalyst) {
                        "$rupsWarning • ${newsSummary.summaryNote}"
                    } else {
                        newsSummary.summaryNote
                    }
                )
            },
            run {
                val arbLimitPct = BeiPricing.arbLimitPctForPrice(price, BeiPricing.isFcaBoard(detail.board))
                val arbLabel = "${arbLimitPct.roundToInt()}%"
                SixPartCheckSection(
                    partNumber = 6,
                    title = "Rencana Risiko BEI & Gap ARB $arbLabel",
                    status = if (rrOk && detail.levels?.arbGapRisk != true) "LOLOS" else "PERHATIAN",
                    summary = "Net R:R ${detail.levels?.netRiskRewardRatio?.let { "${fmt2(it)}x" } ?: "-"} • ${if (detail.levels?.arbGapRisk == true) "Waspada gap ARB $arbLabel" else "SL aman di atas batas ARB $arbLabel"}"
                )
            }
        )

        val momentumVcpScore = ((pillars?.momentum ?: techPin) + if (vcpAndPivot.isVcpSqueeze) 8 else 0).coerceIn(0, 100)
        val sixPillars = listOf(
            SixPillarMatrixItem(
                pillarName = "1. Tren MTF (1W+1D)",
                score = pillars?.trendMtf ?: techPin,
                status = pillarStatus(pillars?.trendMtf ?: techPin),
                note = detail.multiTimeframe?.alignmentLabel ?: "Struktur SMA20/50/200"
            ),
            SixPillarMatrixItem(
                pillarName = "2. Momentum & VCP",
                score = momentumVcpScore,
                status = pillarStatus(momentumVcpScore),
                note = if (vcpAndPivot.isVcpSqueeze) "VCP Squeeze + RSI/MACD" else "RSI, StochRSI & MACD"
            ),
            SixPillarMatrixItem(
                pillarName = "3. Aliran Dana Proxy",
                score = pillars?.bandarmologi ?: 50,
                status = pillarStatus(pillars?.bandarmologi ?: 50),
                note = "CMF20, VWAP20/60 & POC 60H"
            ),
            SixPillarMatrixItem(
                pillarName = "4. Fundamental & Forensik",
                score = fundPinNet,
                status = pillarStatus(fundPinNet),
                note = "Grade ${forensic.healthGrade} • MoS ${fairValue.marginOfSafetyPct?.let { "${fmt1(it)}%" } ?: "N/A"}"
            ),
            SixPillarMatrixItem(
                pillarName = "5. Sentimen Berita NLP",
                score = newsPin,
                status = pillarStatus(newsPin),
                note = if (hasRupsCatalyst) {
                    "$rupsWarning (${newsSummary.articles.size} berita)"
                } else {
                    "Sentimen ${newsSummary.overallLabel.labelId} (${newsSummary.articles.size} berita)"
                }
            ),
            SixPillarMatrixItem(
                pillarName = "6. Risk-Reward BEI",
                score = pillars?.riskReward ?: if (rrOk) 70 else 40,
                status = pillarStatus(pillars?.riskReward ?: if (rrOk) 70 else 40),
                note = "Net R:R ${detail.levels?.netRiskRewardRatio?.let { "${fmt2(it)}x" } ?: "-"} (fee 0,40%)"
            )
        )

        val sl = detail.levels?.sl1xAtr ?: BeiPricing.roundToBeiFraction(price * 0.94)
        val tp1 = detail.levels?.tp1 ?: BeiPricing.roundToBeiFraction(price * 1.09)
        val tp2 = detail.levels?.tp2 ?: BeiPricing.roundToBeiFraction(price * 1.18)
        val tbForecast = detail.levels?.tripleBarrier
        val hasCalibratedTb = tbForecast != null &&
            tbForecast.rawSampleCount >= TripleBarrierForecastEngine.MIN_MODEST_SAMPLES
        val (bearProb, baseProb, bullProb) = TripleBarrierForecastEngine.toScenarioProbabilities(
            forecast = tbForecast,
            fallbackTotal3Pin = total3Pin
        )
        val scenarios = listOf(
            PriceScenario(
                name = "BEAR",
                probabilityPct = bearProb,
                targetPrice = sl,
                expectedReturnPct = if (price > 0) (sl - price) / price * 100.0 else 0.0,
                triggerNote = "Tembus support / Stop Loss ${BeiPricing.formatPriceIdr(sl)} atau IHSG berbalik defensif."
            ),
            PriceScenario(
                name = "BASE",
                probabilityPct = baseProb,
                targetPrice = tp1,
                expectedReturnPct = if (price > 0) (tp1 - price) / price * 100.0 else 0.0,
                triggerNote = if (hasCalibratedTb) {
                    "Konsolidasi positif / menuju TP1 ${BeiPricing.formatPriceIdr(tp1)} (scale-out 50% & naikkan SL ke BEP+0,40%)."
                } else {
                    "Lanjut menuju TP1 ${BeiPricing.formatPriceIdr(tp1)} (scale-out 50% & naikkan SL ke BEP+0,40%)."
                }
            ),
            PriceScenario(
                name = "BULL",
                probabilityPct = bullProb,
                targetPrice = tp2,
                expectedReturnPct = if (price > 0) (tp2 - price) / price * 100.0 else 0.0,
                triggerNote = "Breakout volume kuat menuju TP2 ${BeiPricing.formatPriceIdr(tp2)} dengan kawalan Chandelier Stop."
            )
        )

        val killCriteria = buildList {
            add("Harga penutupan jebol Stop Loss ${BeiPricing.formatPriceIdr(sl)} (wajib disiplin cut loss).")
            add("PowerScore 3 Pin merosot di bawah 40/100 atau muncul Veto Keras baru.")
            add("Time-stop 20 hari bursa terlampaui tanpa kemajuan menuju TP1.")
            if (vcpAndPivot.isVcpSqueeze) {
                add("Breakout gagal (false breakout) dan harga kembali turun di bawah Pivot ${BeiPricing.formatPriceIdr(vcpAndPivot.pivotPoint)}.")
            }
            if (hasRupsCatalyst) {
                add("$rupsWarning — pantau keputusan pengurus dan potensi volatilitas pasca rapat.")
            }
            add("Muncul aksi korporasi negatif (UMA/Suspensi atau Rights Issue dilutif tanpa katalis).")
        }

        return SevenLayerStockReport(
            ticker = detail.ticker,
            sector = sector,
            vcpAndPivot = vcpAndPivot,
            forensicAudit = forensic,
            fairValue = fairValue,
            newsSummary = newsSummary,
            powerScore3Pin = powerScore3Pin,
            fiveSecondCheck = fiveSec,
            sixPartChecklist = sixChecklist,
            sixPillarMatrix = sixPillars,
            scenarios = scenarios,
            scenariosCalibrated = hasCalibratedTb,
            killCriteria = killCriteria,
            relativeRank = relativeRank
        )
    }

    fun computeMarketBreadthAndRegimeRules(
        items: List<ScreenerItemDto>,
        regime: RegimeResponse?
    ): MarketBreadthSummary {
        val adv = items.count { (it.changePercent ?: 0.0) > 0.1 }
        val dec = items.count { (it.changePercent ?: 0.0) < -0.1 }
        val unch = (items.size - adv - dec).coerceAtLeast(0)
        val ratio = if (items.isNotEmpty()) (adv.toDouble() / items.size.toDouble()) * 100.0 else 50.0

        val isDefensive = regime?.status?.equals("DEFENSIVE", ignoreCase = true) == true
        val maxRisk = if (isDefensive) 0.5 else 1.0
        val maxAlloc = if (isDefensive) 45.0 else 90.0
        val rule = if (isDefensive) {
            "Rezim DEFENSIF (IHSG SMA50 < SMA200): Risiko/transaksi otomatis turun 1% → 0,5% & batas alokasi 90% → 45%."
        } else {
            "Rezim RISK-ON (IHSG SMA50 ≥ SMA200): Risiko/transaksi normal 1,0% & batas alokasi maksimum 90%."
        }

        return MarketBreadthSummary(
            advancing = adv,
            declining = dec,
            unchanged = unch,
            breadthRatioPct = ratio,
            maxRiskPerTradePct = maxRisk,
            maxPortfolioAllocPct = maxAlloc,
            regimeActionRule = rule
        )
    }

    fun computeSectorRotation(items: List<ScreenerItemDto>): List<SectorRotationRow> {
        val grouped = items.groupBy { IdxIcSector.fromRawSector(it.sector) }
        return IdxIcSector.entries.map { sec ->
            val list = grouped[sec].orEmpty()
            if (list.isEmpty()) {
                SectorRotationRow(
                    sector = sec,
                    stockCount = 0,
                    avgChangePct = 0.0,
                    avgRs20dPct = 0.0,
                    avgPowerScore = 0,
                    quadrant = SectorQuadrant.LAGGING,
                    topTicker = null
                )
            } else {
                val avgChg = list.mapNotNull { it.changePercent }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
                val avgRs = list.mapNotNull { it.rsIhsg20d }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
                val avgPs = list.mapNotNull { it.powerScore }.takeIf { it.isNotEmpty() }?.average()?.roundToInt() ?: 0
                val quad = when {
                    avgRs >= 0.0 && avgChg >= 0.0 -> SectorQuadrant.LEADING
                    avgRs < 0.0 && avgChg > 0.2 -> SectorQuadrant.IMPROVING
                    avgRs >= 0.0 && avgChg < 0.0 -> SectorQuadrant.WEAKENING
                    else -> SectorQuadrant.LAGGING
                }
                val top = list.maxByOrNull { it.powerScore ?: Int.MIN_VALUE }?.ticker
                SectorRotationRow(
                    sector = sec,
                    stockCount = list.size,
                    avgChangePct = avgChg,
                    avgRs20dPct = avgRs,
                    avgPowerScore = avgPs,
                    quadrant = quad,
                    topTicker = top
                )
            }
        }.sortedWith(compareByDescending<SectorRotationRow> { it.stockCount > 0 }.thenByDescending { it.avgRs20dPct })
    }

    fun computePortfolioRisk(
        positions: List<PortfolioPositionEntity>,
        returnsByTicker: Map<String, List<Double>>,
        ihsgReturns: List<Double>,
        totalCapitalIdr: Double,
        perPositionCapPct: Double = 25.0,
        perSectorCapPct: Double = 40.0
    ): PortfolioRiskAnalytics {
        val active = positions.filter { it.status == "MATCHED" && it.lots > 0 }
        if (active.isEmpty()) {
            return PortfolioRiskAnalytics(
                annualizedVolPct = 0.0,
                runningDrawdownPct = 0.0,
                historicalVar95Pct = 0.0,
                expectedShortfall95Pct = 0.0,
                betaVsIhsg = 0.0,
                correlationTickers = emptyList(),
                correlationMatrix = emptyList(),
                targetInvVolWeights = emptyList(),
                equityCurvePortfolio = emptyList(),
                equityCurveIhsg = emptyList()
            )
        }

        val tickers = active.map { it.ticker }.distinct()
        val valueByTicker = active
            .groupingBy { it.ticker }
            .fold(0.0) { acc, pos ->
                val rawPrice = pos.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
                    ?: pos.entryPrice.takeIf { it.isFinite() && it > 0.0 }
                    ?: 0.0
                val trancheVal = pos.lots * BeiPricing.SHARES_PER_LOT.toDouble() * rawPrice
                if (trancheVal.isFinite() && trancheVal > 0.0) acc + trancheVal else acc
            }
        val totalVal = valueByTicker.values.sum().coerceAtLeast(1.0)
        val weights = tickers.associateWith { t -> (valueByTicker[t] ?: 0.0) / totalVal }

        val coveredTickers = tickers.filter { t -> (returnsByTicker[t]?.size ?: 0) >= 10 }
        val missingReturnTickers = tickers.filterNot { it in coveredTickers }
        val coveredWeightSum = coveredTickers.sumOf { weights[it] ?: 0.0 }
        val effectiveWeights = if (coveredWeightSum > 1e-9) {
            coveredTickers.associateWith { t -> (weights[t] ?: 0.0) / coveredWeightSum }
        } else {
            emptyMap()
        }
        val coverageNote = if (missingReturnTickers.isNotEmpty()) {
            "Data histori return belum tersedia untuk ${missingReturnTickers.joinToString(", ")}; " +
                "bobot risiko dinormalisasi ulang pada ${coveredTickers.size}/${tickers.size} emiten yang tercakup."
        } else {
            null
        }

        val minLen = (coveredTickers.mapNotNull { returnsByTicker[it]?.size } + listOf(ihsgReturns.size))
            .filter { it > 0 }
            .minOrNull() ?: 0

        val alignedPortfolioReturns = if (minLen >= 10 && effectiveWeights.isNotEmpty()) {
            (0 until minLen).map { dayIdx ->
                coveredTickers.sumOf { t ->
                    val series = returnsByTicker[t] ?: emptyList()
                    val r = if (series.size >= minLen) {
                        series[series.size - minLen + dayIdx].takeIf { it.isFinite() } ?: 0.0
                    } else 0.0
                    (effectiveWeights[t] ?: 0.0) * r
                }
            }
        } else emptyList()

        val alignedIhsg = if (minLen >= 10 && ihsgReturns.size >= minLen) {
            ihsgReturns.takeLast(minLen)
        } else emptyList()

        val dailyVol = stdDev(alignedPortfolioReturns)
        val annVolPct = dailyVol * sqrt(252.0) * 100.0
        val (var95Pct, es95Pct) = computeHistoricalVarAndEs95(alignedPortfolioReturns)

        val portCurve = mutableListOf(100.0)
        val ihsgCurve = mutableListOf(100.0)
        var peak = 100.0
        var runningDd = 0.0
        for (i in alignedPortfolioReturns.indices) {
            val nextP = portCurve.last() * (1.0 + alignedPortfolioReturns[i])
            portCurve.add(nextP)
            if (nextP > peak) peak = nextP
            runningDd = if (peak > 0) ((nextP - peak) / peak) * 100.0 else 0.0
            if (i < alignedIhsg.size) {
                ihsgCurve.add(ihsgCurve.last() * (1.0 + alignedIhsg[i]))
            }
        }

        val beta = computeBeta(alignedPortfolioReturns, alignedIhsg)

        val corrMatrix = tickers.map { t1 ->
            val s1 = returnsByTicker[t1]?.takeLast(minLen).orEmpty()
            tickers.map { t2 ->
                if (t1 == t2) 1.0
                else {
                    val s2 = returnsByTicker[t2]?.takeLast(minLen).orEmpty()
                    pearsonCorrelation(s1, s2)
                }
            }
        }

        val volMap = tickers.associateWith { t ->
            val sd = stdDev(returnsByTicker[t].orEmpty())
            (sd * sqrt(252.0)).coerceAtLeast(0.12)
        }
        val sectorMap = tickers.associateWith { t ->
            IdxIcSector.fromRawSector(IdxSyariahUniverse.findMeta(t)?.sector)
        }
        val invWeights = computeTwoLayerInverseVolWeights(
            tickers = tickers,
            annualizedVolByTicker = volMap,
            sectorByTicker = sectorMap,
            perPositionCap = perPositionCapPct / 100.0,
            perSectorCap = perSectorCapPct / 100.0
        )

        val safeCapital = totalCapitalIdr.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val positionsByTicker = active.groupBy { it.ticker }
        val targetAllocations = tickers.map { ticker ->
            val group = positionsByTicker[ticker].orEmpty()
            val primary = group.first()
            val w = invWeights[ticker] ?: (1.0 / tickers.size)
            val allocIdr = safeCapital * w
            val p = group.mapNotNull { it.lastPrice?.takeIf { px -> px.isFinite() && px > 0.0 } }.lastOrNull()
                ?: group.mapNotNull { it.entryPrice.takeIf { px -> px.isFinite() && px > 0.0 } }.average()
                    .takeIf { it.isFinite() && it > 0.0 }
                ?: 0.0
            val costPerLot = p * BeiPricing.SHARES_PER_LOT.toDouble() * (1.0 + BeiPricing.BUY_FEE_RATE)
            val lots = if (p > 0.0 && costPerLot.isFinite() && costPerLot > 0.0 && allocIdr.isFinite() && allocIdr > 0.0) {
                floor(allocIdr / costPerLot).toInt().coerceAtLeast(0)
            } else 0
            InverseVolAllocation(
                ticker = ticker,
                sector = sectorMap[ticker] ?: IdxIcSector.INDUSTRIALS,
                annualizedVolPct = (volMap[ticker] ?: 0.25) * 100.0,
                targetWeightPct = w * 100.0,
                allocationIdr = allocIdr,
                recommendedLots = lots,
                entryPrice = p,
                stopLoss = group.map { it.stopLoss }.filter { it.isFinite() && it > 0.0 }.minOrNull() ?: primary.stopLoss,
                takeProfit1 = group.map { it.takeProfit1 }.filter { it.isFinite() && it > 0.0 }.maxOrNull() ?: primary.takeProfit1
            )
        }

        return PortfolioRiskAnalytics(
            annualizedVolPct = annVolPct,
            runningDrawdownPct = abs(runningDd),
            historicalVar95Pct = var95Pct,
            expectedShortfall95Pct = es95Pct,
            betaVsIhsg = beta,
            correlationTickers = tickers,
            correlationMatrix = corrMatrix,
            targetInvVolWeights = targetAllocations,
            equityCurvePortfolio = portCurve,
            equityCurveIhsg = ihsgCurve,
            missingReturnTickers = missingReturnTickers,
            coverageNote = coverageNote
        )
    }

    fun computeHistoricalVarAndEs95(dailyReturns: List<Double>): Pair<Double, Double> {
        if (dailyReturns.size < 5) return 0.0 to 0.0
        val sorted = dailyReturns.sorted()
        val tailCount = max(1, floor(sorted.size * 0.05).toInt())
        val var95 = (-sorted[tailCount - 1] * 100.0).coerceAtLeast(0.0)
        val es95 = (-sorted.take(tailCount).average() * 100.0).coerceAtLeast(var95)
        return var95 to es95
    }

    fun computeTwoLayerInverseVolWeights(
        tickers: List<String>,
        annualizedVolByTicker: Map<String, Double>,
        sectorByTicker: Map<String, IdxIcSector>,
        perPositionCap: Double = 0.25,
        perSectorCap: Double = 0.40
    ): Map<String, Double> {
        val uniqueTickers = tickers.distinct()
        if (uniqueTickers.isEmpty()) return emptyMap()
        val safePosCap = perPositionCap.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(1.0) ?: 0.25
        val safeSecCap = perSectorCap.takeIf { it.isFinite() && it > 0.0 }?.coerceAtMost(1.0) ?: 0.40

        val rawInv = uniqueTickers.associateWith { t ->
            val vol = annualizedVolByTicker[t]?.takeIf { it.isFinite() && it > 0.0 } ?: 0.28
            1.0 / vol.coerceAtLeast(0.08)
        }
        val rawSum = rawInv.values.sum().coerceAtLeast(1e-9)
        val weights = rawInv.mapValues { it.value / rawSum }.toMutableMap()
        val bySec = uniqueTickers.groupBy { sectorByTicker[it] ?: IdxIcSector.INDUSTRIALS }

        repeat(8) {
            for (t in uniqueTickers) {
                val w = weights[t] ?: 0.0
                if (w > safePosCap) {
                    weights[t] = safePosCap
                }
            }
            for ((_, members) in bySec) {
                val secW = members.sumOf { weights[it] ?: 0.0 }
                if (secW > safeSecCap + 1e-9) {
                    val scale = safeSecCap / secW
                    members.forEach { t -> weights[t] = (weights[t] ?: 0.0) * scale }
                }
            }
            val currentSum = weights.values.sum()
            val slack = 1.0 - currentSum
            if (slack <= 1e-6) return@repeat

            val sectorSums = bySec.mapValues { (_, members) -> members.sumOf { weights[it] ?: 0.0 } }
            val eligible = uniqueTickers.filter { t ->
                val sec = sectorByTicker[t] ?: IdxIcSector.INDUSTRIALS
                val w = weights[t] ?: 0.0
                w < safePosCap - 1e-6 && (sectorSums[sec] ?: 0.0) < safeSecCap - 1e-6
            }
            if (eligible.isEmpty()) return@repeat

            val eSum = eligible.sumOf { weights[it] ?: 0.0 }.coerceAtLeast(1e-9)
            for (t in eligible) {
                val sec = sectorByTicker[t] ?: IdxIcSector.INDUSTRIALS
                val w = weights[t] ?: 0.0
                val add = slack * (w / eSum)
                val posRoom = (safePosCap - w).coerceAtLeast(0.0)
                val currentSecW = bySec[sec].orEmpty().sumOf { weights[it] ?: 0.0 }
                val secRoom = (safeSecCap - currentSecW).coerceAtLeast(0.0)
                weights[t] = w + min(add, min(posRoom, secRoom))
            }
        }

        // Never renormalize past perPositionCap/perSectorCap; leave unallocated remainder as cash buffer.
        val finalSum = weights.values.sum()
        return if (finalSum > 1.0 + 1e-9) {
            weights.mapValues { it.value / finalSum }
        } else {
            weights.toMap()
        }
    }

    fun buildBuyPackage(
        candidates: List<ScreenerItemDto>,
        capitalIdr: Double,
        regime: RegimeResponse?,
        maxStocks: Int = 4
    ): List<InverseVolAllocation> {
        val safeCapital = capitalIdr.takeIf { it.isFinite() && it > 0.0 } ?: return emptyList()
        val isDefensive = regime?.status?.equals("DEFENSIVE", ignoreCase = true) == true
        val deployableCapital = safeCapital * if (isDefensive) 0.45 else 0.90
        val picked = candidates
            .filter {
                val px = it.price
                px != null && px.isFinite() && px >= 50.0 && !it.vetoCapped
            }
            .sortedByDescending { it.powerScore ?: 0 }
            .take(maxStocks)
        if (picked.isEmpty()) return emptyList()

        val volMap = picked.associate { item ->
            val p = item.price?.takeIf { it.isFinite() && it > 0.0 } ?: 100.0
            val sl = item.stopLoss?.takeIf { it.isFinite() && it > 0.0 } ?: (p * 0.94)
            val stopDistPct = abs(p - sl) / p
            item.ticker to (stopDistPct * 4.0).coerceIn(0.15, 0.65)
        }
        val secMap = picked.associate { it.ticker to IdxIcSector.fromRawSector(it.sector) }
        val perPositionCap = 0.25
        val weights = computeTwoLayerInverseVolWeights(
            tickers = picked.map { it.ticker },
            annualizedVolByTicker = volMap,
            sectorByTicker = secMap,
            perPositionCap = perPositionCap,
            perSectorCap = 0.50
        )

        return picked.mapNotNull { item ->
            val w = (weights[item.ticker] ?: (1.0 / picked.size)).coerceAtMost(perPositionCap)
            val alloc = deployableCapital * w
            val rawEntry = item.entryPrice?.takeIf { it.isFinite() && it > 0.0 }
                ?: item.price?.takeIf { it.isFinite() && it > 0.0 }
                ?: return@mapNotNull null
            val entry = BeiPricing.roundToBeiFraction(rawEntry)
            if (!entry.isFinite() || entry <= 0.0) return@mapNotNull null
            val sl = BeiPricing.roundToBeiFraction(item.stopLoss?.takeIf { it.isFinite() && it > 0.0 } ?: (entry * 0.94))
            val tp1 = BeiPricing.roundToBeiFraction(item.takeProfit1?.takeIf { it.isFinite() && it > 0.0 } ?: (entry * 1.09))
            val costPerLot = entry * BeiPricing.SHARES_PER_LOT.toDouble() * (1.0 + BeiPricing.BUY_FEE_RATE)
            val lots = if (costPerLot.isFinite() && costPerLot > 0.0 && alloc.isFinite() && alloc > 0.0) {
                floor(alloc / costPerLot).toInt().coerceAtLeast(0)
            } else 0
            InverseVolAllocation(
                ticker = item.ticker,
                sector = secMap[item.ticker] ?: IdxIcSector.INDUSTRIALS,
                annualizedVolPct = (volMap[item.ticker] ?: 0.25) * 100.0,
                targetWeightPct = w * 100.0,
                allocationIdr = alloc,
                recommendedLots = lots,
                entryPrice = entry,
                stopLoss = sl,
                takeProfit1 = tp1
            )
        }
    }

    fun formatStockbitOrderTicket(
        ticker: String,
        lots: Int,
        entryPrice: Double,
        stopLoss: Double,
        takeProfit1: Double,
        bepAfterTp1: Double? = null
    ): String {
        val gross = lots * BeiPricing.SHARES_PER_LOT.toDouble() * entryPrice
        val estCost = gross * (1.0 + BeiPricing.BUY_FEE_RATE)
        val bep = bepAfterTp1 ?: BeiPricing.calculateBepPrice(entryPrice)
        return buildString {
            appendLine("=== TIKET ORDER SIAP STOCKBIT ===")
            appendLine("Emiten   : $ticker (BEI)")
            appendLine("Aksi     : BELI LIMIT • $lots Lot (${lots * BeiPricing.SHARES_PER_LOT} lembar)")
            appendLine("Harga    : ${BeiPricing.formatPriceIdr(entryPrice)} (Est. ${BeiPricing.formatIdr(estCost)} incl. fee 0,15%)")
            appendLine("StopLoss : ${BeiPricing.formatPriceIdr(stopLoss)} (Auto-Order Cut Loss)")
            appendLine("TP1 (50%): ${BeiPricing.formatPriceIdr(takeProfit1)} → Geser SL ke BEP ${BeiPricing.formatPriceIdr(bep)}")
            append("Catatan  : Time-stop 20 hari bursa • Dibuat di SahamBot Standalone")
        }
    }

    fun formatBuyPackageStockbitTicket(allocations: List<InverseVolAllocation>, capitalIdr: Double): String {
        if (allocations.isEmpty()) return "Belum ada kandidat Paket Beli yang memenuhi syarat."
        return buildString {
            appendLine("=== PAKET BELI INVERSE-VOLATILITY (STOCKBIT) ===")
            appendLine("Modal Referensi: ${BeiPricing.formatIdr(capitalIdr)}")
            allocations.forEachIndexed { idx, a ->
                appendLine(
                    "${idx + 1}. ${a.ticker} | ${a.recommendedLots} lot @ ${BeiPricing.formatPriceIdr(a.entryPrice)} " +
                        "| SL ${BeiPricing.formatPriceIdr(a.stopLoss)} | TP1 ${BeiPricing.formatPriceIdr(a.takeProfit1)} " +
                        "| Bobot ${fmt1(a.targetWeightPct)}%"
                )
            }
            append("Aturan: Scale-out 50% di TP1, geser SL ke BEP+0,40%, time-stop 20H bursa.")
        }
    }

    fun evaluatePositionThesis(
        position: PortfolioPositionEntity,
        latestScreenerItem: ScreenerItemDto?
    ): PositionThesisEvaluation {
        val currentPrice = latestScreenerItem?.price?.takeIf { it.isFinite() && it > 0.0 }
            ?: position.lastPrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: position.entryPrice.takeIf { it.isFinite() && it > 0.0 }
            ?: 0.0
        val pnlPct = if (position.entryPrice.isFinite() && position.entryPrice > 0.0 && currentPrice > 0.0) {
            ((currentPrice - position.entryPrice) / position.entryPrice) * 100.0
        } else 0.0
        val verdict = latestScreenerItem?.verdict?.uppercase()
        val ps = latestScreenerItem?.powerScore
        val vetoed = latestScreenerItem?.vetoCapped == true
        val hasValidSl = position.stopLoss.isFinite() && position.stopLoss > 0.0
        val hasValidTp1 = position.takeProfit1.isFinite() && position.takeProfit1 > 0.0

        val (status, reason, hint) = when {
            hasValidSl && currentPrice > 0.0 && currentPrice <= position.stopLoss -> Triple(
                ThesisStatus.GUGUR,
                "Harga (${BeiPricing.formatPriceIdr(currentPrice)}) sudah menyentuh/jebol Stop Loss ${BeiPricing.formatPriceIdr(position.stopLoss)}.",
                "Eksekusi disiplin cut loss sesuai Kill Criteria."
            )
            vetoed || verdict == "HINDARI" -> Triple(
                ThesisStatus.GUGUR,
                "Muncul Veto Keras atau verdict berubah ke HINDARI (PowerScore ${ps ?: "-"}).",
                "Pertimbangkan kurangi/tutup posisi untuk lindungi modal."
            )
            hasValidTp1 && currentPrice > 0.0 && currentPrice >= position.takeProfit1 -> Triple(
                ThesisStatus.MENGUAT,
                "Harga sudah melampaui TP1 (${BeiPricing.formatPriceIdr(position.takeProfit1)}) dengan profit ${fmt1(pnlPct)}%.",
                "Ambil profit parsial 50% dan naikkan SL ke BEP+0,40% / Chandelier."
            )
            pnlPct >= 3.0 && (ps == null || ps >= 55) -> Triple(
                ThesisStatus.MENGUAT,
                "Tren searah tesis (+${fmt1(pnlPct)}%) dengan dukungan PowerScore ${ps ?: "-"}.",
                "Pertahankan posisi dan kawal dengan trailing stop."
            )
            pnlPct <= -3.0 || (ps != null && ps < 35) -> Triple(
                ThesisStatus.MELEMAH,
                "Momentum melemah (${fmt1(pnlPct)}%, PowerScore ${ps ?: "-"}), mendekati batas risiko.",
                "Pantau ketat area SL ${BeiPricing.formatPriceIdr(position.stopLoss)}, jangan average down."
            )
            else -> Triple(
                ThesisStatus.TETAP,
                "Pergerakan masih dalam rentang rencana (${fmt1(pnlPct)}%).",
                "Biarkan rencana berjalan sesuai TP1/SL dan time-stop 20H."
            )
        }

        return PositionThesisEvaluation(
            positionId = position.id,
            ticker = position.ticker,
            status = status,
            unrealizedPnlPct = pnlPct,
            reason = reason,
            actionHint = hint
        )
    }

    fun computeJournalAnalytics(trades: List<RealizedTradeEntity>): ExecutionJournalAnalytics {
        if (trades.isEmpty()) {
            return ExecutionJournalAnalytics(0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
        }
        val wins = trades.filter { it.realizedPnlIdr > 0.0 }
        val losses = trades.filter { it.realizedPnlIdr < 0.0 }
        val winRate = (wins.size.toDouble() / trades.size.toDouble()) * 100.0
        val grossProfit = wins.sumOf { it.realizedPnlIdr }
        val grossLoss = abs(losses.sumOf { it.realizedPnlIdr })
        val pf = if (grossLoss > 1e-6) grossProfit / grossLoss else if (grossProfit > 0) 9.99 else 0.0

        val avgSlippage = trades.mapNotNull { it.slippagePct }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val avgMae = trades.mapNotNull { it.maePct }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val avgMfe = trades.mapNotNull { it.mfePct }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val avgR = trades.mapNotNull { it.rMultiple }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
        val avgAlpha = trades.mapNotNull { it.alphaVsIhsgPct }.takeIf { it.isNotEmpty() }?.average() ?: 0.0

        return ExecutionJournalAnalytics(
            totalClosedTrades = trades.size,
            winRatePct = winRate,
            profitFactor = pf,
            avgSlippagePct = avgSlippage,
            avgMaePct = avgMae,
            avgMfePct = avgMfe,
            avgRMultiple = avgR,
            avgAlphaVsIhsgPct = avgAlpha,
            totalRealizedPnlIdr = trades.sumOf { it.realizedPnlIdr }
        )
    }

    fun computeLiveScorecard(
        totalLogged: Int,
        maturedPoints: List<SignalEvaluationPoint>
    ): LiveScorecardSummary {
        val matured = maturedPoints.size
        val pending = (totalLogged - matured).coerceAtLeast(0)
        if (matured == 0) {
            return LiveScorecardSummary(
                totalLoggedSignals = totalLogged,
                maturedCount = 0,
                pendingCount = pending,
                liveWinRatePct = 0.0,
                avgReturn20dPct = 0.0,
                avgAlpha20dPct = 0.0,
                q5VsQ1SpreadPct = 0.0,
                spearmanRankIc = 0.0,
                neweyWestTHac = 0.0,
                reliabilityLabel = "Menunggu sinyal matang ≥ 20 hari bursa"
            )
        }

        val winRate = (maturedPoints.count { it.return20dPct > 0.0 }.toDouble() / matured.toDouble()) * 100.0
        val avgRet = maturedPoints.map { it.return20dPct }.average()
        val avgAlpha = maturedPoints.map { it.return20dPct - it.ihsgReturn20dPct }.average()

        val q5Avg = maturedPoints.filter { it.quintile == "Q5" }.map { it.return20dPct }.takeIf { it.isNotEmpty() }?.average()
        val q1Avg = maturedPoints.filter { it.quintile == "Q1" }.map { it.return20dPct }.takeIf { it.isNotEmpty() }?.average()
        val spread = if (q5Avg != null && q1Avg != null) q5Avg - q1Avg else avgAlpha

        val ic = if (matured >= 3) {
            spearmanCorrelation(
                maturedPoints.map { it.zScore12 },
                maturedPoints.map { it.return20dPct }
            )
        } else 0.0

        val excessSeries = maturedPoints.map { it.return20dPct - it.ihsgReturn20dPct }
        val tHac = computeNeweyWestTStat(excessSeries)

        val relLabel = when {
            matured < 5 -> "Sampel awal ($matured sinyal matang)"
            ic >= 0.10 && tHac >= 1.96 -> "Signifikan Kuat (IC ≥ 0,10 & t_hac ≥ 1,96)"
            ic >= 0.05 && winRate >= 52.0 -> "Konsisten Positif"
            else -> "Perlu Kalibrasi / Sampel Tambahan"
        }

        return LiveScorecardSummary(
            totalLoggedSignals = totalLogged,
            maturedCount = matured,
            pendingCount = pending,
            liveWinRatePct = winRate,
            avgReturn20dPct = avgRet,
            avgAlpha20dPct = avgAlpha,
            q5VsQ1SpreadPct = spread,
            spearmanRankIc = ic,
            neweyWestTHac = tHac,
            reliabilityLabel = relLabel
        )
    }

    fun computeNeweyWestTStat(series: List<Double>): Double {
        val n = series.size
        if (n < 3) return 0.0
        val mean = series.average()
        val centered = series.map { it - mean }
        val gamma0 = centered.sumOf { it * it } / n.toDouble()
        val maxLag = min(3, (n - 1) / 3).coerceAtLeast(1)
        var longRunVar = gamma0
        for (lag in 1..maxLag) {
            var gammaL = 0.0
            for (t in lag until n) {
                gammaL += centered[t] * centered[t - lag]
            }
            gammaL /= n.toDouble()
            val weight = 1.0 - lag.toDouble() / (maxLag + 1.0)
            longRunVar += 2.0 * weight * gammaL
        }
        val se = sqrt((longRunVar / n.toDouble()).coerceAtLeast(1e-12))
        return if (se > 1e-9) (mean / se).coerceIn(-15.0, 15.0) else 0.0
    }

    fun spearmanCorrelation(x: List<Double>, y: List<Double>): Double {
        if (x.size != y.size || x.size < 2) return 0.0
        return pearsonCorrelation(averageRanks(x), averageRanks(y))
    }

    fun pearsonCorrelation(x: List<Double>, y: List<Double>): Double {
        val n = min(x.size, y.size)
        if (n < 2) return 0.0
        val xs = x.takeLast(n)
        val ys = y.takeLast(n)
        val mx = xs.average()
        val my = ys.average()
        var num = 0.0
        var dx2 = 0.0
        var dy2 = 0.0
        for (i in 0 until n) {
            val dx = xs[i] - mx
            val dy = ys[i] - my
            num += dx * dy
            dx2 += dx * dx
            dy2 += dy * dy
        }
        val den = sqrt(dx2 * dy2)
        return if (den > 1e-12) (num / den).coerceIn(-1.0, 1.0) else 0.0
    }

    private fun computeBeta(portReturns: List<Double>, benchReturns: List<Double>): Double {
        val n = min(portReturns.size, benchReturns.size)
        if (n < 5) return 1.0
        val p = portReturns.takeLast(n)
        val b = benchReturns.takeLast(n)
        val mp = p.average()
        val mb = b.average()
        var cov = 0.0
        var varB = 0.0
        for (i in 0 until n) {
            cov += (p[i] - mp) * (b[i] - mb)
            varB += (b[i] - mb) * (b[i] - mb)
        }
        return if (varB > 1e-12) (cov / varB).coerceIn(-2.0, 3.5) else 1.0
    }

    private fun averageRanks(values: List<Double>): List<Double> {
        val indexed = values.mapIndexed { idx, v -> idx to v }.sortedBy { it.second }
        val ranks = DoubleArray(values.size)
        var i = 0
        while (i < indexed.size) {
            var j = i
            while (j + 1 < indexed.size && indexed[j + 1].second == indexed[i].second) {
                j++
            }
            val avgRank = (i + j) / 2.0 + 1.0
            for (k in i..j) {
                ranks[indexed[k].first] = avgRank
            }
            i = j + 1
        }
        return ranks.toList()
    }

    private fun stdDev(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size.toDouble())
    }

    private fun pillarStatus(score: Int): String = when {
        score >= 65 -> "KUAT"
        score >= 45 -> "NETRAL"
        else -> "LEMAH"
    }

    private fun fmt1(v: Double): String = String.format(Locale.US, "%.1f", v)
    private fun fmt2(v: Double): String = String.format(Locale.US, "%.2f", v)
    private fun fmtTurnoverIdr(idr: Double): String = when {
        idr >= 1_000_000_000_000.0 -> "Rp${fmt2(idr / 1_000_000_000_000.0)}T"
        idr >= 1_000_000_000.0 -> "Rp${fmt1(idr / 1_000_000_000.0)}M"
        idr >= 1_000_000.0 -> "Rp${fmt1(idr / 1_000_000.0)}jt"
        else -> "Rp${ceil(idr).toLong()}"
    }
}
