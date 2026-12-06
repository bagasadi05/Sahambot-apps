package com.example.domain

import com.example.data.remote.FundamentalDto
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

// ============================================================================
// PILLAR 1: PIOTROSKI F-SCORE (0..9), ALTMAN Z-SCORE PROXY & EARNINGS QUALITY
// ============================================================================

enum class EarningsQualityGrade(val code: String, val labelId: String) {
    A_PLUS("A+", "Institusional Prima"),
    A("A", "Berkualitas Tinggi"),
    B("B", "Sehat / Layak"),
    C("C", "Waspada / Moderat"),
    D("D", "Berisiko / Lemah"),
    N_A("N/A", "Data Fundamental Belum Lengkap")
}

enum class AltmanZone(val labelId: String) {
    SAFE("Zona Aman (Safe > 2.60)"),
    GREY("Zona Abu-abu (Grey 1.10–2.60)"),
    DISTRESS("Zona Tekanan (Distress < 1.10)"),
    NOT_APPLICABLE("N/A (Sektor Keuangan / Data Kurang)")
}

data class PiotroskiCriterion(
    val code: String,
    val name: String,
    val passed: Boolean,
    val detail: String
)

data class InstitutionalQualityReport(
    val piotroskiFScore: Int,
    val piotroskiLabel: String,
    val piotroskiCriteria: List<PiotroskiCriterion>,
    val altmanZScoreProxy: Double?,
    val altmanZone: AltmanZone,
    val earningsQualityGrade: EarningsQualityGrade,
    val accrualsSpreadPct: Double?,
    val summaryNote: String
)

// ============================================================================
// PILLAR 2: MULTI-MODEL INTRINSIC VALUATION (DCF3, GRAHAM, PEG, PER, PBV-ROE)
// ============================================================================

data class ValuationModelEstimate(
    val modelName: String,
    val fairValueIdr: Double,
    val weight: Double,
    val upsidePct: Double
)

data class MultiModelValuationReport(
    val currentPriceIdr: Double?,
    val dcf3StageValueIdr: Double?,
    val grahamNumberIdr: Double?,
    val pegFairValueIdr: Double?,
    val sectorPerValueIdr: Double?,
    val pbvRoeValueIdr: Double?,
    val blendedIntrinsicValueIdr: Double?,
    val targetLowIdr: Double?,
    val targetHighIdr: Double?,
    val marginOfSafetyPct: Double?,
    val upsidePct: Double?,
    val estimatedGrowthPct: Double?,
    val discountRatePct: Double,
    val valuationStatus: String, // "DEEP_VALUE", "UNDERVALUED", "FAIR", "OVERVALUED", "N/A"
    val modelBreakdown: List<ValuationModelEstimate>,
    val summaryNote: String
)

// ============================================================================
// PILLAR 3: SMART MONEY CONCEPTS (SMC) & WYCKOFF MARKET STRUCTURE
// ============================================================================

enum class MarketStructureBias(val labelId: String) {
    BULLISH("Struktur Bullish (HH/HL)"),
    BEARISH("Struktur Bearish (LH/LL)"),
    RANGING("Konsolidasi / Ranging")
}

enum class StructureEventType(val labelId: String) {
    BOS_BULLISH("BOS Bullish (Lanjut Naik)"),
    BOS_BEARISH("BOS Bearish (Lanjut Turun)"),
    CHOCH_BULLISH("CHoCH Bullish (Indikasi Balik Naik)"),
    CHOCH_BEARISH("CHoCH Bearish (Indikasi Balik Turun)"),
    NONE("Belum Ada Struktur Baru")
}

enum class WyckoffPhase(val labelId: String, val detailId: String) {
    ACCUMULATION(
        "Akumulasi (Wyckoff)",
        "Harga membentuk basis mendatar di area bawah dengan indikasi penyerapan volume beli."
    ),
    MARKUP(
        "Markup (Tren Naik)",
        "Harga menembus ke atas rata-rata jangka menengah-panjang dengan struktur Higher High & Higher Low."
    ),
    DISTRIBUTION(
        "Distribusi (Wyckoff)",
        "Harga tertahan di area puncak setelah reli dengan tekanan jual dan melemahnya momentum."
    ),
    MARKDOWN(
        "Markdown (Tren Turun)",
        "Harga bergerak di bawah rata-rata utama dengan struktur Lower High & Lower Low."
    )
}

data class SwingPoint(
    val index: Int,
    val timestamp: String,
    val price: Double,
    val isHigh: Boolean
)

data class StructureEvent(
    val type: StructureEventType,
    val index: Int,
    val timestamp: String,
    val brokenLevel: Double,
    val closePrice: Double
)

data class FairValueGap(
    val index: Int,
    val timestamp: String,
    val isBullish: Boolean,
    val lowerPrice: Double,
    val upperPrice: Double,
    val mitigated: Boolean
)

data class OrderBlockZone(
    val index: Int,
    val timestamp: String,
    val isBullish: Boolean,
    val lowPrice: Double,
    val highPrice: Double,
    val midpointPrice: Double,
    val mitigated: Boolean,
    val volumeRatio: Double
)

data class SmcMarketStructureReport(
    val structureBias: MarketStructureBias,
    val swingHighs: List<SwingPoint>,
    val swingLows: List<SwingPoint>,
    val latestSwingHigh: SwingPoint?,
    val latestSwingLow: SwingPoint?,
    val recentEvents: List<StructureEvent>,
    val latestStructureEvent: StructureEvent?,
    val activeBullishFvgs: List<FairValueGap>,
    val activeBearishFvgs: List<FairValueGap>,
    val latestBullishOrderBlock: OrderBlockZone?,
    val latestBearishOrderBlock: OrderBlockZone?,
    val wyckoffPhase: WyckoffPhase,
    val wyckoffConfidencePct: Int,
    val wyckoffNote: String,
    val smcSummary: String
)

// ============================================================================
// PILLAR 4: HALF-KELLY SIZING, SHARPE/SORTINO/CALMAR & VOLATILITY CONE
// ============================================================================

data class KellySizingReport(
    val winRatePct: Double,
    val avgWinPct: Double,
    val avgLossPct: Double,
    val payoffRatio: Double,
    val fullKellyPct: Double,
    val halfKellyPct: Double,
    val cappedAllocationPct: Double,
    val recommendedCapitalIdr: Double,
    val recommendedLots: Int,
    val hasPositiveEdge: Boolean,
    val sizingNote: String
)

data class RiskAdjustedRatios(
    val annualizedReturnPct: Double,
    val annualizedVolatilityPct: Double,
    val maxDrawdownPct: Double,
    val sharpeRatio: Double,
    val sortinoRatio: Double,
    val calmarRatio: Double,
    val riskFreeRatePct: Double,
    val sampleDays: Int
)

data class VolatilityConeWindow(
    val windowDays: Int,
    val currentYangZhangPct: Double?,
    val currentParkinsonPct: Double?,
    val yzMinPct: Double?,
    val yzP25Pct: Double?,
    val yzMedianPct: Double?,
    val yzP75Pct: Double?,
    val yzMaxPct: Double?,
    val yzPercentileRankPct: Double?,
    val parkinsonMedianPct: Double?,
    val parkinsonPercentileRankPct: Double?
)

enum class VolatilityRegime(val labelId: String) {
    COMPRESSED("Kompresi Volatilitas (<P25)"),
    NORMAL("Volatilitas Normal (P25–P75)"),
    ELEVATED("Volatilitas Tinggi (P75–P90)"),
    EXTREME("Volatilitas Ekstrem (>P90)"),
    UNKNOWN("Data Volatilitas Belum Cukup")
}

data class VolatilityConeReport(
    val cone5d: VolatilityConeWindow,
    val cone20d: VolatilityConeWindow,
    val termStructureSpreadPct: Double?, // YZ 5D - YZ 20D (>0 = short-term spike)
    val volatilityRegime: VolatilityRegime,
    val coneNote: String
)

data class InstitutionalRiskReport(
    val kellySizing: KellySizingReport,
    val ratios: RiskAdjustedRatios,
    val volatilityCone: VolatilityConeReport
)

// ============================================================================
// UNIFIED INSTITUTIONAL QUANT REPORT
// ============================================================================

data class InstitutionalQuantReport(
    val ticker: String,
    val sector: IdxIcSector,
    val quality: InstitutionalQualityReport,
    val valuation: MultiModelValuationReport,
    val smcStructure: SmcMarketStructureReport,
    val risk: InstitutionalRiskReport,
    val institutionalScore: Int, // 0..100 composite score
    val institutionalConviction: String // "STRONG_BUY", "ACCUMULATE", "HOLD", "AVOID"
)

/**
 * Pure-Kotlin JVM Institutional Quant Engine for IDX/BEI equities.
 *
 * Covers four institutional pillars using existing domain types (`RawBar`, `FundamentalDto`,
 * `BeiPricing`, `IdxIcSector`) with zero Android dependencies:
 * 1. Piotroski F-Score (0..9), Altman Z''-Score proxy, and Earnings Quality Grade
 * 2. Multi-Model Intrinsic Valuation (3-Stage DCF proxy, Graham Number, PEG, Sector PER, PBV-ROE)
 * 3. Smart Money Concepts (Swing H/L, BOS, CHoCH, FVG, Order Blocks) & Wyckoff Phase
 * 4. Half-Kelly Position Sizing, Sharpe/Sortino/Calmar Ratios, and Yang-Zhang/Parkinson 5D & 20D Volatility Cone
 */
