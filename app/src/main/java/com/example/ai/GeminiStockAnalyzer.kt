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
private const val ON_DEVICE_MODEL_NAME = "SahamBot Quant-AI Engine (On-Device)"
private const val SERVER_PROXY_TIMEOUT_MS = 45_000L
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L
private const val AI_TIMEOUT_MS = 60_000L
private const val STRUCTURED_MAX_OUTPUT_TOKENS = 4096

private const val STOCK_PROXY_SYSTEM_PROMPT =
    "Anda adalah Senior Analis Kuantitatif saham BEI/IDX. " +
        "Sintesis data (Rezim IHSG, 5 Pilar, PowerScore, Veto, Entry/SL/TP BEI, MTF 1W+1D, Osilator, Bandarmologi Proxy & Live Stockbit, Fundamental/Keystats, Backtest, Portofolio) " +
        "menjadi satu objek JSON valid dengan key persis: verdict (STRONG_BUY|BUY|HOLD|TAKE_PROFIT|SELL), confidencePct (integer 0-100), " +
        "horizonLabel, executiveSummary, buySellActionPlan, entryGuidance, stopLossGuidance, takeProfitGuidance, " +
        "bullScenario, baseScenario, bearScenario, bullishDrivers (array maks 3 string), riskWarnings (array maks 3 string). " +
        "Gunakan bahasa Indonesia ringkas dan berbasis angka data. Patuhi Veto aktif dan aturan Syariah."

private const val SCREENER_PROXY_SYSTEM_PROMPT =
    "Anda adalah Kepala Riset Ekuitas BEI. Kurasi daftar screener dan rezim IHSG menjadi satu objek JSON valid dengan key persis: " +
        "marketTone, regimeAdvice, sectorFocus, topBuyPicks, watchCandidates, avoidOrSellPicks " +
        "(masing-masing array maks 3 objek berisi ticker, verdictTag, rationale). Hanya gunakan ticker yang ada pada data masukan."

private const val PORTFOLIO_PROXY_SYSTEM_PROMPT =
    "Anda adalah Manajer Risiko Portofolio BEI. Evaluasi posisi MATCHED dan antrean OPEN dibanding SL, TP1, P&L bersih, dan rezim IHSG " +
        "menjadi satu objek JSON valid dengan key persis: overallHealth, riskAlert, positionAdvices " +
        "(array objek berisi ticker, action [HOLD|TAKE_PROFIT|CUT_LOSS|BATALKAN_ANTREAN], rationale)."

private const val CHAT_PROXY_SYSTEM_PROMPT =
    "Anda adalah AI Analisator Saham BEI di SahamBot. Jawab ringkas dan terstruktur dalam bahasa Indonesia " +
        "berdasarkan data aktual saham di konteks awal. Selalu sebutkan batas Stop Loss jika membahas aksi beli/jual." 

@JsonClass(generateAdapter = true)
internal data class RawAiStockDecisionJson(
    val verdict: String? = null,
    val confidencePct: Double? = null,
    val horizonLabel: String? = null,
    val executiveSummary: String? = null,
    val buySellActionPlan: String? = null,
    val entryGuidance: String? = null,
    val stopLossGuidance: String? = null,
    val takeProfitGuidance: String? = null,
    val bullScenario: String? = null,
    val baseScenario: String? = null,
    val bearScenario: String? = null,
    val bullishDrivers: List<String>? = null,
    val riskWarnings: List<String>? = null
)

@JsonClass(generateAdapter = true)
internal data class RawAiScreenerPickJson(
    val ticker: String? = null,
    val verdictTag: String? = null,
    val rationale: String? = null
)

@JsonClass(generateAdapter = true)
internal data class RawAiScreenerBriefingJson(
    val marketTone: String? = null,
    val regimeAdvice: String? = null,
    val sectorFocus: String? = null,
    val topBuyPicks: List<RawAiScreenerPickJson>? = null,
    val watchCandidates: List<RawAiScreenerPickJson>? = null,
    val avoidOrSellPicks: List<RawAiScreenerPickJson>? = null
)

@JsonClass(generateAdapter = true)
internal data class RawAiPortfolioAdviceJson(
    val ticker: String? = null,
    val action: String? = null,
    val rationale: String? = null
)

@JsonClass(generateAdapter = true)
internal data class RawAiPortfolioAuditJson(
    val overallHealth: String? = null,
    val riskAlert: String? = null,
    val positionAdvices: List<RawAiPortfolioAdviceJson>? = null
)

