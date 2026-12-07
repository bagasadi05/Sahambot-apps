package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.SahamBotApplication
import com.example.data.local.WidgetDisplayMode
import com.example.data.remote.DynamicServerClient
import com.example.data.remote.RegimeResponse
import com.example.domain.BeiPricing
import com.example.domain.IdxMarketHours
import com.example.notifications.PriceAlertNotifier
import com.example.workers.PriceAlertWorkScheduler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class SahamBotWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        widgetScope.launch {
            try {
                withTimeoutOrNull(ON_UPDATE_TIMEOUT_MS) {
                    updateAllWidgetsInternal(context, appWidgetManager, appWidgetIds)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGET) {
            if (shouldThrottleRefresh(context)) return
            // Trigger immediate background fetch; StockRepository updates the widget once after fresh prices arrive.
            PriceAlertWorkScheduler.triggerImmediateCheck(context)
        }
    }

    private data class WidgetRowItem(
        val label: String,
        val primaryText: String,
        val secondaryText: String,
        val secondaryColor: Int,
        val openTicker: String? = null,
        val targetTab: String? = null
    )

    companion object {
        const val ACTION_REFRESH_WIDGET = "com.aistudio.sahambot.ACTION_REFRESH_WIDGET"
        private const val PREFS_WIDGET_THROTTLE = "sahambot_widget_throttle"
        private const val KEY_LAST_REFRESH_MS = "last_refresh_ms"
        private const val REFRESH_COOLDOWN_MS = 60_000L
        private const val ON_UPDATE_TIMEOUT_MS = 8_000L
        private const val MASKED_AMOUNT = "Rp •••••"
        private val throttleLock = Any()
        private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val latestUpdateJob = AtomicReference<Job?>(null)

        private fun shouldThrottleRefresh(
            context: Context,
            nowMs: Long = System.currentTimeMillis()
        ): Boolean = synchronized(throttleLock) {
            val prefs = context.applicationContext.getSharedPreferences(
                PREFS_WIDGET_THROTTLE,
                Context.MODE_PRIVATE
            )
            val lastMs = prefs.getLong(KEY_LAST_REFRESH_MS, 0L)
            if (lastMs > 0L && nowMs >= lastMs && (nowMs - lastMs) < REFRESH_COOLDOWN_MS) {
                return@synchronized true
            }
            prefs.edit().putLong(KEY_LAST_REFRESH_MS, nowMs).apply()
            false
        }

        suspend fun updateAllWidgetsSuspending(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SahamBotWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            try {
                updateAllWidgetsInternal(context, manager, ids)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                // Best-effort widget refresh
            }
        }

        fun requestUpdate(context: Context) {
            val appContext = context.applicationContext
            val manager = AppWidgetManager.getInstance(appContext)
            val component = ComponentName(appContext, SahamBotWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            val newJob = widgetScope.launch {
                try {
                    updateAllWidgetsInternal(appContext, manager, ids)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    // Best-effort widget refresh
                }
            }
            latestUpdateJob.getAndSet(newJob)?.cancel()
        }

        private fun <T> prioritizePinned(
            items: List<T>,
            pinnedTickers: List<String>,
            tickerOf: (T) -> String
        ): List<T> {
            if (pinnedTickers.isEmpty()) return items
            val pinnedIndex = pinnedTickers.withIndex().associate { (i, t) -> t to i }
            return items.sortedBy {
                pinnedIndex[tickerOf(it).uppercase().trim().removeSuffix(".JK")] ?: Int.MAX_VALUE
            }
        }

        private fun colorForDelta(delta: Double?): Int = when {
            (delta ?: 0.0) > 0.0 -> Color.parseColor("#FF10B981")
            (delta ?: 0.0) < 0.0 -> Color.parseColor("#FFF43F5E")
            else -> Color.parseColor("#FF94A3B8")
        }

        private suspend fun updateAllWidgetsInternal(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val app = context.applicationContext as? SahamBotApplication ?: return
            val db = app.database
            val settings = try {
                app.settingsDataStore.settingsFlow.first()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val displayMode = settings?.widgetDisplayMode ?: WidgetDisplayMode.COMBINED
            val hideAmounts = settings?.widgetHideAmounts == true
            val pinnedTickers = settings?.widgetPinnedTickers
                .orEmpty()
                .split(",", " ", ";")
                .map { it.trim().uppercase().removeSuffix(".JK") }
                .filter { it.isNotBlank() }
                .distinct()

            val allWatchlist = try {
                db.watchlistDao().getAllOnce()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
            val matchedPositions = try {
                db.portfolioDao().getAllOnce().filter { it.status == "MATCHED" && it.lots > 0 }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyList()
            }
            val cachedRegime = try {
                db.cacheDao().getRegime()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val regime = cachedRegime?.let {
                runCatching {
                    DynamicServerClient.moshi.adapter(RegimeResponse::class.java).fromJson(it.jsonPayload)
                }.getOrNull()
            }

            var totalCostIdr = 0.0
            var totalPnlIdr = 0.0
            matchedPositions.forEach { pos ->
                val cur = pos.lastPrice?.takeIf { it.isFinite() && it > 0.0 } ?: pos.entryPrice
                val (pnlIdr, _) = BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, cur)
                val costIdr = pos.lots * BeiPricing.SHARES_PER_LOT * pos.entryPrice * (1.0 + BeiPricing.BUY_FEE_RATE)
                totalCostIdr += costIdr
                totalPnlIdr += pnlIdr
            }
            val totalPnlPct = if (totalCostIdr > 0.0) (totalPnlIdr / totalCostIdr) * 100.0 else 0.0

            val prioritizedWatchlist = prioritizePinned(allWatchlist, pinnedTickers) { it.ticker }
            val prioritizedPositions = prioritizePinned(matchedPositions, pinnedTickers) { it.ticker }

            val rows: List<WidgetRowItem> = when (displayMode) {
                WidgetDisplayMode.WATCHLIST -> prioritizedWatchlist.take(3).map { item ->
                    WidgetRowItem(
                        label = item.ticker,
                        primaryText = if (hideAmounts) MASKED_AMOUNT else BeiPricing.formatPriceIdr(item.lastPrice),
                        secondaryText = BeiPricing.formatPercent(item.changePercent),
                        secondaryColor = colorForDelta(item.changePercent),
                        openTicker = item.ticker
                    )
                }
                WidgetDisplayMode.PORTFOLIO -> prioritizedPositions.take(3).map { pos ->
                    val cur = pos.lastPrice?.takeIf { it.isFinite() && it > 0.0 } ?: pos.entryPrice
                    val (pnlIdr, pnlPct) = BeiPricing.calculateMatchedNetPnl(pos.lots, pos.entryPrice, cur)
                    WidgetRowItem(
                        label = "${pos.ticker} (${pos.lots}L)",
                        primaryText = if (hideAmounts) MASKED_AMOUNT else BeiPricing.formatIdr(pnlIdr),
                        secondaryText = BeiPricing.formatPercent(pnlPct),
                        secondaryColor = colorForDelta(pnlPct),
                        openTicker = pos.ticker
                    )
                }
                WidgetDisplayMode.COMBINED -> buildList {
                    if (matchedPositions.isNotEmpty()) {
                        add(
                            WidgetRowItem(
                                label = "Portofolio (${matchedPositions.size})",
                                primaryText = if (hideAmounts) MASKED_AMOUNT else BeiPricing.formatIdr(totalPnlIdr),
                                secondaryText = BeiPricing.formatPercent(totalPnlPct),
                                secondaryColor = colorForDelta(totalPnlPct),
                                targetTab = PriceAlertNotifier.TARGET_TAB_PORTFOLIO
                            )
                        )
                    }
                    val remaining = (3 - size).coerceAtLeast(0)
                    prioritizedWatchlist.take(remaining).forEach { item ->
                        add(
                            WidgetRowItem(
                                label = item.ticker,
                                primaryText = if (hideAmounts) MASKED_AMOUNT else BeiPricing.formatPriceIdr(item.lastPrice),
                                secondaryText = BeiPricing.formatPercent(item.changePercent),
                                secondaryColor = colorForDelta(item.changePercent),
                                openTicker = item.ticker
                            )
                        )
                    }
                }
            }

            val titleText = when (displayMode) {
                WidgetDisplayMode.WATCHLIST -> "SahamBot • Pantauan"
                WidgetDisplayMode.PORTFOLIO -> "SahamBot • Portofolio"
                WidgetDisplayMode.COMBINED -> "SahamBot IDX"
            }
            val emptyText = when (displayMode) {
                WidgetDisplayMode.WATCHLIST -> "Simpan saham ke Watchlist untuk dipantau dari layar utama."
                WidgetDisplayMode.PORTFOLIO -> "Tambahkan posisi portofolio untuk memantau P&L di layar utama."
                WidgetDisplayMode.COMBINED -> "Simpan saham ke Watchlist atau Portofolio untuk dipantau dari layar utama."
            }

            val session = IdxMarketHours.currentSession()
            val ihsgClose = regime?.close
            val ihsgLabel = if (ihsgClose != null) {
                val closeStr = String.format(Locale.US, "%,.0f", ihsgClose).replace(',', '.')
                val statusShort = if (regime.status == "RISK_ON") "Risk-On" else "Defensif"
                "IHSG $closeStr • $statusShort"
            } else {
                "IHSG • ${session.label}"
            }

            val timeSdf = SimpleDateFormat("HH:mm 'WIB'", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("Asia/Jakarta")
            }
            val footerText = "${session.label} • ${timeSdf.format(Date())} • Delay ~15 mnt"

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                9100,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val refreshIntent = Intent(context, SahamBotWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_WIDGET
            }
            val refreshPending = PendingIntent.getBroadcast(
                context,
                9101,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val rowIds = listOf(
                Triple(R.id.widget_row_1, R.id.widget_ticker_1, R.id.widget_price_1 to R.id.widget_chg_1),
                Triple(R.id.widget_row_2, R.id.widget_ticker_2, R.id.widget_price_2 to R.id.widget_chg_2),
                Triple(R.id.widget_row_3, R.id.widget_ticker_3, R.id.widget_price_3 to R.id.widget_chg_3)
            )

            appWidgetIds.forEach { widgetId ->
                val views = RemoteViews(context.packageName, R.layout.widget_sahambot_watchlist)
                views.setTextViewText(R.id.widget_title, titleText)
                views.setTextViewText(R.id.widget_ihsg_status, ihsgLabel)
                views.setTextViewText(R.id.widget_footer_time, footerText)
                views.setTextViewText(R.id.widget_empty_text, emptyText)
                views.setOnClickPendingIntent(R.id.widget_root, openAppPending)
                views.setOnClickPendingIntent(R.id.widget_refresh_button, refreshPending)

                if (rows.isEmpty()) {
                    views.setViewVisibility(R.id.widget_empty_text, View.VISIBLE)
                    rowIds.forEach { (rowId, _, _) -> views.setViewVisibility(rowId, View.GONE) }
                } else {
                    views.setViewVisibility(R.id.widget_empty_text, View.GONE)
                    rowIds.forEachIndexed { idx, (rowId, tickerId, priceAndChg) ->
                        val item = rows.getOrNull(idx)
                        if (item != null) {
                            views.setViewVisibility(rowId, View.VISIBLE)
                            views.setTextViewText(tickerId, item.label)
                            views.setTextViewText(priceAndChg.first, item.primaryText)
                            views.setTextViewText(priceAndChg.second, item.secondaryText)
                            views.setTextColor(priceAndChg.second, item.secondaryColor)

                            val rowIntent = Intent(context, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                if (!item.openTicker.isNullOrBlank()) {
                                    putExtra(PriceAlertNotifier.EXTRA_ALERT_TICKER, item.openTicker)
                                }
                                if (!item.targetTab.isNullOrBlank()) {
                                    putExtra(PriceAlertNotifier.EXTRA_TARGET_TAB, item.targetTab)
                                }
                            }
                            val rowPending = PendingIntent.getActivity(
                                context,
                                9200 + idx,
                                rowIntent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )
                            views.setOnClickPendingIntent(rowId, rowPending)
                        } else {
                            views.setViewVisibility(rowId, View.GONE)
                        }
                    }
                }
                appWidgetManager.updateAppWidget(widgetId, views)
            }
        }
    }
}
