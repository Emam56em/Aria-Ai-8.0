package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.example.firebase.FirebaseDiagnostics
import com.example.model.AiChatModelOption
import com.example.model.AssistantMemory
import com.example.model.ChatMessage
import com.example.model.DecisionRecord
import com.example.model.GroundingSource
import com.example.model.LiveSessionMode
import com.example.model.SemanticMatchResult
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.AspectRatio
import com.google.firebase.ai.type.AudioTranscriptionConfig
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.GenerateContentResponse
import com.google.firebase.ai.type.ImageConfig
import com.google.firebase.ai.type.ImagePart
import com.google.firebase.ai.type.LiveAudioConversationConfig
import com.google.firebase.ai.type.LiveSession
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.RequestOptions
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.TextPart
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.Tool
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.liveGenerationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "AriaStudioAiService"
private const val MODEL_BALANCED = "gemini-4-hydrogen"
private const val MODEL_FAST = "gemini-3.5-flash-lite"
private const val MODEL_IMAGE = "gemini-nano-banana-2.1"
private const val MODEL_LIVE = "gemini-3.8-live"
private const val MAX_INLINE_BYTES = 20 * 1024 * 1024 // 20 MB

data class GroundedReplyOutput(
    val text: String,
    val sources: List<GroundingSource>
)

data class GeneratedImageOutput(
    val bitmap: Bitmap,
    val caption: String
)

