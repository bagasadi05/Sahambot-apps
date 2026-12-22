package com.example.data.repository

import android.net.Uri
import androidx.room.withTransaction
import com.example.data.backup.BackupAppSettings
import com.example.data.backup.BackupRestoreSummary
import com.example.data.backup.LocalBackupManager
import com.example.data.local.DividendEntity
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertEntity
import com.example.data.local.RealizedTradeEntity
import com.example.data.local.SyariahOverrideEntity
import com.example.data.local.WatchlistEntity
import com.example.data.remote.DynamicServerClient
import com.example.domain.BeiPricing
import com.example.widget.SahamBotWidgetProvider
import com.example.workers.MarketAutomationScheduler
import com.example.workers.PriceAlertWorkScheduler
import com.example.workers.StockbitKeepAliveScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/**
 * Local JSON backup/restore and Portfolio CSV export helpers extracted from [StockRepository].
 */
internal suspend fun StockRepository.exportBackupJsonImpl(uri: Uri): Result<BackupRestoreSummary> =
    withContext(Dispatchers.IO) {
        val watchlist = watchlistDao.getAllOnce()
        val positions = portfolioDao.getAllOnce()
        val realized = realizedTradeDao.getAllOnce()
        val dividends = dividendDao.getAllOnce()
        val alerts = priceAlertDao.getAllOnce()
        val overrides = syariahOverrideDao.getAllOnce()
        val currentSettings = BackupAppSettings.fromUserSettings(settingsDataStore.settingsFlow.first())
        val json = LocalBackupManager.buildJsonBackup(
            watchlist = watchlist,
            positions = positions,
            realizedTrades = realized,
            alerts = alerts,
            dividends = dividends,
            syariahOverrides = overrides,
            settings = currentSettings
        )
        LocalBackupManager.writeTextToUri(context, uri, json).map {
            BackupRestoreSummary(
                watchlistCount = watchlist.size,
                positionsCount = positions.size,
                realizedCount = realized.size,
                alertsCount = alerts.size,
                dividendsCount = dividends.size,
                syariahOverridesCount = overrides.size,
                settingsRestored = true
            )
        }
    }

internal suspend fun StockRepository.exportPortfolioCsvImpl(uri: Uri): Result<Int> {
    val positions = portfolioDao.getAllOnce()
    val realized = realizedTradeDao.getAllOnce()
    val dividends = dividendDao.getAllOnce()
    val csv = LocalBackupManager.buildPortfolioCsv(positions, realized, dividends)
    return LocalBackupManager.writeTextToUri(context, uri, csv).map {
        positions.size + realized.size + dividends.size
    }
}

