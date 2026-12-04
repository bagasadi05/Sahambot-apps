package com.example.workers

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.SahamBotApplication
import com.example.data.local.AlertStatusLogEntity
import com.example.data.local.UserSettings
import com.example.data.remote.RegimeResponse
import com.example.data.remote.YahooFinanceClient
import com.example.data.remote.YahooFinanceMapper
import com.example.data.repository.RepoResult
import com.example.domain.EvaluatedAlertSignal
import com.example.domain.IdxMarketHours
import com.example.domain.NineTypeAlertEvaluator
import com.example.domain.RawBar
import com.example.notifications.PriceAlertNotifier
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Penjadwalan Otomatis Patuh Kebijakan Google Play (tanpa USE_EXACT_ALARM / foreground service):
 * 1. Laporan Otomatis Pagi 08:30 WIB (melewati akhir pekan & hari libur resmi BEI/XIDX)
 * 2. Laporan Penutupan 16:15 WIB (melewati akhir pekan & hari libur resmi BEI/XIDX)
 * 3. Pengingat Ex-Date Dividen H-3 & H-1 + Evaluasi Perubahan Status 9 Jenis Alert
 */
class ScheduledMarketAutomationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    private inline fun <T> runSuspendCatching(block: () -> T): kotlin.Result<T> =
        try {
            kotlin.Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            kotlin.Result.failure(t)
        }

    override suspend fun doWork(): Result {
        val reportType = inputData.getString(KEY_REPORT_TYPE) ?: TYPE_MORNING_0830
        val app = applicationContext as? SahamBotApplication ?: return Result.success()
        val settings = runSuspendCatching { app.settingsDataStore.settingsFlow.first() }.getOrNull()

        var willRetry = false
        try {
            when (reportType) {
                TYPE_MORNING_0830 -> {
                    if (settings?.autoMorningReportEnabled != false && IdxMarketHours.isTradingDayWib()) {
                        runMorningBriefing(app)
                    }
                }
                TYPE_CLOSING_1615 -> {
                    if (settings?.autoClosingReportEnabled != false && IdxMarketHours.isTradingDayWib()) {
                        runClosingBriefing(app)
                    }
                }
                TYPE_DIVIDEND_CHECK -> {
                    if (settings?.dividendExDateReminderEnabled != false) {
                        runDividendReminderCheck(app)
                    }
                }
                TYPE_MONITORING_9TYPE -> {
                    val forceRun = inputData.getBoolean(KEY_FORCE_RUN, false)
                    val allowedByMarketHours = forceRun ||
                        settings?.backgroundAlertsMarketHoursOnly == false ||
                        IdxMarketHours.isAlertMonitoringWindowWib()
                    if (forceRun || (settings?.backgroundAlertsEnabled != false && allowedByMarketHours)) {
                        runNineTypeAlertSweep(app)
                    }
                }
            }
        } catch (e: CancellationException) {
            // Never reschedule when cancelled (e.g., user disabled the feature in Settings).
            throw e
        } catch (_: Exception) {
            if (runAttemptCount < 2) {
                willRetry = true
            }
        }

        if (willRetry) {
            return Result.retry()
        }

        // Re-read fresh settings so a toggle disabled mid-run is never resurrected.
        // Use APPEND_OR_REPLACE so enqueueing the next delayed run never cancels the currently running worker.
        val freshSettings = runSuspendCatching { app.settingsDataStore.settingsFlow.first() }.getOrNull()
        runSuspendCatching {
            when (reportType) {
                TYPE_MORNING_0830 -> {
                    if (freshSettings?.autoMorningReportEnabled == true) {
                        MarketAutomationScheduler.scheduleMorningReport(
                            context = applicationContext,
                            policy = ExistingWorkPolicy.APPEND_OR_REPLACE
                        )
                    }
                }
                TYPE_CLOSING_1615 -> {
                    if (freshSettings?.autoClosingReportEnabled == true) {
                        MarketAutomationScheduler.scheduleClosingReport(
                            context = applicationContext,
                            policy = ExistingWorkPolicy.APPEND_OR_REPLACE
                        )
                    }
                }
                TYPE_DIVIDEND_CHECK -> {
                    if (freshSettings?.dividendExDateReminderEnabled == true) {
                        MarketAutomationScheduler.scheduleDividendReminder(
                            context = applicationContext,
                            policy = ExistingWorkPolicy.APPEND_OR_REPLACE
                        )
                    }
                }
            }
        }
        return Result.success()
    }

    private suspend fun runMorningBriefing(app: SahamBotApplication) {
        val regime = runSuspendCatching { (app.repository.fetchRegime(forceRefresh = true) as? RepoResult.Success)?.data }.getOrNull()
        val macroNews = runSuspendCatching { app.sevenLayerCoordinator.fetchMacroNewsSummary(forceRefresh = true) }.getOrNull()

        val regimeLabel = regime?.label ?: "Netral"
        val isDefensive = regime?.status?.equals("DEFENSIVE", ignoreCase = true) == true
        val riskRule = if (isDefensive) "Risiko 0,5% • Alokasi maks 45%" else "Risiko 1,0% • Alokasi maks 90%"
        val newsLabel = macroNews?.overallLabel?.labelId ?: "NETRAL"

        PriceAlertNotifier.notifyScheduledReport(
            context = applicationContext,
            notificationId = 90_830,
            title = "Laporan Pagi BEI 08:30 WIB • Rezim $regimeLabel",
            body = "$riskRule • Sentimen Makro: $newsLabel. Buka tab Pasar & Screener untuk cek kandidat Q5 hari ini.",
            targetTab = PriceAlertNotifier.TARGET_TAB_MARKET
        )

        val regimeSignal = NineTypeAlertEvaluator.evaluateRegimeShift(
            regimeStatus = regime?.status,
            regimeLabel = regime?.label,
            ihsgClose = regime?.close
        )
        processEvaluatedSignal(app, regimeSignal)
    }

    private suspend fun runClosingBriefing(app: SahamBotApplication) {
        val regime = runSuspendCatching { (app.repository.fetchRegime(forceRefresh = true) as? RepoResult.Success)?.data }.getOrNull()

        runSuspendCatching { app.sevenLayerCoordinator.evaluateAndBuildLiveScorecard() }

        val sweep = runNineTypeAlertSweep(app, preloadedRegime = regime)

        val ihsgStr = regime?.close?.let { String.format(Locale.US, "%.0f", it) } ?: "-"
        val alertNote = if (sweep.notifiedCount > 0) " • ${sweep.notifiedCount} alert baru" else ""
        val summaryText = "IHSG $ihsgStr (${regime?.label ?: "-"}) • ${sweep.activePositionCount} posisi aktif dipantau$alertNote. Cek tab Portofolio & Scorecard Live."

        PriceAlertNotifier.notifyScheduledReport(
            context = applicationContext,
            notificationId = 91_615,
            title = "Laporan Penutupan BEI 16:15 WIB",
            body = summaryText,
            targetTab = PriceAlertNotifier.TARGET_TAB_RESEARCH
        )
    }

    /**
     * Evaluates all 9 alert types with `alert_status_log` state-change deduplication:
     * 1. PRICE_TARGET (active price alerts)
     * 2. SL_TP_BREACH (active portfolio positions)
     * 3. VERDICT_CHANGE (watchlist verdicts)
     * 4. VCP_BREAKOUT (watchlist OHLCV)
     * 5. RSI_DIVERGENCE (watchlist OHLCV)
     * 6. MA_CROSS (watchlist OHLCV)
     * 7. REGIME_SHIFT (IHSG regime)
     * 8. CORPORATE_ACTION_NEWS (watchlist & portfolio news)
     * 9. DIVIDEND_EX_DATE (H-3 / H-1 via IdxMarketHours.tradingDaysBetween)
     */
    private suspend fun runNineTypeAlertSweep(
        app: SahamBotApplication,
        preloadedRegime: RegimeResponse? = null
    ): NineTypeSweepSummary {
        var notifiedCount = 0
        val db = app.database

        val activeAlerts = runSuspendCatching { db.priceAlertDao().getActiveAlerts() }.getOrDefault(emptyList())
        val positions = runSuspendCatching { db.portfolioDao().getAllOnce() }.getOrDefault(emptyList())
        val activePositions = positions.filter { it.status == "MATCHED" && it.lots > 0 }
        val watchlist = runSuspendCatching { db.watchlistDao().getAllOnce() }.getOrDefault(emptyList())
        val dividends = runSuspendCatching { db.dividendDao().getAllOnce() }.getOrDefault(emptyList())
        val regime = preloadedRegime
            ?: runSuspendCatching { (app.repository.fetchRegime(forceRefresh = false) as? RepoResult.Success)?.data }.getOrNull()

        // Fetch fresh batch spark prices for active alerts + portfolio positions
        val quoteTickers = (activeAlerts.map { it.ticker } + activePositions.map { it.ticker })
            .map { NineTypeAlertEvaluator.normalizeTicker(it) }
            .filter { it.isNotBlank() }
            .distinct()
        val sparkQuotes = if (quoteTickers.isNotEmpty()) {
            runSuspendCatching { YahooFinanceClient.fetchBatchSparkQuotes(quoteTickers) }.getOrDefault(emptyMap())
        } else {
            emptyMap()
        }
        val watchlistPrices = watchlist
            .mapNotNull { w -> w.lastPrice?.let { NineTypeAlertEvaluator.normalizeTicker(w.ticker) to it } }
            .toMap()

        // (1) PRICE_TARGET
        val nowMs = System.currentTimeMillis()
        activeAlerts.forEach { alert ->
            val clean = NineTypeAlertEvaluator.normalizeTicker(alert.ticker)
            val currentPrice = sparkQuotes[clean]?.lastPrice ?: watchlistPrices[clean] ?: return@forEach
            val signal = NineTypeAlertEvaluator.evaluatePriceTarget(
                ticker = alert.ticker,
                currentPrice = currentPrice,
                targetPrice = alert.targetPrice,
                condition = alert.condition,
                alertId = alert.id,
                notes = alert.notes
            )
            if (processEvaluatedSignal(app, signal)) {
                notifiedCount++
            }
            if (signal.isActionable) {
                runSuspendCatching {
                    db.priceAlertDao().updateLastKnownState(alert.id, signal.state)
                    db.priceAlertDao().markTriggered(alert.id, nowMs, currentPrice)
                }
            }
        }

        // (2) SL_TP_BREACH
        activePositions.forEach { pos ->
            val clean = NineTypeAlertEvaluator.normalizeTicker(pos.ticker)
            val livePrice = sparkQuotes[clean]?.lastPrice
            if (livePrice != null && livePrice.isFinite() && livePrice > 0.0) {
                runSuspendCatching { db.portfolioDao().updateTickerPrice(pos.ticker, livePrice) }
            }
            val current = livePrice ?: pos.lastPrice ?: pos.entryPrice
            val signal = NineTypeAlertEvaluator.evaluateSlTpBreach(
                ticker = pos.ticker,
                currentPrice = current,
                stopLoss = pos.stopLoss,
                takeProfit1 = pos.takeProfit1,
                positionId = pos.id
            )
            if (processEvaluatedSignal(app, signal)) {
                notifiedCount++
            }
        }

        // (3) VERDICT_CHANGE
        watchlist.forEach { item ->
            if (!item.verdict.isNullOrBlank()) {
                val signal = NineTypeAlertEvaluator.evaluateVerdictChange(
                    ticker = item.ticker,
                    verdict = item.verdict,
                    powerScore = item.powerScore
                )
                if (processEvaluatedSignal(app, signal)) {
                    notifiedCount++
                }
            }
        }

        // (4) VCP_BREAKOUT, (5) RSI_DIVERGENCE, (6) MA_CROSS on watchlist OHLCV
        val ohlcvTargets = watchlist
            .map { NineTypeAlertEvaluator.normalizeTicker(it.ticker) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(MAX_OHLCV_TICKERS_PER_RUN)

        if (ohlcvTargets.isNotEmpty()) {
            val sem = Semaphore(4)
            val ohlcvSignals = coroutineScope {
                ohlcvTargets.map { ticker ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val bars = fetchDailyBarsSafe(ticker)
                            if (bars.size >= 25) {
                                NineTypeAlertEvaluator.evaluateOhlcvSignals(ticker = ticker, bars = bars)
                            } else {
                                emptyList()
                            }
                        }
                    }
                }.awaitAll().flatten()
            }
            ohlcvSignals.forEach { signal ->
                if (processEvaluatedSignal(app, signal)) {
                    notifiedCount++
                }
            }
        }

        // (7) REGIME_SHIFT
        val regimeSignal = NineTypeAlertEvaluator.evaluateRegimeShift(
            regimeStatus = regime?.status,
            regimeLabel = regime?.label,
            ihsgClose = regime?.close
        )
        if (processEvaluatedSignal(app, regimeSignal)) {
            notifiedCount++
        }

        // (8) CORPORATE_ACTION_NEWS on watchlist & active portfolio tickers
        val newsTargets = linkedMapOf<String, String>()
        activePositions.forEach { pos ->
            val clean = NineTypeAlertEvaluator.normalizeTicker(pos.ticker)
            if (clean.isNotBlank()) newsTargets.putIfAbsent(clean, pos.name)
        }
        watchlist.forEach { item ->
            val clean = NineTypeAlertEvaluator.normalizeTicker(item.ticker)
            if (clean.isNotBlank()) newsTargets.putIfAbsent(clean, item.name)
        }
        val cappedNewsTargets = newsTargets.entries.take(MAX_NEWS_TICKERS_PER_RUN)
        if (cappedNewsTargets.isNotEmpty()) {
            val sem = Semaphore(3)
            val caSignals = coroutineScope {
                cappedNewsTargets.map { (ticker, name) ->
                    async(Dispatchers.IO) {
                        sem.withPermit {
                            val summary = runSuspendCatching {
                                app.sevenLayerCoordinator.fetchTickerNewsSummary(
                                    ticker = ticker,
                                    companyName = name.takeIf { it.isNotBlank() },
                                    forceRefresh = false
                                )
                            }.getOrNull() ?: return@withPermit null
                            NineTypeAlertEvaluator.evaluateCorporateActionNews(
                                ticker = ticker,
                                newsSummary = summary
                            )
                        }
                    }
                }.awaitAll().filterNotNull()
            }
            caSignals.forEach { signal ->
                if (processEvaluatedSignal(app, signal)) {
                    notifiedCount++
                }
            }
        }

        // (9) DIVIDEND_EX_DATE (H-3 / H-1)
        val todayWib = IdxMarketHours.formatDateWib()
        dividends.forEach { div ->
            val signal = NineTypeAlertEvaluator.evaluateDividendExDate(
                ticker = div.ticker,
                exOrPayDateWib = div.payDateWib,
                dividendPerShare = div.dividendPerShare,
                todayWib = todayWib,
                dividendId = div.id
            )
            if (processEvaluatedSignal(app, signal)) {
                notifiedCount++
            }
        }

        return NineTypeSweepSummary(
            activePositionCount = activePositions.size,
            notifiedCount = notifiedCount
        )
    }

    private suspend fun runDividendReminderCheck(app: SahamBotApplication) {
        val dividends = runSuspendCatching { app.database.dividendDao().getAllOnce() }.getOrDefault(emptyList())
        val todayWib = IdxMarketHours.formatDateWib()
        dividends.forEach { div ->
            val signal = NineTypeAlertEvaluator.evaluateDividendExDate(
                ticker = div.ticker,
                exOrPayDateWib = div.payDateWib,
                dividendPerShare = div.dividendPerShare,
                todayWib = todayWib,
                dividendId = div.id
            )
            processEvaluatedSignal(app, signal)
        }
    }

    private suspend fun fetchDailyBarsSafe(ticker: String): List<RawBar> {
        return runSuspendCatching {
            val symbol = YahooFinanceClient.toYahooIdxSymbol(ticker)
            val chart = YahooFinanceClient.fetchChartWithFailover(
                symbol = symbol,
                range = "1y",
                interval = "1d"
            )
            val candles = YahooFinanceMapper.toOhlcvCandles(chart)
            YahooFinanceMapper.toRawBars(candles)
        }.getOrDefault(emptyList())
    }

    private suspend fun processEvaluatedSignal(
        app: SahamBotApplication,
        signal: EvaluatedAlertSignal
    ): Boolean {
        val dao = app.database.alertStatusLogDao()
        val existing = runSuspendCatching { dao.getByKey(signal.statusKey) }.getOrNull()
        val previousState = existing?.lastKnownState

        if (NineTypeAlertEvaluator.shouldPersistState(previousState, signal)) {
            dao.upsert(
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
                context = applicationContext,
                notificationId = 80_000 + (signal.statusKey.hashCode() and 0x0FFF),
                title = signal.title,
                body = signal.body,
                ticker = signal.ticker
            )
            return true
        }
        return false
    }

    private data class NineTypeSweepSummary(
        val activePositionCount: Int,
        val notifiedCount: Int
    )

    companion object {
        const val KEY_REPORT_TYPE = "report_type"
        const val KEY_FORCE_RUN = "force_run"
        const val TYPE_MORNING_0830 = "MORNING_0830"
        const val TYPE_CLOSING_1615 = "CLOSING_1615"
        const val TYPE_DIVIDEND_CHECK = "DIVIDEND_CHECK"
        const val TYPE_MONITORING_9TYPE = "MONITORING_9TYPE"

        private const val MAX_OHLCV_TICKERS_PER_RUN = 15
        private const val MAX_NEWS_TICKERS_PER_RUN = 10
    }
}