object InstitutionalQuantEngine {

    private const val TRADING_DAYS_PER_YEAR = 252.0
    private const val DEFAULT_IDX_RISK_FREE_PCT = 6.0
    private const val IDX_SBN_10Y_RATE = 0.0675
    private const val IDX_EQUITY_RISK_PREMIUM = 0.0550
    private const val IDX_TERMINAL_GROWTH = 0.0450

    /**
     * Full institutional quant evaluation combining all four pillars into a unified report.
     */
    fun analyze(
        ticker: String,
        bars: List<RawBar>,
        fundamental: FundamentalDto?,
        sector: IdxIcSector,
        currentPrice: Double? = bars.lastOrNull()?.close,
        capitalIdr: Double = 100_000_000.0,
        winRatePct: Double? = null,
        avgWinPct: Double? = null,
        avgLossPct: Double? = null,
        riskFreeRateAnnualPct: Double = DEFAULT_IDX_RISK_FREE_PCT,
        isFca: Boolean = false
    ): InstitutionalQuantReport {
        val cleanTicker = ticker.trim().uppercase(Locale.US).removeSuffix(".JK")
        val resolvedPrice = currentPrice?.takeIf { it.isFinite() && it > 0.0 }
            ?: bars.lastOrNull()?.close?.takeIf { it.isFinite() && it > 0.0 }

        val quality = evaluateFundamentalQuality(fundamental, sector)
        val valuation = evaluateIntrinsicValuation(resolvedPrice, fundamental, sector)
        val smc = analyzeSmartMoneyStructure(bars)
        val risk = computeInstitutionalRisk(
            bars = bars,
            capitalIdr = capitalIdr,
            entryPrice = resolvedPrice,
            stopLoss = smc.latestSwingLow?.price?.takeIf { resolvedPrice != null && it < resolvedPrice },
            winRatePct = winRatePct,
            avgWinPct = avgWinPct,
            avgLossPct = avgLossPct,
            riskFreeRateAnnualPct = riskFreeRateAnnualPct,
            isFca = isFca
        )

        val qualityPts = (quality.piotroskiFScore / 9.0) * 30.0 + when (quality.earningsQualityGrade) {
            EarningsQualityGrade.A_PLUS -> 5.0
            EarningsQualityGrade.A -> 4.0
            EarningsQualityGrade.B -> 2.5
            EarningsQualityGrade.C -> 1.0
            else -> 0.0
        }
        val valuationPts = when (valuation.valuationStatus) {
            "DEEP_VALUE" -> 25.0
            "UNDERVALUED" -> 20.0
            "FAIR" -> 12.0
            "OVERVALUED" -> 4.0
            else -> 10.0
        }
        val smcPts = when (smc.wyckoffPhase) {
            WyckoffPhase.MARKUP -> 18.0
            WyckoffPhase.ACCUMULATION -> 15.0
            WyckoffPhase.DISTRIBUTION -> 6.0
            WyckoffPhase.MARKDOWN -> 2.0
        } + when (smc.structureBias) {
            MarketStructureBias.BULLISH -> 7.0
            MarketStructureBias.RANGING -> 3.0
            MarketStructureBias.BEARISH -> 0.0
        }
        val riskPts = (
            (if (risk.ratios.sharpeRatio > 1.0) 8.0 else if (risk.ratios.sharpeRatio > 0.25) 5.0 else 2.0) +
                (if (risk.kellySizing.hasPositiveEdge) 7.0 else 1.0)
            ).coerceIn(0.0, 15.0)

        val composite = (qualityPts + valuationPts + smcPts + riskPts).roundToInt().coerceIn(0, 100)
        val conviction = when {
            composite >= 76 && quality.altmanZone != AltmanZone.DISTRESS -> "STRONG_BUY"
            composite >= 60 && quality.altmanZone != AltmanZone.DISTRESS -> "ACCUMULATE"
            composite >= 42 -> "HOLD"
            else -> "AVOID"
        }

        return InstitutionalQuantReport(
            ticker = cleanTicker,
            sector = sector,
            quality = quality,
            valuation = valuation,
            smcStructure = smc,
            risk = risk,
            institutionalScore = composite,
            institutionalConviction = conviction
        )
    }

    // ========================================================================
    // PILLAR 1 IMPLEMENTATION
    // ========================================================================

