package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DataSourceMode
import com.example.data.local.SettingsDataStore
import com.example.data.remote.DeviceRegisterRequest
import com.example.data.remote.DeviceRegisterResponse
import com.example.data.remote.DynamicServerClient
import com.example.notifications.SahamBotMessagingService
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class FcmMessagingTest {

    @Test
    fun `DeviceRegisterRequest serializes and deserializes with Moshi`() {
        val adapter = DynamicServerClient.moshi.adapter(DeviceRegisterRequest::class.java)

        val request = DeviceRegisterRequest(
            token = "fcm_test_token_123",
            appVersion = "1.0"
        )
        val json = adapter.toJson(request)
        assertTrue(json.contains("\"token\":\"fcm_test_token_123\""))
        assertTrue(json.contains("\"platform\":\"android\""))
        assertTrue(json.contains("\"appVersion\":\"1.0\""))

        val parsed = adapter.fromJson(json)
        assertNotNull(parsed)
        assertEquals("fcm_test_token_123", parsed?.token)
        assertEquals("android", parsed?.platform)
        assertEquals("1.0", parsed?.appVersion)

        val minimalParsed = adapter.fromJson("""{"token":"tok_only"}""")
        assertNotNull(minimalParsed)
        assertEquals("tok_only", minimalParsed?.token)
        assertEquals("android", minimalParsed?.platform)
        assertNull(minimalParsed?.appVersion)
    }

    @Test
    fun `DeviceRegisterResponse deserializes full and partial payloads`() {
        val adapter = DynamicServerClient.moshi.adapter(DeviceRegisterResponse::class.java)

        val fullJson = """
            {
              "status": "ok",
              "registeredDevices": 3,
              "fcmConfigured": true
            }
        """.trimIndent()
        val full = adapter.fromJson(fullJson)
        assertNotNull(full)
        assertEquals("ok", full?.status)
        assertEquals(3, full?.registeredDevices)
        assertEquals(true, full?.fcmConfigured)

        val unconfiguredJson = """
            {
              "status": "ok",
              "registeredDevices": 1,
              "fcmConfigured": false
            }
        """.trimIndent()
        val unconfigured = adapter.fromJson(unconfiguredJson)
        assertNotNull(unconfigured)
        assertEquals(false, unconfigured?.fcmConfigured)
    }

    @Test
    fun `syncCurrentTokenToServer safely returns Indonesian message in Standalone mode`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsDataStore(context)
        store.saveDataSourceMode(DataSourceMode.STANDALONE_YAHOO)

        val result = SahamBotMessagingService.syncCurrentTokenToServer(context)
        assertTrue(result.isFailure)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected Standalone guidance message, got: $message", message.contains("Standalone", ignoreCase = true))
    }

    @Test
    fun `syncCurrentTokenToServer safely handles uninitialized Firebase in Server mode`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = SettingsDataStore(context)
        store.saveDataSourceMode(DataSourceMode.SAHAM_BOT_SERVER)
        store.saveServerConfig("https://example.invalid", "test-key")

        val result = SahamBotMessagingService.syncCurrentTokenToServer(context)
        assertFalse(result.isSuccess)
        val message = result.exceptionOrNull()?.message.orEmpty()
        assertTrue("Expected Firebase unavailable message, got: $message", message.contains("Firebase", ignoreCase = true))
    }
}
