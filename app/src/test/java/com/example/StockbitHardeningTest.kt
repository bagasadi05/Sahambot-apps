package com.example

import com.example.data.backup.BackupAppSettings
import com.example.data.backup.LocalBackupManager
import com.example.data.local.DataSourceMode
import com.example.data.local.ExperienceMode
import com.example.data.local.StockbitJwtHelper
import com.example.data.local.UserSettings
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.StockbitEnrichmentDto
import com.example.data.remote.StockbitRefreshResponseDto
import java.net.SocketTimeoutException
import java.util.Base64
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.HttpException
import retrofit2.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StockbitHardeningTest {

    private fun buildTestJwt(payloadJson: String): String {
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val header = encoder.encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val payload = encoder.encodeToString(payloadJson.toByteArray(Charsets.UTF_8))
        val signature = encoder.encodeToString("test-sig-value-_123".toByteArray(Charsets.UTF_8))
        return "$header.$payload.$signature"
    }

    // --- 1. StockbitJwtHelper.stripBearerPrefix ---

    @Test
    fun stripBearerPrefix_handlesUppercaseLowercaseAndWhitespace() {
        val raw = "aaa.bbb.ccc"
        assertEquals(raw, StockbitJwtHelper.stripBearerPrefix("Bearer $raw"))
        assertEquals(raw, StockbitJwtHelper.stripBearerPrefix("bearer $raw"))
        assertEquals(raw, StockbitJwtHelper.stripBearerPrefix("BeArEr $raw"))
        assertEquals(raw, StockbitJwtHelper.stripBearerPrefix("  \tBearer   $raw \n "))
        assertEquals(raw, StockbitJwtHelper.stripBearerPrefix("  bearer   $raw  "))
        assertEquals(raw, StockbitJwtHelper.stripBearerPrefix("   $raw   "))
        assertEquals("", StockbitJwtHelper.stripBearerPrefix("   "))
    }

    // --- 2. StockbitJwtHelper.decodeExpiryEpochSec & remainingMinutes ---

    @Test
    fun decodeExpiryAndRemainingMinutes_decodesValidBase64UrlJwtAccurately() {
        val nowEpochSec = 1_764_660_000L
        val expEpochSec = nowEpochSec + 5_430L // 90.5 minutes ahead
        // Include characters that exercise base64url encoding without padding
        val jwt = buildTestJwt("""{"sub":"sb_user_99?foo>bar","exp":$expEpochSec,"iat":$nowEpochSec}""")

        assertEquals(expEpochSec, StockbitJwtHelper.decodeExpiryEpochSec(jwt))
        assertEquals(expEpochSec, StockbitJwtHelper.decodeExpiryEpochSec("Bearer $jwt"))
        assertEquals(expEpochSec, StockbitJwtHelper.decodeExpiryEpochSec("  bearer $jwt  "))
        assertEquals(90L, StockbitJwtHelper.remainingMinutes(jwt, nowEpochSec = nowEpochSec))
    }

    @Test
    fun remainingMinutes_returnsZeroForExpiredOrJustExpiringJwt() {
        val nowEpochSec = 1_764_660_000L
        val expiredExp = nowEpochSec - 1_200L
        val expiredJwt = buildTestJwt("""{"sub":"expired_user","exp":$expiredExp}""")

        assertEquals(expiredExp, StockbitJwtHelper.decodeExpiryEpochSec(expiredJwt))
        val expiredRemaining = StockbitJwtHelper.remainingMinutes(expiredJwt, nowEpochSec = nowEpochSec)
        assertNotNull(expiredRemaining)
        assertTrue("Expired JWT remaining minutes must be <= 0, got $expiredRemaining", expiredRemaining!! <= 0L)
        assertEquals(0L, expiredRemaining)

        val exactNowJwt = buildTestJwt("""{"exp":$nowEpochSec}""")
        assertEquals(0L, StockbitJwtHelper.remainingMinutes(exactNowJwt, nowEpochSec = nowEpochSec))
    }

    @Test
    fun decodeExpiryAndRemainingMinutes_returnsNullSafelyForMalformedOrBlankInputs() {
        val missingExpJwt = buildTestJwt("""{"sub":"no_exp_claim","role":"user"}""")
        val invalidInputs = listOf(
            "",
            "   ",
            "Bearer ",
            "not-a-jwt-at-all",
            "headerOnly.",
            "header..sig",
            "header.!!!not-valid-base64!!!.sig",
            missingExpJwt
        )

        invalidInputs.forEach { input ->
            assertNull("Expected null decodeExpiryEpochSec for '$input'", StockbitJwtHelper.decodeExpiryEpochSec(input))
            assertNull("Expected null remainingMinutes for '$input'", StockbitJwtHelper.remainingMinutes(input, nowEpochSec = 1_764_660_000L))
        }
    }

    // --- 3. LocalBackupManager BackupAppSettings exclusion of stockbitAccessToken ---

    @Test
    fun localBackupJsonExport_neverContainsStockbitAccessTokenOrJwt() {
        val secretJwt = buildTestJwt("""{"sub":"stockbit_secret_account","exp":1893456000}""")
        val userSettings = UserSettings(
            dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER,
            experienceMode = ExperienceMode.PRO,
            baseUrl = "https://sahambot.example.id",
            apiKey = "sb_api_key_regular",
            stockbitAccessToken = secretJwt,
            defaultCapitalIdr = 10_000_000.0
        )

        val backupSettings = BackupAppSettings.fromUserSettings(userSettings)
        val exportedJson = LocalBackupManager.buildJsonBackup(
            watchlist = emptyList(),
            positions = emptyList(),
            realizedTrades = emptyList(),
            alerts = emptyList(),
            settings = backupSettings
        )

        assertFalse("Exported JSON must not contain field name stockbitAccessToken", exportedJson.contains("stockbitAccessToken", ignoreCase = true))
        assertFalse("Exported JSON must not contain snake_case stockbit_access_token", exportedJson.contains("stockbit_access_token", ignoreCase = true))
        assertFalse("Exported JSON must not contain raw Stockbit JWT", exportedJson.contains(secretJwt))
        assertFalse("Exported JSON must not contain JWT header/payload prefix eyJ", exportedJson.contains("eyJ"))

        val hasStockbitField = BackupAppSettings::class.java.declaredFields.any {
            it.name.contains("stockbit", ignoreCase = true)
        }
        assertFalse("BackupAppSettings must not declare any stockbit token field", hasStockbitField)

        // Sanity check that normal settings are still exported
        val parsed = LocalBackupManager.parseJsonBackup(exportedJson)
        assertEquals("https://sahambot.example.id", parsed.settings?.baseUrl)
        assertEquals(10_000_000.0, parsed.settings?.defaultCapitalIdr ?: 0.0, 0.001)
    }

    // --- 4. Moshi deserialization of StockbitEnrichmentDto ---

    @Test
    fun moshiDeserialization_fullStockbitEnrichmentPayload() {
        val adapter = DynamicServerClient.moshi.adapter(StockbitEnrichmentDto::class.java)
        val fullJson = """
            {
              "ticker": "BBRI",
              "available": true,
              "reason": null,
              "status": {
                "configured": true,
                "valid": true,
                "expiresAt": "2026-12-03T10:00:00Z",
                "expiresInSeconds": 7200,
                "circuitState": "CLOSED",
                "retryAfterSeconds": null,
                "ephemeral": true,
                "source": "header",
                "message": "OK"
              },
              "bandar": {
                "sessionDate": "2026-12-02",
                "brokerAccDist": "Big Dist",
                "top1AccDist": "Big Dist",
                "top3AccDist": "Normal Dist",
                "top5AccDist": "Neutral",
                "totalBuyer": 42,
                "totalSeller": 58,
                "average": 4520.5,
                "netForeignValue": -125000000000.0,
                "brokersBuy": [
                  {"code": "YP", "lots": 15000.0, "value": 6750000000.0, "avgPrice": 4500.0, "type": "Lokal"}
                ],
                "brokersSell": [
                  {"code": "AK", "lots": 32000.0, "value": 14464000000.0, "avgPrice": 4520.0, "type": "Asing"}
                ]
              },
              "orderbook": {
                "lastPrice": 4510.0,
                "ara": 5400.0,
                "arb": 3610.0,
                "foreignBuy": 80000000000.0,
                "foreignSell": 205000000000.0,
                "netForeign": -125000000000.0,
                "marketClosed": false,
                "bids": [
                  {"price": 4500.0, "volume": 12500, "frequency": 410}
                ],
                "offers": [
                  {"price": 4510.0, "volume": 9800, "frequency": 295}
                ]
              },
              "keystats": {
                "peRatio": 11.4,
                "pbv": 2.15,
                "roe": 18.9,
                "der": 4.8,
                "eps": 395.6,
                "netMargin": 29.4,
                "dividendYield": 6.8
              },
              "overlayWarning": "Distribusi Bandar Terdeteksi (Big Dist)"
            }
        """.trimIndent()

        val dto = adapter.fromJson(fullJson)
        assertNotNull(dto)
        requireNotNull(dto)

        assertEquals("BBRI", dto.ticker)
        assertTrue(dto.available)
        assertNull(dto.reason)
        assertEquals("Distribusi Bandar Terdeteksi (Big Dist)", dto.overlayWarning)

        assertEquals("CLOSED", dto.status?.circuitState)
        assertEquals(7200L, dto.status?.expiresInSeconds)
        assertEquals(true, dto.status?.valid)

        val bandar = requireNotNull(dto.bandar)
        assertEquals("2026-12-02", bandar.sessionDate)
        assertEquals("Big Dist", bandar.brokerAccDist)
        assertEquals(42, bandar.totalBuyer)
        assertEquals(58, bandar.totalSeller)
        assertEquals(-125_000_000_000.0, bandar.netForeignValue ?: 0.0, 0.01)
        assertEquals(1, bandar.brokersBuy.size)
        assertEquals("YP", bandar.brokersBuy.first().code)
        assertEquals("Lokal", bandar.brokersBuy.first().type)
        assertEquals(1, bandar.brokersSell.size)
        assertEquals("AK", bandar.brokersSell.first().code)
        assertEquals("Asing", bandar.brokersSell.first().type)

        val orderbook = requireNotNull(dto.orderbook)
        assertEquals(4510.0, orderbook.lastPrice ?: 0.0, 0.01)
        assertEquals(5400.0, orderbook.ara ?: 0.0, 0.01)
        assertEquals(3610.0, orderbook.arb ?: 0.0, 0.01)
        assertFalse(orderbook.marketClosed)
        assertEquals(1, orderbook.bids.size)
        assertEquals(12500L, orderbook.bids.first().volume)
        assertEquals(1, orderbook.offers.size)
        assertEquals(4510.0, orderbook.offers.first().price, 0.01)

        val keystats = requireNotNull(dto.keystats)
        assertEquals(11.4, keystats.peRatio ?: 0.0, 0.001)
        assertEquals(2.15, keystats.pbv ?: 0.0, 0.001)
        assertEquals(18.9, keystats.roe ?: 0.0, 0.001)
        assertEquals(4.8, keystats.der ?: 0.0, 0.001)
        assertEquals(395.6, keystats.eps ?: 0.0, 0.001)
        assertEquals(29.4, keystats.netMargin ?: 0.0, 0.001)
        assertEquals(6.8, keystats.dividendYield ?: 0.0, 0.001)
    }

    @Test
    fun moshiDeserialization_partialAndUnknownFields_isResilientToSchemaDrift() {
        val adapter = DynamicServerClient.moshi.adapter(StockbitEnrichmentDto::class.java)
        val driftedJson = """
            {
              "ticker": "TLKM",
              "available": true,
              "unexpectedTopLevelField": "v15-preview",
              "nestedUnknownObject": {"a": 1, "b": [true, false]},
              "bandar": {
                "brokerAccDist": "Normal Acc",
                "totalBuyer": null,
                "totalSeller": null,
                "futureMetric": 99.5,
                "brokersBuy": [
                  {"code": "CC", "lots": 5000.0, "avgPrice": null, "type": null, "extraBrokerField": "ignored"}
                ]
              },
              "keystats": {
                "peRatio": "NaN",
                "pbv": 2.4,
                "unknownRatio": 12.34
              }
            }
        """.trimIndent()

        val dto = adapter.fromJson(driftedJson)
        assertNotNull(dto)
        requireNotNull(dto)

        assertEquals("TLKM", dto.ticker)
        assertTrue(dto.available)
        assertNull(dto.orderbook)
        assertNull(dto.overlayWarning)
        assertEquals("Normal Acc", dto.bandar?.brokerAccDist)
        assertNull(dto.bandar?.totalBuyer)
        assertNull(dto.bandar?.totalSeller)
        assertEquals(1, dto.bandar?.brokersBuy?.size)
        assertEquals("CC", dto.bandar?.brokersBuy?.first()?.code)
        assertNull(dto.bandar?.brokersBuy?.first()?.avgPrice)
        assertNull(dto.bandar?.brokersBuy?.first()?.type)
        assertEquals(emptyList<Any>(), dto.bandar?.brokersSell)
        assertNull("SafeDoubleAdapter should sanitize NaN string to null", dto.keystats?.peRatio)
        assertEquals(2.4, dto.keystats?.pbv ?: 0.0, 0.001)
        assertNull(dto.keystats?.roe)
    }

    @Test
    fun moshiDeserialization_availableFalseCloudflareChallenge() {
        val adapter = DynamicServerClient.moshi.adapter(StockbitEnrichmentDto::class.java)
        val cloudflareJson = """
            {
              "ticker": "BBCA",
              "available": false,
              "reason": "CLOUDFLARE_CHALLENGE",
              "status": {
                "configured": true,
                "valid": true,
                "circuitState": "CLOUDFLARE_CHALLENGE",
                "retryAfterSeconds": 1800,
                "ephemeral": true,
                "message": "Cloudflare challenge detected; paused for 30 minutes"
              },
              "bandar": null,
              "orderbook": null,
              "keystats": null,
              "overlayWarning": null
            }
        """.trimIndent()

        val dto = adapter.fromJson(cloudflareJson)
        assertNotNull(dto)
        requireNotNull(dto)

        assertEquals("BBCA", dto.ticker)
        assertFalse(dto.available)
        assertEquals("CLOUDFLARE_CHALLENGE", dto.reason)
        assertEquals("CLOUDFLARE_CHALLENGE", dto.status?.circuitState)
        assertEquals(1800L, dto.status?.retryAfterSeconds)
        assertNull(dto.bandar)
        assertNull(dto.orderbook)
        assertNull(dto.keystats)
        assertNull(dto.overlayWarning)
    }

    // --- 5. v14.2 Refresh Token Backup Exclusion & RefreshedTokens DTO Deserialization ---

    @Test
    fun localBackupJsonExport_neverContainsStockbitRefreshTokenOrJwt() {
        val secretAccessJwt = buildTestJwt("""{"sub":"sb_access_user","exp":1893456000}""")
        val secretRefreshJwt = buildTestJwt("""{"sub":"sb_refresh_user","exp":1894060800}""")
        val userSettings = UserSettings(
            dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER,
            experienceMode = ExperienceMode.PRO,
            baseUrl = "https://sahambot.example.id",
            apiKey = "sb_api_key_regular",
            stockbitAccessToken = secretAccessJwt,
            stockbitRefreshToken = secretRefreshJwt,
            defaultCapitalIdr = 15_000_000.0
        )

        val backupSettings = BackupAppSettings.fromUserSettings(userSettings)
        val exportedJson = LocalBackupManager.buildJsonBackup(
            watchlist = emptyList(),
            positions = emptyList(),
            realizedTrades = emptyList(),
            alerts = emptyList(),
            settings = backupSettings
        )

        assertFalse("Exported JSON must not contain stockbitRefreshToken", exportedJson.contains("stockbitRefreshToken", ignoreCase = true))
        assertFalse("Exported JSON must not contain stockbit_refresh_token", exportedJson.contains("stockbit_refresh_token", ignoreCase = true))
        assertFalse("Exported JSON must not contain raw access JWT", exportedJson.contains(secretAccessJwt))
        assertFalse("Exported JSON must not contain raw refresh JWT", exportedJson.contains(secretRefreshJwt))
        assertFalse("Exported JSON must not contain JWT prefix eyJ", exportedJson.contains("eyJ"))
    }

    @Test
    fun moshiDeserialization_stockbitEnrichmentWithRefreshedTokens() {
        val adapter = DynamicServerClient.moshi.adapter(StockbitEnrichmentDto::class.java)
        val json = """
            {
              "ticker": "BMRI",
              "available": true,
              "status": {
                "configured": true,
                "valid": true,
                "expiresAt": "2026-12-03T18:00:00Z",
                "expiresInSeconds": 86400,
                "circuitState": "CLOSED",
                "refreshedTokens": {
                  "accessToken": "new.access.jwt",
                  "refreshToken": "new.refresh.jwt",
                  "expiresAt": "2026-12-03T18:00:00Z",
                  "expiresInSeconds": 86400
                }
              },
              "refreshedTokens": {
                "accessToken": "new.access.jwt",
                "refreshToken": "new.refresh.jwt",
                "expiresAt": "2026-12-03T18:00:00Z",
                "expiresInSeconds": 86400
              }
            }
        """.trimIndent()

        val dto = adapter.fromJson(json)
        assertNotNull(dto)
        requireNotNull(dto)

        assertEquals("BMRI", dto.ticker)
        assertTrue(dto.available)
        assertEquals("new.access.jwt", dto.refreshedTokens?.accessToken)
        assertEquals("new.refresh.jwt", dto.refreshedTokens?.refreshToken)
        assertEquals("2026-12-03T18:00:00Z", dto.refreshedTokens?.expiresAt)
        assertEquals(86400L, dto.refreshedTokens?.expiresInSeconds)
        assertEquals("new.access.jwt", dto.status?.refreshedTokens?.accessToken)
        assertEquals("new.refresh.jwt", dto.status?.refreshedTokens?.refreshToken)
    }

    @Test
    fun moshiDeserialization_stockbitRefreshResponseDto() {
        val adapter = DynamicServerClient.moshi.adapter(StockbitRefreshResponseDto::class.java)
        val okJson = """
            {
              "refreshed": true,
              "accessToken": "rotated.access.jwt",
              "refreshToken": "rotated.refresh.jwt",
              "expiresAt": "2026-12-09T12:00:00Z",
              "expiresInSeconds": 604800,
              "status": {
                "configured": true,
                "valid": true,
                "circuitState": "CLOSED",
                "expiresInSeconds": 86400,
                "message": "Refreshed OK"
              },
              "message": "Sesi Stockbit diperbarui"
            }
        """.trimIndent()

        val okDto = adapter.fromJson(okJson)
        assertNotNull(okDto)
        requireNotNull(okDto)
        assertTrue(okDto.refreshed)
        assertEquals("rotated.access.jwt", okDto.accessToken)
        assertEquals("rotated.refresh.jwt", okDto.refreshToken)
        assertEquals("2026-12-09T12:00:00Z", okDto.expiresAt)
        assertEquals(604800L, okDto.expiresInSeconds)
        assertEquals("CLOSED", okDto.status?.circuitState)
        assertEquals(true, okDto.status?.valid)
        assertEquals("Sesi Stockbit diperbarui", okDto.message)

        val failJson = """
            {
              "refreshed": false,
              "message": "Refresh token expired"
            }
        """.trimIndent()

        val failDto = adapter.fromJson(failJson)
        assertNotNull(failDto)
        requireNotNull(failDto)
        assertFalse(failDto.refreshed)
        assertNull(failDto.accessToken)
        assertNull(failDto.refreshToken)
        assertEquals("Refresh token expired", failDto.message)
    }

    // --- 6. v15 Backend API Key Backup Exclusion & Render Cold-Start Diagnostic Hints ---

    @Test
    fun localBackupJsonExport_excludesBackendApiKeyEvenWhenPresentInSettings() {
        val secretApiKey = "sb_prod_secret_api_key_998877"
        val userSettings = UserSettings(
            dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER,
            experienceMode = ExperienceMode.PRO,
            baseUrl = "https://sahambot.example.id",
            apiKey = secretApiKey,
            defaultCapitalIdr = 12_500_000.0
        )

        val backupFromUser = BackupAppSettings.fromUserSettings(userSettings)
        assertEquals("BackupAppSettings.fromUserSettings must blank out apiKey", "", backupFromUser.apiKey)

        val exportedFromUser = LocalBackupManager.buildJsonBackup(
            watchlist = emptyList(),
            positions = emptyList(),
            realizedTrades = emptyList(),
            alerts = emptyList(),
            settings = backupFromUser
        )
        assertFalse("Exported JSON must never contain plaintext backend apiKey", exportedFromUser.contains(secretApiKey))

        val parsedFromUser = LocalBackupManager.parseJsonBackup(exportedFromUser)
        assertEquals("", parsedFromUser.settings?.apiKey)
        assertEquals("https://sahambot.example.id", parsedFromUser.settings?.baseUrl)

        // Defense-in-depth: even if BackupAppSettings is constructed directly with apiKey, buildJsonBackup blanks it
        val directSettings = BackupAppSettings(baseUrl = "https://sahambot.example.id", apiKey = secretApiKey)
        val exportedDirect = LocalBackupManager.buildJsonBackup(
            watchlist = emptyList(),
            positions = emptyList(),
            realizedTrades = emptyList(),
            alerts = emptyList(),
            settings = directSettings
        )
        assertFalse("Direct BackupAppSettings export must never leak apiKey", exportedDirect.contains(secretApiKey))
        assertEquals("", LocalBackupManager.parseJsonBackup(exportedDirect).settings?.apiKey)
    }

    @Test
    fun dynamicServerClient_toDiagnosticMessage_mentionsRenderColdStartOn502_503_andTimeout() {
        val body = "Bad Gateway".toResponseBody("text/plain".toMediaType())
        val err502 = HttpException(Response.error<String>(502, body))
        val err503 = HttpException(Response.error<String>(503, "Unavailable".toResponseBody("text/plain".toMediaType())))
        val errTimeout = SocketTimeoutException("timeout")

        val msg502 = DynamicServerClient.toDiagnosticMessage(err502).message.orEmpty()
        val msg503 = DynamicServerClient.toDiagnosticMessage(err503).message.orEmpty()
        val msgTimeout = DynamicServerClient.toDiagnosticMessage(errTimeout).message.orEmpty()

        assertTrue("HTTP 502 hint should mention Render cold-start: $msg502", msg502.contains("cold-start Render", ignoreCase = true))
        assertTrue("HTTP 503 hint should mention Render cold-start: $msg503", msg503.contains("cold-start Render", ignoreCase = true))
        assertTrue("Timeout hint should mention Render cold-start: $msgTimeout", msgTimeout.contains("cold-start Render", ignoreCase = true))
    }

    @Test
    fun stockbitJwtHelper_stripBearerPrefix_handlesQuotesAuthorizationAndNewlines() {
        val raw = "  \"Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.\neyJzdWIiOiIxMjM0NSJ9.\r\n  c2lnbmF0dXJl\"  "
        assertEquals(
            "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NSJ9.c2lnbmF0dXJl",
            StockbitJwtHelper.stripBearerPrefix(raw)
        )
        assertEquals("abc.def.ghi", StockbitJwtHelper.stripBearerPrefix("'Bearer abc.def.ghi'"))
        assertEquals("", StockbitJwtHelper.stripBearerPrefix("   "))
    }

    @Test
    fun stockbitKeepAlivePolicy_skipsWhenNotConfiguredOrStandalone() {
        val nowMs = 1_797_000_000_000L
        val resStandalone = com.example.workers.StockbitKeepAlivePolicy.evaluate(
            dataSourceMode = com.example.data.local.DataSourceMode.STANDALONE_YAHOO,
            baseUrl = "https://sahambot-apps.fly.dev",
            accessToken = fakeJwtWithExp(nowMs / 1000L + 600L),
            refreshToken = fakeJwtWithExp(nowMs / 1000L + 86_400L * 5),
            nowMillis = nowMs
        )
        assertEquals(com.example.workers.StockbitKeepAliveAction.SKIP_NOT_CONFIGURED, resStandalone.action)

        val resNoRefresh = com.example.workers.StockbitKeepAlivePolicy.evaluate(
            dataSourceMode = com.example.data.local.DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "https://sahambot-apps.fly.dev",
            accessToken = fakeJwtWithExp(nowMs / 1000L + 600L),
            refreshToken = "",
            nowMillis = nowMs
        )
        assertEquals(com.example.workers.StockbitKeepAliveAction.SKIP_NOT_CONFIGURED, resNoRefresh.action)
    }

    @Test
    fun stockbitKeepAlivePolicy_skipsWhenBothTokensFresh() {
        val nowMs = 1_797_000_000_000L
        val res = com.example.workers.StockbitKeepAlivePolicy.evaluate(
            dataSourceMode = com.example.data.local.DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "https://sahambot-apps.fly.dev",
            accessToken = fakeJwtWithExp(nowMs / 1000L + 18L * 3600L),
            refreshToken = fakeJwtWithExp(nowMs / 1000L + 5L * 86_400L),
            nowMillis = nowMs
        )
        assertEquals(com.example.workers.StockbitKeepAliveAction.SKIP_FRESH, res.action)
    }

    @Test
    fun stockbitKeepAlivePolicy_refreshesWhenAccessOrRefreshApproachingExpiry() {
        val nowMs = 1_797_000_000_000L
        val resAccessLow = com.example.workers.StockbitKeepAlivePolicy.evaluate(
            dataSourceMode = com.example.data.local.DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "https://sahambot-apps.fly.dev",
            accessToken = fakeJwtWithExp(nowMs / 1000L + 3L * 3600L),
            refreshToken = fakeJwtWithExp(nowMs / 1000L + 5L * 86_400L),
            nowMillis = nowMs
        )
        assertEquals(com.example.workers.StockbitKeepAliveAction.REFRESH_NOW, resAccessLow.action)

        val resRefreshLow = com.example.workers.StockbitKeepAlivePolicy.evaluate(
            dataSourceMode = com.example.data.local.DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "https://sahambot-apps.fly.dev",
            accessToken = fakeJwtWithExp(nowMs / 1000L + 20L * 3600L),
            refreshToken = fakeJwtWithExp(nowMs / 1000L + 30L * 3600L),
            nowMillis = nowMs
        )
        assertEquals(com.example.workers.StockbitKeepAliveAction.REFRESH_NOW, resRefreshLow.action)
    }

    @Test
    fun stockbitKeepAlivePolicy_enforcesNormalAndTerminalCooldowns() {
        val nowMs = 1_797_000_000_000L
        val access = fakeJwtWithExp(nowMs / 1000L + 2L * 3600L)
        val refresh = fakeJwtWithExp(nowMs / 1000L + 30L * 3600L)

        val resNormalCooldown = com.example.workers.StockbitKeepAlivePolicy.evaluate(
            dataSourceMode = com.example.data.local.DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "https://sahambot-apps.fly.dev",
            accessToken = access,
            refreshToken = refresh,
            lastAttemptMs = nowMs - 2L * 3600_000L,
            lastWasTerminalError = false,
            nowMillis = nowMs
        )
        assertEquals(com.example.workers.StockbitKeepAliveAction.SKIP_COOLDOWN, resNormalCooldown.action)

        val resTerminalCooldown = com.example.workers.StockbitKeepAlivePolicy.evaluate(
            dataSourceMode = com.example.data.local.DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "https://sahambot-apps.fly.dev",
            accessToken = access,
            refreshToken = refresh,
            lastAttemptMs = nowMs - 8L * 3600_000L,
            lastWasTerminalError = true,
            nowMillis = nowMs
        )
        assertEquals(com.example.workers.StockbitKeepAliveAction.SKIP_COOLDOWN, resTerminalCooldown.action)
    }

    @Test
    fun stockbitKeepAlivePolicy_notifiesWhenRefreshTokenExpiredLocally() {
        val nowMs = 1_797_000_000_000L
        val res = com.example.workers.StockbitKeepAlivePolicy.evaluate(
            dataSourceMode = com.example.data.local.DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "https://sahambot-apps.fly.dev",
            accessToken = fakeJwtWithExp(nowMs / 1000L - 3600L),
            refreshToken = fakeJwtWithExp(nowMs / 1000L - 600L),
            nowMillis = nowMs
        )
        assertEquals(com.example.workers.StockbitKeepAliveAction.NOTIFY_REFRESH_EXPIRED, res.action)
    }

    private fun fakeJwtWithExp(expEpochSec: Long): String {
        val header = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray(Charsets.UTF_8))
        val payload = java.util.Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"exp":$expEpochSec}""".toByteArray(Charsets.UTF_8))
        return "$header.$payload.sig"
    }
}