    /**
     * Evaluates Piotroski F-Score (0..9), Altman Z''-Score proxy (for non-financials),
     * and institutional Earnings Quality Grade from `FundamentalDto`.
     */
    fun evaluateFundamentalQuality(
        fundamental: FundamentalDto?,
        sector: IdxIcSector
    ): InstitutionalQualityReport {
        if (fundamental == null) {
            return InstitutionalQualityReport(
                piotroskiFScore = 0,
                piotroskiLabel = "N/A",
                piotroskiCriteria = emptyList(),
                altmanZScoreProxy = null,
                altmanZone = AltmanZone.NOT_APPLICABLE,
                earningsQualityGrade = EarningsQualityGrade.N_A,
                accrualsSpreadPct = null,
                summaryNote = "Data fundamental belum tersedia untuk evaluasi Piotroski F-Score & Altman Z-Score."
            )
        }

        val roe = fundamental.roePct?.takeIf { it.isFinite() }
        val npm = fundamental.npmPct?.takeIf { it.isFinite() }
        val fcf = fundamental.fcfYieldPct?.takeIf { it.isFinite() }
        val der = fundamental.derRatio?.takeIf { it.isFinite() && it >= 0.0 }
        val per = fundamental.per?.takeIf { it.isFinite() }
        val forwardPer = fundamental.forwardPer?.takeIf { it.isFinite() && it > 0.0 }
        val pbv = fundamental.pbv?.takeIf { it.isFinite() && it > 0.0 }
        val dy = fundamental.dividendYieldPct?.takeIf { it.isFinite() && it >= 0.0 }
        val penalty = (fundamental.forensicPenalty ?: 0).coerceAtLeast(0)
        val bank = fundamental.bankRatios
        val quarterly = fundamental.quarterly
        val isFinancial = sector == IdxIcSector.FINANCIALS

        val latestQ = quarterly.firstOrNull()
        val priorQ = quarterly.getOrNull(1)

        val roaProxy = if (roe != null) {
            val leverageDivisor = 1.0 + (der ?: if (isFinancial) 6.0 else 0.8)
            roe / leverageDivisor
        } else null

        val earningsYieldPct = if (per != null && per > 0.0) 100.0 / per else null
        val accrualsSpreadPct = if (earningsYieldPct != null && fcf != null) {
            earningsYieldPct - fcf
        } else null

        val criteria = mutableListOf<PiotroskiCriterion>()

        // F1: Positive Profitability (ROA / ROE > 0)
        val f1 = (roaProxy != null && roaProxy > 0.0) || (roe != null && roe > 0.0)
        criteria.add(
            PiotroskiCriterion(
                code = "F1",
                name = "Profitabilitas Positif (ROA/ROE)",
                passed = f1,
                detail = if (roe != null) "ROE ${fmt1(roe)}% (ROA proxy ${fmt1(roaProxy ?: 0.0)}%)" else "ROE tidak tersedia"
            )
        )

        // F2: Positive Operating / Free Cash Flow (or solid bank NIM/CASA)
        val f2 = when {
            fcf != null -> fcf > 0.0
            isFinancial && bank?.nimPct != null -> bank.nimPct >= 4.0 && (bank.npfGrossPct ?: 2.5) <= 3.5
            else -> (npm != null && npm >= 5.0 && penalty <= 5)
        }
        criteria.add(
            PiotroskiCriterion(
                code = "F2",
                name = "Arus Kas Operasi / FCF Positif",
                passed = f2,
                detail = when {
                    fcf != null -> "FCF Yield ${fmt1(fcf)}%"
                    isFinancial && bank?.nimPct != null -> "NIM Bank ${fmt1(bank.nimPct)}%"
                    else -> "Proksi margin & audit forensik"
                }
            )
        )

        // F3: Improving Profitability (ΔROA / Earnings Growth > 0)
        val netIncGrowth = latestQ?.netIncomeGrowthPct?.takeIf { it.isFinite() }
        val f3 = when {
            netIncGrowth != null -> netIncGrowth > 0.0
            per != null && per > 0.0 && forwardPer != null -> forwardPer < per
            roe != null -> roe >= sector.medianRoePct
            else -> false
        }
        criteria.add(
            PiotroskiCriterion(
                code = "F3",
                name = "Pertumbuhan Profitabilitas (ΔROA/Laba)",
                passed = f3,
                detail = when {
                    netIncGrowth != null -> "Pertumbuhan laba kuartalan ${fmtSigned1(netIncGrowth)}%"
                    per != null && forwardPer != null -> "Forward PER ${fmt1(forwardPer)}x vs PER ${fmt1(per)}x"
                    roe != null -> "ROE ${fmt1(roe)}% vs median sektor ${fmt1(sector.medianRoePct)}%"
                    else -> "Data pertumbuhan laba tidak tersedia"
                }
            )
        )

        // F4: Accruals Quality (Cash Flow >= Net Income / low accruals)
        val f4 = when {
            accrualsSpreadPct != null -> accrualsSpreadPct <= 2.0 && (fcf ?: -1.0) > 0.0
            isFinancial && bank?.npfGrossPct != null -> bank.npfGrossPct <= 3.0
            else -> penalty == 0 && (fcf ?: 0.0) >= 0.0
        }
        criteria.add(
            PiotroskiCriterion(
                code = "F4",
                name = "Kualitas Laba & Akrual (CFO > Laba)",
                passed = f4,
                detail = when {
                    accrualsSpreadPct != null -> "Selisih Earnings Yield - FCF = ${fmt1(accrualsSpreadPct)}%"
                    isFinancial && bank?.npfGrossPct != null -> "NPF Gross ${fmt2(bank.npfGrossPct)}%"
                    else -> "Penalti forensik: $penalty poin"
                }
            )
        )

        // F5: Conservative Leverage (DER within institutional limit)
        val derThreshold = if (isFinancial) 7.5 else 1.2
        val f5 = when {
            isFinancial && bank?.carPct != null -> bank.carPct >= 15.0
            der != null -> der <= derThreshold
            else -> false
        }
        criteria.add(
            PiotroskiCriterion(
                code = "F5",
                name = "Leverage Terkendali (DER / CAR)",
                passed = f5,
                detail = when {
                    isFinancial && bank?.carPct != null -> "CAR ${fmt1(bank.carPct)}% (ambang ≥15%)"
                    der != null -> "DER ${fmt2(der)}x (ambang ≤${fmt1(derThreshold)}x)"
                    else -> "Data DER tidak tersedia"
                }
            )
        )

        // F6: Liquidity / Solvency Buffer (Current Ratio Proxy or Bank CASA)
        val crProxy = if (der != null && !isFinancial) (2.2 / (1.0 + der * 0.5)).coerceIn(0.5, 3.5) else null
        val f6 = when {
            isFinancial && bank?.casaPct != null -> bank.casaPct >= 50.0
            crProxy != null -> crProxy >= 1.25
            else -> (fcf ?: 0.0) > 0.0
        }
        criteria.add(
            PiotroskiCriterion(
                code = "F6",
                name = "Likuiditas Neraca (CR Proxy / CASA)",
                passed = f6,
                detail = when {
                    isFinancial && bank?.casaPct != null -> "CASA ${fmt1(bank.casaPct)}% (ambang ≥50%)"
                    crProxy != null -> "Current Ratio proxy ${fmt2(crProxy)}x"
                    else -> "Menggunakan penyangga FCF"
                }
            )
        )

        // F7: No Excessive Dilution / Disciplined Capital Return
        val payoutProxy = if (dy != null && per != null && per > 0.0) dy * per else null
        val f7 = when {
            payoutProxy != null -> payoutProxy in 10.0..85.0
            dy != null && dy >= 1.5 -> true
            else -> penalty <= 4 && (roe ?: 0.0) >= 8.0
        }
        criteria.add(
            PiotroskiCriterion(
                code = "F7",
                name = "Disiplin Modal & Tanpa Dilusi",
                passed = f7,
                detail = when {
                    payoutProxy != null -> "Estimasi payout dividen ${fmt1(payoutProxy)}%"
                    dy != null -> "Dividend yield ${fmt1(dy)}%"
                    else -> "Retensi ekuitas sehat tanpa penalti dilusi"
                }
            )
        )

        // F8: Improving / Above-Norm Net Profit Margin
        val qNpmCurr = latestQ?.npmPct?.takeIf { it.isFinite() }
        val qNpmPrev = priorQ?.npmPct?.takeIf { it.isFinite() }
        val f8 = when {
            qNpmCurr != null && qNpmPrev != null -> qNpmCurr >= qNpmPrev
            npm != null -> npm >= (if (isFinancial) 15.0 else 8.0)
            else -> false
        }
        criteria.add(
            PiotroskiCriterion(
                code = "F8",
                name = "Margin Laba Membaik (ΔNPM)",
                passed = f8,
                detail = when {
                    qNpmCurr != null && qNpmPrev != null -> "NPM ${fmt1(qNpmCurr)}% vs kuartal lalu ${fmt1(qNpmPrev)}%"
                    npm != null -> "NPM ${fmt1(npm)}%"
                    else -> "Data margin tidak tersedia"
                }
            )
        )

        // F9: Asset Efficiency / Top-Line Revenue Growth
        val revGrowth = latestQ?.revenueGrowthPct?.takeIf { it.isFinite() }
        val f9 = when {
            revGrowth != null -> revGrowth > 0.0
            roe != null && pbv != null -> (roe / pbv) >= (sector.medianRoePct / sector.medianPbv) * 0.85
            else -> false
        }
        criteria.add(
            PiotroskiCriterion(
                code = "F9",
                name = "Efisiensi Aset & Pertumbuhan Pendapatan",
                passed = f9,
                detail = when {
                    revGrowth != null -> "Pertumbuhan pendapatan ${fmtSigned1(revGrowth)}%"
                    roe != null && pbv != null -> "Efisiensi ROE/PBV ${fmt2(roe / pbv)}"
                    else -> "Data efisiensi aset tidak tersedia"
                }
            )
        )

        val fScore = criteria.count { it.passed }.coerceIn(0, 9)
        val fLabel = when {
            fScore >= 7 -> "KUAT ($fScore/9)"
            fScore >= 4 -> "NETRAL ($fScore/9)"
            else -> "LEMAH ($fScore/9)"
        }

        // Altman Z''-Score Proxy (Emerging Markets non-manufacturing/corporate variant):
        // Z'' = 6.56*X1 + 3.26*X2 + 6.72*X3 + 1.05*X4
        // Safe > 2.60, Grey 1.10..2.60, Distress < 1.10
        val altmanZ: Double?
        val altmanZone: AltmanZone
        if (isFinancial || (roe == null && der == null && pbv == null)) {
            altmanZ = null
            altmanZone = AltmanZone.NOT_APPLICABLE
        } else {
            val effDer = (der ?: 0.8).coerceAtLeast(0.05)
            val equityToAssets = 1.0 / (1.0 + effDer)
            val x1 = ((1.0 - effDer / (1.0 + effDer)) * 0.35 - 0.05).coerceIn(-0.4, 0.5)
            val retention = if (payoutProxy != null) (1.0 - (payoutProxy / 100.0).coerceIn(0.0, 1.0)) else 0.60
            val roaDecimal = ((roe ?: 0.0) / 100.0) * equityToAssets
            val x2 = (roaDecimal * retention * 4.0).coerceIn(-0.5, 0.6)
            val x3 = (roaDecimal / 0.78).coerceIn(-0.4, 0.5) // Indonesian corporate tax ~22%
            val mveToLiabilities = if (pbv != null) (pbv / effDer).coerceIn(0.05, 8.0) else (1.0 / effDer).coerceIn(0.05, 6.0)
            val x4 = mveToLiabilities

            val zVal = (6.56 * x1) + (3.26 * x2) + (6.72 * x3) + (1.05 * x4)
            altmanZ = zVal.takeIf { it.isFinite() }
            altmanZone = when {
                altmanZ == null -> AltmanZone.NOT_APPLICABLE
                altmanZ > 2.60 -> AltmanZone.SAFE
                altmanZ >= 1.10 -> AltmanZone.GREY
                else -> AltmanZone.DISTRESS
            }
        }

        val grade = when {
            altmanZone == AltmanZone.DISTRESS || fScore <= 2 || penalty >= 20 -> EarningsQualityGrade.D
            fScore >= 8 && penalty == 0 && (altmanZone == AltmanZone.SAFE || isFinancial) -> EarningsQualityGrade.A_PLUS
            fScore >= 7 && penalty <= 4 && altmanZone != AltmanZone.DISTRESS -> EarningsQualityGrade.A
            fScore >= 5 && penalty <= 10 -> EarningsQualityGrade.B
            fScore >= 3 -> EarningsQualityGrade.C
            else -> EarningsQualityGrade.D
        }

        val note = buildString {
            append("Piotroski F-Score $fScore/9 (${fLabel.substringBefore(" ")})")
            if (altmanZ != null) {
                append(" | Altman Z''-Proxy ${fmt2(altmanZ)} (${altmanZone.labelId})")
            } else if (isFinancial) {
                append(" | Sektor Keuangan (Altman Z N/A, gunakan CAR/NPF/CASA)")
            }
            append(" | Kualitas Laba: ${grade.code}.")
        }

        return InstitutionalQualityReport(
            piotroskiFScore = fScore,
            piotroskiLabel = fLabel,
            piotroskiCriteria = criteria,
            altmanZScoreProxy = altmanZ,
            altmanZone = altmanZone,
            earningsQualityGrade = grade,
            accrualsSpreadPct = accrualsSpreadPct,
            summaryNote = note
        )
    }

    // ========================================================================
    // PILLAR 2 IMPLEMENTATION
    // ========================================================================