internal suspend fun StockRepository.importBackupJsonImpl(uri: Uri): Result<BackupRestoreSummary> =
    withContext(Dispatchers.IO) {
        val readResult = LocalBackupManager.readTextFromUri(context, uri)
        val rawJson = readResult.getOrElse { return@withContext Result.failure(it) }
        runSuspendCatching {
            val payload = LocalBackupManager.parseJsonBackup(rawJson)
            val fallbackDate = BeiPricing.currentWibDateIso()

            var importedWatchlist = 0
            var importedPositions = 0
            var importedRealized = 0
            var importedAlerts = 0
            var importedDividends = 0
            var importedOverrides = 0

            database.withTransaction {
                payload.watchlist.forEach { w ->
                    val cleanTicker = w.ticker.uppercase().trim().removeSuffix(".JK")
                    if (cleanTicker.length !in 2..12) return@forEach
                    watchlistDao.upsert(
                        WatchlistEntity(
                            ticker = cleanTicker,
                            name = w.name.trim().ifBlank { cleanTicker }.take(140),
                            isSyariah = w.isSyariah,
                            lastPrice = w.lastPrice?.takeIf { it.isFinite() && it >= 0.0 },
                            changePercent = w.changePercent?.takeIf { it.isFinite() }?.coerceIn(-100.0, 1000.0),
                            verdict = w.verdict?.take(40),
                            powerScore = w.powerScore?.coerceIn(-100, 100),
                            asOf = w.asOf?.take(40),
                            addedAt = w.addedAt.coerceAtLeast(0L)
                        )
                    )
                    importedWatchlist++
                }

                val existingPosKeys = portfolioDao.getAllOnce()
                    .map { "${it.ticker}_${it.status}_${it.lots}_${it.entryPrice}_${it.createdAt}" }
                    .toHashSet()
                payload.portfolioPositions.forEach { p ->
                    val cleanTicker = p.ticker.uppercase().trim().removeSuffix(".JK")
                    if (cleanTicker.length !in 2..12 || p.lots <= 0 || !p.entryPrice.isFinite() || p.entryPrice <= 0.0) {
                        return@forEach
                    }
                    val normStatus = if (p.status.equals("OPEN", ignoreCase = true)) "OPEN" else "MATCHED"
                    val normValidity = if (p.orderValidity.equals("DAY", ignoreCase = true)) "DAY" else "GTC"
                    val safeLots = p.lots.coerceIn(1, 10_000_000)
                    val safeCreatedAt = p.createdAt.coerceAtLeast(0L)
                    val key = "${cleanTicker}_${normStatus}_${safeLots}_${p.entryPrice}_$safeCreatedAt"
                    if (existingPosKeys.add(key)) {
                        portfolioDao.insert(
                            PortfolioPositionEntity(
                                ticker = cleanTicker,
                                name = p.name.trim().ifBlank { cleanTicker }.take(140),
                                isSyariah = p.isSyariah,
                                status = normStatus,
                                orderValidity = normValidity,
                                lots = safeLots,
                                entryPrice = p.entryPrice,
                                stopLoss = p.stopLoss.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                                takeProfit1 = p.takeProfit1.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                                orderDateWib = p.orderDateWib.trim().takeIf { it.length >= 8 }?.take(24) ?: fallbackDate,
                                lastPrice = p.lastPrice?.takeIf { it.isFinite() && it >= 0.0 },
                                notes = p.notes.take(400),
                                createdAt = safeCreatedAt
                            )
                        )
                        importedPositions++
                    }
                }

                val existingRealizedKeys = realizedTradeDao.getAllOnce()
                    .map { "${it.ticker}_${it.lots}_${it.entryPrice}_${it.exitPrice}_${it.closedAt}" }
                    .toHashSet()
                payload.realizedTrades.forEach { t ->
                    val cleanTicker = t.ticker.uppercase().trim().removeSuffix(".JK")
                    if (cleanTicker.length !in 2..12 ||
                        t.lots <= 0 ||
                        !t.entryPrice.isFinite() || t.entryPrice <= 0.0 ||
                        !t.exitPrice.isFinite() || t.exitPrice <= 0.0
                    ) {
                        return@forEach
                    }
                    val safeLots = t.lots.coerceIn(1, 10_000_000)
                    val safeClosedAt = t.closedAt.coerceAtLeast(0L)
                    val key = "${cleanTicker}_${safeLots}_${t.entryPrice}_${t.exitPrice}_$safeClosedAt"
                    if (existingRealizedKeys.add(key)) {
                        realizedTradeDao.insert(
                            RealizedTradeEntity(
                                ticker = cleanTicker,
                                name = t.name.trim().ifBlank { cleanTicker }.take(140),
                                isSyariah = t.isSyariah,
                                lots = safeLots,
                                entryPrice = t.entryPrice,
                                exitPrice = t.exitPrice,
                                buyCostIdr = t.buyCostIdr.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                                sellProceedsNetIdr = t.sellProceedsNetIdr.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                                realizedPnlIdr = t.realizedPnlIdr.takeIf { it.isFinite() } ?: 0.0,
                                realizedPnlPct = t.realizedPnlPct.takeIf { it.isFinite() } ?: 0.0,
                                buyDateWib = t.buyDateWib.trim().takeIf { it.length >= 8 }?.take(24) ?: fallbackDate,
                                sellDateWib = t.sellDateWib.trim().takeIf { it.length >= 8 }?.take(24) ?: fallbackDate,
                                notes = t.notes.take(400),
                                closedAt = safeClosedAt,
                                signalPrice = t.signalPrice?.takeIf { it.isFinite() && it > 0.0 },
                                slippagePct = t.slippagePct?.takeIf { it.isFinite() },
                                maePct = t.maePct?.takeIf { it.isFinite() },
                                mfePct = t.mfePct?.takeIf { it.isFinite() },
                                rMultiple = t.rMultiple?.takeIf { it.isFinite() },
                                alphaVsIhsgPct = t.alphaVsIhsgPct?.takeIf { it.isFinite() },
                                initialStopLoss = t.initialStopLoss?.takeIf { it.isFinite() && it > 0.0 },
                                thesisSummary = t.thesisSummary.take(240)
                            )
                        )
                        importedRealized++
                    }
                }

                val existingAlertKeys = priceAlertDao.getAllOnce()
                    .map { "${it.ticker}_${it.condition}_${it.targetPrice}_${it.createdAt}" }
                    .toHashSet()
                payload.priceAlerts.forEach { a ->
                    val cleanTicker = a.ticker.uppercase().trim().removeSuffix(".JK")
                    if (cleanTicker.length !in 2..12 || !a.targetPrice.isFinite() || a.targetPrice <= 0.0) {
                        return@forEach
                    }
                    val normCondition = if (a.condition.equals("BELOW", ignoreCase = true)) "BELOW" else "ABOVE"
                    val safeCreatedAt = a.createdAt.coerceAtLeast(0L)
                    val key = "${cleanTicker}_${normCondition}_${a.targetPrice}_$safeCreatedAt"
                    if (existingAlertKeys.add(key)) {
                        priceAlertDao.insert(
                            PriceAlertEntity(
                                ticker = cleanTicker,
                                stockName = a.stockName.trim().ifBlank { cleanTicker }.take(140),
                                condition = normCondition,
                                targetPrice = a.targetPrice,
                                isActive = a.isActive,
                                triggeredAt = a.triggeredAt?.takeIf { it >= 0L },
                                triggeredPrice = a.triggeredPrice?.takeIf { it.isFinite() && it >= 0.0 },
                                notes = a.notes.take(400),
                                createdAt = safeCreatedAt,
                                alertType = a.alertType.ifBlank { "PRICE_TARGET" },
                                lastKnownState = a.lastKnownState
                            )
                        )
                        importedAlerts++
                    }
                }

                val existingDivKeys = dividendDao.getAllOnce()
                    .map { "${it.ticker}_${it.lots}_${it.dividendPerShare}_${it.payDateWib}_${it.recordedAt}" }
                    .toHashSet()
                payload.dividends.forEach { d ->
                    val cleanTicker = d.ticker.uppercase().trim().removeSuffix(".JK")
                    if (cleanTicker.length !in 2..12 ||
                        d.lots <= 0 ||
                        !d.dividendPerShare.isFinite() || d.dividendPerShare <= 0.0
                    ) {
                        return@forEach
                    }
                    val safeLots = d.lots.coerceIn(1, 10_000_000)
                    val safePayDate = d.payDateWib.trim().takeIf { it.length >= 8 }?.take(24) ?: fallbackDate
                    val safeRecordedAt = d.recordedAt.coerceAtLeast(0L)
                    val key = "${cleanTicker}_${safeLots}_${d.dividendPerShare}_${safePayDate}_$safeRecordedAt"
                    if (existingDivKeys.add(key)) {
                        dividendDao.insert(
                            DividendEntity(
                                ticker = cleanTicker,
                                name = d.name.trim().ifBlank { cleanTicker }.take(140),
                                lots = safeLots,
                                dividendPerShare = d.dividendPerShare,
                                grossAmountIdr = d.grossAmountIdr.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                                taxPct = d.taxPct.takeIf { it.isFinite() }?.coerceIn(0.0, 50.0) ?: 0.0,
                                netAmountIdr = d.netAmountIdr.takeIf { it.isFinite() }?.coerceAtLeast(0.0) ?: 0.0,
                                payDateWib = safePayDate,
                                notes = d.notes.take(400),
                                recordedAt = safeRecordedAt
                            )
                        )
                        importedDividends++
                    }
                }

                payload.syariahOverrides.forEach { o ->
                    val cleanTicker = o.ticker.uppercase().trim().removeSuffix(".JK")
                    if (cleanTicker.length !in 2..12) return@forEach
                    syariahOverrideDao.upsert(
                        SyariahOverrideEntity(
                            ticker = cleanTicker,
                            isSyariah = o.isSyariah,
                            desPeriod = o.desPeriod.trim().ifBlank { "DES OJK Kustom" }.take(60),
                            notes = o.notes.take(300),
                            updatedAt = o.updatedAt.coerceAtLeast(0L)
                        )
                    )
                    importedOverrides++
                }
            }
            if (importedOverrides > 0) {
                refreshSyariahOverridesInMemory()
                cacheDao.clearScreenerCache()
                cacheDao.clearDetailCache()
            }

            var settingsRestored = false
            payload.settings?.let { backupSettings ->
                val effectiveSettings = if (backupSettings.apiKey.isBlank()) {
                    val existingApiKey = settingsDataStore.settingsFlow.first().apiKey
                    backupSettings.copy(apiKey = existingApiKey)
                } else {
                    backupSettings
                }
                settingsDataStore.restoreSettings(effectiveSettings)
                val restoredSettings = settingsDataStore.settingsFlow.first()
                DynamicServerClient.configureFailover(
                    restoredSettings.backupBaseUrl,
                    restoredSettings.backupApiKey
                )
                runSuspendCatching {
                    PriceAlertWorkScheduler.syncSchedule(context, restoredSettings.backgroundAlertsEnabled)
                    MarketAutomationScheduler.syncAll(context, restoredSettings)
                    StockbitKeepAliveScheduler.syncSchedule(context, restoredSettings)
                }
                settingsRestored = true
            }

            SahamBotWidgetProvider.requestUpdate(context)
            BackupRestoreSummary(
                watchlistCount = importedWatchlist,
                positionsCount = importedPositions,
                realizedCount = importedRealized,
                alertsCount = importedAlerts,
                dividendsCount = importedDividends,
                syariahOverridesCount = importedOverrides,
                settingsRestored = settingsRestored
            )
        }
    }
