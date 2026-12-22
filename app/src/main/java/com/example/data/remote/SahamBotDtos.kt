package com.example.data.remote

import androidx.compose.runtime.Immutable

import com.squareup.moshi.FromJson
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.squareup.moshi.JsonReader
import com.squareup.moshi.JsonWriter
import com.squareup.moshi.ToJson

/**
 * Custom Moshi adapter that sanitizes accidental NaN / Infinity values from Python/pandas backends
 * into null instead of throwing JsonDataException.
 */
class SafeDoubleAdapter {
    @FromJson
    fun fromJson(reader: JsonReader): Double? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.NUMBER -> {
                val value = reader.nextDouble()
                if (value.isFinite()) value else null
            }
            JsonReader.Token.STRING -> {
                val raw = reader.nextString().trim()
                if (raw.equals("nan", ignoreCase = true) ||
                    raw.equals("inf", ignoreCase = true) ||
                    raw.equals("-inf", ignoreCase = true) ||
                    raw.equals("infinity", ignoreCase = true) ||
                    raw.equals("-infinity", ignoreCase = true) ||
                    raw.isEmpty()
                ) {
                    null
                } else {
                    raw.toDoubleOrNull()?.takeIf { it.isFinite() }
                }
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    @ToJson
    fun toJson(writer: JsonWriter, value: Double?) {
        if (value == null || !value.isFinite()) {
            writer.nullValue()
        } else {
            writer.value(value)
        }
    }

    @FromJson
    fun pillarScoresFromJson(reader: JsonReader): PillarScoresDto? {
        if (reader.peek() == JsonReader.Token.NULL) {
            reader.nextNull<Unit>()
            return null
        }
        var trendMtf = 0
        var momentum = 0
        var bandarmologi = 0
        var fundamental = -1
        var riskReward = 0
        var profileName = "SWING"
        var dominantSignal: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "trendMtf" -> trendMtf = readSafeInt(reader) ?: 0
                "momentum" -> momentum = readSafeInt(reader) ?: 0
                "bandarmologi" -> bandarmologi = readSafeInt(reader) ?: 0
                "fundamental" -> fundamental = readSafeInt(reader) ?: -1
                "riskReward" -> riskReward = readSafeInt(reader) ?: 0
                "profileName" -> profileName = readSafeString(reader) ?: "SWING"
                "dominantSignal" -> dominantSignal = readSafeString(reader)
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return PillarScoresDto(
            trendMtf = trendMtf,
            momentum = momentum,
            bandarmologi = bandarmologi,
            fundamental = fundamental,
            riskReward = riskReward,
            profileName = profileName,
            dominantSignal = dominantSignal
        )
    }

    @ToJson
    fun pillarScoresToJson(writer: JsonWriter, value: PillarScoresDto?) {
        if (value == null) {
            writer.nullValue()
            return
        }
        writer.beginObject()
        writer.name("trendMtf").value(value.trendMtf)
        writer.name("momentum").value(value.momentum)
        writer.name("bandarmologi").value(value.bandarmologi)
        writer.name("fundamental")
        if (value.fundamental < 0) writer.nullValue() else writer.value(value.fundamental)
        writer.name("riskReward").value(value.riskReward)
        writer.name("profileName").value(value.profileName)
        writer.name("dominantSignal")
        if (value.dominantSignal == null) writer.nullValue() else writer.value(value.dominantSignal)
        writer.endObject()
    }

    private fun readSafeInt(reader: JsonReader): Int? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.NUMBER -> {
                val value = reader.nextDouble()
                if (value.isFinite()) value.toInt() else null
            }
            JsonReader.Token.STRING -> {
                reader.nextString().trim().toDoubleOrNull()?.takeIf { it.isFinite() }?.toInt()
            }
            else -> {
                reader.skipValue()
                null
            }
        }
    }

    private fun readSafeString(reader: JsonReader): String? {
        return when (reader.peek()) {
            JsonReader.Token.NULL -> {
                reader.nextNull<Unit>()
                null
            }
            JsonReader.Token.STRING -> reader.nextString()
            else -> {
                reader.skipValue()
                null
            }
        }
    }
}

