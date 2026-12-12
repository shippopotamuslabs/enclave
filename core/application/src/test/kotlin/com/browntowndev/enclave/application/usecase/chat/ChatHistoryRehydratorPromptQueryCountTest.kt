package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.CommittedInferencePromptPort
import com.browntowndev.enclave.application.usecase.FakeInferenceService
import com.browntowndev.enclave.core.testing.FakeMessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ChatHistoryRehydratorPromptQueryCountTest {
    private class CountingCommittedPrompts : CommittedInferencePromptPort {
        var getCalls = 0
        var getAllCalls = 0
        var getAllIds: List<MessageId> = emptyList()

        override fun commit(userMessageId: MessageId, content: String) = Unit

        override fun get(userMessageId: MessageId): String? {
            getCalls++
            return null
        }

        override fun getAll(userMessageIds: List<MessageId>): Map<MessageId, String> {
            getAllCalls++
            getAllIds = userMessageIds
            return emptyMap()
        }

        override fun clear(userMessageId: MessageId) = Unit
    }

    private fun messages(userTurns: Int): List<Message> {
        val out = mutableListOf<Message>()
        repeat(userTurns) { i ->
            out += Message(
                id = MessageId("u-$i"), chatId = ChatId("chat"),
                content = Content(text = "question $i"), role = Role.USER, createdAt = 1_000L + i,
            )
            out += Message(
                id = MessageId("a-$i"), chatId = ChatId("chat"),
                content = Content(text = "answer $i"), role = Role.ASSISTANT, createdAt = 2_000L + i,
            )
        }
        out += Message(
            id = MessageId("current-user"), chatId = ChatId("chat"),
            content = Content(text = "follow up"), role = Role.USER, createdAt = 9_000L,
        )
        out += Message(
            id = MessageId("active-assistant"), chatId = ChatId("chat"),
            content = Content(text = ""), role = Role.ASSISTANT, createdAt = 9_001L,
        )
        return out
    }

    @Test
    fun `missing committed prompts are batch-read once regardless of retained turns`() =
        runTest {
            listOf(10, 50, 100).forEach { turns ->
                val prompts = CountingCommittedPrompts()
                val rehydrator = ChatHistoryRehydrator(
                    messageRepository = FakeMessagePort(initial = messages(turns)),
                    committedInferencePrompts = prompts,
                )
                val service = FakeInferenceService()

                rehydrator(
                    chatId = ChatId("chat"),
                    userMessageId = MessageId("current-user"),
                    assistantMessageId = MessageId("active-assistant"),
                    service = service,
                )

                assertEquals(0, prompts.getCalls, "get() calls for $turns turns")
                assertEquals(1, prompts.getAllCalls, "getAll() calls for $turns turns")
                assertEquals(turns, prompts.getAllIds.size, "getAll() ids for $turns turns")
                assertEquals(turns * 2, service.getHistory().size)
            }
        }
}
