package com.example.ai

import com.example.domain.WibDateFormatters

import android.util.Log
import com.example.data.local.DataSourceMode
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.remote.AiChatRequest
import com.example.data.remote.AiChatTurnDto
import com.example.data.remote.AiGenerateRequest
import com.example.data.remote.CandleDto
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.MultiTimeframeDto
import com.example.data.remote.RegimeResponse
import com.example.data.remote.ScreenerItemDto
import com.example.data.remote.StockDetailResponse
import com.example.data.remote.StockbitEnrichmentDto
import com.example.domain.AltmanZone
import com.example.domain.BeiPricing
import com.example.domain.IdxIcSector
import com.example.domain.InstitutionalQuantEngine
import com.example.domain.InstitutionalQuantReport
import com.example.domain.LocalAnalyticsEngine
import com.example.domain.LotPlanResult
import com.example.domain.MarketStructureBias
import com.example.domain.RawBar
import com.example.domain.SevenLayerProEngine
import com.example.domain.StructureEventType
import com.example.domain.TrapWarningType
import com.example.domain.WyckoffPhase
import com.example.ui.viewmodel.PortfolioSummary
import com.google.firebase.Firebase
import com.google.firebase.ai.Chat
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonDataException
import com.squareup.moshi.JsonEncodingException
import com.squareup.moshi.Moshi
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val TAG = "GeminiStockAnalyzer"
private const val MODEL_ID = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_ID = "gemini-3.5-flash-lite"
private const val SERVER_PROXY_TIMEOUT_MS = 45_000L
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val AI_TIMEOUT_MS = 60_000L
private const val STRUCTURED_MAX_OUTPUT_TOKENS = 4096

class GeminiStockAnalyzer {

    private val moshi by lazy { Moshi.Builder().build() }
    private val decisionAdapter by lazy { moshi.adapter(RawAiStockDecisionJson::class.java).lenient() }
    private val screenerAdapter by lazy { moshi.adapter(RawAiScreenerBriefingJson::class.java).lenient() }
    private val portfolioAdapter by lazy { moshi.adapter(RawAiPortfolioAuditJson::class.java).lenient() }

    private val chatContexts = Collections.synchronizedMap(WeakHashMap<Chat, StockChatContext>())
    private val chatHistories = Collections.synchronizedMap(WeakHashMap<Chat, MutableList<AiChatTurnDto>>())
    @Volatile
    private var lastChatContext: StockChatContext? = null

    @Volatile
    private var serverMode: DataSourceMode = DataSourceMode.STANDALONE_YAHOO
    @Volatile
    private var serverBaseUrl: String = ""
    @Volatile
    private var serverApiKey: String = ""

    fun configureServerProxy(mode: DataSourceMode, baseUrl: String, apiKey: String) {
        serverMode = mode
        serverBaseUrl = baseUrl.trim()
        serverApiKey = apiKey.trim()
    }

    internal fun isServerProxyActive(): Boolean =
        serverMode == DataSourceMode.SAHAM_BOT_SERVER && serverBaseUrl.isNotBlank()

    internal fun cleanJsonPayload(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return trimmed

        // First strip wrapping markdown fences if the entire payload is fenced
        val unfenced = if (trimmed.startsWith("```")) {
            val withoutOpen = trimmed
                .removePrefix("```json")
                .removePrefix("```JSON")
                .removePrefix("```")
                .trimStart('\r', '\n', ' ')
            val closeFenceIdx = withoutOpen.lastIndexOf("```")
            if (closeFenceIdx >= 0) withoutOpen.substring(0, closeFenceIdx).trim() else withoutOpen.trim()
        } else {
            // Also check for an embedded ```json ... ``` block inside prose
            val fenceRegex = Regex("```(?:json|JSON)?\\s*([\\s\\S]*?)```")
            fenceRegex.find(trimmed)?.groupValues?.getOrNull(1)?.trim() ?: trimmed
        }

        // Extract the first balanced JSON object {...} or array [...] respecting JSON string literals
        val startIdx = unfenced.indexOfFirst { it == '{' || it == '[' }
        if (startIdx < 0) return unfenced
        val openChar = unfenced[startIdx]
        val closeChar = if (openChar == '{') '}' else ']'
        var depth = 0
        var inString = false
        var escaped = false
        for (i in startIdx until unfenced.length) {
            val ch = unfenced[i]
            if (inString) {
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when (ch) {
                    '"' -> inString = true
                    openChar -> depth++
                    closeChar -> {
                        depth--
                        if (depth == 0) {
                            return unfenced.substring(startIdx, i + 1).trim()
                        }
                    }
                }
            }
        }
        return unfenced.substring(startIdx).trim()
    }

