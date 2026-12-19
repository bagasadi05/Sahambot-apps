package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.local.DataSourceMode
import com.example.data.remote.ShadowV2EngineSummaryDto
import com.example.data.remote.ShadowV2HeadToHeadEntryDto
import com.example.data.remote.ShadowV2LiveEvalDto
import com.example.data.remote.ShadowV2RankingItemDto
import com.example.data.remote.ShadowV2RankingsResponseDto
import com.example.data.remote.ShadowV2ReportDto
import com.example.data.remote.StockbitStatusDto
import com.example.ui.components.ShadowV2HeadToHeadCard
import com.example.ui.screens.SettingsStockbitIntegrationCard
import com.example.ui.theme.SahamBotTheme
import com.example.ui.viewmodel.SettingsUiState
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class ImprovementsUnitTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun shadowV2Dtos_parseBackendJsonCleanly() {
        val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val reportJson = """
            {
              "status": "OK",
              "shadowOnly": true,
              "frozenV1Untouched": true,
              "primaryExitRule": "HOLD_20D_NEXT_OPEN_PLUS_1TICK",
              "engines": {
                "hybrid_70ml_30v1_2": {
                  "engineVersion": "hybrid_70ml_30v1_2",
                  "totalPredictionsLogged": 199,
                  "distinctTradingDays": 2,
                  "latestSignalDate": "2026-12-18",
                  "withFundamentalsCount": 180,
                  "liveEvaluation": {
                    "matureRows": 0,
                    "matureTopAlphaTrades": 0,
                    "minRequiredForGate": 30,
                    "gateReady": false
                  }
                }
              },
              "headToHeadLive": {
                "hybrid_70ml_30v1_2": {
                  "matureRows": 40,
                  "meanRankIc": 0.062,
                  "actionableMeanExcess20dPct": 2.15
                }
              }
            }
        """.trimIndent()
        val parsed = moshi.adapter(ShadowV2ReportDto::class.java).fromJson(reportJson)
        assertNotNull(parsed)
        assertEquals("OK", parsed!!.status)
        assertEquals(199, parsed.engines["hybrid_70ml_30v1_2"]?.totalPredictionsLogged)
        assertEquals(0.062, parsed.headToHeadLive["hybrid_70ml_30v1_2"]?.meanRankIc ?: 0.0, 0.0001)
    }

    @Test
    fun shadowV2HeadToHeadCard_rendersAndSwitchesEngineTabs() {
        val report = ShadowV2ReportDto(
            status = "OK",
            engines = mapOf(
                "hybrid_70ml_30v1_2" to ShadowV2EngineSummaryDto(
                    engineVersion = "hybrid_70ml_30v1_2",
                    totalPredictionsLogged = 199,
                    distinctTradingDays = 2,
                    latestSignalDate = "2026-12-18",
                    liveEvaluation = ShadowV2LiveEvalDto(matureTopAlphaTrades = 12, minRequiredForGate = 30)
                ),
                "rule_v1_2" to ShadowV2EngineSummaryDto(
                    engineVersion = "rule_v1_2",
                    totalPredictionsLogged = 199,
                    distinctTradingDays = 2,
                    latestSignalDate = "2026-12-18",
                    liveEvaluation = ShadowV2LiveEvalDto(matureTopAlphaTrades = 10, minRequiredForGate = 30)
                )
            ),
            headToHeadLive = mapOf(
                "hybrid_70ml_30v1_2" to ShadowV2HeadToHeadEntryDto(matureRows = 45, meanRankIc = 0.062, actionableMeanExcess20dPct = 1.85),
                "rule_v1_2" to ShadowV2HeadToHeadEntryDto(matureRows = 45, meanRankIc = 0.021, actionableMeanExcess20dPct = 0.90),
                "ml_shadow_v2_1" to ShadowV2HeadToHeadEntryDto(matureRows = 45, meanRankIc = 0.059, actionableMeanExcess20dPct = 1.60),
                "v1_frozen" to ShadowV2HeadToHeadEntryDto(matureRows = 45, meanRankIc = -0.011, actionableMeanExcess20dPct = -0.80)
            )
        )
        val hybridRank = ShadowV2RankingsResponseDto(
            status = "OK",
            engineVersion = "hybrid_70ml_30v1_2",
            rankings = listOf(
                ShadowV2RankingItemDto(ticker = "ADRO", csRankPct = 96.5, rawScore = 84.2, shadowTier = "TOP_ALPHA", exposureMultiplier = 0.75)
            )
        )
        val ruleRank = ShadowV2RankingsResponseDto(
            status = "OK",
            engineVersion = "rule_v1_2",
            rankings = listOf(
                ShadowV2RankingItemDto(ticker = "TLKM", csRankPct = 94.0, rawScore = 79.1, shadowTier = "TOP_ALPHA_DEFENSIVE", exposureMultiplier = 0.5)
            )
        )

        composeRule.setContent {
            SahamBotTheme {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ShadowV2HeadToHeadCard(
                        report = report,
                        hybridRankings = hybridRank,
                        ruleV12Rankings = ruleRank
                    )
                }
            }
        }

        composeRule.onNodeWithTag("research_shadow_v2_card").assertIsDisplayed()
        composeRule.onNodeWithText("#1 ADRO").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("shadow_v2_chip_rule_v1_2").performScrollTo().performClick()
        composeRule.onNodeWithText("#1 TLKM").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun settingsStockbitCard_hidesManualFieldsWhenServerAutoManagedAndWarnsOnLocalConflict() {
        var cleared = false
        val serverStatus = StockbitStatusDto(
            configured = true,
            valid = true,
            circuitState = "CLOSED",
            source = "env"
        )
        composeRule.setContent {
            SahamBotTheme {
                SettingsStockbitIntegrationCard(
                    uiState = SettingsUiState(
                        dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER,
                        stockbitAccessToken = "stale.local.jwt"
                    ),
                    stockbitStatus = serverStatus,
                    isCheckingStockbit = false,
                    onSaveStockbitToken = null,
                    onSaveStockbitRefreshToken = null,
                    onClearStockbitToken = { cleared = true },
                    onCheckStockbitStatus = null,
                    onRefreshStockbitSession = null
                )
            }
        }

        composeRule.onNodeWithTag("settings_stockbit_server_auto_banner").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_stockbit_local_conflict_warning").assertIsDisplayed()
        composeRule.onNodeWithTag("settings_stockbit_token_input").assertDoesNotExist()

        composeRule.onNodeWithTag("settings_stockbit_clear_local_conflict_button").performClick()
        assertTrue(cleared)

        composeRule.onNodeWithTag("settings_stockbit_advanced_override_toggle").performClick()
        composeRule.onNodeWithTag("settings_stockbit_token_input").assertIsDisplayed()
    }
}
