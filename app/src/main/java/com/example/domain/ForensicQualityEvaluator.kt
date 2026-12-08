package com.example.domain

import androidx.compose.runtime.Immutable
import com.example.data.remote.ForensicFundamentalDto
import com.example.data.remote.FundamentalDto
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ForensicMetricStatus(val labelId: String) {
    HEALTHY("Sehat"),
    NEUTRAL("Wajar"),
    WARNING("Waspada"),
    NOT_AVAILABLE("N/A")
}

enum class ForensicGrade {
    A,
    B,
    C,
    D,
    UNAVAILABLE
}

@Immutable
data class ForensicPillarCheck(
    val key: String,
    val label: String,
    val valueDisplay: String,
    val status: ForensicMetricStatus,
    val note: String
)

@Immutable
data class ForensicQualityReport(
    val ticker: String,
    val sector: String?,
    val isFinancialSector: Boolean,
    val dataStatus: DataAvailabilityStatus,
    val availableMetricsCount: Int,
    val totalMetricsCount: Int,
    val grade: ForensicGrade,
    val scorePct: Int?,
    val checks: List<ForensicPillarCheck>,
    val redFlags: List<String>,
    val positives: List<String>,
    val per: Double? = null,
    val pbv: Double? = null,
    val sectorMedianPer: Double? = null,
    val sectorMedianPbv: Double? = null,
    val relativePerDiscountPct: Double? = null,
    val relativePbvDiscountPct: Double? = null,
    val completenessLabel: String,
    val explanation: String
)

/**
 * Pure-JVM Forensic Fundamental Quality Evaluator implementing Master Plan Section 3.1 & 4.2.
 * - Explicit financial-sector path (Bank/Asuransi/Multifinance/Sekuritas): ROE, PBV vs median, NPM
 *   (and optional NPL/CAR/NIM when present), strictly exempt from DER/FCF/OCF-NI/Interest Coverage.
 * - Non-bank 5 pillars: OCF/Net Income, FCF, Payout Sustainability, Debt Service, Relative Valuation.
 * - Null metrics are explicitly labeled "N/A" and NEVER penalized as red flags.
 */
object ForensicQualityEvaluator {

    const val NON_BANK_TOTAL_METRICS = 5
    const val FINANCIAL_CORE_METRICS = 3
    const val MIN_COMPLETE_METRICS = 3

    private val FINANCIAL_KEYWORDS = listOf(
        "financial",
        "keuangan",
        "bank",
        "insurance",
        "asuransi",
        "financing",
        "multifinance",
        "multi finance",
        "sekuritas",
        "securities",
        "investment service",
        "holding finance",
        "capital market"
    )

    fun isFinancialSector(
        sector: String?,
        industry: String? = null,
        explicitFlag: Boolean? = null
    ): Boolean {
        if (explicitFlag != null) return explicitFlag
        val combined = listOfNotNull(sector, industry)
            .joinToString(" ")
            .trim()
            .lowercase(Locale.US)
        if (combined.isEmpty()) return false
        return FINANCIAL_KEYWORDS.any { combined.contains(it) }
    }