    private val stockDecisionSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "verdict" to Schema.enumeration(
                    values = listOf("STRONG_BUY", "BUY", "HOLD", "TAKE_PROFIT", "SELL"),
                    description = "Keputusan akhir: STRONG_BUY, BUY, HOLD, TAKE_PROFIT, atau SELL"
                ),
                "confidencePct" to Schema.integer(
                    description = "Skor keyakinan kuantitatif 0 sampai 100"
                ),
                "horizonLabel" to Schema.string(
                    description = "Horizon strategi singkat, misal Swing 3-14 Hari atau Tunggu Pullback"
                ),
                "executiveSummary" to Schema.string(
                    description = "Ringkasan 2-3 kalimat sintesis seluruh indikator teknikal, bandarmologi, fundamental, dan rezim"
                ),
                "buySellActionPlan" to Schema.string(
                    description = "Arahan taktis kapan harus beli, tahan, ambil profit, atau jual/cut-loss"
                ),
                "entryGuidance" to Schema.string(
                    description = "Area atau harga beli valid sesuai fraksi BEI, atau Tunggu/Hindari jika belum layak"
                ),
                "stopLossGuidance" to Schema.string(
                    description = "Batas Stop Loss wajib untuk invalidasi risiko"
                ),
                "takeProfitGuidance" to Schema.string(
                    description = "Target Take Profit bertahap TP1/TP2"
                ),
                "bullScenario" to Schema.string(
                    description = "Skenario Bullish singkat 1 kalimat jika breakout/konfirmasi volume terjadi"
                ),
                "baseScenario" to Schema.string(
                    description = "Skenario Base (paling mungkin) singkat 1 kalimat untuk 5-15 hari bursa"
                ),
                "bearScenario" to Schema.string(
                    description = "Skenario Bearish / invalidasi singkat 1 kalimat jika support atau SL jebol"
                ),
                "bullishDrivers" to Schema.array(
                    items = Schema.string(),
                    description = "Maks 3 poin faktor pendukung"
                ),
                "riskWarnings" to Schema.array(
                    items = Schema.string(),
                    description = "Maks 3 poin risiko/veto"
                )
            ),
            optionalProperties = listOf("bullScenario", "baseScenario", "bearScenario")
        )
    }

    private val screenerPickSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "ticker" to Schema.string(description = "Kode emiten 4 huruf tanpa .JK"),
                "verdictTag" to Schema.string(description = "Label singkat misal BELI, PANTAU, atau HINDARI"),
                "rationale" to Schema.string(description = "Alasan singkat 1-2 kalimat berbasis PowerScore/Veto/RS")
            )
        )
    }

    private val screenerBriefingSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "marketTone" to Schema.string(
                    description = "Kesimpulan kondisi pasar IHSG & peluang hari ini dalam 1-2 kalimat"
                ),
                "regimeAdvice" to Schema.string(
                    description = "Arahan alokasi modal & agresivitas beli/jual sesuai rezim IHSG dan profil strategi"
                ),
                "sectorFocus" to Schema.string(
                    description = "Ringkasan 1 kalimat rotasi sektor terkuat dan sektor yang perlu diwaspadai hari ini"
                ),
                "topBuyPicks" to Schema.array(
                    items = screenerPickSchema,
                    description = "Maksimal 3 kandidat beli terbaik"
                ),
                "watchCandidates" to Schema.array(
                    items = screenerPickSchema,
                    description = "Maksimal 3 saham pantau / tunggu konfirmasi"
                ),
                "avoidOrSellPicks" to Schema.array(
                    items = screenerPickSchema,
                    description = "Maksimal 3 saham yang sebaiknya dihindari atau dijual (misal terkena Veto)"
                )
            )
        )
    }

    private val portfolioAuditSchema by lazy {
        Schema.obj(
            properties = mapOf(
                "overallHealth" to Schema.string(
                    description = "Ringkasan kesehatan portofolio dan eksposur risiko saat ini dalam 2 kalimat"
                ),
                "riskAlert" to Schema.string(
                    description = "Peringatan risiko utama (misal posisi dekat SL, konsentrasi, atau rezim IHSG defensif)"
                ),
                "positionAdvices" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "ticker" to Schema.string(description = "Kode emiten"),
                            "action" to Schema.enumeration(
                                values = listOf("HOLD", "TAKE_PROFIT", "CUT_LOSS", "BATALKAN_ANTREAN"),
                                description = "Aksi yang disarankan untuk posisi tersebut"
                            ),
                            "rationale" to Schema.string(
                                description = "Penjelasan singkat berbasis harga saat ini, P&L, SL/TP, dan sinyal terbaru"
                            )
                        )
                    ),
                    description = "Saran spesifik untuk setiap posisi di portofolio"
                )
            )
        )
    }

    private val stockSystemInstruction by lazy {
        content {
            text(
                "Anda adalah Senior Analis Kuantitatif saham BEI/IDX. " +
                    "Sintesis data (Rezim IHSG, 5 Pilar, PowerScore, Veto, Entry/SL/TP BEI, MTF 1W+1D, Osilator, Bandarmologi Proxy & Live Stockbit, Fundamental/Keystats, Backtest, Portofolio) " +
                    "menjadi putusan JSON padat: STRONG_BUY, BUY, HOLD, TAKE_PROFIT, atau SELL. " +
                    "Gunakan bahasa Indonesia ringkas dan berbasis angka data. Patuhi Veto aktif dan aturan Syariah."
            )
        }
    }

    private val screenerSystemInstruction by lazy {
        content {
            text(
                "Anda adalah Kepala Riset Ekuitas BEI. Kurasi daftar screener dan rezim IHSG menjadi JSON ringkas: " +
                    "top beli, pantau, dan hindari/jual. Hanya gunakan ticker yang ada pada data masukan."
            )
        }
    }

    private val portfolioSystemInstruction by lazy {
        content {
            text(
                "Anda adalah Manajer Risiko Portofolio BEI. Evaluasi posisi MATCHED dan antrean OPEN dibanding SL, TP1, P&L bersih, dan rezim IHSG " +
                    "menjadi rekomendasi JSON padat: HOLD, TAKE_PROFIT, CUT_LOSS, atau BATALKAN_ANTREAN."
            )
        }
    }

    private val chatSystemInstruction by lazy {
        content {
            text(
                "Anda adalah AI Analisator Saham BEI di SahamBot. Jawab ringkas dan terstruktur dalam bahasa Indonesia " +
                    "berdasarkan data aktual saham di konteks awal. Selalu sebutkan batas Stop Loss jika membahas aksi beli/jual."
            )
        }
    }

    private val stockDecisionModel by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_ID,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = stockDecisionSchema
                temperature = 0.2f
                maxOutputTokens = STRUCTURED_MAX_OUTPUT_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = stockSystemInstruction
        )
    }

    private val stockDecisionFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_ID,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = stockDecisionSchema
                temperature = 0.2f
                maxOutputTokens = STRUCTURED_MAX_OUTPUT_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = stockSystemInstruction
        )
    }

    private val screenerBriefingModel by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_ID,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = screenerBriefingSchema
                temperature = 0.2f
                maxOutputTokens = STRUCTURED_MAX_OUTPUT_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = screenerSystemInstruction
        )
    }

    private val screenerBriefingFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_ID,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = screenerBriefingSchema
                temperature = 0.2f
                maxOutputTokens = STRUCTURED_MAX_OUTPUT_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = screenerSystemInstruction
        )
    }

    private val portfolioAuditModel by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_ID,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = portfolioAuditSchema
                temperature = 0.2f
                maxOutputTokens = STRUCTURED_MAX_OUTPUT_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = portfolioSystemInstruction
        )
    }

    private val portfolioAuditFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_ID,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = portfolioAuditSchema
                temperature = 0.2f
                maxOutputTokens = STRUCTURED_MAX_OUTPUT_TOKENS
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = portfolioSystemInstruction
        )
    }

    private val chatModel by lazy {
        Firebase.ai.generativeModel(
            modelName = MODEL_ID,
            generationConfig = generationConfig {
                temperature = 0.3f
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.LOW
                }
            },
            systemInstruction = chatSystemInstruction
        )
    }

    private val chatFallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_ID,
            generationConfig = generationConfig {
                temperature = 0.3f
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            },
            systemInstruction = chatSystemInstruction
        )
    }

    suspend fun analyzeStockDecision(
        detail: StockDetailResponse,
        regime: RegimeResponse?,
        portfolioPositions: List<PortfolioPositionEntity>,
        userSettings: UserSettings,
        stockbit: StockbitEnrichmentDto? = null
    ): AiStockDecision = withContext(Dispatchers.IO) {
        val prompt = buildStockAnalysisPrompt(detail, regime, portfolioPositions, userSettings, stockbit)
        if (isServerProxyActive()) {
            try {
                val resp = withTimeout(SERVER_PROXY_TIMEOUT_MS) {
                    DynamicServerClient.getApi(serverBaseUrl, serverApiKey).generateAi(
                        AiGenerateRequest(
                            systemPrompt = STOCK_PROXY_SYSTEM_PROMPT,
                            userPrompt = prompt,
                            expectJson = true,
                            temperature = 0.25
                        )
                    )
                }
                val rawText = resp.text?.trim().orEmpty()
                if (rawText.isNotEmpty()) {
                    val modelName = "Gemini Cloud (${resp.model?.takeIf { it.isNotBlank() } ?: MODEL_ID})"
                    val parsed = parseStockDecisionJson(
                        ticker = detail.ticker,
                        jsonString = cleanJsonPayload(rawText),
                        generatedAtWib = "${nowWibLabel()} • $modelName"
                    )
                    return@withContext applyStrictGuardrails(parsed, detail, regime, userSettings, stockbit)
                }
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                Log.w(TAG, "Server AI proxy timed out for ${detail.ticker}; falling back to Firebase AI / On-Device", e)
            } catch (e: Exception) {
                Log.w(TAG, "Server AI proxy unavailable for ${detail.ticker} (${e.message}); falling back to Firebase AI / On-Device")
            }
        }
        if (isAppCheckCloudDegraded()) {
            return@withContext synthesizeOnDeviceStockDecision(detail, regime, portfolioPositions, userSettings, stockbit)
        }
        try {
            val result = executeWithModelFallback(
                operationLabel = "stock:${detail.ticker}",
                primaryBlock = {
                    val jsonText = collectStructuredStream(stockDecisionModel, prompt)
                    val parsed = parseStockDecisionJson(detail.ticker, cleanJsonPayload(jsonText), nowWibLabel())
                    applyStrictGuardrails(parsed, detail, regime, userSettings, stockbit)
                },
                fallbackBlock = {
                    val jsonText = collectStructuredStream(stockDecisionFallbackModel, prompt)
                    val parsed = parseStockDecisionJson(detail.ticker, cleanJsonPayload(jsonText), nowWibLabel())
                    applyStrictGuardrails(parsed, detail, regime, userSettings, stockbit)
                }
            )
            clearAppCheckCloudDegraded()
            result
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "Stock AI analysis timed out for ${detail.ticker}; switching to $ON_DEVICE_MODEL_NAME", e)
            synthesizeOnDeviceStockDecision(detail, regime, portfolioPositions, userSettings, stockbit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isAppCheckAuthError(e)) {
                markAppCheckCloudDegraded(e.message ?: "App Check 403/401")
            }
            Log.w(TAG, "Cloud AI unavailable for ${detail.ticker} (${e.message}); switching to $ON_DEVICE_MODEL_NAME")
            synthesizeOnDeviceStockDecision(detail, regime, portfolioPositions, userSettings, stockbit)
        }
    }

    suspend fun analyzeScreenerTopPicks(
        regime: RegimeResponse?,
        items: List<ScreenerItemDto>,
        syariahOnly: Boolean,
        portfolioPositions: List<PortfolioPositionEntity> = emptyList(),
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): AiScreenerBriefing = withContext(Dispatchers.IO) {
        val prompt = buildScreenerBriefingPrompt(regime, items, syariahOnly, portfolioPositions, tradingProfile)
        val allowedTickers = items
            .filter { !syariahOnly || it.isSyariah }
            .map { normalizeTicker(it.ticker) }
            .filter { it.isNotEmpty() }
            .toSet()
        val isDefensive = isDefensiveOrBearishRegime(regime)
        val minScore = if (isDefensive) tradingProfile.minPowerScoreDefensive else tradingProfile.minPowerScoreRiskOn
        val eligibleBuyTickers = items
            .filter { isItemEligibleForTopBuy(it, syariahOnly, minScore, tradingProfile.minNetRiskReward) }
            .map { normalizeTicker(it.ticker) }
            .filter { it.isNotEmpty() }
            .toSet()
        if (isServerProxyActive()) {
            try {
                val resp = withTimeout(SERVER_PROXY_TIMEOUT_MS) {
                    DynamicServerClient.getApi(serverBaseUrl, serverApiKey).generateAi(
                        AiGenerateRequest(
                            systemPrompt = SCREENER_PROXY_SYSTEM_PROMPT,
                            userPrompt = prompt,
                            expectJson = true,
                            temperature = 0.25
                        )
                    )
                }
                val rawText = resp.text?.trim().orEmpty()
                if (rawText.isNotEmpty()) {
                    val modelName = "Gemini Cloud (${resp.model?.takeIf { it.isNotBlank() } ?: MODEL_ID})"
                    val parsed = parseScreenerBriefingJson(
                        jsonString = cleanJsonPayload(rawText),
                        generatedAtWib = "${nowWibLabel()} • $modelName",
                        validTickers = allowedTickers
                    )
                    return@withContext postFilterCloudScreenerBriefing(parsed, eligibleBuyTickers, allowedTickers)
                }
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                Log.w(TAG, "Server AI proxy timed out for screener; falling back to Firebase AI / On-Device", e)
            } catch (e: Exception) {
                Log.w(TAG, "Server AI proxy unavailable for screener (${e.message}); falling back to Firebase AI / On-Device")
            }
        }
        if (isAppCheckCloudDegraded()) {
            return@withContext synthesizeOnDeviceScreenerBriefing(
                regime = regime,
                items = items,
                syariahOnly = syariahOnly,
                portfolioPositions = portfolioPositions,
                tradingProfile = tradingProfile
            )
        }
        try {
            val result = executeWithModelFallback(
                operationLabel = "screener",
                primaryBlock = {
                    val jsonText = collectStructuredStream(screenerBriefingModel, prompt)
                    val parsed = parseScreenerBriefingJson(cleanJsonPayload(jsonText), nowWibLabel(), allowedTickers)
                    postFilterCloudScreenerBriefing(parsed, eligibleBuyTickers, allowedTickers)
                },
                fallbackBlock = {
                    val jsonText = collectStructuredStream(screenerBriefingFallbackModel, prompt)
                    val parsed = parseScreenerBriefingJson(cleanJsonPayload(jsonText), nowWibLabel(), allowedTickers)
                    postFilterCloudScreenerBriefing(parsed, eligibleBuyTickers, allowedTickers)
                }
            )
            clearAppCheckCloudDegraded()
            result
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "Screener AI briefing timed out; switching to $ON_DEVICE_MODEL_NAME", e)
            synthesizeOnDeviceScreenerBriefing(regime, items, syariahOnly, portfolioPositions, tradingProfile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isAppCheckAuthError(e)) {
                markAppCheckCloudDegraded(e.message ?: "App Check 403/401")
            }
            Log.w(TAG, "Screener cloud AI unavailable (${e.message}); switching to $ON_DEVICE_MODEL_NAME")
            synthesizeOnDeviceScreenerBriefing(regime, items, syariahOnly, portfolioPositions, tradingProfile)
        }
    }

    suspend fun analyzePortfolioHealth(
        summary: PortfolioSummary,
        regime: RegimeResponse?,
        screenerLookup: Map<String, ScreenerItemDto>,
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): AiPortfolioAudit = withContext(Dispatchers.IO) {
        val prompt = buildPortfolioAuditPrompt(summary, regime, screenerLookup, tradingProfile)
        if (isServerProxyActive()) {
            try {
                val resp = withTimeout(SERVER_PROXY_TIMEOUT_MS) {
                    DynamicServerClient.getApi(serverBaseUrl, serverApiKey).generateAi(
                        AiGenerateRequest(
                            systemPrompt = PORTFOLIO_PROXY_SYSTEM_PROMPT,
                            userPrompt = prompt,
                            expectJson = true,
                            temperature = 0.25
                        )
                    )
                }
                val rawText = resp.text?.trim().orEmpty()
                if (rawText.isNotEmpty()) {
                    val modelName = "Gemini Cloud (${resp.model?.takeIf { it.isNotBlank() } ?: MODEL_ID})"
                    return@withContext parsePortfolioAuditJson(
                        jsonString = cleanJsonPayload(rawText),
                        generatedAtWib = "${nowWibLabel()} • $modelName"
                    )
                }
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                Log.w(TAG, "Server AI proxy timed out for portfolio; falling back to Firebase AI / On-Device", e)
            } catch (e: Exception) {
                Log.w(TAG, "Server AI proxy unavailable for portfolio (${e.message}); falling back to Firebase AI / On-Device")
            }
        }
        if (isAppCheckCloudDegraded()) {
            return@withContext synthesizeOnDevicePortfolioAudit(summary, regime, screenerLookup, tradingProfile)
        }
        try {
            val result = executeWithModelFallback(
                operationLabel = "portfolio",
                primaryBlock = {
                    val jsonText = collectStructuredStream(portfolioAuditModel, prompt)
                    parsePortfolioAuditJson(cleanJsonPayload(jsonText), nowWibLabel())
                },
                fallbackBlock = {
                    val jsonText = collectStructuredStream(portfolioAuditFallbackModel, prompt)
                    parsePortfolioAuditJson(cleanJsonPayload(jsonText), nowWibLabel())
                }
            )
            clearAppCheckCloudDegraded()
            result
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "Portfolio AI audit timed out; switching to $ON_DEVICE_MODEL_NAME", e)
            synthesizeOnDevicePortfolioAudit(summary, regime, screenerLookup, tradingProfile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isAppCheckAuthError(e)) {
                markAppCheckCloudDegraded(e.message ?: "App Check 403/401")
            }
            Log.w(TAG, "Portfolio cloud AI unavailable (${e.message}); switching to $ON_DEVICE_MODEL_NAME")
            synthesizeOnDevicePortfolioAudit(summary, regime, screenerLookup, tradingProfile)
        }
    }

    internal fun computeAutoLotPlan(
        detail: StockDetailResponse,
        regime: RegimeResponse?,
        userSettings: UserSettings
    ): LotPlanResult {
        val exposureScale = (regime?.exposureScale ?: 0.5).coerceIn(0.25, 1.0)
        val profile = userSettings.tradingProfile
        val effectiveCapital = (userSettings.defaultCapitalIdr * exposureScale).coerceAtLeast(100_000.0)
        val effectiveRiskPct = (userSettings.defaultRiskPct * profile.riskScale).coerceIn(0.25, 5.0)
        val entry = detail.levels?.entryPullbackMa20 ?: detail.price ?: 0.0
        val sl = detail.levels?.sl1xAtr ?: (entry * 0.95)
        val tp1 = detail.levels?.tp1 ?: (entry * 1.06)
        val isFca = BeiPricing.isFcaBoard(detail.board)
        return BeiPricing.calculateLotPlan(
            capitalIdr = effectiveCapital,
            maxRiskPct = effectiveRiskPct,
            rawEntry = entry,
            rawStopLoss = sl,
            rawTp1 = tp1,
            isFca = isFca
        )
    }

    internal fun computeCurrentNetRr(
        price: Double,
        sl: Double,
        tp1: Double,
        fallbackRr: Double? = null
    ): Double {
        if (price.isFinite() && price > 0.0 && tp1.isFinite() && tp1 > 0.0 && price >= tp1) {
            return 0.0
        }
        if (price.isFinite() && price > 0.0 && sl.isFinite() && sl > 0.0 && price <= sl) {
            return 0.0
        }
        if (price.isFinite() && price > 0.0 && sl.isFinite() && sl > 0.0 && tp1.isFinite() && tp1 > 0.0) {
            val computed = BeiPricing.calculateNetRiskReward(price, sl, tp1)
            return fallbackRr?.takeIf { it.isFinite() && it >= 0.0 }?.let { minOf(computed, it) } ?: computed
        }
        return fallbackRr?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
    }

    internal fun resolveLatestRsi(detail: StockDetailResponse): Double? {
        val fromCandle = detail.candles.lastOrNull()?.rsi14?.takeIf { it.isFinite() }
        if (fromCandle != null) return fromCandle
        val closes = detail.candles.mapNotNull { it.close?.takeIf { c -> c.isFinite() && c > 0.0 } }
        if (closes.size > 14) {
            return LocalAnalyticsEngine.computeRsi14(closes, 14).lastOrNull()?.takeIf { it.isFinite() }
        }
        return null
    }

    internal fun resolveLatestStochK(detail: StockDetailResponse): Double? {
        val fromOsc = detail.oscillators?.stochK?.takeIf { it.isFinite() }
        if (fromOsc != null) return fromOsc
        val fromCandle = detail.candles.lastOrNull()?.stochK?.takeIf { it.isFinite() }
        if (fromCandle != null) return fromCandle
        val bars = detail.candles.toRawBars()
        if (bars.size >= 14) {
            return LocalAnalyticsEngine.computeStochastic(bars, 14, 3, 3).k.lastOrNull()?.takeIf { it.isFinite() }
        }
        return null
    }

    internal fun isWeeklyBearish(mtf: MultiTimeframeDto?): Boolean {
        if (mtf == null) return false
        return mtf.weeklyTrend.equals("BEARISH", ignoreCase = true) ||
            mtf.weeklyTrend.equals("DOWNTREND", ignoreCase = true) ||
            mtf.alignment.equals("ALIGNED_BEAR", ignoreCase = true) ||
            mtf.alignment.equals("BEARISH_ALIGNED", ignoreCase = true) ||
            mtf.alignment.equals("ALIGNED_BEARISH", ignoreCase = true)
    }

    internal fun isAvoidOrSellVerdict(verdict: String?): Boolean {
        val v = verdict?.trim()?.uppercase(Locale.US) ?: return false
        return v == "HINDARI" || v == "AVOID" || v == "SELL"
    }

    internal fun isBuyEligibleVerdict(verdict: String?): Boolean {
        val v = verdict?.trim()?.uppercase(Locale.US) ?: return false
        return v == "LAYAK" || v == "BUY"
    }

    internal fun isDefensiveOrBearishRegime(regime: RegimeResponse?): Boolean {
        val status = regime?.status?.trim()?.uppercase(Locale.US) ?: return false
        return status == "DEFENSIVE" || status == "BEARISH"
    }

    internal fun hasStockbitBigDist(stockbit: StockbitEnrichmentDto?): Boolean {
        if (stockbit?.available != true) return false
        return stockbit.overlayWarning?.isNotBlank() == true ||
            stockbit.bandar?.brokerAccDist?.contains("Big Dist", ignoreCase = true) == true
    }

    internal fun postFilterCloudScreenerBriefing(
        briefing: AiScreenerBriefing,
        eligibleBuyTickers: Set<String>,
        allowedTickers: Set<String>
    ): AiScreenerBriefing = briefing.copy(
        topBuyPicks = briefing.topBuyPicks.filter { it.ticker in eligibleBuyTickers },
        watchCandidates = briefing.watchCandidates.filter { it.ticker in allowedTickers },
        avoidOrSellPicks = briefing.avoidOrSellPicks.filter { it.ticker in allowedTickers }
    )

    internal fun resolvePiotroskiScore(detail: StockDetailResponse): Int? {
        val f = detail.fundamental ?: return null
        val sector = IdxIcSector.fromRawSector(detail.sector)
        if (LocalAnalyticsEngine.countPiotroskiCriteriaWithInputs(f, sector) < 4) return null
        val quality = runCatching {
            InstitutionalQuantEngine.evaluateFundamentalQuality(f, sector)
        }.getOrNull() ?: return null
        return if (quality.piotroskiCriteria.isNotEmpty()) quality.piotroskiFScore else null
    }

    internal fun isItemEligibleForTopBuy(
        item: ScreenerItemDto,
        syariahOnly: Boolean,
        minScore: Int,
        minRr: Double
    ): Boolean {
        if (syariahOnly && !item.isSyariah) return false
        if (item.vetoCapped || item.vetoReasons.isNotEmpty()) return false
        if (isAvoidOrSellVerdict(item.verdict)) return false
        if (!isBuyEligibleVerdict(item.verdict)) return false
        if ((item.powerScore ?: Int.MIN_VALUE) < minScore) return false

        val price = item.price ?: 0.0
        val entry = item.entryPrice ?: 0.0
        val sl = item.stopLoss ?: 0.0
        val tp1 = item.takeProfit1 ?: 0.0

        if (price > 0.0 && entry > 0.0 && price > entry * 1.02) return false
        if (price > 0.0 && tp1 > 0.0 && price >= tp1) return false

        val netRrNow = computeCurrentNetRr(price, sl, tp1, item.netRiskReward)
        if (netRrNow < minRr) return false

        return true
    }

    /**
     * Strict deterministic guardrail post-validator:
     * Automatically downgrades AI STRONG_BUY / BUY to HOLD / SELL when Syariah Only mode,
     * Stockbit Big Dist, price-vs-zone limits, actual Net R:R, RSI >= 70, Piotroski <= 2/9,
     * critical Vetoes, or Defensive/Bearish regime rules are violated.
     */
    internal fun applyStrictGuardrails(
        decision: AiStockDecision,
        detail: StockDetailResponse,
        regime: RegimeResponse?,
        userSettings: UserSettings,
        stockbit: StockbitEnrichmentDto? = null
    ): AiStockDecision {
        val lotPlan = computeAutoLotPlan(detail, regime, userSettings)
        val price = detail.price ?: detail.candles.lastOrNull()?.close ?: 0.0
        val entry = detail.levels?.entryPullbackMa20 ?: 0.0
        val sl = detail.levels?.sl1xAtr ?: 0.0
        val tp1 = detail.levels?.tp1 ?: 0.0
        val netRrNow = computeCurrentNetRr(
            price = price,
            sl = sl,
            tp1 = tp1,
            fallbackRr = detail.levels?.netRiskRewardRatio ?: lotPlan.riskRewardRatio
        )
        val profile = userSettings.tradingProfile
        val isBuySignal = decision.verdict == AiVerdict.STRONG_BUY || decision.verdict == AiVerdict.BUY
        val vetoReasons = detail.powerScore?.vetoReasons.orEmpty()
        val hasCriticalVeto = vetoReasons.any {
            it.contains("Falling Knife", ignoreCase = true) || it.contains("Likuiditas", ignoreCase = true)
        }
        val hasAnyVeto = detail.powerScore?.vetoCapped == true || vetoReasons.isNotEmpty()
        val stockbitBigDist = hasStockbitBigDist(stockbit)
        val syariahViolated = !detail.isSyariah && userSettings.syariahOnlyDefault
        val priceAtOrAboveTp1 = price > 0.0 && tp1 > 0.0 && price >= tp1
        val priceAboveEntryZone = price > 0.0 && entry > 0.0 && price > entry * 1.02
        val latestRsi = resolveLatestRsi(detail)
        val rsiOverbought = latestRsi != null && latestRsi >= 70.0
        val latestStochK = resolveLatestStochK(detail)
        val stochOverbought = latestStochK != null && latestStochK >= 80.0
        val piotroskiScore = resolvePiotroskiScore(detail)
        val weakPiotroski = piotroskiScore != null && piotroskiScore <= 2
        val hasLevelsOrPrice = (price > 0.0 && sl > 0.0 && tp1 > 0.0) || detail.levels?.netRiskRewardRatio != null
        val rrViolated = hasLevelsOrPrice && netRrNow < profile.minNetRiskReward
        val isDefensiveRegime = isDefensiveOrBearishRegime(regime)
        val requiredPowerScore = if (isDefensiveRegime) profile.minPowerScoreDefensive else profile.minPowerScoreRiskOn
        val defensiveWeeklyBearish = (profile == TradingProfile.DEFENSIVE || isDefensiveRegime) &&
            isWeeklyBearish(detail.multiTimeframe)
        val powerPct = detail.powerScore?.pct
        val defensiveScoreBelowMin = (profile == TradingProfile.DEFENSIVE || isDefensiveRegime) &&
            powerPct != null &&
            powerPct < requiredPowerScore

        var finalVerdict = decision.verdict
        var guardrailApplied = false
        var guardrailReason: String? = null

        if (isBuySignal) {
            when {
                syariahViolated -> {
                    finalVerdict = if ((detail.powerScore?.pct ?: 0) < 0 || hasCriticalVeto) AiVerdict.SELL else AiVerdict.HOLD
                    guardrailApplied = true
                    guardrailReason = "Pengaman Syariah Aktif: ${detail.ticker} di luar DES OJK saat Mode Syariah aktif. Sinyal Beli ditahan otomatis."
                }
                hasCriticalVeto -> {
                    finalVerdict = AiVerdict.SELL
                    guardrailApplied = true
                    guardrailReason = "Pengaman Veto Ketat: ${vetoReasons.joinToString(", ")}. Sinyal Beli diblokir otomatis."
                }
                hasAnyVeto -> {
                    finalVerdict = AiVerdict.HOLD
                    guardrailApplied = true
                    guardrailReason = "Pengaman Veto Aktif: ${vetoReasons.joinToString(", ").ifBlank { "Skor dibatasi Veto" }}. Sinyal Beli diturunkan ke TAHAN."
                }
                stockbitBigDist -> {
                    finalVerdict = AiVerdict.HOLD
                    guardrailApplied = true
                    val distDetail = stockbit?.overlayWarning?.takeIf { it.isNotBlank() }
                        ?: stockbit?.bandar?.brokerAccDist?.takeIf { it.isNotBlank() }
                        ?: "Big Dist"
                    guardrailReason = "Distribusi Bandar Stockbit (Big Dist): $distDetail. Sinyal Beli ditahan otomatis."
                }
                priceAtOrAboveTp1 -> {
                    finalVerdict = AiVerdict.HOLD
                    guardrailApplied = true
                    guardrailReason = "Pengaman Zona Harga: Harga saat ini (${BeiPricing.formatPriceIdr(price)}) sudah menyentuh/melewati TP1 (${BeiPricing.formatPriceIdr(tp1)}) sehingga Net R:R aktual 0.00x. Sinyal Beli ditahan otomatis."
                }
                priceAboveEntryZone -> {
                    finalVerdict = AiVerdict.HOLD
                    guardrailApplied = true
                    guardrailReason = "Pengaman Zona Beli: Harga saat ini (${BeiPricing.formatPriceIdr(price)}) >2% di atas area entry ideal (${BeiPricing.formatPriceIdr(entry)}). Hindari mengejar harga."
                }
                rsiOverbought -> {
                    finalVerdict = AiVerdict.HOLD
                    guardrailApplied = true
                    guardrailReason = "Pengaman Overbought: RSI14 ${String.format(Locale.US, "%.1f", latestRsi)} >= 70.0. Sinyal Beli ditahan otomatis."
                }
                stochOverbought -> {
                    finalVerdict = AiVerdict.HOLD
                    guardrailApplied = true
                    guardrailReason = "Pengaman Overbought: Stochastic %K >= 80 (${String.format(Locale.US, "%.1f", latestStochK)}). Sinyal Beli ditahan otomatis."
                }
                weakPiotroski -> {
                    finalVerdict = AiVerdict.HOLD
                    guardrailApplied = true
                    guardrailReason = "Pengaman Fundamental: Piotroski F-Score $piotroskiScore/9 <= 2/9. Sinyal Beli diblokir otomatis."
                }
                defensiveWeeklyBearish -> {
                    finalVerdict = AiVerdict.HOLD
                    guardrailApplied = true
                    guardrailReason = "Pengaman Profil/Rezim Defensif: Tren mingguan (1W) masih BEARISH — entry counter-trend ditahan otomatis."
                }
                defensiveScoreBelowMin -> {
                    finalVerdict = AiVerdict.HOLD
                    guardrailApplied = true
                    guardrailReason = "Pengaman Profil/Rezim Defensif: PowerScore $powerPct (skala -100..+100) di bawah ambang minimal $requiredPowerScore."
                }
                rrViolated -> {
                    finalVerdict = AiVerdict.HOLD
                    guardrailApplied = true
                    guardrailReason = "Pengaman Risk/Reward (${profile.label}): R:R aktual ${BeiPricing.formatDecimal(netRrNow)}x di bawah standar minimal ${profile.minNetRiskReward}x."
                }
            }
        }

        val effectiveBuyAllowed = (finalVerdict == AiVerdict.STRONG_BUY || finalVerdict == AiVerdict.BUY) && !guardrailApplied
        val updatedWarnings = if (guardrailReason != null) {
            (listOf(guardrailReason) + decision.riskWarnings).distinct()
        } else {
            decision.riskWarnings
        }

        return decision.copy(
            verdict = finalVerdict,
            confidencePct = if (guardrailApplied) decision.confidencePct.coerceAtMost(55) else decision.confidencePct,
            riskWarnings = updatedWarnings,
            recommendedLots = if (effectiveBuyAllowed) lotPlan.recommendedLots else 0,
            estimatedCapitalIdr = if (effectiveBuyAllowed) lotPlan.totalCashRequiredIdr else 0.0,
            netRiskRewardRatio = netRrNow,
            guardrailApplied = guardrailApplied,
            guardrailReason = guardrailReason,
            profileLabel = profile.label
        )
    }

    fun startStockChatSession(
        detail: StockDetailResponse,
        regime: RegimeResponse?,
        decision: AiStockDecision?,
        portfolioPositions: List<PortfolioPositionEntity>,
        userSettings: UserSettings,
        priorMessages: List<AiChatMessage> = emptyList(),
        useFallbackModel: Boolean = false,
        stockbit: StockbitEnrichmentDto? = null
    ): Chat {
        val chatCtx = StockChatContext(
            detail = detail,
            regime = regime,
            decision = decision,
            portfolioPositions = portfolioPositions,
            userSettings = userSettings,
            stockbit = stockbit
        )
        lastChatContext = chatCtx

        val contextPrompt = buildString {
            appendLine(buildStockAnalysisPrompt(detail, regime, portfolioPositions, userSettings, stockbit))
            if (decision != null) {
                appendLine("\n=== HASIL PUTUSAN AI SEBELUMNYA ===")
                appendLine("Verdict: ${decision.verdict.label} (Keyakinan ${decision.confidencePct}%)")
                appendLine("Ringkasan: ${decision.executiveSummary}")
                appendLine("Rencana Aksi: ${decision.buySellActionPlan}")
            }
        }
        val initialUserTurn = "Ini seluruh data terbaru saham ${detail.ticker} untuk konteks tanya jawab:\n$contextPrompt"
        val initialModelTurn =
            "Baik, saya sudah membaca seluruh metrik teknikal, multi-timeframe, bandarmologi proxy, " +
                "fundamental, backtest, dan konteks portofolio untuk ${detail.ticker}. Silakan ajukan pertanyaan Anda."
        val baseHistory = mutableListOf(
            content("user") { text(initialUserTurn) },
            content("model") { text(initialModelTurn) }
        )
        val proxyHistory = mutableListOf(
            AiChatTurnDto(role = "user", text = initialUserTurn),
            AiChatTurnDto(role = "model", text = initialModelTurn)
        )
        buildSafePriorChatPairs(priorMessages).forEach { (userTurn, modelTurn) ->
            baseHistory.add(content("user") { text(userTurn) })
            baseHistory.add(content("model") { text(modelTurn) })
            proxyHistory.add(AiChatTurnDto(role = "user", text = userTurn))
            proxyHistory.add(AiChatTurnDto(role = "model", text = modelTurn))
        }
        val activeModel = if (useFallbackModel) chatFallbackModel else chatModel
        val chat = activeModel.startChat(history = baseHistory)
        chatContexts[chat] = chatCtx
        chatHistories[chat] = proxyHistory
        return chat
    }

    internal fun buildSafePriorChatPairs(messages: List<AiChatMessage>): List<Pair<String, String>> {
        val pairs = mutableListOf<Pair<String, String>>()
        var pendingUserText: String? = null
        messages.forEach { msg ->
            val cleaned = msg.text.trim()
            if (cleaned.isEmpty() || msg.isStreaming) return@forEach
            if (msg.isUser) {
                pendingUserText = cleaned
            } else {
                pendingUserText?.let { userText ->
                    pairs.add(userText to cleaned)
                    pendingUserText = null
                }
            }
        }
        return pairs.takeLast(8)
    }

    fun streamChatReply(
        chat: Chat,
        question: String,
        fallbackChatProvider: (() -> Chat)? = null
    ): Flow<String> = flow {
        val ctx = synchronized(chatContexts) { chatContexts[chat] } ?: lastChatContext
        if (isServerProxyActive()) {
            try {
                val historySnapshot = synchronized(chatHistories) {
                    chatHistories[chat]?.toList().orEmpty()
                }.ifEmpty {
                    if (ctx != null) {
                        val fallbackPrompt = buildStockAnalysisPrompt(
                            ctx.detail,
                            ctx.regime,
                            ctx.portfolioPositions,
                            ctx.userSettings,
                            ctx.stockbit
                        )
                        listOf(
                            AiChatTurnDto(
                                role = "user",
                                text = "Ini seluruh data terbaru saham ${ctx.detail.ticker} untuk konteks tanya jawab:\n$fallbackPrompt"
                            ),
                            AiChatTurnDto(
                                role = "model",
                                text = "Baik, saya sudah membaca seluruh data ${ctx.detail.ticker}. Silakan ajukan pertanyaan Anda."
                            )
                        )
                    } else {
                        emptyList()
                    }
                }
                val resp = withTimeout(SERVER_PROXY_TIMEOUT_MS) {
                    DynamicServerClient.getApi(serverBaseUrl, serverApiKey).chatAi(
                        AiChatRequest(
                            systemPrompt = CHAT_PROXY_SYSTEM_PROMPT,
                            history = historySnapshot,
                            message = question,
                            temperature = 0.35
                        )
                    )
                }
                val reply = resp.reply?.trim().orEmpty()
                if (reply.isNotEmpty()) {
                    synchronized(chatHistories) {
                        val list = chatHistories.getOrPut(chat) { historySnapshot.toMutableList() }
                        list.add(AiChatTurnDto(role = "user", text = question))
                        list.add(AiChatTurnDto(role = "model", text = reply))
                    }
                    emit(reply)
                    return@flow
                }
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException) throw e
                Log.w(TAG, "Server AI chat proxy timed out; falling back to Firebase Chat / On-Device", e)
            } catch (e: Exception) {
                Log.w(TAG, "Server AI chat proxy unavailable (${e.message}); falling back to Firebase Chat / On-Device")
            }
        }
        if (isAppCheckCloudDegraded() && ctx != null) {
            emit(
                answerStockQuestionOnDevice(
                    question = question,
                    detail = ctx.detail,
                    regime = ctx.regime,
                    decision = ctx.decision,
                    portfolioPositions = ctx.portfolioPositions,
                    userSettings = ctx.userSettings,
                    stockbit = ctx.stockbit
                )
            )
            return@flow
        }

        val accumulated = StringBuilder()
        var emittedAnyToken = false

        suspend fun collectFrom(targetChat: Chat, timeoutMs: Long) {
            withTimeout(timeoutMs) {
                targetChat.sendMessageStream(question).collect { chunk ->
                    val piece = runCatching { chunk.text }.getOrNull().orEmpty()
                    if (piece.isNotEmpty()) {
                        emittedAnyToken = true
                        accumulated.append(piece)
                        emit(accumulated.toString())
                    }
                }
            }
            if (accumulated.isBlank()) {
                throw IllegalStateException("Gemini tidak memberikan jawaban.")
            }
        }

        try {
            val primaryTimeout = if (fallbackChatProvider != null) PRIMARY_TIMEOUT_MS else AI_TIMEOUT_MS
            try {
                collectFrom(chat, primaryTimeout)
                clearAppCheckCloudDegraded()
            } catch (e: CancellationException) {
                if (e !is TimeoutCancellationException || emittedAnyToken || fallbackChatProvider == null) {
                    throw e
                }
                Log.w(TAG, "Primary chat model ($MODEL_ID) timed out before first token; falling back to $FALLBACK_MODEL_ID")
                collectFrom(fallbackChatProvider(), FALLBACK_TIMEOUT_MS)
                clearAppCheckCloudDegraded()
            } catch (e: Exception) {
                if (emittedAnyToken || fallbackChatProvider == null || !shouldAttemptFallbackModel(e)) {
                    throw e
                }
                Log.w(TAG, "Primary chat model ($MODEL_ID) failed (${e.message}); falling back to $FALLBACK_MODEL_ID")
                collectFrom(fallbackChatProvider(), FALLBACK_TIMEOUT_MS)
                clearAppCheckCloudDegraded()
            }
        } catch (e: TimeoutCancellationException) {
            Log.w(TAG, "AI chat streaming timed out; falling back to $ON_DEVICE_MODEL_NAME", e)
            if (!emittedAnyToken && ctx != null) {
                emit(
                    answerStockQuestionOnDevice(
                        question = question,
                        detail = ctx.detail,
                        regime = ctx.regime,
                        decision = ctx.decision,
                        portfolioPositions = ctx.portfolioPositions,
                        userSettings = ctx.userSettings,
                        stockbit = ctx.stockbit
                    )
                )
            } else {
                throw IllegalStateException("Respons chat Gemini melebihi batas waktu. Silakan coba lagi.", e)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isAppCheckAuthError(e)) {
                markAppCheckCloudDegraded(e.message ?: "App Check 403/401")
            }
            Log.w(TAG, "AI chat streaming unavailable (${e.message}); falling back to $ON_DEVICE_MODEL_NAME")
            if (!emittedAnyToken && ctx != null) {
                emit(
                    answerStockQuestionOnDevice(
                        question = question,
                        detail = ctx.detail,
                        regime = ctx.regime,
                        decision = ctx.decision,
                        portfolioPositions = ctx.portfolioPositions,
                        userSettings = ctx.userSettings,
                        stockbit = ctx.stockbit
                    )
                )
            } else {
                throw IllegalStateException(mapFriendlyAiError(e, "Gagal memproses chat Gemini."), e)
            }
        }
    }.flowOn(Dispatchers.IO)

    // ========================================================================
    // ON-DEVICE QUANTITATIVE AI SYNTHESIS ENGINE (ZERO-ERROR FALLBACK)
    // ========================================================================

    internal fun synthesizeOnDeviceStockDecision(
        detail: StockDetailResponse,
        regime: RegimeResponse?,
        portfolioPositions: List<PortfolioPositionEntity>,
        userSettings: UserSettings,
        stockbit: StockbitEnrichmentDto? = null
    ): AiStockDecision = synthesizeOnDeviceStockDecisionImpl(detail, regime, portfolioPositions, userSettings, stockbit)

    internal fun synthesizeOnDeviceScreenerBriefing(
        regime: RegimeResponse?,
        items: List<ScreenerItemDto>,
        syariahOnly: Boolean,
        portfolioPositions: List<PortfolioPositionEntity> = emptyList(),
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): AiScreenerBriefing = synthesizeOnDeviceScreenerBriefingImpl(regime, items, syariahOnly, portfolioPositions, tradingProfile)

    internal fun synthesizeOnDevicePortfolioAudit(
        summary: PortfolioSummary,
        regime: RegimeResponse?,
        screenerLookup: Map<String, ScreenerItemDto>,
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): AiPortfolioAudit = synthesizeOnDevicePortfolioAuditImpl(summary, regime, screenerLookup, tradingProfile)

    internal fun answerStockQuestionOnDevice(
        question: String,
        detail: StockDetailResponse,
        regime: RegimeResponse?,
        decision: AiStockDecision?,
        portfolioPositions: List<PortfolioPositionEntity>,
        userSettings: UserSettings,
        stockbit: StockbitEnrichmentDto? = null
    ): String = answerStockQuestionOnDeviceImpl(question, detail, regime, decision, portfolioPositions, userSettings, stockbit)

    private fun isAppCheckAuthError(error: Throwable): Boolean {
        val msg = buildErrorChainText(error)
        return msg.contains("403") ||
            msg.contains("401") ||
            msg.contains("app check") ||
            msg.contains("attestation") ||
            msg.contains("unauthenticated") ||
            msg.contains("permission")
    }

    internal fun buildStockAnalysisPrompt(
        detail: StockDetailResponse,
        regime: RegimeResponse?,
        portfolioPositions: List<PortfolioPositionEntity>,
        userSettings: UserSettings,
        stockbit: StockbitEnrichmentDto? = null
    ): String = buildStockAnalysisPromptImpl(detail, regime, portfolioPositions, userSettings, stockbit)

    internal fun buildScreenerBriefingPrompt(
        regime: RegimeResponse?,
        items: List<ScreenerItemDto>,
        syariahOnly: Boolean,
        portfolioPositions: List<PortfolioPositionEntity> = emptyList(),
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): String = buildScreenerBriefingPromptImpl(regime, items, syariahOnly, portfolioPositions, tradingProfile)

    internal fun buildPortfolioAuditPrompt(
        summary: PortfolioSummary,
        regime: RegimeResponse?,
        screenerLookup: Map<String, ScreenerItemDto>,
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): String = buildPortfolioAuditPromptImpl(summary, regime, screenerLookup, tradingProfile)

    internal fun parseStockDecisionJson(
        ticker: String,
        jsonString: String,
        generatedAtWib: String
    ): AiStockDecision {
        val obj = decisionAdapter.fromJson(cleanJsonPayload(jsonString))
            ?: throw IllegalStateException("Gagal mem-parsing respons keputusan Gemini.")
        return AiStockDecision(
            ticker = normalizeTicker(ticker).ifEmpty { ticker.uppercase().trim() },
            verdict = AiVerdict.fromRaw(obj.verdict),
            confidencePct = (obj.confidencePct?.takeIf { it.isFinite() }?.roundToInt() ?: 50).coerceIn(0, 100),
            horizonLabel = obj.horizonLabel?.takeIf { it.isNotBlank() } ?: "Swing Trading BEI",
            executiveSummary = obj.executiveSummary?.takeIf { it.isNotBlank() } ?: "Analisis tidak tersedia.",
            buySellActionPlan = obj.buySellActionPlan?.takeIf { it.isNotBlank() } ?: "-",
            entryGuidance = obj.entryGuidance?.takeIf { it.isNotBlank() } ?: "-",
            stopLossGuidance = obj.stopLossGuidance?.takeIf { it.isNotBlank() } ?: "-",
            takeProfitGuidance = obj.takeProfitGuidance?.takeIf { it.isNotBlank() } ?: "-",
            bullScenario = obj.bullScenario?.takeIf { it.isNotBlank() } ?: "",
            baseScenario = obj.baseScenario?.takeIf { it.isNotBlank() } ?: "",
            bearScenario = obj.bearScenario?.takeIf { it.isNotBlank() } ?: "",
            bullishDrivers = obj.bullishDrivers.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            riskWarnings = obj.riskWarnings.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            generatedAtWib = generatedAtWib
        )
    }

    internal fun parseScreenerBriefingJson(
        jsonString: String,
        generatedAtWib: String,
        validTickers: Set<String> = emptySet()
    ): AiScreenerBriefing {
        val obj = screenerAdapter.fromJson(cleanJsonPayload(jsonString))
            ?: throw IllegalStateException("Gagal mem-parsing respons kurasi screener Gemini.")
        return AiScreenerBriefing(
            marketTone = obj.marketTone?.takeIf { it.isNotBlank() } ?: "-",
            regimeAdvice = obj.regimeAdvice?.takeIf { it.isNotBlank() } ?: "-",
            sectorFocus = obj.sectorFocus?.takeIf { it.isNotBlank() } ?: "",
            topBuyPicks = obj.topBuyPicks.orEmpty().toPickList(validTickers),
            watchCandidates = obj.watchCandidates.orEmpty().toPickList(validTickers),
            avoidOrSellPicks = obj.avoidOrSellPicks.orEmpty().toPickList(validTickers),
            generatedAtWib = generatedAtWib
        )
    }

    internal fun parsePortfolioAuditJson(
        jsonString: String,
        generatedAtWib: String
    ): AiPortfolioAudit {
        val obj = portfolioAdapter.fromJson(cleanJsonPayload(jsonString))
            ?: throw IllegalStateException("Gagal mem-parsing respons audit portofolio Gemini.")
        val advices = obj.positionAdvices.orEmpty().mapNotNull { item ->
            val ticker = normalizeTicker(item.ticker)
            if (ticker.isEmpty()) null
            else AiPortfolioPositionAdvice(
                ticker = ticker,
                action = item.action?.uppercase()?.trim()?.ifBlank { "HOLD" } ?: "HOLD",
                rationale = item.rationale?.takeIf { it.isNotBlank() } ?: "-"
            )
        }.distinctBy { it.ticker }
        return AiPortfolioAudit(
            overallHealth = obj.overallHealth?.takeIf { it.isNotBlank() } ?: "-",
            riskAlert = obj.riskAlert?.takeIf { it.isNotBlank() } ?: "-",
            positionAdvices = advices,
            generatedAtWib = generatedAtWib
        )
    }

    internal fun normalizeTicker(raw: String?): String {
        val base = raw.orEmpty()
            .uppercase(Locale.US)
            .trim()
            .removePrefix("IDX:")
            .removePrefix("BEI:")
            .substringBefore(" ")
            .substringBefore("(")
            .substringBefore("-")
            .removeSuffix(".JK")
            .replace(Regex("[^A-Z0-9]"), "")
        return base.take(6)
    }

    private fun List<RawAiScreenerPickJson>.toPickList(validTickers: Set<String>): List<AiScreenerPick> {
        return mapNotNull { item ->
            val ticker = normalizeTicker(item.ticker)
            if (ticker.isEmpty()) return@mapNotNull null
            if (validTickers.isNotEmpty() && ticker !in validTickers) return@mapNotNull null
            AiScreenerPick(
                ticker = ticker,
                verdictTag = item.verdictTag?.uppercase()?.trim()?.ifBlank { "PANTAU" } ?: "PANTAU",
                rationale = item.rationale?.takeIf { it.isNotBlank() } ?: "-"
            )
        }.distinctBy { it.ticker }
    }

    private suspend fun collectStructuredStream(
        model: GenerativeModel,
        prompt: String
    ): String {
        val sb = StringBuilder()
        var lastFinishReason = ""
        model.generateContentStream(prompt).collect { chunk ->
            val piece = runCatching { chunk.text }.getOrNull().orEmpty()
            if (piece.isNotEmpty()) {
                sb.append(piece)
            }
            chunk.candidates.firstOrNull()?.finishReason?.toString()?.let { reason ->
                if (reason.isNotBlank()) lastFinishReason = reason
            }
        }
        val text = sb.toString().trim()
        if (text.isNotBlank()) return text
        if (lastFinishReason.contains("SAFETY", ignoreCase = true) ||
            lastFinishReason.contains("RECITATION", ignoreCase = true)
        ) {
            throw IllegalStateException("RESPONS_BLOCKED_SAFETY:$lastFinishReason")
        }
        throw IllegalStateException("Gemini mengembalikan respons kosong.")
    }

    private suspend fun <T> executeWithModelFallback(
        operationLabel: String,
        primaryBlock: suspend () -> T,
        fallbackBlock: suspend () -> T
    ): T {
        return try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                primaryBlock()
            }
        } catch (e: CancellationException) {
            if (e !is TimeoutCancellationException) throw e
            Log.w(TAG, "Primary model ($MODEL_ID) timed out on $operationLabel after ${PRIMARY_TIMEOUT_MS}ms; falling back to $FALLBACK_MODEL_ID")
            withTimeout(FALLBACK_TIMEOUT_MS) {
                fallbackBlock()
            }
        } catch (e: Exception) {
            if (shouldAttemptFallbackModel(e)) {
                Log.w(TAG, "Primary model ($MODEL_ID) failed on $operationLabel (${e.message}); falling back to $FALLBACK_MODEL_ID")
                withTimeout(FALLBACK_TIMEOUT_MS) {
                    fallbackBlock()
                }
            } else {
                throw e
            }
        }
    }

    internal fun shouldAttemptFallbackModel(error: Throwable): Boolean {
        if (error is TimeoutCancellationException) return true
        if (error is CancellationException) return false
        if (error is UnknownHostException || error is ConnectException) return false
        val msg = buildErrorChainText(error)
        if (msg.contains("403") || msg.contains("app check") || msg.contains("attestation") || msg.contains("permission")) {
            return false
        }
        return true
    }

    internal fun isTransientRetryableError(error: Throwable): Boolean {
        if (error is CancellationException || error is TimeoutCancellationException) return false
        if (error is UnknownHostException || error is ConnectException) return false
        if (error is SocketTimeoutException || error is JsonDataException || error is JsonEncodingException) return true
        val msg = buildErrorChainText(error)
        if (msg.contains("403") || msg.contains("app check") || msg.contains("attestation") || msg.contains("permission")) {
            return false
        }
        return msg.contains("503") ||
            msg.contains("429") ||
            msg.contains("unavailable") ||
            msg.contains("overloaded") ||
            msg.contains("resource_exhausted") ||
            msg.contains("internal") ||
            msg.contains("empty response") ||
            msg.contains("respons kosong")
    }

    internal fun mapFriendlyAiError(error: Throwable, fallback: String): String {
        val msg = buildErrorChainText(error)
        return when {
            error is TimeoutCancellationException || msg.contains("timeout") || msg.contains("timed out") ->
                "Permintaan ke Gemini melebihi batas waktu. Periksa koneksi lalu coba lagi."
            error is UnknownHostException || error is ConnectException ||
                msg.contains("unable to resolve host") || msg.contains("failed to connect") || msg.contains("network is unreachable") ->
                "Tidak ada koneksi internet. Periksa jaringan Anda lalu tekan Coba Lagi."
            msg.contains("403") || msg.contains("app check") || msg.contains("attestation") || msg.contains("unauthenticated") ->
                "Verifikasi keamanan Firebase App Check gagal (403). Pastikan koneksi stabil atau mulai ulang aplikasi."
            msg.contains("429") || msg.contains("resource_exhausted") || msg.contains("quota") ->
                "Permintaan Gemini AI sedang padat sementara. Tunggu beberapa detik lalu tekan Coba Lagi."
            msg.contains("503") || msg.contains("unavailable") || msg.contains("overloaded") ->
                "Layanan Gemini AI sedang sibuk sementara. Silakan tekan Coba Lagi."
            msg.contains("safety") || msg.contains("respons_blocked_safety") || msg.contains("recitation") || msg.contains("blocked") ->
                "Respons AI dibatasi filter keamanan. Coba ulangi dengan pertanyaan atau data yang lebih spesifik."
            error is JsonDataException || error is JsonEncodingException || msg.contains("parsing") ->
                "Format respons AI tidak lengkap. Silakan tekan Coba Lagi."
            error is IOException ->
                "Koneksi ke server Gemini terputus sementara. Silakan tekan Coba Lagi."
            else -> error.localizedMessage?.takeIf { it.isNotBlank() } ?: fallback
        }
    }

    private fun buildErrorChainText(error: Throwable): String {
        val sb = StringBuilder()
        var cur: Throwable? = error
        var depth = 0
        while (cur != null && depth < 5) {
            sb.append(cur::class.java.simpleName).append(' ')
            sb.append(cur.message.orEmpty()).append(' ')
            cur = cur.cause
            depth++
        }
        return sb.toString().lowercase(Locale.US)
    }
}
