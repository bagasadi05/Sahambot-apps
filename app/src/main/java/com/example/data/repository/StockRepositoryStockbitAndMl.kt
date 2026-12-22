package com.example.data.repository

import com.example.data.local.DataSourceMode
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.ForensicFundamentalDto
import com.example.data.remote.MlCatalystAuditDto
import com.example.data.remote.MlShadowRankingsResponseDto
import com.example.data.remote.MlShadowTickerResponseDto
import com.example.data.remote.StockCalendarEventsDto
import com.example.data.remote.StockbitBrokerTrendDto
import com.example.data.remote.StockbitEnrichmentDto
import com.example.data.remote.StockbitRefreshResponseDto
import com.example.data.remote.StockbitStatusDto
import com.example.data.remote.YahooFinanceClient
import com.example.data.remote.YahooFinanceMapper
import com.example.domain.IdxSyariahUniverse
import com.example.workers.StockbitKeepAliveAction
import com.example.workers.StockbitKeepAlivePolicy
import com.example.workers.StockbitKeepAliveScheduler
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Stockbit Bandarmology/Token lifecycle, ML Shadow v2.1 rankings/catalyst audits,
 * Forensic Fundamentals, and Event Calendar helpers extracted from [StockRepository].
 */
internal suspend fun StockRepository.checkStockbitStatusImpl(): StockbitStatusDto? = withContext(Dispatchers.IO) {
    stockbitTokenMutex.withLock {
        val settings = settingsDataStore.settingsFlow.first()
        if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
            return@withLock stockbitServerRequiredStatus()
        }
        if (!isNetworkAvailable()) return@withLock null
        try {
            val status = DynamicServerClient.getStockbitStatus(
                baseUrl = settings.baseUrl,
                apiKey = settings.apiKey,
                stockbitToken = settings.stockbitAccessToken.takeIf { it.isNotBlank() },
                stockbitRefreshToken = settings.stockbitRefreshToken.takeIf { it.isNotBlank() }
            )
            persistRefreshedStockbitTokensLocked(status.refreshedTokens)
            status
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
}

internal suspend fun StockRepository.fetchStockbitEnrichmentImpl(ticker: String): StockbitEnrichmentDto? =
    withContext(Dispatchers.IO) {
        val cleanTicker = ticker.uppercase().trim().removeSuffix(".JK")
        if (cleanTicker.isEmpty()) return@withContext null
        stockbitTokenMutex.withLock {
            val settings = settingsDataStore.settingsFlow.first()
            if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
                return@withLock StockbitEnrichmentDto(
                    ticker = cleanTicker,
                    available = false,
                    reason = "SERVER_REQUIRED",
                    status = stockbitServerRequiredStatus()
                )
            }
            if (!isNetworkAvailable()) return@withLock null
            try {
                val enrichment = DynamicServerClient.getStockbitEnrichment(
                    baseUrl = settings.baseUrl,
                    apiKey = settings.apiKey,
                    ticker = cleanTicker,
                    stockbitToken = settings.stockbitAccessToken.takeIf { it.isNotBlank() },
                    stockbitRefreshToken = settings.stockbitRefreshToken.takeIf { it.isNotBlank() }
                )
                persistRefreshedStockbitTokensLocked(enrichment.refreshedTokens ?: enrichment.status?.refreshedTokens)
                enrichment
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
    }

internal suspend fun StockRepository.refreshStockbitSessionNowImpl(): StockbitRefreshResponseDto? =
    withContext(Dispatchers.IO) {
        stockbitTokenMutex.withLock {
            val settings = settingsDataStore.settingsFlow.first()
            if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
                return@withLock StockbitRefreshResponseDto(
                    refreshed = false,
                    status = stockbitServerRequiredStatus(),
                    message = StockRepository.STOCKBIT_SERVER_REQUIRED_MSG
                )
            }
            if (settings.stockbitRefreshToken.isBlank() || !isNetworkAvailable()) {
                return@withLock null
            }
            try {
                val response = DynamicServerClient.refreshStockbitToken(
                    baseUrl = settings.baseUrl,
                    apiKey = settings.apiKey,
                    stockbitRefreshToken = settings.stockbitRefreshToken
                )
                if (response.refreshed && !response.accessToken.isNullOrBlank()) {
                    settingsDataStore.updateStockbitTokens(
                        accessToken = response.accessToken,
                        refreshToken = response.refreshToken?.takeIf { it.isNotBlank() }
                    )
                    brokerTrendCache.clear()
                }
                response
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
    }

internal suspend fun StockRepository.keepAliveStockbitSessionIfNeededImpl(
    forceCheck: Boolean
): StockbitKeepAliveOutcome = withContext(Dispatchers.IO) {
    val settings = settingsDataStore.settingsFlow.first()
    val (lastAttemptMs, lastWasTerminalError) = StockbitKeepAliveScheduler.getLastAttemptState(context)
    val evaluation = StockbitKeepAlivePolicy.evaluate(
        dataSourceMode = settings.dataSourceMode,
        baseUrl = settings.baseUrl,
        accessToken = settings.stockbitAccessToken,
        refreshToken = settings.stockbitRefreshToken,
        lastAttemptMs = lastAttemptMs,
        lastWasTerminalError = lastWasTerminalError,
        forceCheck = forceCheck
    )
    when (evaluation.action) {
        StockbitKeepAliveAction.SKIP_NOT_CONFIGURED -> StockbitKeepAliveOutcome.SKIPPED_NOT_CONFIGURED
        StockbitKeepAliveAction.SKIP_COOLDOWN -> StockbitKeepAliveOutcome.SKIPPED_COOLDOWN
        StockbitKeepAliveAction.SKIP_FRESH -> StockbitKeepAliveOutcome.SKIPPED_FRESH
        StockbitKeepAliveAction.NOTIFY_REFRESH_EXPIRED -> {
            StockbitKeepAliveScheduler.recordAttempt(
                context = context,
                outcomeLabel = "Refresh Token habis (perlu login ulang)",
                isTerminalError = true
            )
            StockbitKeepAliveScheduler.maybeNotifySessionExpiredOncePerDay(
                context = context,
                title = "Sesi Stockbit Kadaluwarsa",
                body = "Refresh Token Stockbit sudah habis. Login ulang Stockbit di tab Incognito lalu tempel pasangan token baru di Pengaturan."
            )
            StockbitKeepAliveOutcome.REFRESH_EXPIRED_LOCALLY
        }
        StockbitKeepAliveAction.REFRESH_NOW -> {
            if (!isNetworkAvailable()) {
                return@withContext StockbitKeepAliveOutcome.TRANSIENT_ERROR
            }
            val response = refreshStockbitSessionNow()
            if (response == null) {
                StockbitKeepAliveOutcome.TRANSIENT_ERROR
            } else if (response.refreshed && !response.accessToken.isNullOrBlank()) {
                StockbitKeepAliveScheduler.recordAttempt(
                    context = context,
                    outcomeLabel = "Sesi diperpanjang otomatis",
                    isTerminalError = false
                )
                StockbitKeepAliveOutcome.REFRESHED
            } else {
                val circuit = response.status?.circuitState?.uppercase(Locale.US).orEmpty()
                if (circuit == "TOKEN_EXPIRED") {
                    StockbitKeepAliveScheduler.recordAttempt(
                        context = context,
                        outcomeLabel = "Ditolak Stockbit (perlu token baru)",
                        isTerminalError = true
                    )
                    StockbitKeepAliveScheduler.maybeNotifySessionExpiredOncePerDay(
                        context = context,
                        title = "Sesi Stockbit Perlu Diperbarui",
                        body = "Refresh Token ditolak Stockbit (sesi terotasi/logout di browser lain). Login ulang di tab Incognito lalu tempel token baru di Pengaturan."
                    )
                    StockbitKeepAliveOutcome.TOKEN_EXPIRED
                } else {
                    StockbitKeepAliveScheduler.recordAttempt(
                        context = context,
                        outcomeLabel = "Gagal sementara (${circuit.ifBlank { "NETWORK" }})",
                        isTerminalError = false
                    )
                    StockbitKeepAliveOutcome.TRANSIENT_ERROR
                }
            }
        }
    }
}

internal suspend fun StockRepository.fetchStockbitBrokerTrendImpl(
    ticker: String,
    days: Int,
    forceRefresh: Boolean
): StockbitBrokerTrendDto? = withContext(Dispatchers.IO) {
    val cleanTicker = ticker.uppercase(Locale.US).trim().removeSuffix(".JK")
    if (cleanTicker.isEmpty()) return@withContext null
    val safeDays = days.coerceIn(1, 20)
    val cacheKey = "$cleanTicker|$safeDays"
    val now = System.currentTimeMillis()
    val cached = brokerTrendCache[cacheKey]
    if (!forceRefresh && cached != null && (now - cached.first) < currentBrokerTrendTtlMs()) {
        return@withContext cached.second
    }

    val settings = settingsDataStore.settingsFlow.first()
    if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
        return@withContext StockbitBrokerTrendDto(
            ticker = cleanTicker,
            daysRequested = safeDays,
            dataStatus = "UNAVAILABLE",
            summaryNote = "Mode Standalone — data broker 3D/5D membutuhkan Server saham-bot."
        )
    }
    if (!isNetworkAvailable()) {
        return@withContext cached?.second ?: StockbitBrokerTrendDto(
            ticker = cleanTicker,
            daysRequested = safeDays,
            dataStatus = "UNAVAILABLE",
            summaryNote = "Perangkat sedang offline."
        )
    }
    try {
        val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
        val fresh = api.getStockbitBrokerTrend(ticker = cleanTicker, days = safeDays)
        brokerTrendCache[cacheKey] = now to fresh
        fresh
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        cached?.second ?: StockbitBrokerTrendDto(
            ticker = cleanTicker,
            daysRequested = safeDays,
            dataStatus = "UNAVAILABLE",
            summaryNote = "Tren broker Stockbit belum tersedia saat ini."
        )
    }
}

internal suspend fun StockRepository.loadCachedMlShadowRankingsImpl(): MlShadowRankingsResponseDto? =
    withContext(Dispatchers.IO) {
        mlShadowRankingsCache?.third?.let { return@withContext it }
        val settings = settingsDataStore.settingsFlow.first()
        if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
            return@withContext null
        }
        val raw = runCatching { settingsDataStore.getMlShadowRankingsCacheJson() }.getOrDefault("")
        if (raw.isBlank()) return@withContext null
        val parsed = runCatching {
            DynamicServerClient.moshi.adapter(MlShadowRankingsResponseDto::class.java).fromJson(raw)
        }.getOrNull()
        if (parsed != null && parsed.rankings.isNotEmpty()) {
            // Seed with timestamp 0L so network refresh still triggers when online
            mlShadowRankingsCache = Triple(0L, parsed.rankings.size, parsed)
        }
        parsed
    }

internal suspend fun StockRepository.fetchMlShadowRankingsImpl(
    limit: Int,
    forceRefresh: Boolean
): MlShadowRankingsResponseDto? = withContext(Dispatchers.IO) {
    val safeLimit = limit.coerceIn(1, 200)
    val now = System.currentTimeMillis()
    val cached = mlShadowRankingsCache
    if (!forceRefresh && cached != null && cached.first > 0L && (now - cached.first) < 15L * 60L * 1000L && cached.second >= safeLimit) {
        return@withContext cached.third
    }
    val settings = settingsDataStore.settingsFlow.first()
    if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
        return@withContext null
    }
    if (!isNetworkAvailable()) {
        return@withContext cached?.third ?: loadCachedMlShadowRankings()
    }
    try {
        val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
        val fresh = api.getMlShadowRankings(date = "latest", limit = safeLimit)
        mlShadowRankingsCache = Triple(now, safeLimit, fresh)
        if (fresh.rankings.isNotEmpty()) {
            runCatching {
                val json = DynamicServerClient.moshi
                    .adapter(MlShadowRankingsResponseDto::class.java)
                    .toJson(fresh)
                settingsDataStore.saveMlShadowRankingsCacheJson(json)
            }
        }
        fresh
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        cached?.third ?: loadCachedMlShadowRankings()
    }
}

