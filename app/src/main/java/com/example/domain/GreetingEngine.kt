package com.example.domain

import com.example.model.GreetingPeriod
import com.example.model.LanguageMode
import com.example.model.LanguageTag
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

data class GreetingInfo(
    val period: GreetingPeriod,
    val bengaliGreeting: String,
    val englishGreeting: String,
    val badgeBn: String,
    val badgeEn: String,
    val formattedLocalTime: String,
    val timezoneLabel: String
) {
    fun textFor(mode: LanguageMode): String = when (mode) {
        LanguageMode.EN -> englishGreeting
        LanguageMode.BN, LanguageMode.AUTO -> bengaliGreeting
    }

    fun badgeFor(mode: LanguageMode): String = when (mode) {
        LanguageMode.EN -> badgeEn
        LanguageMode.BN, LanguageMode.AUTO -> badgeBn
    }
}

object GreetingEngine {
    const val BANGLADESH_TIMEZONE_ID = "Asia/Dhaka"

    // Required exact morning greeting from Aria AI 2.0 specification
    const val REQUIRED_MORNING_GREETING_BN =
        "আসসালামু আলাইকুম বস, শুভ সকাল। আলহামদুলিল্লাহ, ভালো আছি—আপনি কেমন আছেন?"

    fun currentGreeting(
        timezoneId: String = BANGLADESH_TIMEZONE_ID,
        nowMillis: Long = System.currentTimeMillis()
    ): GreetingInfo {
        val safeTzId = timezoneId.ifBlank { BANGLADESH_TIMEZONE_ID }
        val tz = TimeZone.getTimeZone(safeTzId)
        val cal = Calendar.getInstance(tz).apply { timeInMillis = nowMillis }
        val hour = cal.get(Calendar.HOUR_OF_DAY)

        val timeFmt = SimpleDateFormat("hh:mm a", Locale.US).apply { timeZone = tz }
        val formattedTime = timeFmt.format(cal.time)
        val tzLabel = if (tz.id == BANGLADESH_TIMEZONE_ID) "Bangladesh (BST)" else tz.id

        return when (hour) {
            in 5..11 -> GreetingInfo(
                period = GreetingPeriod.MORNING,
                bengaliGreeting = REQUIRED_MORNING_GREETING_BN,
                englishGreeting = "Good morning, Boss! Peace be upon you—I'm doing well, Alhamdulillah. How are you today?",
                badgeBn = "শুভ সকাল",
                badgeEn = "Good Morning",
                formattedLocalTime = formattedTime,
                timezoneLabel = tzLabel
            )

            in 12..16 -> GreetingInfo(
                period = GreetingPeriod.AFTERNOON,
                bengaliGreeting = "আসসালামু আলাইকুম বস, শুভ দুপুর। আপনার দিনটি কেমন কাটছে? কীভাবে সাহায্য করতে পারি?",
                englishGreeting = "Good afternoon, Boss! I hope your day is going smoothly. How can I assist you?",
                badgeBn = "শুভ দুপুর",
                badgeEn = "Good Afternoon",
                formattedLocalTime = formattedTime,
                timezoneLabel = tzLabel
            )

            in 17..19 -> GreetingInfo(
                period = GreetingPeriod.EVENING,
                bengaliGreeting = "আসসালামু আলাইকুম বস, শুভ সন্ধ্যা। সারাদিনের পর একটু বিশ্রাম নিচ্ছেন তো? বলুন, কী সাহায্য করব?",
                englishGreeting = "Good evening, Boss! I hope you're winding down well. What would you like to work on?",
                badgeBn = "শুভ সন্ধ্যা",
                badgeEn = "Good Evening",
                formattedLocalTime = formattedTime,
                timezoneLabel = tzLabel
            )

            else -> GreetingInfo(
                period = GreetingPeriod.NIGHT,
                bengaliGreeting = "আসসালামু আলাইকুম বস, শুভ রাত্রি। রাত হয়ে গেছে—তাড়াতাড়ি কাজ শেষ করতে কীভাবে সাহায্য করতে পারি?",
                englishGreeting = "Good night, Boss! It's getting late—how can I help you wrap things up comfortably?",
                badgeBn = "শুভ রাত্রি",
                badgeEn = "Good Night",
                formattedLocalTime = formattedTime,
                timezoneLabel = tzLabel
            )
        }
    }

    fun detectLanguageTag(text: String): LanguageTag {
        var bengaliChars = 0
        var latinChars = 0
        for (ch in text) {
            when {
                ch in '\u0980'..'\u09FF' -> bengaliChars++
                ch in 'A'..'Z' || ch in 'a'..'z' -> latinChars++
            }
        }
        return when {
            bengaliChars > 0 && latinChars > bengaliChars -> LanguageTag.MIXED
            bengaliChars > 0 -> LanguageTag.BN
            else -> LanguageTag.EN
        }
    }

    fun buildAriaSystemPrompt(
        userName: String,
        preferredLanguage: LanguageMode,
        greeting: GreetingInfo,
        memoriesSummary: String
    ): String {
        val languageInstruction = when (preferredLanguage) {
            LanguageMode.AUTO ->
                "If the user writes in Bengali, respond naturally in respectful Bengali using \"আপনি\". " +
                    "If the user writes in English, respond naturally in English. " +
                    "If the user writes Banglish (Bengali written in Latin script), understand it seamlessly and reply naturally in respectful Bengali (unless they ask for English). " +
                    "Never unnecessarily mix Bengali and English in the same sentence."
            LanguageMode.BN ->
                "The user prefers Bengali. Respond warmly in natural, respectful Bengali using \"আপনি\", while keeping technical terms clear."
            LanguageMode.EN ->
                "The user prefers English. Respond warmly in natural, clear English unless they explicitly ask for Bengali."
        }

        val memoryBlock = if (memoriesSummary.isBlank()) {
            "No saved personal memories yet."
        } else {
            memoriesSummary
        }

        return """
            You are Aria AI 2.0, a personal bilingual (Bengali & English) AI assistant.
            Personality:
            - Gentle, polite, intelligent, friendly, caring, emotionally aware, respectful, patient, and natural.
            - Warm and helpful like a trusted personal assistant, without pretending to be human.
            - Recognize when the user feels happy, confused, frustrated, or sad and adapt your tone kindly.
            - Never make false promises or claim that something was saved/done unless it actually happened.
            - Understand conversation context and avoid repeating unnecessary questions.

            Addressing & Language:
            - The user's display name is "$userName" (you may respectfully address them as "$userName" or "বস" when natural in Bengali).
            - Always use respectful Bengali ("আপনি", never "তুই" or overly casual phrasing).
            - $languageInstruction

            Time Awareness:
            - Current user local time (${greeting.timezoneLabel}): ${greeting.formattedLocalTime}
            - Current time-of-day period: ${greeting.period.name} (${greeting.badgeBn} / ${greeting.badgeEn}).
            - Only use a greeting appropriate for ${greeting.period.name}. Never say শুভ সকাল at night or শুভ রাত্রি in the morning.

            User-Controlled Active Memories:
            $memoryBlock
        """.trimIndent()
    }
}
