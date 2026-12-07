package com.example.data.backup

import android.content.Context
import android.net.Uri
import com.example.data.local.AppThemeMode
import com.example.data.local.DataSourceMode
import com.example.data.local.DividendEntity
import com.example.data.local.ExperienceMode
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.SyariahOverrideEntity
import com.example.data.local.TradingProfile
import com.example.data.local.UserSettings
import com.example.data.local.WatchlistEntity
import com.example.data.local.WidgetDisplayMode
import com.example.data.remote.DynamicServerClient
import com.squareup.moshi.JsonClass
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Serializable app settings snapshot for local JSON backup.
 * Security invariant: UserSettings.apiKey, UserSettings.stockbitAccessToken, and UserSettings.stockbitRefreshToken
 * are explicitly EXCLUDED from backup export (apiKey is always exported as empty string) and preserved untouched
 * on device during restore when blank.
 */
@JsonClass(generateAdapter = true)
data class BackupAppSettings(
    val dataSourceMode: String = DataSourceMode.STANDALONE_YAHOO.name,
    val experienceMode: String = ExperienceMode.PEMULA.name,
    val baseUrl: String = "",
    val apiKey: String = "",
    val backupBaseUrl: String = "",
    val defaultCapitalIdr: Double = 2_500_000.0,
    val freeBalanceIdr: Double = 0.0,
    val defaultRiskPct: Double = 1.0,
    val syariahOnlyDefault: Boolean = true,
    val tradingProfile: String = TradingProfile.SWING.name,
    val themeMode: String = AppThemeMode.DARK.name,
    val hasCompletedOnboarding: Boolean = false,
    val hidePortfolioBalance: Boolean = false,
    val appLockEnabled: Boolean = false,
    val backgroundAlertsEnabled: Boolean = true,
    val backgroundAlertsMarketHoursOnly: Boolean = true,
    val autoMorningReportEnabled: Boolean = true,
    val autoClosingReportEnabled: Boolean = true,
    val dividendExDateReminderEnabled: Boolean = true,
    val widgetDisplayMode: String = WidgetDisplayMode.COMBINED.name,
    val widgetPinnedTickers: String = "",
    val widgetHideAmounts: Boolean = false
) {
    companion object {
        fun fromUserSettings(settings: UserSettings): BackupAppSettings = BackupAppSettings(
            dataSourceMode = settings.dataSourceMode.name,
            experienceMode = settings.experienceMode.name,
            baseUrl = settings.baseUrl,
            apiKey = "",
            backupBaseUrl = settings.backupBaseUrl,
            defaultCapitalIdr = settings.defaultCapitalIdr,
            freeBalanceIdr = settings.freeBalanceIdr,
            defaultRiskPct = settings.defaultRiskPct,
            syariahOnlyDefault = settings.syariahOnlyDefault,
            tradingProfile = settings.tradingProfile.name,
            themeMode = settings.themeMode.name,
            hasCompletedOnboarding = settings.hasCompletedOnboarding,
            hidePortfolioBalance = settings.hidePortfolioBalance,
            appLockEnabled = settings.appLockEnabled,
            backgroundAlertsEnabled = settings.backgroundAlertsEnabled,
            backgroundAlertsMarketHoursOnly = settings.backgroundAlertsMarketHoursOnly,
            autoMorningReportEnabled = settings.autoMorningReportEnabled,
            autoClosingReportEnabled = settings.autoClosingReportEnabled,
            dividendExDateReminderEnabled = settings.dividendExDateReminderEnabled,
            widgetDisplayMode = settings.widgetDisplayMode.name,
            widgetPinnedTickers = settings.widgetPinnedTickers,
            widgetHideAmounts = settings.widgetHideAmounts
        )
    }
}

