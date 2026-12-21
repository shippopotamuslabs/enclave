package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.core.testing.FakeChatPort
import com.browntowndev.enclave.core.testing.TestClock
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test

class CreateChatUseCaseTest {
    private val chatPort = FakeChatPort()
    private val clock = TestClock(initialTime = 1_700_000_000_000L)
    private val useCase = CreateChatUseCase(chatPort, clock)

    @Test
    fun `persists a new unpinned chat with default name and current timestamp`() =
        runTest {
            val createdId = useCase()
            val chats = chatPort.getAllChats().first()

            assertEquals(1, chats.size)
            val saved = chats.single()
            assertEquals(createdId, saved.id)
            assertEquals(CreateChatUseCase.DEFAULT_CHAT_NAME, saved.name)
            assertEquals(1_700_000_000_000L, saved.created.time)
            assertEquals(1_700_000_000_000L, saved.lastModified.time)
            assertFalse(saved.pinned)
        }

    @Test
    fun `blank name falls back to default chat name`() =
        runTest {
            useCase(name = "   ")
            val saved = chatPort.getAllChats().first().single()

            assertEquals(CreateChatUseCase.DEFAULT_CHAT_NAME, saved.name)
        }
}
