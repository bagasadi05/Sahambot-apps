package com.example

import com.example.data.remote.BankRatiosDto
import com.example.data.remote.ForensicFundamentalDto
import com.example.data.remote.FundamentalDto
import com.example.data.remote.YahooAssetProfile
import com.example.data.remote.YahooFinancialData
import com.example.data.remote.YahooFinanceMapper
import com.example.data.remote.YahooIncomeStatement
import com.example.data.remote.YahooIncomeStatementHistory
import com.example.data.remote.YahooQuoteSummaryResult
import com.example.data.remote.YahooRawValue
import com.example.data.remote.YahooSummaryDetail
import com.example.domain.DataAvailabilityStatus
import com.example.domain.ForensicGrade
import com.example.domain.ForensicMetricStatus
import com.example.domain.ForensicQualityEvaluator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForensicQualityEvaluatorTest {

    @Test
    fun evaluate_nullInputs_returnsUnavailableWithoutPenalties() {
        val report = ForensicQualityEvaluator.evaluate(
            ticker = "TLKM",
            forensicDto = null,
            fundamentalDto = null,
            sectorFallback = "Communication Services"
        )
        assertEquals(DataAvailabilityStatus.UNAVAILABLE, report.dataStatus)
        assertEquals(ForensicGrade.UNAVAILABLE, report.grade)
        assertNull(report.scorePct)
        assertTrue(report.redFlags.isEmpty())
    }

    @Test
    fun evaluate_partialNonBankData_marksNullMetricsAsNaAndNeverPenalizes() {
        val dto = ForensicFundamentalDto(
            ticker = "KLBF",
            sector = "Healthcare",
            isFinancialSector = false,
            operatingCashflowIdr = 4_000_000_000_000.0,
            netIncomeTtmIdr = 3_200_000_000_000.0,
            ocfToNetIncomeRatio = 1.25,
            freeCashflowIdr = 2_500_000_000_000.0
            // payout, debt service, relative valuation are all NULL
        )
        val report = ForensicQualityEvaluator.evaluate("KLBF", dto)
        assertEquals(DataAvailabilityStatus.PARTIAL, report.dataStatus)
        assertEquals(2, report.availableMetricsCount)
        assertEquals(5, report.totalMetricsCount)
        assertEquals(ForensicGrade.A, report.grade)
        assertTrue(report.redFlags.isEmpty())
        val naChecks = report.checks.filter { it.status == ForensicMetricStatus.NOT_AVAILABLE }
        assertEquals(3, naChecks.size)
        assertTrue(naChecks.all { it.valueDisplay == "N/A" })
    }

    @Test
    fun evaluate_nonBankWithMultipleRedFlags_producesGradeDAndListsRedFlags() {
        val dto = ForensicFundamentalDto(
            ticker = "WIKA",
            sector = "Industrials",
            isFinancialSector = false,
            operatingCashflowIdr = -500_000_000_000.0,
            netIncomeTtmIdr = 200_000_000_000.0,
            freeCashflowIdr = -800_000_000_000.0,
            payoutRatioPct = 130.0,
            interestCoverageRatio = 0.9,
            netDebtToEbitda = 7.5,
            per = 32.0,
            sectorMedianPer = 14.0
        )
        val fund = FundamentalDto(fcfYieldPct = -8.5)
        val report = ForensicQualityEvaluator.evaluate("WIKA", dto, fund)
        assertEquals(DataAvailabilityStatus.COMPLETE, report.dataStatus)
        assertEquals(5, report.availableMetricsCount)
        assertEquals(ForensicGrade.D, report.grade)
        assertTrue(report.redFlags.size >= 4)
        assertTrue(report.redFlags.any { it.contains("OCF < 0", ignoreCase = true) })
        assertTrue(report.redFlags.any { it.contains("dividend trap", ignoreCase = true) })
        assertTrue(report.redFlags.any { it.contains("Interest Coverage", ignoreCase = true) })
    }

    @Test
    fun evaluate_financialSectorBank_exemptFromDerFcfOcfAndEvaluatesRoePbvNpm() {
        assertTrue(ForensicQualityEvaluator.isFinancialSector("Financial Services"))
        assertTrue(ForensicQualityEvaluator.isFinancialSector("Keuangan", "Bank Syariah"))
        assertTrue(ForensicQualityEvaluator.isFinancialSector(null, "Multifinance"))
        assertFalse(ForensicQualityEvaluator.isFinancialSector("Energy", "Coal"))

        // Even with negative FCF/OCF and high totalDebt, a bank MUST NOT be penalized on non-bank pillars!
        val bankDto = ForensicFundamentalDto(
            ticker = "BBCA",
            sector = "Financial Services",
            isFinancialSector = true,
            operatingCashflowIdr = -10_000_000_000_000.0,
            netIncomeTtmIdr = 50_000_000_000_000.0,
            freeCashflowIdr = -12_000_000_000_000.0,
            interestCoverageRatio = 0.5,
            roePct = 21.5,
            npmPct = 46.0,
            pbv = 1.6,
            sectorMedianPbv = 2.1
        )
        val fund = FundamentalDto(
            bankRatios = BankRatiosDto(nimPct = 5.6, npfGrossPct = 1.9, carPct = 27.0)
        )
        val report = ForensicQualityEvaluator.evaluate("BBCA", bankDto, fund)
        assertTrue(report.isFinancialSector)
        assertEquals(DataAvailabilityStatus.COMPLETE, report.dataStatus)
        assertEquals(ForensicGrade.A, report.grade)
        assertTrue(report.redFlags.isEmpty())
        assertFalse(report.checks.any { it.key == "OCF_NI" || it.key == "FCF" || it.key == "DEBT_SERVICE" })
        assertTrue(report.checks.any { it.key == "ROE" && it.status == ForensicMetricStatus.HEALTHY })
        assertTrue(report.checks.any { it.key == "PBV_VS_SECTOR" && it.status == ForensicMetricStatus.HEALTHY })
    }

    @Test
    fun yahooMapper_toForensicFundamentalDto_extractsStandaloneFields() {
        val summary = YahooQuoteSummaryResult(
            summaryDetail = YahooSummaryDetail(
                trailingPE = YahooRawValue(12.5),
                payoutRatio = YahooRawValue(0.45)
            ),
            financialData = YahooFinancialData(
                operatingCashflow = YahooRawValue(10_000_000_000_000.0),
                freeCashflow = YahooRawValue(6_000_000_000_000.0),
                ebitda = YahooRawValue(15_000_000_000_000.0),
                totalDebt = YahooRawValue(20_000_000_000_000.0),
                totalCash = YahooRawValue(5_000_000_000_000.0),
                returnOnEquity = YahooRawValue(0.18),
                profitMargins = YahooRawValue(0.22)
            ),
            incomeStatementHistoryQuarterly = YahooIncomeStatementHistory(
                incomeStatementHistory = listOf(
                    YahooIncomeStatement(
                        netIncome = YahooRawValue(2_000_000_000_000.0),
                        ebit = YahooRawValue(3_000_000_000_000.0),
                        interestExpense = YahooRawValue(-500_000_000_000.0)
                    ),
                    YahooIncomeStatement(
                        netIncome = YahooRawValue(2_000_000_000_000.0),
                        ebit = YahooRawValue(3_000_000_000_000.0),
                        interestExpense = YahooRawValue(-500_000_000_000.0)
                    )
                )
            ),
            assetProfile = YahooAssetProfile(sector = "Communication Services", industry = "Telecom")
        )

        val dto = YahooFinanceMapper.toForensicFundamentalDto("TLKM.JK", summary)
        assertEquals("TLKM", dto.ticker)
        assertEquals(false, dto.isFinancialSector)
        assertEquals("COMPLETE", dto.dataStatus)
        assertEquals(45.0, dto.payoutRatioPct!!, 0.001)
        assertEquals(2.5, dto.ocfToNetIncomeRatio!!, 0.001)
        assertEquals(6.0, dto.interestCoverageRatio!!, 0.001)
        assertEquals(1.0, dto.netDebtToEbitda!!, 0.001)
    }
}