object MarketAutomationScheduler {
    private const val WORK_MORNING = "sahambot_morning_report_0830"
    private const val WORK_CLOSING = "sahambot_closing_report_1615"
    private const val WORK_DIVIDEND = "sahambot_dividend_reminder_h3_h1"
    private const val WORK_MONITORING_9TYPE = "sahambot_9type_monitoring_sweep"

    fun syncAll(
        context: Context,
        settings: UserSettings,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP
    ) {
        syncAll(
            context = context,
            morningEnabled = settings.autoMorningReportEnabled,
            closingEnabled = settings.autoClosingReportEnabled,
            dividendReminderEnabled = settings.dividendExDateReminderEnabled,
            policy = policy
        )
    }

    fun syncAll(
        context: Context,
        morningEnabled: Boolean,
        closingEnabled: Boolean,
        dividendReminderEnabled: Boolean,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.KEEP
    ) {
        if (morningEnabled) scheduleMorningReport(context, policy) else cancel(context, WORK_MORNING)
        if (closingEnabled) scheduleClosingReport(context, policy) else cancel(context, WORK_CLOSING)
        if (dividendReminderEnabled) scheduleDividendReminder(context, policy) else cancel(context, WORK_DIVIDEND)
    }

    fun scheduleMorningReport(
        context: Context,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE
    ) {
        val delayMs = IdxMarketHours.nextTradingScheduleDelayMillis(8, 30)
        enqueueUnique(context, WORK_MORNING, ScheduledMarketAutomationWorker.TYPE_MORNING_0830, delayMs, policy)
    }