private data class StockChatContext(
    val detail: StockDetailResponse,
    val regime: RegimeResponse?,
    val decision: AiStockDecision?,
    val portfolioPositions: List<PortfolioPositionEntity>,
    val userSettings: UserSettings,
    val stockbit: StockbitEnrichmentDto? = null
)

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

    private fun resolveLatestRsi(detail: StockDetailResponse): Double? {
        val fromCandle = detail.candles.lastOrNull()?.rsi14?.takeIf { it.isFinite() }
        if (fromCandle != null) return fromCandle
        val closes = detail.candles.mapNotNull { it.close?.takeIf { c -> c.isFinite() && c > 0.0 } }
        if (closes.size > 14) {
            return LocalAnalyticsEngine.computeRsi14(closes, 14).lastOrNull()?.takeIf { it.isFinite() }
        }
        return null
    }

    private fun resolveLatestStochK(detail: StockDetailResponse): Double? {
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

    private fun resolvePiotroskiScore(detail: StockDetailResponse): Int? {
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
    ): AiStockDecision {
        val ticker = normalizeTicker(detail.ticker).ifEmpty { detail.ticker.uppercase(Locale.US).trim() }
        val profile = userSettings.tradingProfile
        val lotPlan = computeAutoLotPlan(detail, regime, userSettings)
        val bars = detail.candles.toRawBars()
        val sector = IdxIcSector.fromRawSector(detail.sector)
        val price = detail.price ?: bars.lastOrNull()?.close ?: 0.0

        val fairValue = SevenLayerProEngine.computeFairValue(price.takeIf { it > 0.0 }, detail.fundamental, sector)
        val forensic = SevenLayerProEngine.runForensicAudit(detail.fundamental, sector)
        val vcpPivot = if (bars.size >= 15) {
            SevenLayerProEngine.computeVcpAndPivot(bars, detail.oscillators?.isBollingerSqueeze == true)
        } else null
        val instReport: InstitutionalQuantReport? = if (bars.size >= 15) {
            runCatching {
                InstitutionalQuantEngine.analyze(
                    ticker = ticker,
                    bars = bars,
                    fundamental = detail.fundamental,
                    sector = sector,
                    currentPrice = price.takeIf { it > 0.0 },
                    capitalIdr = userSettings.defaultCapitalIdr,
                    winRatePct = detail.backtest?.winRatePct,
                    isFca = BeiPricing.isFcaBoard(detail.board)
                )
            }.getOrNull()
        } else null
        val qualityOnly = instReport?.quality ?: detail.fundamental?.let {
            runCatching { InstitutionalQuantEngine.evaluateFundamentalQuality(it, sector) }.getOrNull()
        }
        val valuationOnly = instReport?.valuation ?: detail.fundamental?.let {
            runCatching { InstitutionalQuantEngine.evaluateIntrinsicValuation(price.takeIf { p -> p > 0.0 }, it, sector) }.getOrNull()
        }

        val ps = detail.powerScore
        val powerPct = ps?.pct ?: 0
        val vetoReasons = ps?.vetoReasons.orEmpty()
        val hasCriticalVeto = vetoReasons.any {
            it.contains("Falling Knife", ignoreCase = true) || it.contains("Likuiditas", ignoreCase = true)
        }
        val hasAnyVeto = ps?.vetoCapped == true || vetoReasons.isNotEmpty()
        val isDefensiveRegime = isDefensiveOrBearishRegime(regime)
        val minPowerScore = if (isDefensiveRegime) profile.minPowerScoreDefensive else profile.minPowerScoreRiskOn
        val lv = detail.levels
        val entryLevel = lv?.entryPullbackMa20 ?: 0.0
        val slLevel = lv?.sl1xAtr ?: 0.0
        val tp1Level = lv?.tp1 ?: 0.0
        val netRr = computeCurrentNetRr(price, slLevel, tp1Level, lv?.netRiskRewardRatio ?: lotPlan.riskRewardRatio)
        val syariahViolated = !detail.isSyariah && userSettings.syariahOnlyDefault
        val stockbitBigDist = hasStockbitBigDist(stockbit)
        val priceAboveEntryZone = price > 0.0 && entryLevel > 0.0 && price > entryLevel * 1.02
        val priceAtOrAboveTp1 = price > 0.0 && tp1Level > 0.0 && price >= tp1Level
        val latestRsi = resolveLatestRsi(detail)
        val rsiOverbought = latestRsi != null && latestRsi >= 70.0
        val latestStochK = resolveLatestStochK(detail)
        val stochOverbought = latestStochK != null && latestStochK >= 80.0
        val hasEnoughPiotroskiInputs = LocalAnalyticsEngine.countPiotroskiCriteriaWithInputs(detail.fundamental, sector) >= 4
        val piotroskiScore = if (hasEnoughPiotroskiInputs) {
            qualityOnly?.takeIf { it.piotroskiCriteria.isNotEmpty() }?.piotroskiFScore
                ?: resolvePiotroskiScore(detail)
        } else null
        val weakPiotroski = piotroskiScore != null && piotroskiScore <= 2
        val defensiveWeeklyBearish = (profile == TradingProfile.DEFENSIVE || isDefensiveRegime) &&
            isWeeklyBearish(detail.multiTimeframe)
        val strictBuyAllowed = !syariahViolated &&
            !hasAnyVeto &&
            !stockbitBigDist &&
            !defensiveWeeklyBearish &&
            !priceAboveEntryZone &&
            !priceAtOrAboveTp1 &&
            !rsiOverbought &&
            !stochOverbought &&
            !weakPiotroski &&
            netRr >= profile.minNetRiskReward
        val mtf = detail.multiTimeframe
        val osc = detail.oscillators
        val bandar = detail.bandarmologi
        val bt = detail.backtest
        val pillars = detail.pillarScores

        val mtfAlignedBullish = mtf?.alignment.equals("BULLISH_ALIGNED", ignoreCase = true) ||
            mtf?.alignment.equals("ALIGNED_BULLISH", ignoreCase = true) ||
            mtf?.alignment.equals("ALIGNED_BULL", ignoreCase = true)
        val mtfAlignedBearish = mtf?.alignment.equals("BEARISH_ALIGNED", ignoreCase = true) ||
            mtf?.alignment.equals("ALIGNED_BEARISH", ignoreCase = true) ||
            mtf?.alignment.equals("ALIGNED_BEAR", ignoreCase = true)
        val bandarAccum = bandar?.phase?.contains("AKUMULASI", ignoreCase = true) == true
        val bandarDistrib = bandar?.phase?.contains("DISTRIBUSI", ignoreCase = true) == true

        val matchedPos = portfolioPositions.firstOrNull {
            it.ticker.equals(ticker, ignoreCase = true) && it.status.equals("MATCHED", ignoreCase = true)
        }
        val matchedPnl = matchedPos?.let { pos ->
            BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, price.takeIf { it > 0.0 } ?: pos.entryPrice)
        }

        val rawVerdict = when {
            matchedPos != null && price > 0.0 && matchedPos.stopLoss > 0.0 && price <= matchedPos.stopLoss ->
                AiVerdict.SELL
            matchedPos != null && price > 0.0 && matchedPos.takeProfit1 > 0.0 && price >= matchedPos.takeProfit1 ->
                AiVerdict.TAKE_PROFIT
            matchedPos != null && (matchedPnl?.second ?: 0.0) >= 8.0 && (bandarDistrib || osc?.stochZone.equals("OVERBOUGHT", ignoreCase = true)) ->
                AiVerdict.TAKE_PROFIT
            hasCriticalVeto || powerPct <= -15 || (ps?.vetoCapped == true && powerPct < 0) ->
                AiVerdict.SELL
            strictBuyAllowed &&
                powerPct >= (minPowerScore + 18).coerceAtMost(82) &&
                (mtfAlignedBullish || bandarAccum || (instReport?.institutionalScore ?: 0) >= 70) ->
                AiVerdict.STRONG_BUY
            strictBuyAllowed &&
                powerPct >= minPowerScore ->
                AiVerdict.BUY
            else -> AiVerdict.HOLD
        }

        val baseConfidence = buildConfidenceScore(
            powerPct = powerPct,
            pillars = pillars,
            instScore = instReport?.institutionalScore,
            mtfAlignedBullish = mtfAlignedBullish,
            mtfAlignedBearish = mtfAlignedBearish,
            winRatePct = bt?.winRatePct,
            hasAnyVeto = hasAnyVeto
        )

        val horizonLabel = when (rawVerdict) {
            AiVerdict.STRONG_BUY, AiVerdict.BUY -> when (profile) {
                TradingProfile.DEFENSIVE -> "Defensif 7-21 Hari"
                TradingProfile.SWING -> "Swing 5-14 Hari"
                TradingProfile.AGGRESSIVE -> "Momentum 2-7 Hari"
            }
            AiVerdict.TAKE_PROFIT -> "Realisasi Profit Bertahap"
            AiVerdict.SELL -> "Proteksi Modal / Hindari"
            AiVerdict.HOLD -> "Tunggu Konfirmasi & R:R Ideal"
        }

        val entryPrice = lv?.entryPullbackMa20 ?: price
        val slPrice = lv?.sl1xAtr ?: (entryPrice * 0.95)
        val tp1Price = lv?.tp1 ?: (entryPrice * 1.06)
        val tp2Price = lv?.tp2 ?: (entryPrice * 1.12)
        val bepPrice = lv?.bepAfterTp1
        val chandelierPrice = lv?.trailingStopChandelier

        val executiveSummary = buildString {
            append("$ticker (${BeiPricing.formatPriceIdr(price.takeIf { it > 0.0 })}, ${BeiPricing.formatPercent(detail.changePercent)}) ")
            append("mencatat PowerScore $powerPct/100 (${ps?.rating ?: "NETRAL"})")
            if (pillars != null) {
                append(" dengan pilar dominan ${pillars.dominantSignal ?: "Tren & MTF"} ")
                append("(Tren ${pillars.trendMtf}, Mom ${pillars.momentum}, Bandar ${pillars.bandarmologi}, Fund ${pillars.fundamental}, R:R ${pillars.riskReward}). ")
            } else {
                append(". ")
            }
            if (mtf != null || bandar != null) {
                val mtfTxt = mtf?.let { "MTF 1W=${it.weeklyTrend ?: "-"}/1D=${it.dailyTrend ?: "-"}" }
                val bandarTxt = bandar?.let { "aliran dana ${it.phase ?: "-"} (CMF20 ${fmt(it.cmf20)})" }
                append(listOfNotNull(mtfTxt, bandarTxt).joinToString(" didukung ") + ". ")
            }
            val instBits = mutableListOf<String>()
            qualityOnly?.let { instBits.add("Piotroski F-Score ${it.piotroskiFScore}/9 (${it.earningsQualityGrade.name})") }
            val fvVal = valuationOnly?.blendedIntrinsicValueIdr ?: fairValue.fairValueIdr
            val mosVal = valuationOnly?.marginOfSafetyPct ?: fairValue.marginOfSafetyPct
            if (fvVal != null && mosVal != null) {
                instBits.add("Fair Value ${BeiPricing.formatPriceIdr(fvVal)} (MoS ${BeiPricing.formatPercent(mosVal)})")
            }
            instReport?.smcStructure?.let { smc ->
                instBits.add("Wyckoff ${smc.wyckoffPhase.labelId} & ${smc.structureBias.labelId}")
            }
            if (instBits.isNotEmpty()) {
                append("Audit kuantitatif: ${instBits.joinToString("; ")}. ")
            }
            regime?.let { r ->
                append("Rezim IHSG ${r.status ?: "-"} (eksposur ${((r.exposureScale ?: 0.5) * 100).roundToInt()}%).")
            }
        }.trim()

        val entryGuidance = buildString {
            if (entryPrice > 0.0) {
                val actionPrefix = when (rawVerdict) {
                    AiVerdict.STRONG_BUY, AiVerdict.BUY -> "Area pullback MA20 ${BeiPricing.formatPriceIdr(entryPrice)}"
                    AiVerdict.HOLD -> "Tunggu pullback ke ${BeiPricing.formatPriceIdr(entryPrice)} atau perbaikan R:R >= ${profile.minNetRiskReward}x"
                    AiVerdict.TAKE_PROFIT -> "Tahan entry baru; fokus amankan profit di atas ${BeiPricing.formatPriceIdr(tp1Price)}"
                    AiVerdict.SELL -> "Hindari entry baru; tunggu basis support kuat di atas ${BeiPricing.formatPriceIdr(lv?.swingSupport ?: slPrice)}"
                }
                append(actionPrefix)
                lv?.entryFillOdds?.probability?.takeIf { it.isNotBlank() }?.let { prob ->
                    append(" (peluang tersentuh: $prob)")
                }
            } else {
                append("Menunggu data harga & fraksi BEI lengkap.")
            }
        }

        val slRiskPct = if (entryPrice > 0.0 && slPrice > 0.0) ((entryPrice - slPrice) / entryPrice) * 100.0 else null
        val stopLossGuidance = buildString {
            if (slPrice > 0.0) {
                append("Wajib SL 1x ATR di ${BeiPricing.formatPriceIdr(slPrice)}")
                if (slRiskPct != null && slRiskPct > 0.0) {
                    append(" (-${fmt(slRiskPct, "%")} dari entry)")
                }
                if (chandelierPrice != null && chandelierPrice > 0.0) {
                    append(" • Chandelier Trailing ${BeiPricing.formatPriceIdr(chandelierPrice)}")
                }
                if (lv?.arbGapRisk == true) {
                    append(" • Waspadai risiko gap ARB (${fmt(lv.arbLimitPct, "%")})")
                }
            } else {
                append("Terapkan batas kerugian maksimal 1x ATR di bawah support terdekat.")
            }
        }

        val takeProfitGuidance = buildString {
            if (tp1Price > 0.0) {
                append("TP1 ${BeiPricing.formatPriceIdr(tp1Price)}")
                if (tp2Price > 0.0) append(" / TP2 ${BeiPricing.formatPriceIdr(tp2Price)}")
                if (netRr > 0.0) append(" (Net R:R ${BeiPricing.formatDecimal(netRr)}x pasca fee 0.40%)")
                if (bepPrice != null && bepPrice > 0.0) {
                    append(" • Geser SL ke BEP ${BeiPricing.formatPriceIdr(bepPrice)} setelah TP1")
                }
            } else {
                append("Realisasi profit bertahap di resisten terdekat.")
            }
        }

        val buySellActionPlan = buildString {
            when (rawVerdict) {
                AiVerdict.STRONG_BUY, AiVerdict.BUY -> {
                    append("Cicil beli bertahap di area ${BeiPricing.formatPriceIdr(entryPrice)} ")
                    if (lotPlan.recommendedLots > 0) {
                        append("dengan ukuran posisi ${lotPlan.recommendedLots} lot (kas ${BeiPricing.formatIdr(lotPlan.totalCashRequiredIdr)}). ")
                    } else {
                        append("sesuai alokasi risiko profil ${profile.label}. ")
                    }
                }
                AiVerdict.HOLD -> {
                    append("Tahan aksi beli agresif untuk profil ${profile.label} (standar min Net R:R ${profile.minNetRiskReward}x). ")
                    append("Pantau pullback sehat menuju ${BeiPricing.formatPriceIdr(entryPrice)} atau konfirmasi volume breakout. ")
                }
                AiVerdict.TAKE_PROFIT -> {
                    append("Amankan profit bertahap 50% posisi pada area ${BeiPricing.formatPriceIdr(price.takeIf { it > 0.0 } ?: tp1Price)}, ")
                    append("lalu kawal sisa lot memakai Chandelier Trailing Stop ${BeiPricing.formatPriceIdr(chandelierPrice ?: bepPrice ?: slPrice)}. ")
                }
                AiVerdict.SELL -> {
                    append("Hindari entry baru karena profil risiko/veto belum layak. ")
                    append("Jika memegang posisi, disiplin amankan modal di bawah SL ${BeiPricing.formatPriceIdr(slPrice)}. ")
                }
            }
            instReport?.risk?.kellySizing?.let { kelly ->
                if (kelly.hasPositiveEdge && kelly.halfKellyPct > 0.0) {
                    append("Half-Kelly optimal ${fmt(kelly.halfKellyPct, "%")} modal (batas ${fmt(kelly.cappedAllocationPct, "%")}). ")
                }
            }
            if (matchedPos != null && matchedPnl != null) {
                append(
                    "Posisi Anda (${matchedPos.lots} lot @ ${BeiPricing.formatPriceIdr(matchedPos.entryPrice)}, " +
                        "Net P&L ${BeiPricing.formatPercent(matchedPnl.second)}): " +
                        "jaga SL ${BeiPricing.formatPriceIdr(matchedPos.stopLoss)} & TP1 ${BeiPricing.formatPriceIdr(matchedPos.takeProfit1)}."
                )
            }
        }.trim()

        val bullScenario = buildString {
            val pivotTarget = lv?.swingResistance ?: tp1Price
            append("Jika menembus ${BeiPricing.formatPriceIdr(pivotTarget)} dengan volume >1.5x rata-rata")
            if (vcpPivot?.isVcpSqueeze == true) append(" (ekspansi VCP Squeeze)")
            append(", peluang akselerasi menuju TP2 ${BeiPricing.formatPriceIdr(tp2Price)}.")
        }

        val baseScenario = buildString {
            append("Konsolidasi sehat di sekitar MA20/VWAP ${BeiPricing.formatPriceIdr(bandar?.vwap20 ?: entryPrice)} ")
            append("sebelum menguji TP1 ${BeiPricing.formatPriceIdr(tp1Price)} dalam 5-14 hari bursa.")
        }

        val bearScenario = buildString {
            append("Penutupan di bawah SL ${BeiPricing.formatPriceIdr(slPrice)} membatalkan skenario swing ")
            append("dan berisiko menguji support ${BeiPricing.formatPriceIdr(lv?.swingSupport ?: (slPrice * 0.96))}.")
        }

        val bullishDrivers = buildList {
            if (mtfAlignedBullish) {
                add("Konfluensi MTF 1W & 1D searah BULLISH (${mtf?.alignmentLabel ?: "Tren Searah"})")
            }
            if (bandarAccum || (bandar?.cmf20 ?: 0.0) > 0.05) {
                add("Bandarmologi Proxy ${bandar?.phase ?: "Positif"} (CMF20 ${fmt(bandar?.cmf20)}, Vol Spike ${fmt(bandar?.volumeSpikeRatio, "x")})")
            }
            qualityOnly?.takeIf { it.piotroskiFScore >= 6 }?.let {
                add("Kualitas Fundamental Solid: Piotroski F-Score ${it.piotroskiFScore}/9 (Grade ${it.earningsQualityGrade.name})")
            }
            if (valuationOnly?.valuationStatus in listOf("DEEP_VALUE", "UNDERVALUED")) {
                add("Valuasi Atraktif (${valuationOnly?.valuationStatus}): Fair Value ${BeiPricing.formatPriceIdr(valuationOnly?.blendedIntrinsicValueIdr)} (MoS ${BeiPricing.formatPercent(valuationOnly?.marginOfSafetyPct)})")
            } else if (fairValue.valuationStatus in listOf("DEEP_VALUE", "UNDERVALUED") && fairValue.fairValueIdr != null) {
                add("Diskon Nilai Wajar ${BeiPricing.formatPriceIdr(fairValue.fairValueIdr)} (MoS ${BeiPricing.formatPercent(fairValue.marginOfSafetyPct)})")
            }
            instReport?.smcStructure?.takeIf {
                it.structureBias == MarketStructureBias.BULLISH || it.wyckoffPhase == WyckoffPhase.MARKUP || it.wyckoffPhase == WyckoffPhase.ACCUMULATION
            }?.let { smc ->
                val evt = smc.latestStructureEvent?.takeIf { it.type != StructureEventType.NONE }?.type?.labelId
                add("SMC & Wyckoff: ${smc.wyckoffPhase.labelId}${evt?.let { " • $it" }.orEmpty()}")
            }
            if ((bt?.totalTrades ?: 0) >= 5 && (bt?.profitFactor ?: 0.0) >= 1.2) {
                add("Backtest Walk-Forward positif: Win Rate ${fmt(bt?.winRatePct, "%")}, Profit Factor ${fmt(bt?.profitFactor)}")
            }
            detail.cek?.bullPoints.orEmpty().forEach { add(it) }
        }.distinct().take(4).ifEmpty {
            listOf("PowerScore kuantitatif ${powerPct}/100 dengan rencana level fraksi BEI terukur.")
        }

        val riskWarnings = buildList {
            if (stockbitBigDist) {
                val distDetail = stockbit?.overlayWarning?.takeIf { it.isNotBlank() }
                    ?: stockbit?.bandar?.brokerAccDist?.takeIf { it.isNotBlank() }
                    ?: "Big Dist"
                add("Distribusi Bandar Stockbit (Big Dist): $distDetail")
            }
            if (defensiveWeeklyBearish) {
                add("Pengaman Profil/Rezim Defensif: Tren mingguan (1W) masih BEARISH/DOWNTREND — entry counter-trend ditahan.")
            }
            vetoReasons.forEach { add("Veto Aktif: $it") }
            if (netRr > 0.0 && netRr < profile.minNetRiskReward) {
                add("Net R:R ${BeiPricing.formatDecimal(netRr)}x di bawah ambang profil ${profile.label} (${profile.minNetRiskReward}x)")
            }
            if (vcpPivot != null && vcpPivot.trapWarning != TrapWarningType.NONE) {
                add("${vcpPivot.trapWarning.labelId}: ${vcpPivot.trapWarning.detailId}")
            }
            if (lv?.arbGapRisk == true) {
                add("Risiko gap ARB BEI (${fmt(lv.arbLimitPct, "%")}); hindari posisi terlalu besar.")
            }
            if (forensic.forensicPenaltyPts > 0 || forensic.redFlags.isNotEmpty()) {
                add(forensic.redFlags.firstOrNull() ?: "Penalti Forensik Arus Kas (${forensic.forensicPenaltyPts} poin)")
            }
            if (qualityOnly?.altmanZone == AltmanZone.DISTRESS) {
                add("Altman Z''-Score berada di Zona Tekanan (Distress) — waspadai leverage.")
            }
            if (isDefensiveRegime) {
                add("Rezim IHSG DEFENSIVE — kecilkan ukuran lot dan prioritaskan perlindungan modal.")
            }
            if (stochOverbought || osc?.stochZone.equals("OVERBOUGHT", ignoreCase = true)) {
                add("Pengaman Overbought: Stochastic %K >= 80 (%K ${fmt(latestStochK ?: osc?.stochK)}); rawan pullback jangka pendek.")
            }
            detail.cek?.warnings.orEmpty().forEach { add(it) }
            detail.cek?.bearPoints.orEmpty().forEach { add(it) }
        }.distinct().take(4)

        val rawDecision = AiStockDecision(
            ticker = ticker,
            verdict = rawVerdict,
            confidencePct = baseConfidence,
            horizonLabel = horizonLabel,
            executiveSummary = executiveSummary,
            buySellActionPlan = buySellActionPlan,
            entryGuidance = entryGuidance,
            stopLossGuidance = stopLossGuidance,
            takeProfitGuidance = takeProfitGuidance,
            bullScenario = bullScenario,
            baseScenario = baseScenario,
            bearScenario = bearScenario,
            bullishDrivers = bullishDrivers,
            riskWarnings = riskWarnings,
            generatedAtWib = "${nowWibLabel()} • $ON_DEVICE_MODEL_NAME"
        )
        return applyStrictGuardrails(rawDecision, detail, regime, userSettings, stockbit)
    }

    internal fun synthesizeOnDeviceScreenerBriefing(
        regime: RegimeResponse?,
        items: List<ScreenerItemDto>,
        syariahOnly: Boolean,
        portfolioPositions: List<PortfolioPositionEntity> = emptyList(),
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): AiScreenerBriefing {
        val isDefensive = isDefensiveOrBearishRegime(regime)
        val minScore = if (isDefensive) tradingProfile.minPowerScoreDefensive else tradingProfile.minPowerScoreRiskOn
        val heldTickers = portfolioPositions.map { normalizeTicker(it.ticker) }.toSet()

        val cleanItems = items.filter { normalizeTicker(it.ticker).isNotEmpty() }
        val strongCount = cleanItems.count { isItemEligibleForTopBuy(it, syariahOnly, minScore, tradingProfile.minNetRiskReward) }
        val vetoedCount = cleanItems.count { it.vetoCapped || isAvoidOrSellVerdict(it.verdict) }

        val sectorRows = SevenLayerProEngine.computeSectorRotation(cleanItems)
        val topSectors = sectorRows.take(2)
        val weakSector = sectorRows.lastOrNull()?.takeIf { sectorRows.size >= 3 }

        val marketTone = buildString {
            if (regime != null) {
                append("Rezim IHSG saat ini ${regime.status ?: "-"} (${regime.label ?: "-"}) ")
                regime.close?.let { append("di level ${fmt(it)} (gap SMA ${fmt(regime.gapPct, "%")}). ") } ?: append(". ")
            } else {
                append("Analisis lintas-sektor screener aktif untuk ${cleanItems.size} emiten")
                if (syariahOnly) append(" Syariah DES OJK")
                append(". ")
            }
            append("Ditemukan $strongCount kandidat memenuhi ambang PowerScore >= $minScore dan $vetoedCount emiten terkena Veto risiko.")
        }

        val regimeAdvice = buildString {
            val scalePct = ((regime?.exposureScale ?: 0.5) * 100).roundToInt()
            append("Profil ${tradingProfile.label}: gunakan eksposur maksimal $scalePct% modal dengan standar Net R:R >= ${tradingProfile.minNetRiskReward}x dan skala risiko ${(tradingProfile.riskScale * 100).roundToInt()}%. ")
            if (heldTickers.isNotEmpty()) {
                append("Portofolio aktif sudah memuat ${heldTickers.take(4).joinToString(", ")} — hindari konsentrasi berlebihan pada emiten/sektor yang sama.")
            } else {
                append("Prioritaskan entry pullback terukur dengan disiplin Stop Loss 1x ATR.")
            }
        }

        val sectorFocus = if (topSectors.isNotEmpty()) {
            val leaders = topSectors.joinToString(" & ") { "${it.sector.labelId} (avg skor ${it.avgPowerScore}, RS20H ${BeiPricing.formatPercent(it.avgRs20dPct)})" }
            val laggardNote = weakSector?.let { "; waspadai sektor tertinggal ${it.sector.labelId} (avg skor ${it.avgPowerScore})." } ?: "."
            "Rotasi sektor dipimpin $leaders$laggardNote"
        } else {
            "Rotasi sektor bersifat selektif; fokus pada emiten likuid ber-RS positif terhadap IHSG."
        }

        val eligibleBuys = cleanItems
            .filter { isItemEligibleForTopBuy(it, syariahOnly, minScore, tradingProfile.minNetRiskReward) }
            .sortedWith(
                compareBy<ScreenerItemDto> { normalizeTicker(it.ticker) in heldTickers }
                    .thenByDescending { it.powerScore ?: Int.MIN_VALUE }
                    .thenByDescending { it.rsIhsg20d ?: Double.NEGATIVE_INFINITY }
            )

        // Strict Top Buy gate: if no stock passes all filters, leave topBuyPicks empty honestly.
        val topBuyItems = eligibleBuys.take(3)
        val pickedBuySet = topBuyItems.map { normalizeTicker(it.ticker) }.toSet()

        val topBuyPicks = topBuyItems.map { item ->
            val t = normalizeTicker(item.ticker)
            val tag = if ((item.powerScore ?: 0) >= 75 && (item.netRiskReward ?: 0.0) >= tradingProfile.minNetRiskReward) "STRONG BUY" else "BELI"
            val rrTxt = item.netRiskReward?.let { "Net R:R ${BeiPricing.formatDecimal(it)}x" } ?: "R:R terjaga"
            val rsTxt = item.rsIhsg20d?.let { "RS20H ${BeiPricing.formatPercent(it)}" } ?: ""
            val lvTxt = if (item.entryPrice != null && item.stopLoss != null && item.takeProfit1 != null) {
                " • Entry ${BeiPricing.formatPriceIdr(item.entryPrice)}, SL ${BeiPricing.formatPriceIdr(item.stopLoss)}, TP1 ${BeiPricing.formatPriceIdr(item.takeProfit1)}"
            } else ""
            AiScreenerPick(
                ticker = t,
                verdictTag = tag,
                rationale = "PowerScore ${item.powerScore ?: "-"}/100, $rrTxt${if (rsTxt.isNotEmpty()) ", $rsTxt" else ""}$lvTxt."
            )
        }

        val watchItems = cleanItems
            .filter {
                normalizeTicker(it.ticker) !in pickedBuySet &&
                    (!syariahOnly || it.isSyariah) &&
                    !it.vetoCapped &&
                    !isAvoidOrSellVerdict(it.verdict)
            }
            .sortedByDescending { it.powerScore ?: Int.MIN_VALUE }
            .take(3)
        val watchSet = watchItems.map { normalizeTicker(it.ticker) }.toSet()

        val watchCandidates = watchItems.map { item ->
            val t = normalizeTicker(item.ticker)
            val rrNote = if ((item.netRiskReward ?: 0.0) < tradingProfile.minNetRiskReward) {
                "menunggu pullback agar Net R:R >= ${tradingProfile.minNetRiskReward}x"
            } else {
                "menunggu konfirmasi volume breakout di area ${BeiPricing.formatPriceIdr(item.entryPrice ?: item.price)}"
            }
            AiScreenerPick(
                ticker = t,
                verdictTag = "PANTAU",
                rationale = "PowerScore ${item.powerScore ?: "-"}/100 (RS20H ${BeiPricing.formatPercent(item.rsIhsg20d)}); $rrNote."
            )
        }

        val avoidItems = cleanItems
            .filter {
                normalizeTicker(it.ticker) !in pickedBuySet &&
                    normalizeTicker(it.ticker) !in watchSet &&
                    (!syariahOnly || it.isSyariah)
            }
            .filter { it.vetoCapped || isAvoidOrSellVerdict(it.verdict) || (it.powerScore ?: 0) <= -15 }
            .sortedBy { it.powerScore ?: Int.MAX_VALUE }
            .take(3)

        val avoidOrSellPicks = avoidItems.map { item ->
            val t = normalizeTicker(item.ticker)
            val reason = item.vetoReasons.takeIf { it.isNotEmpty() }?.joinToString(", ")
                ?: "PowerScore lemah (${item.powerScore ?: "-"}/100, RS20H ${BeiPricing.formatPercent(item.rsIhsg20d)})"
            AiScreenerPick(
                ticker = t,
                verdictTag = "HINDARI",
                rationale = "Diblokir manajemen risiko: $reason."
            )
        }

        return AiScreenerBriefing(
            marketTone = marketTone,
            regimeAdvice = regimeAdvice,
            sectorFocus = sectorFocus,
            topBuyPicks = topBuyPicks,
            watchCandidates = watchCandidates,
            avoidOrSellPicks = avoidOrSellPicks,
            generatedAtWib = "${nowWibLabel()} • $ON_DEVICE_MODEL_NAME"
        )
    }

    internal fun synthesizeOnDevicePortfolioAudit(
        summary: PortfolioSummary,
        regime: RegimeResponse?,
        screenerLookup: Map<String, ScreenerItemDto>,
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): AiPortfolioAudit {
        val matched = summary.matchedPositions
        val openOrders = summary.activeOpenOrders
        val isDefensive = isDefensiveOrBearishRegime(regime)

        val overallHealth = buildString {
            if (matched.isEmpty() && openOrders.isEmpty()) {
                append("Portofolio masih kosong (100% kas) sehingga fleksibilitas alokasi modal sangat tinggi. ")
            } else {
                append(
                    "Portofolio aktif memuat ${matched.size} posisi MATCHED (modal ${BeiPricing.formatIdr(summary.totalInvestedIdr)}, " +
                        "floating Net P&L ${BeiPricing.formatPercent(summary.totalNetPnlPct)} / ${BeiPricing.formatIdr(summary.totalNetPnlIdr)}) " +
                        "dan ${openOrders.size} antrean OPEN. "
                )
            }
            if (summary.realizedWins + summary.realizedLosses > 0) {
                append("Rekam jejak realisasi: ${summary.realizedWins}W/${summary.realizedLosses}L (${BeiPricing.formatIdr(summary.totalRealizedPnlIdr)}). ")
            }
            append("Profil aktif ${tradingProfile.label} pada rezim IHSG ${regime?.status ?: "NETRAL"}.")
        }

        val nearSlTickers = mutableListOf<String>()
        val vetoedHeldTickers = mutableListOf<String>()
        var maxWeightTicker: String? = null
        var maxWeightPct = 0.0

        val advices = mutableListOf<AiPortfolioPositionAdvice>()

        matched.forEach { pos ->
            val t = normalizeTicker(pos.ticker).ifEmpty { pos.ticker.uppercase(Locale.US) }
            val latest = screenerLookup[t]
            val refPrice = latest?.price ?: pos.lastPrice ?: pos.entryPrice
            val (pnlIdr, pnlPct) = BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, refPrice)
            val posValue = pos.lots * 100.0 * pos.entryPrice
            if (summary.totalInvestedIdr > 0.0) {
                val wPct = (posValue / summary.totalInvestedIdr) * 100.0
                if (wPct > maxWeightPct) {
                    maxWeightPct = wPct
                    maxWeightTicker = t
                }
            }
            val distToSlPct = if (refPrice > 0.0 && pos.stopLoss > 0.0) ((refPrice - pos.stopLoss) / refPrice) * 100.0 else 99.0
            if (distToSlPct <= 2.5) nearSlTickers.add(t)
            if (latest?.vetoCapped == true) vetoedHeldTickers.add(t)

            val (action, rationale) = when {
                pos.stopLoss > 0.0 && refPrice <= pos.stopLoss -> "CUT_LOSS" to
                    "Harga ${BeiPricing.formatPriceIdr(refPrice)} menyentuh/di bawah SL ${BeiPricing.formatPriceIdr(pos.stopLoss)} (Net P&L ${BeiPricing.formatPercent(pnlPct)}). Eksekusi cut-loss disiplin."
                latest?.vetoCapped == true && pnlPct <= -2.0 -> "CUT_LOSS" to
                    "Terkena Veto (${latest.vetoReasons.joinToString(", ")}) dengan Net P&L ${BeiPricing.formatPercent(pnlPct)}. Kurangi eksposur sebelum mendekati SL ${BeiPricing.formatPriceIdr(pos.stopLoss)}."
                pos.takeProfit1 > 0.0 && refPrice >= pos.takeProfit1 -> "TAKE_PROFIT" to
                    "Target TP1 ${BeiPricing.formatPriceIdr(pos.takeProfit1)} tercapai (Net P&L ${BeiPricing.formatPercent(pnlPct)} / ${BeiPricing.formatIdr(pnlIdr)}). Amankan sebagian profit & naikkan SL ke BEP."
                pnlPct >= 8.0 && (latest?.vetoCapped == true || (latest?.powerScore ?: 60) < 40) -> "TAKE_PROFIT" to
                    "Profit solid ${BeiPricing.formatPercent(pnlPct)} saat momentum mulai melemah (PowerScore ${latest?.powerScore ?: "-"}). Pertimbangkan realisasi profit bertahap."
                else -> "HOLD" to
                    "Net P&L ${BeiPricing.formatPercent(pnlPct)} (${BeiPricing.formatIdr(pnlIdr)}), harga ${BeiPricing.formatPriceIdr(refPrice)} masih aman di atas SL ${BeiPricing.formatPriceIdr(pos.stopLoss)} menuju TP1 ${BeiPricing.formatPriceIdr(pos.takeProfit1)}."
            }
            advices.add(AiPortfolioPositionAdvice(ticker = t, action = action, rationale = rationale))
        }

        openOrders.forEach { pos ->
            val t = normalizeTicker(pos.ticker).ifEmpty { pos.ticker.uppercase(Locale.US) }
            val latest = screenerLookup[t]
            val refPrice = latest?.price ?: pos.lastPrice ?: pos.entryPrice
            val shouldCancel = latest?.vetoCapped == true ||
                isAvoidOrSellVerdict(latest?.verdict) ||
                (isDefensive && (latest?.powerScore ?: 50) < tradingProfile.minPowerScoreDefensive)
            val (action, rationale) = if (shouldCancel) {
                "BATALKAN_ANTREAN" to
                    "Antrean ${pos.orderValidity} @ ${BeiPricing.formatPriceIdr(pos.entryPrice)} sebaiknya dibatalkan: " +
                    (latest?.vetoReasons?.takeIf { it.isNotEmpty() }?.joinToString(", ")
                        ?: "PowerScore ${latest?.powerScore ?: "-"} belum memenuhi standar profil ${tradingProfile.label} pada rezim ${regime?.status ?: "saat ini"}.")
            } else {
                "HOLD" to
                    "Antrean ${pos.orderValidity} (${pos.lots} lot @ ${BeiPricing.formatPriceIdr(pos.entryPrice)}, harga pasar ${BeiPricing.formatPriceIdr(refPrice)}) masih valid. Pastikan SL ${BeiPricing.formatPriceIdr(pos.stopLoss)} siap jika tereksekusi."
            }
            advices.add(AiPortfolioPositionAdvice(ticker = t, action = action, rationale = rationale))
        }

        val riskAlert = when {
            nearSlTickers.isNotEmpty() ->
                "Peringatan Prioritas: ${nearSlTickers.distinct().joinToString(", ")} berada di/dekat batas Stop Loss (<=2.5%). Pantau ketat eksekusi proteksi modal."
            vetoedHeldTickers.isNotEmpty() ->
                "Peringatan Veto: Posisi ${vetoedHeldTickers.distinct().joinToString(", ")} memicu Veto teknikal/likuiditas. Pertimbangkan pengurangan lot."
            maxWeightTicker != null && maxWeightPct > 35.0 && matched.size >= 2 ->
                "Risiko Konsentrasi: $maxWeightTicker mendominasi ${fmt(maxWeightPct, "%")} modal tertanam. Jaga batas alokasi per saham agar drawdown terkendali."
            isDefensive && matched.isNotEmpty() ->
                "Rezim IHSG DEFENSIVE: Ketatkan trailing stop pada posisi profit dan hindari menambah posisi agresif baru."
            else ->
                "Eksposur risiko terkendali. Pertahankan disiplin SL 1x ATR dan geser SL ke BEP (+0.4% fee) setelah TP1 tersentuh."
        }

        return AiPortfolioAudit(
            overallHealth = overallHealth,
            riskAlert = riskAlert,
            positionAdvices = advices.distinctBy { it.ticker },
            generatedAtWib = "${nowWibLabel()} • $ON_DEVICE_MODEL_NAME"
        )
    }

    internal fun answerStockQuestionOnDevice(
        question: String,
        detail: StockDetailResponse,
        regime: RegimeResponse?,
        decision: AiStockDecision?,
        portfolioPositions: List<PortfolioPositionEntity>,
        userSettings: UserSettings,
        stockbit: StockbitEnrichmentDto? = null
    ): String {
        val ticker = normalizeTicker(detail.ticker).ifEmpty { detail.ticker.uppercase(Locale.US) }
        val q = question.lowercase(Locale.US)
        val price = detail.price ?: detail.candles.lastOrNull()?.close ?: 0.0
        val lv = detail.levels
        val lotPlan = computeAutoLotPlan(detail, regime, userSettings)
        val bars = detail.candles.toRawBars()
        val sector = IdxIcSector.fromRawSector(detail.sector)
        val fairValue = SevenLayerProEngine.computeFairValue(price.takeIf { it > 0.0 }, detail.fundamental, sector)
        val instReport = if (bars.size >= 15) {
            runCatching {
                InstitutionalQuantEngine.analyze(
                    ticker = ticker,
                    bars = bars,
                    fundamental = detail.fundamental,
                    sector = sector,
                    currentPrice = price.takeIf { it > 0.0 },
                    capitalIdr = userSettings.defaultCapitalIdr,
                    winRatePct = detail.backtest?.winRatePct,
                    isFca = BeiPricing.isFcaBoard(detail.board)
                )
            }.getOrNull()
        } else null

        val asksTradePlan = q.containsAny("entry", "beli", "sl", "stop loss", "tp", "target", "lot", "r:r", "risk", "risiko", "cut loss", "jual", "chandelier", "kelly")
        val asksFundamental = q.containsAny("fundamental", "valuasi", "fair value", "nilai wajar", "murah", "mahal", "per", "pbv", "roe", "der", "dividen", "piotroski", "forensik", "keuangan")
        val asksTechnical = q.containsAny("smc", "wyckoff", "tren", "trend", "teknikal", "support", "resisten", "bandar", "volume", "vwap", "cmf", "rsi", "macd", "adx", "stoch", "bollinger", "vcp", "order block", "fvg")
        val asksSyariah = q.containsAny("syariah", "halal", "des", "ojk")
        val asksPortfolio = q.containsAny("portofolio", "posisi", "pegang", "hold", "average", "avg", "antrean")
        val asksRegime = q.containsAny("ihsg", "rezim", "regime", "pasar", "makro")

        val activeDecision = decision ?: synthesizeOnDeviceStockDecision(detail, regime, portfolioPositions, userSettings, stockbit)
        val sections = mutableListOf<String>()

        if (asksSyariah) {
            val statusTxt = if (detail.isSyariah) "YA — masuk Daftar Efek Syariah (DES) OJK" else "TIDAK — di luar DES OJK"
            val modeTxt = if (userSettings.syariahOnlyDefault) {
                if (detail.isSyariah) "Lolos filter Mode Syariah aktif Anda." else "Diblokir otomatis oleh Pengaman Syariah Anda (sinyal beli ditahan)."
            } else {
                "Mode Syariah saat ini tidak diaktifkan di pengaturan."
            }
            sections.add("Status Syariah $ticker: $statusTxt (Papan ${detail.board ?: "-"}). $modeTxt")
        }

        if (asksTradePlan) {
            val entry = lv?.entryPullbackMa20 ?: price
            val sl = lv?.sl1xAtr ?: (entry * 0.95)
            val tp1 = lv?.tp1 ?: (entry * 1.06)
            val tp2 = lv?.tp2 ?: (entry * 1.12)
            val netRr = lv?.netRiskRewardRatio ?: lotPlan.riskRewardRatio
            val kellyTxt = instReport?.risk?.kellySizing?.takeIf { it.hasPositiveEdge }?.let {
                " | Half-Kelly: ${fmt(it.halfKellyPct, "%")} (cap ${fmt(it.cappedAllocationPct, "%")})"
            }.orEmpty()
            sections.add(
                "Rencana Eksekusi $ticker (Profil ${userSettings.tradingProfile.label}):\n" +
                    "• Verdict: ${activeDecision.verdict.label} (Keyakinan ${activeDecision.confidencePct}%)\n" +
                    "• Entry MA20: ${BeiPricing.formatPriceIdr(entry)} | Harga Kini: ${BeiPricing.formatPriceIdr(price.takeIf { it > 0.0 })}\n" +
                    "• Stop Loss Wajib (1x ATR): ${BeiPricing.formatPriceIdr(sl)}" +
                    (lv?.trailingStopChandelier?.let { " | Chandelier Trailing: ${BeiPricing.formatPriceIdr(it)}" }.orEmpty()) + "\n" +
                    "• Target TP1 / TP2: ${BeiPricing.formatPriceIdr(tp1)} / ${BeiPricing.formatPriceIdr(tp2)} (Net R:R ${BeiPricing.formatDecimal(netRr)}x pasca fee 0.40%)\n" +
                    "• Sizing: ${activeDecision.recommendedLots} lot (kas ${BeiPricing.formatIdr(activeDecision.estimatedCapitalIdr)})$kellyTxt"
            )
        }

        if (asksFundamental) {
            val f = detail.fundamental
            val quality = instReport?.quality ?: f?.let { runCatching { InstitutionalQuantEngine.evaluateFundamentalQuality(it, sector) }.getOrNull() }
            val valRpt = instReport?.valuation ?: f?.let { runCatching { InstitutionalQuantEngine.evaluateIntrinsicValuation(price.takeIf { p -> p > 0.0 }, it, sector) }.getOrNull() }
            if (f != null) {
                val fvIdr = valRpt?.blendedIntrinsicValueIdr ?: fairValue.fairValueIdr
                val mosPct = valRpt?.marginOfSafetyPct ?: fairValue.marginOfSafetyPct
                val valStatus = valRpt?.valuationStatus ?: fairValue.valuationStatus
                sections.add(
                    "Fundamental & Valuasi $ticker (${sector.labelId}):\n" +
                        "• PER ${fmt(f.per, "x")} | PBV ${fmt(f.pbv, "x")} | ROE ${fmt(f.roePct, "%")} | DER ${fmt(f.derRatio, "x")} | Div Yield ${fmt(f.dividendYieldPct, "%")}\n" +
                        (quality?.let { "• Piotroski F-Score: ${it.piotroskiFScore}/9 (${it.piotroskiLabel}) | Grade ${it.earningsQualityGrade.name} | Altman: ${it.altmanZone.labelId}\n" }.orEmpty()) +
                        "• Nilai Wajar: ${BeiPricing.formatPriceIdr(fvIdr)} (MoS ${BeiPricing.formatPercent(mosPct)}, status $valStatus)"
                )
            } else {
                sections.add("Data fundamental $ticker belum tersedia lengkap dari feed saat ini; prioritaskan disiplin teknikal dan SL ${BeiPricing.formatPriceIdr(lv?.sl1xAtr)}.")
            }
        }

        if (asksTechnical) {
            val mtf = detail.multiTimeframe
            val osc = detail.oscillators
            val b = detail.bandarmologi
            val smc = instReport?.smcStructure
            sections.add(
                "Teknikal, Bandarmologi & SMC $ticker:\n" +
                    "• MTF: 1W=${mtf?.weeklyTrend ?: "-"}, 1D=${mtf?.dailyTrend ?: "-"} (${mtf?.alignmentLabel ?: mtf?.alignment ?: "-"})\n" +
                    "• Osilator: ADX14=${fmt(osc?.adx14)} (${osc?.trendStrength ?: "-"}), Stoch %K=${fmt(osc?.stochK)} (${osc?.stochZone ?: "-"}), OBV=${osc?.obvTrend ?: "-"}\n" +
                    "• Bandarmologi Proxy: ${b?.phase ?: "-"} | VWAP20=${BeiPricing.formatPriceIdr(b?.vwap20)} | CMF20=${fmt(b?.cmf20)} | Vol Spike=${fmt(b?.volumeSpikeRatio, "x")}\n" +
                    (if (stockbit?.available == true) {
                        val sb = stockbit.bandar
                        val ob = stockbit.orderbook
                        val warnTxt = stockbit.overlayWarning?.takeIf { it.isNotBlank() }?.let { " | Warning: $it" }.orEmpty()
                        "• Live Stockbit: AccDist=${sb?.brokerAccDist ?: "-"} (Top1=${sb?.top1AccDist ?: "-"}, Top3=${sb?.top3AccDist ?: "-"}, Top5=${sb?.top5AccDist ?: "-"}) | NetForeign=${BeiPricing.formatIdr(sb?.netForeignValue ?: ob?.netForeign)}$warnTxt\n"
                    } else "") +
                    (smc?.let {
                        val ob = it.latestBullishOrderBlock?.let { z -> "Bullish OB ${BeiPricing.formatPriceIdr(z.lowPrice)}–${BeiPricing.formatPriceIdr(z.highPrice)}" } ?: "-"
                        "• SMC & Wyckoff: ${it.wyckoffPhase.labelId} | ${it.structureBias.labelId} | $ob\n"
                    }.orEmpty()) +
                    "• Support/Resisten: ${BeiPricing.formatPriceIdr(lv?.swingSupport)} / ${BeiPricing.formatPriceIdr(lv?.swingResistance)} | SL Wajib: ${BeiPricing.formatPriceIdr(lv?.sl1xAtr)}"
            )
        }

        if (asksPortfolio) {
            val held = portfolioPositions.filter { it.ticker.equals(ticker, ignoreCase = true) }
            if (held.isEmpty()) {
                sections.add("Anda belum memiliki posisi MATCHED atau antrean OPEN pada $ticker. Jika ingin masuk, gunakan area ${activeDecision.entryGuidance} dengan SL wajib ${BeiPricing.formatPriceIdr(lv?.sl1xAtr)}.")
            } else {
                val lines = held.joinToString("\n") { pos ->
                    val ref = price.takeIf { it > 0.0 } ?: pos.lastPrice ?: pos.entryPrice
                    val (pnlIdr, pnlPct) = if (pos.status.equals("MATCHED", ignoreCase = true)) {
                        BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, ref)
                    } else 0.0 to 0.0
                    "• ${pos.status} ${pos.lots} lot @ ${BeiPricing.formatPriceIdr(pos.entryPrice)} | Net P&L ${BeiPricing.formatPercent(pnlPct)} (${BeiPricing.formatIdr(pnlIdr)}) | SL ${BeiPricing.formatPriceIdr(pos.stopLoss)} | TP1 ${BeiPricing.formatPriceIdr(pos.takeProfit1)}"
                }
                sections.add("Posisi Portofolio Anda pada $ticker:\n$lines")
            }
        }

        if (asksRegime) {
            if (regime != null) {
                sections.add(
                    "Rezim Pasar IHSG: ${regime.status ?: "-"} (${regime.label ?: "-"}) di level ${fmt(regime.close)} " +
                        "(eksposur ideal ${((regime.exposureScale ?: 0.5) * 100).roundToInt()}%). ${regime.reason.orEmpty()}"
                )
            } else {
                sections.add("Data rezim IHSG belum termuat penuh; gunakan alokasi modal konservatif dengan SL ketat ${BeiPricing.formatPriceIdr(lv?.sl1xAtr)}.")
            }
        }

        if (sections.isEmpty()) {
            sections.add(
                "Ringkasan Kuantitatif $ticker — Verdict ${activeDecision.verdict.label} (${activeDecision.confidencePct}%):\n" +
                    "${activeDecision.executiveSummary}\n\n" +
                    "Rencana Aksi: ${activeDecision.buySellActionPlan}\n" +
                    "• Entry: ${activeDecision.entryGuidance}\n" +
                    "• Stop Loss Wajib: ${activeDecision.stopLossGuidance}\n" +
                    "• Take Profit: ${activeDecision.takeProfitGuidance}" +
                    (activeDecision.riskWarnings.firstOrNull()?.let { "\n• Risiko Utama: $it" }.orEmpty())
            )
        }

        return sections.joinToString("\n\n") + "\n\n— $ON_DEVICE_MODEL_NAME"
    }

    private fun buildConfidenceScore(
        powerPct: Int,
        pillars: com.example.data.remote.PillarScoresDto?,
        instScore: Int?,
        mtfAlignedBullish: Boolean,
        mtfAlignedBearish: Boolean,
        winRatePct: Double?,
        hasAnyVeto: Boolean
    ): Int {
        var score = if (pillars != null) {
            val pillarAvg = (pillars.trendMtf + pillars.momentum + pillars.bandarmologi + pillars.fundamental + pillars.riskReward) / 5.0
            ((powerPct * 0.55) + (pillarAvg * 0.45)).roundToInt()
        } else {
            powerPct
        }
        if (instScore != null) {
            score = ((score * 0.7) + (instScore * 0.3)).roundToInt()
        }
        if (mtfAlignedBullish) score += 6
        if (mtfAlignedBearish) score -= 8
        if (winRatePct != null && winRatePct >= 58.0) score += 4
        if (hasAnyVeto) score = score.coerceAtMost(52)
        return score.coerceIn(35, 92)
    }

    private fun List<CandleDto>.toRawBars(): List<RawBar> = mapNotNull { c ->
        val o = c.open ?: return@mapNotNull null
        val h = c.high ?: return@mapNotNull null
        val l = c.low ?: return@mapNotNull null
        val cl = c.close ?: return@mapNotNull null
        if (!o.isFinite() || !h.isFinite() || !l.isFinite() || !cl.isFinite() || cl <= 0.0) return@mapNotNull null
        RawBar(
            timestamp = c.timestamp,
            open = o,
            high = h,
            low = l,
            close = cl,
            volume = (c.volume ?: 0L).coerceAtLeast(0L)
        )
    }

    private fun String.containsAny(vararg keywords: String): Boolean = keywords.any { this.contains(it) }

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
    ): String = buildString {
        val profile = userSettings.tradingProfile
        val lotPlan = computeAutoLotPlan(detail, regime, userSettings)

        appendLine("=== PROFIL EMITEN & STRATEGI PENGGUNA ===")
        appendLine("Ticker: ${detail.ticker} | Nama: ${detail.name ?: "-"} | Sektor: ${detail.sector ?: "-"} | Papan: ${detail.board ?: "-"}")
        appendLine("Status Syariah DES OJK: ${if (detail.isSyariah) "YA (Syariah)" else "TIDAK (Non-Syariah)"} | Mode Syariah User: ${userSettings.syariahOnlyDefault}")
        appendLine("Profil Strategi Aktif: ${profile.label} (${profile.shortDesc})")
        appendLine("Parameter Risiko Profil: Min Net R:R=${profile.minNetRiskReward}x | Skala Risiko=${(profile.riskScale * 100).toInt()}% | Min PowerScore Risk-On=${profile.minPowerScoreRiskOn} / Defensif=${profile.minPowerScoreDefensive}")
        appendLine("Mandat Analisis Risiko Gemini: ${profileRiskDirective(profile)}")
        appendLine("Harga: ${detail.price ?: "n/a"} | Perubahan: ${fmt(detail.changePercent, "%")} | Data per: ${detail.asOf ?: "n/a"} | Intraday: ${detail.isIntradayBar}")
        if (detail.fiftyTwoWeekHigh != null && detail.fiftyTwoWeekLow != null) {
            appendLine("Rentang 52 Minggu: Low=${fmt(detail.fiftyTwoWeekLow)} | High=${fmt(detail.fiftyTwoWeekHigh)} | Jarak dari 52W High=${fmt(detail.distFrom52wHighPct, "%")}")
        }
        appendLine("Preferensi Modal User: Rp ${userSettings.defaultCapitalIdr.toLong()} | Risiko per Trade: ${userSettings.defaultRiskPct}% | Lot Rekomendasi Terskala Rezim: ${lotPlan.recommendedLots} lot (Kas Rp ${lotPlan.totalCashRequiredIdr.toLong()})")

        appendLine("\n=== REZIM PASAR IHSG ===")
        if (regime != null) {
            appendLine("Status: ${regime.status ?: "-"} (${regime.label ?: "-"}) | Skala Eksposur: ${fmt(regime.exposureScale)} | IHSG: ${fmt(regime.close)} (SMA50=${fmt(regime.sma50)}, SMA200=${fmt(regime.sma200)}, Gap=${fmt(regime.gapPct, "%")}, Vol20=${fmt(regime.vol20Pct, "%")})")
            appendLine("Catatan Rezim: ${regime.reason ?: "-"}")
        } else {
            appendLine("Data Rezim IHSG belum termuat.")
        }

        appendLine("\n=== SKOR 5 PILAR, POWERSCORE, VETO & AUDIT KELAYAKAN ===")
        val ps = detail.powerScore
        val cek = detail.cek
        appendLine("PowerScore: ${ps?.pct ?: "n/a"}/100 (${ps?.rating ?: "-"}) | Veto Capped: ${ps?.vetoCapped == true}")
        detail.pillarScores?.let { p ->
            appendLine("Skor 5 Pilar (0-100): Tren&MTF=${p.trendMtf} | Momentum=${p.momentum} | Bandarmologi=${p.bandarmologi} | Fundamental=${p.fundamental} | Risk/Reward=${p.riskReward} | Pilar Terkuat=${p.dominantSignal ?: "-"}")
        }
        ps?.vetoReasons?.takeIf { it.isNotEmpty() }?.let { appendLine("Alasan Veto: ${it.joinToString(" | ")}") }
        appendLine("Cek Verdict: ${cek?.verdict ?: "-"} (Points: ${cek?.points ?: "n/a"})")
        cek?.bullPoints?.takeIf { it.isNotEmpty() }?.let { appendLine("Poin Bullish: ${it.joinToString("; ")}") }
        cek?.bearPoints?.takeIf { it.isNotEmpty() }?.let { appendLine("Poin Bearish: ${it.joinToString("; ")}") }
        cek?.warnings?.takeIf { it.isNotEmpty() }?.let { appendLine("Warnings: ${it.joinToString("; ")}") }

        appendLine("\n=== LEVEL TRADE PLAN & FRAKSI BEI ===")
        detail.levels?.let { lv ->
            appendLine("Entry MA20: ${lv.entryPullbackMa20 ?: "n/a"} | SL 1xATR: ${lv.sl1xAtr ?: "n/a"} | BEP (+0.4% fee): ${lv.bepAfterTp1 ?: "n/a"} | Chandelier Trailing Stop: ${lv.trailingStopChandelier ?: "n/a"}")
            appendLine("TP1: ${lv.tp1 ?: "n/a"} | TP2: ${lv.tp2 ?: "n/a"} | Net R:R (setelah fee 0.40%): ${fmt(lv.netRiskRewardRatio, "x")} | POC 60H: ${lv.poc60d ?: "n/a"}")
            appendLine("Swing Support: ${lv.swingSupport ?: "n/a"} | Swing Resistance: ${lv.swingResistance ?: "n/a"} | Batas ARB BEI: ${fmt(lv.arbLimitPct, "%")} | ARB Gap Risk: ${lv.arbGapRisk}")
            lv.entryFillOdds?.let { odds ->
                appendLine("Peluang Entry Tersentuh: ${odds.probability ?: "-"} (Target ${odds.targetEntry ?: "n/a"}, Jarak ${fmt(odds.distAtr, " ATR")}, Berlaku ${odds.expiryDays ?: 5} hari)")
            }
        } ?: appendLine("Level teknikal tidak tersedia.")

        appendLine("\n=== MULTI-TIMEFRAME (1W + 1D) & DIVERGENCE ===")
        detail.multiTimeframe?.let { mtf ->
            appendLine("Weekly Trend: ${mtf.weeklyTrend ?: "-"} | Weekly RSI14: ${fmt(mtf.weeklyRsi14)} | Weekly MACD Hist: ${fmt(mtf.weeklyMacdHist)}")
            appendLine("Daily Trend: ${mtf.dailyTrend ?: "-"} | Alignment: ${mtf.alignment ?: "-"} (${mtf.alignmentLabel ?: "-"})")
            appendLine("Divergence: ${mtf.divergence ?: "NONE"} | Catatan: ${mtf.divergenceNote ?: "-"}")
        } ?: appendLine("Data MTF tidak tersedia.")

        appendLine("\n=== INDIKATOR PRO (ADX, STOCHASTIC, BOLLINGER, POLA CANDLE, OBV) ===")
        detail.oscillators?.let { osc ->
            appendLine("ADX14: ${fmt(osc.adx14)} (+DI=${fmt(osc.plusDi14)}, -DI=${fmt(osc.minusDi14)}, Kekuatan=${osc.trendStrength ?: "-"})")
            appendLine("Stochastic (14,3,3): %K=${fmt(osc.stochK)}, %D=${fmt(osc.stochD)}, Zona=${osc.stochZone ?: "-"}")
            appendLine("Bollinger (20,2): Upper=${fmt(osc.bbUpper)}, Mid=${fmt(osc.bbMiddle)}, Lower=${fmt(osc.bbLower)}, Width=${fmt(osc.bbWidthPct, "%")}, Posisi=${fmt(osc.bbPositionPct, "%")}, BB Squeeze=${osc.isBollingerSqueeze}")
            appendLine("Pola Candle Terkini: ${osc.candlePattern ?: "Tidak ada pola ekstrem"} (${osc.candlePatternBias ?: "-"}) | OBV Trend: ${osc.obvTrend ?: "-"}")
        } ?: appendLine("Data osilator pro tidak tersedia.")

        appendLine("\n=== BANDARMOLOGI PROXY (VWAP, CMF, VOLUME SPIKE) ===")
        detail.bandarmologi?.let { b ->
            appendLine("Fase: ${b.phase ?: "-"} | VWAP20: ${fmt(b.vwap20)} | VWAP60: ${fmt(b.vwap60)} | Harga vs VWAP20: ${fmt(b.priceVsVwapPct, "%")}")
            appendLine("CMF20: ${fmt(b.cmf20)} | Volume Spike Ratio: ${fmt(b.volumeSpikeRatio, "x")} | Up/Down Vol Ratio: ${fmt(b.upDownVolRatio)} | OBV: ${b.obvTrend ?: "-"}")
            appendLine("Ringkasan Aliran Dana: ${b.summaryNote ?: "-"}")
        } ?: appendLine("Data bandarmologi proxy tidak tersedia.")

        if (stockbit?.available == true) {
            appendLine("\n=== DATA LIVE STOCKBIT (BANDARMOLOGY, ORDERBOOK & KEYSTATS) ===")
            stockbit.bandar?.let { sb ->
                appendLine(
                    "Broker AccDist: ${sb.brokerAccDist ?: "-"} | Top1=${sb.top1AccDist ?: "-"} | Top3=${sb.top3AccDist ?: "-"} | Top5=${sb.top5AccDist ?: "-"}"
                )
                appendLine(
                    "Net Foreign Value: ${BeiPricing.formatIdr(sb.netForeignValue)} | Buyer=${sb.totalBuyer} vs Seller=${sb.totalSeller} | Avg=${fmt(sb.average)}"
                )
            }
            stockbit.orderbook?.let { ob ->
                appendLine(
                    "Orderbook: Last=${fmt(ob.lastPrice)} | ARA=${fmt(ob.ara)} | ARB=${fmt(ob.arb)} | Net Foreign=${BeiPricing.formatIdr(ob.netForeign)}"
                )
            }
            stockbit.keystats?.let { ks ->
                appendLine(
                    "Keystats Stockbit: PER=${fmt(ks.peRatio, "x")} | PBV=${fmt(ks.pbv, "x")} | ROE=${fmt(ks.roe, "%")} | DER=${fmt(ks.der, "x")}"
                )
            }
            stockbit.overlayWarning?.takeIf { it.isNotBlank() }?.let { warn ->
                appendLine("Peringatan Overlay Stockbit: $warn")
            }
        }

        appendLine("\n=== BACKTEST WALK-FORWARD HISTORIS (NET FEE BEI) ===")
        detail.backtest?.let { bt ->
            appendLine("Total Trade: ${bt.totalTrades} (Menang=${bt.wins}, Kalah=${bt.losses}) | Win Rate: ${fmt(bt.winRatePct, "%")} | Profit Factor: ${fmt(bt.profitFactor)} | Expectancy: ${fmt(bt.expectancyPct, "%")}/trade")
            appendLine("Avg Net Return: ${fmt(bt.avgReturnNetPct, "%")} | Kumulatif: ${fmt(bt.cumulativeReturnPct, "%")} | Max Drawdown: ${fmt(bt.maxDrawdownPct, "%")} | Sampel: ${bt.sampleDays} hari")
            appendLine("Catatan Strategi: ${bt.strategyNote ?: "-"}")
        } ?: appendLine("Data backtest tidak tersedia.")

        appendLine("\n=== FUNDAMENTAL & VALUASI ===")
        detail.fundamental?.let { f ->
            appendLine("Skor Fundamental: ${f.scorePct ?: "n/a"}% (Penalti Forensik: ${f.forensicPenalty ?: 0}) | Catatan: ${f.filingNote ?: "-"}")
            appendLine("PER TTM: ${fmt(f.per, "x")} | Forward PER: ${fmt(f.forwardPer, "x")} | PBV: ${fmt(f.pbv, "x")} | ROE: ${fmt(f.roePct, "%")}")
            appendLine("DER: ${fmt(f.derRatio, "x")} | Div Yield: ${fmt(f.dividendYieldPct, "%")} | NPM: ${fmt(f.npmPct, "%")} | FCF Yield: ${fmt(f.fcfYieldPct, "%")}")
            if (f.highlights.isNotEmpty()) appendLine("Highlights: ${f.highlights.joinToString("; ")}")
            f.bankRatios?.let { br ->
                appendLine("Rasio Bank OJK: NIM=${fmt(br.nimPct, "%")}, NPF=${fmt(br.npfGrossPct, "%")}, CAR=${fmt(br.carPct, "%")}, CASA=${fmt(br.casaPct, "%")}")
            }
        } ?: appendLine("Data fundamental tidak tersedia.")

        val matchingPositions = portfolioPositions.filter { it.ticker.equals(detail.ticker, ignoreCase = true) }
        appendLine("\n=== POSISI PORTOFOLIO PENGGUNA PADA ${detail.ticker} ===")
        if (matchingPositions.isEmpty()) {
            appendLine("Pengguna belum memiliki posisi atau antrean aktif pada ${detail.ticker}.")
        } else {
            matchingPositions.forEach { pos ->
                val refPrice = detail.price ?: pos.lastPrice ?: pos.entryPrice
                val (pnlIdr, pnlPct) = if (pos.status == "MATCHED") {
                    BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, refPrice)
                } else 0.0 to 0.0
                appendLine(
                    "Status=${pos.status} (${pos.orderValidity}) | Lot=${pos.lots} | Entry=${pos.entryPrice} | " +
                        "SL=${pos.stopLoss} | TP1=${pos.takeProfit1} | Net P&L=${fmt(pnlPct, "%")} (Rp ${pnlIdr.toLong()})"
                )
            }
        }

        val recentCandles = detail.candles.takeLast(3)
        if (recentCandles.isNotEmpty()) {
            appendLine("\n=== 3 BAR HARGA TERAKHIR ===")
            recentCandles.forEach { c ->
                appendLine("${c.timestamp}: O=${fmt(c.open)} H=${fmt(c.high)} L=${fmt(c.low)} C=${fmt(c.close)} Vol=${c.volume ?: 0} RSI14=${fmt(c.rsi14)}")
            }
        }
    }

    internal fun buildScreenerBriefingPrompt(
        regime: RegimeResponse?,
        items: List<ScreenerItemDto>,
        syariahOnly: Boolean,
        portfolioPositions: List<PortfolioPositionEntity> = emptyList(),
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): String = buildString {
        appendLine("=== KONTEKS PASAR, PROFIL STRATEGI & FILTER ===")
        appendLine("Profil Strategi: ${tradingProfile.label} (${tradingProfile.shortDesc}) | Min Net R:R=${tradingProfile.minNetRiskReward}x | Skala Risiko=${(tradingProfile.riskScale * 100).toInt()}%")
        appendLine("Mandat Kurasi Profil: ${profileRiskDirective(tradingProfile)}")
        appendLine("Filter Syariah Only Aktif: $syariahOnly | Total Saham Lolos Filter: ${items.size}")
        if (regime != null) {
            appendLine("Rezim IHSG: ${regime.status ?: "-"} (${regime.label ?: "-"}) | Exposure Scale: ${fmt(regime.exposureScale)} | Catatan: ${regime.reason ?: "-"}")
        }

        // Sector rotation snapshot
        val sectorStats = items
            .groupBy { it.sector?.takeIf { s -> s.isNotBlank() } ?: "Lainnya" }
            .mapValues { (_, list) ->
                val avgScore = list.mapNotNull { it.powerScore }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
                val avgRs = list.mapNotNull { it.rsIhsg20d }.takeIf { it.isNotEmpty() }?.average() ?: 0.0
                Triple(list.size, avgScore, avgRs)
            }
            .entries
            .sortedByDescending { it.value.second }
        if (sectorStats.isNotEmpty()) {
            appendLine("\n=== RINGKASAN ROTASI SEKTOR ===")
            sectorStats.take(6).forEach { (sec, stats) ->
                appendLine("$sec (${stats.first} emiten): Avg PowerScore=${fmt(stats.second)} | Avg RS20H=${fmt(stats.third, "%")}")
            }
        }

        if (portfolioPositions.isNotEmpty()) {
            val heldSummary = portfolioPositions.joinToString(", ") { "${it.ticker}(${it.status} ${it.lots}L)" }
            appendLine("\n=== POSISI PORTOFOLIO AKTIF PENGGUNA (HINDARI OVER-CONCENTRATION) ===")
            appendLine(heldSummary)
        }

        val topCandidates = items
            .sortedByDescending { it.powerScore ?: Int.MIN_VALUE }
            .take(12)
        val vetoedOrWeak = items
            .filter { it.vetoCapped || isAvoidOrSellVerdict(it.verdict) }
            .take(5)
        val samplePool = (topCandidates + vetoedOrWeak).distinctBy { it.ticker }

        appendLine("\n=== DATA KANDIDAT SCREENER ===")
        samplePool.forEach { item ->
            appendLine(
                "${item.ticker} (${item.name ?: "-"} | ${item.sector ?: "-"}) | Syariah=${item.isSyariah} | Harga=${fmt(item.price)} (${fmt(item.changePercent, "%")}) | " +
                    "Verdict=${item.verdict ?: "-"} | PowerScore=${item.powerScore ?: "n/a"} | RS20H=${fmt(item.rsIhsg20d, "%")} | " +
                    "Net R:R=${fmt(item.netRiskReward, "x")} | Pattern=${item.candlePattern ?: "-"} | " +
                    "Entry=${fmt(item.entryPrice)} SL=${fmt(item.stopLoss)} TP1=${fmt(item.takeProfit1)} | " +
                    "Veto=${item.vetoCapped} [${item.vetoReasons.joinToString(", ")}]"
            )
        }
    }

    internal fun buildPortfolioAuditPrompt(
        summary: PortfolioSummary,
        regime: RegimeResponse?,
        screenerLookup: Map<String, ScreenerItemDto>,
        tradingProfile: TradingProfile = TradingProfile.SWING
    ): String = buildString {
        appendLine("=== RINGKASAN PORTOFOLIO, PROFIL STRATEGI & REZIM IHSG ===")
        appendLine("Profil Strategi Aktif: ${tradingProfile.label} (${tradingProfile.shortDesc}) | Skala Risiko=${(tradingProfile.riskScale * 100).toInt()}% | Min Net R:R=${tradingProfile.minNetRiskReward}x")
        appendLine("Mandat Risiko Audit: ${profileRiskDirective(tradingProfile)}")
        appendLine("Modal Tertanam (MATCHED): Rp ${summary.totalInvestedIdr.toLong()} | Floating Net P&L: Rp ${summary.totalNetPnlIdr.toLong()} (${fmt(summary.totalNetPnlPct, "%")})")
        if (regime != null) {
            appendLine("Rezim IHSG: ${regime.status ?: "-"} (${regime.label ?: "-"}) | Exposure Scale: ${fmt(regime.exposureScale)}")
        }

        appendLine("\n=== DAFTAR POSISI AKTIF (MATCHED) ===")
        if (summary.matchedPositions.isEmpty()) {
            appendLine("Tidak ada posisi MATCHED.")
        } else {
            summary.matchedPositions.forEach { pos ->
                val latest = screenerLookup[pos.ticker.uppercase()]
                val refPrice = latest?.price ?: pos.lastPrice ?: pos.entryPrice
                val (pnlIdr, pnlPct) = BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, refPrice)
                appendLine(
                    "MATCHED ${pos.ticker} | ${pos.lots} lot | Avg Beli=${pos.entryPrice} | Harga Skrg=$refPrice | " +
                        "Net P&L=${fmt(pnlPct, "%")} (Rp ${pnlIdr.toLong()}) | SL=${pos.stopLoss} | TP1=${pos.takeProfit1} | " +
                        "Verdict=${latest?.verdict ?: "-"} | PowerScore=${latest?.powerScore ?: "n/a"} | Net R:R=${fmt(latest?.netRiskReward, "x")} | " +
                        "Pattern=${latest?.candlePattern ?: "-"} | Veto=${latest?.vetoReasons?.joinToString(",") ?: "-"}"
                )
            }
        }

        appendLine("\n=== ANTREAN ORDER OPEN ===")
        if (summary.activeOpenOrders.isEmpty()) {
            appendLine("Tidak ada antrean order OPEN.")
        } else {
            summary.activeOpenOrders.forEach { pos ->
                val latest = screenerLookup[pos.ticker.uppercase()]
                appendLine(
                    "OPEN (${pos.orderValidity}) ${pos.ticker} | ${pos.lots} lot | Target Entry=${pos.entryPrice} | Harga Skrg=${latest?.price ?: pos.lastPrice ?: "n/a"} | " +
                        "SL=${pos.stopLoss} | TP1=${pos.takeProfit1} | Verdict=${latest?.verdict ?: "-"} | PowerScore=${latest?.powerScore ?: "n/a"} | Veto=${latest?.vetoReasons?.joinToString(",") ?: "-"}"
                )
            }
        }
    }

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

    private fun fmt(value: Double?, suffix: String = ""): String {
        return if (value == null || !value.isFinite()) "n/a"
        else String.format(Locale.US, "%.2f%s", value, suffix)
    }

    private fun profileRiskDirective(profile: TradingProfile): String = when (profile) {
        TradingProfile.DEFENSIVE ->
            "Prioritaskan perlindungan modal secara ketat. Wajibkan konfluensi tren mingguan (1W) & harian (1D) bullish, fundamental sehat, dan Net R:R >= 1.8x. Hindari entry counter-trend atau mengejar breakout yang sudah jauh dari MA20; lebih baik sarankan HOLD/TAKE_PROFIT jika sinyal meragukan."
        TradingProfile.SWING ->
            "Gunakan pendekatan seimbang berbasis konfluensi 5 pilar (Tren MTF, Momentum, Bandarmologi, Fundamental, Risk/Reward) dengan Net R:R >= 1.5x. Fokus pada area pullback dekat MA20/VWAP20 dengan invalidasi Stop Loss 1x ATR yang disiplin."
        TradingProfile.AGGRESSIVE ->
            "Fokus pada akselerasi momentum jangka pendek, breakout volume, ekspansi Bollinger Squeeze, dan lonjakan akumulasi Bandarmologi dengan ambang Net R:R >= 1.2x. Tetap tegaskan Stop Loss ketat untuk membatasi risiko whipsaw dan patuhi aturan Veto/Syariah."
    }

    private fun nowWibLabel(): String {
        return WibDateFormatters.get("HH:mm 'WIB'").format(Date())
    }
}
