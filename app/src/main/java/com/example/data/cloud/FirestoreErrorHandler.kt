package com.example.data.cloud

import android.util.Log
import com.example.BuildConfig
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

private fun redactUid(uid: String?): String? {
    if (uid.isNullOrBlank()) return null
    return if (BuildConfig.DEBUG) uid else "[redacted]"
}

private fun redactEmail(email: String?): String? {
    if (email.isNullOrBlank()) return null
    return if (BuildConfig.DEBUG) email else "[redacted]"
}

private fun sanitizePath(path: String?, uid: String?): String? {
    if (path.isNullOrBlank()) return path
    if (BuildConfig.DEBUG) return path
    val replacedUid = if (!uid.isNullOrBlank()) path.replace(uid, "[redacted]") else path
    return replacedUid.replace(Regex("users/[^/]+"), "users/[redacted]")
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
    val safePath = sanitizePath(path, currentUser?.uid)

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", redactEmail(provider.email))
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", redactUid(currentUser?.uid))
        put("email", redactEmail(currentUser?.email))
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", safePath)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    if (BuildConfig.DEBUG) {
        Log.e("FirestoreError", "Firestore Error: $jsonString")
    } else {
        Log.w("FirestoreError", "Firestore ${operationType.value} error on ${safePath ?: "unknown"} (${rootError.javaClass.simpleName})")
    }
    return jsonString
}
