package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.PriceAlertEntity
import com.example.domain.BeiPricing

object PriceAlertNotifier {
    const val CHANNEL_ID = "sahambot_price_alerts"
    const val CHANNEL_REPORTS_ID = "sahambot_scheduled_reports"
    const val EXTRA_ALERT_TICKER = "extra_alert_ticker"
    const val EXTRA_TARGET_TAB = "extra_target_tab"

    const val TARGET_TAB_MARKET = "MARKET"
    const val TARGET_TAB_RESEARCH = "RESEARCH"
    const val TARGET_TAB_PORTFOLIO = "PORTFOLIO"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Alert Harga & Status Saham IDX",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Notifikasi perubahan status 9 jenis alert saham, SL/TP, VCP, dan aksi korporasi."
                }
                manager.createNotificationChannel(channel)
            }
            if (manager.getNotificationChannel(CHANNEL_REPORTS_ID) == null) {
                val reportChannel = NotificationChannel(
                    CHANNEL_REPORTS_ID,
                    "Laporan Pasar 08:30 & 16:15 WIB & Dividen",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Ringkasan pagi 08:30 WIB, penutupan 16:15 WIB, serta pengingat Ex-Date Dividen H-3 & H-1."
                }
                manager.createNotificationChannel(reportChannel)
            }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun notifyAlertTriggered(
        context: Context,
        alert: PriceAlertEntity,
        currentPrice: Double
    ) {
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return

        val isAbove = alert.condition.equals("ABOVE", ignoreCase = true)
        val directionText = if (isAbove) "menembus naik ≥" else "turun menyentuh ≤"
        val title = "Alert ${alert.alertType.replace('_', ' ')} ${alert.ticker}!"
        val bodyBase = "${alert.ticker} (${BeiPricing.formatPriceIdr(currentPrice)}) $directionText target ${BeiPricing.formatPriceIdr(alert.targetPrice)}"
        val fullBody = if (alert.notes.isNotBlank()) "$bodyBase • ${alert.notes}" else bodyBase

        dispatchNotification(
            context = context,
            channelId = CHANNEL_ID,
            notificationId = (10_000 + (alert.id % 50_000)).toInt(),
            title = title,
            body = fullBody,
            ticker = alert.ticker
        )
    }

    fun notifyStatusChangeAlert(
        context: Context,
        notificationId: Int,
        title: String,
        body: String,
        ticker: String? = null,
        targetTab: String? = null
    ) {
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return
        dispatchNotification(
            context = context,
            channelId = CHANNEL_ID,
            notificationId = notificationId,
            title = title,
            body = body,
            ticker = ticker,
            targetTab = targetTab
        )
    }

    fun notifyScheduledReport(
        context: Context,
        notificationId: Int,
        title: String,
        body: String,
        targetTab: String? = null
    ) {
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return
        dispatchNotification(
            context = context,
            channelId = CHANNEL_REPORTS_ID,
            notificationId = notificationId,
            title = title,
            body = body,
            ticker = null,
            targetTab = targetTab
        )
    }

    private fun dispatchNotification(
        context: Context,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        ticker: String?,
        targetTab: String? = null
    ) {
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!ticker.isNullOrBlank()) {
                putExtra(EXTRA_ALERT_TICKER, ticker)
            }
            if (!targetTab.isNullOrBlank()) {
                putExtra(EXTRA_TARGET_TAB, targetTab)
            }
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification_sahambot)
            .setColor(0xFF0284C7.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(
                if (channelId == CHANNEL_ID) NotificationCompat.PRIORITY_HIGH
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }
}