    fun evaluate(
        ticker: String,
        forensicDto: ForensicFundamentalDto?,
        fundamentalDto: FundamentalDto? = null,
        sectorFallback: String? = null,
        industryFallback: String? = null
    ): ForensicQualityReport {
        val cleanTicker = ticker.trim().uppercase(Locale.US).removeSuffix(".JK")
        val resolvedSector = forensicDto?.sector?.takeIf { it.isNotBlank() }
            ?: sectorFallback?.takeIf { it.isNotBlank() }
        val financial = isFinancialSector(
            sector = resolvedSector,
            industry = industryFallback,
            explicitFlag = forensicDto?.isFinancialSector
        )

        val per = forensicDto?.per?.takeIf { it.isFinite() }
            ?: fundamentalDto?.per?.takeIf { it.isFinite() }
        val pbv = forensicDto?.pbv?.takeIf { it.isFinite() }
            ?: fundamentalDto?.pbv?.takeIf { it.isFinite() }
        val medPer = forensicDto?.sectorMedianPer?.takeIf { it.isFinite() && it > 0.0 }
        val medPbv = forensicDto?.sectorMedianPbv?.takeIf { it.isFinite() && it > 0.0 }
        val relPerDisc = forensicDto?.relativePerDiscountPct?.takeIf { it.isFinite() }
            ?: if (per != null && per > 0.0 && medPer != null) ((per - medPer) / medPer) * 100.0 else null
        val relPbvDisc = forensicDto?.relativePbvDiscountPct?.takeIf { it.isFinite() }
            ?: if (pbv != null && pbv > 0.0 && medPbv != null) ((pbv - medPbv) / medPbv) * 100.0 else null

        if (forensicDto == null && fundamentalDto == null) {
            return unavailableReport(cleanTicker, resolvedSector, financial)
        }

        return if (financial) {
            evaluateFinancialSector(
                ticker = cleanTicker,
                sector = resolvedSector,
                forensicDto = forensicDto,
                fundamentalDto = fundamentalDto,
                per = per,
                pbv = pbv,
                medPer = medPer,
                medPbv = medPbv,
                relPerDisc = relPerDisc,
                relPbvDisc = relPbvDisc
            )
        } else {
            evaluateNonBankSector(
                ticker = cleanTicker,
                sector = resolvedSector,
                forensicDto = forensicDto,
                fundamentalDto = fundamentalDto,
                per = per,
                pbv = pbv,
                medPer = medPer,
                medPbv = medPbv,
                relPerDisc = relPerDisc,
                relPbvDisc = relPbvDisc
            )
        }
    }

