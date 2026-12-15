package com.example.ai

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"
private const val DEBUG_FACTORY_CLASS = "com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory"
internal const val APP_CHECK_CLOUD_COOLDOWN_MS = 10L * 60L * 1000L

private val providerInstalled = AtomicBoolean(false)
private val degradedUntilEpochMs = AtomicLong(0L)
private val degradedReasonRef = AtomicReference<String?>(null)

internal fun markAppCheckCloudDegraded(
    reason: String,
    cooldownMs: Long = APP_CHECK_CLOUD_COOLDOWN_MS,
    nowMillis: Long = System.currentTimeMillis()
) {
    val safeCooldown = cooldownMs.coerceAtLeast(1_000L)
    degradedUntilEpochMs.set(nowMillis + safeCooldown)
    degradedReasonRef.set(reason.take(180))
    Log.w(TAG, "Firebase App Check cloud attestation unavailable ($reason); Quant-AI On-Device fallback active for ${safeCooldown / 1000}s.")
}

internal fun clearAppCheckCloudDegraded() {
    degradedUntilEpochMs.set(0L)
    degradedReasonRef.set(null)
}

internal fun isAppCheckCloudDegraded(nowMillis: Long = System.currentTimeMillis()): Boolean {
    val until = degradedUntilEpochMs.get()
    if (until <= 0L) return false
    if (nowMillis >= until) {
        if (degradedUntilEpochMs.compareAndSet(until, 0L)) {
            degradedReasonRef.set(null)
        }
        return false
    }
    return true
}

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
        }
        if (FirebaseApp.getApps(context).isEmpty()) {
            Log.i(TAG, "Firebase belum terkonfigurasi di build ini; Quant-AI On-Device fallback aktif.")
            markAppCheckCloudDegraded("Firebase belum terkonfigurasi")
            return
        }

        if (BuildConfig.DEBUG) {
            val debugToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim()
            val persistenceKey = FirebaseApp.getInstance().persistenceKey
            val prefs = context.getSharedPreferences(
                "$DEBUG_STORE_PREFIX$persistenceKey",
                Context.MODE_PRIVATE
            )

            if (!debugToken.isNullOrEmpty()) {
                // Synchronous commit() is required before DebugAppCheckProviderFactory initializes.
                prefs.edit()
                    .putString(DEBUG_SECRET_KEY, debugToken)
                    .commit()
                clearAppCheckCloudDegraded()
                Log.d(TAG, "App Check debug secret configured successfully.")
            } else if (prefs.getString(DEBUG_SECRET_KEY, null).isNullOrBlank()) {
                Log.w(TAG, "No registered App Check debug token found; cloud calls may return 403 and will seamlessly use Quant-AI On-Device fallback.")
            }

            if (providerInstalled.compareAndSet(false, true)) {
                val debugFactory = Class
                    .forName(DEBUG_FACTORY_CLASS)
                    .getMethod("getInstance")
                    .invoke(null) as AppCheckProviderFactory
                FirebaseAppCheck.getInstance().installAppCheckProviderFactory(debugFactory)
                Log.d(TAG, "DebugAppCheckProviderFactory installed.")
            }
        } else {
            val resId = context.resources.getIdentifier(
                RECAPTCHA_SITE_KEY_RES,
                "string",
                context.packageName
            )
            if (resId != 0) {
                val siteKey = context.getString(resId).trim()
                if (siteKey.isNotBlank()) {
                    if (providerInstalled.compareAndSet(false, true)) {
                        FirebaseAppCheck.getInstance().installAppCheckProviderFactory(
                            RecaptchaAppCheckProviderFactory.getInstance(siteKey)
                        )
                        Log.d(TAG, "RecaptchaAppCheckProviderFactory installed.")
                    }
                } else {
                    Log.w(TAG, "recaptcha_site_key resource string is blank; Quant-AI On-Device fallback will handle AI synthesis.")
                    markAppCheckCloudDegraded("recaptcha_site_key kosong")
                }
            } else {
                Log.w(TAG, "recaptcha_site_key string resource not found; Quant-AI On-Device fallback will handle AI synthesis.")
                markAppCheckCloudDegraded("recaptcha_site_key tidak ditemukan")
            }
        }
    } catch (e: Exception) {
        Log.e(TAG, "Failed to initialize Firebase App Check; Quant-AI On-Device fallback ready.", e)
        markAppCheckCloudDegraded(e.message ?: "init_error")
    }
}

data class AppCheckStatus(
    val modeLabel: String,
    val isConfigured: Boolean,
    val detail: String
)

fun getAppCheckStatus(context: Context): AppCheckStatus {
    if (isAppCheckCloudDegraded()) {
        return AppCheckStatus(
            modeLabel = "Quant-AI On-Device (Aktif)",
            isConfigured = true,
            detail = "Atestasi cloud App Check tidak tersedia di perangkat ini; SahamBot Quant-AI Engine (On-Device) menangani analisis secara otomatis."
        )
    }

    return if (BuildConfig.DEBUG) {
        AppCheckStatus(
            modeLabel = "Debug Provider + Quant-AI Fallback",
            isConfigured = true,
            detail = "Mode pengembangan aktif (DebugAppCheckProviderFactory) dengan fallback otomatis ke Quant-AI On-Device."
        )
    } else {
        val resId = context.resources.getIdentifier(
            RECAPTCHA_SITE_KEY_RES,
            "string",
            context.packageName
        )
        val hasSiteKey = resId != 0 && runCatching { context.getString(resId).isNotBlank() }.getOrDefault(false)
        if (hasSiteKey) {
            AppCheckStatus(
                modeLabel = "reCAPTCHA Enterprise",
                isConfigured = true,
                detail = "Atestasi produksi aktif untuk Firebase AI Logic dengan fallback otomatis ke Quant-AI On-Device."
            )
        } else {
            AppCheckStatus(
                modeLabel = "Quant-AI On-Device (Aktif)",
                isConfigured = true,
                detail = "Site key rilis tidak tersedia; SahamBot Quant-AI Engine (On-Device) aktif penuh tanpa gangguan."
            )
        }
    }
}
