package com.example.data.repository

import android.content.Context
import androidx.room.withTransaction
import com.example.data.local.AlertStatusLogEntity
import com.example.data.local.PortfolioDao
import com.example.data.local.PortfolioPositionEntity
import com.example.data.local.PriceAlertDao
import com.example.data.local.PriceAlertEntity
import com.example.data.local.SahamBotDatabase
import com.example.data.local.WatchlistDao
import com.example.data.remote.YahooFinanceClient
import com.example.domain.BeiPricing
import com.example.domain.IdxMarketHours
import com.example.domain.NineTypeAlertEvaluator
import com.example.notifications.PriceAlertNotifier
import com.example.widget.SahamBotWidgetProvider
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Internal evaluator coordinating live Yahoo Finance quote fetching for active alerts,
 * matched portfolio positions, and watchlist items; SL/TP & exit-binding breach evaluation;
 * and single suspending home-screen widget refresh.
 */
internal class PortfolioAlertEvaluator(
    private val context: Context,
    private val watchlistDao: WatchlistDao,
    private val portfolioDao: PortfolioDao,
    private val priceAlertDao: PriceAlertDao,
    private val database: SahamBotDatabase,
    private val isNetworkAvailable: () -> Boolean,
    private val onAlertsTriggered: (List<PriceAlertEntity>) -> Unit
) {
    private val alertEvaluationMutex = Mutex()

    companion object {
        private const val PREFS_EXIT_BINDING_DEDUP = "sahambot_exit_binding_dedup"
    }

    private inline fun <T> runSuspendCatching(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Result.failure(t)
        }

    fun clearExitBindingDedupPrefs(positionId: Long) {
        runCatching {
            context.applicationContext.getSharedPreferences(
                PREFS_EXIT_BINDING_DEDUP,
                Context.MODE_PRIVATE
            ).edit()
                .remove("partial_$positionId")
                .remove("day5_$positionId")
                .apply()
        }
    }

    suspend fun evaluatePriceAlertsWithSnapshots(priceMap: Map<String, Double>): List<PriceAlertEntity> =
        alertEvaluationMutex.withLock {
            if (priceMap.isEmpty()) return@withLock emptyList()
            val activeAlerts = priceAlertDao.getActiveAlerts()
            if (activeAlerts.isEmpty()) return@withLock emptyList()

            val now = System.currentTimeMillis()
            val triggered = mutableListOf<PriceAlertEntity>()

            activeAlerts.forEach { alert ->
                val cleanTicker = alert.ticker.uppercase(Locale.US).trim().removeSuffix(".JK")
                val currentPrice = priceMap[cleanTicker] ?: return@forEach
                if (!currentPrice.isFinite() || currentPrice <= 0.0) return@forEach

                val isHit = when (alert.condition.uppercase(Locale.US)) {
                    "BELOW" -> currentPrice <= alert.targetPrice
                    else -> currentPrice >= alert.targetPrice
                }
                if (isHit) {
                    priceAlertDao.markTriggered(
                        id = alert.id,
                        triggeredAt = now,
                        triggeredPrice = currentPrice
                    )
                    val updated = alert.copy(
                        isActive = false,
                        triggeredAt = now,
                        triggeredPrice = currentPrice
                    )
                    triggered.add(updated)
                    PriceAlertNotifier.notifyAlertTriggered(
                        context = context,
                        alert = updated,
                        currentPrice = currentPrice
                    )
                }
            }

            if (triggered.isNotEmpty()) {
                onAlertsTriggered(triggered)
            }
            triggered
        }

    suspend fun checkAllActivePriceAlertsNow(): Result<PriceAlertCheckSummary> = withContext(Dispatchers.IO) {
        val activeAlerts = priceAlertDao.getActiveAlerts()
        val matchedPositions = runSuspendCatching {
            portfolioDao.getAllOnce().filter { it.status.equals("MATCHED", ignoreCase = true) }
        }.getOrDefault(emptyList())
        val watchlistItems = runSuspendCatching {
            watchlistDao.getAllOnce()
        }.getOrDefault(emptyList())
        if (activeAlerts.isEmpty() && matchedPositions.isEmpty() && watchlistItems.isEmpty()) {
            return@withContext Result.success(
                PriceAlertCheckSummary(
                    checkedTickers = 0,
                    triggeredAlerts = emptyList()
                )
            )
        }
        if (!isNetworkAvailable()) {
            return@withContext Result.failure(
                IllegalStateException("Perangkat offline — tidak dapat memeriksa harga alert secara live.")
            )
        }

        val distinctTickers = (
            activeAlerts.map { it.ticker.uppercase().trim().removeSuffix(".JK") } +
                matchedPositions.map { it.ticker.uppercase().trim().removeSuffix(".JK") } +
                watchlistItems.map { it.ticker.uppercase().trim().removeSuffix(".JK") }
            ).filter { it.isNotBlank() }.distinct()
        try {
            val priceMap = fetchAndPersistLivePrices(distinctTickers)
            if (distinctTickers.isNotEmpty() && priceMap.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("Gagal mengambil seluruh harga live dari Yahoo Finance untuk ${distinctTickers.size} emiten.")
                )
            }
            val triggered = evaluatePriceAlertsWithSnapshots(priceMap)
            runSuspendCatching { evaluatePortfolioSlTpAlerts(matchedPositions, priceMap) }
            runSuspendCatching { evaluatePortfolioExitBindingAlerts(matchedPositions, priceMap) }
            if (priceMap.isNotEmpty()) {
                SahamBotWidgetProvider.updateAllWidgetsSuspending(context)
            }
            Result.success(
                PriceAlertCheckSummary(
                    checkedTickers = priceMap.size,
                    triggeredAlerts = triggered
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Result.failure(
                IllegalStateException(e.message ?: "Gagal memeriksa alert harga dari Yahoo Finance.", e)
            )
        }
    }

    private suspend fun fetchAndPersistLivePrices(distinctTickers: List<String>): Map<String, Double> {
        val priceMap = mutableMapOf<String, Double>()
        val pendingUpdates = mutableListOf<Triple<String, Double, Double?>>()
        // Fast batch spark quote call first, then fallback to per-ticker real-time quote for any missing ticker
        val sparkQuotes = runSuspendCatching {
            YahooFinanceClient.fetchBatchSparkQuotes(distinctTickers)
        }.getOrDefault(emptyMap())
        sparkQuotes.forEach { (ticker, quote) ->
            if (quote.lastPrice.isFinite() && quote.lastPrice > 0.0) {
                priceMap[ticker] = quote.lastPrice
                pendingUpdates.add(Triple(ticker, quote.lastPrice, quote.changePercent))
            }
        }

        val missingTickers = distinctTickers.filter { !priceMap.containsKey(it) }
        if (missingTickers.isNotEmpty()) {
            val semaphore = Semaphore(4)
            coroutineScope {
                missingTickers.map { ticker ->
                    async(Dispatchers.IO) {
                        semaphore.withPermit {
                            val symbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
                            val quote = runSuspendCatching { YahooFinanceClient.fetchRealTimeTicker(symbol) }.getOrNull()
                            val price = quote?.lastPrice
                            if (price != null && price.isFinite() && price > 0.0) {
                                Triple(ticker, price, quote.changePercent)
                            } else {
                                null
                            }
                        }
                    }
                }.awaitAll().filterNotNull().forEach { (ticker, price, changePct) ->
                    priceMap[ticker] = price
                    pendingUpdates.add(Triple(ticker, price, changePct))
                }
            }
        }

        if (pendingUpdates.isNotEmpty()) {
            database.withTransaction {
                pendingUpdates.forEach { (ticker, price, changePct) ->
                    portfolioDao.updateTickerPrice(ticker, price)
                    watchlistDao.updateLastPrice(ticker, price, changePct)
                }
            }
        }
        return priceMap
    }

    private suspend fun evaluatePortfolioSlTpAlerts(
        matchedPositions: List<PortfolioPositionEntity>,
        priceMap: Map<String, Double>
    ) {
        val activePositions = matchedPositions.filter { it.lots > 0 }
        if (activePositions.isEmpty()) return
        val statusLogDao = database.alertStatusLogDao()
        activePositions.forEach { pos ->
            val cleanTicker = NineTypeAlertEvaluator.normalizeTicker(pos.ticker)
            val currentPrice = priceMap[cleanTicker] ?: pos.lastPrice ?: pos.entryPrice
            val signal = NineTypeAlertEvaluator.evaluateSlTpBreach(
                ticker = pos.ticker,
                currentPrice = currentPrice,
                stopLoss = pos.stopLoss,
                takeProfit1 = pos.takeProfit1,
                positionId = pos.id
            )
            val existing = runSuspendCatching { statusLogDao.getByKey(signal.statusKey) }.getOrNull()
            val previousState = existing?.lastKnownState
            if (NineTypeAlertEvaluator.shouldPersistState(previousState, signal)) {
                statusLogDao.upsert(
                    AlertStatusLogEntity(
                        statusKey = signal.statusKey,
                        alertType = signal.alertType.code,
                        ticker = signal.ticker,
                        lastKnownState = signal.state,
                        lastMessage = signal.body
                    )
                )
            }
            if (NineTypeAlertEvaluator.shouldNotify(previousState, signal)) {
                PriceAlertNotifier.notifyStatusChangeAlert(
                    context = context,
                    notificationId = 80_000 + (signal.statusKey.hashCode() and 0x0FFF),
                    title = signal.title,
                    body = signal.body,
                    ticker = signal.ticker,
                    targetTab = PriceAlertNotifier.TARGET_TAB_PORTFOLIO
                )
            }
        }
    }

    private fun evaluatePortfolioExitBindingAlerts(
        matchedPositions: List<PortfolioPositionEntity>,
        priceMap: Map<String, Double>
    ) {
        val activePositions = matchedPositions.filter { it.lots > 0 }
        if (activePositions.isEmpty()) return
        val prefs = context.applicationContext.getSharedPreferences(
            PREFS_EXIT_BINDING_DEDUP,
            Context.MODE_PRIVATE
        )
        val todayWib = IdxMarketHours.formatDateWib()

        activePositions.forEach { pos ->
            val ticker = pos.ticker.uppercase(Locale.US).trim().removeSuffix(".JK")
            val livePrice = priceMap[ticker] ?: pos.lastPrice ?: return@forEach
            if (!livePrice.isFinite() || livePrice <= 0.0 || !pos.entryPrice.isFinite() || pos.entryPrice <= 0.0) {
                return@forEach
            }
            val safeIdOffset = ((pos.id and 0x7FFF_FFFFL) % 1_000L).toInt()

            // Trigger 1: Exit Parsial 50% (requires >= 2 lots in BEI; ignore invalid 0 < TP1 <= entryPrice)
            val hasInvalidTp1 = pos.takeProfit1.isFinite() && pos.takeProfit1 > 0.0 && pos.takeProfit1 <= pos.entryPrice
            if (pos.lots >= 2 && !hasInvalidTp1) {
                val validTp1 = pos.takeProfit1.takeIf { it.isFinite() && it > pos.entryPrice }
                val rawPartialTarget = if (validTp1 != null) {
                    minOf(validTp1, pos.entryPrice * 1.04)
                } else {
                    pos.entryPrice * 1.04
                }
                val partialTarget = BeiPricing.roundToBeiFraction(rawPartialTarget)
                if (partialTarget > pos.entryPrice && livePrice >= partialTarget) {
                    val key = "partial_${pos.id}"
                    if (!prefs.getBoolean(key, false)) {
                        PriceAlertNotifier.notifyStatusChangeAlert(
                            context = context,
                            notificationId = 71_000 + safeIdOffset,
                            title = "Exit Parsial 50% — $ticker",
                            body = "Harga ${BeiPricing.formatPriceIdr(livePrice)} menyentuh target Segmen 1 (${BeiPricing.formatPriceIdr(partialTarget)}). Realisasikan 50%, sisanya trail Chandelier.",
                            ticker = ticker
                        )
                        prefs.edit().putBoolean(key, true).apply()
                    }
                }
            }

            // Trigger 2: Evaluasi Hari ke-5 (signal decay checkpoint using BEI/XIDX trading days incl. holidays)
            val startDateWib = pos.orderDateWib.trim().take(10).takeIf {
                it.length == 10 && IdxMarketHours.parseDateWibMillis(it) != null
            } ?: IdxMarketHours.formatDateWib(pos.createdAt)
            val heldTradingDays = IdxMarketHours.tradingDaysBetween(startDateWib, todayWib).toLong()
            if (heldTradingDays >= 5L) {
                val key = "day5_${pos.id}"
                if (!prefs.getBoolean(key, false)) {
                    PriceAlertNotifier.notifyStatusChangeAlert(
                        context = context,
                        notificationId = 72_000 + safeIdOffset,
                        title = "Evaluasi Hari ke-$heldTradingDays — $ticker",
                        body = "Sinyal swing mulai meluruh setelah hari bursa ke-5. Cek trailing stop Chandelier atau kunci profit di Portofolio.",
                        ticker = ticker
                    )
                    prefs.edit().putBoolean(key, true).apply()
                }
            }
        }
    }
}