    /**
     * Computes Multi-Model Intrinsic Valuation for IDX stocks:
     * - 3-Stage DCF Proxy (High Growth Y1–3, Fade Y4–7, Gordon Terminal)
     * - Ben Graham Number: sqrt(22.5 * EPS * BVPS)
     * - PEG Fair Value (Growth-anchored fair PER)
     * - Sector Median PER & Justified PBV-ROE
     * All prices are snapped to Peraturan II-A BEI tick fractions via `BeiPricing.roundToBeiFraction`.
     */
    fun evaluateIntrinsicValuation(
        price: Double?,
        fundamental: FundamentalDto?,
        sector: IdxIcSector
    ): MultiModelValuationReport {
        val baseDiscountPct = (IDX_SBN_10Y_RATE + IDX_EQUITY_RISK_PREMIUM) * 100.0
        if (price == null || !price.isFinite() || price <= 0.0 || fundamental == null) {
            return MultiModelValuationReport(
                currentPriceIdr = price?.takeIf { it.isFinite() && it > 0.0 },
                dcf3StageValueIdr = null,
                grahamNumberIdr = null,
                pegFairValueIdr = null,
                sectorPerValueIdr = null,
                pbvRoeValueIdr = null,
                blendedIntrinsicValueIdr = null,
                targetLowIdr = null,
                targetHighIdr = null,
                marginOfSafetyPct = null,
                upsidePct = null,
                estimatedGrowthPct = null,
                discountRatePct = baseDiscountPct,
                valuationStatus = "N/A",
                modelBreakdown = emptyList(),
                summaryNote = "Data harga atau fundamental belum lengkap untuk valuasi multi-model."
            )
        }

        val per = fundamental.per?.takeIf { it.isFinite() && it > 0.5 && it < 120.0 }
        val forwardPer = fundamental.forwardPer?.takeIf { it.isFinite() && it > 0.5 && it < 120.0 }
        val pbv = fundamental.pbv?.takeIf { it.isFinite() && it > 0.05 && it < 50.0 }
        val roe = fundamental.roePct?.takeIf { it.isFinite() }
        val der = fundamental.derRatio?.takeIf { it.isFinite() && it >= 0.0 }
        val dy = fundamental.dividendYieldPct?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val fcfYield = fundamental.fcfYieldPct?.takeIf { it.isFinite() }

        val eps = if (per != null) price / per else null
        val bvps = if (pbv != null) price / pbv else null

        // Risk-adjusted discount rate (Ke / WACC proxy for IDX)
        val leverageAdj = when {
            sector == IdxIcSector.FINANCIALS -> 0.0
            der != null && der > 2.0 -> 0.015
            der != null && der < 0.5 -> -0.005
            else -> 0.0
        }
        val discountRate = (IDX_SBN_10Y_RATE + IDX_EQUITY_RISK_PREMIUM + leverageAdj).coerceIn(0.105, 0.155)

        // Estimate sustainable earnings growth rate (%) — allow negative growth for declining companies
        val quarterlyGrowth = fundamental.quarterly.firstOrNull()?.netIncomeGrowthPct?.takeIf { it.isFinite() }
        val impliedForwardGrowth = if (per != null && forwardPer != null && forwardPer > 0.0) {
            ((per / forwardPer) - 1.0) * 100.0
        } else null
        val payoutRatio = if (per != null && dy > 0.0) ((dy * per) / 100.0).coerceIn(0.0, 0.85) else 0.35
        val sustainableGrowth = if (roe != null) {
            if (roe >= 0.0) roe * (1.0 - payoutRatio) else roe
        } else null

        val growthCandidates = listOfNotNull(
            quarterlyGrowth?.coerceIn(-15.0, 25.0),
            impliedForwardGrowth?.coerceIn(-15.0, 25.0),
            sustainableGrowth?.coerceIn(-15.0, 22.0)
        )
        val estimatedGrowthPct = if (growthCandidates.isNotEmpty()) {
            growthCandidates.average().coerceIn(-15.0, 22.0)
        } else {
            (sector.medianRoePct * 0.55).coerceIn(5.0, 15.0)
        }
        val g1 = estimatedGrowthPct / 100.0

        // 1. 3-Stage DCF Proxy (Y1-3 at g1, Y4-7 linear fade to terminal, Y7+ Gordon Terminal)
        val dcf3StageValueIdr = run {
            val baseCfPerShare = when {
                fcfYield != null && fcfYield > 0.5 && sector != IdxIcSector.FINANCIALS -> {
                    val fcfPs = price * (fcfYield / 100.0)
                    if (eps != null && eps > 0.0) (fcfPs * 0.65 + eps * 0.35) else fcfPs
                }
                eps != null && eps > 0.0 -> eps * if (sector == IdxIcSector.FINANCIALS) 0.72 else 0.78
                else -> null
            }
            if (baseCfPerShare != null && baseCfPerShare > 0.0 && discountRate > IDX_TERMINAL_GROWTH) {
                var pv = 0.0
                var cf = baseCfPerShare
                // Stage 1: Years 1..3
                for (yr in 1..3) {
                    cf *= (1.0 + g1)
                    pv += cf / (1.0 + discountRate).pow(yr.toDouble())
                }
                // Stage 2: Years 4..7 linear fade from g1 to IDX_TERMINAL_GROWTH
                for (step in 1..4) {
                    val yr = 3 + step
                    val frac = step / 4.0
                    val gYr = g1 + (IDX_TERMINAL_GROWTH - g1) * frac
                    cf *= (1.0 + gYr)
                    pv += cf / (1.0 + discountRate).pow(yr.toDouble())
                }
                // Stage 3: Terminal Value at Year 7
                val terminalValue = (cf * (1.0 + IDX_TERMINAL_GROWTH)) / (discountRate - IDX_TERMINAL_GROWTH)
                pv += terminalValue / (1.0 + discountRate).pow(7.0)
                BeiPricing.roundToBeiFraction(pv)
            } else null
        }

        // 2. Ben Graham Number: sqrt(22.5 * EPS * BVPS)
        val grahamNumberIdr = if (eps != null && eps > 0.0 && bvps != null && bvps > 0.0) {
            BeiPricing.roundToBeiFraction(sqrt(22.5 * eps * bvps))
        } else null

        // 3. PEG Fair Value (PEG = 1.0 => Fair PER = Growth% + 0.5*DY%, clamped 6x..26x)
        val pegFairValueIdr = if (eps != null && eps > 0.0) {
            val pegFairPer = (estimatedGrowthPct + dy * 0.5).coerceIn(6.0, 26.0)
            BeiPricing.roundToBeiFraction(eps * pegFairPer)
        } else null

        // 4. Sector Median PER Fair Value
        val sectorPerValueIdr = if (eps != null && eps > 0.0) {
            BeiPricing.roundToBeiFraction(eps * sector.medianPer)
        } else null

        // 5. Justified PBV–ROE Fair Value blended with Sector PBV-ROE
        val pbvRoeValueIdr = if (bvps != null && bvps > 0.0 && roe != null && roe > 2.0) {
            val gordonPbv = ((roe / 100.0 - IDX_TERMINAL_GROWTH) / (discountRate - IDX_TERMINAL_GROWTH))
                .coerceIn(0.5, 5.5)
            val relativeSectorPbv = (sector.medianPbv * (roe / sector.medianRoePct.coerceAtLeast(1.0)))
                .coerceIn(0.5, 5.5)
            val fairPbv = (gordonPbv * 0.5 + relativeSectorPbv * 0.5)
            BeiPricing.roundToBeiFraction(bvps * fairPbv)
        } else null

        val rawModels = mutableListOf<Triple<String, Double, Double>>()
        if (dcf3StageValueIdr != null && dcf3StageValueIdr > 0.0) rawModels.add(Triple("3-Stage DCF Proxy", dcf3StageValueIdr, 0.30))
        if (pbvRoeValueIdr != null && pbvRoeValueIdr > 0.0) rawModels.add(Triple("PBV–ROE Justified", pbvRoeValueIdr, 0.25))
        if (sectorPerValueIdr != null && sectorPerValueIdr > 0.0) rawModels.add(Triple("PER Sektoral (${fmt1(sector.medianPer)}x)", sectorPerValueIdr, 0.20))
        if (grahamNumberIdr != null && grahamNumberIdr > 0.0) rawModels.add(Triple("Graham Number", grahamNumberIdr, 0.15))
        if (pegFairValueIdr != null && pegFairValueIdr > 0.0) rawModels.add(Triple("PEG Fair Value", pegFairValueIdr, 0.10))

        if (rawModels.isEmpty()) {
            return MultiModelValuationReport(
                currentPriceIdr = price,
                dcf3StageValueIdr = null,
                grahamNumberIdr = null,
                pegFairValueIdr = null,
                sectorPerValueIdr = null,
                pbvRoeValueIdr = null,
                blendedIntrinsicValueIdr = null,
                targetLowIdr = null,
                targetHighIdr = null,
                marginOfSafetyPct = null,
                upsidePct = null,
                estimatedGrowthPct = estimatedGrowthPct,
                discountRatePct = discountRate * 100.0,
                valuationStatus = "N/A",
                modelBreakdown = emptyList(),
                summaryNote = "EPS/BVPS positif tidak tersedia untuk menghitung valuasi intrinsik."
            )
        }

        val totalWeight = rawModels.sumOf { it.third }.coerceAtLeast(1e-9)
        val breakdown = rawModels.map { (name, value, w) ->
            val normWeight = w / totalWeight
            ValuationModelEstimate(
                modelName = name,
                fairValueIdr = value,
                weight = normWeight,
                upsidePct = ((value - price) / price) * 100.0
            )
        }

        val weightedSum = breakdown.sumOf { it.fairValueIdr * it.weight }
        val clampedBlended = weightedSum.coerceIn(price * 0.30, price * 3.0)
        val blendedRounded = BeiPricing.roundToBeiFraction(clampedBlended)

        val sortedValues = breakdown.map { it.fairValueIdr.coerceIn(price * 0.30, price * 3.0) }.sorted()
        val p25 = percentile(sortedValues, 0.25)
        val p75 = percentile(sortedValues, 0.75)
        val targetLow = BeiPricing.roundToBeiFraction(min(p25, blendedRounded * 0.92), BeiRoundingMode.FLOOR)
        val targetHigh = BeiPricing.roundToBeiFraction(max(p75, blendedRounded * 1.08), BeiRoundingMode.CEIL)

        val mosPct = ((blendedRounded - price) / blendedRounded) * 100.0
        val upsidePct = ((blendedRounded - price) / price) * 100.0
        val status = when {
            mosPct >= 30.0 -> "DEEP_VALUE"
            mosPct >= 15.0 -> "UNDERVALUED"
            mosPct <= -15.0 -> "OVERVALUED"
            else -> "FAIR"
        }

        val summary = "Nilai Wajar Gabungan ${BeiPricing.formatPriceIdr(blendedRounded)} " +
            "(Rentang ${BeiPricing.formatPriceIdr(targetLow)}–${BeiPricing.formatPriceIdr(targetHigh)}), " +
            "MoS ${fmtSigned1(mosPct)}% [$status] berbasis ${breakdown.size} model."

        return MultiModelValuationReport(
            currentPriceIdr = price,
            dcf3StageValueIdr = dcf3StageValueIdr,
            grahamNumberIdr = grahamNumberIdr,
            pegFairValueIdr = pegFairValueIdr,
            sectorPerValueIdr = sectorPerValueIdr,
            pbvRoeValueIdr = pbvRoeValueIdr,
            blendedIntrinsicValueIdr = blendedRounded,
            targetLowIdr = targetLow,
            targetHighIdr = targetHigh,
            marginOfSafetyPct = mosPct,
            upsidePct = upsidePct,
            estimatedGrowthPct = estimatedGrowthPct,
            discountRatePct = discountRate * 100.0,
            valuationStatus = status,
            modelBreakdown = breakdown,
            summaryNote = summary
        )
    }

