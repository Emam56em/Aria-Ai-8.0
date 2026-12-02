package com.example

import com.example.data.repository.AriaRepository
import com.example.model.ChatMessage
import com.example.model.MessageRole
import com.example.model.MessageStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatHistoryTest {
    @Test
    fun sanitizeChatHistoryDropsLeadingModelGreetingAndTrailingUserTurn() {
        val raw = listOf(
            ChatMessage(id = "1", role = MessageRole.ASSISTANT.name, content = "শুভ সকাল", status = MessageStatus.SENT.name),
            ChatMessage(id = "2", role = MessageRole.USER.name, content = "Hi Aria", status = MessageStatus.SENT.name),
            ChatMessage(id = "3", role = MessageRole.ASSISTANT.name, content = "Hello Boss!", status = MessageStatus.SENT.name),
            ChatMessage(id = "4", role = MessageRole.USER.name, content = "Retry prompt", status = MessageStatus.SENT.name)
        )

        val sanitized = AriaRepository.sanitizeChatHistory(raw)
        assertEquals(2, sanitized.size)
        assertEquals(MessageRole.USER.name, sanitized[0].role)
        assertEquals("Hi Aria", sanitized[0].content)
        assertEquals(MessageRole.ASSISTANT.name, sanitized[1].role)
        assertEquals("Hello Boss!", sanitized[1].content)
    }

    @Test
    fun sanitizeChatHistoryReturnsEmptyWhenOnlyGreetingPresent() {
        val raw = listOf(
            ChatMessage(id = "1", role = MessageRole.ASSISTANT.name, content = "শুভ সকাল", status = MessageStatus.SENT.name)
        )
        val sanitized = AriaRepository.sanitizeChatHistory(raw)
        assertEquals(0, sanitized.size)
    }
}
