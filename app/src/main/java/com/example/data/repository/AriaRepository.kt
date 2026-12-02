package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.data.ai.AriaStudioAiService
import com.example.data.local.AriaDatabase
import com.example.data.local.AriaPreferencesStore
import com.example.data.local.CachedMemoryEntity
import com.example.data.local.CachedMessageEntity
import com.example.domain.GreetingEngine
import com.example.firebase.FirebaseAuthManager
import com.example.firebase.FirebaseDiagnostics
import com.example.firebase.FirestoreOperationType
import com.example.firebase.handleFirestoreError
import com.example.model.AiChatModelOption
import com.example.model.AssistantMemory
import com.example.model.ChatMessage
import com.example.model.DecisionRecord
import com.example.model.FirestoreChatMessage
import com.example.model.FirestoreDecision
import com.example.model.FirestoreMemory
import com.example.model.FirestoreUserProfile
import com.example.model.GreetingPeriod
import com.example.model.GroundingSource
import com.example.model.LanguageMode
import com.example.model.LanguageTag
import com.example.model.MemoryCategory
import com.example.model.MessageRole
import com.example.model.MessageStatus
import com.example.model.UserProfile
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestOptions
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.TextPart
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import java.io.IOException
import java.net.ConnectException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "AriaRepository"
private const val GEMINI_FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val GEMINI_ENDPOINT_HOST = "firebasevertexai.googleapis.com"
private const val GEMINI_ENDPOINT_URI = "https://firebasevertexai.googleapis.com"

private const val PRIMARY_REQUEST_TIMEOUT_MS = 28_000L
private const val FALLBACK_REQUEST_TIMEOUT_MS = 20_000L
private const val STREAM_FIRST_CHUNK_TIMEOUT_MS = 15_000L
private const val STREAM_TOTAL_TIMEOUT_MS = 50_000L
private const val UNARY_FALLBACK_TIMEOUT_MS = 35_000L
private const val SECONDARY_FALLBACK_TIMEOUT_MS = 25_000L
private const val REACHABILITY_PROBE_TIMEOUT_MS = 4_000L
private const val APP_CHECK_WARMUP_TIMEOUT_MS = 8_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

private data class ModelCacheKey(
    val modelName: String,
    val thinkingLevel: ThinkingLevel,
    val systemPromptHash: Int,
    val useSearch: Boolean,
    val useMaps: Boolean,
    val requestTimeoutMs: Long
)

private enum class NetworkCheckResult {
    AVAILABLE_VALIDATED,
    AVAILABLE_UNVALIDATED,
    NO_INTERNET_CAPABILITY
}