    private fun evaluateFinancialSector(
        ticker: String,
        sector: String?,
        forensicDto: ForensicFundamentalDto?,
        fundamentalDto: FundamentalDto?,
        per: Double?,
        pbv: Double?,
        medPer: Double?,
        medPbv: Double?,
        relPerDisc: Double?,
        relPbvDisc: Double?
    ): ForensicQualityReport {
        val checks = mutableListOf<ForensicPillarCheck>()
        val redFlags = mutableListOf<String>()
        val positives = mutableListOf<String>()

        val roePct = forensicDto?.roePct?.takeIf { it.isFinite() }
            ?: fundamentalDto?.roePct?.takeIf { it.isFinite() }
        val npmPct = forensicDto?.npmPct?.takeIf { it.isFinite() }
            ?: fundamentalDto?.npmPct?.takeIf { it.isFinite() }

        // Pillar 1 (Financial): ROE
        if (roePct != null) {
            val status = when {
                roePct >= 12.0 -> {
                    positives += "ROE sektor keuangan kuat (${fmtPct(roePct)})"
                    ForensicMetricStatus.HEALTHY
                }
                roePct < 6.0 -> {
                    redFlags += "Profitabilitas keuangan lemah (ROE ${fmtPct(roePct)} < 6%)"
                    ForensicMetricStatus.WARNING
                }
                else -> ForensicMetricStatus.NEUTRAL
            }
            checks += ForensicPillarCheck(
                key = "ROE",
                label = "ROE (Profitabilitas)",
                valueDisplay = fmtPct(roePct),
                status = status,
                note = when (status) {
                    ForensicMetricStatus.HEALTHY -> "Di atas standar sehat bank/keuangan (>= 12%)"
                    ForensicMetricStatus.WARNING -> "Di bawah 6% — efisiensi modal rendah"
                    else -> "Profitabilitas berada di rentang moderat (6%–12%)"
                }
            )
        } else {
            checks += notAvailableCheck("ROE", "ROE (Profitabilitas)", "Data ROE belum tersedia (tidak dipenalti)")
        }

        // Pillar 2 (Financial): PBV vs Median Sektor Keuangan
        val pbvRatio = if (pbv != null && pbv > 0.0 && medPbv != null) pbv / medPbv else null
        if (pbvRatio != null) {
            val status = when {
                pbvRatio <= 0.85 -> {
                    positives += "PBV diskon dibanding median sektor keuangan (${fmtRatio(pbv!!)} vs ${fmtRatio(medPbv!!)})"
                    ForensicMetricStatus.HEALTHY
                }
                pbvRatio > 1.50 -> {
                    redFlags += "Valuasi PBV premium > 1,50x median sektor keuangan (${fmtRatio(pbv!!)} vs ${fmtRatio(medPbv!!)})"
                    ForensicMetricStatus.WARNING
                }
                else -> ForensicMetricStatus.NEUTRAL
            }
            checks += ForensicPillarCheck(
                key = "PBV_VS_SECTOR",
                label = "PBV vs Median Sektor",
                valueDisplay = "${fmtRatio(pbv!!)} / ${fmtRatio(medPbv!!)}",
                status = status,
                note = when (status) {
                    ForensicMetricStatus.HEALTHY -> "Diskon <= 0,85x median sektor keuangan"
                    ForensicMetricStatus.WARNING -> "Premium > 1,50x median sektor keuangan"
                    else -> "Valuasi relatif wajar terhadap sektor keuangan"
                }
            )
        } else if (pbv != null && pbv > 0.0) {
            checks += ForensicPillarCheck(
                key = "PBV_VS_SECTOR",
                label = "PBV vs Median Sektor",
                valueDisplay = fmtRatio(pbv),
                status = ForensicMetricStatus.NEUTRAL,
                note = "Median PBV sektor belum tersedia; nilai PBV absolut ditampilkan"
            )
        } else {
            checks += notAvailableCheck("PBV_VS_SECTOR", "PBV vs Median Sektor", "Data PBV belum tersedia (tidak dipenalti)")
        }

        // Pillar 3 (Financial): NPM
        if (npmPct != null) {
            val status = when {
                npmPct >= 15.0 -> {
                    positives += "Net Profit Margin solid (${fmtPct(npmPct)})"
                    ForensicMetricStatus.HEALTHY
                }
                npmPct < 5.0 -> {
                    redFlags += "Margin laba bersih sangat tipis (NPM ${fmtPct(npmPct)} < 5%)"
                    ForensicMetricStatus.WARNING
                }
                else -> ForensicMetricStatus.NEUTRAL
            }
            checks += ForensicPillarCheck(
                key = "NPM",
                label = "Net Profit Margin (NPM)",
                valueDisplay = fmtPct(npmPct),
                status = status,
                note = when (status) {
                    ForensicMetricStatus.HEALTHY -> "Margin bersih kuat (>= 15%)"
                    ForensicMetricStatus.WARNING -> "Margin bersih tipis (< 5%)"
                    else -> "Margin bersih wajar (5%–15%)"
                }
            )
        } else {
            checks += notAvailableCheck("NPM", "Net Profit Margin (NPM)", "Data NPM belum tersedia (tidak dipenalti)")
        }

        // Optional bank ratios (never penalized when null)
        val bankRatios = fundamentalDto?.bankRatios
        val npf = bankRatios?.npfGrossPct?.takeIf { it.isFinite() }
        if (npf != null) {
            val status = when {
                npf < 3.0 -> {
                    positives += "NPL/NPF gross sehat (${fmtPct(npf)} < 3%)"
                    ForensicMetricStatus.HEALTHY
                }
                npf >= 5.0 -> {
                    redFlags += "Kualitas aset memburuk (NPL/NPF ${fmtPct(npf)} >= 5%)"
                    ForensicMetricStatus.WARNING
                }
                else -> ForensicMetricStatus.NEUTRAL
            }
            checks += ForensicPillarCheck(
                key = "NPL",
                label = "NPL / NPF Gross",
                valueDisplay = fmtPct(npf),
                status = status,
                note = if (status == ForensicMetricStatus.HEALTHY) "Kualitas kredit sehat (< 3%)" else "Pantau rasio kredit bermasalah"
            )
        }
        val car = bankRatios?.carPct?.takeIf { it.isFinite() }
        if (car != null) {
            val status = when {
                car >= 15.0 -> {
                    positives += "Permodalan CAR kuat (${fmtPct(car)} >= 15%)"
                    ForensicMetricStatus.HEALTHY
                }
                car < 12.0 -> {
                    redFlags += "Rasio kecukupan modal CAR ketat (${fmtPct(car)} < 12%)"
                    ForensicMetricStatus.WARNING
                }
                else -> ForensicMetricStatus.NEUTRAL
            }
            checks += ForensicPillarCheck(
                key = "CAR",
                label = "CAR (Kecukupan Modal)",
                valueDisplay = fmtPct(car),
                status = status,
                note = if (status == ForensicMetricStatus.HEALTHY) "Bantalan modal di atas 15%" else "Pantau rasio CAR bank"
            )
        }

        val availableCore = checks.take(FINANCIAL_CORE_METRICS).count { it.status != ForensicMetricStatus.NOT_AVAILABLE }
        val totalMetrics = checks.size.coerceAtLeast(FINANCIAL_CORE_METRICS)
        val availableTotal = checks.count { it.status != ForensicMetricStatus.NOT_AVAILABLE }

        val dataStatus = when {
            availableTotal == 0 -> DataAvailabilityStatus.UNAVAILABLE
            availableCore >= FINANCIAL_CORE_METRICS || availableTotal >= MIN_COMPLETE_METRICS -> DataAvailabilityStatus.COMPLETE
            else -> DataAvailabilityStatus.PARTIAL
        }

        return finalizeReport(
            ticker = ticker,
            sector = sector,
            isFinancialSector = true,
            dataStatus = dataStatus,
            availableMetricsCount = availableTotal,
            totalMetricsCount = totalMetrics,
            checks = checks,
            redFlags = redFlags,
            positives = positives,
            per = per,
            pbv = pbv,
            sectorMedianPer = medPer,
            sectorMedianPbv = medPbv,
            relativePerDiscountPct = relPerDisc,
            relativePbvDiscountPct = relPbvDisc
        )
    }

