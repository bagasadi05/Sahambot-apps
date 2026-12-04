package com.example

import com.example.ai.GeminiStockAnalyzer
import com.example.data.local.DataSourceMode
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.remote.AiChatRequest
import com.example.data.remote.AiChatResponse
import com.example.data.remote.AiChatTurnDto
import com.example.data.remote.AiGenerateRequest
import com.example.data.remote.AiGenerateResponse
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.LevelsDto
import com.example.data.remote.PowerScoreDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.StockDetailResponse
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class GeminiBackendProxyTest {

    private val moshi = DynamicServerClient.moshi

    @Test
    fun moshi_roundTripsAiGenerateRequestAndResponse() {
        val reqAdapter = moshi.adapter(AiGenerateRequest::class.java)
        val request = AiGenerateRequest(
            systemPrompt = "Anda analis kuantitatif BEI.",
            userPrompt = "Evaluasi BBCA",
            expectJson = true,
            temperature = 0.25
        )
        val reqJson = reqAdapter.toJson(request)
        assertTrue(reqJson.contains("\"systemPrompt\""))
        assertTrue(reqJson.contains("\"userPrompt\""))
        assertTrue(reqJson.contains("\"expectJson\":true"))
        val decodedReq = reqAdapter.fromJson(reqJson)
        assertEquals(request, decodedReq)

        val respAdapter = moshi.adapter(AiGenerateResponse::class.java)
        val rawResp = """
            {
              "status": "ok",
              "text": "{\"verdict\":\"BUY\",\"confidencePct\":82}",
              "model": "gemini-2.5-flash",
              "geminiConfigured": true
            }
        """.trimIndent()
        val decodedResp = respAdapter.fromJson(rawResp)
        assertNotNull(decodedResp)
        assertEquals("ok", decodedResp?.status)
        assertEquals("gemini-2.5-flash", decodedResp?.model)
        assertEquals(true, decodedResp?.geminiConfigured)
        assertTrue(decodedResp?.text.orEmpty().contains("BUY"))
    }

    @Test
    fun moshi_roundTripsAiChatRequestAndResponse() {
        val reqAdapter = moshi.adapter(AiChatRequest::class.java)
        val request = AiChatRequest(
            systemPrompt = "Anda AI Analisator Saham BEI.",
            history = listOf(
                AiChatTurnDto(role = "user", text = "Konteks BRIS"),
                AiChatTurnDto(role = "model", text = "Siap menganalisis BRIS.")
            ),
            message = "Berapa Stop Loss ideal?",
            temperature = 0.35
        )
        val reqJson = reqAdapter.toJson(request)
        assertTrue(reqJson.contains("\"history\""))
        assertTrue(reqJson.contains("\"message\":\"Berapa Stop Loss ideal?\""))
        val decodedReq = reqAdapter.fromJson(reqJson)
        assertEquals(request, decodedReq)

        val respAdapter = moshi.adapter(AiChatResponse::class.java)
        val rawResp = """
            {
              "status": "ok",
              "reply": "Stop Loss wajib di Rp 2.660 (1x ATR).",
              "model": "gemini-2.5-flash",
              "geminiConfigured": true
            }
        """.trimIndent()
        val decodedResp = respAdapter.fromJson(rawResp)
        assertNotNull(decodedResp)
        assertEquals("ok", decodedResp?.status)
        assertEquals("gemini-2.5-flash", decodedResp?.model)
        assertEquals(true, decodedResp?.geminiConfigured)
        assertTrue(decodedResp?.reply.orEmpty().contains("2.660"))
    }

    @Test
    fun configureServerProxy_worksCleanlyWithoutFirebaseInitialized() {
        val analyzer = GeminiStockAnalyzer()
        assertFalse(analyzer.isServerProxyActive())

        analyzer.configureServerProxy(
            mode = DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "   ",
            apiKey = "secret-key"
        )
        assertFalse(analyzer.isServerProxyActive())

        analyzer.configureServerProxy(
            mode = DataSourceMode.STANDALONE_YAHOO,
            baseUrl = "https://api.sahambot.example.com",
            apiKey = "secret-key"
        )
        assertFalse(analyzer.isServerProxyActive())

        analyzer.configureServerProxy(
            mode = DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "https://api.sahambot.example.com",
            apiKey = "secret-key"
        )
        assertTrue(analyzer.isServerProxyActive())
    }

    @Test
    fun analyzeStockDecision_fallsBackToOnDeviceWhenServerProxyUnreachableAndFirebaseUninitialized() = runTest {
        val analyzer = GeminiStockAnalyzer()
        analyzer.configureServerProxy(
            mode = DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "http://127.0.0.1:1",
            apiKey = "test-key"
        )
        val detail = StockDetailResponse(
            ticker = "BRIS",
            name = "Bank Syariah Indonesia Tbk",
            sector = "Financials",
            board = "Main",
            isSyariah = true,
            price = 2850.0,
            powerScore = PowerScoreDto(pct = 82, rating = "STRONG", vetoCapped = false),
            levels = LevelsDto(
                entryPullbackMa20 = 2780.0,
                sl1xAtr = 2660.0,
                tp1 = 3020.0,
                netRiskRewardRatio = 2.0
            )
        )
        val regime = RegimeResponse(status = "RISK_ON", label = "Bullish", exposureScale = 1.0, close = 7400.0)
        val settings = UserSettings(
            dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "http://127.0.0.1:1",
            apiKey = "test-key",
            syariahOnlyDefault = true,
            tradingProfile = TradingProfile.SWING
        )

        val decision = analyzer.analyzeStockDecision(
            detail = detail,
            regime = regime,
            portfolioPositions = emptyList(),
            userSettings = settings
        )

        assertEquals("BRIS", decision.ticker)
        assertTrue(decision.executiveSummary.isNotBlank())
        assertTrue(decision.generatedAtWib.contains("SahamBot Quant-AI Engine (On-Device)"))
    }
}
