package com.example

import com.example.data.local.RealizedTradeEntity
import com.example.domain.ExecutionJournalExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExecutionJournalExporterTest {

    private fun sampleTrade(
        id: Long = 1L,
        ticker: String = "BBCA",
        name: String = "Bank Central Asia Tbk.",
        isSyariah: Boolean = false,
        lots: Int = 10,
        entryPrice: Double = 9500.0,
        exitPrice: Double = 10000.0,
        buyCostIdr: Double = 9_514_250.0,
        sellProceedsNetIdr: Double = 9_975_000.0,
        realizedPnlIdr: Double = 460_750.0,
        realizedPnlPct: Double = 4.84,
        buyDateWib: String = "2026-11-02",
        sellDateWib: String = "2026-11-10",
        notes: String = "[PATUH] Breakout VCP",
        closedAt: Long = 1_794_300_000_000L,
        signalPrice: Double? = 9480.0,
        slippagePct: Double? = 0.21,
        maePct: Double? = -1.2,
        mfePct: Double? = 5.6,
        rMultiple: Double? = 1.8,
        alphaVsIhsgPct: Double? = 3.1,
        initialStopLoss: Double? = 9200.0,
        thesisSummary: String = "Akumulasi asing + VCP ketat"
    ): RealizedTradeEntity = RealizedTradeEntity(
        id = id,
        ticker = ticker,
        name = name,
        isSyariah = isSyariah,
        lots = lots,
        entryPrice = entryPrice,
        exitPrice = exitPrice,
        buyCostIdr = buyCostIdr,
        sellProceedsNetIdr = sellProceedsNetIdr,
        realizedPnlIdr = realizedPnlIdr,
        realizedPnlPct = realizedPnlPct,
        buyDateWib = buyDateWib,
        sellDateWib = sellDateWib,
        notes = notes,
        closedAt = closedAt,
        signalPrice = signalPrice,
        slippagePct = slippagePct,
        maePct = maePct,
        mfePct = mfePct,
        rMultiple = rMultiple,
        alphaVsIhsgPct = alphaVsIhsgPct,
        initialStopLoss = initialStopLoss,
        thesisSummary = thesisSummary
    )

    @Test
    fun `computeMonthlySummaries groups trades by sellDateWib descending and falls back cleanly`() {
        val trades = listOf(
            sampleTrade(id = 1L, ticker = "BBCA", sellDateWib = "2026-10-15", realizedPnlIdr = 200_000.0),
            sampleTrade(id = 2L, ticker = "TLKM", sellDateWib = "2026-12-03", realizedPnlIdr = 350_000.0),
            sampleTrade(id = 3L, ticker = "ADRO", sellDateWib = "2026-11-20", realizedPnlIdr = -100_000.0),
            sampleTrade(id = 4L, ticker = "BRIS", sellDateWib = "", buyDateWib = "2026-11-05", realizedPnlIdr = 150_000.0)
        )

        val summaries = ExecutionJournalExporter.computeMonthlySummaries(trades)

        assertEquals(listOf("2026-12", "2026-11", "2026-10"), summaries.map { it.monthLabel })
        assertEquals(1, summaries[0].tradeCount)
        assertEquals(2, summaries[1].tradeCount)
        assertEquals(1, summaries[2].tradeCount)
    }

    @Test
    fun `computeMonthlySummaries computes exact win rate, profit factor, total net pnl, best and worst ticker`() {
        val trades = listOf(
            sampleTrade(id = 1L, ticker = "BBCA", sellDateWib = "2026-11-05", realizedPnlIdr = 600_000.0),
            sampleTrade(id = 2L, ticker = "TLKM", sellDateWib = "2026-11-12", realizedPnlIdr = 400_000.0),
            sampleTrade(id = 3L, ticker = "ANTM", sellDateWib = "2026-11-18", realizedPnlIdr = -500_000.0),
            sampleTrade(id = 4L, ticker = "BBCA", sellDateWib = "2026-11-24", realizedPnlIdr = 200_000.0)
        )

        val summary = ExecutionJournalExporter.computeMonthlySummaries(trades).single()

        assertEquals("2026-11", summary.monthLabel)
        assertEquals(4, summary.tradeCount)
        assertEquals(3, summary.winCount)
        assertEquals(75.0, summary.winRatePct, 1e-6)
        // Gross profit = 600k + 400k + 200k = 1,200,000; Gross loss = 500,000 -> PF = 2.4
        assertEquals(2.4, summary.profitFactor, 1e-6)
        assertEquals(700_000.0, summary.totalNetPnlIdr, 1e-6)
        assertEquals("BBCA", summary.bestTicker)
        assertEquals("ANTM", summary.worstTicker)
    }

    @Test
    fun `computeMonthlySummaries computes average R-multiple, slippage, MAE, MFE, and alpha vs IHSG`() {
        val trades = listOf(
            sampleTrade(
                id = 1L,
                ticker = "BBCA",
                sellDateWib = "2026-12-01",
                rMultiple = 2.0,
                slippagePct = 0.10,
                maePct = -1.0,
                mfePct = 6.0,
                alphaVsIhsgPct = 4.0
            ),
            sampleTrade(
                id = 2L,
                ticker = "BRIS",
                sellDateWib = "2026-12-04",
                rMultiple = -1.0,
                slippagePct = 0.30,
                maePct = -3.0,
                mfePct = 2.0,
                alphaVsIhsgPct = -2.0
            )
        )

        val summary = ExecutionJournalExporter.computeMonthlySummaries(trades).single()

        assertEquals(0.5, summary.avgRMultiple!!, 1e-6)
        assertEquals(0.20, summary.avgSlippagePct!!, 1e-6)
        assertEquals(-2.0, summary.avgMaePct!!, 1e-6)
        assertEquals(4.0, summary.avgMfePct!!, 1e-6)
        assertEquals(1.0, summary.avgAlphaVsIhsgPct!!, 1e-6)
    }

    @Test
    fun `computeMonthlySummaries caps profit factor to finite value when all trades win`() {
        val trades = listOf(
            sampleTrade(id = 1L, ticker = "BBCA", sellDateWib = "2026-12-02", realizedPnlIdr = 500_000.0),
            sampleTrade(id = 2L, ticker = "TLKM", sellDateWib = "2026-12-05", realizedPnlIdr = 250_000.0)
        )

        val summary = ExecutionJournalExporter.computeMonthlySummaries(trades).single()

        assertEquals(100.0, summary.winRatePct, 1e-6)
        assertTrue(summary.profitFactor.isFinite())
        assertEquals(99.99, summary.profitFactor, 1e-6)
    }

    @Test
    fun `computeMonthlySummaries guards NaN, Infinity, and null execution journal fields`() {
        val trades = listOf(
            sampleTrade(
                id = 1L,
                ticker = "BBCA",
                sellDateWib = "2026-12-01",
                realizedPnlIdr = Double.NaN,
                rMultiple = Double.NaN,
                slippagePct = Double.POSITIVE_INFINITY,
                maePct = null,
                mfePct = Double.NEGATIVE_INFINITY,
                alphaVsIhsgPct = null
            ),
            sampleTrade(
                id = 2L,
                ticker = "TLKM",
                sellDateWib = "2026-12-02",
                realizedPnlIdr = 300_000.0,
                rMultiple = 1.5,
                slippagePct = null,
                maePct = -1.5,
                mfePct = null,
                alphaVsIhsgPct = 2.5
            )
        )

        val summary = ExecutionJournalExporter.computeMonthlySummaries(trades).single()

        assertTrue(summary.winRatePct.isFinite())
        assertTrue(summary.profitFactor.isFinite())
        assertTrue(summary.totalNetPnlIdr.isFinite())
        assertEquals(300_000.0, summary.totalNetPnlIdr, 1e-6)
        assertEquals(50.0, summary.winRatePct, 1e-6)
        assertEquals(1.5, summary.avgRMultiple!!, 1e-6)
        assertNull(summary.avgSlippagePct)
        assertEquals(-1.5, summary.avgMaePct!!, 1e-6)
        assertNull(summary.avgMfePct)
        assertEquals(2.5, summary.avgAlphaVsIhsgPct!!, 1e-6)
        assertTrue(ExecutionJournalExporter.computeMonthlySummaries(emptyList()).isEmpty())
    }

    @Test
    fun `exportToCsv includes UTF-8 BOM, CRLF endings, and all 8 execution journal fields`() {
        val trade = sampleTrade(
            id = 42L,
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk.",
            isSyariah = true,
            signalPrice = 2850.0,
            slippagePct = 0.35,
            maePct = -1.75,
            mfePct = 7.25,
            rMultiple = 2.4,
            alphaVsIhsgPct = 4.12,
            initialStopLoss = 2740.0,
            thesisSummary = "Breakout MA20 volume tinggi"
        )

        val csv = ExecutionJournalExporter.exportToCsv(listOf(trade), includeBom = true)

        assertTrue("CSV must start with UTF-8 BOM", csv.startsWith(ExecutionJournalExporter.UTF8_BOM))
        val body = csv.removePrefix(ExecutionJournalExporter.UTF8_BOM)
        assertTrue("CSV must use RFC-4180 CRLF line endings", body.contains("\r\n"))

        val lines = body.split("\r\n").filter { it.isNotEmpty() }
        assertEquals(2, lines.size)

        val header = lines[0]
        val expectedJournalCols = listOf(
            "signal_price",
            "slippage_pct",
            "mae_pct",
            "mfe_pct",
            "r_multiple",
            "alpha_vs_ihsg_pct",
            "initial_stop_loss",
            "thesis_summary"
        )
        expectedJournalCols.forEach { col ->
            assertTrue("Missing header column $col", header.contains(col))
        }

        val dataRow = lines[1]
        assertTrue(dataRow.contains("42,BRIS,Bank Syariah Indonesia Tbk.,true"))
        assertTrue(dataRow.contains("2850.00"))
        assertTrue(dataRow.contains("0.3500"))
        assertTrue(dataRow.contains("-1.7500"))
        assertTrue(dataRow.contains("7.2500"))
        assertTrue(dataRow.contains("2.4000"))
        assertTrue(dataRow.contains("4.1200"))
        assertTrue(dataRow.contains("2740.00"))
        assertTrue(dataRow.contains("Breakout MA20 volume tinggi"))
    }

    @Test
    fun `exportToCsv escapes commas, quotes, and newlines per RFC-4180 and blanks non-finite numbers`() {
        val trickyTrade = sampleTrade(
            id = 7L,
            ticker = "ASII",
            name = "Astra International, Tbk.",
            realizedPnlIdr = Double.NaN,
            rMultiple = Double.POSITIVE_INFINITY,
            slippagePct = null,
            thesisSummary = "Setup \"VCP\", ketat\nTarget TP1",
            notes = "Catatan, \"penting\""
        )

        val csv = ExecutionJournalExporter.exportToCsv(listOf(trickyTrade), includeBom = false)
        assertFalse(csv.startsWith(ExecutionJournalExporter.UTF8_BOM))
        assertTrue(csv.contains("\"Astra International, Tbk.\""))
        assertTrue(csv.contains("\"Setup \"\"VCP\"\", ketat\nTarget TP1\""))
        assertTrue(csv.contains("\"Catatan, \"\"penting\"\"\""))
        assertFalse("CSV must never leak NaN", csv.contains("NaN"))
        assertFalse("CSV must never leak Infinity", csv.contains("Infinity"))
    }

    @Test
    fun `exportToCsv neutralizes CWE-1236 formula injection on text columns while keeping numeric columns unprefixed`() {
        val maliciousTrade = sampleTrade(
            id = 99L,
            ticker = "=HYPERLINK(\"http://evil.example\")",
            name = "  +cmd|' /C calc'!A0",
            realizedPnlIdr = -250_000.0,
            realizedPnlPct = -2.5,
            maePct = -3.75,
            rMultiple = -1.25,
            alphaVsIhsgPct = -4.1,
            thesisSummary = "@SUM(1+1)",
            notes = "\t-2+3"
        )
        val crTrade = sampleTrade(
            id = 100L,
            ticker = "-BBCA",
            name = "\r=1+1",
            thesisSummary = "   \t=IMPORTXML()",
            notes = "Normal note"
        )

        val csv = ExecutionJournalExporter.exportToCsv(listOf(maliciousTrade, crTrade), includeBom = false)
        assertTrue(csv.contains("\"'=HYPERLINK(\"\"http://evil.example\"\")\""))
        assertTrue(csv.contains("'  +cmd|' /C calc'!A0"))
        assertTrue(csv.contains("'@SUM(1+1)"))
        assertTrue(csv.contains("'\t-2+3"))
        assertTrue(csv.contains("'-BBCA"))
        assertTrue(csv.contains("\"'\r=1+1\""))
        assertTrue(csv.contains("'   \t=IMPORTXML()"))
        // Negative numeric columns must remain unprefixed so spreadsheets keep numeric typing
        assertTrue(csv.contains(",-250000.00,-2.5000,"))
        assertTrue(csv.contains(",-3.7500,"))
        assertTrue(csv.contains(",-1.2500,-4.1000,"))
        assertFalse(csv.contains("'-250000.00"))
        assertFalse(csv.contains("'-3.7500"))
    }

    @Test
    fun `exportToCsv neutralizes CWE-1236 formula injection on buyDateWib and sellDateWib while preserving ISO dates`() {
        val formulaDatesTrade = sampleTrade(
            id = 101L,
            ticker = "BBCA",
            buyDateWib = "=CMD|' /C calc'!A0",
            sellDateWib = "+2026-12-08"
        )
        val tabAndAtDatesTrade = sampleTrade(
            id = 102L,
            ticker = "TLKM",
            buyDateWib = "-2026-12-01",
            sellDateWib = "@SUM(1+1)"
        )
        val normalDatesTrade = sampleTrade(
            id = 103L,
            ticker = "BRIS",
            buyDateWib = "2026-12-01",
            sellDateWib = "2026-12-08"
        )

        val csv = ExecutionJournalExporter.exportToCsv(
            listOf(formulaDatesTrade, tabAndAtDatesTrade, normalDatesTrade),
            includeBom = false
        )

        assertTrue(csv.contains(",'=CMD|' /C calc'!A0,'+2026-12-08,"))
        assertTrue(csv.contains(",'-2026-12-01,'@SUM(1+1),"))
        assertTrue(csv.contains(",2026-12-01,2026-12-08,"))
        assertFalse(csv.contains(",'2026-12-01,"))
        assertFalse(csv.contains(",'2026-12-08,"))
    }

    @Test
    fun `filterTradesForMonth returns only trades matching active monthLabel`() {
        val trades = listOf(
            sampleTrade(id = 1L, ticker = "BBCA", sellDateWib = "2026-12-03"),
            sampleTrade(id = 2L, ticker = "TLKM", sellDateWib = "2026-11-18"),
            sampleTrade(id = 3L, ticker = "BRIS", sellDateWib = "", buyDateWib = "2026-12-01")
        )
        val decTrades = ExecutionJournalExporter.filterTradesForMonth(trades, "2026-12")
        assertEquals(listOf(1L, 3L), decTrades.map { it.id })
        val novTrades = ExecutionJournalExporter.filterTradesForMonth(trades, "2026-11")
        assertEquals(listOf(2L), novTrades.map { it.id })
    }

    @Test
    fun `formatMonthLabelId formats YYYY-MM into Indonesian short month label`() {
        assertEquals("Des 2026", ExecutionJournalExporter.formatMonthLabelId("2026-12"))
        assertEquals("Mei 2026", ExecutionJournalExporter.formatMonthLabelId("2026-05"))
        assertEquals("Unknown", ExecutionJournalExporter.formatMonthLabelId("Unknown"))
    }
}
