package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class GetCacSessionStateUseCaseTest {
    private val sessionPort = FakeCacSessionPort()
    private val bindingStore = FakeCacChatBindingStorePort()
    private val useCase = GetCacSessionStateUseCase(bindingStore, sessionPort)

    private fun seedBoundChat(
        chatId: String = "chat-1",
        sessionId: String = "session-1",
    ) {
        bindingStore.seed(
            CacChatBinding(
                chatId = chatId,
                sessionId = sessionId,
                daemonUrl = "https://daemon.example.com/mcp",
                environment = "stratum",
                project = "cac-live-test",
                status = CacSessionStatus.RUNNING,
            ),
        )
    }

    @Test
    fun `bound chat returns the folded session state with todos`() =
        runTest {
            seedBoundChat()
            val state =
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                    todos =
                        listOf(
                            CacTodoItem(text = "one", status = CacTodoItem.STATUS_DONE),
                            CacTodoItem(text = "two"),
                        ),
                )
            sessionPort.seedState(state)

            assertEquals(state, useCase("chat-1"))
        }

    @Test
    fun `blank or unbound chat returns null`() =
        runTest {
            assertNull(useCase(""))
            assertNull(useCase("   "))
            assertNull(useCase("missing-chat"))
        }

    @Test
    fun `missing session and fetch failures return null`() =
        runTest {
            seedBoundChat()
            assertNull(useCase("chat-1"))

            sessionPort.getStateFailure = CacRemoteException.SessionGone("session-1")
            assertNull(useCase("chat-1"))

            sessionPort.getStateFailure = CacRemoteException.Unreachable()
            assertNull(useCase("chat-1"))
        }
}
