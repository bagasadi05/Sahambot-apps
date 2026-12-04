package com.example.security

import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.hardware.fingerprint.FingerprintManagerCompat

object DeviceAuthHelper {

    fun isDeviceAuthAvailable(context: Context): Boolean {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bm = context.getSystemService(BiometricManager::class.java)
            val status = bm?.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            if (status == BiometricManager.BIOMETRIC_SUCCESS) return true
        }
        return keyguard?.isDeviceSecure == true
    }

    /**
     * Triggers native Android BiometricPrompt (fingerprint / face / device PIN) on API 28+.
     * Returns false if hardware prompt could not be launched directly (caller may use Keyguard intent).
     */
    fun authenticate(
        context: Context,
        title: String = "Buka SahamBot",
        subtitle: String = "Verifikasi sidik jari, wajah, atau PIN perangkat",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            return false
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            // On API 28, BiometricPrompt does not support setDeviceCredentialAllowed(true) and
            // android.hardware.biometrics.BiometricManager is unavailable until API 29. Verify
            // biometric hardware + enrollment first so PIN/pattern-only users fall back cleanly
            // to KeyguardManager instead of getting locked out.
            @Suppress("DEPRECATION")
            val canUseApi28Biometrics = runCatching {
                val fmc = FingerprintManagerCompat.from(context)
                fmc.isHardwareDetected && fmc.hasEnrolledFingerprints()
            }.getOrDefault(false)
            if (!canUseApi28Biometrics) {
                return false
            }
        }
        return try {
            val executor = ContextCompat.getMainExecutor(context)
            val builder = BiometricPrompt.Builder(context)
                .setTitle(title)
                .setSubtitle(subtitle)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                builder.setAllowedAuthenticators(
                    BiometricManager.Authenticators.BIOMETRIC_STRONG or
                        BiometricManager.Authenticators.BIOMETRIC_WEAK or
                        BiometricManager.Authenticators.DEVICE_CREDENTIAL
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                @Suppress("DEPRECATION")
                builder.setDeviceCredentialAllowed(true)
            } else {
                builder.setNegativeButton("Batal", executor) { _, _ ->
                    onError("Autentikasi dibatalkan.")
                }
            }

            val prompt = builder.build()
            val cancellationSignal = CancellationSignal()
            prompt.authenticate(
                cancellationSignal,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        onError(errString?.toString().orEmpty().ifBlank { "Autentikasi gagal." })
                    }

                    override fun onAuthenticationFailed() {
                        // System prompt already displays retry feedback
                    }
                }
            )
            true
        } catch (t: Throwable) {
            onError(t.message ?: "Autentikasi biometrik tidak tersedia.")
            false
        }
    }
}
