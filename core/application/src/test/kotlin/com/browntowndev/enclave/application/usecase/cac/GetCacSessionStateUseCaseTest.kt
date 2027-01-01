package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStateResult
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class GetCacSessionStateUseCaseTest {
    private val sessionPort = FakeCacSessionPort()
    private val bindingStore = FakeCacChatBindingStorePort()
    private val fetchSession = FetchCacSessionStateUseCase(sessionPort)
    private val useCase = GetCacSessionStateUseCase(bindingStore, fetchSession)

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
    fun `session fetch returns the folded state with todos`() =
        runTest {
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

            assertEquals(CacSessionStateResult.Success(state), fetchSession("  session-1  "))
            assertEquals(CacSessionStateResult.InvalidInput, fetchSession("   "))
        }

    @Test
    fun `bound chat returns success and unbound or blank chat is not attempted`() =
        runTest {
            seedBoundChat()
            val state =
                CacSessionState(
                    sessionId = "session-1",
                    status = CacSessionStatus.RUNNING,
                )
            sessionPort.seedState(state)

            assertEquals(CacSessionStateResult.Success(state), useCase("chat-1"))
            assertEquals(CacSessionStateResult.InvalidInput, useCase(""))
            assertEquals(CacSessionStateResult.InvalidInput, useCase("   "))
            assertEquals(CacSessionStateResult.NotFound, useCase("missing-chat"))
        }

    @Test
    fun `gone session is NotFound and remote failures are typed failures`() =
        runTest {
            seedBoundChat()
            assertEquals(CacSessionStateResult.NotFound, useCase("chat-1"))

            sessionPort.getStateFailure = CacRemoteException.Unreachable()
            assertEquals(
                CacSessionStateResult.Failure(CacConnectionDiagnostic.UNREACHABLE),
                useCase("chat-1"),
            )

            sessionPort.getStateFailure = CacRemoteException.DaemonError("boom")
            assertEquals(
                CacSessionStateResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO),
                useCase("chat-1"),
            )
        }

    @Test
    fun `unexpected failures propagate`() =
        runTest {
            seedBoundChat()
            sessionPort.throwUnexpectedOnGetState = true

            var thrown: Throwable? = null
            try {
                useCase("chat-1")
            } catch (error: IllegalStateException) {
                thrown = error
            }
            assertTrue(thrown is IllegalStateException, "expected IllegalStateException to propagate")
        }
}
