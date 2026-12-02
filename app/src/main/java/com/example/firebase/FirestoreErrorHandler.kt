package com.example.firebase

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "FirestoreError"

enum class FirestoreOperationType {
    CREATE,
    UPDATE,
    DELETE,
    GET,
    LIST,
    WRITE
}

fun handleFirestoreError(
    error: Throwable,
    operationType: FirestoreOperationType,
    path: String?,
    auth: FirebaseAuth
): RuntimeException {
    val user = auth.currentUser
    val providerInfos = JSONArray()
    user?.providerData?.forEach { info ->
        providerInfos.put(
            JSONObject().apply {
                put("providerId", info.providerId)
                put("uid", info.uid)
                put("email", info.email ?: JSONObject.NULL)
            }
        )
    }

    val payload = JSONObject().apply {
        put("error", error.message ?: error.javaClass.simpleName)
        put("operationType", operationType.name.lowercase())
        put("path", path ?: JSONObject.NULL)
        put(
            "authInfo",
            JSONObject().apply {
                put("userId", user?.uid ?: JSONObject.NULL)
                put("email", user?.email ?: JSONObject.NULL)
                put("emailVerified", user?.isEmailVerified ?: false)
                put("providerInfo", providerInfos)
            }
        )
    }
    Log.e(TAG, "Firestore Error: ${payload.toString()}")
    return RuntimeException(payload.toString(), error)
}
