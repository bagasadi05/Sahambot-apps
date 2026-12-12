package com.example.data.local

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.backup.BackupAppSettings
import com.example.data.cloud.CloudDeletionTombstones
import com.example.data.remote.DynamicServerClient
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "sahambot_prefs")

enum class DataSourceMode {
    STANDALONE_YAHOO,
    SAHAM_BOT_SERVER
}

enum class ExperienceMode(val label: String, val shortDesc: String) {
    PEMULA("Pemula", "Bahasa awam, Cek 5 Detik Anti-FOMO, Preset Modal & Kamus"),
    PRO("Pro", "Kuantitatif penuh: 12-Faktor Q1–Q5, 6 Pilar, VaR95/ES95, Live IC")
}

enum class AppThemeMode(val label: String) {
    SYSTEM("Sistem"),
    DARK("Gelap"),
    LIGHT("Terang")
}

enum class WidgetDisplayMode(val label: String) {
    WATCHLIST("Pantauan"),
    PORTFOLIO("P&L Portofolio"),
    COMBINED("Gabungan")
}

enum class TradingProfile(
    val label: String,
    val shortDesc: String,
    val minPowerScoreRiskOn: Int,
    val minPowerScoreDefensive: Int,
    val minNetRiskReward: Double,
    val riskScale: Double
) {
    DEFENSIVE(
        label = "Defensif",
        shortDesc = "Konservatif • R:R ≥ 1,8 • Tren 1W",
        minPowerScoreRiskOn = 50,
        minPowerScoreDefensive = 65,
        minNetRiskReward = 1.8,
        riskScale = 0.7
    ),
    SWING(
        label = "Swing",
        shortDesc = "Seimbang • R:R ≥ 1,5 • 6 Pilar",
        minPowerScoreRiskOn = 40,
        minPowerScoreDefensive = 55,
        minNetRiskReward = 1.5,
        riskScale = 1.0
    ),
    AGGRESSIVE(
        label = "Agresif",
        shortDesc = "Momentum • R:R ≥ 1,2 • Responsif",
        minPowerScoreRiskOn = 30,
        minPowerScoreDefensive = 45,
        minNetRiskReward = 1.2,
        riskScale = 1.2
    )
}

@Immutable
data class UserSettings(
    val dataSourceMode: DataSourceMode = DataSourceMode.STANDALONE_YAHOO,
    val experienceMode: ExperienceMode = ExperienceMode.PEMULA,
    val baseUrl: String = "",
    val apiKey: String = "",
    val backupBaseUrl: String = "",
    val backupApiKey: String = "",
    val stockbitAccessToken: String = "",
    val stockbitRefreshToken: String = "",
    val defaultCapitalIdr: Double = 2_500_000.0,
    val defaultRiskPct: Double = 1.0,
    val syariahOnlyDefault: Boolean = true,
    val tradingProfile: TradingProfile = TradingProfile.SWING,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val hasCompletedOnboarding: Boolean = false,
    val hidePortfolioBalance: Boolean = false,
    val appLockEnabled: Boolean = false,
    val backgroundAlertsEnabled: Boolean = true,
    val backgroundAlertsMarketHoursOnly: Boolean = true,
    val autoMorningReportEnabled: Boolean = true,
    val autoClosingReportEnabled: Boolean = true,
    val dividendExDateReminderEnabled: Boolean = true,
    val widgetDisplayMode: WidgetDisplayMode = WidgetDisplayMode.COMBINED,
    val widgetPinnedTickers: String = "",
    val widgetHideAmounts: Boolean = false,
    val freeBalanceIdr: Double = 0.0,
    val layakAlarmEnabled: Boolean = true,
    val layakAlarmInsistent: Boolean = true,
    val layakAlarmIncludeTactical: Boolean = false,
    val liveMonitorServiceEnabled: Boolean = false,
    val overlayBandarEnabled: Boolean = true,
    val overlayForensicEnabled: Boolean = true,
    val overlayLiquidityEnabled: Boolean = true,
    val overlaySectorRegimeEnabled: Boolean = true,
    val overlayCalendarEnabled: Boolean = true,
    val overlayPortfolioRiskEnabled: Boolean = true,
    val overlayShadowMode: Boolean = true
) {
    val effectiveFreeBalanceIdr: Double
        get() = if (freeBalanceIdr > 0.0) freeBalanceIdr else defaultCapitalIdr
}

