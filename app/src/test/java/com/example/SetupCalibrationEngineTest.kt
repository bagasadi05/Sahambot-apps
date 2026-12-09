package com.example

import com.example.data.local.RealizedTradeEntity
import com.example.domain.CalibrationConfidenceTier
import com.example.domain.SetupCalibrationEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupCalibrationEngineTest {

    private fun sampleTrade(
        id: Long,
        ticker: String = "BBCA",
        setupType: String? = "LAYAK",
        regimeAtEntry: String? = "RISK_ON",
        rMultiple: Double? = 1.5,
        realizedPnlIdr: Double = 150_000.0,
        activeOverlayWarningsJson: String? = null
    ) = RealizedTradeEntity(
        id = id,
        ticker = ticker,
        name = "$ticker Tbk",
        isSyariah = true,
        lots = 10,
        entryPrice = 1000.0,
        exitPrice = if (realizedPnlIdr >= 0) 1150.0 else 950.0,
        buyCostIdr = 1_001_500.0,
        sellProceedsNetIdr = 1_001_500.0 + realizedPnlIdr,
        realizedPnlIdr = realizedPnlIdr,
        realizedPnlPct = (realizedPnlIdr / 1_001_500.0) * 100.0,
        buyDateWib = "2026-11-01",
        sellDateWib = "2026-11-10",
        closedAt = 1_700_000_000_000L + id * 1000L,
        rMultiple = rMultiple,
        setupType = setupType,
        verdictAtEntry = "LAYAK BELI",
        powerScoreAtEntry = 78,
        regimeAtEntry = regimeAtEntry,
        activeOverlayWarningsJson = activeOverlayWarningsJson
    )

    @Test
    fun evaluate_below15Trades_usesPooledPriorAndDisablesSizingAdjustment() {
        val trades = (1..10).map { i ->
            sampleTrade(
                id = i.toLong(),
                setupType = "LAYAK",
                rMultiple = if (i <= 8) 2.0 else -1.0,
                realizedPnlIdr = if (i <= 8) 200_000.0 else -100_000.0
            )
        }

        val report = SetupCalibrationEngine.evaluate(trades)
        val layak = report.bucketFor("LAYAK")
        assertNotNull(layak)
        assertEquals(10, layak!!.sampleCount)
        assertEquals(8, layak.wins)
        assertEquals(CalibrationConfidenceTier.INSUFFICIENT_SAMPLE, layak.confidenceTier)
        assertEquals(SetupCalibrationEngine.POOLED_PRIOR_WIN_RATE, layak.winRateShrunk, 1e-6)
        assertEquals(0.0, layak.expectedRShrunk, 1e-6)
        assertFalse(layak.canAdjustSizing)
        assertEquals("Sampel belum cukup (10/15) — kalibrasi belum aktif", layak.statusLabel)

        val taktis = report.bucketFor("TAKTIS")!!
        assertEquals(0, taktis.sampleCount)
        assertEquals(CalibrationConfidenceTier.INSUFFICIENT_SAMPLE, taktis.confidenceTier)
        assertEquals("Sampel belum cukup (0/15) — kalibrasi belum aktif", taktis.statusLabel)
    }

    @Test
    fun evaluate_between15And29Trades_appliesBetaBinomialShrinkageWithLowConfidence() {
        // N = 20, wins = 14, r = +2.0 for wins and -1.0 for losses -> sumR = 28 - 6 = 22.0
        val trades = (1..20).map { i ->
            val win = i <= 14
            sampleTrade(
                id = i.toLong(),
                setupType = "TAKTIS",
                rMultiple = if (win) 2.0 else -1.0,
                realizedPnlIdr = if (win) 200_000.0 else -100_000.0
            )
        }

        val report = SetupCalibrationEngine.evaluate(trades)
        val bucket = report.bucketFor("TAKTIS")!!
        val expectedWinRateShrunk = (14.0 + 0.45 * 15.0) / (20.0 + 15.0)
        val expectedRShrunk = 22.0 / (20.0 + 15.0)

        assertEquals(20, bucket.sampleCount)
        assertEquals(14, bucket.wins)
        assertEquals(CalibrationConfidenceTier.LOW_CONFIDENCE, bucket.confidenceTier)
        assertFalse(bucket.canAdjustSizing)
        assertEquals(expectedWinRateShrunk, bucket.winRateShrunk, 1e-6)
        assertEquals(expectedRShrunk, bucket.expectedRShrunk, 1e-6)
        assertTrue(bucket.statusLabel.contains("Keyakinan Rendah"))
    }

    @Test
    fun evaluate_atLeast30Trades_enablesCalibrationAndSetupRegimeSlicing() {
        val trades = (1..35).map { i ->
            val win = i <= 21
            sampleTrade(
                id = i.toLong(),
                setupType = "LAYAK",
                regimeAtEntry = "RISK_ON",
                rMultiple = if (win) 1.8 else -1.0,
                realizedPnlIdr = if (win) 180_000.0 else -100_000.0
            )
        }

        val report = SetupCalibrationEngine.evaluate(trades)
        val setupBucket = report.bucketFor("LAYAK")!!
        assertEquals(CalibrationConfidenceTier.CALIBRATED, setupBucket.confidenceTier)
        assertTrue(setupBucket.canAdjustSizing)
        val expectedP = (21.0 + 0.45 * 15.0) / (35.0 + 15.0)
        assertEquals(expectedP, setupBucket.winRateShrunk, 1e-6)

        val sliced = report.bucketFor("LAYAK", "RISK_ON")!!
        assertEquals("RISK_ON", sliced.regime)
        assertEquals(35, sliced.sampleCount)
        assertEquals(CalibrationConfidenceTier.CALIBRATED, sliced.confidenceTier)
        assertTrue(sliced.canAdjustSizing)
    }

    @Test
    fun evaluate_counterfactualReadiness_countsUniqueTradesWithOverlayJsonAndFiniteR() {
        val valid29 = (1..29).map { i ->
            sampleTrade(
                id = i.toLong(),
                rMultiple = 1.2,
                activeOverlayWarningsJson = """[{"level":5,"category":"PORTFOLIO"}]"""
            )
        }
        val invalidBlankJson = sampleTrade(id = 100L, rMultiple = 1.0, activeOverlayWarningsJson = "   ")
        val invalidNullR = sampleTrade(id = 101L, rMultiple = null, activeOverlayWarningsJson = """["BANDAR"]""")
        val invalidNaNR = sampleTrade(id = 102L, rMultiple = Double.NaN, activeOverlayWarningsJson = """["BANDAR"]""")
        val duplicateOfId1 = sampleTrade(id = 1L, rMultiple = 1.2, activeOverlayWarningsJson = """["DUP"]""")

        val report29 = SetupCalibrationEngine.evaluate(
            valid29 + listOf(invalidBlankJson, invalidNullR, invalidNaNR, duplicateOfId1)
        )
        assertEquals(29, report29.counterfactualObservedN)
        assertEquals(30, report29.minCounterfactualN)
        assertFalse(report29.isEnforcementReady)

        val valid30th = sampleTrade(
            id = 30L,
            rMultiple = -0.8,
            realizedPnlIdr = -80_000.0,
            activeOverlayWarningsJson = """[{"level":3,"category":"BANDAR"}]"""
        )
        val report30 = SetupCalibrationEngine.evaluate(valid29 + valid30th)
        assertEquals(30, report30.counterfactualObservedN)
        assertTrue(report30.isEnforcementReady)
        assertTrue(report30.counterfactualStatusLabel.contains("30/30"))
    }
}