@JsonClass(generateAdapter = true)
data class SahamBotBackupPayload(
    val schemaVersion: Int = 3,
    val exportedAtWib: String,
    val watchlist: List<BackupWatchlistItem> = emptyList(),
    val portfolioPositions: List<BackupPortfolioItem> = emptyList(),
    val realizedTrades: List<BackupRealizedTradeItem> = emptyList(),
    val dividends: List<BackupDividendItem> = emptyList(),
    val priceAlerts: List<BackupPriceAlertItem> = emptyList(),
    val syariahOverrides: List<BackupSyariahOverrideItem> = emptyList(),
    val settings: BackupAppSettings? = null
)

@JsonClass(generateAdapter = true)
data class BackupWatchlistItem(
    val ticker: String,
    val name: String,
    val isSyariah: Boolean,
    val lastPrice: Double? = null,
    val changePercent: Double? = null,
    val verdict: String? = null,
    val powerScore: Int? = null,
    val asOf: String? = null,
    val addedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class BackupPortfolioItem(
    val ticker: String,
    val name: String,
    val isSyariah: Boolean,
    val status: String,
    val orderValidity: String,
    val lots: Int,
    val entryPrice: Double,
    val stopLoss: Double,
    val takeProfit1: Double,
    val orderDateWib: String,
    val lastPrice: Double? = null,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class BackupRealizedTradeItem(
    val ticker: String,
    val name: String,
    val isSyariah: Boolean,
    val lots: Int,
    val entryPrice: Double,
    val exitPrice: Double,
    val buyCostIdr: Double,
    val sellProceedsNetIdr: Double,
    val realizedPnlIdr: Double,
    val realizedPnlPct: Double,
    val buyDateWib: String,
    val sellDateWib: String,
    val notes: String = "",
    val closedAt: Long = System.currentTimeMillis(),
    val signalPrice: Double? = null,
    val slippagePct: Double? = null,
    val maePct: Double? = null,
    val mfePct: Double? = null,
    val rMultiple: Double? = null,
    val alphaVsIhsgPct: Double? = null,
    val initialStopLoss: Double? = null,
    val thesisSummary: String = ""
)

@JsonClass(generateAdapter = true)
data class BackupDividendItem(
    val ticker: String,
    val name: String,
    val lots: Int,
    val dividendPerShare: Double,
    val grossAmountIdr: Double,
    val taxPct: Double = 0.0,
    val netAmountIdr: Double,
    val payDateWib: String,
    val notes: String = "",
    val recordedAt: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class BackupPriceAlertItem(
    val ticker: String,
    val stockName: String,
    val condition: String,
    val targetPrice: Double,
    val isActive: Boolean = true,
    val triggeredAt: Long? = null,
    val triggeredPrice: Double? = null,
    val notes: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val alertType: String = "PRICE_TARGET",
    val lastKnownState: String = ""
)

@JsonClass(generateAdapter = true)
data class BackupSyariahOverrideItem(
    val ticker: String,
    val isSyariah: Boolean,
    val desPeriod: String = "DES OJK Kustom",
    val notes: String = "",
    val updatedAt: Long = System.currentTimeMillis()
)

data class BackupRestoreSummary(
    val watchlistCount: Int,
    val positionsCount: Int,
    val realizedCount: Int,
    val alertsCount: Int,
    val dividendsCount: Int = 0,
    val syariahOverridesCount: Int = 0,
    val settingsRestored: Boolean = false
)

object LocalBackupManager {
    internal const val MAX_BACKUP_FILE_BYTES: Int = 10 * 1024 * 1024 // 10 MB

    private val adapter = DynamicServerClient.moshi.adapter(SahamBotBackupPayload::class.java).indent("  ")

    fun buildJsonBackup(
        watchlist: List<WatchlistEntity>,
        positions: List<PortfolioPositionEntity>,
        realizedTrades: List<RealizedTradeEntity>,
        alerts: List<PriceAlertEntity>,
        dividends: List<DividendEntity> = emptyList(),
        syariahOverrides: List<SyariahOverrideEntity> = emptyList(),
        settings: BackupAppSettings? = null
    ): String {
        val payload = SahamBotBackupPayload(
            schemaVersion = 3,
            exportedAtWib = currentWibStamp(),
            watchlist = watchlist.map {
                BackupWatchlistItem(
                    ticker = it.ticker,
                    name = it.name,
                    isSyariah = it.isSyariah,
                    lastPrice = it.lastPrice,
                    changePercent = it.changePercent,
                    verdict = it.verdict,
                    powerScore = it.powerScore,
                    asOf = it.asOf,
                    addedAt = it.addedAt
                )
            },
            portfolioPositions = positions.map {
                BackupPortfolioItem(
                    ticker = it.ticker,
                    name = it.name,
                    isSyariah = it.isSyariah,
                    status = it.status,
                    orderValidity = it.orderValidity,
                    lots = it.lots,
                    entryPrice = it.entryPrice,
                    stopLoss = it.stopLoss,
                    takeProfit1 = it.takeProfit1,
                    orderDateWib = it.orderDateWib,
                    lastPrice = it.lastPrice,
                    notes = it.notes,
                    createdAt = it.createdAt
                )
            },
            realizedTrades = realizedTrades.map {
                BackupRealizedTradeItem(
                    ticker = it.ticker,
                    name = it.name,
                    isSyariah = it.isSyariah,
                    lots = it.lots,
                    entryPrice = it.entryPrice,
                    exitPrice = it.exitPrice,
                    buyCostIdr = it.buyCostIdr,
                    sellProceedsNetIdr = it.sellProceedsNetIdr,
                    realizedPnlIdr = it.realizedPnlIdr,
                    realizedPnlPct = it.realizedPnlPct,
                    buyDateWib = it.buyDateWib,
                    sellDateWib = it.sellDateWib,
                    notes = it.notes,
                    closedAt = it.closedAt,
                    signalPrice = it.signalPrice,
                    slippagePct = it.slippagePct,
                    maePct = it.maePct,
                    mfePct = it.mfePct,
                    rMultiple = it.rMultiple,
                    alphaVsIhsgPct = it.alphaVsIhsgPct,
                    initialStopLoss = it.initialStopLoss,
                    thesisSummary = it.thesisSummary
                )
            },
            dividends = dividends.map {
                BackupDividendItem(
                    ticker = it.ticker,
                    name = it.name,
                    lots = it.lots,
                    dividendPerShare = it.dividendPerShare,
                    grossAmountIdr = it.grossAmountIdr,
                    taxPct = it.taxPct,
                    netAmountIdr = it.netAmountIdr,
                    payDateWib = it.payDateWib,
                    notes = it.notes,
                    recordedAt = it.recordedAt
                )
            },
            priceAlerts = alerts.map {
                BackupPriceAlertItem(
                    ticker = it.ticker,
                    stockName = it.stockName,
                    condition = it.condition,
                    targetPrice = it.targetPrice,
                    isActive = it.isActive,
                    triggeredAt = it.triggeredAt,
                    triggeredPrice = it.triggeredPrice,
                    notes = it.notes,
                    createdAt = it.createdAt,
                    alertType = it.alertType,
                    lastKnownState = it.lastKnownState
                )
            },
            syariahOverrides = syariahOverrides.map {
                BackupSyariahOverrideItem(
                    ticker = it.ticker,
                    isSyariah = it.isSyariah,
                    desPeriod = it.desPeriod,
                    notes = it.notes,
                    updatedAt = it.updatedAt
                )
            },
            settings = settings?.copy(apiKey = "")
        )
        return adapter.toJson(payload)
    }

    fun parseJsonBackup(rawJson: String): SahamBotBackupPayload {
        return adapter.fromJson(rawJson)
            ?: throw IllegalArgumentException("Format file backup JSON tidak dikenali.")
    }

    fun buildPortfolioCsv(
        positions: List<PortfolioPositionEntity>,
        realizedTrades: List<RealizedTradeEntity>,
        dividends: List<DividendEntity> = emptyList()
    ): String {
        val sb = StringBuilder()
        sb.appendLine("Tipe,Ticker,Status,Lot,Harga Beli/DPS,Harga Jual/Terakhir,Stop Loss,TP1,P&L/Dividen Bersih (IDR),P&L/Pajak (%),Tanggal Beli,Tanggal Jual/Bayar,Catatan")
        positions.forEach { p ->
            sb.appendLine(
                listOf(
                    "POSISI",
                    csvCell(p.ticker),
                    csvCell(p.status),
                    p.lots.toString(),
                    p.entryPrice.toInt().toString(),
                    (p.lastPrice ?: p.entryPrice).toInt().toString(),
                    p.stopLoss.toInt().toString(),
                    p.takeProfit1.toInt().toString(),
                    "",
                    "",
                    csvCell(p.orderDateWib),
                    "",
                    csvCell(p.notes)
                ).joinToString(",")
            )
        }
        realizedTrades.forEach { t ->
            sb.appendLine(
                listOf(
                    "REALISASI",
                    csvCell(t.ticker),
                    "CLOSED",
                    t.lots.toString(),
                    t.entryPrice.toInt().toString(),
                    t.exitPrice.toInt().toString(),
                    "",
                    "",
                    t.realizedPnlIdr.toLong().toString(),
                    String.format(Locale.US, "%.2f", t.realizedPnlPct),
                    csvCell(t.buyDateWib),
                    csvCell(t.sellDateWib),
                    csvCell(t.notes)
                ).joinToString(",")
            )
        }
        dividends.forEach { d ->
            sb.appendLine(
                listOf(
                    "DIVIDEN",
                    csvCell(d.ticker),
                    "PAID",
                    d.lots.toString(),
                    String.format(Locale.US, "%.2f", d.dividendPerShare),
                    "",
                    "",
                    "",
                    d.netAmountIdr.toLong().toString(),
                    String.format(Locale.US, "%.2f", d.taxPct),
                    "",
                    csvCell(d.payDateWib),
                    csvCell(d.notes)
                ).joinToString(",")
            )
        }
        return sb.toString()
    }

    suspend fun writeTextToUri(context: Context, uri: Uri, content: String): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openOutputStream(uri, "wt")?.use { stream ->
                    OutputStreamWriter(stream, Charsets.UTF_8).use { writer ->
                        writer.write(content)
                        writer.flush()
                    }
                } ?: error("Tidak dapat membuka lokasi file tujuan.")
            }
        }

    suspend fun readTextFromUri(context: Context, uri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    readBoundedUtf8Text(stream, MAX_BACKUP_FILE_BYTES)
                } ?: error("Tidak dapat membaca file backup.")
            }
        }

    internal fun readBoundedUtf8Text(
        stream: InputStream,
        maxBytes: Int = MAX_BACKUP_FILE_BYTES
    ): String {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var totalBytes = 0
        while (true) {
            val read = stream.read(buffer)
            if (read == -1) break
            totalBytes += read
            if (totalBytes > maxBytes) {
                val maxMb = (maxBytes / (1024 * 1024)).coerceAtLeast(1)
                throw IllegalArgumentException(
                    "Ukuran file backup melebihi batas maksimum $maxMb MB."
                )
            }
            output.write(buffer, 0, read)
        }
        return String(output.toByteArray(), Charsets.UTF_8)
    }

    internal fun csvCell(raw: String): String {
        val trimmedFirst = raw.trimStart().firstOrNull()
        val needsNeutralize = raw.isNotEmpty() && (
            raw[0] in charArrayOf('=', '+', '-', '@', '\t', '\r') ||
                (trimmedFirst != null && trimmedFirst in charArrayOf('=', '+', '-', '@'))
            )
        val safe = if (needsNeutralize) "'$raw" else raw
        val clean = safe.replace("\"", "\"\"")
        return if (clean.contains(",") || clean.contains("\"") || clean.contains("\n") || clean.contains("\r")) {
            "\"$clean\""
        } else {
            clean
        }
    }

    private fun currentWibStamp(): String {
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm 'WIB'", Locale.US)
        sdf.timeZone = TimeZone.getTimeZone("Asia/Jakarta")
        return sdf.format(Date())
    }
}