    private fun evaluateNonBankSector(
        ticker: String,
        sector: String?,
        forensicDto: ForensicFundamentalDto?,
        fundamentalDto: FundamentalDto?,
        per: Double?,
        pbv: Double?,
        medPer: Double?,
        medPbv: Double?,
        relPerDisc: Double?,
        relPbvDisc: Double?
    ): ForensicQualityReport {
        val checks = mutableListOf<ForensicPillarCheck>()
        val redFlags = mutableListOf<String>()
        val positives = mutableListOf<String>()

        // Pillar 1: OCF / Net Income
        val ocf = forensicDto?.operatingCashflowIdr?.takeIf { it.isFinite() }
        val netIncome = forensicDto?.netIncomeTtmIdr?.takeIf { it.isFinite() }
        val ocfNiRatio = forensicDto?.ocfToNetIncomeRatio?.takeIf { it.isFinite() }
            ?: if (ocf != null && netIncome != null && abs(netIncome) > 1.0) ocf / netIncome else null

        if (ocf != null && netIncome != null && ocf < 0.0 && netIncome > 0.0) {
            redFlags += "Arus kas operasi negatif (OCF < 0) saat laba bersih positif — kualitas laba patut diwaspadai"
            checks += ForensicPillarCheck(
                key = "OCF_NI",
                label = "Kualitas Laba (OCF/NI)",
                valueDisplay = ocfNiRatio?.let { fmtRatio(it) } ?: "< 0x",
                status = ForensicMetricStatus.WARNING,
                note = "OCF negatif padahal laba akuntansi positif"
            )
        } else if (ocfNiRatio != null) {
            val status = when {
                ocfNiRatio >= 0.85 -> {
                    positives += "Kualitas laba solid (OCF/Net Income ${fmtRatio(ocfNiRatio)})"
                    ForensicMetricStatus.HEALTHY
                }
                ocfNiRatio < 0.50 -> {
                    redFlags += "Konversi laba ke kas lemah (OCF/Net Income ${fmtRatio(ocfNiRatio)} < 0,50x)"
                    ForensicMetricStatus.WARNING
                }
                else -> ForensicMetricStatus.NEUTRAL
            }
            checks += ForensicPillarCheck(
                key = "OCF_NI",
                label = "Kualitas Laba (OCF/NI)",
                valueDisplay = fmtRatio(ocfNiRatio),
                status = status,
                note = when (status) {
                    ForensicMetricStatus.HEALTHY -> "Laba didukung kas operasional kuat (>= 0,85x)"
                    ForensicMetricStatus.WARNING -> "Konversi laba ke arus kas operasi rendah (< 0,50x)"
                    else -> "Konversi kas operasional moderat (0,50x–0,85x)"
                }
            )
        } else {
            checks += notAvailableCheck("OCF_NI", "Kualitas Laba (OCF/NI)", "Data OCF/Net Income tidak tersedia (tidak dipenalti)")
        }

        // Pillar 2: Free Cash Flow (FCF)
        val fcf = forensicDto?.freeCashflowIdr?.takeIf { it.isFinite() }
        val fcfYieldPct = fundamentalDto?.fcfYieldPct?.takeIf { it.isFinite() }
        if (fcf != null || fcfYieldPct != null) {
            val status = when {
                fcfYieldPct != null && fcfYieldPct < -5.0 -> {
                    redFlags += "Free Cash Flow sangat negatif (FCF Yield ${fmtPct(fcfYieldPct)} < -5%)"
                    ForensicMetricStatus.WARNING
                }
                fcf != null && fcf > 0.0 -> {
                    positives += "Arus kas bebas (FCF) positif"
                    ForensicMetricStatus.HEALTHY
                }
                fcfYieldPct != null && fcfYieldPct > 0.0 -> {
                    positives += "FCF Yield positif (${fmtPct(fcfYieldPct)})"
                    ForensicMetricStatus.HEALTHY
                }
                else -> ForensicMetricStatus.NEUTRAL
            }
            val display = when {
                fcfYieldPct != null -> "Yield ${fmtPct(fcfYieldPct)}"
                fcf != null -> formatCompactIdr(fcf)
                else -> "N/A"
            }
            checks += ForensicPillarCheck(
                key = "FCF",
                label = "Free Cash Flow (FCF)",
                valueDisplay = display,
                status = status,
                note = when (status) {
                    ForensicMetricStatus.HEALTHY -> "Arus kas bebas positif setelah belanja modal"
                    ForensicMetricStatus.WARNING -> "FCF Yield di bawah -5% — tekanan kas tinggi"
                    else -> "FCF negatif pada periode terakhir; pantau belanja modal"
                }
            )
        } else {
            checks += notAvailableCheck("FCF", "Free Cash Flow (FCF)", "Data FCF belum tersedia (tidak dipenalti)")
        }

        // Pillar 3: Payout Sustainability
        val payoutPct = forensicDto?.payoutRatioPct?.takeIf { it.isFinite() }
        val divToFcfPct = forensicDto?.dividendToFcfPct?.takeIf { it.isFinite() }
        if (payoutPct != null) {
            val status = when {
                payoutPct > 100.0 -> {
                    redFlags += "Rasio dividen melebihi laba (Payout ${fmtPct(payoutPct)} > 100%) — rawan dividend trap"
                    ForensicMetricStatus.WARNING
                }
                payoutPct in 0.0..80.0 && (divToFcfPct == null || divToFcfPct <= 100.0) -> {
                    positives += "Payout dividen berkelanjutan (${fmtPct(payoutPct)})"
                    ForensicMetricStatus.HEALTHY
                }
                else -> ForensicMetricStatus.NEUTRAL
            }
            checks += ForensicPillarCheck(
                key = "PAYOUT",
                label = "Keberlanjutan Dividen",
                valueDisplay = fmtPct(payoutPct),
                status = status,
                note = when (status) {
                    ForensicMetricStatus.HEALTHY -> "Payout <= 80% dan tertutup arus kas"
                    ForensicMetricStatus.WARNING -> "Payout > 100% — dividen melampaui laba bersih"
                    else -> "Payout tinggi (80%–100%); pantau kapasitas kas"
                }
            )
        } else {
            checks += notAvailableCheck("PAYOUT", "Keberlanjutan Dividen", "Data payout ratio belum tersedia (tidak dipenalti)")
        }

        // Pillar 4: Debt Service (Interest Coverage & Net Debt / EBITDA)
        val ebit = forensicDto?.ebitIdr?.takeIf { it.isFinite() }
        val interestExp = forensicDto?.interestExpenseIdr?.takeIf { it.isFinite() }
        val icr = forensicDto?.interestCoverageRatio?.takeIf { it.isFinite() }
            ?: if (ebit != null && interestExp != null && abs(interestExp) > 1.0) ebit / abs(interestExp) else null
        val netDebtEbitda = forensicDto?.netDebtToEbitda?.takeIf { it.isFinite() }

        if (icr != null || netDebtEbitda != null) {
            val icrDanger = icr != null && icr < 1.5
            val debtDanger = netDebtEbitda != null && netDebtEbitda > 5.0
            val healthy = (icr == null || icr >= 3.0) && (netDebtEbitda == null || netDebtEbitda <= 3.5)
            val status = when {
                icrDanger || debtDanger -> {
                    if (icrDanger) {
                        redFlags += "Kemampuan bayar bunga lemah (Interest Coverage ${fmtRatio(icr!!)} < 1,5x)"
                    }
                    if (debtDanger) {
                        redFlags += "Beban utang tinggi (Net Debt/EBITDA ${fmtRatio(netDebtEbitda!!)} > 5,0x)"
                    }
                    ForensicMetricStatus.WARNING
                }
                healthy -> {
                    positives += "Kapasitas bayar utang sehat"
                    ForensicMetricStatus.HEALTHY
                }
                else -> ForensicMetricStatus.NEUTRAL
            }
            val display = buildList {
                if (icr != null) add("ICR ${fmtRatio(icr)}")
                if (netDebtEbitda != null) add("ND/EB ${fmtRatio(netDebtEbitda)}")
            }.joinToString(" • ")
            checks += ForensicPillarCheck(
                key = "DEBT_SERVICE",
                label = "Ketahanan Utang",
                valueDisplay = display,
                status = status,
                note = when (status) {
                    ForensicMetricStatus.HEALTHY -> "Interest Coverage >= 3x & Net Debt/EBITDA <= 3,5x"
                    ForensicMetricStatus.WARNING -> "Beban bunga/utang melewati ambang risiko"
                    else -> "Struktur utang moderat"
                }
            )
        } else {
            checks += notAvailableCheck("DEBT_SERVICE", "Ketahanan Utang", "Data beban bunga/EBITDA tidak tersedia (tidak dipenalti)")
        }

        // Pillar 5: Relative Valuation vs Sector Median
        val perRatio = if (per != null && per > 0.0 && medPer != null) per / medPer else null
        val pbvRatio = if (pbv != null && pbv > 0.0 && medPbv != null) pbv / medPbv else null
        if (perRatio != null || pbvRatio != null) {
            val isPremium = (perRatio != null && perRatio > 1.50) || (pbvRatio != null && pbvRatio > 1.50)
            val isDiscount = (perRatio != null && perRatio <= 0.85) || (pbvRatio != null && pbvRatio <= 0.85)
            val status = when {
                isPremium -> {
                    redFlags += "Valuasi relatif mahal (> 1,50x median sektor)"
                    ForensicMetricStatus.WARNING
                }
                isDiscount -> {
                    positives += "Valuasi diskon terhadap median sektor (<= 0,85x)"
                    ForensicMetricStatus.HEALTHY
                }
                else -> ForensicMetricStatus.NEUTRAL
            }
            val display = buildList {
                if (per != null && medPer != null) add("PER ${fmtRatio(per)} vs ${fmtRatio(medPer)}")
                if (pbv != null && medPbv != null) add("PBV ${fmtRatio(pbv)} vs ${fmtRatio(medPbv)}")
            }.joinToString(" • ")
            checks += ForensicPillarCheck(
                key = "RELATIVE_VALUATION",
                label = "Valuasi Relatif Sektor",
                valueDisplay = display,
                status = status,
                note = when (status) {
                    ForensicMetricStatus.HEALTHY -> "Diskon <= 0,85x median sektor"
                    ForensicMetricStatus.WARNING -> "Premium > 1,50x median sektor"
                    else -> "Valuasi sejalan dengan median sektor"
                }
            )
        } else {
            checks += notAvailableCheck(
                "RELATIVE_VALUATION",
                "Valuasi Relatif Sektor",
                "Median valuasi sektor belum tersedia (tidak dipenalti)"
            )
        }

        val availableCount = checks.count { it.status != ForensicMetricStatus.NOT_AVAILABLE }
        val dataStatus = when {
            availableCount >= MIN_COMPLETE_METRICS -> DataAvailabilityStatus.COMPLETE
            availableCount in 1 until MIN_COMPLETE_METRICS -> DataAvailabilityStatus.PARTIAL
            else -> DataAvailabilityStatus.UNAVAILABLE
        }

        return finalizeReport(
            ticker = ticker,
            sector = sector,
            isFinancialSector = false,
            dataStatus = dataStatus,
            availableMetricsCount = availableCount,
            totalMetricsCount = NON_BANK_TOTAL_METRICS,
            checks = checks,
            redFlags = redFlags,
            positives = positives,
            per = per,
            pbv = pbv,
            sectorMedianPer = medPer,
            sectorMedianPbv = medPbv,
            relativePerDiscountPct = relPerDisc,
            relativePbvDiscountPct = relPbvDisc
        )
    }

