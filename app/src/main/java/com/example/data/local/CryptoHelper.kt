package com.example.data.local

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object CryptoHelper {
    private const val TAG = "CryptoHelper"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "sahambot_api_key_aes"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val PREFIX_ENC = "enc_v1:"

    @Volatile
    private var cachedKeyStore: KeyStore? = null

    @Volatile
    private var cachedSecretKey: SecretKey? = null

    @Synchronized
    private fun getOrLoadKeyStore(): KeyStore? {
        cachedKeyStore?.let { return it }
        return runCatching {
            KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        }.onSuccess { loaded ->
            cachedKeyStore = loaded
        }.onFailure { err ->
            runCatching { Log.e(TAG, "Failed to load AndroidKeyStore instance.", err) }
        }.getOrNull()
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey? {
        cachedSecretKey?.let { return it }
        return runCatching {
            val keyStore = getOrLoadKeyStore() ?: return@runCatching null
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) {
                cachedSecretKey = existing
                return@runCatching existing
            }

            val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
            keyGen.init(spec)
            keyGen.generateKey().also { created ->
                cachedSecretKey = created
            }
        }.onFailure { err ->
            runCatching { Log.e(TAG, "Failed to access or generate AndroidKeyStore key.", err) }
        }.getOrNull()
    }

    fun encrypt(plainText: String): String {
        if (plainText.isEmpty()) return ""
        val key = getOrCreateKey()
        if (key == null) {
            runCatching { Log.e(TAG, "Encryption aborted: AndroidKeyStore key unavailable (fail-closed).") }
            throw IllegalStateException("AndroidKeyStore tidak tersedia untuk enkripsi kredensial.")
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            val combined = ByteArray(iv.size + cipherBytes.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
            PREFIX_ENC + Base64.encodeToString(combined, Base64.NO_WRAP)
        } catch (err: Throwable) {
            cachedSecretKey = null
            runCatching { Log.e(TAG, "Encryption failed; refusing to store plaintext (fail-closed).", err) }
            throw IllegalStateException("Enkripsi kredensial gagal (AndroidKeyStore).", err)
        }
    }

    /**
     * Returns empty string for empty input, encrypted payload on success, or null if Keystore fails
     * so callers never overwrite previously saved credentials with a blank string.
     */
    fun encryptOrNull(plainText: String): String? {
        if (plainText.isEmpty()) return ""
        return runCatching { encrypt(plainText) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun isEncrypted(storedValue: String): Boolean {
        return storedValue.startsWith(PREFIX_ENC)
    }

    @Volatile
    var lastDecryptFailureReason: String? = null
        private set

    fun decryptOrNull(storedValue: String): String? {
        if (storedValue.isEmpty()) return ""
        if (!storedValue.startsWith(PREFIX_ENC)) return storedValue
        val key = getOrCreateKey()
        if (key == null) {
            lastDecryptFailureReason = "AndroidKeyStore tidak tersedia saat dekripsi."
            runCatching {
                com.example.security.ProductionDiagnostics.recordNonFatal(
                    TAG,
                    lastDecryptFailureReason!!,
                    null
                )
            }
            return null
        }
        return runCatching {
            val raw = Base64.decode(storedValue.removePrefix(PREFIX_ENC), Base64.NO_WRAP)
            if (raw.size <= 12) {
                throw IllegalArgumentException("Payload terenkripsi tidak lengkap.")
            }
            val iv = raw.copyOfRange(0, 12)
            val cipherBytes = raw.copyOfRange(12, raw.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8).also {
                lastDecryptFailureReason = null
            }
        }.onFailure { err ->
            cachedSecretKey = null
            lastDecryptFailureReason = err.message ?: err.javaClass.simpleName
            runCatching { Log.e(TAG, "Decryption failed.", err) }
            runCatching {
                com.example.security.ProductionDiagnostics.recordNonFatal(
                    TAG,
                    "Dekripsi kredensial gagal: ${lastDecryptFailureReason}",
                    err
                )
            }
        }.getOrNull()
    }

    fun decrypt(storedValue: String): String {
        return decryptOrNull(storedValue) ?: ""
    }
}