    // ========================================================================
    // PILLAR 3 IMPLEMENTATION: SMC & WYCKOFF MARKET STRUCTURE
    // ========================================================================

    /**
     * Analyzes OHLCV `RawBar` series for Smart Money Concepts (Swing High/Low, BOS, CHoCH,
     * Fair Value Gaps, Order Blocks) and Wyckoff Market Phase.
     */
    fun analyzeSmartMoneyStructure(
        bars: List<RawBar>,
        pivotLookback: Int = 3
    ): SmcMarketStructureReport {
        val k = pivotLookback.coerceIn(2, 10)
        if (bars.size < (k * 2 + 5)) {
            return SmcMarketStructureReport(
                structureBias = MarketStructureBias.RANGING,
                swingHighs = emptyList(),
                swingLows = emptyList(),
                latestSwingHigh = null,
                latestSwingLow = null,
                recentEvents = emptyList(),
                latestStructureEvent = null,
                activeBullishFvgs = emptyList(),
                activeBearishFvgs = emptyList(),
                latestBullishOrderBlock = null,
                latestBearishOrderBlock = null,
                wyckoffPhase = WyckoffPhase.ACCUMULATION,
                wyckoffConfidencePct = 20,
                wyckoffNote = "Jumlah candle belum mencukupi untuk analisis struktur SMC/Wyckoff.",
                smcSummary = "Minimal diperlukan ${k * 2 + 5} bar harian untuk deteksi SMC."
            )
        }

        val swingHighs = mutableListOf<SwingPoint>()
        val swingLows = mutableListOf<SwingPoint>()

        for (i in k until (bars.size - k)) {
            val h = bars[i].high
            val l = bars[i].low
            var isSwingHigh = true
            var isSwingLow = true
            var strictlyHigher = false
            var strictlyLower = false

            for (j in (i - k)..(i + k)) {
                if (j == i) continue
                if (bars[j].high > h) isSwingHigh = false
                if (bars[j].high < h) strictlyHigher = true
                if (bars[j].low < l) isSwingLow = false
                if (bars[j].low > l) strictlyLower = true
            }
            if (isSwingHigh && strictlyHigher) {
                swingHighs.add(
                    SwingPoint(
                        index = i,
                        timestamp = bars[i].timestamp,
                        price = BeiPricing.roundToBeiFraction(h),
                        isHigh = true
                    )
                )
            }
            if (isSwingLow && strictlyLower) {
                swingLows.add(
                    SwingPoint(
                        index = i,
                        timestamp = bars[i].timestamp,
                        price = BeiPricing.roundToBeiFraction(l),
                        isHigh = false
                    )
                )
            }
        }

        // Detect BOS and CHoCH chronologically using confirmed swings (confirmed at index + k)
        val events = mutableListOf<StructureEvent>()
        var bias = MarketStructureBias.RANGING
        var activeSwingHigh: SwingPoint? = null
        var activeSwingLow: SwingPoint? = null
        var highBroken = false
        var lowBroken = false

        var shPtr = 0
        var slPtr = 0
        for (i in bars.indices) {
            while (shPtr < swingHighs.size && swingHighs[shPtr].index + k <= i) {
                activeSwingHigh = swingHighs[shPtr]
                highBroken = false
                shPtr++
            }
            while (slPtr < swingLows.size && swingLows[slPtr].index + k <= i) {
                activeSwingLow = swingLows[slPtr]
                lowBroken = false
                slPtr++
            }

            val c = bars[i].close
            val sh = activeSwingHigh
            val sl = activeSwingLow
            val breaksHigh = sh != null && !highBroken && c > sh.price
            val breaksLow = sl != null && !lowBroken && c < sl.price

            if (breaksHigh && (!breaksLow || c >= bars[i].open)) {
                val eventType = if (bias == MarketStructureBias.BEARISH) {
                    StructureEventType.CHOCH_BULLISH
                } else {
                    StructureEventType.BOS_BULLISH
                }
                events.add(
                    StructureEvent(
                        type = eventType,
                        index = i,
                        timestamp = bars[i].timestamp,
                        brokenLevel = sh!!.price,
                        closePrice = BeiPricing.roundToBeiFraction(c)
                    )
                )
                bias = MarketStructureBias.BULLISH
                highBroken = true
                if (breaksLow) lowBroken = true
            } else if (breaksLow) {
                val eventType = if (bias == MarketStructureBias.BULLISH) {
                    StructureEventType.CHOCH_BEARISH
                } else {
                    StructureEventType.BOS_BEARISH
                }
                events.add(
                    StructureEvent(
                        type = eventType,
                        index = i,
                        timestamp = bars[i].timestamp,
                        brokenLevel = sl!!.price,
                        closePrice = BeiPricing.roundToBeiFraction(c)
                    )
                )
                bias = MarketStructureBias.BEARISH
                lowBroken = true
                if (breaksHigh) highBroken = true
            }
        }

        // Detect Fair Value Gaps (FVG) with >= 0.25% gap filter
        val bullishFvgs = mutableListOf<FairValueGap>()
        val bearishFvgs = mutableListOf<FairValueGap>()
        for (i in 2 until bars.size) {
            val prev2 = bars[i - 2]
            val curr = bars[i]
            if (curr.low > prev2.high && prev2.high > 0.0) {
                val gapPct = ((curr.low - prev2.high) / prev2.high) * 100.0
                if (gapPct >= 0.25) {
                    val lower = BeiPricing.roundToBeiFraction(prev2.high, BeiRoundingMode.FLOOR)
                    val upper = BeiPricing.roundToBeiFraction(curr.low, BeiRoundingMode.CEIL)
                    var mitigated = false
                    for (j in (i + 1) until bars.size) {
                        if (bars[j].low <= lower) {
                            mitigated = true
                            break
                        }
                    }
                    bullishFvgs.add(
                        FairValueGap(
                            index = i,
                            timestamp = curr.timestamp,
                            isBullish = true,
                            lowerPrice = lower,
                            upperPrice = upper,
                            mitigated = mitigated
                        )
                    )
                }
            } else if (curr.high < prev2.low && prev2.low > 0.0) {
                val gapPct = ((prev2.low - curr.high) / prev2.low) * 100.0
                if (gapPct >= 0.25) {
                    val lower = BeiPricing.roundToBeiFraction(curr.high, BeiRoundingMode.FLOOR)
                    val upper = BeiPricing.roundToBeiFraction(prev2.low, BeiRoundingMode.CEIL)
                    var mitigated = false
                    for (j in (i + 1) until bars.size) {
                        if (bars[j].high >= upper) {
                            mitigated = true
                            break
                        }
                    }
                    bearishFvgs.add(
                        FairValueGap(
                            index = i,
                            timestamp = curr.timestamp,
                            isBullish = false,
                            lowerPrice = lower,
                            upperPrice = upper,
                            mitigated = mitigated
                        )
                    )
                }
            }
        }

        // Detect Order Blocks (last opposing candle before BOS / CHoCH displacement)
        val avgVol20 = bars.takeLast(min(20, bars.size)).map { it.volume.toDouble() }.average().coerceAtLeast(1.0)
        var latestBullOb: OrderBlockZone? = null
        var latestBearOb: OrderBlockZone? = null

        for (ev in events.asReversed()) {
            if (latestBullOb == null && (ev.type == StructureEventType.BOS_BULLISH || ev.type == StructureEventType.CHOCH_BULLISH)) {
                val searchStart = (ev.index - 12).coerceAtLeast(0)
                for (j in (ev.index - 1) downTo searchStart) {
                    if (bars[j].close < bars[j].open) {
                        val obLow = BeiPricing.roundToBeiFraction(bars[j].low, BeiRoundingMode.FLOOR)
                        val obHigh = BeiPricing.roundToBeiFraction(bars[j].high, BeiRoundingMode.CEIL)
                        val mid = BeiPricing.roundToBeiFraction((obLow + obHigh) / 2.0)
                        val mitigated = ((j + 1) until bars.size).any { bars[it].close < obLow }
                        latestBullOb = OrderBlockZone(
                            index = j,
                            timestamp = bars[j].timestamp,
                            isBullish = true,
                            lowPrice = obLow,
                            highPrice = obHigh,
                            midpointPrice = mid,
                            mitigated = mitigated,
                            volumeRatio = bars[j].volume.toDouble() / avgVol20
                        )
                        break
                    }
                }
            }
            if (latestBearOb == null && (ev.type == StructureEventType.BOS_BEARISH || ev.type == StructureEventType.CHOCH_BEARISH)) {
                val searchStart = (ev.index - 12).coerceAtLeast(0)
                for (j in (ev.index - 1) downTo searchStart) {
                    if (bars[j].close > bars[j].open) {
                        val obLow = BeiPricing.roundToBeiFraction(bars[j].low, BeiRoundingMode.FLOOR)
                        val obHigh = BeiPricing.roundToBeiFraction(bars[j].high, BeiRoundingMode.CEIL)
                        val mid = BeiPricing.roundToBeiFraction((obLow + obHigh) / 2.0)
                        val mitigated = ((j + 1) until bars.size).any { bars[it].close > obHigh }
                        latestBearOb = OrderBlockZone(
                            index = j,
                            timestamp = bars[j].timestamp,
                            isBullish = false,
                            lowPrice = obLow,
                            highPrice = obHigh,
                            midpointPrice = mid,
                            mitigated = mitigated,
                            volumeRatio = bars[j].volume.toDouble() / avgVol20
                        )
                        break
                    }
                }
            }
            if (latestBullOb != null && latestBearOb != null) break
        }

        // Wyckoff Phase Classification
        val (wyckoffPhase, wyckoffConf, wyckoffNote) = classifyWyckoffPhase(bars, bias, events.lastOrNull())

        val activeBullFvgs = bullishFvgs.filter { !it.mitigated }.takeLast(3).reversed()
        val activeBearFvgs = bearishFvgs.filter { !it.mitigated }.takeLast(3).reversed()
        val latestEvent = events.lastOrNull()

        val summary = buildString {
            append("${bias.labelId} | Wyckoff: ${wyckoffPhase.labelId} ($wyckoffConf%)")
            if (latestEvent != null) {
                append(" | Event: ${latestEvent.type.labelId} @ ${BeiPricing.formatPriceIdr(latestEvent.brokenLevel)}")
            }
            if (activeBullFvgs.isNotEmpty()) {
                append(" | ${activeBullFvgs.size} Bullish FVG aktif")
            }
            if (activeBearFvgs.isNotEmpty()) {
                append(" | ${activeBearFvgs.size} Bearish FVG aktif")
            }
        }

        return SmcMarketStructureReport(
            structureBias = bias,
            swingHighs = swingHighs.takeLast(5),
            swingLows = swingLows.takeLast(5),
            latestSwingHigh = swingHighs.lastOrNull(),
            latestSwingLow = swingLows.lastOrNull(),
            recentEvents = events.takeLast(5),
            latestStructureEvent = latestEvent,
            activeBullishFvgs = activeBullFvgs,
            activeBearishFvgs = activeBearFvgs,
            latestBullishOrderBlock = latestBullOb,
            latestBearishOrderBlock = latestBearOb,
            wyckoffPhase = wyckoffPhase,
            wyckoffConfidencePct = wyckoffConf,
            wyckoffNote = wyckoffNote,
            smcSummary = summary
        )
    }

