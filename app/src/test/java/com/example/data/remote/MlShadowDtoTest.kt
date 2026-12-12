package com.example.data.remote

import com.squareup.moshi.Moshi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MlShadowDtoTest {

    private val moshi: Moshi = Moshi.Builder().build()

    @Test
    fun parsesMlShadowTickerWithEmbeddedCatalystAudit() {
        val json = """
            {
              "status": "OK",
              "shadowOnly": true,
              "ticker": "ABMM",
              "prediction": {
                "signalDate": "2026-12-11",
                "modelVersion": "shadow_mono_lgb_v2.1",
                "modelSha256": "14f8966b480dfdc4",
                "csRankPct": 99.0,
                "beatIhsgProbPct": 54.0,
                "conformalBandPct": [-11.27, 17.37],
                "shadowTier": "TOP_ALPHA_DEFENSIVE",
                "exposureMultiplier": 0.25,
                "regimeIhsg": "BEARISH",
                "entryRef": 3850.0,
                "closeSl10Ref": 3465.0,
                "topDrivers": [
                  {
                    "feature": "atr14_pct",
                    "label": "Volatilitas ATR rendah (stabil)",
                    "direction": "POSITIVE",
                    "impact": 0.2412,
                    "value": 1.82
                  },
                  {
                    "feature": "ret_20d",
                    "label": "Momentum 20 hari melemah",
                    "direction": "NEGATIVE",
                    "impact": -0.0521,
                    "value": -3.1
                  }
                ],
                "v1Decision": "WAIT",
                "v1ScoreFinal": 58.0,
                "outcomeStatus": "PENDING"
              },
              "catalystAudit": {
                "ticker": "ABMM",
                "auditDate": "2026-12-11",
                "modelVersion": "catalyst_bull_bear_v1",
                "verdict": "SUPPORTIVE",
                "confidencePct": 74.5,
                "sentimentBias": "BULLISH",
                "bullPoints": ["Peringkat ML persentil 99%", "Arus asing net buy"],
                "bearPoints": ["Rezim IHSG BEARISH"],
                "riskFlags": ["BEARISH_REGIME"],
                "catalystSummary": "ABMM unggul secara kuantitatif namun wajib sizing defensif.",
                "auditSource": "gemini",
                "geminiModel": "gemini-3.8-flash"
              }
            }
        """.trimIndent()

        val parsed = moshi.adapter(MlShadowTickerResponseDto::class.java).fromJson(json)
        assertNotNull(parsed)
        requireNotNull(parsed)
        assertEquals("OK", parsed.status)
        assertTrue(parsed.shadowOnly)
        assertEquals("ABMM", parsed.ticker)

        val pred = parsed.prediction
        assertNotNull(pred)
        requireNotNull(pred)
        assertEquals(99.0, pred.csRankPct, 0.001)
        assertEquals(54.0, pred.beatIhsgProbPct, 0.001)
        assertEquals(listOf(-11.27, 17.37), pred.conformalBandPct)
        assertEquals("TOP_ALPHA_DEFENSIVE", pred.shadowTier)
        assertEquals(2, pred.topDrivers.size)
        assertEquals("POSITIVE", pred.topDrivers[0].direction)
        assertEquals(0.2412, pred.topDrivers[0].impact, 0.0001)

        val audit = parsed.catalystAudit
        assertNotNull(audit)
        requireNotNull(audit)
        assertEquals("SUPPORTIVE", audit.verdict)
        assertEquals(74.5, audit.confidencePct, 0.001)
        assertEquals(2, audit.bullPoints.size)
        assertEquals(listOf("BEARISH_REGIME"), audit.riskFlags)
        assertEquals("gemini", audit.auditSource)
    }

    @Test
    fun parsesMlShadowRankingsWithCatalystBadges() {
        val json = """
            {
              "status": "OK",
              "shadowOnly": true,
              "signalDate": "2026-12-11",
              "count": 2,
              "rankings": [
                {
                  "ticker": "ABMM",
                  "signalDate": "2026-12-11",
                  "csRankPct": 99.0,
                  "beatIhsgProbPct": 54.0,
                  "conformalBandPct": [-11.27, 17.37],
                  "shadowTier": "TOP_ALPHA_DEFENSIVE",
                  "exposureMultiplier": 0.25,
                  "regimeIhsg": "BEARISH",
                  "catalystVerdict": "SUPPORTIVE",
                  "catalystBias": "BULLISH",
                  "catalystSource": "gemini"
                },
                {
                  "ticker": "BTPS",
                  "signalDate": "2026-12-11",
                  "csRankPct": 98.0,
                  "beatIhsgProbPct": 54.0,
                  "conformalBandPct": [-11.27, 17.37],
                  "shadowTier": "TOP_ALPHA_DEFENSIVE",
                  "exposureMultiplier": 0.25,
                  "regimeIhsg": "BEARISH"
                }
              ]
            }
        """.trimIndent()

        val parsed = moshi.adapter(MlShadowRankingsResponseDto::class.java).fromJson(json)
        assertNotNull(parsed)
        requireNotNull(parsed)
        assertEquals(2, parsed.count)
        assertEquals("SUPPORTIVE", parsed.rankings[0].catalystVerdict)
        assertEquals(null, parsed.rankings[1].catalystVerdict)
    }

    @Test
    fun parsesWarehouseV2StatusWithArbRuleFcaAndStockbitCronSession() {
        val json = """
            {
              "status": "OK",
              "broker_snapshots": 76,
              "daily_extremes_days": 4,
              "foreign_flow_rows": 77,
              "broker_flow_rows": 76,
              "macro_rows": 531,
              "news_sentiment_rows": 42,
              "microstructure_flags_rows": 3,
              "fca_flagged_count": 2,
              "fca_tickers": ["GOTO", "FREN"],
              "corporate_catalysts_archived": 18,
              "latest_extremes": {
                "trade_date": "2026-12-11",
                "universe_checked": 115,
                "ara_count": 3,
                "arb_count": 1
              },
              "latest_macro_date": "2026-12-11",
              "latest_news_date": "2026-12-12",
              "active_arb_rule": {
                "arb_pct": 7.0,
                "rule": "SK_BEI_Kep-00158_10-2026",
                "effective_window": "2026-10-19..2026-12-31",
                "rp1_floor_max_price": 14,
                "trade_date": "2026-12-12"
              },
              "stockbit_cron_session": {
                "configured": true,
                "hasRefreshToken": true,
                "persisted": true,
                "accessExpiresAt": "2026-12-13T04:25:25Z",
                "accessValid": true,
                "refreshExpiresAt": "2026-12-19T04:25:25Z",
                "refreshValid": true,
                "refreshRemainingHours": 28.5,
                "needsRenewalSoon": true
              },
              "checked_at_wib": "2026-12-12T13:20:16+07:00"
            }
        """.trimIndent()

        val parsed = moshi.adapter(AlphaWarehouseStatusDto::class.java).fromJson(json)
        assertNotNull(parsed)
        requireNotNull(parsed)
        assertEquals(76, parsed.brokerFlowRows)
        assertEquals(531, parsed.macroRows)
        assertEquals(42, parsed.newsSentimentRows)
        assertEquals(2, parsed.fcaFlaggedCount)
        assertEquals(listOf("GOTO", "FREN"), parsed.fcaTickers)
        assertEquals(7.0, parsed.activeArbRule?.arbPct ?: 0.0, 0.001)
        assertEquals(3, parsed.latestExtremes?.araCount)
        assertTrue(parsed.stockbitCronSession?.needsRenewalSoon == true)
        assertEquals(28.5, parsed.stockbitCronSession?.refreshRemainingHours ?: 0.0, 0.001)
    }

    @Test
    fun parsesMlShadowReportWithOosMetricsAndPromotionGate() {
        val json = """
            {
              "status": "OK",
              "shadowOnly": true,
              "frozenV1Untouched": true,
              "modelLoaded": true,
              "modelVersion": "shadow_mono_lgb_v2.1",
              "modelSha256": "14f8966b480dfdc4",
              "trainingMetadata": {
                "trained_at_utc": "2026-12-11T13:49:29+00:00",
                "n_rows": 30105,
                "n_unique_dates": 196,
                "date_range": "2022-10-10..2026-11-09",
                "oos_rank_ic": {
                  "n_dates": 196,
                  "mean_ic": 0.059069,
                  "icir": 0.4481,
                  "pos_rate": 0.6684
                },
                "calibration_oos_top_half": {
                  "brier": 0.24903,
                  "naive_brier": 0.25,
                  "ece": 0.01442
                }
              },
              "totalPredictionsLogged": 99,
              "distinctTradingDays": 1,
              "latestSignalDate": "2026-12-11",
              "liveEvaluation": {
                "matureRows": 12,
                "matureTopAlphaTrades": 5,
                "minRequiredForGate": 30,
                "gateReady": false,
                "topAlphaWinRatePct": 60.0,
                "topAlphaProfitFactor": 1.85,
                "topAlphaBrierScore": 0.2115
              }
            }
        """.trimIndent()

        val parsed = moshi.adapter(MlShadowReportDto::class.java).fromJson(json)
        assertNotNull(parsed)
        requireNotNull(parsed)
        assertTrue(parsed.modelLoaded)
        assertEquals("shadow_mono_lgb_v2.1", parsed.modelVersion)
        assertEquals(99, parsed.totalPredictionsLogged)
        assertEquals(0.059069, parsed.trainingMetadata?.oosRankIc?.meanIc ?: 0.0, 0.0001)
        assertEquals(0.01442, parsed.trainingMetadata?.calibrationOosTopHalf?.ece ?: 0.0, 0.0001)
        assertEquals(5, parsed.liveEvaluation?.matureTopAlphaTrades)
        assertEquals(30, parsed.liveEvaluation?.minRequiredForGate)
        assertEquals(60.0, parsed.liveEvaluation?.topAlphaWinRatePct ?: 0.0, 0.001)
    }
}
