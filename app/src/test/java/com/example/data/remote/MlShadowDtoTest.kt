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
}
