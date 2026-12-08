package com.example

import com.example.data.remote.StockbitBandarDto
import com.example.data.remote.StockbitBrokerTrendDto
import com.example.domain.BandarOverlayEvaluator
import com.example.domain.BandarTrendLabel
import com.example.domain.DataAvailabilityStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BandarOverlayEvaluatorTest {

    @Test
    fun evaluate_nullOrUnavailableDto_returnsExplicitUnavailableAndNeverFakesNetral() {
        val nullResult = BandarOverlayEvaluator.evaluate(trendDto = null)
        assertEquals(DataAvailabilityStatus.UNAVAILABLE, nullResult.dataStatus)
        assertNull(nullResult.trendLabel)
        assertFalse(nullResult.isSevereDistribution)
        assertTrue(nullResult.statusBadgeText.contains("proxy volume", ignoreCase = true))

        val unavailDto = StockbitBrokerTrendDto(
            ticker = "BBCA",
            dataStatus = "UNAVAILABLE",
            sessionsAvailable = 0
        )
        val unavailResult = BandarOverlayEvaluator.evaluate(unavailDto)
        assertEquals(DataAvailabilityStatus.UNAVAILABLE, unavailResult.dataStatus)
        assertNull(unavailResult.trendLabel)
        assertFalse(unavailResult.isSevereDistribution)
    }

    @Test
    fun evaluate_fewerThan3Sessions_returnsInsufficientHistoryWithoutPenalty() {
        val dto = StockbitBrokerTrendDto(
            ticker = "TLKM",
            daysRequested = 5,
            dataStatus = "INSUFFICIENT_HISTORY",
            sessionsAvailable = 2,
            accSessionsCount = 0,
            distSessionsCount = 2,
            cumulativeNetForeignIdr = -10_000_000_000.0
        )
        val res = BandarOverlayEvaluator.evaluate(dto)
        assertEquals(DataAvailabilityStatus.INSUFFICIENT_HISTORY, res.dataStatus)
        assertNull(res.trendLabel)
        assertFalse(res.isSevereDistribution)
        assertTrue(res.statusBadgeText.contains("2/3"))
    }

    @Test
    fun evaluate_section41Thresholds_classifiesAllFourTrendLabelsAccurately() {
        // AKUMULASI_KONSISTEN: >= 0.75 (4/5), netForeign >= 0, top3 >= 60%
        val konsisten = BandarOverlayEvaluator.evaluate(
            StockbitBrokerTrendDto(
                ticker = "BBCA",
                dataStatus = "COMPLETE",
                sessionsAvailable = 5,
                accSessionsCount = 4,
                distSessionsCount = 1,
                cumulativeNetForeignIdr = 25_000_000_000.0,
                top3ConsistencyPct = 72.0,
                latestBrokerAvgPrice = 9500.0
            ),
            currentPrice = 9800.0
        )
        assertEquals(DataAvailabilityStatus.COMPLETE, konsisten.dataStatus)
        assertEquals(BandarTrendLabel.AKUMULASI_KONSISTEN, konsisten.trendLabel)
        assertFalse(konsisten.isSevereDistribution)
        assertFalse(konsisten.isProfitTakingRisk)

        // AKUMULASI_AWAL: acc > dist & netForeign > 0 (but ratio < 0.75 or top3 < 60%)
        val awal = BandarOverlayEvaluator.evaluate(
            StockbitBrokerTrendDto(
                ticker = "BBRI",
                dataStatus = "COMPLETE",
                sessionsAvailable = 5,
                accSessionsCount = 3,
                distSessionsCount = 2,
                cumulativeNetForeignIdr = 5_000_000_000.0,
                top3ConsistencyPct = 45.0
            )
        )
        assertEquals(BandarTrendLabel.AKUMULASI_AWAL, awal.trendLabel)

        // DISTRIBUSI_BERAT: dist/sessions >= 0.60 & netForeign < 0
        val distBerat = BandarOverlayEvaluator.evaluate(
            StockbitBrokerTrendDto(
                ticker = "GOTO",
                dataStatus = "COMPLETE",
                sessionsAvailable = 5,
                accSessionsCount = 1,
                distSessionsCount = 4,
                cumulativeNetForeignIdr = -18_000_000_000.0,
                top3ConsistencyPct = 40.0
            )
        )
        assertEquals(BandarTrendLabel.DISTRIBUSI_BERAT, distBerat.trendLabel)
        assertTrue(distBerat.isSevereDistribution)
        assertTrue(distBerat.explanation.contains("4/5"))

        // NETRAL: balanced sessions
        val netral = BandarOverlayEvaluator.evaluate(
            StockbitBrokerTrendDto(
                ticker = "ASII",
                dataStatus = "COMPLETE",
                sessionsAvailable = 5,
                accSessionsCount = 2,
                distSessionsCount = 2,
                cumulativeNetForeignIdr = 0.0,
                top3ConsistencyPct = 50.0
            )
        )
        assertEquals(BandarTrendLabel.NETRAL, netral.trendLabel)
    }

    @Test
    fun evaluate_latestSessionBigDist_triggersDistribusiBeratEvenWithShortHistory() {
        val latest = StockbitBandarDto(brokerAccDist = "Big Dist", average = 1000.0)
        val res = BandarOverlayEvaluator.evaluate(
            trendDto = StockbitBrokerTrendDto(
                ticker = "BUMI",
                dataStatus = "INSUFFICIENT_HISTORY",
                sessionsAvailable = 1
            ),
            latestBandar = latest,
            currentPrice = 1120.0
        )
        assertEquals(DataAvailabilityStatus.PARTIAL, res.dataStatus)
        assertEquals(BandarTrendLabel.DISTRIBUSI_BERAT, res.trendLabel)
        assertTrue(res.isSevereDistribution)
        // +12% above broker avg -> profit taking risk flagged
        assertTrue(res.isProfitTakingRisk)
        assertNotNull(res.avgPriceCautionNote)
    }

    @Test
    fun evaluate_avgBrokerPriceGapAbove8Pct_flagsProfitTakingCaution() {
        val dto = StockbitBrokerTrendDto(
            ticker = "ANTM",
            dataStatus = "COMPLETE",
            sessionsAvailable = 5,
            accSessionsCount = 4,
            distSessionsCount = 1,
            cumulativeNetForeignIdr = 12_000_000_000.0,
            top3ConsistencyPct = 68.0,
            latestBrokerAvgPrice = 1500.0
        )
        val res = BandarOverlayEvaluator.evaluate(dto, currentPrice = 1650.0) // +10%
        assertEquals(10.0, res.avgBrokerPriceGapPct!!, 0.001)
        assertTrue(res.isProfitTakingRisk)
        assertTrue(res.avgPriceCautionNote!!.contains("profit taking", ignoreCase = true))
    }

    @Test
    fun smokeCalibration_25Lq45SyntheticNormalMarket_distribusiBeratDoesNotExceed40Pct() {
        val lq45Tickers = listOf(
            "BBCA", "BBRI", "BMRI", "BBNI", "BRIS",
            "TLKM", "ASII", "ADRO", "PTBA", "ITMG",
            "UNTR", "INDF", "ICBP", "KLBF", "ANTM",
            "INCO", "MDKA", "PGAS", "AKRA", "MEDC",
            "AMRT", "MAPI", "CPIN", "JPFA", "CTRA"
        )
        // Representative normal trading day distribution across 25 LQ45 stocks:
        // 6 strong acc, 6 mild acc, 8 neutral/mixed, 5 heavy dist (20% <= 40% ceiling)
        val results = lq45Tickers.mapIndexed { idx, ticker ->
            val dto = when {
                idx < 6 -> StockbitBrokerTrendDto(
                    ticker = ticker,
                    dataStatus = "COMPLETE",
                    sessionsAvailable = 5,
                    accSessionsCount = 4,
                    distSessionsCount = 1,
                    cumulativeNetForeignIdr = 15_000_000_000.0,
                    top3ConsistencyPct = 68.0
                )
                idx < 12 -> StockbitBrokerTrendDto(
                    ticker = ticker,
                    dataStatus = "COMPLETE",
                    sessionsAvailable = 5,
                    accSessionsCount = 3,
                    distSessionsCount = 2,
                    cumulativeNetForeignIdr = 3_500_000_000.0,
                    top3ConsistencyPct = 48.0
                )
                idx < 20 -> StockbitBrokerTrendDto(
                    ticker = ticker,
                    dataStatus = "COMPLETE",
                    sessionsAvailable = 5,
                    accSessionsCount = 2,
                    distSessionsCount = 2,
                    cumulativeNetForeignIdr = -500_000_000.0,
                    top3ConsistencyPct = 42.0
                )
                else -> StockbitBrokerTrendDto(
                    ticker = ticker,
                    dataStatus = "COMPLETE",
                    sessionsAvailable = 5,
                    accSessionsCount = 1,
                    distSessionsCount = 4,
                    cumulativeNetForeignIdr = -12_000_000_000.0,
                    top3ConsistencyPct = 55.0
                )
            }
            BandarOverlayEvaluator.evaluate(dto)
        }

        val distCount = results.count { it.trendLabel == BandarTrendLabel.DISTRIBUSI_BERAT }
        val accKonsistenCount = results.count { it.trendLabel == BandarTrendLabel.AKUMULASI_KONSISTEN }
        val distRatio = distCount.toDouble() / lq45Tickers.size.toDouble()

        assertEquals(25, results.size)
        assertEquals(6, accKonsistenCount)
        assertEquals(5, distCount)
        assertTrue("Expected DISTRIBUSI_BERAT <= 40% on normal day, got $distRatio", distRatio <= 0.40)
    }
}
