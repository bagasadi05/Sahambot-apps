package com.example.notifications

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.PriceAlertEntity
import com.example.domain.BeiPricing
import com.example.workers.LiveSignalMonitorService

object PriceAlertNotifier {
    const val CHANNEL_ID = "sahambot_price_alerts"
    const val CHANNEL_REPORTS_ID = "sahambot_scheduled_reports"
    const val CHANNEL_LAYAK_ALARM_ID = "sahambot_layak_alarm"
    const val CHANNEL_LIVE_MONITOR_ID = "sahambot_live_monitor"

    const val EXTRA_ALERT_TICKER = "extra_alert_ticker"
    const val EXTRA_TARGET_TAB = "extra_target_tab"

    const val TARGET_TAB_MARKET = "MARKET"
    const val TARGET_TAB_SCREENER = "SCREENER"
    const val TARGET_TAB_RESEARCH = "RESEARCH"
    const val TARGET_TAB_PORTFOLIO = "PORTFOLIO"

    const val ACTION_DISMISS_LAYAK_ALARM = "com.example.notifications.ACTION_DISMISS_LAYAK_ALARM"
    const val EXTRA_DISMISS_NOTIFICATION_ID = "extra_dismiss_notification_id"

    const val LIVE_MONITOR_NOTIFICATION_ID = 99_100
    const val TEST_ALARM_NOTIFICATION_ID = 99_199

    private val ALARM_VIBRATION_PATTERN = longArrayOf(0L, 500L, 250L, 500L, 250L, 500L)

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
            if (manager.getNotificationChannel(CHANNEL_LAYAK_ALARM_ID) == null) {
                val alarmSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                    ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                val audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val alarmChannel = NotificationChannel(
                    CHANNEL_LAYAK_ALARM_ID,
                    "Alarm Sinyal Saham Layak (BUY)",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alarm bunyi & getar saat saham baru masuk kategori LAYAK (BUY/ACCUMULATE) atau Taktis."
                    setSound(alarmSoundUri, audioAttributes)
                    enableVibration(true)
                    vibrationPattern = ALARM_VIBRATION_PATTERN
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                manager.createNotificationChannel(alarmChannel)
            }
            if (manager.getNotificationChannel(CHANNEL_LIVE_MONITOR_ID) == null) {
                val liveMonitorChannel = NotificationChannel(
                    CHANNEL_LIVE_MONITOR_ID,
                    "Pantau Live Bursa BEI (Latar Belakang)",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Notifikasi status senyap saat Mode Pantau Live berjalan di jam bursa BEI."
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(liveMonitorChannel)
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

    fun notifyLayakSignalAlarm(
        context: Context,
        notificationId: Int,
        title: String,
        body: String,
        ticker: String? = null,
        insistent: Boolean = true,
        targetTab: String? = TARGET_TAB_SCREENER
    ) {
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!ticker.isNullOrBlank()) {
                putExtra(EXTRA_ALERT_TICKER, ticker)
            }
            if (!targetTab.isNullOrBlank()) {
                putExtra(EXTRA_TARGET_TAB, targetTab)
            }
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissIntent = Intent(context, AlarmDismissReceiver::class.java).apply {
            action = ACTION_DISMISS_LAYAK_ALARM
            putExtra(EXTRA_DISMISS_NOTIFICATION_ID, notificationId)
        }
        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 100_000,
            dismissIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val alarmSoundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        val notification = NotificationCompat.Builder(context, CHANNEL_LAYAK_ALARM_ID)
            .setSmallIcon(R.drawable.ic_notification_sahambot)
            .setColor(0xFF059669.toInt())
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setSound(alarmSoundUri)
            .setVibrate(ALARM_VIBRATION_PATTERN)
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Buka Detail", openPendingIntent)
            .addAction(0, "Matikan", dismissPendingIntent)
            .build()

        if (insistent) {
            notification.flags = notification.flags or Notification.FLAG_INSISTENT
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        }
    }

    fun notifyTestLayakAlarm(
        context: Context,
        insistent: Boolean = true
    ) {
        notifyLayakSignalAlarm(
            context = context,
            notificationId = TEST_ALARM_NOTIFICATION_ID,
            title = "Tes Alarm Sinyal Layak • SahamBot Pro",
            body = "Bunyi & getar alarm sinyal LAYAK aktif. Ketuk 'Matikan' untuk menghentikan bunyi alarm.",
            ticker = null,
            insistent = insistent,
            targetTab = TARGET_TAB_SCREENER
        )
    }

    fun buildLiveMonitorNotification(
        context: Context,
        statusText: String,
        subText: String? = null
    ): Notification {
        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_TARGET_TAB, TARGET_TAB_SCREENER)
        }
        val openPendingIntent = PendingIntent.getActivity(
            context,
            LIVE_MONITOR_NOTIFICATION_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = LiveSignalMonitorService.createStopIntent(context)
        val stopPendingIntent = PendingIntent.getService(
            context,
            LIVE_MONITOR_NOTIFICATION_ID + 1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(context, CHANNEL_LIVE_MONITOR_ID)
            .setSmallIcon(R.drawable.ic_notification_sahambot)
            .setColor(0xFF0284C7.toInt())
            .setContentTitle("SahamBot Pantau Live BEI")
            .setContentText(statusText)
            .apply {
                if (!subText.isNullOrBlank()) {
                    setSubText(subText)
                }
            }
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openPendingIntent)
            .addAction(0, "Hentikan", stopPendingIntent)
            .build()
    }

    fun openAlarmChannelSettingsIntent(context: Context): Intent {
        ensureChannel(context)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_LAYAK_ALARM_ID)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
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
