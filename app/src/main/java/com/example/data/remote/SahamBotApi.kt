package com.example.data.remote

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface SahamBotApi {
    @GET("api/health")
    suspend fun getHealth(): HealthResponse

    @GET("api/regime")
    suspend fun getRegime(): RegimeResponse

    @GET("api/screener")
    suspend fun getScreener(
        @Query("syariah_only") syariahOnly: Boolean = true,
        @Query("signal") signal: String = "ALL",
        @Query("q") query: String = ""
    ): ScreenerResponse

    @GET("api/stocks/{ticker}/detail")
    suspend fun getStockDetail(
        @Path("ticker") ticker: String,
        @Query("period") period: String = "1y",
        @Query("interval") interval: String = "1d"
    ): StockDetailResponse

    @GET("api/stockbit/status")
    suspend fun getStockbitStatus(
        @Header("X-Stockbit-Token") stockbitToken: String? = null,
        @Header("X-Stockbit-Refresh-Token") stockbitRefreshToken: String? = null
    ): StockbitStatusDto

    @GET("api/stocks/{ticker}/stockbit")
    suspend fun getStockbitEnrichment(
        @Path("ticker") ticker: String,
        @Header("X-Stockbit-Token") stockbitToken: String? = null,
        @Header("X-Stockbit-Refresh-Token") stockbitRefreshToken: String? = null
    ): StockbitEnrichmentDto

    @POST("api/stockbit/refresh")
    suspend fun refreshStockbitToken(
        @Header("X-Stockbit-Refresh-Token") stockbitRefreshToken: String
    ): StockbitRefreshResponseDto

    @GET("api/tracker/report")
    suspend fun getTrackerReport(): TrackerReportResponse

    @POST("api/tracker/record")
    suspend fun recordToTracker(@Body request: TrackerRecordRequest): TrackerActionResponse

    @POST("api/tracker/evaluate")
    suspend fun evaluateTracker(): TrackerActionResponse

    @POST("api/devices/register")
    suspend fun registerDeviceToken(@Body request: DeviceRegisterRequest): DeviceRegisterResponse

    @POST("api/ai/generate")
    suspend fun generateAi(@Body request: AiGenerateRequest): AiGenerateResponse

    @POST("api/ai/chat")
    suspend fun chatAi(@Body request: AiChatRequest): AiChatResponse

    @GET("report/live-progress")
    suspend fun getAlphaLiveProgress(
        @Query("engine_version") engineVersion: String = "v1"
    ): AlphaLiveProgressDto

    @GET("report/warehouse-status")
    suspend fun getAlphaWarehouseStatus(): AlphaWarehouseStatusDto

    @GET("api/stockbit/broker-trend/{ticker}")
    suspend fun getStockbitBrokerTrend(
        @Path("ticker") ticker: String,
        @Query("days") days: Int = 5
    ): StockbitBrokerTrendDto

    @GET("api/stocks/{ticker}/forensic")
    suspend fun getStockForensic(
        @Path("ticker") ticker: String
    ): ForensicFundamentalDto

    @GET("api/stocks/{ticker}/calendar")
    suspend fun getStockCalendarEvents(
        @Path("ticker") ticker: String
    ): StockCalendarEventsDto

    @GET("api/ml-shadow/report")
    suspend fun getMlShadowReport(): MlShadowReportDto

    @GET("api/ml-shadow/rankings")
    suspend fun getMlShadowRankings(
        @Query("date") date: String = "latest",
        @Query("limit") limit: Int = 20
    ): MlShadowRankingsResponseDto

    @GET("api/ml-shadow/ticker/{ticker}")
    suspend fun getMlShadowTicker(
        @Path("ticker") ticker: String
    ): MlShadowTickerResponseDto

    @POST("api/ml-shadow/catalyst/{ticker}/audit")
    suspend fun runMlCatalystAudit(
        @Path("ticker") ticker: String,
        @Query("force") force: Boolean = false
    ): MlCatalystTickerResponseDto

    @GET("api/shadow-v2/report")
    suspend fun getShadowV2Report(): ShadowV2ReportDto

    @GET("api/shadow-v2/rankings")
    suspend fun getShadowV2Rankings(
        @Query("engine") engine: String = "hybrid_70ml_30v1_2",
        @Query("date") date: String = "latest",
        @Query("limit") limit: Int = 10
    ): ShadowV2RankingsResponseDto

    @GET("api/shadow-v2/promotion-readiness")
    suspend fun getPostFreezeReadiness(): PostFreezeReadinessResponseDto
}
