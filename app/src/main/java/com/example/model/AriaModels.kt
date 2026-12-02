package com.example.model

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

data class UserProfile(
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
    val role: String = MessageRole.USER.name,
    val content: String = "",
    val languageTag: String = LanguageTag.EN.name,
    val greetingPeriod: String? = null,
    val status: String = MessageStatus.SENT.name,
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
    val category: String = MemoryCategory.PREFERENCES.name,
    val title: String = "",
    val content: String = "",
    val pinned: Boolean = false,
    val createdAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    fun categoryEnum(): MemoryCategory = MemoryCategory.fromRaw(category)
}
