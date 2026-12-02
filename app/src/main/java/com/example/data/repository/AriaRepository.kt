package com.example.data.repository

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import com.example.data.local.AriaDatabase
import com.example.data.local.AriaPreferencesStore
import com.example.data.local.CachedMemoryEntity
import com.example.data.local.CachedMessageEntity
import com.example.domain.GreetingEngine
import com.example.model.AssistantMemory
import com.example.model.ChatMessage
import com.example.model.GreetingPeriod
import com.example.model.LanguageMode
import com.example.model.LanguageTag
import com.example.model.MemoryCategory
import com.example.model.MessageRole
import com.example.model.MessageStatus
import com.example.model.UserProfile
import com.example.firebase.FirebaseDiagnostics
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "AriaRepository"
private const val GEMINI_MODEL_NAME = "gemini-4-hydrogen"
private const val GEMINI_FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val GEMINI_ENDPOINT_HOST = "firebasevertexai.googleapis.com"
private const val GEMINI_ENDPOINT_URI = "https://firebasevertexai.googleapis.com"

// Ktor/HTTP request timeout MUST be strictly shorter than outer coroutine withTimeout windows
// so real HTTP/socket errors surface cleanly instead of generic TimeoutCancellationException.
private const val PRIMARY_REQUEST_TIMEOUT_MS = 28_000L
private const val FALLBACK_REQUEST_TIMEOUT_MS = 20_000L
private const val STREAM_FIRST_CHUNK_TIMEOUT_MS = 15_000L
private const val STREAM_TOTAL_TIMEOUT_MS = 50_000L
private const val UNARY_FALLBACK_TIMEOUT_MS = 35_000L
private const val SECONDARY_FALLBACK_TIMEOUT_MS = 25_000L
private const val REACHABILITY_PROBE_TIMEOUT_MS = 4_000L
private const val APP_CHECK_WARMUP_TIMEOUT_MS = 8_000L
private const val LOCAL_USER_ID = "local_user"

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
    val requestTimeoutMs: Long
)

private enum class NetworkCheckResult {
    AVAILABLE_VALIDATED,
    AVAILABLE_UNVALIDATED,
    NO_INTERNET_CAPABILITY
}

