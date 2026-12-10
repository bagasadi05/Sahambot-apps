package com.example.data.remote

import com.example.domain.WibDateFormatters
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicServerClientResilienceTest {

    @After
    fun tearDown() {
        DynamicServerClient.clearOhlcvFallbackNotice()
    }

    @Test
    fun coldStartRetry_retriesGetOnceOnSocketTimeoutAndConnectException() {
        val attempts = AtomicInteger(0)
        val mockUpstream = Interceptor { chain ->
            if (attempts.incrementAndGet() == 1) {
                throw SocketTimeoutException("Fly.io waking up")
            }
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("""{"status":"ok"}""".toResponseBody("application/json".toMediaType()))
                .build()
        }

        val client = OkHttpClient.Builder()
            .addInterceptor(DynamicServerClient.buildColdStartRetryInterceptor(retryDelayMs = 0L))
            .addInterceptor(mockUpstream)
            .build()

        val resp = client.newCall(
            Request.Builder().url("https://sahambot-apps.fly.dev/api/regime").get().build()
        ).execute()
        resp.use {
            assertEquals(200, it.code)
            assertEquals(2, attempts.get())
        }

        // Also verify ConnectException retry for GET
        val connectAttempts = AtomicInteger(0)
        val connectClient = OkHttpClient.Builder()
            .addInterceptor(DynamicServerClient.buildColdStartRetryInterceptor(retryDelayMs = 0L))
            .addInterceptor { chain ->
                if (connectAttempts.incrementAndGet() == 1) {
                    throw ConnectException("Connection refused during cold start")
                }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"status":"ok"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        connectClient.newCall(
            Request.Builder().url("https://sahambot-apps.fly.dev/health").get().build()
        ).execute().use {
            assertEquals(200, it.code)
            assertEquals(2, connectAttempts.get())
        }
    }

    @Test(expected = SocketTimeoutException::class)
    fun coldStartRetry_doesNotRetryPostOnSocketTimeout() {
        val attempts = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(DynamicServerClient.buildColdStartRetryInterceptor(retryDelayMs = 0L))
            .addInterceptor {
                attempts.incrementAndGet()
                throw SocketTimeoutException("POST timeout")
            }
            .build()

        try {
            client.newCall(
                Request.Builder()
                    .url("https://sahambot-apps.fly.dev/api/tracker/records")
                    .post("{}".toRequestBody("application/json".toMediaType()))
                    .build()
            ).execute()
        } finally {
            assertEquals(1, attempts.get())
        }
    }

    @Test
    fun ohlcvFallbackInterceptor_setsAndClearsNoticeAutomatically() {
        val callNum = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor(DynamicServerClient.buildOhlcvFallbackInterceptor())
            .addInterceptor { chain ->
                val builder = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                if (callNum.incrementAndGet() == 1) {
                    builder
                        .header("X-OHLCV-Fallback", "snapshot")
                        .header("X-OHLCV-Fallback-Source", "yahoo_finance")
                        .header("X-OHLCV-Fallback-Age", "720")
                }
                builder.build()
            }
            .build()

        // 1st call: fallback snapshot header -> notice populated
        client.newCall(
            Request.Builder().url("https://sahambot-apps.fly.dev/api/regime").get().build()
        ).execute().close()
        val notice = DynamicServerClient.ohlcvFallbackNotice.value
        assertNotNull(notice)
        assertTrue(notice!!.contains("12 mnt lalu"))

        // 2nd call: normal live response -> notice cleared
        client.newCall(
            Request.Builder().url("https://sahambot-apps.fly.dev/api/regime").get().build()
        ).execute().close()
        assertNull(DynamicServerClient.ohlcvFallbackNotice.value)
    }

    @Test
    fun wibDateFormatters_reusesCachedInstanceAndRespectsLenientFlag() {
        val first = WibDateFormatters.get("yyyy-MM-dd")
        val second = WibDateFormatters.get("yyyy-MM-dd")
        assertSame(first, second)
        assertEquals("Asia/Jakarta", first.timeZone.id)
        assertNotNull(first.format(Date(0L)))

        val strict = WibDateFormatters.get("yyyy-MM-dd", lenient = false)
        assertEquals(false, strict.isLenient)
    }

    @Test
    fun invalidUrlErrorMessage_suggestsHttpsOnlyForReleaseCompatibility() {
        val err = runCatching { DynamicServerClient.getApi("", "") }.exceptionOrNull()
        assertNotNull(err)
        val msg = err!!.message.orEmpty()
        assertTrue(msg.contains("https://"))
        assertTrue(!msg.contains("http://100.x.x.x:8000"))
    }

    @Test
    fun cryptoHelper_isEncryptedDetectsPrefixCleanly() {
        assertTrue(com.example.data.local.CryptoHelper.isEncrypted("enc_v1:abc123"))
        assertTrue(!com.example.data.local.CryptoHelper.isEncrypted("plaintext-api-key"))
        assertTrue(!com.example.data.local.CryptoHelper.isEncrypted(""))
    }
}
