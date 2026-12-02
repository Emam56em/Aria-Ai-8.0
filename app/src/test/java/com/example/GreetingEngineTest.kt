package com.example

import com.example.domain.GreetingEngine
import com.example.model.GreetingPeriod
import com.example.model.LanguageTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class GreetingEngineTest {
    private fun dhakaTimeMillis(hour: Int, minute: Int = 0): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Dhaka")).apply {
            set(Calendar.YEAR, 2026)
            set(Calendar.MONTH, Calendar.NOVEMBER)
            set(Calendar.DAY_OF_MONTH, 26)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return cal.timeInMillis
    }

    @Test
    fun morningGreetingMatchesExactRequiredTextInDhakaTime() {
        val info = GreetingEngine.currentGreeting(
            timezoneId = "Asia/Dhaka",
            nowMillis = dhakaTimeMillis(hour = 8, minute = 30)
        )
        assertEquals(GreetingPeriod.MORNING, info.period)
        assertEquals(
            "আসসালামু আলাইকুম বস, শুভ সকাল। আলহামদুলিল্লাহ, ভালো আছি—আপনি কেমন আছেন?",
            info.bengaliGreeting
        )
    }

    @Test
    fun nightGreetingDoesNotUseMorningGreeting() {
        val info = GreetingEngine.currentGreeting(
            timezoneId = "Asia/Dhaka",
            nowMillis = dhakaTimeMillis(hour = 22, minute = 15)
        )
        assertEquals(GreetingPeriod.NIGHT, info.period)
        assertNotEquals(GreetingEngine.REQUIRED_MORNING_GREETING_BN, info.bengaliGreeting)
    }

    @Test
    fun detectLanguageTagIdentifiesBengaliAndEnglish() {
        assertEquals(LanguageTag.BN, GreetingEngine.detectLanguageTag("কেমন আছেন বস?"))
        assertEquals(LanguageTag.EN, GreetingEngine.detectLanguageTag("How is the weather today?"))
    }
}