@Immutable
@JsonClass(generateAdapter = true)
data class OverlayFlagsDto(
    val overlayBandar: Boolean? = null,
    val overlayForensic: Boolean? = null,
    val overlayLiquidity: Boolean? = null,
    val overlayShadowMode: Boolean? = null,
    val overlaySectorRegime: Boolean? = null,
    val overlayCalendar: Boolean? = null,
    val overlayPortfolioRisk: Boolean? = null
) {
    companion object {
        fun fromMap(map: Map<String, Boolean>?): OverlayFlagsDto {
            if (map == null) return OverlayFlagsDto()
            return OverlayFlagsDto(
                overlayBandar = map["overlayBandar"] ?: map["overlay_bandar"],
                overlayForensic = map["overlayForensic"] ?: map["overlay_forensic"],
                overlayLiquidity = map["overlayLiquidity"] ?: map["overlay_liquidity"],
                overlayShadowMode = map["overlayShadowMode"] ?: map["overlay_shadow_mode"],
                overlaySectorRegime = map["overlaySectorRegime"] ?: map["overlay_sector_regime"],
                overlayCalendar = map["overlayCalendar"] ?: map["overlay_calendar"],
                overlayPortfolioRisk = map["overlayPortfolioRisk"] ?: map["overlay_portfolio_risk"]
            )
        }
    }
}

@Immutable
@JsonClass(generateAdapter = true)
data class HealthResponse(
    val status: String? = null,
    val service: String? = null,
    val version: String? = null,
    val syariahCount: Int? = null,
    val serverTimeWib: String? = null,
    val overlayFlags: Map<String, Boolean>? = null
) {
    val parsedOverlayFlags: OverlayFlagsDto
        get() = OverlayFlagsDto.fromMap(overlayFlags)
}

