package com.example.data.remote

import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.Connection
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DynamicServerClientFailoverTest {

    private class FakeChain(
        private val initialRequest: Request,
        private val handler: (Request) -> Response
    ) : Interceptor.Chain {
        val seenRequests = mutableListOf<Request>()

        override fun request(): Request = initialRequest
        override fun proceed(request: Request): Response {
            seenRequests.add(request)
            return handler(request)
        }
        override fun connection(): Connection? = null
        override fun call(): Call = throw UnsupportedOperationException()
        override fun connectTimeoutMillis(): Int = 10_000
        override fun withConnectTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun readTimeoutMillis(): Int = 10_000
        override fun withReadTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
        override fun writeTimeoutMillis(): Int = 10_000
        override fun withWriteTimeout(timeout: Int, unit: TimeUnit): Interceptor.Chain = this
    }

    private fun fakeResponse(req: Request, code: Int, body: String = "{}"): Response =
        Response.Builder()
            .request(req)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Status $code")
            .body(body.toResponseBody("application/json".toMediaType()))
            .build()

    @Test
    fun primaryOk_doesNotCallBackup() {
        val interceptor = DynamicServerClient.buildFailoverInterceptor(
            backupUrlProvider = { "https://backup.onrender.com" },
            backupKeyProvider = { "backup-key" }
        )
        val req = Request.Builder()
            .url("https://primary.trycloudflare.com/api/regime")
            .header("X-API-Key", "primary-key")
            .build()
        val chain = FakeChain(req) { r -> fakeResponse(r, 200) }
        val res = interceptor.intercept(chain)
        assertEquals(200, res.code)
        assertEquals(1, chain.seenRequests.size)
        assertEquals("primary.trycloudflare.com", chain.seenRequests[0].url.host)
    }

    @Test
    fun primaryIOException_failsOverToBackupWithBackupKey() {
        val interceptor = DynamicServerClient.buildFailoverInterceptor(
            backupUrlProvider = { "https://backup.onrender.com" },
            backupKeyProvider = { "backup-key" }
        )
        val req = Request.Builder()
            .url("https://primary.trycloudflare.com/api/screener?syariah_only=true")
            .header("X-API-Key", "primary-key")
            .build()
        val chain = FakeChain(req) { r ->
            if (r.url.host == "primary.trycloudflare.com") {
                throw IOException("Cloudflare tunnel unreachable")
            }
            fakeResponse(r, 200)
        }
        val res = interceptor.intercept(chain)
        assertEquals(200, res.code)
        assertEquals(2, chain.seenRequests.size)
        assertEquals("backup.onrender.com", chain.seenRequests[1].url.host)
        assertEquals("/api/screener", chain.seenRequests[1].url.encodedPath)
        assertEquals("syariah_only=true", chain.seenRequests[1].url.query)
        assertEquals("backup-key", chain.seenRequests[1].header("X-API-Key"))
    }

    @Test
    fun primaryCloudflare530_failsOverAndStripsPrimaryKeyWhenBackupKeyBlank() {
        val interceptor = DynamicServerClient.buildFailoverInterceptor(
            backupUrlProvider = { "https://backup.onrender.com" },
            backupKeyProvider = { "" }
        )
        val req = Request.Builder()
            .url("https://primary.trycloudflare.com/api/health")
            .header("X-API-Key", "primary-only-secret-key")
            .build()
        val chain = FakeChain(req) { r ->
            if (r.url.host == "primary.trycloudflare.com") fakeResponse(r, 530) else fakeResponse(r, 200)
        }
        val res = interceptor.intercept(chain)
        assertEquals(200, res.code)
        assertEquals(2, chain.seenRequests.size)
        assertEquals("backup.onrender.com", chain.seenRequests[1].url.host)
        assertNull(
            "Primary X-API-Key must be stripped when backupApiKey is blank",
            chain.seenRequests[1].header("X-API-Key")
        )
    }

    @Test
    fun primaryFailover_disabledWhenStockbitTokenHeaderPresent() {
        val interceptor = DynamicServerClient.buildFailoverInterceptor(
            backupUrlProvider = { "https://backup.onrender.com" },
            backupKeyProvider = { "backup-key" }
        )
        val req = Request.Builder()
            .url("https://primary.trycloudflare.com/api/stockbit/status")
            .header("X-API-Key", "primary-key")
            .header("X-Stockbit-Token", "sb-access-secret")
            .build()
        val chain = FakeChain(req) { r -> fakeResponse(r, 503) }
        val res = interceptor.intercept(chain)
        assertEquals(503, res.code)
        assertEquals(1, chain.seenRequests.size)
        assertEquals("primary.trycloudflare.com", chain.seenRequests[0].url.host)
    }

    @Test
    fun primaryFailover_disabledWhenStockbitRefreshTokenHeaderPresent() {
        val interceptor = DynamicServerClient.buildFailoverInterceptor(
            backupUrlProvider = { "https://backup.onrender.com" },
            backupKeyProvider = { "backup-key" }
        )
        val req = Request.Builder()
            .url("https://primary.trycloudflare.com/api/stockbit/enrichment?ticker=BBCA")
            .header("X-API-Key", "primary-key")
            .header("X-Stockbit-Refresh-Token", "sb-refresh-secret")
            .build()
        val chain = FakeChain(req) { _ -> throw IOException("Primary down") }
        var threwIo = false
        try {
            interceptor.intercept(chain)
        } catch (_: IOException) {
            threwIo = true
        }
        assertTrue("Expected IOException to propagate without failover", threwIo)
        assertEquals(1, chain.seenRequests.size)
        assertEquals("primary.trycloudflare.com", chain.seenRequests[0].url.host)
    }

    @Test
    fun primary401AuthError_doesNotFailover() {
        val interceptor = DynamicServerClient.buildFailoverInterceptor(
            backupUrlProvider = { "https://backup.onrender.com" },
            backupKeyProvider = { "backup-key" }
        )
        val req = Request.Builder()
            .url("https://primary.trycloudflare.com/api/regime")
            .header("X-API-Key", "wrong-key")
            .build()
        val chain = FakeChain(req) { r -> fakeResponse(r, 401) }
        val res = interceptor.intercept(chain)
        assertEquals(401, res.code)
        assertEquals(1, chain.seenRequests.size)
    }
}