    private fun classifyWyckoffPhase(
        bars: List<RawBar>,
        bias: MarketStructureBias,
        latestEvent: StructureEvent?
    ): Triple<WyckoffPhase, Int, String> {
        val closes = bars.map { it.close }
        val n = closes.size
        val lastClose = closes.last()
        val sma20 = closes.takeLast(min(20, n)).average()
        val sma50 = closes.takeLast(min(50, n)).average()
        val sma50Prev = if (n >= 60) closes.subList(n - 60, n - 10).average() else sma50
        val sma200 = closes.takeLast(min(200, n)).average()

        val sma50SlopePct = if (sma50Prev > 0.0) ((sma50 - sma50Prev) / sma50Prev) * 100.0 else 0.0

        val lookback60 = bars.takeLast(min(60, n))
        val high60 = lookback60.maxOf { it.high }
        val low60 = lookback60.minOf { it.low }
        val rangePos = if (high60 > low60) (lastClose - low60) / (high60 - low60) else 0.5

        val recent20 = bars.takeLast(min(20, n))
        var upVol = 0.0
        var downVol = 0.0
        for (b in recent20) {
            if (b.close >= b.open) upVol += b.volume.toDouble() else downVol += b.volume.toDouble()
        }
        val upDownVolRatio = if (downVol > 0.0) upVol / downVol else 1.5

        return when {
            // MARKUP: Clear uptrend above SMA50 & SMA200 with positive slope & bullish structure
            lastClose > sma50 && sma50 >= sma200 * 0.99 && sma50SlopePct > 1.2 && bias == MarketStructureBias.BULLISH -> {
                val conf = (68 + (if (lastClose > sma20) 10 else 0) + (if (upDownVolRatio >= 1.1) 10 else 0)).coerceIn(55, 95)
                Triple(
                    WyckoffPhase.MARKUP,
                    conf,
                    "Tren naik terkonfirmasi (harga > SMA50/SMA200, slope +${fmt1(sma50SlopePct)}%, rasio vol naik/turun ${fmt2(upDownVolRatio)}x)."
                )
            }
            // MARKDOWN: Clear downtrend below SMA50 & SMA200 with negative slope & bearish structure
            lastClose < sma50 && sma50 <= sma200 * 1.01 && sma50SlopePct < -1.2 && bias == MarketStructureBias.BEARISH -> {
                val conf = (68 + (if (lastClose < sma20) 10 else 0) + (if (upDownVolRatio < 0.9) 10 else 0)).coerceIn(55, 95)
                Triple(
                    WyckoffPhase.MARKDOWN,
                    conf,
                    "Tren turun aktif (harga < SMA50/SMA200, slope ${fmt1(sma50SlopePct)}%, rasio vol naik/turun ${fmt2(upDownVolRatio)}x)."
                )
            }
            // DISTRIBUTION: Upper range with flattening/topping momentum or bearish CHoCH / heavy sell volume
            rangePos >= 0.58 && (
                latestEvent?.type == StructureEventType.CHOCH_BEARISH ||
                    upDownVolRatio < 0.95 ||
                    (lastClose < sma20 && lastClose >= sma200 * 0.98)
                ) -> {
                val conf = (60 + (if (latestEvent?.type == StructureEventType.CHOCH_BEARISH) 15 else 0) + (if (upDownVolRatio < 0.9) 10 else 0)).coerceIn(50, 90)
                Triple(
                    WyckoffPhase.DISTRIBUTION,
                    conf,
                    "Posisi di area atas rentang 60H (${fmt1(rangePos * 100.0)}%) dengan tanda distribusi / pelemahan momentum."
                )
            }
            // ACCUMULATION: Lower/mid base with absorption or bullish CHoCH
            rangePos <= 0.55 && (
                latestEvent?.type == StructureEventType.CHOCH_BULLISH ||
                    upDownVolRatio >= 1.0 ||
                    abs(sma50SlopePct) <= 2.5
                ) -> {
                val conf = (58 + (if (latestEvent?.type == StructureEventType.CHOCH_BULLISH) 15 else 0) + (if (upDownVolRatio >= 1.1) 12 else 0)).coerceIn(50, 90)
                Triple(
                    WyckoffPhase.ACCUMULATION,
                    conf,
                    "Fase basis/akumulasi di rentang bawah (${fmt1(rangePos * 100.0)}%) dengan rasio volume beli/jual ${fmt2(upDownVolRatio)}x."
                )
            }
            lastClose >= sma50 -> {
                Triple(
                    WyckoffPhase.MARKUP,
                    60,
                    "Harga bertahan di atas SMA50 dengan kecenderungan markup moderat."
                )
            }
            else -> {
                Triple(
                    WyckoffPhase.MARKDOWN,
                    60,
                    "Harga berada di bawah SMA50 dengan kecenderungan tekanan turun."
                )
            }
        }
    }

    // ========================================================================
    // PILLAR 4 IMPLEMENTATION: HALF-KELLY, SHARPE/SORTINO/CALMAR & VOL CONE
    // ========================================================================