internal suspend fun StockRepository.fetchMlShadowTickerImpl(
    ticker: String,
    forceRefresh: Boolean
): MlShadowTickerResponseDto? = withContext(Dispatchers.IO) {
    val cleanTicker = ticker.uppercase(Locale.US).trim().removeSuffix(".JK")
    if (cleanTicker.isEmpty()) return@withContext null
    val now = System.currentTimeMillis()
    val cached = mlShadowTickerCache[cleanTicker]
    if (!forceRefresh && cached != null && (now - cached.first) < 15L * 60L * 1000L) {
        return@withContext cached.second
    }
    val settings = settingsDataStore.settingsFlow.first()
    if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
        return@withContext null
    }
    if (!isNetworkAvailable()) {
        return@withContext cached?.second
    }
    try {
        val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
        val fresh = api.getMlShadowTicker(cleanTicker)
        mlShadowTickerCache[cleanTicker] = now to fresh
        fresh
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        cached?.second
    }
}

internal suspend fun StockRepository.runMlCatalystAuditImpl(
    ticker: String,
    forceRefresh: Boolean
): Result<MlCatalystAuditDto> = withContext(Dispatchers.IO) {
    val cleanTicker = ticker.uppercase(Locale.US).trim().removeSuffix(".JK")
    if (cleanTicker.isEmpty()) {
        return@withContext Result.failure(IllegalArgumentException("Ticker tidak valid."))
    }
    val settings = settingsDataStore.settingsFlow.first()
    if (settings.dataSourceMode == DataSourceMode.STANDALONE_YAHOO || settings.baseUrl.isBlank()) {
        return@withContext Result.failure(
            IllegalStateException("Audit Katalis AI memerlukan koneksi Server SahamBot.")
        )
    }
    if (!isNetworkAvailable()) {
        return@withContext Result.failure(
            IllegalStateException("Perangkat sedang offline — tidak dapat menjalankan Audit Katalis AI.")
        )
    }
    try {
        val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
        val resp = api.runMlCatalystAudit(ticker = cleanTicker, force = forceRefresh)
        val audit = resp.audit
            ?: return@withContext Result.failure(IllegalStateException("Server tidak mengembalikan hasil audit katalis."))
        val now = System.currentTimeMillis()
        val prev = mlShadowTickerCache[cleanTicker]?.second
        if (prev != null) {
            mlShadowTickerCache[cleanTicker] = now to prev.copy(catalystAudit = audit)
        }
        mlShadowRankingsCache?.let { (ts, lim, respCached) ->
            if (respCached.rankings.any { it.ticker.equals(cleanTicker, ignoreCase = true) }) {
                val updatedList = respCached.rankings.map { item ->
                    if (item.ticker.equals(cleanTicker, ignoreCase = true)) {
                        item.copy(
                            catalystVerdict = audit.verdict,
                            catalystBias = audit.sentimentBias,
                            catalystSource = audit.auditSource
                        )
                    } else {
                        item
                    }
                }
                mlShadowRankingsCache = Triple(ts, lim, respCached.copy(rankings = updatedList))
            }
        }
        Result.success(audit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(IllegalStateException(e.message ?: "Gagal menjalankan Audit Katalis AI."))
    }
}

internal suspend fun StockRepository.fetchStockForensicImpl(
    ticker: String,
    forceRefresh: Boolean
): ForensicFundamentalDto? = withContext(Dispatchers.IO) {
    val cleanTicker = ticker.uppercase(Locale.US).trim().removeSuffix(".JK")
    if (cleanTicker.isEmpty()) return@withContext null
    val now = System.currentTimeMillis()
    val cached = forensicCache[cleanTicker]
    if (!forceRefresh && cached != null && (now - cached.first) < StockRepository.FORENSIC_CACHE_TTL_MS) {
        return@withContext cached.second
    }

    val settings = settingsDataStore.settingsFlow.first()
    val sectorFallback = IdxSyariahUniverse.findMeta(cleanTicker)?.sector

    if (settings.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER && settings.baseUrl.isNotBlank()) {
        if (isNetworkAvailable()) {
            try {
                val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
                val fresh = api.getStockForensic(cleanTicker)
                forensicCache[cleanTicker] = now to fresh
                return@withContext fresh
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Fall through to cached or standalone Yahoo best-effort
            }
        }
        if (cached != null) return@withContext cached.second
    }

    if (!isNetworkAvailable()) {
        return@withContext cached?.second
    }

    try {
        val yahooSymbol = YahooFinanceClient.toYahooIdxSymbol(cleanTicker)
        val fundamental = YahooFinanceClient.fetchFundamentalSummary(yahooSymbol)
        val rawSummary = YahooFinanceMapper.findRawSummaryFor(fundamental)
        val mapped = if (rawSummary != null) {
            YahooFinanceMapper.toForensicFundamentalDto(
                ticker = cleanTicker,
                summary = rawSummary,
                sectorFallback = sectorFallback
            )
        } else {
            YahooFinanceMapper.toForensicFundamentalDtoFromFundamental(
                ticker = cleanTicker,
                fundamental = fundamental,
                sectorFallback = sectorFallback
            )
        }
        forensicCache[cleanTicker] = now to mapped
        mapped
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        cached?.second
    }
}

internal suspend fun StockRepository.fetchStockCalendarEventsImpl(
    ticker: String,
    forceRefresh: Boolean
): StockCalendarEventsDto? = withContext(Dispatchers.IO) {
    val cleanTicker = ticker.uppercase(Locale.US).trim().removeSuffix(".JK")
    if (cleanTicker.isEmpty()) return@withContext null
    val now = System.currentTimeMillis()
    val cached = calendarEventsCache[cleanTicker]
    if (!forceRefresh && cached != null && (now - cached.first) < StockRepository.CALENDAR_CACHE_TTL_MS) {
        return@withContext cached.second
    }

    val settings = settingsDataStore.settingsFlow.first()
    // Validate known universe metadata using IdxSyariahUniverse.findMeta (never findByTicker)
    IdxSyariahUniverse.findMeta(cleanTicker)

    if (settings.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER && settings.baseUrl.isNotBlank()) {
        if (isNetworkAvailable()) {
            try {
                val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
                val fresh = api.getStockCalendarEvents(cleanTicker)
                calendarEventsCache[cleanTicker] = now to fresh
                return@withContext fresh
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Fall through to cached or standalone Yahoo best-effort
            }
        }
        if (cached != null) return@withContext cached.second
    }

    if (!isNetworkAvailable()) {
        return@withContext cached?.second
    }

    try {
        val mapped = YahooFinanceMapper.fetchCalendarEvents(cleanTicker, forceRefresh = forceRefresh)
        calendarEventsCache[cleanTicker] = now to mapped
        mapped
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        cached?.second
    }
}