class SettingsDataStore(private val context: Context) {
    private object Keys {
        val DATA_SOURCE_MODE = stringPreferencesKey("data_source_mode")
        val EXPERIENCE_MODE = stringPreferencesKey("experience_mode")
        val BASE_URL = stringPreferencesKey("base_url")
        val API_KEY_ENC = stringPreferencesKey("api_key_enc")
        val BACKUP_BASE_URL = stringPreferencesKey("backup_base_url")
        val BACKUP_API_KEY_ENC = stringPreferencesKey("backup_api_key_enc")
        val STOCKBIT_ACCESS_TOKEN_ENC = stringPreferencesKey("stockbit_access_token_enc")
        val STOCKBIT_REFRESH_TOKEN_ENC = stringPreferencesKey("stockbit_refresh_token_enc")
        val DEFAULT_CAPITAL_IDR = doublePreferencesKey("default_capital_idr")
        val FREE_BALANCE_IDR = doublePreferencesKey("free_balance_idr")
        val DEFAULT_RISK_PCT = doublePreferencesKey("default_risk_pct")
        val SYARIAH_ONLY_DEFAULT = booleanPreferencesKey("syariah_only_default")
        val TRADING_PROFILE = stringPreferencesKey("trading_profile")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val HIDE_PORTFOLIO_BALANCE = booleanPreferencesKey("hide_portfolio_balance")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val BACKGROUND_ALERTS_ENABLED = booleanPreferencesKey("background_alerts_enabled")
        val BACKGROUND_ALERTS_MARKET_HOURS_ONLY = booleanPreferencesKey("background_alerts_market_hours_only")
        val AUTO_MORNING_REPORT_ENABLED = booleanPreferencesKey("auto_morning_report_enabled")
        val AUTO_CLOSING_REPORT_ENABLED = booleanPreferencesKey("auto_closing_report_enabled")
        val DIVIDEND_EX_DATE_REMINDER_ENABLED = booleanPreferencesKey("dividend_ex_date_reminder_enabled")
        val WIDGET_DISPLAY_MODE = stringPreferencesKey("widget_display_mode")
        val WIDGET_PINNED_TICKERS = stringPreferencesKey("widget_pinned_tickers")
        val WIDGET_HIDE_AMOUNTS = booleanPreferencesKey("widget_hide_amounts")
        val MUSE_SENT_LEDGER_JSON = stringPreferencesKey("muse_sent_ledger_json")
        val CLOUD_DELETION_TOMBSTONES_JSON = stringPreferencesKey("cloud_deletion_tombstones_json")
        val LAYAK_ALARM_ENABLED = booleanPreferencesKey("layak_alarm_enabled")
        val LAYAK_ALARM_INSISTENT = booleanPreferencesKey("layak_alarm_insistent")
        val LAYAK_ALARM_INCLUDE_TACTICAL = booleanPreferencesKey("layak_alarm_include_tactical")
        val LIVE_MONITOR_SERVICE_ENABLED = booleanPreferencesKey("live_monitor_service_enabled")
        val LAYAK_ALARM_LEDGER_JSON = stringPreferencesKey("layak_alarm_ledger_json")
        val OVERLAY_BANDAR_ENABLED = booleanPreferencesKey("overlay_bandar_enabled")
        val OVERLAY_FORENSIC_ENABLED = booleanPreferencesKey("overlay_forensic_enabled")
        val OVERLAY_LIQUIDITY_ENABLED = booleanPreferencesKey("overlay_liquidity_enabled")
        val OVERLAY_SECTOR_REGIME_ENABLED = booleanPreferencesKey("overlay_sector_regime_enabled")
        val OVERLAY_CALENDAR_ENABLED = booleanPreferencesKey("overlay_calendar_enabled")
        val OVERLAY_PORTFOLIO_RISK_ENABLED = booleanPreferencesKey("overlay_portfolio_risk_enabled")
        val OVERLAY_SHADOW_MODE = booleanPreferencesKey("overlay_shadow_mode")
        val ML_SHADOW_RANKINGS_CACHE_JSON = stringPreferencesKey("ml_shadow_rankings_cache_json")
    }

    private val decryptedSecretCache = ConcurrentHashMap<String, Pair<String, String>>()

    private fun decryptCached(keyName: String, ciphertext: String): String {
        if (ciphertext.isEmpty()) {
            decryptedSecretCache.remove(keyName)
            return ""
        }
        val cached = decryptedSecretCache[keyName]
        if (cached != null && cached.first == ciphertext) {
            return cached.second
        }
        val plaintext = CryptoHelper.decrypt(ciphertext)
        if (plaintext.isNotEmpty()) {
            decryptedSecretCache[keyName] = ciphertext to plaintext
        }
        return plaintext
    }

