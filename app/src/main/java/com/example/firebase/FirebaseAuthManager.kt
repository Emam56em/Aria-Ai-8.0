package com.example.firebase

import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val TAG = "FirebaseAuthManager"

class FirebaseAuthManager(appContext: Context) {
    private val context = appContext.applicationContext

    val auth: FirebaseAuth by lazy {
        FirebaseDiagnostics.ensureFirebaseReady(context)
        FirebaseAuth.getInstance()
    }

    val firestore: FirebaseFirestore by lazy {
        FirebaseDiagnostics.ensureFirebaseReady(context)
        val dbId = context.getString(R.string.firestore_database_id)
        FirebaseFirestore.getInstance(dbId)
    }

    val authUserFlow: Flow<FirebaseUser?> = callbackFlow {
        val firebaseAuth = auth
        val listener = FirebaseAuth.AuthStateListener { instance ->
            trySend(instance.currentUser)
        }
        trySend(firebaseAuth.currentUser)
        firebaseAuth.addAuthStateListener(listener)
        awaitClose {
            firebaseAuth.removeAuthStateListener(listener)
        }
    }

    suspend fun attemptAutoSignIn(activityContext: Context) {
        if (auth.currentUser != null) return
        try {
            val serverClientId = activityContext.getString(R.string.default_web_client_id)
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(true)
                .setServerClientId(serverClientId)
                .setAutoSelectEnabled(true)
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()

            val credentialManager = CredentialManager.create(activityContext)
            val result = credentialManager.getCredential(
                request = request,
                context = activityContext
            )
            val googleCredential = GoogleIdTokenCredential.createFrom(result.credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCredential.idToken, null)
            auth.signInWithCredential(firebaseCred).await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: NoCredentialException) {
            Log.d(TAG, "No authorized Google credentials cached yet for auto sign-in.")
        } catch (e: GetCredentialCancellationException) {
            Log.d(TAG, "User dismissed auto sign-in prompt.")
        } catch (e: GetCredentialException) {
            Log.w(TAG, "Auto sign-in skipped: ${e.type} - ${e.message}")
        } catch (e: Exception) {
            Log.w(TAG, "Auto sign-in failed silently", e)
        }
    }

    suspend fun signInWithGoogle(activityContext: Context): Result<FirebaseUser> {
        return try {
            val serverClientId = activityContext.getString(R.string.default_web_client_id)
            val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(serverClientId)
                .build()

            val request = GetCredentialRequest.Builder()
                .addCredentialOption(signInWithGoogleOption)
                .build()

            val credentialManager = CredentialManager.create(activityContext)
            val result = credentialManager.getCredential(
                request = request,
                context = activityContext
            )
            val googleCredential = GoogleIdTokenCredential.createFrom(result.credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCredential.idToken, null)
            val authResult = auth.signInWithCredential(firebaseCred).await()
            val signedInUser = authResult.user
                ?: return Result.failure(IllegalStateException("Google Sign-In completed without a Firebase user."))
            Result.success(signedInUser)
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialCancellationException) {
            Result.failure(
                IllegalStateException("সাইন-ইন বাতিল করা হয়েছে। / Google Sign-In was cancelled.", e)
            )
        } catch (e: GetCredentialException) {
            Log.e(TAG, "CredentialManager error: ${e.type} - ${e.message}", e)
            Result.failure(
                IllegalStateException(
                    "Google সাইন-ইন ব্যর্থ হয়েছে (${e.type})। অনুগ্রহ করে Play Services ও নেটওয়ার্ক দেখে পুনরায় চেষ্টা করুন।",
                    e
                )
            )
        } catch (e: Exception) {
            Log.e(TAG, "Google sign-in failed", e)
            Result.failure(
                IllegalStateException(
                    e.localizedMessage ?: "Google Sign-In failed. Please try again.",
                    e
                )
            )
        }
    }

    suspend fun signOut(activityContext: Context) {
        withContext(NonCancellable) {
            runCatching { auth.signOut() }
            runCatching {
                CredentialManager.create(activityContext)
                    .clearCredentialState(ClearCredentialStateRequest())
            }
        }
    }
}
