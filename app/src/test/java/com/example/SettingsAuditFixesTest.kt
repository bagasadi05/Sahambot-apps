package com.example

import com.example.data.local.DataSourceMode
import com.example.data.local.StockbitJwtHelper
import com.example.data.local.UserSettings
import com.example.ui.screens.formatBackupFileTimestamp
import com.example.ui.viewmodel.SettingsUiState
import com.example.ui.viewmodel.applyRestoredPreferencesToSettingsUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.Date
import java.util.Locale

class SettingsAuditFixesTest {

    @Test
    fun `applyRestoredPreferencesToSettingsUiState syncs backup server URL and API key`() {
        val current = SettingsUiState(
            baseUrlInput = "https://old-primary.example.com",
            apiKeyInput = "old-key",
            backupBaseUrlInput = "https://old-backup.example.com",
            backupApiKeyInput = "old-backup-key"
        )
        val restored = UserSettings(
            dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER,
            baseUrl = "https://sahambot-apps.fly.dev",
            apiKey = "new-primary-key",
            backupBaseUrl = "https://backup.sahambot.example.dev",
            backupApiKey = "new-backup-key",
            stockbitAccessToken = "access-123",
            stockbitRefreshToken = "refresh-456"
        )

        val synced = applyRestoredPreferencesToSettingsUiState(current, restored)

        assertEquals("https://sahambot-apps.fly.dev", synced.baseUrlInput)
        assertEquals("new-primary-key", synced.apiKeyInput)
        assertEquals("https://backup.sahambot.example.dev", synced.backupBaseUrlInput)
        assertEquals("new-backup-key", synced.backupApiKeyInput)
        assertEquals("access-123", synced.stockbitAccessToken)
        assertEquals("refresh-456", synced.stockbitRefreshToken)
    }

    @Test
    fun `StockbitJwtHelper strips Bearer prefix cleanly for refresh and access tokens`() {
        assertEquals("eyJhbGciOiJIUzI1NiJ9.payload.sig", StockbitJwtHelper.stripBearerPrefix("Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig"))
        assertEquals("eyJhbGciOiJIUzI1NiJ9.payload.sig", StockbitJwtHelper.stripBearerPrefix("  bearer   eyJhbGciOiJIUzI1NiJ9.payload.sig  "))
        assertEquals("", StockbitJwtHelper.stripBearerPrefix("   "))
    }

    @Test
    fun `formatBackupFileTimestamp reflects updated timestamps and stays ASCII in non-US locales`() {
        val prev = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            val t1 = formatBackupFileTimestamp(Date(1_700_000_000_000L))
            val t2 = formatBackupFileTimestamp(Date(1_700_000_120_000L))
            assertNotEquals(t1, t2)
            assertEquals(13, t1.length) // yyyyMMdd_HHmm
            assertEquals('_', t1[8])
        } finally {
            Locale.setDefault(prev)
        }
    }
}
