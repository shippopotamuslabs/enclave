package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ActiveChatTurnKeyTest {
    private val chatId = ChatId("chat-1")
    private val assistantMessageId = MessageId("assistant-1")

    @Test
    fun `builds the key from both turn ids`() {
        val options = GenerationOptions(reasoningBudget = 0, chatId = chatId, assistantMessageId = assistantMessageId)

        assertEquals(ActiveChatTurnKey(chatId, assistantMessageId), options.toActiveChatTurnKey())
    }

    @Test
    fun `returns null when the chat id is missing`() {
        val options = GenerationOptions(reasoningBudget = 0, assistantMessageId = assistantMessageId)

        assertNull(options.toActiveChatTurnKey())
    }

    @Test
    fun `returns null when the assistant message id is missing`() {
        val options = GenerationOptions(reasoningBudget = 0, chatId = chatId)

        assertNull(options.toActiveChatTurnKey())
    }

    @Test
    fun `returns null when both turn ids are missing`() {
        val options = GenerationOptions(reasoningBudget = 0)

        assertNull(options.toActiveChatTurnKey())
    }
}