    private fun normalizeServerUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val normalized = DynamicServerClient.normalizeBaseUrl(trimmed) ?: trimmed
        return normalized.trim().trimEnd('/').lowercase(Locale.US)
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs ->
            val modeRaw = prefs[Keys.DATA_SOURCE_MODE]
            val mode = runCatching {
                if (modeRaw != null) DataSourceMode.valueOf(modeRaw) else DataSourceMode.STANDALONE_YAHOO
            }.getOrDefault(DataSourceMode.STANDALONE_YAHOO)

            val expRaw = prefs[Keys.EXPERIENCE_MODE]
            val expMode = runCatching {
                if (expRaw != null) ExperienceMode.valueOf(expRaw) else ExperienceMode.PEMULA
            }.getOrDefault(ExperienceMode.PEMULA)

            val profileRaw = prefs[Keys.TRADING_PROFILE]
            val profile = runCatching {
                if (profileRaw != null) TradingProfile.valueOf(profileRaw) else TradingProfile.SWING
            }.getOrDefault(TradingProfile.SWING)

            val themeRaw = prefs[Keys.THEME_MODE]
            val themeMode = runCatching {
                if (themeRaw != null) AppThemeMode.valueOf(themeRaw) else AppThemeMode.DARK
            }.getOrDefault(AppThemeMode.DARK)

            val widgetModeRaw = prefs[Keys.WIDGET_DISPLAY_MODE]
            val widgetMode = runCatching {
                if (widgetModeRaw != null) WidgetDisplayMode.valueOf(widgetModeRaw) else WidgetDisplayMode.COMBINED
            }.getOrDefault(WidgetDisplayMode.COMBINED)

