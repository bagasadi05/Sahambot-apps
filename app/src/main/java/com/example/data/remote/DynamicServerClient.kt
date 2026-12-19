package com.example.data.remote

import com.squareup.moshi.JsonDataException
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.UnknownServiceException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.net.ssl.SSLException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class ApiDiagnosticException(
    message: String,
    val httpCode: Int? = null,
    cause: Throwable? = null
) : Exception(message, cause)

object DynamicServerClient {
    private const val COLD_START_RETRY_DELAY_MS = 2_500L

    private val _ohlcvFallbackNotice = MutableStateFlow<String?>(null)
    val ohlcvFallbackNotice: StateFlow<String?> = _ohlcvFallbackNotice.asStateFlow()

    fun clearOhlcvFallbackNotice() {
        _ohlcvFallbackNotice.value = null
    }

    val moshi: Moshi by lazy {
        Moshi.Builder()
            .add(SafeDoubleAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    private val baseOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    internal fun buildColdStartRetryInterceptor(
        retryDelayMs: Long = COLD_START_RETRY_DELAY_MS
    ): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val isGet = request.method.equals("GET", ignoreCase = true)
        val firstResponse = try {
            chain.proceed(request)
        } catch (ioe: IOException) {
            if (isGet && (ioe is SocketTimeoutException || ioe is ConnectException)) {
                if (retryDelayMs > 0L) {
                    try {
                        Thread.sleep(retryDelayMs)
                    } catch (ie: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw IOException("Permintaan dibatalkan saat menunggu server bangun.", ie)
                    }
                }
                return@Interceptor chain.proceed(request)
            }
            throw ioe
        }
        if (isGet && (firstResponse.code == 502 || firstResponse.code == 503)) {
            firstResponse.close()
            if (retryDelayMs > 0L) {
                try {
                    Thread.sleep(retryDelayMs)
                } catch (ie: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw IOException("Permintaan dibatalkan saat menunggu server bangun.", ie)
                }
            }
            return@Interceptor chain.proceed(request)
        }
        firstResponse
    }

    private val coldStartRetryInterceptor = buildColdStartRetryInterceptor()

    internal fun buildOhlcvFallbackInterceptor(): Interceptor = Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.isSuccessful) {
            val mode = response.header("X-OHLCV-Fallback")?.trim().orEmpty()
            val path = request.url.encodedPath
            if (mode.isNotEmpty()) {
                val source = response.header("X-OHLCV-Fallback-Source")?.trim().orEmpty()
                val ageSec = response.header("X-OHLCV-Fallback-Age")?.trim()?.toLongOrNull()
                _ohlcvFallbackNotice.value = formatFallbackNotice(mode, source, ageSec)
            } else if (
                path.startsWith("/api/regime") ||
                path.startsWith("/api/screener") ||
                path.startsWith("/api/stocks/")
            ) {
                _ohlcvFallbackNotice.value = null
            }
        }
        response
    }

    internal fun formatFallbackNotice(mode: String, source: String, ageSeconds: Long?): String {
        val ageLabel = when {
            ageSeconds == null -> null
            ageSeconds < 60L -> "< 1 mnt lalu"
            ageSeconds < 3600L -> "${ageSeconds / 60L} mnt lalu"
            ageSeconds < 86_400L -> "${ageSeconds / 3600L} jam lalu"
            else -> "${ageSeconds / 86_400L} hari lalu"
        }
        return when (mode.lowercase()) {
            "snapshot" -> if (ageLabel != null) {
                "Mode cadangan: snapshot OHLCV ($ageLabel)"
            } else {
                "Mode cadangan: snapshot OHLCV terakhir"
            }
            "backup_api" -> if (source.isNotBlank()) {
                "Mode cadangan: sumber $source"
            } else {
                "Mode cadangan: API OHLCV alternatif"
            }
            else -> "Mode cadangan OHLCV aktif"
        }
    }

    private val ohlcvFallbackInterceptor = buildOhlcvFallbackInterceptor()

    @Volatile
    private var failoverBaseUrl: String? = null

    @Volatile
    private var failoverApiKey: String = ""

    @Volatile
    private var firebaseIdTokenProvider: (() -> String?)? = null

    @Volatile
    private var firebaseAppCheckTokenProvider: (() -> String?)? = null

    private var cachedKey: Pair<String, String>? = null
    private var cachedApi: SahamBotApi? = null
    private var cachedDirectKey: Pair<String, String>? = null
    private var cachedDirectApi: SahamBotApi? = null

    fun configureFailover(backupBaseUrl: String, backupApiKey: String = "") {
        failoverBaseUrl = normalizeBaseUrl(backupBaseUrl)
        failoverApiKey = backupApiKey.trim()
    }

    /**
     * Configure optional Firebase Auth ID Token and Firebase App Check providers.
     * Providers are invoked lazily on OkHttp background threads and must safely return null
     * when Firebase is uninitialized or offline.
     */
    fun configureFirebaseTokenProviders(
        idTokenProvider: (() -> String?)?,
        appCheckTokenProvider: (() -> String?)?
    ) {
        firebaseIdTokenProvider = idTokenProvider
        firebaseAppCheckTokenProvider = appCheckTokenProvider
    }

    internal fun buildFailoverInterceptor(
        backupUrlProvider: () -> String?,
        backupKeyProvider: () -> String,
        primaryBaseUrlProvider: () -> String? = { null }
    ): Interceptor = Interceptor { chain ->
        val originalRequest = chain.request()
        val isIdempotentMethod = originalRequest.method.equals("GET", ignoreCase = true) ||
            originalRequest.method.equals("HEAD", ignoreCase = true)
        val hasStockbitCredentialHeaders =
            originalRequest.header("X-Stockbit-Token") != null ||
                originalRequest.header("X-Stockbit-Refresh-Token") != null
        val backupNormalized = backupUrlProvider()?.let { normalizeBaseUrl(it) }
        val backupHttpUrl = backupNormalized?.toHttpUrlOrNull()
        val canFailover = isIdempotentMethod &&
            !hasStockbitCredentialHeaders &&
            backupHttpUrl != null &&
            (backupHttpUrl.host != originalRequest.url.host ||
                backupHttpUrl.port != originalRequest.url.port ||
                backupHttpUrl.scheme != originalRequest.url.scheme)

        fun buildBackupRequest(): okhttp3.Request {
            val target = backupHttpUrl!!
            val targetPrefix = target.encodedPath.trimEnd('/')
            val primaryPrefix = primaryBaseUrlProvider()
                ?.let { normalizeBaseUrl(it) }
                ?.toHttpUrlOrNull()
                ?.encodedPath
                ?.trimEnd('/')
                .orEmpty()
            val rawOrigPath = originalRequest.url.encodedPath
            val origPath = when {
                primaryPrefix.isNotEmpty() && rawOrigPath == primaryPrefix -> "/"
                primaryPrefix.isNotEmpty() && rawOrigPath.startsWith("$primaryPrefix/") ->
                    rawOrigPath.removePrefix(primaryPrefix)
                else -> rawOrigPath
            }
            val combinedPath = when {
                targetPrefix.isEmpty() -> origPath
                origPath == targetPrefix || origPath.startsWith("$targetPrefix/") -> origPath
                else -> {
                    val normalizedOrig = if (origPath.startsWith("/")) origPath else "/$origPath"
                    "$targetPrefix$normalizedOrig"
                }
            }
            val rewrittenUrl = originalRequest.url.newBuilder()
                .scheme(target.scheme)
                .host(target.host)
                .port(target.port)
                .encodedPath(combinedPath)
                .build()
            val reqBuilder = originalRequest.newBuilder().url(rewrittenUrl)
            val bKey = backupKeyProvider().trim()
            if (bKey.isNotEmpty()) {
                reqBuilder.header("X-API-Key", bKey)
            } else {
                reqBuilder.removeHeader("X-API-Key")
            }
            return reqBuilder.build()
        }

        val firstResponse = try {
            chain.proceed(originalRequest)
        } catch (ioe: IOException) {
            if (!canFailover) throw ioe
            return@Interceptor chain.proceed(buildBackupRequest())
        }

        val code = firstResponse.code
        val isFailoverStatus = code == 502 || code == 503 || code == 504 || (code in 520..530)
        if (canFailover && isFailoverStatus) {
            firstResponse.close()
            return@Interceptor chain.proceed(buildBackupRequest())
        }
        firstResponse
    }

    fun normalizeBaseUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "https://$trimmed"
        }
        val withTrailingSlash = if (withScheme.endsWith("/")) withScheme else "$withScheme/"
        val parsed = withTrailingSlash.toHttpUrlOrNull() ?: return null
        return parsed.toString()
    }

    private fun buildApiInternal(
        normalized: String,
        cleanKey: String,
        enableFailover: Boolean
    ): SahamBotApi {
        val authInterceptor = Interceptor { chain ->
            val requestBuilder = chain.request().newBuilder()
                .header("Accept", "application/json")
            if (cleanKey.isNotEmpty()) {
                requestBuilder.header("X-API-Key", cleanKey)
            }
            if (chain.request().header("Authorization") == null) {
                val fbIdToken = runCatching { firebaseIdTokenProvider?.invoke()?.trim() }.getOrNull()
                if (!fbIdToken.isNullOrEmpty()) {
                    requestBuilder.header("Authorization", "Bearer $fbIdToken")
                }
            }
            if (chain.request().header("X-Firebase-AppCheck") == null) {
                val appCheckTok = runCatching { firebaseAppCheckTokenProvider?.invoke()?.trim() }.getOrNull()
                if (!appCheckTok.isNullOrEmpty()) {
                    requestBuilder.header("X-Firebase-AppCheck", appCheckTok)
                }
            }
            chain.proceed(requestBuilder.build())
        }

        val logging = HttpLoggingInterceptor().apply {
            redactHeader("X-Stockbit-Token")
            redactHeader("X-Stockbit-Refresh-Token")
            redactHeader("X-API-Key")
            redactHeader("X-Firebase-AppCheck")
            redactHeader("Authorization")
            level = if (com.example.BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BASIC
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
        }

        val okHttpBuilder = baseOkHttpClient.newBuilder()
            .addInterceptor(authInterceptor)
            .addInterceptor(coldStartRetryInterceptor)
        if (enableFailover) {
            val failoverInterceptor = buildFailoverInterceptor(
                backupUrlProvider = { failoverBaseUrl },
                backupKeyProvider = { failoverApiKey },
                primaryBaseUrlProvider = { normalized }
            )
            okHttpBuilder.addInterceptor(failoverInterceptor)
        }
        val okHttp = okHttpBuilder
            .addInterceptor(ohlcvFallbackInterceptor)
            .addInterceptor(logging)
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl(normalized)
            .client(okHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()

        return retrofit.create(SahamBotApi::class.java)
    }

    @Synchronized
    fun getApi(baseUrl: String, apiKey: String): SahamBotApi {
        val normalized = normalizeBaseUrl(baseUrl)
            ?: throw ApiDiagnosticException("URL server tidak valid. Gunakan HTTPS, contoh: https://sahambot-apps.fly.dev atau https://api.domain.com")
        val cleanKey = apiKey.trim()
        val key = normalized to cleanKey
        val existing = cachedApi
        if (cachedKey == key && existing != null) {
            return existing
        }

        val created = buildApiInternal(normalized, cleanKey, enableFailover = true)
        cachedKey = key
        cachedApi = created
        return created
    }

    /**
     * Direct non-failover API client for health checks so a broken primary URL never
     * falsely reports Connected by silently failing over to a backup server.
     */
    @Synchronized
    fun getApiDirect(baseUrl: String, apiKey: String): SahamBotApi {
        val normalized = normalizeBaseUrl(baseUrl)
            ?: throw ApiDiagnosticException("URL server tidak valid. Gunakan HTTPS, contoh: https://sahambot-apps.fly.dev atau https://api.domain.com")
        val cleanKey = apiKey.trim()
        val key = normalized to cleanKey
        val existing = cachedDirectApi
        if (cachedDirectKey == key && existing != null) {
            return existing
        }

        val created = buildApiInternal(normalized, cleanKey, enableFailover = false)
        cachedDirectKey = key
        cachedDirectApi = created
        return created
    }

    suspend fun getStockbitStatus(
        baseUrl: String,
        apiKey: String,
        stockbitToken: String? = null,
        stockbitRefreshToken: String? = null
    ): StockbitStatusDto {
        val cleanToken = sanitizeStockbitToken(stockbitToken)
        val cleanRefreshToken = sanitizeStockbitToken(stockbitRefreshToken)
        return getApi(baseUrl, apiKey).getStockbitStatus(
            stockbitToken = cleanToken,
            stockbitRefreshToken = cleanRefreshToken
        )
    }

    suspend fun getStockbitEnrichment(
        baseUrl: String,
        apiKey: String,
        ticker: String,
        stockbitToken: String? = null,
        stockbitRefreshToken: String? = null
    ): StockbitEnrichmentDto {
        val cleanTicker = ticker.uppercase().trim().removeSuffix(".JK")
        val cleanToken = sanitizeStockbitToken(stockbitToken)
        val cleanRefreshToken = sanitizeStockbitToken(stockbitRefreshToken)
        return getApi(baseUrl, apiKey).getStockbitEnrichment(
            ticker = cleanTicker,
            stockbitToken = cleanToken,
            stockbitRefreshToken = cleanRefreshToken
        )
    }

    suspend fun refreshStockbitToken(
        baseUrl: String,
        apiKey: String,
        stockbitRefreshToken: String
    ): StockbitRefreshResponseDto {
        val cleanRefreshToken = sanitizeStockbitToken(stockbitRefreshToken)
            ?: throw ApiDiagnosticException("Refresh Token Stockbit kosong.")
        return getApi(baseUrl, apiKey).refreshStockbitToken(stockbitRefreshToken = cleanRefreshToken)
    }

    private fun sanitizeStockbitToken(raw: String?): String? {
        val cleaned = com.example.data.local.StockbitJwtHelper.stripBearerPrefix(raw.orEmpty())
        return cleaned.takeIf { it.isNotEmpty() }
    }

    fun toDiagnosticMessage(error: Throwable): ApiDiagnosticException {
        if (error is ApiDiagnosticException) return error
        return when (error) {
            is HttpException -> {
                val code = error.code()
                val msg = when (code) {
                    401, 403 -> "HTTP $code: Autentikasi ditolak. Periksa X-API-Key di Pengaturan API."
                    404 -> "HTTP 404: Endpoint tidak ditemukan. Pastikan backend saham-bot versi API terbaru berjalan."
                    422 -> "HTTP 422: Parameter permintaan tidak valid atau ticker tidak dikenali."
                    502, 503 -> "HTTP $code: Server sedang bangun (cold-start Render), coba sebentar lagi..."
                    in 500..599 -> "HTTP $code: Server saham-bot mengalami kesalahan internal."
                    else -> "HTTP $code: Gagal memproses permintaan server."
                }
                ApiDiagnosticException(msg, code, error)
            }
            is SocketTimeoutException -> ApiDiagnosticException(
                "Timeout (>60 dtk): Server sedang bangun (cold-start Render), coba sebentar lagi...",
                cause = error
            )
            is UnknownHostException -> ApiDiagnosticException(
                "Host server tidak ditemukan. Periksa URL atau koneksi internet Anda.",
                cause = error
            )
            is ConnectException -> ApiDiagnosticException(
                "Koneksi ditolak oleh server. Pastikan layanan FastAPI saham-bot aktif dan port terbuka.",
                cause = error
            )
            is UnknownServiceException -> ApiDiagnosticException(
                "Koneksi HTTP non-terenkripsi diblokir kebijakan keamanan rilis. Gunakan HTTPS atau Tailscale HTTPS.",
                cause = error
            )
            is SSLException -> ApiDiagnosticException(
                "Sertifikat SSL/HTTPS tidak valid atau tidak cocok dengan domain server.",
                cause = error
            )
            is JsonDataException -> ApiDiagnosticException(
                "Format JSON dari backend tidak sesuai skema (${error.message ?: "parse error"}).",
                cause = error
            )
            is IOException -> ApiDiagnosticException(
                "Gangguan jaringan saat menghubungi server (${error.localizedMessage ?: "IO error"}).",
                cause = error
            )
            else -> ApiDiagnosticException(
                error.localizedMessage ?: "Terjadi kesalahan tidak terduga saat menghubungi server.",
                cause = error
            )
        }
    }
}
