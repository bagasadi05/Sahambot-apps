package com.example

import com.example.data.remote.CandleDto
import com.example.data.remote.ScreenerItemDto
import com.example.domain.DataAvailabilityStatus
import com.example.domain.IdxIcSector
import com.example.domain.SectorRegimeEvaluator
import com.example.domain.SectorRegimeLabel
import com.example.domain.SectorStockSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SectorRegimeEvaluatorTest {

    @Test
    fun evaluateSectorRegime_insufficientSample_returnsNetralWithHonestNote() {
        val snapshots = (1..4).map { idx ->
            SectorStockSnapshot(
                ticker = "STK$idx",
                sector = IdxIcSector.ENERGY,
                price = 1200.0,
                ma20 = 1000.0,
                rs20d = 6.0,
                volumeRatio = 1.5
            )
        }

        val summary = SectorRegimeEvaluator.evaluateSectorRegime(IdxIcSector.ENERGY, snapshots)

        assertEquals(DataAvailabilityStatus.INSUFFICIENT_HISTORY, summary.dataStatus)
        assertEquals(SectorRegimeLabel.NETRAL, summary.regime)
        assertEquals(4, summary.stockCount)
        assertTrue(summary.note.contains("Sampel sektor kecil (4/5 emiten)"))
    }

    @Test
    fun evaluateSectorRegime_akumulasiThresholds_classifiesCompleteAkumulasi() {
        // 5 stocks: 4/5 above MA20 (80% >= 60%), 4/5 RS20D > 0 (80% >= 55%), median RS20D = +3.0 > 0
        val snapshots = listOf(
            SectorStockSnapshot("ADRO", IdxIcSector.ENERGY, price = 3000.0, ma20 = 2800.0, rs20d = 5.0),
            SectorStockSnapshot("PTBA", IdxIcSector.ENERGY, price = 2700.0, ma20 = 2600.0, rs20d = 3.5),
            SectorStockSnapshot("ITMG", IdxIcSector.ENERGY, price = 26000.0, ma20 = 25000.0, rs20d = 3.0),
            SectorStockSnapshot("PGAS", IdxIcSector.ENERGY, price = 1600.0, ma20 = 1500.0, rs20d = 1.2),
            SectorStockSnapshot("MEDC", IdxIcSector.ENERGY, price = 1100.0, ma20 = 1200.0, rs20d = -1.0)
        )

        val summary = SectorRegimeEvaluator.evaluateSectorRegime(IdxIcSector.ENERGY, snapshots)

        assertEquals(DataAvailabilityStatus.COMPLETE, summary.dataStatus)
        assertEquals(SectorRegimeLabel.AKUMULASI, summary.regime)
        assertEquals(5, summary.stockCount)
        assertEquals(80.0, summary.pctAboveMa20!!, 0.01)
        assertEquals(80.0, summary.pctRs20dPositive!!, 0.01)
        assertEquals(3.0, summary.medianRs20d!!, 0.01)
    }

    @Test
    fun evaluateSectorRegime_distribusiByMedianRs_classifiesDistribusi() {
        // 6 stocks: 1/6 above MA20 (16.7% <= 35%), 1/6 RS20D > 0 (16.7% <= 35%), median RS20D = -3.0 < -1.5
        val snapshots = listOf(
            SectorStockSnapshot("GOTO", IdxIcSector.TECHNOLOGY, price = 60.0, ma20 = 70.0, rs20d = -5.0, isRedSession = true),
            SectorStockSnapshot("BUKA", IdxIcSector.TECHNOLOGY, price = 110.0, ma20 = 125.0, rs20d = -4.0, isRedSession = true),
            SectorStockSnapshot("EMTK", IdxIcSector.TECHNOLOGY, price = 400.0, ma20 = 430.0, rs20d = -3.5, isRedSession = true),
            SectorStockSnapshot("DCII", IdxIcSector.TECHNOLOGY, price = 40000.0, ma20 = 42000.0, rs20d = -2.5, isRedSession = true),
            SectorStockSnapshot("MTDL", IdxIcSector.TECHNOLOGY, price = 580.0, ma20 = 600.0, rs20d = -1.8, isRedSession = true),
            SectorStockSnapshot("WIFI", IdxIcSector.TECHNOLOGY, price = 320.0, ma20 = 300.0, rs20d = 1.0, isRedSession = false)
        )

        val summary = SectorRegimeEvaluator.evaluateSectorRegime(IdxIcSector.TECHNOLOGY, snapshots)

        assertEquals(DataAvailabilityStatus.COMPLETE, summary.dataStatus)
        assertEquals(SectorRegimeLabel.DISTRIBUSI, summary.regime)
        assertTrue(summary.pctAboveMa20!! <= 35.0)
        assertTrue(summary.pctRs20dPositive!! <= 35.0)
        assertTrue(summary.medianRs20d!! < -1.5)
    }

    @Test
    fun evaluateSectorRegime_distribusiByRedSessionVolumeRatio_classifiesDistribusi() {
        // Median RS20D is -0.8 (not < -1.5), but redSessionCount > 0 and medianVolumeRatio >= 1.2
        val snapshots = (1..5).map { idx ->
            SectorStockSnapshot(
                ticker = "PROP$idx",
                sector = IdxIcSector.PROPERTIES,
                price = 900.0,
                ma20 = 950.0,
                rs20d = -0.8,
                volumeRatio = 1.35,
                isRedSession = true
            )
        }

        val summary = SectorRegimeEvaluator.evaluateSectorRegime(IdxIcSector.PROPERTIES, snapshots)

        assertEquals(DataAvailabilityStatus.COMPLETE, summary.dataStatus)
        assertEquals(SectorRegimeLabel.DISTRIBUSI, summary.regime)
        assertEquals(5, summary.redSessionCount)
        assertEquals(1.35, summary.medianVolumeRatio!!, 0.01)
    }

    @Test
    fun fromScreenerItems_zeroDependencyOnV1VerdictAndPowerScore() {
        // Even if all items have HINDARI verdict and 0 powerScore, pure-market metrics still produce AKUMULASI
        val items = listOf("ADRO", "PTBA", "ITMG", "PGAS", "AKRA").map { tk ->
            ScreenerItemDto(
                ticker = tk,
                sector = "Energy",
                price = 2500.0,
                entryPrice = 2200.0,
                rsIhsg20d = 4.5,
                changePercent = 1.2,
                verdict = "HINDARI",
                powerScore = 5
            )
        }

        val snapshots = SectorRegimeEvaluator.fromScreenerItems(items)
        val regimes = SectorRegimeEvaluator.evaluateSectorRegimes(snapshots)

        assertEquals(1, regimes.size)
        assertEquals(IdxIcSector.ENERGY, regimes.first().sector)
        assertEquals(SectorRegimeLabel.AKUMULASI, regimes.first().regime)
    }

    @Test
    fun computeRelativeStrength_computesRs20dAndRs60dVsIhsgAndSectorPeers() {
        // 70 candles: stock rises linearly from 1000 to 1345; IHSG rises from 7000 to 7069
        val stockCandles = (0..69).map { i ->
            CandleDto(timestamp = "2026-09-${(i % 28 + 1).toString().padStart(2, '0')}", close = 1000.0 + i * 5.0)
        }
        val ihsgCandles = (0..69).map { i ->
            CandleDto(timestamp = "2026-09-${(i % 28 + 1).toString().padStart(2, '0')}", close = 7000.0 + i * 1.0)
        }

        val rs = SectorRegimeEvaluator.computeRelativeStrength(
            candles = stockCandles,
            ihsgCandles = ihsgCandles,
            sectorPeerRs20dList = listOf(1.0, 2.0, 3.0),
            sectorPeerRs60dList = listOf(5.0, 10.0, 15.0)
        )

        assertNotNull(rs.stockReturn20dPct)
        assertNotNull(rs.stockReturn60dPct)
        assertNotNull(rs.rs20dVsIhsgPct)
        assertNotNull(rs.rs60dVsIhsgPct)
        assertEquals(2.0, rs.sectorMedianRs20dPct!!, 0.01)
        assertEquals(10.0, rs.sectorMedianRs60dPct!!, 0.01)
        assertEquals(rs.rs20dVsIhsgPct!! - 2.0, rs.rs20dVsSectorPct!!, 0.01)
        assertEquals(rs.rs60dVsIhsgPct!! - 10.0, rs.rs60dVsSectorPct!!, 0.01)
        assertTrue(rs.rs60dVsIhsgPct!! > 20.0)
    }

    @Test
    fun computeRelativeStrength_shortHistory_returnsNullRs60dGracefully() {
        val shortCandles = (0..25).map { i ->
            CandleDto(timestamp = "2026-11-${(i + 1).toString().padStart(2, '0')}", close = 1000.0 + i * 2.0)
        }
        val rs = SectorRegimeEvaluator.computeRelativeStrength(shortCandles, shortCandles)
        assertNotNull(rs.rs20dVsIhsgPct)
        assertNull(rs.rs60dVsIhsgPct)
    }
}