    private fun finalizeReport(
        ticker: String,
        sector: String?,
        isFinancialSector: Boolean,
        dataStatus: DataAvailabilityStatus,
        availableMetricsCount: Int,
        totalMetricsCount: Int,
        checks: List<ForensicPillarCheck>,
        redFlags: List<String>,
        positives: List<String>,
        per: Double?,
        pbv: Double?,
        sectorMedianPer: Double?,
        sectorMedianPbv: Double?,
        relativePerDiscountPct: Double?,
        relativePbvDiscountPct: Double?
    ): ForensicQualityReport {
        if (dataStatus == DataAvailabilityStatus.UNAVAILABLE) {
            return unavailableReport(ticker, sector, isFinancialSector, checks)
        }

        val scoredChecks = checks.filter { it.status != ForensicMetricStatus.NOT_AVAILABLE }
        val rawAvg = scoredChecks.map { check ->
            when (check.status) {
                ForensicMetricStatus.HEALTHY -> 100.0
                ForensicMetricStatus.NEUTRAL -> 65.0
                ForensicMetricStatus.WARNING -> 20.0
                ForensicMetricStatus.NOT_AVAILABLE -> 0.0
            }
        }.average()

        val scorePct = rawAvg.roundToInt().coerceIn(0, 100)
        val grade = when {
            scorePct >= 80 && redFlags.isEmpty() -> ForensicGrade.A
            scorePct >= 65 && redFlags.size <= 1 -> ForensicGrade.B
            scorePct >= 45 && redFlags.size <= 2 -> ForensicGrade.C
            else -> ForensicGrade.D
        }

        val completenessLabel = "$availableMetricsCount/$totalMetricsCount metrik tersedia"
        val sectorTag = if (isFinancialSector) "sektor keuangan" else "non-bank"
        val explanation = when {
            redFlags.size >= 2 ->
                "Waspada kualitas fundamental $ticker ($sectorTag, Grade ${grade.name}): ditemukan ${redFlags.size} red flag termasuk ${redFlags.first()}."
            redFlags.size == 1 ->
                "Fundamental $ticker ($sectorTag, Grade ${grade.name}) punya 1 catatan risiko: ${redFlags.first()}."
            grade == ForensicGrade.A ->
                "Kualitas fundamental $ticker ($sectorTag, Grade A) tergolong sehat berdasarkan $completenessLabel tanpa red flag."
            else ->
                "Kualitas fundamental $ticker ($sectorTag, Grade ${grade.name}) tergolong wajar dari $completenessLabel."
        }

        return ForensicQualityReport(
            ticker = ticker,
            sector = sector,
            isFinancialSector = isFinancialSector,
            dataStatus = dataStatus,
            availableMetricsCount = availableMetricsCount,
            totalMetricsCount = totalMetricsCount,
            grade = grade,
            scorePct = scorePct,
            checks = checks,
            redFlags = redFlags,
            positives = positives,
            per = per,
            pbv = pbv,
            sectorMedianPer = sectorMedianPer,
            sectorMedianPbv = sectorMedianPbv,
            relativePerDiscountPct = relativePerDiscountPct,
            relativePbvDiscountPct = relativePbvDiscountPct,
            completenessLabel = completenessLabel,
            explanation = explanation
        )
    }