@Immutable
@JsonClass(generateAdapter = true)
data class RegimeResponse(
    val status: String? = null,
    val label: String? = null,
    val exposureScale: Double? = null,
    val close: Double? = null,
    val sma50: Double? = null,
    val sma200: Double? = null,
    val gapPct: Double? = null,
    val vol20Pct: Double? = null,
    val asOf: String? = null,
    val reason: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class ScreenerResponse(
    val updatedAt: String? = null,
    val regime: String? = null,
    val items: List<ScreenerItemDto> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class ScreenerItemDto(
    val ticker: String,
    val name: String? = null,
    val sector: String? = null,
    val board: String? = null,
    val isSyariah: Boolean = false,
    val price: Double? = null,
    val changePercent: Double? = null,
    val asOf: String? = null,
    val isIntradayBar: Boolean = false,
    val verdict: String? = null,
    val powerScore: Int? = null,
    val rawPower: Int? = null,
    val vetoCapped: Boolean = false,
    val vetoReasons: List<String> = emptyList(),
    val entryPrice: Double? = null,
    val stopLoss: Double? = null,
    val takeProfit1: Double? = null,
    val rsIhsg20d: Double? = null,
    val netRiskReward: Double? = null,
    val candlePattern: String? = null,
    val probTpPct: Int? = null,
    val probSlPct: Int? = null,
    val expectedR: Double? = null,
    val sparklinePrices: List<Double> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class PillarScoresDto(
    val trendMtf: Int,
    val momentum: Int,
    val bandarmologi: Int,
    val fundamental: Int = -1,
    val riskReward: Int,
    val profileName: String = "SWING",
    val dominantSignal: String? = null
) {
    val hasFundamentalData: Boolean
        get() = fundamental >= 0

    val fundamentalOrNull: Int?
        get() = fundamental.takeIf { it >= 0 }
}

@Immutable
@JsonClass(generateAdapter = true)
data class StockDetailResponse(
    val ticker: String,
    val name: String? = null,
    val sector: String? = null,
    val board: String? = null,
    val isSyariah: Boolean = false,
    val asOf: String? = null,
    val isIntradayBar: Boolean = false,
    val price: Double? = null,
    val changePercent: Double? = null,
    val powerScore: PowerScoreDto? = null,
    val pillarScores: PillarScoresDto? = null,
    val fiftyTwoWeekHigh: Double? = null,
    val fiftyTwoWeekLow: Double? = null,
    val distFrom52wHighPct: Double? = null,
    val cek: CekDto? = null,
    val levels: LevelsDto? = null,
    val fundamental: FundamentalDto? = null,
    val multiTimeframe: MultiTimeframeDto? = null,
    val oscillators: ProOscillatorsDto? = null,
    val bandarmologi: BandarmologiProxyDto? = null,
    val backtest: BacktestSummaryDto? = null,
    val candles: List<CandleDto> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class MultiTimeframeDto(
    val weeklyTrend: String? = null,
    val weeklyRsi14: Double? = null,
    val weeklyMacdHist: Double? = null,
    val dailyTrend: String? = null,
    val alignment: String? = null,
    val alignmentLabel: String? = null,
    val divergence: String? = null,
    val divergenceNote: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class ProOscillatorsDto(
    val adx14: Double? = null,
    val plusDi14: Double? = null,
    val minusDi14: Double? = null,
    val trendStrength: String? = null,
    val stochK: Double? = null,
    val stochD: Double? = null,
    val stochZone: String? = null,
    val bbUpper: Double? = null,
    val bbMiddle: Double? = null,
    val bbLower: Double? = null,
    val bbWidthPct: Double? = null,
    val bbPositionPct: Double? = null,
    val obvTrend: String? = null,
    val isBollingerSqueeze: Boolean = false,
    val candlePattern: String? = null,
    val candlePatternBias: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class BandarmologiProxyDto(
    val phase: String? = null,
    val vwap20: Double? = null,
    val vwap60: Double? = null,
    val priceVsVwapPct: Double? = null,
    val cmf20: Double? = null,
    val volumeSpikeRatio: Double? = null,
    val upDownVolRatio: Double? = null,
    val obvTrend: String? = null,
    val summaryNote: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class BacktestSummaryDto(
    val totalTrades: Int = 0,
    val wins: Int = 0,
    val losses: Int = 0,
    val winRatePct: Double? = null,
    val profitFactor: Double? = null,
    val avgReturnNetPct: Double? = null,
    val cumulativeReturnPct: Double? = null,
    val maxDrawdownPct: Double? = null,
    val expectancyPct: Double? = null,
    val sampleDays: Int = 0,
    val strategyNote: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class PowerScoreDto(
    val pct: Int? = null,
    val rawPower: Int? = null,
    val rating: String? = null,
    val vetoCapped: Boolean = false,
    val vetoReasons: List<String> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class CekDto(
    val verdict: String? = null,
    val points: Int? = null,
    val bullPoints: List<String> = emptyList(),
    val bearPoints: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class LevelsDto(
    val swingSupport: Double? = null,
    val swingResistance: Double? = null,
    val poc60d: Double? = null,
    val entryPullbackMa20: Double? = null,
    val sl1xAtr: Double? = null,
    val tp1: Double? = null,
    val tp2: Double? = null,
    val bepAfterTp1: Double? = null,
    val trailingStopChandelier: Double? = null,
    val netRiskRewardRatio: Double? = null,
    val arbLimitPct: Double? = null,
    val arbGapRisk: Boolean = false,
    val entryFillOdds: EntryFillOddsDto? = null,
    val tripleBarrier: TripleBarrierForecastDto? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class TripleBarrierForecastDto(
    val horizonDays: Int = 20,
    val probTpPct: Int = 36,
    val probSlPct: Int = 36,
    val probTimeoutPct: Int = 28,
    val expectedR: Double = 0.0,
    val rawSampleCount: Int = 0,
    val medianResolveDays: Int = 10,
    val matchTier: String = "BASELINE",
    val confidenceTier: String = "SAMPEL_MINIM"
)

@Immutable
@JsonClass(generateAdapter = true)
data class EntryFillOddsDto(
    val targetEntry: Double? = null,
    val distAtr: Double? = null,
    val probability: String? = null,
    val expiryDays: Int? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class FundamentalDto(
    val currency: String? = null,
    val per: Double? = null,
    val forwardPer: Double? = null,
    val pbv: Double? = null,
    val roePct: Double? = null,
    val derRatio: Double? = null,
    val dividendYieldPct: Double? = null,
    val npmPct: Double? = null,
    val fcfYieldPct: Double? = null,
    val marketCapIdr: Double? = null,
    val scorePct: Int? = null,
    val forensicPenalty: Int? = null,
    val filingNote: String? = null,
    val highlights: List<String> = emptyList(),
    val bankRatios: BankRatiosDto? = null,
    val quarterly: List<QuarterlyMetricDto> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class BankRatiosDto(
    val nimPct: Double? = null,
    val npfGrossPct: Double? = null,
    val carPct: Double? = null,
    val casaPct: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class QuarterlyMetricDto(
    val period: String? = null,
    val revenueGrowthPct: Double? = null,
    val netIncomeGrowthPct: Double? = null,
    val npmPct: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class CandleDto(
    val timestamp: String,
    val open: Double? = null,
    val high: Double? = null,
    val low: Double? = null,
    val close: Double? = null,
    val volume: Long? = null,
    val sma20: Double? = null,
    val sma50: Double? = null,
    val sma200: Double? = null,
    val rsi14: Double? = null,
    val macd: Double? = null,
    val macdSignal: Double? = null,
    val macdHist: Double? = null,
    val bbUpper: Double? = null,
    val bbMiddle: Double? = null,
    val bbLower: Double? = null,
    val vwap20: Double? = null,
    val stochK: Double? = null,
    val stochD: Double? = null,
    val adx14: Double? = null,
    val plusDi14: Double? = null,
    val minusDi14: Double? = null,
    val obv: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class TrackerSignalRecordDto(
    val id: Long = 0L,
    val ticker: String,
    val verdict: String? = null,
    val powerScore: Int? = null,
    val currentPrice: Double? = null,
    val entryPrice: Double? = null,
    val stopLoss: Double? = null,
    val takeProfit1: Double? = null,
    val regime: String? = null,
    val status: String = "PENDING",
    val signalTime: String? = null,
    val priceTime: String? = null,
    val rawPower: Int? = null,
    val vetoReasons: List<String>? = null,
    val appRegime: String? = null,
    val schemaVersion: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class TrackerRecordsResponse(
    val records: List<TrackerSignalRecordDto> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class TrackerReportResponse(
    val totalRecords: Int = 0,
    val pending: Int = 0,
    val open: Int = 0,
    val expiredUnfilled: Int = 0,
    val filledCount: Int = 0,
    val closedCount: Int = 0,
    val fillRatePct: Double? = null,
    val tp1HitCount: Int = 0,
    val slHitCount: Int = 0,
    val winRatePct: Double? = null,
    val slRatePct: Double? = null,
    val avgClosedReturnPct: Double? = null,
    val byRegime: Map<String, RegimeBreakdownDto> = emptyMap()
)

@Immutable
@JsonClass(generateAdapter = true)
data class RegimeBreakdownDto(
    val total: Int = 0,
    val filled: Int = 0,
    val tp1: Int = 0,
    val sl: Int = 0
)

@Immutable
@JsonClass(generateAdapter = true)
data class TrackerRecordRequest(
    val ticker: String,
    val verdict: String? = null,
    val powerScore: Int? = null,
    val currentPrice: Double? = null,
    val entryPrice: Double? = null,
    val stopLoss: Double? = null,
    val takeProfit1: Double? = null,
    val regime: String? = null,
    val signalTime: String? = null,
    val priceTime: String? = null,
    val rawPower: Int? = null,
    val vetoReasons: List<String>? = null,
    val appRegime: String? = null,
    val schemaVersion: String = "1.1",
    val overlaySnapshot: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class TrackerActionResponse(
    val status: String? = null,
    val message: String? = null,
    val updatedCount: Int? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class DeviceRegisterRequest(
    val token: String,
    val platform: String = "android",
    val appVersion: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class DeviceRegisterResponse(
    val status: String? = null,
    val registeredDevices: Int? = null,
    val fcmConfigured: Boolean? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class AiGenerateRequest(
    val systemPrompt: String,
    val userPrompt: String,
    val expectJson: Boolean = true,
    val temperature: Double = 0.25
)

@Immutable
@JsonClass(generateAdapter = true)
data class AiGenerateResponse(
    val status: String? = null,
    val text: String? = null,
    val model: String? = null,
    val geminiConfigured: Boolean? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class AiChatTurnDto(
    val role: String,
    val text: String
)

@Immutable
@JsonClass(generateAdapter = true)
data class AiChatRequest(
    val systemPrompt: String,
    val history: List<AiChatTurnDto> = emptyList(),
    val message: String,
    val temperature: Double = 0.35
)

@Immutable
@JsonClass(generateAdapter = true)
data class AiChatResponse(
    val status: String? = null,
    val reply: String? = null,
    val model: String? = null,
    val geminiConfigured: Boolean? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitRefreshedTokensDto(
    val accessToken: String = "",
    val refreshToken: String? = null,
    val expiresAt: String? = null,
    val expiresInSeconds: Long? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitStatusDto(
    val configured: Boolean = false,
    val valid: Boolean = false,
    val expiresAt: String? = null,
    val expiresInSeconds: Long? = null,
    val circuitState: String = "CLOSED",
    val retryAfterSeconds: Long? = null,
    val ephemeral: Boolean = true,
    val source: String? = null,
    val message: String? = null,
    val refreshedTokens: StockbitRefreshedTokensDto? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitRefreshResponseDto(
    val refreshed: Boolean = false,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val expiresAt: String? = null,
    val expiresInSeconds: Long? = null,
    val status: StockbitStatusDto? = null,
    val message: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitBrokerRowDto(
    val code: String = "",
    val lots: Double = 0.0,
    val value: Double = 0.0,
    val avgPrice: Double? = null,
    val type: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitBandarDto(
    val sessionDate: String? = null,
    val brokerAccDist: String? = null,
    val top1AccDist: String? = null,
    val top3AccDist: String? = null,
    val top5AccDist: String? = null,
    val totalBuyer: Int? = null,
    val totalSeller: Int? = null,
    val average: Double? = null,
    val netForeignValue: Double? = null,
    val brokersBuy: List<StockbitBrokerRowDto> = emptyList(),
    val brokersSell: List<StockbitBrokerRowDto> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitOrderbookLevelDto(
    val price: Double = 0.0,
    val volume: Long = 0L,
    val frequency: Int = 0
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitOrderbookDto(
    val lastPrice: Double? = null,
    val ara: Double? = null,
    val arb: Double? = null,
    val foreignBuy: Double? = null,
    val foreignSell: Double? = null,
    val netForeign: Double? = null,
    val marketClosed: Boolean = false,
    val bids: List<StockbitOrderbookLevelDto> = emptyList(),
    val offers: List<StockbitOrderbookLevelDto> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitKeystatsDto(
    val peRatio: Double? = null,
    val pbv: Double? = null,
    val roe: Double? = null,
    val der: Double? = null,
    val eps: Double? = null,
    val netMargin: Double? = null,
    val dividendYield: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitEnrichmentDto(
    val ticker: String = "",
    val available: Boolean = false,
    val reason: String? = null,
    val status: StockbitStatusDto? = null,
    val bandar: StockbitBandarDto? = null,
    val orderbook: StockbitOrderbookDto? = null,
    val keystats: StockbitKeystatsDto? = null,
    val overlayWarning: String? = null,
    val refreshedTokens: StockbitRefreshedTokensDto? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class AlphaTargetProgressDto(
    @Json(name = "goal_effective_n") val goalEffectiveN: Int = 300,
    @Json(name = "raw_collected") val rawCollected: Int = 0,
    @Json(name = "raw_mature") val rawMature: Int = 0,
    @Json(name = "effective_collected") val effectiveCollected: Int = 0,
    @Json(name = "effective_mature") val effectiveMature: Int = 0,
    @Json(name = "pct_complete") val pctComplete: Double = 0.0,
    @Json(name = "est_ready_date_wib") val estReadyDateWib: String? = null,
    @Json(name = "alert_ready") val alertReady: Boolean = false
)

@Immutable
@JsonClass(generateAdapter = true)
data class AlphaLiveProgressDto(
    val status: String = "COLLECTING",
    @Json(name = "contract_version") val contractVersion: String = "LIVE_EVAL_V1.1",
    @Json(name = "engine_version") val engineVersion: String = "v1",
    @Json(name = "distinct_live_days") val distinctLiveDays: Int = 0,
    @Json(name = "distinct_live_tickers") val distinctLiveTickers: Int = 0,
    @Json(name = "broker_snapshots_persisted") val brokerSnapshotsPersisted: Int = 0,
    @Json(name = "paper_portfolio_active") val paperPortfolioActive: Int = 0,
    @Json(name = "target_1_pillar_calibration") val target1PillarCalibration: AlphaTargetProgressDto? = null,
    @Json(name = "target_2_decision_edge") val target2DecisionEdge: AlphaTargetProgressDto? = null,
    @Json(name = "checked_at_wib") val checkedAtWib: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class AlphaMarketExtremesDto(
    @Json(name = "trade_date") val tradeDate: String? = null,
    @Json(name = "universe_checked") val universeChecked: Int = 0,
    @Json(name = "ara_count") val araCount: Int = 0,
    @Json(name = "arb_count") val arbCount: Int = 0
)

@Immutable
@JsonClass(generateAdapter = true)
data class AlphaArbRuleDto(
    @Json(name = "arb_pct") val arbPct: Double = 15.0,
    val rule: String? = null,
    @Json(name = "effective_window") val effectiveWindow: String? = null,
    @Json(name = "rp1_floor_max_price") val rp1FloorMaxPrice: Int? = null,
    @Json(name = "trade_date") val tradeDate: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitCronSessionStatusDto(
    val configured: Boolean = false,
    val hasRefreshToken: Boolean = false,
    val persisted: Boolean = false,
    val accessExpiresAt: String? = null,
    val accessValid: Boolean = false,
    val refreshExpiresAt: String? = null,
    val refreshValid: Boolean = false,
    val refreshRemainingHours: Double? = null,
    val needsRenewalSoon: Boolean = false
)

@Immutable
@JsonClass(generateAdapter = true)
data class AlphaWarehouseStatusDto(
    val status: String = "OK",
    @Json(name = "broker_snapshots") val brokerSnapshots: Int = 0,
    @Json(name = "daily_extremes_days") val dailyExtremesDays: Int = 0,
    @Json(name = "foreign_flow_rows") val foreignFlowRows: Int = 0,
    @Json(name = "broker_flow_rows") val brokerFlowRows: Int = 0,
    @Json(name = "macro_rows") val macroRows: Int = 0,
    @Json(name = "news_sentiment_rows") val newsSentimentRows: Int = 0,
    @Json(name = "microstructure_flags_rows") val microstructureFlagsRows: Int = 0,
    @Json(name = "fca_flagged_count") val fcaFlaggedCount: Int = 0,
    @Json(name = "fca_tickers") val fcaTickers: List<String> = emptyList(),
    @Json(name = "corporate_catalysts_archived") val corporateCatalystsArchived: Int = 0,
    @Json(name = "latest_extremes") val latestExtremes: AlphaMarketExtremesDto? = null,
    @Json(name = "latest_macro_date") val latestMacroDate: String? = null,
    @Json(name = "latest_news_date") val latestNewsDate: String? = null,
    @Json(name = "active_arb_rule") val activeArbRule: AlphaArbRuleDto? = null,
    @Json(name = "stockbit_cron_session") val stockbitCronSession: StockbitCronSessionStatusDto? = null,
    @Json(name = "checked_at_wib") val checkedAtWib: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockbitBrokerTrendDto(
    val schemaVersion: String? = "1.0",
    val ticker: String = "",
    val daysRequested: Int = 5,
    val dataStatus: String? = null,
    val sessionsAvailable: Int = 0,
    val accSessionsCount: Int = 0,
    val distSessionsCount: Int = 0,
    val cumulativeNetForeignIdr: Double? = null,
    val top3ConsistencyPct: Double? = null,
    val latestBrokerAvgPrice: Double? = null,
    val trendLabel: String? = null,
    val summaryNote: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class ForensicFundamentalDto(
    val schemaVersion: String? = "1.0",
    val ticker: String = "",
    val sector: String? = null,
    val isFinancialSector: Boolean? = null,
    val dataStatus: String? = null,
    val availableMetricsCount: Int = 0,
    val totalMetricsCount: Int = 5,
    val operatingCashflowIdr: Double? = null,
    val netIncomeTtmIdr: Double? = null,
    val ocfToNetIncomeRatio: Double? = null,
    val freeCashflowIdr: Double? = null,
    val payoutRatioPct: Double? = null,
    val dividendToFcfPct: Double? = null,
    val ebitIdr: Double? = null,
    val ebitdaIdr: Double? = null,
    val interestExpenseIdr: Double? = null,
    val interestCoverageRatio: Double? = null,
    val totalDebtIdr: Double? = null,
    val netDebtToEbitda: Double? = null,
    val roePct: Double? = null,
    val npmPct: Double? = null,
    val per: Double? = null,
    val pbv: Double? = null,
    val sectorMedianPer: Double? = null,
    val sectorMedianPbv: Double? = null,
    val sectorMedianRoe: Double? = null,
    val relativePerDiscountPct: Double? = null,
    val relativePbvDiscountPct: Double? = null,
    val fetchedAt: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockCorporateActionDto(
    val type: String? = null,
    val title: String? = null,
    val date: String? = null,
    val severity: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class StockCalendarEventsDto(
    val schemaVersion: String? = "1.0",
    val ticker: String = "",
    val dataStatus: String? = null,
    val exDividendDate: String? = null,
    val dividendDate: String? = null,
    val earningsDateStart: String? = null,
    val earningsDateEnd: String? = null,
    val lastSplitFactor: String? = null,
    val lastSplitDate: String? = null,
    val corporateActions: List<StockCorporateActionDto> = emptyList(),
    val fetchedAt: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlShadowDriverDto(
    val feature: String = "",
    val label: String = "",
    val direction: String = "POSITIVE",
    val impact: Double = 0.0,
    val value: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlCatalystAuditDto(
    val ticker: String = "",
    val auditDate: String? = null,
    val modelVersion: String? = null,
    val verdict: String = "MIXED",
    val confidencePct: Double = 50.0,
    val sentimentBias: String = "NEUTRAL",
    val bullPoints: List<String> = emptyList(),
    val bearPoints: List<String> = emptyList(),
    val riskFlags: List<String> = emptyList(),
    val catalystSummary: String = "",
    val auditSource: String = "gemini",
    val geminiModel: String? = null,
    val createdAt: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlShadowPredictionDto(
    val signalDate: String? = null,
    val modelVersion: String? = null,
    val modelSha256: String? = null,
    val csRankPct: Double = 0.0,
    val beatIhsgProbPct: Double = 50.0,
    val conformalBandPct: List<Double?> = emptyList(),
    val shadowTier: String = "NEUTRAL",
    val exposureMultiplier: Double = 1.0,
    val regimeIhsg: String? = null,
    val entryRef: Double? = null,
    val closeSl10Ref: Double? = null,
    val topDrivers: List<MlShadowDriverDto> = emptyList(),
    val v1Decision: String? = null,
    val v1ScoreFinal: Double? = null,
    val outcomeStatus: String? = null,
    val outcome20d: Double? = null,
    val excess20d: Double? = null,
    val closeSl10Ret20d: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlShadowTickerResponseDto(
    val status: String = "NOT_FOUND",
    val shadowOnly: Boolean = true,
    val ticker: String = "",
    val prediction: MlShadowPredictionDto? = null,
    val catalystAudit: MlCatalystAuditDto? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlShadowRankingItemDto(
    val ticker: String = "",
    val signalDate: String? = null,
    val modelVersion: String? = null,
    val csRankPct: Double = 0.0,
    val beatIhsgProbPct: Double = 50.0,
    val conformalBandPct: List<Double?> = emptyList(),
    val shadowTier: String = "NEUTRAL",
    val exposureMultiplier: Double = 1.0,
    val regimeIhsg: String? = null,
    val entryRef: Double? = null,
    val closeSl10Ref: Double? = null,
    val topDrivers: List<MlShadowDriverDto> = emptyList(),
    val v1Decision: String? = null,
    val v1ScoreFinal: Double? = null,
    val outcomeStatus: String? = null,
    val catalystVerdict: String? = null,
    val catalystBias: String? = null,
    val catalystSource: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlShadowRankingsResponseDto(
    val status: String = "EMPTY",
    val shadowOnly: Boolean = true,
    val signalDate: String? = null,
    val count: Int = 0,
    val rankings: List<MlShadowRankingItemDto> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlCatalystTickerResponseDto(
    val status: String = "NOT_FOUND",
    val ticker: String = "",
    val audit: MlCatalystAuditDto? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlShadowOosRankIcDto(
    @Json(name = "n_dates") val nDates: Int = 0,
    @Json(name = "mean_ic") val meanIc: Double? = null,
    @Json(name = "std_ic") val stdIc: Double? = null,
    val icir: Double? = null,
    @Json(name = "pos_rate") val posRate: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlShadowCalibrationDto(
    val brier: Double? = null,
    @Json(name = "naive_brier") val naiveBrier: Double? = null,
    val ece: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlShadowTrainingMetaDto(
    @Json(name = "trained_at_utc") val trainedAtUtc: String? = null,
    @Json(name = "n_rows") val nRows: Int = 0,
    @Json(name = "n_unique_dates") val nUniqueDates: Int = 0,
    @Json(name = "date_range") val dateRange: String? = null,
    @Json(name = "lockbox_start") val lockboxStart: String? = null,
    @Json(name = "oos_rank_ic") val oosRankIc: MlShadowOosRankIcDto? = null,
    @Json(name = "calibration_oos_top_half") val calibrationOosTopHalf: MlShadowCalibrationDto? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlShadowLiveEvalDto(
    val matureRows: Int = 0,
    val matureTopAlphaTrades: Int = 0,
    val minRequiredForGate: Int = 30,
    val gateReady: Boolean = false,
    val topAlphaWinRatePct: Double? = null,
    val topAlphaMeanSl10RetPct: Double? = null,
    val topAlphaProfitFactor: Double? = null,
    val topAlphaMeanExcess20dPct: Double? = null,
    val topAlphaBrierScore: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlShadowReportDto(
    val status: String = "OK",
    val shadowOnly: Boolean = true,
    val frozenV1Untouched: Boolean = true,
    val modelLoaded: Boolean = false,
    val modelVersion: String? = null,
    val modelSha256: String? = null,
    val trainingMetadata: MlShadowTrainingMetaDto? = null,
    val totalPredictionsLogged: Int = 0,
    val distinctTradingDays: Int = 0,
    val latestSignalDate: String? = null,
    val liveEvaluation: MlShadowLiveEvalDto? = null,
    val checkedAtWib: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class ShadowV2LiveEvalDto(
    val matureRows: Int = 0,
    val matureDates: Int = 0,
    val meanRankIc: Double? = null,
    val icPosRatePct: Double? = null,
    val matureTopAlphaTrades: Int = 0,
    val minRequiredForGate: Int = 30,
    val gateReady: Boolean = false,
    val topAlphaHold20WinRatePct: Double? = null,
    val topAlphaHold20MeanRetPct: Double? = null,
    val topAlphaHold20ProfitFactor: Double? = null,
    val topAlphaSl10WinRatePct: Double? = null,
    val topAlphaSl10MeanRetPct: Double? = null,
    val topAlphaSl10ProfitFactor: Double? = null,
    val topAlphaMeanExcess20dPct: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class ShadowV2EngineSummaryDto(
    val engineVersion: String = "",
    val totalPredictionsLogged: Int = 0,
    val distinctTradingDays: Int = 0,
    val latestSignalDate: String? = null,
    val withFundamentalsCount: Int = 0,
    val liveEvaluation: ShadowV2LiveEvalDto? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class ShadowV2HeadToHeadEntryDto(
    val matureRows: Int = 0,
    val matureDates: Int = 0,
    val meanRankIc: Double? = null,
    val icPosRatePct: Double? = null,
    val matureActionableTrades: Int = 0,
    val actionableMeanExcess20dPct: Double? = null,
    val topAlphaHold20MeanRetPct: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class ShadowV2ReportDto(
    val status: String = "OK",
    val shadowOnly: Boolean = true,
    val frozenV1Untouched: Boolean = true,
    val primaryExitRule: String? = null,
    val engines: Map<String, ShadowV2EngineSummaryDto> = emptyMap(),
    val headToHeadLive: Map<String, ShadowV2HeadToHeadEntryDto> = emptyMap(),
    val caveats: List<String> = emptyList(),
    val checkedAtWib: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class ShadowV2RankingItemDto(
    val ticker: String = "",
    val signalDate: String? = null,
    val engineVersion: String = "",
    val rawScore: Double = 0.0,
    val vetoCappedScore: Double = 0.0,
    val csRankPct: Double = 0.0,
    val shadowTier: String = "NEUTRAL",
    val ruleDecision: String? = null,
    val regimeIhsg: String? = null,
    val exposureMultiplier: Double = 1.0,
    val fundamentalAvailable: Boolean = false,
    val hardVetoes: List<String> = emptyList(),
    val riskFlags: List<String> = emptyList(),
    val entryRef: Double? = null,
    val closeSl10Ref: Double? = null,
    val v1Decision: String? = null,
    val v1ScoreFinal: Double? = null,
    val mlCsRankPct: Double? = null,
    val outcomeStatus: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class ShadowV2RankingsResponseDto(
    val status: String = "EMPTY",
    val shadowOnly: Boolean = true,
    val frozenV1Untouched: Boolean = true,
    val engineVersion: String = "hybrid_70ml_30v1_2",
    val signalDate: String? = null,
    val count: Int = 0,
    val rankings: List<ShadowV2RankingItemDto> = emptyList()
)

@Immutable
@JsonClass(generateAdapter = true)
data class PostFreezeCheckDto(
    val id: String = "",
    val label: String = "",
    val passed: Boolean = false,
    val current: Double? = null,
    val target: Double? = null,
    val baseline: Double? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlV3WarehouseCoverageDto(
    val brokerFlow: Int = 0,
    val foreignFlow: Int = 0,
    val marketExtremes: Int = 0,
    val fundamentals: Int = 0,
    val macro: Int = 0,
    val newsSentiment: Int = 0,
    val catalystAudits: Int = 0
)

@Immutable
@JsonClass(generateAdapter = true)
data class MlV3ReadinessDto(
    val status: String = "COLLECTING",
    val readyToTrain: Boolean = false,
    val minTradingDaysRequired: Int = 60,
    val minFundamentalDaysRequired: Int = 30,
    val minMatureSamplesRequired: Int = 500,
    val estimatedTradingDaysRemaining: Int = 60,
    val coverageDays: MlV3WarehouseCoverageDto? = null,
    val matureMlShadowRows: Int = 0,
    val featureCount: Int = 17,
    val checkedAtWib: String? = null
)

@Immutable
@JsonClass(generateAdapter = true)
data class PostFreezeReadinessResponseDto(
    val status: String = "OK",
    val frozenV1Untouched: Boolean = true,
    val readyForPostFreezePromotion: Boolean = false,
    val recommendedExitStandard: String? = null,
    val recommendedVetoPolicy: String? = null,
    val recommendedPostFreezeActions: List<String> = emptyList(),
    val promotionChecks: List<PostFreezeCheckDto> = emptyList(),
    val mlV3WarehouseReadiness: MlV3ReadinessDto? = null,
    val checkedAtWib: String? = null
)