    fun scheduleClosingReport(
        context: Context,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE
    ) {
        val delayMs = IdxMarketHours.nextTradingScheduleDelayMillis(16, 15)
        enqueueUnique(context, WORK_CLOSING, ScheduledMarketAutomationWorker.TYPE_CLOSING_1615, delayMs, policy)
    }

    fun scheduleDividendReminder(
        context: Context,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE
    ) {
        val delayMs = IdxMarketHours.nextTradingScheduleDelayMillis(8, 15)
        enqueueUnique(context, WORK_DIVIDEND, ScheduledMarketAutomationWorker.TYPE_DIVIDEND_CHECK, delayMs, policy)
    }

    fun triggerNineTypeMonitoringNow(context: Context, forceRun: Boolean = true) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val data = Data.Builder()
            .putString(
                ScheduledMarketAutomationWorker.KEY_REPORT_TYPE,
                ScheduledMarketAutomationWorker.TYPE_MONITORING_9TYPE
            )
            .putBoolean(ScheduledMarketAutomationWorker.KEY_FORCE_RUN, forceRun)
            .build()
        val request = OneTimeWorkRequestBuilder<ScheduledMarketAutomationWorker>()
            .setConstraints(constraints)
            .setInputData(data)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(WORK_MONITORING_9TYPE, ExistingWorkPolicy.REPLACE, request)
    }

    private fun enqueueUnique(
        context: Context,
        uniqueName: String,
        type: String,
        delayMs: Long,
        policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE
    ) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val data = Data.Builder()
            .putString(ScheduledMarketAutomationWorker.KEY_REPORT_TYPE, type)
            .build()
        val request = OneTimeWorkRequestBuilder<ScheduledMarketAutomationWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(data)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork(uniqueName, policy, request)
    }

    private fun cancel(context: Context, uniqueName: String) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(uniqueName)
    }
}
