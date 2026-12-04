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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SahamBotWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                updateAllWidgetsInternal(context, appWidgetManager, appWidgetIds)
            } finally {
                pendingResult.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGET) {
            if (shouldThrottleRefresh(context)) return
            PriceAlertWorkScheduler.triggerImmediateCheck(context)
            requestUpdate(context)
        }
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "com.aistudio.sahambot.ACTION_REFRESH_WIDGET"
        private const val PREFS_WIDGET_THROTTLE = "sahambot_widget_throttle"
        private const val KEY_LAST_REFRESH_MS = "last_refresh_ms"
        private const val REFRESH_COOLDOWN_MS = 60_000L
        private val throttleLock = Any()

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

        fun requestUpdate(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, SahamBotWidgetProvider::class.java)
            val ids = manager.getAppWidgetIds(component)
            if (ids.isEmpty()) return
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching {
                    updateAllWidgetsInternal(context, manager, ids)
                }
            }
        }

        private suspend fun updateAllWidgetsInternal(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            val app = context.applicationContext as? SahamBotApplication ?: return
            val db = app.database
            val watchlist = runCatching { db.watchlistDao().getAllOnce().take(3) }.getOrDefault(emptyList())
            val cachedRegime = runCatching { db.cacheDao().getRegime() }.getOrNull()
            val regime = cachedRegime?.let {
                runCatching {
                    DynamicServerClient.moshi.adapter(RegimeResponse::class.java).fromJson(it.jsonPayload)
                }.getOrNull()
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
                views.setTextViewText(R.id.widget_ihsg_status, ihsgLabel)
                views.setTextViewText(R.id.widget_footer_time, footerText)
                views.setOnClickPendingIntent(R.id.widget_root, openAppPending)
                views.setOnClickPendingIntent(R.id.widget_refresh_button, refreshPending)

                if (watchlist.isEmpty()) {
                    views.setViewVisibility(R.id.widget_empty_text, View.VISIBLE)
                    rowIds.forEach { (rowId, _, _) -> views.setViewVisibility(rowId, View.GONE) }
                } else {
                    views.setViewVisibility(R.id.widget_empty_text, View.GONE)
                    rowIds.forEachIndexed { idx, (rowId, tickerId, priceAndChg) ->
                        val item = watchlist.getOrNull(idx)
                        if (item != null) {
                            views.setViewVisibility(rowId, View.VISIBLE)
                            views.setTextViewText(tickerId, item.ticker)
                            views.setTextViewText(priceAndChg.first, BeiPricing.formatPriceIdr(item.lastPrice))
                            views.setTextViewText(priceAndChg.second, BeiPricing.formatPercent(item.changePercent))
                            val chgColor = when {
                                (item.changePercent ?: 0.0) > 0.0 -> Color.parseColor("#FF10B981")
                                (item.changePercent ?: 0.0) < 0.0 -> Color.parseColor("#FFF43F5E")
                                else -> Color.parseColor("#FF94A3B8")
                            }
                            views.setTextColor(priceAndChg.second, chgColor)

                            val tickerIntent = Intent(context, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                putExtra(PriceAlertNotifier.EXTRA_ALERT_TICKER, item.ticker)
                            }
                            val tickerPending = PendingIntent.getActivity(
                                context,
                                9200 + idx,
                                tickerIntent,
                                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                            )
                            views.setOnClickPendingIntent(rowId, tickerPending)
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
