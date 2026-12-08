package com.example.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat

/**
 * BroadcastReceiver invoked when the user taps "Matikan" on an insistent Layak signal alarm
 * notification, immediately silencing and cancelling that alarm notification.
 */
class AlarmDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != PriceAlertNotifier.ACTION_DISMISS_LAYAK_ALARM) return
        val notificationId = intent.getIntExtra(PriceAlertNotifier.EXTRA_DISMISS_NOTIFICATION_ID, -1)
        if (notificationId > 0) {
            runCatching {
                NotificationManagerCompat.from(context.applicationContext).cancel(notificationId)
            }
        }
    }
}
