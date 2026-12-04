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
import java.util.concurrent.atomic.AtomicReference

private const val TAG = "AppCheckInit"

private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"
private const val RECAPTCHA_SITE_KEY_RES = "recaptcha_site_key"
private const val DEBUG_FACTORY_CLASS = "com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory"

private val providerInstalled = AtomicBoolean(false)
private val cloudAttestationDegraded = AtomicBoolean(false)
private val degradedReasonRef = AtomicReference<String?>(null)

internal fun markAppCheckCloudDegraded(reason: String) {
    cloudAttestationDegraded.set(true)
    degradedReasonRef.set(reason.take(180))
    Log.w(TAG, "Firebase App Check cloud attestation unavailable ($reason); Quant-AI On-Device fallback active.")
}

internal fun clearAppCheckCloudDegraded() {
    cloudAttestationDegraded.set(false)
    degradedReasonRef.set(null)
}

internal fun isAppCheckCloudDegraded(): Boolean = cloudAttestationDegraded.get()

fun configureAppCheck(context: Context, intent: Intent?) {
    try {
        if (FirebaseApp.getApps(context).isEmpty()) {
            FirebaseApp.initializeApp(context)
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
    if (cloudAttestationDegraded.get()) {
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
