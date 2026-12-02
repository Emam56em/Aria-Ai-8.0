package com.example.model

import androidx.annotation.Keep
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.util.Date
import org.json.JSONArray
import org.json.JSONObject

enum class LanguageMode(val labelEn: String, val labelBn: String) {
    AUTO("Auto (BN/EN)", "স্বয়ংক্রিয়"),
    BN("বাংলা", "বাংলা"),
    EN("English", "English");

    companion object {
        fun fromRaw(raw: String?): LanguageMode =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

enum class MessageRole {
    USER,
    ASSISTANT;

    companion object {
        fun fromRaw(raw: String?): MessageRole =
            entries.firstOrNull { it.name == raw } ?: ASSISTANT
    }
}

enum class LanguageTag {
    BN,
    EN,
    MIXED;

    companion object {
        fun fromRaw(raw: String?): LanguageTag =
            entries.firstOrNull { it.name == raw } ?: EN
    }
}

enum class GreetingPeriod {
    NONE,
    MORNING,
    AFTERNOON,
    EVENING,
    NIGHT;

    companion object {
        fun fromRaw(raw: String?): GreetingPeriod =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

enum class MessageStatus {
    SENT,
    ERROR;

    companion object {
        fun fromRaw(raw: String?): MessageStatus =
            entries.firstOrNull { it.name == raw } ?: SENT
    }
}

enum class MemoryCategory(val labelEn: String, val labelBn: String) {
    PREFERENCES("Preferences", "পছন্দসমূহ"),
    PERSONALITY("Personality", "ব্যক্তিত্ব"),
    INSTRUCTIONS("Instructions", "নির্দেশনা"),
    PROJECTS("Projects", "প্রজেক্ট"),
    SUMMARY("Summary", "সারাংশ"),
    DECISIONS("Decisions", "সিদ্ধান্ত");

    companion object {
        fun fromRaw(raw: String?): MemoryCategory =
            entries.firstOrNull { it.name == raw } ?: PREFERENCES
    }
}

enum class AiChatModelOption(
    val modelId: String,
    val label: String,
    val shortLabel: String,
    val thinkingLevel: ThinkingLevel
) {
    BALANCED("gemini-4-hydrogen", "Balanced • Hydrogen", "Hydrogen", ThinkingLevel.LOW),
    FAST("gemini-3.5-flash-lite", "Fast • Flash-Lite", "Fast", ThinkingLevel.MINIMAL),
    DEEP("gemini-4-argon", "Deep Reasoning • Argon", "Deep", ThinkingLevel.MEDIUM)
}

data class GroundingSource(
    val title: String,
    val uri: String,
    val sourceType: String = "WEB" // "WEB" or "MAPS"
) {
    companion object {
        fun encodeList(sources: List<GroundingSource>): String {
            if (sources.isEmpty()) return ""
            val arr = JSONArray()
            sources.take(10).forEach { src ->
                arr.put(
                    JSONObject().apply {
                        put("title", src.title.take(160))
                        put("uri", src.uri.take(360))
                        put("sourceType", src.sourceType.take(16))
                    }
                )
            }
            return arr.toString().take(4000)
        }

        fun decodeList(json: String?): List<GroundingSource> {
            if (json.isNullOrBlank()) return emptyList()
            return runCatching {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val uri = obj.optString("uri").trim()
                        if (uri.isNotBlank()) {
                            add(
                                GroundingSource(
                                    title = obj.optString("title").ifBlank { uri },
                                    uri = uri,
                                    sourceType = obj.optString("sourceType").ifBlank { "WEB" }
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
    }
}

data class UserProfile(
    val userId: String = "",
    val displayName: String = "Boss",
    val preferredLanguage: String = LanguageMode.AUTO.name,
    val timezoneId: String = "Asia/Dhaka",
    val ttsEnabled: Boolean = true,
    val autoSpeakVoice: Boolean = false,
    val speechRate: Double = 0.95
) {
    fun languageModeEnum(): LanguageMode = LanguageMode.fromRaw(preferredLanguage)
}

data class ChatMessage(
    val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.USER.name,
    val content: String = "",
    val languageTag: String = LanguageTag.EN.name,
    val greetingPeriod: String? = null,
    val status: String = MessageStatus.SENT.name,
    val sources: List<GroundingSource> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun roleEnum(): MessageRole = MessageRole.fromRaw(role)
    fun languageTagEnum(): LanguageTag = LanguageTag.fromRaw(languageTag)
    fun greetingPeriodEnum(): GreetingPeriod = GreetingPeriod.fromRaw(greetingPeriod)
    fun statusEnum(): MessageStatus = MessageStatus.fromRaw(status)
}

data class AssistantMemory(
    val id: String = "",
    val userId: String = "",
    val category: String = MemoryCategory.PREFERENCES.name,
    val title: String = "",
    val content: String = "",
    val pinned: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun categoryEnum(): MemoryCategory = MemoryCategory.fromRaw(category)
}

data class DecisionRecord(
    val id: String = "",
    val userId: String = "",
    val topic: String = "",
    val verdict: String = "CONDITIONAL",
    val category: String = "General",
    val score: Int = 50,
    val summary: String = "",
    val strengths: List<String> = emptyList(),
    val risks: List<String> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis()
)

data class SemanticMatchResult(
    val id: String,
    val sourceType: String, // "MEMORY" or "MESSAGE"
    val title: String,
    val snippet: String,
    val score: Int,
    val reason: String
)

// --- Firestore DTOs (annotated with @Keep, @IgnoreExtraProperties, @DocumentId, @ServerTimestamp) ---

@Keep
@IgnoreExtraProperties
data class FirestoreUserProfile(
    @DocumentId val docId: String = "",
    val userId: String = "",
    val displayName: String = "Boss",
    val preferredLanguage: String = LanguageMode.AUTO.name,
    val timezoneId: String = "Asia/Dhaka",
    val ttsEnabled: Boolean = true,
    val autoSpeakVoice: Boolean = false,
    val speechRate: Double = 0.95,
    @ServerTimestamp val createdAt: Date? = null,
    @ServerTimestamp val updatedAt: Date? = null
) {
    fun toDomain(fallbackUserId: String): UserProfile = UserProfile(
        userId = userId.ifBlank { fallbackUserId },
        displayName = displayName.ifBlank { "Boss" },
        preferredLanguage = LanguageMode.fromRaw(preferredLanguage).name,
        timezoneId = timezoneId.ifBlank { "Asia/Dhaka" },
        ttsEnabled = ttsEnabled,
        autoSpeakVoice = autoSpeakVoice,
        speechRate = speechRate.coerceIn(0.5, 1.5)
    )
}

@Keep
@IgnoreExtraProperties
data class FirestoreChatMessage(
    @DocumentId val id: String = "",
    val userId: String = "",
    val role: String = MessageRole.USER.name,
    val content: String = "",
    val languageTag: String = LanguageTag.EN.name,
    val greetingPeriod: String = GreetingPeriod.NONE.name,
    val status: String = MessageStatus.SENT.name,
    val sourcesJson: String? = null,
    @ServerTimestamp val createdAt: Date? = null,
    @ServerTimestamp val updatedAt: Date? = null
) {
    fun toDomain(): ChatMessage = ChatMessage(
        id = id,
        userId = userId,
        role = MessageRole.fromRaw(role).name,
        content = content,
        languageTag = LanguageTag.fromRaw(languageTag).name,
        greetingPeriod = GreetingPeriod.fromRaw(greetingPeriod).name,
        status = MessageStatus.fromRaw(status).name,
        sources = GroundingSource.decodeList(sourcesJson),
        createdAtMillis = createdAt?.time ?: System.currentTimeMillis(),
        updatedAtMillis = updatedAt?.time ?: System.currentTimeMillis()
    )
}

@Keep
@IgnoreExtraProperties
data class FirestoreMemory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val category: String = MemoryCategory.PREFERENCES.name,
    val title: String = "",
    val content: String = "",
    val pinned: Boolean = false,
    @ServerTimestamp val createdAt: Date? = null,
    @ServerTimestamp val updatedAt: Date? = null
) {
    fun toDomain(): AssistantMemory = AssistantMemory(
        id = id,
        userId = userId,
        category = MemoryCategory.fromRaw(category).name,
        title = title,
        content = content,
        pinned = pinned,
        createdAtMillis = createdAt?.time ?: System.currentTimeMillis(),
        updatedAtMillis = updatedAt?.time ?: System.currentTimeMillis()
    )
}

@Keep
@IgnoreExtraProperties
data class FirestoreDecision(
    @DocumentId val id: String = "",
    val userId: String = "",
    val topic: String = "",
    val verdict: String = "CONDITIONAL",
    val category: String = "General",
    val score: Long = 50L,
    val summary: String = "",
    @ServerTimestamp val createdAt: Date? = null,
    @ServerTimestamp val updatedAt: Date? = null
) {
    fun toDomain(): DecisionRecord = DecisionRecord(
        id = id,
        userId = userId,
        topic = topic,
        verdict = verdict,
        category = category,
        score = score.toInt().coerceIn(0, 100),
        summary = summary,
        createdAtMillis = createdAt?.time ?: System.currentTimeMillis()
    )
}
