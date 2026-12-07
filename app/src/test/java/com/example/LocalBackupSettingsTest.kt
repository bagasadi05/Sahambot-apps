package com.example

import com.example.data.backup.BackupAppSettings
import com.example.data.backup.BackupRestoreSummary
import com.example.data.backup.LocalBackupManager
import com.example.data.local.AppThemeMode
import com.example.data.local.DataSourceMode
import com.example.data.local.ExperienceMode
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.local.WatchlistEntity
import com.example.data.local.WidgetDisplayMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import java.io.ByteArrayInputStream
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalBackupSettingsTest {

    @Test
    fun fullJsonRoundTrip_preservesAppAndServerSettingsExcludingPlaintextApiKey() {
        val originalUserSettings = UserSettings(
            dataSourceMode = DataSourceMode.SAHAM_BOT_SERVER,
            experienceMode = ExperienceMode.PRO,
            baseUrl = "https://sahambot.example.id:8443/api",
            apiKey = "sb_live_secret_token_987654321",
            defaultCapitalIdr = 25_000_000.0,
            defaultRiskPct = 1.5,
            syariahOnlyDefault = false,
            tradingProfile = TradingProfile.AGGRESSIVE,
            themeMode = AppThemeMode.DARK,
            hasCompletedOnboarding = true,
            hidePortfolioBalance = true,
            appLockEnabled = true,
            backgroundAlertsEnabled = false,
            backgroundAlertsMarketHoursOnly = false,
            autoMorningReportEnabled = false,
            autoClosingReportEnabled = true,
            dividendExDateReminderEnabled = false,
            widgetDisplayMode = WidgetDisplayMode.PORTFOLIO,
            widgetPinnedTickers = "BRIS,TLKM,BBCA",
            widgetHideAmounts = true
        )
        val backupSettings = BackupAppSettings.fromUserSettings(originalUserSettings)
        val watchlist = listOf(
            WatchlistEntity(
                ticker = "BRIS",
                name = "Bank Syariah Indonesia Tbk",
                isSyariah = true,
                lastPrice = 2850.0,
                changePercent = 1.79,
                verdict = "BUY",
                powerScore = 78,
                asOf = "2026-12-01"
            )
        )

        val json = LocalBackupManager.buildJsonBackup(
            watchlist = watchlist,
            positions = emptyList(),
            realizedTrades = emptyList(),
            alerts = emptyList(),
            dividends = emptyList(),
            syariahOverrides = emptyList(),
            settings = backupSettings
        )

        assertFalse(
            "Plaintext backend apiKey must never appear in exported backup JSON",
            json.contains("sb_live_secret_token_987654321")
        )

        val parsed = LocalBackupManager.parseJsonBackup(json)
        assertEquals(3, parsed.schemaVersion)
        assertEquals(1, parsed.watchlist.size)
        assertEquals("BRIS", parsed.watchlist.first().ticker)

        val restored = parsed.settings
        assertNotNull("Expected settings payload to be preserved in JSON round-trip", restored)
        requireNotNull(restored)

        assertEquals(DataSourceMode.SAHAM_BOT_SERVER.name, restored.dataSourceMode)
        assertEquals(ExperienceMode.PRO.name, restored.experienceMode)
        assertEquals("https://sahambot.example.id:8443/api", restored.baseUrl)
        assertEquals("", restored.apiKey)
        assertEquals(25_000_000.0, restored.defaultCapitalIdr, 0.001)
        assertEquals(1.5, restored.defaultRiskPct, 0.001)
        assertFalse(restored.syariahOnlyDefault)
        assertEquals(TradingProfile.AGGRESSIVE.name, restored.tradingProfile)
        assertEquals(AppThemeMode.DARK.name, restored.themeMode)
        assertTrue(restored.hasCompletedOnboarding)
        assertTrue(restored.hidePortfolioBalance)
        assertTrue(restored.appLockEnabled)
        assertFalse(restored.backgroundAlertsEnabled)
        assertFalse(restored.backgroundAlertsMarketHoursOnly)
        assertFalse(restored.autoMorningReportEnabled)
        assertTrue(restored.autoClosingReportEnabled)
        assertFalse(restored.dividendExDateReminderEnabled)
        assertEquals(WidgetDisplayMode.PORTFOLIO.name, restored.widgetDisplayMode)
        assertEquals("BRIS,TLKM,BBCA", restored.widgetPinnedTickers)
        assertTrue(restored.widgetHideAmounts)
    }

    @Test
    fun legacyBackupJsonWithoutSettings_parsesWithNullSettings() {
        val legacyV9Json = """
            {
              "schemaVersion": 2,
              "exportedAtWib": "2026-11-30 15:45 WIB",
              "watchlist": [
                {
                  "ticker": "TLKM",
                  "name": "Telkom Indonesia Tbk",
                  "isSyariah": true,
                  "lastPrice": 3100.0,
                  "changePercent": 0.65,
                  "verdict": "HOLD",
                  "powerScore": 62,
                  "asOf": "2026-11-30",
                  "addedAt": 1732956300000
                }
              ],
              "portfolioPositions": [],
              "realizedTrades": [],
              "dividends": [],
              "priceAlerts": [],
              "syariahOverrides": []
            }
        """.trimIndent()

        val parsed = LocalBackupManager.parseJsonBackup(legacyV9Json)
        assertEquals(2, parsed.schemaVersion)
        assertEquals(1, parsed.watchlist.size)
        assertEquals("TLKM", parsed.watchlist.first().ticker)
        assertNull("Legacy backup without settings must deserialize with settings == null", parsed.settings)

        val defaultSummary = BackupRestoreSummary(
            watchlistCount = parsed.watchlist.size,
            positionsCount = 0,
            realizedCount = 0,
            alertsCount = 0
        )
        assertFalse(defaultSummary.settingsRestored)
    }

    @Test
    fun readBoundedUtf8Text_acceptsWithinLimitAndRejectsOversizedStream() {
        assertEquals(10 * 1024 * 1024, LocalBackupManager.MAX_BACKUP_FILE_BYTES)

        val validText = "{\"schemaVersion\":3,\"ok\":true}"
        val readOk = LocalBackupManager.readBoundedUtf8Text(
            stream = ByteArrayInputStream(validText.toByteArray(Charsets.UTF_8)),
            maxBytes = 1024
        )
        assertEquals(validText, readOk)

        val oversized = ByteArray(1025) { 'a'.code.toByte() }
        var rejected = false
        try {
            LocalBackupManager.readBoundedUtf8Text(
                stream = ByteArrayInputStream(oversized),
                maxBytes = 1024
            )
        } catch (e: IllegalArgumentException) {
            rejected = true
            assertTrue(e.message.orEmpty().contains("melebihi batas maksimum"))
        }
        assertTrue("Oversized backup stream must fail cleanly", rejected)
    }
}
