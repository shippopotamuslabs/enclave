package com.browntowndev.enclave.feature.chat.mapping

import com.browntowndev.enclave.application.usecase.chat.ModelDisplayNameResult
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import com.browntowndev.enclave.domain.model.chat.TurnStage
import com.browntowndev.enclave.feature.chat.IndicatorState
import com.browntowndev.enclave.domain.model.inference.ModelType
import org.junit.jupiter.api.Assertions.assertNotSame
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ChatMessageUiMapperCacheTest {
    private val mapper = ChatMessageUiMapper()
    private val displayNames = emptyMap<ModelType, ModelDisplayNameResult>()

    @Test
    fun `returns same ChatMessage instance when domain message reference is unchanged`() {
        val message = userMessage()

        val first = mapper.map(message, displayNames)
        val second = mapper.map(message, displayNames)

        assertSame(first, second)
    }

    @Test
    fun `returns same ChatMessage instance when domain message is structurally equal but distinct`() {
        val message = userMessage()
        val equalMessage = message.copy(content = message.content.copy())

        val first = mapper.map(message, displayNames)
        val second = mapper.map(equalMessage, displayNames)

        assertNotSame(message, equalMessage)
        assertNotSame(message.content, equalMessage.content)
        assertSame(first, second)
    }

    @Test
    fun `remaps when domain message instance changes`() {
        val id = MessageId("m1")
        val firstMessage = userMessage(id = id)
        val secondMessage = firstMessage.copy(content = Content(text = "hello!"))

        val first = mapper.map(firstMessage, displayNames)
        val second = mapper.map(secondMessage, displayNames)

        assertNotSame(first, second)
    }

    @Test
    fun `clears cache when active chat changes`() {
        val message = userMessage()

        val first = mapper.map(message, displayNames)
        mapper.onActiveChatChanged(ChatId("c2"))
        val second = mapper.map(message, displayNames)

        assertNotSame(first, second)
    }

    @Test
    fun `remaps when turn phase changes for the same message`() {
        val message =
            Message(
                id = MessageId("m1"),
                chatId = ChatId("c1"),
                role = Role.ASSISTANT,
                content = Content(text = "partial answer"),
                messageState = MessageState.PROCESSING,
            )

        val loading = mapper.map(message, displayNames, TurnPhase.Active(TurnStage.LOADING))
        val generating = mapper.map(message, displayNames, TurnPhase.Active(TurnStage.GENERATING))

        assertEquals(IndicatorState.EngineLoading, loading.indicatorState)
        assertNotSame(loading, generating)
        assertTrue(generating.indicatorState is IndicatorState.Generating)
    }

    private fun userMessage(
        id: MessageId = MessageId("m1"),
    ): Message =
        Message(
            id = id,
            chatId = ChatId("c1"),
            role = Role.USER,
            content = Content(text = "hello"),
            messageState = MessageState.COMPLETE,
        )
}
