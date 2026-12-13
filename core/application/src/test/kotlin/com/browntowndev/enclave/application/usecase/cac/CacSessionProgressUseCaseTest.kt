package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacCompletionInfo
import com.browntowndev.enclave.domain.model.cac.CacFailureInfo
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacSessionProgressUseCaseTest {
    private val bindingStore = FakeCacChatBindingStorePort()
    private val sessionPort = FakeCacSessionPort()
    private val useCase = CacSessionProgressUseCase(bindingStore, sessionPort)

    private fun binding(status: CacSessionStatus = CacSessionStatus.RUNNING) =
        CacChatBinding(
            chatId = CHAT_ID,
            sessionId = SESSION_ID,
            daemonUrl = "https://daemon.example.com/mcp",
            environment = "stratum",
            project = "cac-live-test",
            status = status,
        )

    private fun runningProcess() = CacProcessInfo(processId = "p-1", command = "make build", startedAt = "2026-12-12T11:00:00Z")

    @Test
    fun `ongoing detail is the running process log tail`() =
        runTest {
            bindingStore.upsert(binding())
            sessionPort.seedState(
                CacSessionState(
                    sessionId = SESSION_ID,
                    status = CacSessionStatus.RUNNING,
                    processes = listOf(runningProcess()),
                ),
            )
            sessionPort.seedProcessLog("p-1", "compile step 1\ncompile step 2\n")

            val outcome = useCase.checkOnce(CHAT_ID)

            assertEquals(CacProgressOutcome.Ongoing(detail = "compile step 2"), outcome)
        }

    @Test
    fun `ongoing without a running process falls back to the status label`() =
        runTest {
            bindingStore.upsert(binding())
            sessionPort.seedState(
                CacSessionState(sessionId = SESSION_ID, status = CacSessionStatus.IDLE),
            )

            assertEquals(CacProgressOutcome.Ongoing(detail = "Session running"), useCase.checkOnce(CHAT_ID))
        }

    @Test
    fun `done maps to Completed with the daemon summary`() =
        runTest {
            bindingStore.upsert(binding())
            sessionPort.seedState(
                CacSessionState(
                    sessionId = SESSION_ID,
                    status = CacSessionStatus.DONE,
                    completion = CacCompletionInfo(summary = "Build finished green"),
                ),
            )

            assertEquals(CacProgressOutcome.Completed(summary = "Build finished green"), useCase.checkOnce(CHAT_ID))
        }

    @Test
    fun `failed maps to Failed with the daemon error`() =
        runTest {
            bindingStore.upsert(binding())
            sessionPort.seedState(
                CacSessionState(
                    sessionId = SESSION_ID,
                    status = CacSessionStatus.FAILED,
                    failure = CacFailureInfo(error = "compile broke"),
                ),
            )

            assertEquals(CacProgressOutcome.Failed(error = "compile broke"), useCase.checkOnce(CHAT_ID))
        }

    @Test
    fun `no binding and terminal binding both end polling without a daemon call`() =
        runTest {
            assertEquals(CacProgressOutcome.Ended, useCase.checkOnce(CHAT_ID))

            bindingStore.upsert(binding(status = CacSessionStatus.STOPPED))
            assertEquals(CacProgressOutcome.Ended, useCase.checkOnce(CHAT_ID))
            assertTrue(sessionPort.calls.none { it.startsWith("getState:") })
        }

    @Test
    fun `session gone ends polling`() =
        runTest {
            bindingStore.upsert(binding())
            sessionPort.getStateFailure = CacRemoteException.SessionGone(SESSION_ID)

            assertEquals(CacProgressOutcome.Ended, useCase.checkOnce(CHAT_ID))
        }

    @Test
    fun `unreachable daemon stays Ongoing from the binding label`() =
        runTest {
            bindingStore.upsert(binding())
            sessionPort.getStateFailure = CacRemoteException.Unreachable()

            assertEquals(CacProgressOutcome.Ongoing(detail = "Session running"), useCase.checkOnce(CHAT_ID))
        }

    @Test
    fun `poll emits ongoing then completed exactly once and stops`() =
        runTest {
            bindingStore.upsert(binding())
            sessionPort.seedState(CacSessionState(sessionId = SESSION_ID, status = CacSessionStatus.RUNNING))
            val outcomes = mutableListOf<CacProgressOutcome>()
            val job = launch { useCase.poll(CHAT_ID, intervalMs = 1_000) { outcomes += it } }

            runCurrent()
            assertEquals(listOf(CacProgressOutcome.Ongoing(detail = "Session running")), outcomes)

            sessionPort.seedState(
                CacSessionState(
                    sessionId = SESSION_ID,
                    status = CacSessionStatus.DONE,
                    completion = CacCompletionInfo(summary = "done"),
                ),
            )
            advanceTimeBy(1_000)
            runCurrent()

            assertEquals(CacProgressOutcome.Completed(summary = "done"), outcomes.last())
            assertEquals(2, outcomes.size)
            assertTrue(job.isCompleted)

            advanceTimeBy(5_000)
            runCurrent()
            assertEquals(2, sessionPort.calls.count { it.startsWith("getState:") })
        }

    @Test
    fun `poll with no binding ends immediately`() =
        runTest {
            val outcomes = mutableListOf<CacProgressOutcome>()

            useCase.poll(CHAT_ID, intervalMs = 1_000) { outcomes += it }

            assertEquals(listOf(CacProgressOutcome.Ended), outcomes)
        }

    private companion object {
        const val CHAT_ID = "chat-1"
        const val SESSION_ID = "session-1"
    }
}