    /**
     * Computes Half-Kelly Position Sizing with BEI lot conversion (100 shares/lot + 0.15% buy fee).
     */
    fun computeHalfKellySizing(
        winRatePct: Double,
        avgWinPct: Double,
        avgLossPct: Double,
        capitalIdr: Double = 100_000_000.0,
        entryPrice: Double? = null,
        stopLoss: Double? = null,
        isFca: Boolean = false,
        maxAllocationPct: Double = 20.0
    ): KellySizingReport {
        val safeWinRate = winRatePct.takeIf { it.isFinite() } ?: 0.0
        val p = (safeWinRate / 100.0).coerceIn(0.0, 1.0)
        val win = avgWinPct.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val loss = abs(avgLossPct).takeIf { it.isFinite() && it > 0.0 } ?: 0.0

        if (win <= 0.0 || loss <= 0.0 || !capitalIdr.isFinite() || capitalIdr <= 0.0) {
            return KellySizingReport(
                winRatePct = p * 100.0,
                avgWinPct = win,
                avgLossPct = loss,
                payoffRatio = 0.0,
                fullKellyPct = 0.0,
                halfKellyPct = 0.0,
                cappedAllocationPct = 0.0,
                recommendedCapitalIdr = 0.0,
                recommendedLots = 0,
                hasPositiveEdge = false,
                sizingNote = "Parameter win rate, rata-rata profit/rugi, atau modal belum valid."
            )
        }

        val payoff = win / loss
        val rawKellyFraction = p - ((1.0 - p) / payoff)
        val hasEdge = rawKellyFraction.isFinite() && rawKellyFraction > 0.0
        val fullKellyPct = if (hasEdge) (rawKellyFraction * 100.0).coerceIn(0.0, 100.0) else 0.0
        val halfKellyPct = fullKellyPct * 0.5
        val cap = (maxAllocationPct.takeIf { it.isFinite() } ?: 20.0).coerceIn(1.0, 100.0)
        val cappedPct = halfKellyPct.coerceIn(0.0, cap)
        val allocatedCapital = capitalIdr * (cappedPct / 100.0)

        val lots = if (hasEdge && entryPrice != null && entryPrice.isFinite() && entryPrice > 0.0) {
            val roundedEntry = BeiPricing.roundToBeiFraction(entryPrice)
            val costPerLot = roundedEntry * BeiPricing.SHARES_PER_LOT * (1.0 + BeiPricing.BUY_FEE_RATE)
            val allocLots = if (costPerLot.isFinite() && costPerLot > 0.0 && allocatedCapital.isFinite()) {
                floor(allocatedCapital / costPerLot).toInt().coerceAtLeast(0)
            } else 0
            if (stopLoss != null && stopLoss.isFinite() && stopLoss > 0.0 && stopLoss < roundedEntry) {
                // Also respect ARB gap risk if FCA/tight board by capping risk at 2% of total capital
                val riskBudgetPct = if (BeiPricing.isArbGapRisk(roundedEntry, stopLoss, isFca)) 1.0 else 2.0
                val slPlan = BeiPricing.calculateLotPlan(
                    capitalIdr = capitalIdr,
                    maxRiskPct = riskBudgetPct,
                    rawEntry = roundedEntry,
                    rawStopLoss = stopLoss,
                    rawTp1 = roundedEntry * (1.0 + win / 100.0),
                    isFca = isFca
                )
                if (slPlan.riskBasedLots > 0) min(allocLots, slPlan.riskBasedLots) else 0
            } else {
                allocLots
            }
        } else 0

        val note = if (!hasEdge) {
            "Ekspektasi negatif (Kelly ≤ 0%): tidak disarankan membuka posisi sebelum edge membaik."
        } else {
            "Half-Kelly ${fmt1(halfKellyPct)}% (Full ${fmt1(fullKellyPct)}%), alokasi efektif ${fmt1(cappedPct)}% " +
                "(${BeiPricing.formatIdr(allocatedCapital)}" +
                (if (lots > 0) ", ±$lots lot BEI" else "") + ")."
        }

        return KellySizingReport(
            winRatePct = p * 100.0,
            avgWinPct = win,
            avgLossPct = loss,
            payoffRatio = payoff,
            fullKellyPct = fullKellyPct,
            halfKellyPct = halfKellyPct,
            cappedAllocationPct = cappedPct,
            recommendedCapitalIdr = allocatedCapital,
            recommendedLots = lots,
            hasPositiveEdge = hasEdge,
            sizingNote = note
        )
    }

    /**
     * Computes annualized return, annualized volatility, max drawdown, and Sharpe, Sortino, and Calmar ratios.
     */
    fun computeRiskAdjustedRatios(
        bars: List<RawBar>,
        riskFreeRateAnnualPct: Double = DEFAULT_IDX_RISK_FREE_PCT
    ): RiskAdjustedRatios {
        if (bars.size < 10) {
            return RiskAdjustedRatios(
                annualizedReturnPct = 0.0,
                annualizedVolatilityPct = 0.0,
                maxDrawdownPct = 0.0,
                sharpeRatio = 0.0,
                sortinoRatio = 0.0,
                calmarRatio = 0.0,
                riskFreeRatePct = riskFreeRateAnnualPct,
                sampleDays = bars.size
            )
        }

        val returns = mutableListOf<Double>()
        for (i in 1 until bars.size) {
            val prev = bars[i - 1].close
            val curr = bars[i].close
            if (prev > 0.0 && curr > 0.0 && prev.isFinite() && curr.isFinite()) {
                returns.add((curr - prev) / prev)
            }
        }
        if (returns.size < 5) {
            return RiskAdjustedRatios(
                annualizedReturnPct = 0.0,
                annualizedVolatilityPct = 0.0,
                maxDrawdownPct = 0.0,
                sharpeRatio = 0.0,
                sortinoRatio = 0.0,
                calmarRatio = 0.0,
                riskFreeRatePct = riskFreeRateAnnualPct,
                sampleDays = returns.size
            )
        }

        val firstClose = bars.first().close
        val lastClose = bars.last().close
        val years = returns.size.toDouble() / TRADING_DAYS_PER_YEAR
        val cagr = if (firstClose > 0.0 && lastClose > 0.0 && years > 0.0) {
            (lastClose / firstClose).pow(1.0 / years) - 1.0
        } else 0.0

        val meanDaily = returns.average()
        val rfDaily = (riskFreeRateAnnualPct / 100.0) / TRADING_DAYS_PER_YEAR
        val excessMean = meanDaily - rfDaily

        val dailyStd = sampleStdDev(returns)
        val annualizedVol = dailyStd * sqrt(TRADING_DAYS_PER_YEAR)

        // Downside deviation relative to daily risk-free target
        val downsideSqMean = returns.map { r ->
            val diff = min(0.0, r - rfDaily)
            diff * diff
        }.average()
        val downsideStd = sqrt(downsideSqMean)

        // Maximum Drawdown from close series
        var peak = bars.first().close
        var maxDd = 0.0
        for (b in bars) {
            if (b.close > peak) peak = b.close
            if (peak > 0.0) {
                val dd = (peak - b.close) / peak
                if (dd > maxDd) maxDd = dd
            }
        }

        val sharpe = if (dailyStd > 1e-12) (excessMean / dailyStd) * sqrt(TRADING_DAYS_PER_YEAR) else 0.0
        val sortino = if (downsideStd > 1e-12) (excessMean / downsideStd) * sqrt(TRADING_DAYS_PER_YEAR) else 0.0
        val calmar = if (maxDd > 1e-6) cagr / maxDd else 0.0

        return RiskAdjustedRatios(
            annualizedReturnPct = (cagr * 100.0).takeIf { it.isFinite() } ?: 0.0,
            annualizedVolatilityPct = (annualizedVol * 100.0).takeIf { it.isFinite() } ?: 0.0,
            maxDrawdownPct = (maxDd * 100.0).takeIf { it.isFinite() } ?: 0.0,
            sharpeRatio = sharpe.takeIf { it.isFinite() } ?: 0.0,
            sortinoRatio = sortino.takeIf { it.isFinite() } ?: 0.0,
            calmarRatio = calmar.takeIf { it.isFinite() } ?: 0.0,
            riskFreeRatePct = riskFreeRateAnnualPct,
            sampleDays = returns.size
        )
    }

    /**
     * Computes annualized Parkinson range volatility (%) over the trailing [window] bars.
     */
    fun computeParkinsonVolatility(bars: List<RawBar>, window: Int): Double? {
        if (window < 2 || bars.size < window) return null
        val slice = bars.takeLast(window)
        var sumSq = 0.0
        for (b in slice) {
            if (b.high <= 0.0 || b.low <= 0.0 || b.high < b.low) return null
            val hl = ln(b.high / b.low)
            sumSq += hl * hl
        }
        val variance = sumSq / (4.0 * window * ln(2.0))
        val annVol = sqrt(max(0.0, variance) * TRADING_DAYS_PER_YEAR) * 100.0
        return annVol.takeIf { it.isFinite() }
    }

    /**
     * Computes annualized Yang-Zhang volatility (%) over the trailing [window] bars
     * (requires at least [window] + 1 bars so overnight open/prevClose returns exist).
     */
    fun computeYangZhangVolatility(bars: List<RawBar>, window: Int): Double? {
        if (window < 2 || bars.size < window + 1) return null
        val start = bars.size - window
        val oReturns = DoubleArray(window)
        val cReturns = DoubleArray(window)
        var rsSum = 0.0

        for (idx in 0 until window) {
            val prev = bars[start + idx - 1]
            val curr = bars[start + idx]
            if (prev.close <= 0.0 || curr.open <= 0.0 || curr.high <= 0.0 || curr.low <= 0.0 || curr.close <= 0.0) {
                return null
            }
            oReturns[idx] = ln(curr.open / prev.close)
            cReturns[idx] = ln(curr.close / curr.open)
            val ho = ln(curr.high / curr.open)
            val hc = ln(curr.high / curr.close)
            val lo = ln(curr.low / curr.open)
            val lc = ln(curr.low / curr.close)
            rsSum += (hc * ho) + (lc * lo)
        }

        val oVar = sampleVariance(oReturns)
        val cVar = sampleVariance(cReturns)
        val rsVar = rsSum / window.toDouble()
        val k = 0.34 / (1.34 + ((window + 1.0) / (window - 1.0)))
        val yzVar = oVar + (k * cVar) + ((1.0 - k) * rsVar)
        val annVol = sqrt(max(0.0, yzVar) * TRADING_DAYS_PER_YEAR) * 100.0
        return annVol.takeIf { it.isFinite() }
    }

