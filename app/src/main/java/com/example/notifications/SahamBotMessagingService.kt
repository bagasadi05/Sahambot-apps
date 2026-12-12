package com.example.notifications

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import com.example.BuildConfig
import com.example.SahamBotApplication
import com.example.data.local.DataSourceMode
import com.example.data.local.SettingsDataStore
import com.example.data.remote.DeviceRegisterRequest
import com.example.data.remote.DynamicServerClient
import com.example.domain.LayakAlarmEvaluator
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Firebase Cloud Messaging service for receiving server-pushed morning/closing briefs
 * and stock alerts, plus syncing device registration tokens to the user's SahamBot FastAPI server.
 */
class SahamBotMessagingService : FirebaseMessagingService() {

    @Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        if (token.isBlank()) return
        saveTokenLocally(applicationContext, token)
        var shouldRetryInBackground = false
        val registerOutcome = runCatching {
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(8_000L) {
                    val dataStore = (applicationContext as? SahamBotApplication)?.settingsDataStore
                        ?: SettingsDataStore(applicationContext)
                    val settings = dataStore.settingsFlow.first()
                    DynamicServerClient.configureFailover(
                        settings.backupBaseUrl,
                        settings.backupApiKey
                    )
                    if (settings.dataSourceMode == DataSourceMode.SAHAM_BOT_SERVER &&
                        settings.baseUrl.isNotBlank()
                    ) {
                        shouldRetryInBackground = true
                        val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
                        api.registerDeviceToken(
                            DeviceRegisterRequest(
                                token = token,
                                platform = "android",
                                appVersion = BuildConfig.VERSION_NAME
                            )
                        )
                        true
                    } else {
                        true
                    }
                } ?: false
            }
        }
        if (shouldRetryInBackground && registerOutcome.getOrDefault(false) != true) {
            scheduleTokenSyncRetry(applicationContext)
        }
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        runCatching {
            val context = applicationContext
            PriceAlertNotifier.ensureChannel(context)
            if (!PriceAlertNotifier.hasNotificationPermission(context)) return@runCatching

            val data = remoteMessage.data
            val title = remoteMessage.notification?.title?.takeIf { it.isNotBlank() }
                ?: data["title"]?.takeIf { it.isNotBlank() }
                ?: "SahamBot"
            val body = remoteMessage.notification?.body?.takeIf { it.isNotBlank() }
                ?: data["body"]?.takeIf { it.isNotBlank() }
                ?: data["message"]?.takeIf { it.isNotBlank() }
                ?: return@runCatching

            val ticker = data["ticker"]?.takeIf { it.isNotBlank() }
            val messageType = data["type"]?.trim()?.lowercase().orEmpty()
            val explicitTargetTab = data["target_tab"]?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
                ?: data["targetTab"]?.trim()?.uppercase()?.takeIf { it.isNotBlank() }
            val resolvedTargetTab = explicitTargetTab ?: when (messageType) {
                "morning_brief" -> PriceAlertNotifier.TARGET_TAB_MARKET
                "closing_brief", "report", "stockbit_token_alert" -> PriceAlertNotifier.TARGET_TAB_RESEARCH
                "portfolio", "sl_tp_breach" -> PriceAlertNotifier.TARGET_TAB_PORTFOLIO
                else -> null
            }
            // Dedicated 92_000..98_999 range for FCM push (avoids 10k-59k price alerts, 71k-72k exit alerts,
            // 80k-84k scheduled 9-type alerts, and 90_830 / 91_615 scheduled daily reports).
            val notificationId = 92_000 + ((System.currentTimeMillis() % 7_000L).toInt())

            val isAlarmEligible = LayakAlarmEvaluator.isFcmAlarmEligible(
                data = data,
                title = title,
                body = body
            )
            if (isAlarmEligible) {
                val settings = runCatching {
                    runBlocking(Dispatchers.IO) {
                        withTimeoutOrNull(2_000L) {
                            val dataStore = (context as? SahamBotApplication)?.settingsDataStore
                                ?: SettingsDataStore(context)
                            dataStore.settingsFlow.first()
                        }
                    }
                }.getOrNull()
                if (settings?.layakAlarmEnabled != false) {
                    PriceAlertNotifier.notifyLayakSignalAlarm(
                        context = context,
                        notificationId = notificationId,
                        title = title,
                        body = body,
                        ticker = ticker,
                        insistent = settings?.layakAlarmInsistent ?: true,
                        targetTab = resolvedTargetTab ?: PriceAlertNotifier.TARGET_TAB_SCREENER
                    )
                    return@runCatching
                }
            }

            if (messageType == "morning_brief" ||
                messageType == "closing_brief" ||
                messageType == "report"
            ) {
                PriceAlertNotifier.notifyScheduledReport(
                    context = context,
                    notificationId = notificationId,
                    title = title,
                    body = body,
                    targetTab = resolvedTargetTab
                )
            } else {
                PriceAlertNotifier.notifyStatusChangeAlert(
                    context = context,
                    notificationId = notificationId,
                    title = title,
                    body = body,
                    ticker = ticker,
                    targetTab = resolvedTargetTab
                )
            }
        }
    }

    companion object {
        private const val PREFS_NAME = "sahambot_fcm_prefs"
        private const val KEY_LAST_TOKEN = "last_fcm_token"
        private const val UNIQUE_TOKEN_RETRY_WORK = "sahambot_fcm_token_sync_retry"

        internal fun scheduleTokenSyncRetry(context: Context) {
            runCatching {
                val constraints = Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
                val request = OneTimeWorkRequestBuilder<FcmTokenSyncWorker>()
                    .setConstraints(constraints)
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1L, TimeUnit.MINUTES)
                    .build()
                WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
                    UNIQUE_TOKEN_RETRY_WORK,
                    ExistingWorkPolicy.REPLACE,
                    request
                )
            }
        }

        fun getSavedToken(context: Context): String? = runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_LAST_TOKEN, null)
        }.getOrNull()

        private fun saveTokenLocally(context: Context, token: String) {
            runCatching {
                context.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_LAST_TOKEN, token)
                    .apply()
            }
        }

        /**
         * Safely fetches the current Firebase Messaging token and registers it with the
         * configured SahamBot FastAPI server. Never throws; always returns a Result with
         * a concise Indonesian status message.
         */
        suspend fun syncCurrentTokenToServer(context: Context): Result<String> =
            withContext(Dispatchers.IO) {
                val appContext = context.applicationContext
                val dataStore = (appContext as? SahamBotApplication)?.settingsDataStore
                    ?: SettingsDataStore(appContext)
                val settings = try {
                    dataStore.settingsFlow.first()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    return@withContext Result.failure(
                        IllegalStateException("Gagal membaca pengaturan sumber data lokal.")
                    )
                }

                if (settings.dataSourceMode != DataSourceMode.SAHAM_BOT_SERVER) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Mode Standalone (HP) aktif — ubah Sumber Data ke Server Pribadi untuk sinkronisasi Push FCM."
                        )
                    )
                }

                if (settings.baseUrl.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("URL Server Pribadi belum diisi di Pengaturan API.")
                    )
                }

                val token = try {
                    withTimeout(10_000L) {
                        suspendCancellableCoroutine<String> { cont ->
                            @Suppress("DEPRECATION")
                            val task = FirebaseMessaging.getInstance().token
                            task.addOnCompleteListener { completed ->
                                if (!cont.isActive) return@addOnCompleteListener
                                val resultToken = if (completed.isSuccessful) completed.result else null
                                if (!resultToken.isNullOrBlank()) {
                                    cont.resume(resultToken)
                                } else {
                                    cont.resumeWith(
                                        Result.failure(
                                            completed.exception
                                                ?: IllegalStateException("Token Push FCM kosong.")
                                        )
                                    )
                                }
                            }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    return@withContext Result.failure(
                        IllegalStateException("Firebase Push FCM belum tersedia di perangkat ini.")
                    )
                }

                saveTokenLocally(appContext, token)

                try {
                    DynamicServerClient.configureFailover(
                        settings.backupBaseUrl,
                        settings.backupApiKey
                    )
                    val api = DynamicServerClient.getApi(settings.baseUrl, settings.apiKey)
                    val response = api.registerDeviceToken(
                        DeviceRegisterRequest(
                            token = token,
                            platform = "android",
                            appVersion = BuildConfig.VERSION_NAME
                        )
                    )
                    val count = response.registeredDevices ?: 1
                    val message = if (response.fcmConfigured == false) {
                        "Token tersimpan di server ($count perangkat), namun kredensial FCM server belum diisi."
                    } else {
                        "Token Push FCM berhasil disinkronkan ($count perangkat terdaftar)."
                    }
                    Result.success(message)
                } catch (e: CancellationException) {
                    throw e
                } catch (err: Throwable) {
                    Result.failure(DynamicServerClient.toDiagnosticMessage(err))
                }
            }
    }
}

class FcmTokenSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val outcome = try {
            SahamBotMessagingService.syncCurrentTokenToServer(applicationContext)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            kotlin.Result.failure(t)
        }
        return if (outcome.isSuccess || runAttemptCount >= 2) {
            Result.success()
        } else {
            Result.retry()
        }
    }
}