@OptIn(PublicPreviewAPI::class)
class AriaStudioAiService(
    private val appContext: Context?
) {
    private val firebaseAi by lazy { Firebase.ai }

    fun extractGroundingSources(response: GenerateContentResponse): List<GroundingSource> {
        val chunks = response.candidates
            .firstOrNull()
            ?.groundingMetadata
            ?.groundingChunks
            .orEmpty()
        val results = LinkedHashMap<String, GroundingSource>()
        chunks.forEach { chunk ->
            chunk.web?.let { web ->
                val uri = web.uri?.trim().orEmpty()
                if (uri.isNotBlank()) {
                    results.putIfAbsent(
                        uri,
                        GroundingSource(
                            title = web.title?.takeIf { it.isNotBlank() } ?: web.domain.orEmpty().ifBlank { uri },
                            uri = uri,
                            sourceType = "WEB"
                        )
                    )
                }
            }
            chunk.maps?.let { maps ->
                val uri = maps.uri?.trim().orEmpty()
                if (uri.isNotBlank()) {
                    results.putIfAbsent(
                        uri,
                        GroundingSource(
                            title = maps.title?.takeIf { it.isNotBlank() } ?: "Map Location",
                            uri = uri,
                            sourceType = "MAPS"
                        )
                    )
                }
            }
        }
        return results.values.toList()
    }

    fun buildToolsList(
        useSearch: Boolean,
        useMaps: Boolean
    ): List<Tool> {
        return buildList {
            if (useSearch) add(Tool.googleSearch())
            if (useMaps) add(Tool.googleMaps())
        }
    }

    fun createGroundedChatModel(
        option: AiChatModelOption,
        systemPrompt: String,
        useSearch: Boolean,
        useMaps: Boolean,
        requestTimeoutMs: Long
    ): GenerativeModel {
        val tools = buildToolsList(useSearch = useSearch, useMaps = useMaps)
        return firebaseAi.generativeModel(
            modelName = option.modelId,
            generationConfig = generationConfig {
                temperature = if (option == AiChatModelOption.DEEP) 0.5f else 0.7f
                thinkingConfig = thinkingConfig {
                    thinkingLevel = option.thinkingLevel
                }
            },
            tools = tools.ifEmpty { null },
            systemInstruction = content { text(systemPrompt) },
            requestOptions = RequestOptions(timeoutInMillis = requestTimeoutMs)
        )
    }

    suspend fun generateOrEditImage(
        prompt: String,
        aspectRatioKey: String,
        sourceImage: Bitmap?
    ): Result<GeneratedImageOutput> = withContext(Dispatchers.IO) {
        try {
            val cleanPrompt = prompt.trim()
            require(cleanPrompt.isNotBlank()) {
                "অনুগ্রহ করে ছবির বর্ণনা লিখুন। / Please enter an image prompt."
            }
            FirebaseDiagnostics.ensureFirebaseReady(appContext)

            val ratio = when (aspectRatioKey) {
                "16:9" -> AspectRatio.LANDSCAPE_16x9
                "9:16" -> AspectRatio.PORTRAIT_9x16
                "4:3" -> AspectRatio.LANDSCAPE_4x3
                "3:4" -> AspectRatio.PORTRAIT_3x4
                else -> AspectRatio.SQUARE_1x1
            }

            val model = firebaseAi.generativeModel(
                modelName = MODEL_IMAGE,
                generationConfig = generationConfig {
                    responseModalities = listOf(ResponseModality.TEXT, ResponseModality.IMAGE)
                    imageConfig = ImageConfig.builder()
                        .setAspectRatio(ratio)
                        .build()
                },
                requestOptions = RequestOptions(timeoutInMillis = 55_000L)
            )

            val inputContent = content {
                if (sourceImage != null) {
                    image(sourceImage)
                }
                text(cleanPrompt)
            }

            val response = withTimeout(60_000L) {
                model.generateContent(inputContent)
            }

            val candidateParts = response.candidates.firstOrNull()?.content?.parts.orEmpty()
            val generatedBitmap = candidateParts.filterIsInstance<ImagePart>().firstOrNull()?.image
                ?: return@withContext Result.failure(
                    IllegalStateException("মডেল থেকে কোনো ছবি পাওয়া যায়নি। অনুগ্রহ করে ভিন্ন প্রম্পট দিয়ে চেষ্টা করুন। / No image was returned.")
                )
            val caption = candidateParts.filterIsInstance<TextPart>()
                .joinToString("\n") { it.text }
                .trim()

            Result.success(GeneratedImageOutput(bitmap = generatedBitmap, caption = caption))
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Result.failure(
                IllegalStateException("ছবি তৈরি করতে সময় বেশি লাগছে। আবার চেষ্টা করুন। / Image generation timed out.", e)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Image generation failed", e)
            Result.failure(
                IllegalStateException(
                    e.localizedMessage ?: "ছবি তৈরি করা যায়নি। / Image generation failed.",
                    e
                )
            )
        }
    }

    suspend fun analyzeDocumentOrFile(
        bytes: ByteArray,
        mimeType: String,
        fileName: String,
        instruction: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (bytes.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("ফাইলটি খালি। / Selected file is empty."))
            }
            if (bytes.size > MAX_INLINE_BYTES) {
                return@withContext Result.failure(
                    IllegalArgumentException("ফাইলের আকার ২০ এমবি-র কম হতে হবে। / File must be 20 MB or smaller.")
                )
            }
            FirebaseDiagnostics.ensureFirebaseReady(appContext)

            val promptText = instruction.trim().ifBlank {
                "Analyze this file ($fileName). Provide a clear executive summary, key facts/data points, and any action items. Reply in the same language as the prompt or in clear Bengali + English if mixed."
            }
            val inputContent = content {
                inlineData(bytes, mimeType)
                text(promptText)
            }

            val text = generateWithModelFallback(
                inputContent = inputContent,
                systemPrompt = "You are Aria AI 4.0 Document Analyst. Extract accurate insights strictly grounded in the uploaded file without inventing facts."
            )
            Result.success(text)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Result.failure(IllegalStateException("ডকুমেন্ট বিশ্লেষণে সময় বেশি লাগছে। / Document analysis timed out.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Document analysis failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Document analysis failed.", e))
        }
    }

    suspend fun transcribeAndTranslateAudio(
        bytes: ByteArray,
        mimeType: String,
        actionMode: String
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (bytes.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("অডিও ফাইল খালি। / Audio file is empty."))
            }
            if (bytes.size > MAX_INLINE_BYTES) {
                return@withContext Result.failure(
                    IllegalArgumentException("অডিও ফাইলের আকার ২০ এমবি-র কম হতে হবে। / Audio must be 20 MB or smaller.")
                )
            }
            FirebaseDiagnostics.ensureFirebaseReady(appContext)

            val taskPrompt = when (actionMode) {
                "TO_BENGALI" ->
                    "Transcribe this audio accurately in its original language, then provide a natural, fluent Bengali (বাংলা) translation labeled clearly."
                "TO_ENGLISH" ->
                    "Transcribe this audio accurately in its original language, then provide a natural English translation labeled clearly."
                else ->
                    "Provide a clean, verbatim transcription of this audio. Detect spoken language(s) (including Bengali/English) and mark speaker changes if distinguishable."
            }
            val inputContent = content {
                inlineData(bytes, mimeType)
                text(taskPrompt)
            }

            val text = generateWithModelFallback(
                inputContent = inputContent,
                systemPrompt = "You are Aria AI 4.0 Audio Transcription & Translation specialist."
            )
            Result.success(text)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Result.failure(IllegalStateException("অডিও ট্রান্সক্রিপশন সময়সীমা অতিক্রম করেছে। / Audio transcription timed out.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Audio transcription failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Audio transcription failed.", e))
        }
    }

    suspend fun evaluateSortScoreDecide(
        userId: String,
        topic: String,
        extraContext: String
    ): Result<DecisionRecord> = withContext(Dispatchers.IO) {
        try {
            val cleanTopic = topic.trim()
            require(cleanTopic.isNotBlank()) {
                "অনুগ্রহ করে সিদ্ধান্তের বিষয় লিখুন। / Please enter a topic to evaluate."
            }
            FirebaseDiagnostics.ensureFirebaseReady(appContext)

            val decisionSchema = Schema.obj(
                properties = mapOf(
                    "verdict" to Schema.enumeration(listOf("YES", "NO", "CONDITIONAL"), "Overall verdict"),
                    "category" to Schema.string("Short category label (e.g. Career, Finance, Tech, Personal)"),
                    "score" to Schema.integer("Calibrated 0-100 suitability score"),
                    "summary" to Schema.string("Concise explanation and practical next step"),
                    "strengths" to Schema.array(Schema.string(), "Key pros or supporting factors"),
                    "risks" to Schema.array(Schema.string(), "Key risks or trade-offs")
                ),
                optionalProperties = emptyList()
            )

            val prompt = buildString {
                append("Evaluate the following decision/item objectively and assign a calibrated 0-100 score.\n")
                append("Topic: ").append(cleanTopic).append('\n')
                if (extraContext.isNotBlank()) {
                    append("Constraints/Context: ").append(extraContext.trim()).append('\n')
                }
                append("Respond in the same language (Bengali or English) as the user's topic for summary, category, strengths, and risks.")
            }

            val rawJson = generateStructuredJson(
                prompt = prompt,
                schema = decisionSchema,
                systemPrompt = "You are Aria AI Decision Engine. Provide balanced, calibrated scoring without empty flattery."
            )

            val obj = JSONObject(rawJson)
            val verdict = obj.optString("verdict", "CONDITIONAL").uppercase().let {
                if (it in setOf("YES", "NO", "CONDITIONAL")) it else "CONDITIONAL"
            }
            val category = obj.optString("category", "General").trim().ifBlank { "General" }.take(80)
            val score = obj.optInt("score", 50).coerceIn(0, 100)
            val summary = obj.optString("summary", "").trim().ifBlank { "Evaluation completed." }
            val strengthsArr = obj.optJSONArray("strengths")
            val risksArr = obj.optJSONArray("risks")
            val strengths = buildList {
                if (strengthsArr != null) {
                    for (i in 0 until strengthsArr.length()) {
                        strengthsArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }
            val risks = buildList {
                if (risksArr != null) {
                    for (i in 0 until risksArr.length()) {
                        risksArr.optString(i).takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }

            val formattedSummary = buildString {
                append(summary)
                if (strengths.isNotEmpty()) {
                    append("\n\nStrengths:\n")
                    strengths.forEach { append("• ").append(it).append('\n') }
                }
                if (risks.isNotEmpty()) {
                    append("\nRisks:\n")
                    risks.forEach { append("• ").append(it).append('\n') }
                }
            }.trim().take(4000)

            Result.success(
                DecisionRecord(
                    userId = userId,
                    topic = cleanTopic.take(500),
                    verdict = verdict,
                    category = category,
                    score = score,
                    summary = formattedSummary,
                    strengths = strengths,
                    risks = risks
                )
            )
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Result.failure(IllegalStateException("বিশ্লেষণ সময়সীমা অতিক্রম করেছে। / Decision scoring timed out.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Sort/Score/Decide failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Decision evaluation failed.", e))
        }
    }

    suspend fun smartSemanticSearch(
        query: String,
        memories: List<AssistantMemory>,
        messages: List<ChatMessage>
    ): Result<List<SemanticMatchResult>> = withContext(Dispatchers.IO) {
        try {
            val cleanQuery = query.trim()
            require(cleanQuery.isNotBlank()) {
                "অনুগ্রহ করে খুঁজতে চাওয়া প্রশ্ন বা শব্দ লিখুন। / Please enter a search query."
            }
            FirebaseDiagnostics.ensureFirebaseReady(appContext)

            val candidateItems = mutableListOf<Triple<String, String, String>>() // id, title, content
            memories.take(30).forEach { mem ->
                candidateItems.add(Triple("MEM:${mem.id}", "[${mem.category}] ${mem.title}", mem.content.take(300)))
            }
            messages.takeLast(35).forEach { msg ->
                candidateItems.add(Triple("MSG:${msg.id}", "${msg.role} message", msg.content.take(300)))
            }

            if (candidateItems.isEmpty()) {
                return@withContext Result.success(emptyList())
            }

            val searchSchema = Schema.obj(
                properties = mapOf(
                    "matches" to Schema.array(
                        Schema.obj(
                            properties = mapOf(
                                "refId" to Schema.string("Exact refId from candidate list"),
                                "score" to Schema.integer("Relevance score 0-100"),
                                "reason" to Schema.string("Short explanation why this matches the query")
                            ),
                            optionalProperties = emptyList()
                        ),
                        "Top relevant items ordered highest score first"
                    )
                ),
                optionalProperties = emptyList()
            )

            val corpusText = buildString {
                append("Query: ").append(cleanQuery).append("\n\nCandidates:\n")
                candidateItems.forEach { (id, title, body) ->
                    append("refId=").append(id).append(" | ").append(title).append(" | ").append(body).append('\n')
                }
            }

            val rawJson = generateStructuredJson(
                prompt = corpusText,
                schema = searchSchema,
                systemPrompt = "You are a bilingual Bengali+English semantic search & matching ranker. Return up to 8 relevant items with score >= 35.",
                preferFastModel = true
            )

            val itemMap = candidateItems.associateBy { it.first }
            val arr = JSONObject(rawJson).optJSONArray("matches")
            val results = buildList {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val refId = obj.optString("refId")
                        val item = itemMap[refId] ?: continue
                        val score = obj.optInt("score", 0).coerceIn(0, 100)
                        if (score < 30) continue
                        val type = if (refId.startsWith("MEM:")) "MEMORY" else "MESSAGE"
                        add(
                            SemanticMatchResult(
                                id = refId,
                                sourceType = type,
                                title = item.second,
                                snippet = item.third,
                                score = score,
                                reason = obj.optString("reason", "Semantic match")
                            )
                        )
                    }
                }
            }.sortedByDescending { it.score }

            Result.success(results)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Result.failure(IllegalStateException("স্মার্ট সার্চ সময়সীমা অতিক্রম করেছে। / Smart search timed out.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Smart search failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Smart search failed.", e))
        }
    }

    suspend fun connectLiveSession(
        mode: LiveSessionMode,
        preferredLanguageLabel: String
    ): Result<LiveSession> = withContext(Dispatchers.IO) {
        try {
            FirebaseDiagnostics.ensureFirebaseReady(appContext)
            val systemPrompt = when (mode) {
                LiveSessionMode.CONVERSATION ->
                    "You are Aria AI 4.0, a warm, articulate bilingual voice assistant fluent in Bengali (বাংলা) and English. Preferred user context: $preferredLanguageLabel. Keep spoken answers concise and natural."
                LiveSessionMode.TRANSLATE_BN_EN ->
                    "You are Aria AI 4.0 Real-Time Speech Interpreter between Bengali and English. " +
                        "Whenever the user speaks in Bengali, immediately speak back ONLY the natural English translation. " +
                        "Whenever the user speaks in English, immediately speak back ONLY the natural Bengali translation. " +
                        "Do not add extra commentary—act purely as a live voice translator."
            }

            val liveModel = firebaseAi.liveModel(
                modelName = MODEL_LIVE,
                generationConfig = liveGenerationConfig {
                    responseModality = ResponseModality.AUDIO
                    speechConfig = SpeechConfig(Voice("Aoede"))
                    inputAudioTranscription = AudioTranscriptionConfig()
                    outputAudioTranscription = AudioTranscriptionConfig()
                },
                systemInstruction = content { text(systemPrompt) },
                requestOptions = RequestOptions(timeoutInMillis = 25_000L)
            )
            val session = withTimeout(25_000L) {
                liveModel.connect()
            }
            Result.success(session)
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Result.failure(IllegalStateException("লাইভ ভয়েস সংযোগে সময় বেশি লাগছে। / Live voice connection timed out.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Live session connect failed", e)
            Result.failure(IllegalStateException(e.localizedMessage ?: "Failed to connect live voice session.", e))
        }
    }

    fun buildLiveAudioConfig(
        onTranscription: (inputText: String?, outputText: String?) -> Unit
    ): LiveAudioConversationConfig {
        return LiveAudioConversationConfig.builder()
            .setEnableInterruptions(true)
            .setTranscriptHandler { input, output ->
                onTranscription(input?.text, output?.text)
            }
            .build()
    }

    private suspend fun generateWithModelFallback(
        inputContent: Content,
        systemPrompt: String
    ): String {
        val primary = firebaseAi.generativeModel(
            modelName = MODEL_BALANCED,
            generationConfig = generationConfig {
                temperature = 0.3f
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.LOW }
            },
            systemInstruction = content { text(systemPrompt) },
            requestOptions = RequestOptions(timeoutInMillis = 35_000L)
        )
        return try {
            val response = withTimeout(45_000L) {
                primary.generateContent(inputContent)
            }
            response.text?.trim().takeIf { !it.isNullOrBlank() }
                ?: throw IllegalStateException("Empty response from primary model.")
        } catch (e: CancellationException) {
            if (e is TimeoutCancellationException) currentCoroutineContext().ensureActive() else throw e
            fallbackUnary(inputContent, systemPrompt)
        } catch (e: Exception) {
            Log.w(TAG, "Primary multimodal call failed; trying fallback $MODEL_FAST", e)
            fallbackUnary(inputContent, systemPrompt)
        }
    }

    private suspend fun fallbackUnary(inputContent: Content, systemPrompt: String): String {
        val fallback = firebaseAi.generativeModel(
            modelName = MODEL_FAST,
            generationConfig = generationConfig {
                temperature = 0.3f
                thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
            },
            systemInstruction = content { text(systemPrompt) },
            requestOptions = RequestOptions(timeoutInMillis = 25_000L)
        )
        val response = withTimeout(32_000L) {
            fallback.generateContent(inputContent)
        }
        return response.text?.trim().takeIf { !it.isNullOrBlank() }
            ?: throw IllegalStateException("Gemini returned an empty response.")
    }

    private suspend fun generateStructuredJson(
        prompt: String,
        schema: Schema,
        systemPrompt: String,
        preferFastModel: Boolean = false
    ): String {
        val modelName = if (preferFastModel) MODEL_FAST else MODEL_BALANCED
        val thinking = if (preferFastModel) ThinkingLevel.MINIMAL else ThinkingLevel.LOW
        val model = firebaseAi.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                temperature = 0.2f
                maxOutputTokens = 4096
                responseMimeType = "application/json"
                responseSchema = schema
                thinkingConfig = thinkingConfig { thinkingLevel = thinking }
            },
            systemInstruction = content { text(systemPrompt) },
            requestOptions = RequestOptions(timeoutInMillis = 30_000L)
        )
        val response = try {
            withTimeout(40_000L) { model.generateContent(prompt) }
        } catch (e: Exception) {
            if (e is CancellationException && e !is TimeoutCancellationException) throw e
            if (e is TimeoutCancellationException) currentCoroutineContext().ensureActive()
            val fallback = firebaseAi.generativeModel(
                modelName = MODEL_FAST,
                generationConfig = generationConfig {
                    temperature = 0.2f
                    maxOutputTokens = 4096
                    responseMimeType = "application/json"
                    responseSchema = schema
                    thinkingConfig = thinkingConfig { thinkingLevel = ThinkingLevel.MINIMAL }
                },
                systemInstruction = content { text(systemPrompt) },
                requestOptions = RequestOptions(timeoutInMillis = 22_000L)
            )
            withTimeout(28_000L) { fallback.generateContent(prompt) }
        }
        return response.text?.trim()?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Empty structured JSON returned.")
    }
}