            UserSettings(
                dataSourceMode = mode,
                experienceMode = expMode,
                baseUrl = prefs[Keys.BASE_URL] ?: "",
                apiKey = decryptCached(Keys.API_KEY_ENC.name, prefs[Keys.API_KEY_ENC] ?: ""),
                backupBaseUrl = prefs[Keys.BACKUP_BASE_URL] ?: "",
                backupApiKey = decryptCached(Keys.BACKUP_API_KEY_ENC.name, prefs[Keys.BACKUP_API_KEY_ENC] ?: ""),
                stockbitAccessToken = decryptCached(Keys.STOCKBIT_ACCESS_TOKEN_ENC.name, prefs[Keys.STOCKBIT_ACCESS_TOKEN_ENC] ?: ""),
                stockbitRefreshToken = decryptCached(Keys.STOCKBIT_REFRESH_TOKEN_ENC.name, prefs[Keys.STOCKBIT_REFRESH_TOKEN_ENC] ?: ""),
                defaultCapitalIdr = prefs[Keys.DEFAULT_CAPITAL_IDR] ?: 2_500_000.0,
                defaultRiskPct = prefs[Keys.DEFAULT_RISK_PCT] ?: 1.0,
                syariahOnlyDefault = prefs[Keys.SYARIAH_ONLY_DEFAULT] ?: true,
                tradingProfile = profile,
                themeMode = themeMode,
                hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
                hidePortfolioBalance = prefs[Keys.HIDE_PORTFOLIO_BALANCE] ?: false,
                appLockEnabled = prefs[Keys.APP_LOCK_ENABLED] ?: false,
                backgroundAlertsEnabled = prefs[Keys.BACKGROUND_ALERTS_ENABLED] ?: true,
                backgroundAlertsMarketHoursOnly = prefs[Keys.BACKGROUND_ALERTS_MARKET_HOURS_ONLY] ?: true,
                autoMorningReportEnabled = prefs[Keys.AUTO_MORNING_REPORT_ENABLED] ?: true,
                autoClosingReportEnabled = prefs[Keys.AUTO_CLOSING_REPORT_ENABLED] ?: true,
                dividendExDateReminderEnabled = prefs[Keys.DIVIDEND_EX_DATE_REMINDER_ENABLED] ?: true,
                widgetDisplayMode = widgetMode,
                widgetPinnedTickers = prefs[Keys.WIDGET_PINNED_TICKERS] ?: "",
                widgetHideAmounts = prefs[Keys.WIDGET_HIDE_AMOUNTS] ?: false,
                freeBalanceIdr = prefs[Keys.FREE_BALANCE_IDR] ?: 0.0,
                layakAlarmEnabled = prefs[Keys.LAYAK_ALARM_ENABLED] ?: true,
                layakAlarmInsistent = prefs[Keys.LAYAK_ALARM_INSISTENT] ?: true,
                layakAlarmIncludeTactical = prefs[Keys.LAYAK_ALARM_INCLUDE_TACTICAL] ?: false,
                liveMonitorServiceEnabled = prefs[Keys.LIVE_MONITOR_SERVICE_ENABLED] ?: false,
                overlayBandarEnabled = prefs[Keys.OVERLAY_BANDAR_ENABLED] ?: true,
                overlayForensicEnabled = prefs[Keys.OVERLAY_FORENSIC_ENABLED] ?: true,
                overlayLiquidityEnabled = prefs[Keys.OVERLAY_LIQUIDITY_ENABLED] ?: true,
                overlaySectorRegimeEnabled = prefs[Keys.OVERLAY_SECTOR_REGIME_ENABLED] ?: true,
                overlayCalendarEnabled = prefs[Keys.OVERLAY_CALENDAR_ENABLED] ?: true,
                overlayPortfolioRiskEnabled = prefs[Keys.OVERLAY_PORTFOLIO_RISK_ENABLED] ?: true,
                overlayShadowMode = prefs[Keys.OVERLAY_SHADOW_MODE] ?: true
            )
        }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    suspend fun saveDataSourceMode(mode: DataSourceMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DATA_SOURCE_MODE] = mode.name
        }
    }

    suspend fun saveExperienceMode(mode: ExperienceMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.EXPERIENCE_MODE] = mode.name
        }
    }

    suspend fun saveCapitalPreset(capitalIdr: Double) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_CAPITAL_IDR] = capitalIdr.coerceAtLeast(100_000.0)
        }
    }

    suspend fun saveFreeBalanceIdr(balanceIdr: Double) {
        context.dataStore.edit { prefs ->
            prefs[Keys.FREE_BALANCE_IDR] = balanceIdr.coerceAtLeast(0.0)
        }
    }

    suspend fun setAutoReportsConfig(
        morningEnabled: Boolean,
        closingEnabled: Boolean,
        dividendReminderEnabled: Boolean
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.AUTO_MORNING_REPORT_ENABLED] = morningEnabled
            prefs[Keys.AUTO_CLOSING_REPORT_ENABLED] = closingEnabled
            prefs[Keys.DIVIDEND_EX_DATE_REMINDER_ENABLED] = dividendReminderEnabled
        }
    }

    suspend fun saveTradingProfile(profile: TradingProfile) {
        context.dataStore.edit { prefs ->
            prefs[Keys.TRADING_PROFILE] = profile.name
        }
    }

    suspend fun saveThemeMode(themeMode: AppThemeMode) {
        context.dataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = themeMode.name
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = completed
        }
    }

    suspend fun setHidePortfolioBalance(hidden: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.HIDE_PORTFOLIO_BALANCE] = hidden
        }
    }

    suspend fun setAppLockEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.APP_LOCK_ENABLED] = enabled
        }
    }

    suspend fun setBackgroundAlerts(enabled: Boolean, marketHoursOnly: Boolean? = null) {
        context.dataStore.edit { prefs ->
            prefs[Keys.BACKGROUND_ALERTS_ENABLED] = enabled
            if (marketHoursOnly != null) {
                prefs[Keys.BACKGROUND_ALERTS_MARKET_HOURS_ONLY] = marketHoursOnly
            }
        }
    }

    suspend fun setLayakAlarmConfig(
        enabled: Boolean? = null,
        insistent: Boolean? = null,
        includeTactical: Boolean? = null,
        liveMonitorEnabled: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            if (enabled != null) {
                prefs[Keys.LAYAK_ALARM_ENABLED] = enabled
            }
            if (insistent != null) {
                prefs[Keys.LAYAK_ALARM_INSISTENT] = insistent
            }
            if (includeTactical != null) {
                prefs[Keys.LAYAK_ALARM_INCLUDE_TACTICAL] = includeTactical
            }
            if (liveMonitorEnabled != null) {
                prefs[Keys.LIVE_MONITOR_SERVICE_ENABLED] = liveMonitorEnabled
            }
        }
    }

    suspend fun setOverlayConfig(
        bandarEnabled: Boolean? = null,
        forensicEnabled: Boolean? = null,
        liquidityEnabled: Boolean? = null,
        shadowMode: Boolean? = null,
        sectorRegimeEnabled: Boolean? = null,
        calendarEnabled: Boolean? = null,
        portfolioRiskEnabled: Boolean? = null
    ) {
        context.dataStore.edit { prefs ->
            if (bandarEnabled != null) {
                prefs[Keys.OVERLAY_BANDAR_ENABLED] = bandarEnabled
            }
            if (forensicEnabled != null) {
                prefs[Keys.OVERLAY_FORENSIC_ENABLED] = forensicEnabled
            }
            if (liquidityEnabled != null) {
                prefs[Keys.OVERLAY_LIQUIDITY_ENABLED] = liquidityEnabled
            }
            if (shadowMode != null) {
                prefs[Keys.OVERLAY_SHADOW_MODE] = shadowMode
            }
            if (sectorRegimeEnabled != null) {
                prefs[Keys.OVERLAY_SECTOR_REGIME_ENABLED] = sectorRegimeEnabled
            }
            if (calendarEnabled != null) {
                prefs[Keys.OVERLAY_CALENDAR_ENABLED] = calendarEnabled
            }
            if (portfolioRiskEnabled != null) {
                prefs[Keys.OVERLAY_PORTFOLIO_RISK_ENABLED] = portfolioRiskEnabled
            }
        }
    }

    suspend fun getLayakAlarmLedgerJson(): String {
        val prefs = context.dataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .first()
        return prefs[Keys.LAYAK_ALARM_LEDGER_JSON] ?: ""
    }

    suspend fun saveLayakAlarmLedgerJson(json: String) {
        context.dataStore.edit { prefs ->
            if (json.isBlank() || json == "[]") {
                prefs.remove(Keys.LAYAK_ALARM_LEDGER_JSON)
            } else {
                prefs[Keys.LAYAK_ALARM_LEDGER_JSON] = json
            }
        }
    }

    suspend fun getMlShadowRankingsCacheJson(): String {
        val prefs = context.dataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .first()
        return prefs[Keys.ML_SHADOW_RANKINGS_CACHE_JSON] ?: ""
    }

    suspend fun saveMlShadowRankingsCacheJson(json: String) {
        context.dataStore.edit { prefs ->
            if (json.isBlank()) {
                prefs.remove(Keys.ML_SHADOW_RANKINGS_CACHE_JSON)
            } else {
                prefs[Keys.ML_SHADOW_RANKINGS_CACHE_JSON] = json
            }
        }
    }

    /**
     * Re-encrypts any legacy plaintext API keys or Stockbit tokens still on disk
     * into Android Keystore AES-256-GCM (enc_v1:) format. Safe no-op if already encrypted
     * or if AndroidKeyStore is unavailable (e.g. JVM unit tests).
     */
    suspend fun migratePlaintextCredentialsIfNeeded(): Int {
        var migrated = 0
        val credentialKeys = listOf(
            Keys.API_KEY_ENC,
            Keys.BACKUP_API_KEY_ENC,
            Keys.STOCKBIT_ACCESS_TOKEN_ENC,
            Keys.STOCKBIT_REFRESH_TOKEN_ENC
        )
        context.dataStore.edit { prefs ->
            for (key in credentialKeys) {
                val raw = prefs[key]?.trim().orEmpty()
                if (raw.isNotEmpty() && !CryptoHelper.isEncrypted(raw)) {
                    val encrypted = CryptoHelper.encryptOrNull(raw)
                    if (!encrypted.isNullOrEmpty() && CryptoHelper.isEncrypted(encrypted)) {
                        prefs[key] = encrypted
                        migrated++
                    }
                }
            }
        }
        return migrated
    }

    suspend fun saveServerConfig(
        baseUrl: String,
        apiKey: String,
        backupBaseUrl: String = "",
        backupApiKey: String = ""
    ) {
        val cleanKey = apiKey.trim()
        val encryptedKey = CryptoHelper.encryptOrNull(cleanKey)
        val cleanBackupKey = backupApiKey.trim()
        val encryptedBackupKey = CryptoHelper.encryptOrNull(cleanBackupKey)
        val cleanUrl = baseUrl.trim()
        context.dataStore.edit { prefs ->
            val prevUrl = prefs[Keys.BASE_URL]?.trim().orEmpty()
            if (normalizeServerUrl(prevUrl) != normalizeServerUrl(cleanUrl)) {
                prefs.remove(Keys.MUSE_SENT_LEDGER_JSON)
                prefs.remove(Keys.ML_SHADOW_RANKINGS_CACHE_JSON)
            }
            prefs[Keys.BASE_URL] = cleanUrl
            if (encryptedKey != null) {
                prefs[Keys.API_KEY_ENC] = encryptedKey
            }
            prefs[Keys.BACKUP_BASE_URL] = backupBaseUrl.trim()
            if (encryptedBackupKey != null) {
                prefs[Keys.BACKUP_API_KEY_ENC] = encryptedBackupKey
            }
        }
    }

    suspend fun updateStockbitAccessToken(token: String) {
        val cleaned = StockbitJwtHelper.stripBearerPrefix(token)
        val encrypted = CryptoHelper.encryptOrNull(cleaned) ?: return
        context.dataStore.edit { prefs ->
            prefs[Keys.STOCKBIT_ACCESS_TOKEN_ENC] = encrypted
        }
    }

    suspend fun updateStockbitRefreshToken(token: String) {
        val cleaned = StockbitJwtHelper.stripBearerPrefix(token)
        val encrypted = CryptoHelper.encryptOrNull(cleaned) ?: return
        context.dataStore.edit { prefs ->
            prefs[Keys.STOCKBIT_REFRESH_TOKEN_ENC] = encrypted
        }
    }

    suspend fun updateStockbitTokens(accessToken: String, refreshToken: String? = null) {
        val cleanedAccess = StockbitJwtHelper.stripBearerPrefix(accessToken)
        val encryptedAccess = CryptoHelper.encryptOrNull(cleanedAccess)
        val cleanedRefresh = refreshToken?.let { StockbitJwtHelper.stripBearerPrefix(it) }
        val encryptedRefresh = cleanedRefresh?.let { CryptoHelper.encryptOrNull(it) }
        context.dataStore.edit { prefs ->
            if (encryptedAccess != null) {
                prefs[Keys.STOCKBIT_ACCESS_TOKEN_ENC] = encryptedAccess
            }
            if (cleanedRefresh != null && encryptedRefresh != null) {
                prefs[Keys.STOCKBIT_REFRESH_TOKEN_ENC] = encryptedRefresh
            }
        }
    }

    suspend fun setSyariahOnlyDefault(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SYARIAH_ONLY_DEFAULT] = enabled
        }
    }

    suspend fun saveTradingPreferences(
        capitalIdr: Double,
        riskPct: Double,
        syariahOnlyDefault: Boolean,
        tradingProfile: TradingProfile? = null,
        freeBalanceIdr: Double? = null
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DEFAULT_CAPITAL_IDR] = capitalIdr.coerceAtLeast(100_000.0)
            prefs[Keys.DEFAULT_RISK_PCT] = riskPct.coerceIn(0.25, 10.0)
            prefs[Keys.SYARIAH_ONLY_DEFAULT] = syariahOnlyDefault
            if (tradingProfile != null) {
                prefs[Keys.TRADING_PROFILE] = tradingProfile.name
            }
            if (freeBalanceIdr != null) {
                prefs[Keys.FREE_BALANCE_IDR] = freeBalanceIdr.coerceAtLeast(0.0)
            }
        }
    }

    suspend fun saveWidgetPreferences(
        displayMode: WidgetDisplayMode,
        pinnedTickers: String,
        hideAmounts: Boolean
    ) {
        val cleanedTickers = pinnedTickers
            .split(",", " ", ";")
            .map { it.trim().uppercase().removeSuffix(".JK") }
            .filter { it.length in 3..6 }
            .distinct()
            .take(3)
            .joinToString(",")
        context.dataStore.edit { prefs ->
            prefs[Keys.WIDGET_DISPLAY_MODE] = displayMode.name
            prefs[Keys.WIDGET_PINNED_TICKERS] = cleanedTickers
            prefs[Keys.WIDGET_HIDE_AMOUNTS] = hideAmounts
        }
    }

    suspend fun restoreSettings(backup: BackupAppSettings) {
        val dataSourceMode = runCatching {
            DataSourceMode.valueOf(backup.dataSourceMode)
        }.getOrDefault(DataSourceMode.STANDALONE_YAHOO)
        val experienceMode = runCatching {
            ExperienceMode.valueOf(backup.experienceMode)
        }.getOrDefault(ExperienceMode.PEMULA)
        val tradingProfile = runCatching {
            TradingProfile.valueOf(backup.tradingProfile)
        }.getOrDefault(TradingProfile.SWING)
        val themeMode = runCatching {
            AppThemeMode.valueOf(backup.themeMode)
        }.getOrDefault(AppThemeMode.DARK)
        val widgetDisplayMode = runCatching {
            WidgetDisplayMode.valueOf(backup.widgetDisplayMode)
        }.getOrDefault(WidgetDisplayMode.COMBINED)
        val cleanedTickers = backup.widgetPinnedTickers
            .split(",", " ", ";")
            .map { it.trim().uppercase().removeSuffix(".JK") }
            .filter { it.length in 3..6 }
            .distinct()
            .take(3)
            .joinToString(",")
        val encryptedBackupApiKey = if (backup.apiKey.isNotBlank()) {
            CryptoHelper.encryptOrNull(backup.apiKey.trim())
        } else {
            null
        }
        val safeCapital = backup.defaultCapitalIdr.takeIf { it.isFinite() }?.coerceAtLeast(100_000.0) ?: 2_500_000.0
        val safeRisk = backup.defaultRiskPct.takeIf { it.isFinite() }?.coerceIn(0.25, 10.0) ?: 1.0
        val safeFreeBalance = backup.freeBalanceIdr.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0

        val restoredBaseUrl = backup.baseUrl.trim()
        context.dataStore.edit { prefs ->
            val prevUrl = prefs[Keys.BASE_URL]?.trim().orEmpty()
            if (normalizeServerUrl(prevUrl) != normalizeServerUrl(restoredBaseUrl)) {
                prefs.remove(Keys.MUSE_SENT_LEDGER_JSON)
                prefs.remove(Keys.ML_SHADOW_RANKINGS_CACHE_JSON)
            }
            prefs[Keys.DATA_SOURCE_MODE] = dataSourceMode.name
            prefs[Keys.EXPERIENCE_MODE] = experienceMode.name
            prefs[Keys.BASE_URL] = restoredBaseUrl
            prefs[Keys.BACKUP_BASE_URL] = backup.backupBaseUrl.trim()
            if (encryptedBackupApiKey != null) {
                prefs[Keys.API_KEY_ENC] = encryptedBackupApiKey
            }
            prefs[Keys.DEFAULT_CAPITAL_IDR] = safeCapital
            prefs[Keys.FREE_BALANCE_IDR] = safeFreeBalance
            prefs[Keys.DEFAULT_RISK_PCT] = safeRisk
            prefs[Keys.SYARIAH_ONLY_DEFAULT] = backup.syariahOnlyDefault
            prefs[Keys.TRADING_PROFILE] = tradingProfile.name
            prefs[Keys.THEME_MODE] = themeMode.name
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = backup.hasCompletedOnboarding
            prefs[Keys.HIDE_PORTFOLIO_BALANCE] = backup.hidePortfolioBalance
            prefs[Keys.APP_LOCK_ENABLED] = backup.appLockEnabled
            prefs[Keys.BACKGROUND_ALERTS_ENABLED] = backup.backgroundAlertsEnabled
            prefs[Keys.BACKGROUND_ALERTS_MARKET_HOURS_ONLY] = backup.backgroundAlertsMarketHoursOnly
            prefs[Keys.AUTO_MORNING_REPORT_ENABLED] = backup.autoMorningReportEnabled
            prefs[Keys.AUTO_CLOSING_REPORT_ENABLED] = backup.autoClosingReportEnabled
            prefs[Keys.DIVIDEND_EX_DATE_REMINDER_ENABLED] = backup.dividendExDateReminderEnabled
            prefs[Keys.WIDGET_DISPLAY_MODE] = widgetDisplayMode.name
            prefs[Keys.WIDGET_PINNED_TICKERS] = cleanedTickers
            prefs[Keys.WIDGET_HIDE_AMOUNTS] = backup.widgetHideAmounts
            // Intentionally preserve existing Keys.STOCKBIT_ACCESS_TOKEN_ENC, Keys.STOCKBIT_REFRESH_TOKEN_ENC,
            // and Keys.BACKUP_API_KEY_ENC on device during restore.
        }
    }

    val museSentLedgerJsonFlow: Flow<String> = context.dataStore.data
        .catch { exception ->
            if (exception is IOException) emit(emptyPreferences()) else throw exception
        }
        .map { prefs -> prefs[Keys.MUSE_SENT_LEDGER_JSON] ?: "" }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    suspend fun getMuseSentLedgerJson(): String {
        val prefs = context.dataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .first()
        return prefs[Keys.MUSE_SENT_LEDGER_JSON] ?: ""
    }

    suspend fun saveMuseSentLedgerJson(json: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.MUSE_SENT_LEDGER_JSON] = json
        }
    }

    suspend fun getCloudDeletionTombstonesJson(): String {
        val prefs = context.dataStore.data
            .catch { exception ->
                if (exception is IOException) emit(emptyPreferences()) else throw exception
            }
            .first()
        return prefs[Keys.CLOUD_DELETION_TOMBSTONES_JSON] ?: ""
    }

    suspend fun saveCloudDeletionTombstonesJson(json: String) {
        context.dataStore.edit { prefs ->
            if (json.isBlank() || json == "{}") {
                prefs.remove(Keys.CLOUD_DELETION_TOMBSTONES_JSON)
            } else {
                prefs[Keys.CLOUD_DELETION_TOMBSTONES_JSON] = json
            }
        }
    }

    suspend fun recordCloudDeletionTombstone(
        collection: String,
        rawDocId: String,
        deletedAtMillis: Long = System.currentTimeMillis()
    ) {
        context.dataStore.edit { prefs ->
            val current = CloudDeletionTombstones.parseJson(prefs[Keys.CLOUD_DELETION_TOMBSTONES_JSON])
            val updated = CloudDeletionTombstones.addTombstone(current, collection, rawDocId, deletedAtMillis)
            val serialized = CloudDeletionTombstones.serializeJson(updated)
            if (serialized.isBlank()) {
                prefs.remove(Keys.CLOUD_DELETION_TOMBSTONES_JSON)
            } else {
                prefs[Keys.CLOUD_DELETION_TOMBSTONES_JSON] = serialized
            }
        }
    }

    suspend fun removeCloudDeletionTombstone(collection: String, rawDocId: String) {
        context.dataStore.edit { prefs ->
            val current = CloudDeletionTombstones.parseJson(prefs[Keys.CLOUD_DELETION_TOMBSTONES_JSON])
            val updated = CloudDeletionTombstones.removeTombstone(current, collection, rawDocId)
            val serialized = CloudDeletionTombstones.serializeJson(updated)
            if (serialized.isBlank()) {
                prefs.remove(Keys.CLOUD_DELETION_TOMBSTONES_JSON)
            } else {
                prefs[Keys.CLOUD_DELETION_TOMBSTONES_JSON] = serialized
            }
        }
    }

    suspend fun removeCloudDeletionTombstoneKeys(keysToRemove: Set<String>) {
        if (keysToRemove.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = CloudDeletionTombstones.parseJson(prefs[Keys.CLOUD_DELETION_TOMBSTONES_JSON])
            val updated = CloudDeletionTombstones.removeKeys(current, keysToRemove)
            val serialized = CloudDeletionTombstones.serializeJson(updated)
            if (serialized.isBlank()) {
                prefs.remove(Keys.CLOUD_DELETION_TOMBSTONES_JSON)
            } else {
                prefs[Keys.CLOUD_DELETION_TOMBSTONES_JSON] = serialized
            }
        }
    }
}

