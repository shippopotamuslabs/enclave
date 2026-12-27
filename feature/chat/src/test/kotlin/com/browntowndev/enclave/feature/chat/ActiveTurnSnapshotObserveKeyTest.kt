package com.browntowndev.enclave.feature.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.application.usecase.chat.incompleteAssistantTurnKey
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/**
 * ENC-1194 slice D: the observe key derives from the DB alone — the
 * chat's latest non-terminal assistant row. No requested-key override
 * and no acknowledgement set can suppress or resurrect it.
 */
class ActiveTurnSnapshotObserveKeyTest {
    private val chatId = ChatId("chat")
    private val assistantId = MessageId("assistant")

    @Test
    fun `observe key is the latest non-terminal assistant row`() {
        val previousId = MessageId("assistant-prev")
        val messages =
            listOf(
                assistantMessage(previousId, MessageState.COMPLETE),
                assistantMessage(assistantId, MessageState.PROCESSING),
            )

        assertEquals(ActiveChatTurnKey(chatId, assistantId), incompleteAssistantTurnKey(chatId, messages))
    }

    @Test
    fun `observe key is null when the latest assistant row is terminal`() {
        val messages = listOf(assistantMessage(assistantId, MessageState.COMPLETE))

        assertNull(incompleteAssistantTurnKey(chatId, messages))
    }

    @Test
    fun `observe key ignores user rows and picks the last incomplete assistant`() {
        val olderId = MessageId("assistant-older")
        val messages =
            listOf(
                assistantMessage(olderId, MessageState.PROCESSING),
                userMessage(),
                assistantMessage(assistantId, MessageState.PROCESSING),
            )

        assertEquals(ActiveChatTurnKey(chatId, assistantId), incompleteAssistantTurnKey(chatId, messages))
    }

    @Test
    fun `observe key is null without a chat id`() {
        val messages = listOf(assistantMessage(assistantId, MessageState.PROCESSING))

        assertNull(incompleteAssistantTurnKey(null, messages))
    }

    private fun assistantMessage(
        id: MessageId,
        state: MessageState,
    ): Message =
        Message(
            id = id,
            chatId = chatId,
            role = Role.ASSISTANT,
            content = Content(text = ""),
            messageState = state,
        )

    private fun userMessage(): Message =
        Message(
            id = MessageId("user"),
            chatId = chatId,
            role = Role.USER,
            content = Content(text = "hi"),
            messageState = MessageState.COMPLETE,
        )
}