    private fun unavailableReport(
        ticker: String,
        sector: String?,
        isFinancialSector: Boolean,
        checks: List<ForensicPillarCheck> = emptyList()
    ): ForensicQualityReport {
        val total = if (isFinancialSector) FINANCIAL_CORE_METRICS else NON_BANK_TOTAL_METRICS
        return ForensicQualityReport(
            ticker = ticker,
            sector = sector,
            isFinancialSector = isFinancialSector,
            dataStatus = DataAvailabilityStatus.UNAVAILABLE,
            availableMetricsCount = 0,
            totalMetricsCount = total,
            grade = ForensicGrade.UNAVAILABLE,
            scorePct = null,
            checks = checks,
            redFlags = emptyList(),
            positives = emptyList(),
            completenessLabel = "0/$total metrik tersedia",
            explanation = "Data forensik fundamental untuk $ticker belum tersedia saat ini; saham tidak diberi penalti."
        )
    }

    private fun notAvailableCheck(key: String, label: String, note: String) = ForensicPillarCheck(
        key = key,
        label = label,
        valueDisplay = "N/A",
        status = ForensicMetricStatus.NOT_AVAILABLE,
        note = note
    )

    private fun fmtRatio(v: Double): String = String.format(Locale.US, "%.2fx", v)

    private fun fmtPct(v: Double): String = String.format(Locale.US, "%.1f%%", v)

    private fun formatCompactIdr(value: Double): String {
        val sign = if (value < 0.0) "-" else ""
        val absVal = abs(value)
        return when {
            absVal >= 1_000_000_000_000.0 -> "${sign}Rp ${String.format(Locale.US, "%.2f", absVal / 1_000_000_000_000.0)} T"
            absVal >= 1_000_000_000.0 -> "${sign}Rp ${String.format(Locale.US, "%.1f", absVal / 1_000_000_000.0)} M"
            else -> "${sign}Rp ${String.format(Locale.US, "%.0f", absVal / 1_000_000.0)} Jt"
        }
    }
}
