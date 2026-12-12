package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.usecase.FakeChatPort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.domain.model.chat.Chat
import com.browntowndev.enclave.domain.model.chat.ChatId
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.util.Date

@DisplayName("DeleteChatUseCase")
class DeleteChatUseCaseTest {
    private lateinit var chatRepository: FakeChatPort
    private lateinit var cacLifecycle: FakeCacSessionLifecyclePort
    private lateinit var useCase: DeleteChatUseCase

    @BeforeEach
    fun setup() {
        chatRepository = FakeChatPort()
        cacLifecycle = FakeCacSessionLifecyclePort()
        useCase = DeleteChatUseCase(chatRepository, cacLifecycle = cacLifecycle)
    }

    private fun chat(id: String): Chat {
        val now = Date()
        return Chat(
            id = ChatId(id),
            name = "chat-$id",
            created = now,
            lastModified = now,
        )
    }

    @Test
    @DisplayName("deleting a chat notifies the CAC lifecycle after the delete")
    fun `delete notifies cac lifecycle`() =
        runTest {
            chatRepository.setChats(listOf(chat("chat-1")))

            useCase(ChatId("chat-1"))

            assertEquals(setOf("chat-1"), chatRepository.deletedChatIds)
            assertEquals(listOf("onChatDeleted:chat-1"), cacLifecycle.calls)
        }

    @Test
    @DisplayName("a failed delete does not notify the CAC lifecycle")
    fun `failed delete skips cac lifecycle`() =
        runTest {
            chatRepository.setChats(listOf(chat("chat-1")))
            chatRepository.deleteChatFailure = RuntimeException("disk full")

            assertThrows<RuntimeException> { useCase(ChatId("chat-1")) }

            assertTrue(cacLifecycle.calls.isEmpty())
        }
}