object StockbitJwtHelper {
    private val expFieldRegex = Regex(""""exp"\s*:\s*(\d+(?:\.\d+)?)""")

    private val whitespaceRegex = Regex("\\s+")

    fun stripBearerPrefix(token: String): String {
        var cleaned = token.trim().trim('"', '\'', '`')
        if (cleaned.startsWith("Authorization:", ignoreCase = true)) {
            cleaned = cleaned.substring("Authorization:".length).trim().trim('"', '\'', '`')
        }
        if (cleaned.startsWith("Bearer ", ignoreCase = true)) {
            cleaned = cleaned.substring(7).trim().trim('"', '\'', '`')
        }
        return cleaned.replace(whitespaceRegex, "")
    }

    fun decodeExpiryEpochSec(token: String): Long? {
        val cleaned = stripBearerPrefix(token)
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split('.')
        if (parts.size < 2) return null
        val payloadSegment = parts[1].trim()
        if (payloadSegment.isEmpty()) return null
        val decodedBytes = decodeBase64Url(payloadSegment) ?: return null
        val payloadJson = runCatching { String(decodedBytes, Charsets.UTF_8) }.getOrNull() ?: return null
        val match = expFieldRegex.find(payloadJson) ?: return null
        val rawNumber = match.groupValues.getOrNull(1) ?: return null
        return rawNumber.toLongOrNull() ?: rawNumber.toDoubleOrNull()?.toLong()
    }

    fun remainingMinutes(
        token: String,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): Long? {
        val expEpochSec = decodeExpiryEpochSec(token) ?: return null
        val diffSec = expEpochSec - nowEpochSec
        return if (diffSec <= 0L) 0L else diffSec / 60L
    }

    @android.annotation.SuppressLint("NewApi")
    private fun decodeBase64Url(segment: String): ByteArray? {
        // On real Android devices (API 24+), use android.util.Base64 directly to avoid
        // NoClassDefFoundError for java.util.Base64 on API 24-25. On pure JVM unit tests
        // (SDK_INT == 0 where android.util.Base64 is unmocked), fall back to java.util.Base64.
        if (android.os.Build.VERSION.SDK_INT > 0) {
            return runCatching {
                android.util.Base64.decode(
                    segment,
                    android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
                )
            }.getOrNull()
        }
        val padded = when (segment.length % 4) {
            2 -> "$segment=="
            3 -> "$segment="
            else -> segment
        }
        return runCatching {
            java.util.Base64.getUrlDecoder().decode(padded)
        }.getOrNull()
    }
}