class AriaRepository(
    private val localDb: AriaDatabase,
    private val prefsStore: AriaPreferencesStore,
    private val appContext: Context? = null
) {
    constructor(context: Context) : this(
        localDb = AriaDatabase.getInstance(context.applicationContext),
        prefsStore = AriaPreferencesStore(context.applicationContext),
        appContext = context.applicationContext
    )

    // Lazy initialization so Firebase.ai is never evaluated before configureAppCheck() runs.
    private val firebaseAi by lazy { Firebase.ai }
    private val modelCache = ConcurrentHashMap<ModelCacheKey, GenerativeModel>()

    private fun getOrCreateModel(
        modelName: String,
        thinkingLevel: ThinkingLevel,
        systemPrompt: String,
        requestTimeoutMs: Long
    ): GenerativeModel {
        val key = ModelCacheKey(
            modelName = modelName,
            thinkingLevel = thinkingLevel,
            systemPromptHash = systemPrompt.hashCode(),
            requestTimeoutMs = requestTimeoutMs
        )
        return modelCache.getOrPut(key) {
            firebaseAi.generativeModel(
                modelName = modelName,
                generationConfig = generationConfig {
                    temperature = 0.7f
                    thinkingConfig = thinkingConfig {
                        this.thinkingLevel = thinkingLevel
                    }
                },
                systemInstruction = content { text(systemPrompt) },
                requestOptions = RequestOptions(timeoutInMillis = requestTimeoutMs)
            )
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

                    // Prefer IPv4 addresses first to avoid hanging on broken emulator IPv6 routes.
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

    fun observeUserProfile(): Flow<UserProfile> = prefsStore.userProfileFlow

    suspend fun setLanguageMode(mode: LanguageMode): Result<Unit> = try {
        prefsStore.setLanguageMode(mode)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun updateUserProfile(
        displayName: String,
        preferredLanguage: LanguageMode,
        timezoneId: String,
        ttsEnabled: Boolean,
        autoSpeakVoice: Boolean,
        speechRate: Double
    ): Result<Unit> = try {
        prefsStore.saveUserProfile(
            displayName = displayName,
            preferredLanguage = preferredLanguage,
            timezoneId = timezoneId,
            ttsEnabled = ttsEnabled,
            autoSpeakVoice = autoSpeakVoice,
            speechRate = speechRate
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    fun observeMessages(): Flow<List<ChatMessage>> =
        localDb.messageCacheDao().observeMessages(LOCAL_USER_ID).map { entities ->
            entities.map { entity ->
                ChatMessage(
                    id = entity.id,
                    role = entity.role,
                    content = entity.content,
                    languageTag = entity.languageTag,
                    greetingPeriod = entity.greetingPeriod,
                    status = entity.status,
                    createdAtMillis = entity.createdAtMillis,
                    updatedAtMillis = entity.updatedAtMillis
                )
            }
        }

    fun observeMemories(): Flow<List<AssistantMemory>> =
        localDb.memoryCacheDao().observeMemories(LOCAL_USER_ID).map { entities ->
            entities.map { entity ->
                AssistantMemory(
                    id = entity.id,
                    category = entity.category,
                    title = entity.title,
                    content = entity.content,
                    pinned = entity.pinned,
                    createdAtMillis = entity.createdAtMillis,
                    updatedAtMillis = entity.updatedAtMillis
                )
            }
        }

    suspend fun saveMessage(message: ChatMessage): Result<String> = try {
        val now = System.currentTimeMillis()
        val msgId = message.id.ifBlank { UUID.randomUUID().toString() }
        localDb.messageCacheDao().insertMessage(
            CachedMessageEntity(
                id = msgId,
                userId = LOCAL_USER_ID,
                role = message.roleEnum().name,
                content = message.content.trim().take(16000),
                languageTag = message.languageTagEnum().name,
                greetingPeriod = message.greetingPeriod,
                status = message.statusEnum().name,
                createdAtMillis = if (message.createdAtMillis > 0) message.createdAtMillis else now,
                updatedAtMillis = now
            )
        )
        Result.success(msgId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun clearConversationHistory(): Result<Unit> = try {
        localDb.messageCacheDao().deleteForUser(LOCAL_USER_ID)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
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
        val now = System.currentTimeMillis()
        localDb.memoryCacheDao().insertMemory(
            CachedMemoryEntity(
                id = UUID.randomUUID().toString(),
                userId = LOCAL_USER_ID,
                category = category.name,
                title = cleanTitle,
                content = cleanContent,
                pinned = pinned,
                createdAtMillis = now,
                updatedAtMillis = now
            )
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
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
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun toggleMemoryPin(memoryId: String, pinned: Boolean): Result<Unit> = try {
        require(memoryId.isNotBlank()) { "Memory ID cannot be blank" }
        localDb.memoryCacheDao().updateMemoryPinned(
            id = memoryId,
            pinned = pinned,
            updatedAtMillis = System.currentTimeMillis()
        )
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun deleteMemory(memoryId: String): Result<Unit> = try {
        require(memoryId.isNotBlank()) { "Memory ID cannot be blank" }
        localDb.memoryCacheDao().deleteById(memoryId)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }

    suspend fun generateAriaReplyStream(
        prompt: String,
        historyMessages: List<ChatMessage>,
        memories: List<AssistantMemory>,
        profile: UserProfile,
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
                modelName = GEMINI_MODEL_NAME,
                thinkingLevel = ThinkingLevel.LOW,
                systemPrompt = systemPrompt,
                requestTimeoutMs = PRIMARY_REQUEST_TIMEOUT_MS
            )

            val sanitizedHistory = sanitizeChatHistory(historyMessages)
            val chatHistory: List<Content> = sanitizedHistory.map { msg ->
                val roleName = if (msg.roleEnum() == MessageRole.USER) "user" else "model"
                content(roleName) { text(msg.content) }
            }

            Log.d(
                TAG,
                "Starting Gemini request model=$GEMINI_MODEL_NAME (history=${chatHistory.size}, net=$networkState)"
            )

            val finalText = withContext(Dispatchers.IO) {
                executeWithStreamAndFallbacks(
                    primaryModel = primaryModel,
                    fallbackModelName = GEMINI_FALLBACK_MODEL_NAME,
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
                role = MessageRole.ASSISTANT.name,
                content = finalText,
                languageTag = replyTag.name,
                greetingPeriod = GreetingPeriod.NONE.name,
                status = MessageStatus.SENT.name,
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
                    "Firebase App Check যাচাইকরণ ব্যর্থ হয়েছে ($detail)। অনুগ্রহ করে Release APK ব্যবহার করুন বা App Check সেটিংস পরীক্ষা করুন।"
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
            if (msg.isNotBlank()) {
                parts.add("$name: $msg")
            } else {
                parts.add(name)
            }
            current = current.cause
            depth++
        }
        return parts.joinToString(" <- ").take(220)
    }

    private suspend fun executeWithStreamAndFallbacks(
        primaryModel: GenerativeModel,
        fallbackModelName: String,
        systemPrompt: String,
        chatHistory: List<Content>,
        cleanPrompt: String,
        onChunk: (String) -> Unit
    ): String {
        val accumulated = StringBuilder()
        val receivedAnyChunk = AtomicBoolean(false)
        var streamNeedsUnaryFallback = false
        var primaryError: Exception? = null

        class StreamStallException : RuntimeException("Stream did not emit first chunk in time")

        try {
            val chat = primaryModel.startChat(history = chatHistory)
            withTimeout(STREAM_TOTAL_TIMEOUT_MS) {
                coroutineScope {
                    val firstChunkStart = System.currentTimeMillis()
                    val firstChunkGuard = launch {
                        delay(STREAM_FIRST_CHUNK_TIMEOUT_MS)
                        if (!receivedAnyChunk.get()) {
                            throw StreamStallException()
                        }
                    }
                    try {
                        chat.sendMessageStream(cleanPrompt).collect { chunk ->
                            val delta = chunk.text.orEmpty()
                            if (delta.isNotEmpty()) {
                                if (receivedAnyChunk.compareAndSet(false, true)) {
                                    firstChunkGuard.cancel()
                                    Log.d(
                                        TAG,
                                        "First stream chunk in ${System.currentTimeMillis() - firstChunkStart}ms"
                                    )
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
            Log.w(TAG, "Stream stalled before first chunk (${STREAM_FIRST_CHUNK_TIMEOUT_MS}ms); trying unary sendMessage", e)
            streamNeedsUnaryFallback = true
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (!receivedAnyChunk.get()) {
                Log.w(TAG, "Stream timed out before first chunk; trying unary sendMessage", e)
                primaryError = e
                streamNeedsUnaryFallback = true
            } else {
                throw e
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isDirectNetworkFailure(e) || isNonRetryableClientError(e)) {
                throw e
            }
            if (!receivedAnyChunk.get() && (isTransientAiFailure(e) || e.message.orEmpty().isNotBlank())) {
                Log.w(TAG, "Stream failed before first chunk (${formatDetailedError(e)}); trying unary", e)
                primaryError = e
                streamNeedsUnaryFallback = true
            } else {
                throw e
            }
        }

        if (!streamNeedsUnaryFallback && accumulated.isNotBlank()) {
            return accumulated.toString().trim()
        }

        // Unary fallback on primary model (catch TimeoutCancellationException BEFORE CancellationException!)
        try {
            val unaryChat = primaryModel.startChat(history = chatHistory)
            val response = withTimeout(UNARY_FALLBACK_TIMEOUT_MS) {
                unaryChat.sendMessage(cleanPrompt)
            }
            val text = extractResponseText(response)
            if (text.isNotBlank()) {
                withContext(Dispatchers.Main) {
                    onChunk(text)
                }
                return text
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary unary fallback timed out (${UNARY_FALLBACK_TIMEOUT_MS}ms)", e)
            if (primaryError == null) {
                primaryError = e
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Primary unary fallback failed (${formatDetailedError(e)})", e)
            if (isDirectNetworkFailure(e) || isNonRetryableClientError(e)) {
                throw e
            }
            if (primaryError == null) {
                primaryError = e
            }
        }

        // Secondary fallback on ultra-fast Gemini 3.5 Flash-Lite
        try {
            Log.w(TAG, "Retrying with fallback model=$fallbackModelName")
            val fallbackModel = getOrCreateModel(
                modelName = fallbackModelName,
                thinkingLevel = ThinkingLevel.MINIMAL,
                systemPrompt = systemPrompt,
                requestTimeoutMs = FALLBACK_REQUEST_TIMEOUT_MS
            )
            val fallbackChat = fallbackModel.startChat(history = chatHistory)
            val response = withTimeout(SECONDARY_FALLBACK_TIMEOUT_MS) {
                fallbackChat.sendMessage(cleanPrompt)
            }
            val text = extractResponseText(response)
            if (text.isNotBlank()) {
                withContext(Dispatchers.Main) {
                    onChunk(text)
                }
                return text
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.e(TAG, "Fallback model $fallbackModelName timed out (${SECONDARY_FALLBACK_TIMEOUT_MS}ms)", e)
            throw primaryError ?: e
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Fallback model $fallbackModelName failed (${formatDetailedError(e)})", e)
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
            val count = localDb.messageCacheDao().countForUser(LOCAL_USER_ID)
            if (count > 0) return Result.success(Unit)

            val greeting = GreetingEngine.currentGreeting(profile.timezoneId)
            val mode = profile.languageModeEnum()
            val greetingText = greeting.textFor(mode)
            val tag = if (mode == LanguageMode.EN) LanguageTag.EN else LanguageTag.BN

            val msg = ChatMessage(
                id = UUID.randomUUID().toString(),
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
        /**
         * Ensures Gemini multi-turn chat history always starts with a 'user' turn,
         * alternates strictly between 'user' and 'model', and ends with a 'model' turn
         * before appending the next user prompt.
         */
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
                        // Replace duplicate consecutive same-role message with the latest one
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