    /**
     * Builds the 5D and 20D Yang-Zhang & Parkinson Volatility Cone across the historical bar series.
     */
    fun computeVolatilityCone(bars: List<RawBar>): VolatilityConeReport {
        val cone5d = buildConeWindow(bars, 5)
        val cone20d = buildConeWindow(bars, 20)

        val spread = if (cone5d.currentYangZhangPct != null && cone20d.currentYangZhangPct != null) {
            cone5d.currentYangZhangPct - cone20d.currentYangZhangPct
        } else null

        val refPercentile = cone20d.yzPercentileRankPct ?: cone5d.yzPercentileRankPct
        val regime = when {
            refPercentile == null -> VolatilityRegime.UNKNOWN
            refPercentile < 25.0 -> VolatilityRegime.COMPRESSED
            refPercentile <= 75.0 -> VolatilityRegime.NORMAL
            refPercentile <= 90.0 -> VolatilityRegime.ELEVATED
            else -> VolatilityRegime.EXTREME
        }

        val note = if (cone20d.currentYangZhangPct != null && cone5d.currentYangZhangPct != null) {
            val termDesc = when {
                spread != null && spread > 5.0 -> "lonjakan volatilitas jangka pendek (5D > 20D)"
                spread != null && spread < -5.0 -> "volatilitas jangka pendek mereda (5D < 20D)"
                else -> "struktur volatilitas stabil"
            }
            "YZ 5H ${fmt1(cone5d.currentYangZhangPct)}% vs 20H ${fmt1(cone20d.currentYangZhangPct)}% " +
                "(P${cone20d.yzPercentileRankPct?.roundToInt() ?: 0}) — $termDesc."
        } else {
            "Data bar belum cukup untuk membangun Volatility Cone 5H & 20H."
        }

        return VolatilityConeReport(
            cone5d = cone5d,
            cone20d = cone20d,
            termStructureSpreadPct = spread,
            volatilityRegime = regime,
            coneNote = note
        )
    }

    /**
     * Combines Half-Kelly sizing, Sharpe/Sortino/Calmar ratios, and 5D/20D Volatility Cone.
     * When trade statistics (`winRatePct`/`avgWinPct`/`avgLossPct`) are omitted, derives empirical
     * daily/5D swing edge proxies from the OHLCV series.
     */
    fun computeInstitutionalRisk(
        bars: List<RawBar>,
        capitalIdr: Double = 100_000_000.0,
        entryPrice: Double? = bars.lastOrNull()?.close,
        stopLoss: Double? = null,
        winRatePct: Double? = null,
        avgWinPct: Double? = null,
        avgLossPct: Double? = null,
        riskFreeRateAnnualPct: Double = DEFAULT_IDX_RISK_FREE_PCT,
        isFca: Boolean = false
    ): InstitutionalRiskReport {
        val ratios = computeRiskAdjustedRatios(bars, riskFreeRateAnnualPct)
        val cone = computeVolatilityCone(bars)

        val (effWinRate, effAvgWin, effAvgLoss) = if (
            winRatePct != null && avgWinPct != null && avgLossPct != null
        ) {
            Triple(winRatePct, avgWinPct, avgLossPct)
        } else {
            deriveEmpiricalSwingStats(bars)
        }

        val kelly = computeHalfKellySizing(
            winRatePct = effWinRate,
            avgWinPct = effAvgWin,
            avgLossPct = effAvgLoss,
            capitalIdr = capitalIdr,
            entryPrice = entryPrice,
            stopLoss = stopLoss,
            isFca = isFca
        )

        return InstitutionalRiskReport(
            kellySizing = kelly,
            ratios = ratios,
            volatilityCone = cone
        )
    }

    // ========================================================================
    // PRIVATE MATH & STATISTICAL HELPERS
    // ========================================================================

    private fun buildConeWindow(bars: List<RawBar>, window: Int): VolatilityConeWindow {
        if (bars.size < window + 1) {
            return VolatilityConeWindow(
                windowDays = window,
                currentYangZhangPct = null,
                currentParkinsonPct = computeParkinsonVolatility(bars, window),
                yzMinPct = null,
                yzP25Pct = null,
                yzMedianPct = null,
                yzP75Pct = null,
                yzMaxPct = null,
                yzPercentileRankPct = null,
                parkinsonMedianPct = null,
                parkinsonPercentileRankPct = null
            )
        }

        val yzHistory = mutableListOf<Double>()
        val pkHistory = mutableListOf<Double>()
        for (endIdx in (window + 1)..bars.size) {
            val sub = bars.subList(endIdx - window - 1, endIdx)
            computeYangZhangVolatility(sub, window)?.let { yzHistory.add(it) }
            computeParkinsonVolatility(sub, window)?.let { pkHistory.add(it) }
        }

        val currentYz = yzHistory.lastOrNull()
        val currentPk = pkHistory.lastOrNull()
        val sortedYz = yzHistory.sorted()
        val sortedPk = pkHistory.sorted()

        return VolatilityConeWindow(
            windowDays = window,
            currentYangZhangPct = currentYz,
            currentParkinsonPct = currentPk,
            yzMinPct = sortedYz.firstOrNull(),
            yzP25Pct = if (sortedYz.isNotEmpty()) percentile(sortedYz, 0.25) else null,
            yzMedianPct = if (sortedYz.isNotEmpty()) percentile(sortedYz, 0.50) else null,
            yzP75Pct = if (sortedYz.isNotEmpty()) percentile(sortedYz, 0.75) else null,
            yzMaxPct = sortedYz.lastOrNull(),
            yzPercentileRankPct = if (currentYz != null && sortedYz.isNotEmpty()) percentileRank(sortedYz, currentYz) else null,
            parkinsonMedianPct = if (sortedPk.isNotEmpty()) percentile(sortedPk, 0.50) else null,
            parkinsonPercentileRankPct = if (currentPk != null && sortedPk.isNotEmpty()) percentileRank(sortedPk, currentPk) else null
        )
    }

    private fun deriveEmpiricalSwingStats(bars: List<RawBar>): Triple<Double, Double, Double> {
        if (bars.size < 10) return Triple(0.0, 0.0, 0.0)
        val horizon = if (bars.size >= 30) 5 else 1
        val wins = mutableListOf<Double>()
        val losses = mutableListOf<Double>()
        for (i in horizon until bars.size) {
            val prev = bars[i - horizon].close
            val curr = bars[i].close
            if (prev > 0.0 && curr > 0.0) {
                val netRetPct = (((curr * (1.0 - BeiPricing.SELL_FEE_RATE)) /
                    (prev * (1.0 + BeiPricing.BUY_FEE_RATE))) - 1.0) * 100.0
                if (netRetPct > 0.0) wins.add(netRetPct) else if (netRetPct < 0.0) losses.add(abs(netRetPct))
            }
        }
        val total = wins.size + losses.size
        if (total == 0 || wins.isEmpty() || losses.isEmpty()) return Triple(0.0, 0.0, 0.0)
        val winRate = (wins.size.toDouble() / total.toDouble()) * 100.0
        return Triple(winRate, wins.average(), losses.average())
    }

    private fun sampleVariance(values: DoubleArray): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        var sumSq = 0.0
        for (v in values) {
            val d = v - mean
            sumSq += d * d
        }
        return sumSq / (values.size - 1).toDouble()
    }

    private fun sampleStdDev(values: List<Double>): Double {
        if (values.size < 2) return 0.0
        val mean = values.average()
        var sumSq = 0.0
        for (v in values) {
            val d = v - mean
            sumSq += d * d
        }
        return sqrt(sumSq / (values.size - 1).toDouble())
    }

    private fun percentile(sorted: List<Double>, p: Double): Double {
        if (sorted.isEmpty()) return 0.0
        if (sorted.size == 1) return sorted[0]
        val clamped = p.coerceIn(0.0, 1.0)
        val idx = clamped * (sorted.size - 1)
        val lo = floor(idx).toInt()
        val hi = min(lo + 1, sorted.size - 1)
        val frac = idx - lo
        return sorted[lo] + (sorted[hi] - sorted[lo]) * frac
    }

    private fun percentileRank(sorted: List<Double>, value: Double): Double {
        if (sorted.isEmpty()) return 0.0
        val leCount = sorted.count { it <= value }
        return (leCount.toDouble() / sorted.size.toDouble()) * 100.0
    }

    private fun fmt1(value: Double): String = String.format(Locale.US, "%.1f", value)
    private fun fmt2(value: Double): String = String.format(Locale.US, "%.2f", value)
    private fun fmtSigned1(value: Double): String {
        val prefix = if (value > 0.0) "+" else ""
        return String.format(Locale.US, "%s%.1f", prefix, value)
    }
}