class AriaRepository(
    private val userId: String,
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth,
    private val localDb: AriaDatabase,
    private val prefsStore: AriaPreferencesStore,
    private val appContext: Context? = null,
    val studioAiService: AriaStudioAiService = AriaStudioAiService(appContext)
) {
    constructor(context: Context, userId: String) : this(
        userId = userId,
        firestore = FirebaseAuthManager(context.applicationContext).firestore,
        auth = FirebaseAuthManager(context.applicationContext).auth,
        localDb = AriaDatabase.getInstance(context.applicationContext),
        prefsStore = AriaPreferencesStore(context.applicationContext),
        appContext = context.applicationContext
    )

    private val firebaseAi by lazy { Firebase.ai }
    private val modelCache = ConcurrentHashMap<ModelCacheKey, GenerativeModel>()

    private fun userDocRef() = firestore.collection("users").document(userId)
    private fun messagesCollection() = userDocRef().collection("messages")
    private fun memoriesCollection() = userDocRef().collection("memories")
    private fun decisionsCollection() = userDocRef().collection("decisions")

    private fun getOrCreateModel(
        option: AiChatModelOption,
        useSearch: Boolean,
        useMaps: Boolean,
        systemPrompt: String,
        requestTimeoutMs: Long
    ): GenerativeModel {
        val key = ModelCacheKey(
            modelName = option.modelId,
            thinkingLevel = option.thinkingLevel,
            systemPromptHash = systemPrompt.hashCode(),
            useSearch = useSearch,
            useMaps = useMaps,
            requestTimeoutMs = requestTimeoutMs
        )
        return modelCache.getOrPut(key) {
            if (!useSearch && !useMaps) {
                firebaseAi.generativeModel(
                    modelName = option.modelId,
                    generationConfig = generationConfig {
                        temperature = if (option == AiChatModelOption.DEEP) 0.5f else 0.7f
                        thinkingConfig = thinkingConfig {
                            this.thinkingLevel = option.thinkingLevel
                        }
                    },
                    systemInstruction = content { text(systemPrompt) },
                    requestOptions = RequestOptions(timeoutInMillis = requestTimeoutMs)
                )
            } else {
                studioAiService.createGroundedChatModel(
                    option = option,
                    systemPrompt = systemPrompt,
                    useSearch = useSearch,
                    useMaps = useMaps,
                    requestTimeoutMs = requestTimeoutMs
                )
            }
        }
    }

    private fun inspectNetworkState(): NetworkCheckResult {
        val ctx = appContext ?: return NetworkCheckResult.AVAILABLE_VALIDATED
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkCheckResult.AVAILABLE_VALIDATED
        val network = cm.activeNetwork ?: return NetworkCheckResult.NO_INTERNET_CAPABILITY
        val capabilities = cm.getNetworkCapabilities(network) ?: return NetworkCheckResult.NO_INTERNET_CAPABILITY
        if (!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) {
            return NetworkCheckResult.NO_INTERNET_CAPABILITY
        }
        val isValidated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return if (isValidated) {
            NetworkCheckResult.AVAILABLE_VALIDATED
        } else {
            NetworkCheckResult.AVAILABLE_UNVALIDATED
        }
    }

    private suspend fun verifyEndpointReachability(networkState: NetworkCheckResult): String? {
        return withContext(Dispatchers.IO) {
            withTimeoutOrNull(REACHABILITY_PROBE_TIMEOUT_MS) {
                try {
                    val proxies = runCatching {
                        ProxySelector.getDefault().select(URI(GEMINI_ENDPOINT_URI))
                    }.getOrDefault(emptyList())
                    val usesHttpProxy = proxies.any { it.type() != Proxy.Type.DIRECT }

                    if (usesHttpProxy) {
                        val proxyAddr = proxies.firstOrNull { it.type() != Proxy.Type.DIRECT }?.address()
                        if (proxyAddr != null) {
                            Socket().use { socket ->
                                socket.connect(proxyAddr, 2_500)
                            }
                        }
                        return@withTimeoutOrNull null
                    }

                    val addresses = InetAddress.getAllByName(GEMINI_ENDPOINT_HOST)
                        .sortedBy { if (it is Inet4Address) 0 else 1 }

                    var lastConnectError: Exception? = null
                    for (addr in addresses.take(3)) {
                        try {
                            Socket().use { socket ->
                                socket.connect(InetSocketAddress(addr, 443), 2_200)
                            }
                            return@withTimeoutOrNull null
                        } catch (e: IOException) {
                            lastConnectError = e
                        }
                    }

                    val msg = "TCP 443 unreachable (${lastConnectError?.javaClass?.simpleName}: ${lastConnectError?.message})"
                    if (networkState == NetworkCheckResult.AVAILABLE_UNVALIDATED) {
                        msg
                    } else {
                        Log.w(TAG, "Validated network TCP probe failed ($msg); proceeding to Firebase AI client")
                        null
                    }
                } catch (e: UnknownHostException) {
                    "DNS resolution failed for $GEMINI_ENDPOINT_HOST"
                } catch (e: Exception) {
                    if (networkState == NetworkCheckResult.AVAILABLE_UNVALIDATED) {
                        "${e.javaClass.simpleName}: ${e.message}"
                    } else {
                        null
                    }
                }
            } ?: if (networkState == NetworkCheckResult.AVAILABLE_UNVALIDATED) {
                "Network unvalidated and reachability probe timed out after ${REACHABILITY_PROBE_TIMEOUT_MS}ms"
            } else {
                null
            }
        }
    }

    suspend fun warmUpAppCheck() {
        withContext(Dispatchers.IO) {
            withTimeoutOrNull(APP_CHECK_WARMUP_TIMEOUT_MS) {
                try {
                    FirebaseDiagnostics.ensureFirebaseReady(appContext)
                    val token = suspendCancellableCoroutine<String?> { cont ->
                        FirebaseAppCheck.getInstance().getAppCheckToken(false)
                            .addOnSuccessListener { result ->
                                FirebaseDiagnostics.recordAppCheckTokenStatus("Verified")
                                if (cont.isActive) cont.resume(result?.token)
                            }
                            .addOnFailureListener { e ->
                                val msg = e.localizedMessage ?: e::class.java.simpleName
                                Log.w(TAG, "App Check warm-up failed: $msg")
                                FirebaseDiagnostics.recordAppCheckTokenStatus("Token check failed", msg)
                                if (cont.isActive) cont.resume(null)
                            }
                    }
                    if (!token.isNullOrBlank()) {
                        Log.d(TAG, "App Check token pre-warmed successfully.")
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val msg = e.localizedMessage ?: e::class.java.simpleName
                    Log.w(TAG, "App Check warm-up skipped: $msg")
                    FirebaseDiagnostics.recordAppCheckTokenStatus("Unavailable", msg)
                }
            }
        }
    }

    suspend fun ensureUserProfileInitialized(defaultDisplayName: String? = null) {
        val path = "users/$userId"
        try {
            val snap = userDocRef().get().await()
            if (!snap.exists()) {
                val localProfile = prefsStore.userProfileFlow.first()
                val resolvedName = defaultDisplayName?.trim()?.takeIf { it.isNotBlank() }
                    ?: localProfile.displayName.ifBlank { "Boss" }
                val payload = mapOf(
                    "userId" to userId,
                    "displayName" to resolvedName.take(80),
                    "preferredLanguage" to localProfile.languageModeEnum().name,
                    "timezoneId" to localProfile.timezoneId.take(64),
                    "ttsEnabled" to localProfile.ttsEnabled,
                    "autoSpeakVoice" to localProfile.autoSpeakVoice,
                    "speechRate" to localProfile.speechRate.coerceIn(0.5, 1.5),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                userDocRef().set(payload).await()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, FirestoreOperationType.CREATE, path, auth)
        }
    }

    fun observeUserProfile(): Flow<UserProfile> = callbackFlow {
        val path = "users/$userId"
        val registration = userDocRef().addSnapshotListener { snapshot, error ->
            try {
                if (error != null) {
                    handleFirestoreError(error, FirestoreOperationType.GET, path, auth)
                    close(error)
                    return@addSnapshotListener
                }
                if (snapshot != null && snapshot.exists()) {
                    val dto = snapshot.toObject(
                        FirestoreUserProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    if (dto != null) {
                        trySend(dto.toDomain(userId))
                    }
                } else {
                    trySend(UserProfile(userId = userId))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleFirestoreError(e, FirestoreOperationType.GET, path, auth)
                close(e)
            }
        }
        awaitClose { registration.remove() }
    }

    suspend fun setLanguageMode(mode: LanguageMode): Result<Unit> = try {
        prefsStore.setLanguageMode(mode)
        val path = "users/$userId"
        val snap = userDocRef().get().await()
        if (snap.exists()) {
            userDocRef().update(
                mapOf(
                    "preferredLanguage" to mode.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            ensureUserProfileInitialized()
            userDocRef().update(
                mapOf(
                    "preferredLanguage" to mode.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, FirestoreOperationType.UPDATE, "users/$userId", auth))
    }

    suspend fun updateUserProfile(
        displayName: String,
        preferredLanguage: LanguageMode,
        timezoneId: String,
        ttsEnabled: Boolean,
        autoSpeakVoice: Boolean,
        speechRate: Double
    ): Result<Unit> = try {
        val cleanName = displayName.trim().ifBlank { "Boss" }.take(80)
        val cleanTz = timezoneId.trim().ifBlank { GreetingEngine.BANGLADESH_TIMEZONE_ID }.take(64)
        val cleanRate = speechRate.coerceIn(0.5, 1.5)

        prefsStore.saveUserProfile(
            displayName = cleanName,
            preferredLanguage = preferredLanguage,
            timezoneId = cleanTz,
            ttsEnabled = ttsEnabled,
            autoSpeakVoice = autoSpeakVoice,
            speechRate = cleanRate
        )

        val snap = userDocRef().get().await()
        if (snap.exists()) {
            userDocRef().update(
                mapOf(
                    "displayName" to cleanName,
                    "preferredLanguage" to preferredLanguage.name,
                    "timezoneId" to cleanTz,
                    "ttsEnabled" to ttsEnabled,
                    "autoSpeakVoice" to autoSpeakVoice,
                    "speechRate" to cleanRate,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        } else {
            userDocRef().set(
                mapOf(
                    "userId" to userId,
                    "displayName" to cleanName,
                    "preferredLanguage" to preferredLanguage.name,
                    "timezoneId" to cleanTz,
                    "ttsEnabled" to ttsEnabled,
                    "autoSpeakVoice" to autoSpeakVoice,
                    "speechRate" to cleanRate,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, FirestoreOperationType.WRITE, "users/$userId", auth))
    }

    fun observeMessages(): Flow<List<ChatMessage>> = callbackFlow {
        val path = "users/$userId/messages"
        val registration = messagesCollection()
            .orderBy("createdAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snapshot, error ->
                try {
                    if (error != null) {
                        handleFirestoreError(error, FirestoreOperationType.LIST, path, auth)
                        close(error)
                        return@addSnapshotListener
                    }
                    val messages = snapshot?.documents?.mapNotNull { doc ->
                        doc.toObject(
                            FirestoreChatMessage::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )?.toDomain()
                    }.orEmpty()
                    trySend(messages)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, FirestoreOperationType.LIST, path, auth)
                    close(e)
                }
            }
        awaitClose { registration.remove() }
    }

    fun observeMemories(): Flow<List<AssistantMemory>> = callbackFlow {
        val path = "users/$userId/memories"
        val registration = memoriesCollection()
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                try {
                    if (error != null) {
                        handleFirestoreError(error, FirestoreOperationType.LIST, path, auth)
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { doc ->
                        doc.toObject(
                            FirestoreMemory::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )?.toDomain()
                    }.orEmpty()
                        .sortedWith(compareByDescending<AssistantMemory> { it.pinned }.thenByDescending { it.updatedAtMillis })
                    trySend(list)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, FirestoreOperationType.LIST, path, auth)
                    close(e)
                }
            }
        awaitClose { registration.remove() }
    }

    fun observeDecisions(): Flow<List<DecisionRecord>> = callbackFlow {
        val path = "users/$userId/decisions"
        val registration = decisionsCollection()
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, error ->
                try {
                    if (error != null) {
                        handleFirestoreError(error, FirestoreOperationType.LIST, path, auth)
                        close(error)
                        return@addSnapshotListener
                    }
                    val list = snapshot?.documents?.mapNotNull { doc ->
                        doc.toObject(
                            FirestoreDecision::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )?.toDomain()
                    }.orEmpty()
                    trySend(list)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    handleFirestoreError(e, FirestoreOperationType.LIST, path, auth)
                    close(e)
                }
            }
        awaitClose { registration.remove() }
    }

    suspend fun saveMessage(message: ChatMessage): Result<String> = try {
        val now = System.currentTimeMillis()
        val msgId = message.id.ifBlank { UUID.randomUUID().toString() }
        val cleanContent = message.content.trim().take(16000)
        val encodedSources = GroundingSource.encodeList(message.sources)
        val greetingPeriod = message.greetingPeriodEnum().name

        localDb.messageCacheDao().insertMessage(
            CachedMessageEntity(
                id = msgId,
                userId = userId,
                role = message.roleEnum().name,
                content = cleanContent,
                languageTag = message.languageTagEnum().name,
                greetingPeriod = greetingPeriod,
                status = message.statusEnum().name,
                sourcesJson = encodedSources,
                createdAtMillis = if (message.createdAtMillis > 0) message.createdAtMillis else now,
                updatedAtMillis = now
            )
        )

        val payload = hashMapOf<String, Any?>(
            "userId" to userId,
            "role" to message.roleEnum().name,
            "content" to cleanContent,
            "languageTag" to message.languageTagEnum().name,
            "greetingPeriod" to greetingPeriod,
            "status" to message.statusEnum().name,
            "sourcesJson" to encodedSources.takeIf { it.isNotBlank() },
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        ).filterValues { it != null }

        messagesCollection().document(msgId).set(payload).await()
        Result.success(msgId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, FirestoreOperationType.CREATE, "users/$userId/messages", auth))
    }

    suspend fun clearConversationHistory(): Result<Unit> = try {
        localDb.messageCacheDao().deleteForUser(userId)
        val snap = messagesCollection().get().await()
        if (!snap.isEmpty) {
            val chunks = snap.documents.chunked(400)
            for (chunk in chunks) {
                val batch = firestore.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
        }
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, FirestoreOperationType.DELETE, "users/$userId/messages", auth))
    }

    suspend fun addMemory(
        category: MemoryCategory,
        title: String,
        content: String,
        pinned: Boolean
    ): Result<Unit> = try {
        val cleanTitle = title.trim().take(120)
        val cleanContent = content.trim().take(2000)
        require(cleanTitle.isNotBlank() && cleanContent.isNotBlank()) {
            "Memory title and content must not be empty."
        }
        val memId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        localDb.memoryCacheDao().insertMemory(
            CachedMemoryEntity(
                id = memId,
                userId = userId,
                category = category.name,
                title = cleanTitle,
                content = cleanContent,
                pinned = pinned,
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )
        memoriesCollection().document(memId).set(
            mapOf(
                "userId" to userId,
                "category" to category.name,
                "title" to cleanTitle,
                "content" to cleanContent,
                "pinned" to pinned,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, FirestoreOperationType.CREATE, "users/$userId/memories", auth))
    }

    suspend fun updateMemory(
        memoryId: String,
        category: MemoryCategory,
        title: String,
        content: String,
        pinned: Boolean
    ): Result<Unit> = try {
        require(memoryId.isNotBlank()) { "Memory ID cannot be blank" }
        val cleanTitle = title.trim().take(120)
        val cleanContent = content.trim().take(2000)
        require(cleanTitle.isNotBlank() && cleanContent.isNotBlank()) {
            "Memory title and content must not be empty."
        }
        localDb.memoryCacheDao().updateMemory(
            id = memoryId,
            category = category.name,
            title = cleanTitle,
            content = cleanContent,
            pinned = pinned,
            updatedAtMillis = System.currentTimeMillis()
        )
        memoriesCollection().document(memoryId).update(
            mapOf(
                "category" to category.name,
                "title" to cleanTitle,
                "content" to cleanContent,
                "pinned" to pinned,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, FirestoreOperationType.UPDATE, "users/$userId/memories/$memoryId", auth))
    }

    suspend fun toggleMemoryPin(memoryId: String, pinned: Boolean): Result<Unit> = try {
        require(memoryId.isNotBlank()) { "Memory ID cannot be blank" }
        localDb.memoryCacheDao().updateMemoryPinned(
            id = memoryId,
            pinned = pinned,
            updatedAtMillis = System.currentTimeMillis()
        )
        memoriesCollection().document(memoryId).update(
            mapOf(
                "pinned" to pinned,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, FirestoreOperationType.UPDATE, "users/$userId/memories/$memoryId", auth))
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> = try {
        require(memoryId.isNotBlank()) { "Memory ID cannot be blank" }
        localDb.memoryCacheDao().deleteById(memoryId)
        memoriesCollection().document(memoryId).delete().await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, FirestoreOperationType.DELETE, "users/$userId/memories/$memoryId", auth))
    }

    suspend fun saveDecisionRecord(record: DecisionRecord): Result<DecisionRecord> = try {
        val decId = record.id.ifBlank { UUID.randomUUID().toString() }
        val payload = mapOf(
            "userId" to userId,
            "topic" to record.topic.trim().take(500),
            "verdict" to record.verdict,
            "category" to record.category.trim().ifBlank { "General" }.take(80),
            "score" to record.score.coerceIn(0, 100),
            "summary" to record.summary.trim().ifBlank { "Evaluated." }.take(4000),
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
        decisionsCollection().document(decId).set(payload).await()
        Result.success(record.copy(id = decId, userId = userId))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, FirestoreOperationType.CREATE, "users/$userId/decisions", auth))
    }

    suspend fun deleteDecisionRecord(decisionId: String): Result<Unit> = try {
        require(decisionId.isNotBlank()) { "Decision ID cannot be blank" }
        decisionsCollection().document(decisionId).delete().await()
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(handleFirestoreError(e, FirestoreOperationType.DELETE, "users/$userId/decisions/$decisionId", auth))
    }

    suspend fun generateAriaReplyStream(
        prompt: String,
        historyMessages: List<ChatMessage>,
        memories: List<AssistantMemory>,
        profile: UserProfile,
        modelOption: AiChatModelOption = AiChatModelOption.BALANCED,
        useSearchGrounding: Boolean = false,
        useMapsGrounding: Boolean = false,
        onChunk: (String) -> Unit
    ): Result<ChatMessage> {
        return try {
            val cleanPrompt = prompt.trim()
            require(cleanPrompt.isNotBlank()) { "Prompt cannot be empty." }

            val networkState = inspectNetworkState()
            if (networkState == NetworkCheckResult.NO_INTERNET_CAPABILITY) {
                return Result.failure(
                    IllegalStateException(
                        "ডিভাইসে ইন্টারনেট সংযোগ চালু নেই। অনুগ্রহ করে Wi-Fi বা মোবাইল ডেটা চালু করে পুনরায় চেষ্টা করুন। / No internet connection."
                    )
                )
            }

            val reachabilityIssue = verifyEndpointReachability(networkState)
            if (reachabilityIssue != null) {
                Log.e(TAG, "Endpoint reachability pre-check failed: $reachabilityIssue")
                return Result.failure(
                    IllegalStateException(
                        "ইন্টারনেট বা Google AI সার্ভারে সংযোগ পাওয়া যাচ্ছে না ($reachabilityIssue)। অনুগ্রহ করে ডিভাইস/এমুলেটরের নেটওয়ার্ক সংযোগ পরীক্ষা করুন। / Cannot reach Gemini server ($reachabilityIssue)."
                    )
                )
            }

            FirebaseDiagnostics.ensureFirebaseReady(appContext)

            val greeting = GreetingEngine.currentGreeting(profile.timezoneId)
            val activeMemories = memories
                .sortedWith(compareByDescending<AssistantMemory> { it.pinned })
                .take(12)
                .joinToString("\n") { mem ->
                    "- [${mem.category}] ${mem.title}: ${mem.content}"
                }

            val systemPrompt = GreetingEngine.buildAriaSystemPrompt(
                userName = profile.displayName,
                preferredLanguage = profile.languageModeEnum(),
                greeting = greeting,
                memoriesSummary = activeMemories
            )

            val primaryModel = getOrCreateModel(
                option = modelOption,
                useSearch = useSearchGrounding,
                useMaps = useMapsGrounding,
                systemPrompt = systemPrompt,
                requestTimeoutMs = PRIMARY_REQUEST_TIMEOUT_MS
            )

            val sanitizedHistory = sanitizeChatHistory(historyMessages)
            val chatHistory: List<Content> = sanitizedHistory.map { msg ->
                val roleName = if (msg.roleEnum() == MessageRole.USER) "user" else "model"
                content(roleName) { text(msg.content) }
            }

            val (finalText, sources) = withContext(Dispatchers.IO) {
                executeWithStreamAndFallbacks(
                    primaryModel = primaryModel,
                    useSearch = useSearchGrounding,
                    useMaps = useMapsGrounding,
                    systemPrompt = systemPrompt,
                    chatHistory = chatHistory,
                    cleanPrompt = cleanPrompt,
                    onChunk = onChunk
                )
            }

            if (finalText.isBlank()) {
                return Result.failure(IllegalStateException("Aria received an empty response from Gemini."))
            }

            val replyTag = GreetingEngine.detectLanguageTag(finalText)
            val assistantMsg = ChatMessage(
                id = UUID.randomUUID().toString(),
                userId = userId,
                role = MessageRole.ASSISTANT.name,
                content = finalText,
                languageTag = replyTag.name,
                greetingPeriod = GreetingPeriod.NONE.name,
                status = MessageStatus.SENT.name,
                sources = sources,
                createdAtMillis = System.currentTimeMillis(),
                updatedAtMillis = System.currentTimeMillis()
            )
            saveMessage(assistantMsg)
            Result.success(assistantMsg)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "Gemini request timed out", e)
            Result.failure(
                IllegalStateException(
                    "উত্তর আসতে সময় বেশি লাগছে। অনুগ্রহ করে নেটওয়ার্ক দেখে পুনরায় চেষ্টা করুন। / Response timed out. Please check your connection and retry.",
                    e
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val detail = formatDetailedError(e)
            Log.e(TAG, "Firebase AI generation failed: $detail", e)
            val lower = detail.lowercase()
            val userMessage = when {
                "firebaseapp" in lower || "google_app_id" in lower ->
                    "Firebase ঠিকভাবে ইনিশিয়ালাইজ হয়নি ($detail)।"
                "app check" in lower || "attestation" in lower || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(lower) && "403" in lower ->
                    "Firebase App Check যাচাইকরণ ব্যর্থ হয়েছে ($detail)।"
                else ->
                    "উত্তর তৈরি করা যায়নি ($detail)। অনুগ্রহ করে নেটওয়ার্ক দেখে পুনরায় চেষ্টা করুন।"
            }
            Result.failure(IllegalStateException(userMessage, e))
        }
    }

    private fun isTransientAiFailure(error: Throwable): Boolean {
        if (error is RequestTimeoutException || error is QuotaExceededException) {
            return true
        }
        if (error is ServerException) {
            val message = error.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private fun isNonRetryableClientError(error: Throwable): Boolean {
        if (error is IllegalStateException && (error.message.orEmpty().contains("FirebaseApp") || error.message.orEmpty().contains("google_app_id"))) {
            return true
        }
        if (error is ServerException) {
            val message = error.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return true
            }
        }
        return false
    }

    private fun isDirectNetworkFailure(error: Throwable): Boolean {
        var current: Throwable? = error
        while (current != null) {
            if (current is UnknownHostException ||
                current is ConnectException ||
                current is NoRouteToHostException ||
                current is SocketTimeoutException
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }

    private fun formatDetailedError(error: Throwable): String {
        val parts = mutableListOf<String>()
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 3) {
            val name = current::class.java.simpleName
            val msg = current.localizedMessage?.trim().orEmpty()
            if (msg.isNotBlank()) parts.add("$name: $msg") else parts.add(name)
            current = current.cause
            depth++
        }
        return parts.joinToString(" <- ").take(220)
    }

    private suspend fun executeWithStreamAndFallbacks(
        primaryModel: GenerativeModel,
        useSearch: Boolean,
        useMaps: Boolean,
        systemPrompt: String,
        chatHistory: List<Content>,
        cleanPrompt: String,
        onChunk: (String) -> Unit
    ): Pair<String, List<GroundingSource>> {
        val accumulated = StringBuilder()
        val collectedSources = LinkedHashMap<String, GroundingSource>()
        val receivedAnyChunk = AtomicBoolean(false)
        var streamNeedsUnaryFallback = false
        var primaryError: Exception? = null

        class StreamStallException : RuntimeException("Stream did not emit first chunk in time")

        try {
            val chat = primaryModel.startChat(history = chatHistory)
            withTimeout(STREAM_TOTAL_TIMEOUT_MS) {
                coroutineScope {
                    val firstChunkGuard = launch {
                        delay(STREAM_FIRST_CHUNK_TIMEOUT_MS)
                        if (!receivedAnyChunk.get()) {
                            throw StreamStallException()
                        }
                    }
                    try {
                        chat.sendMessageStream(cleanPrompt).collect { chunk ->
                            studioAiService.extractGroundingSources(chunk).forEach { src ->
                                collectedSources.putIfAbsent(src.uri, src)
                            }
                            val delta = chunk.text.orEmpty()
                            if (delta.isNotEmpty()) {
                                if (receivedAnyChunk.compareAndSet(false, true)) {
                                    firstChunkGuard.cancel()
                                }
                                accumulated.append(delta)
                                withContext(Dispatchers.Main) {
                                    onChunk(accumulated.toString())
                                }
                            }
                        }
                    } finally {
                        firstChunkGuard.cancel()
                    }
                }
            }
        } catch (e: StreamStallException) {
            Log.w(TAG, "Stream stalled before first chunk; trying unary sendMessage", e)
            streamNeedsUnaryFallback = true
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (!receivedAnyChunk.get()) {
                primaryError = e
                streamNeedsUnaryFallback = true
            } else {
                throw e
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isDirectNetworkFailure(e) || isNonRetryableClientError(e)) throw e
            if (!receivedAnyChunk.get() && (isTransientAiFailure(e) || e.message.orEmpty().isNotBlank())) {
                primaryError = e
                streamNeedsUnaryFallback = true
            } else {
                throw e
            }
        }

        if (!streamNeedsUnaryFallback && accumulated.isNotBlank()) {
            return accumulated.toString().trim() to collectedSources.values.toList()
        }

        try {
            val unaryChat = primaryModel.startChat(history = chatHistory)
            val response = withTimeout(UNARY_FALLBACK_TIMEOUT_MS) {
                unaryChat.sendMessage(cleanPrompt)
            }
            val text = extractResponseText(response)
            val sources = studioAiService.extractGroundingSources(response)
            if (text.isNotBlank()) {
                withContext(Dispatchers.Main) { onChunk(text) }
                return text to sources
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (primaryError == null) primaryError = e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isDirectNetworkFailure(e) || isNonRetryableClientError(e)) throw e
            if (primaryError == null) primaryError = e
        }

        try {
            val fallbackModel = getOrCreateModel(
                option = AiChatModelOption.FAST,
                useSearch = useSearch,
                useMaps = useMaps,
                systemPrompt = systemPrompt,
                requestTimeoutMs = FALLBACK_REQUEST_TIMEOUT_MS
            )
            val fallbackChat = fallbackModel.startChat(history = chatHistory)
            val response = withTimeout(SECONDARY_FALLBACK_TIMEOUT_MS) {
                fallbackChat.sendMessage(cleanPrompt)
            }
            val text = extractResponseText(response)
            val sources = studioAiService.extractGroundingSources(response)
            if (text.isNotBlank()) {
                withContext(Dispatchers.Main) { onChunk(text) }
                return text to sources
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            throw primaryError ?: e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Fallback model $GEMINI_FALLBACK_MODEL_NAME failed", e)
            throw primaryError ?: e
        }

        throw primaryError ?: IllegalStateException("Gemini returned an empty response.")
    }

    private fun extractResponseText(response: com.google.firebase.ai.type.GenerateContentResponse): String {
        val direct = response.text?.trim().orEmpty()
        if (direct.isNotBlank()) return direct
        return response.candidates
            .firstOrNull()
            ?.content
            ?.parts
            ?.filterIsInstance<TextPart>()
            ?.joinToString(separator = "") { it.text }
            ?.trim()
            .orEmpty()
    }

    suspend fun seedInitialGreetingIfNeeded(profile: UserProfile): Result<Unit> {
        return try {
            val existing = messagesCollection().limit(1).get().await()
            if (!existing.isEmpty) return Result.success(Unit)

            val greeting = GreetingEngine.currentGreeting(profile.timezoneId)
            val mode = profile.languageModeEnum()
            val greetingText = greeting.textFor(mode)
            val tag = if (mode == LanguageMode.EN) LanguageTag.EN else LanguageTag.BN

            val msg = ChatMessage(
                id = UUID.randomUUID().toString(),
                userId = userId,
                role = MessageRole.ASSISTANT.name,
                content = greetingText,
                languageTag = tag.name,
                greetingPeriod = greeting.period.name,
                status = MessageStatus.SENT.name,
                createdAtMillis = System.currentTimeMillis(),
                updatedAtMillis = System.currentTimeMillis()
            )
            saveMessage(msg).map { Unit }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Could not seed initial greeting", e)
            Result.failure(e)
        }
    }

    companion object {
        fun sanitizeChatHistory(historyMessages: List<ChatMessage>, maxMessages: Int = 18): List<ChatMessage> {
            val valid = historyMessages
                .filter { it.statusEnum() == MessageStatus.SENT && it.content.isNotBlank() }
                .takeLast(maxMessages)

            val alternating = mutableListOf<ChatMessage>()
            for (msg in valid) {
                val role = msg.roleEnum()
                if (alternating.isEmpty()) {
                    if (role == MessageRole.USER) {
                        alternating.add(msg)
                    }
                } else {
                    val lastRole = alternating.last().roleEnum()
                    if (role != lastRole) {
                        alternating.add(msg)
                    } else {
                        alternating[alternating.lastIndex] = msg
                    }
                }
            }
            if (alternating.lastOrNull()?.roleEnum() == MessageRole.USER) {
                alternating.removeAt(alternating.lastIndex)
            }
            return alternating
        }
    }
}
