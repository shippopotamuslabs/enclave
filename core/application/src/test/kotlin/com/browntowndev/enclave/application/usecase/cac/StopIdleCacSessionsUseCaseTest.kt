package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeCacChatBindingStorePort
import com.browntowndev.enclave.core.testing.FakeCacSessionLifecyclePort
import com.browntowndev.enclave.core.testing.FakeCacSessionPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.settings.CacConfig
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant

class StopIdleCacSessionsUseCaseTest {
    private class FakeClock(
        var nowMs: Long,
    ) : Clock {
        override fun currentTimeMillis(): Long = nowMs
    }

    private val lifecyclePort = FakeCacSessionLifecyclePort()
    private val sessionPort = FakeCacSessionPort()
    private val bindingStore = FakeCacChatBindingStorePort()
    private val settingsPort = FakeSettingsPort()
    private val clock = FakeClock(NOW_MS)
    private val useCase =
        StopIdleCacSessionsUseCase(lifecyclePort, sessionPort, bindingStore, settingsPort, clock)

    private fun seedThreshold(minutes: Int) {
        settingsPort.seed(
            SettingsData(
                cacConfig =
                    CacConfig(daemonUrl = "https://daemon.example.com", idleStopThresholdMinutes = minutes),
            ),
        )
    }

    private fun binding(status: CacSessionStatus = CacSessionStatus.RUNNING) =
        CacChatBinding(
            chatId = CHAT_ID,
            sessionId = SESSION_ID,
            daemonUrl = "https://daemon.example.com/mcp",
            environment = "stratum",
            project = "cac-live-test",
            status = status,
        )

    private fun state(
        lastActivityAt: String?,
        processes: List<CacProcessInfo> = emptyList(),
        status: CacSessionStatus = CacSessionStatus.IDLE,
    ) = CacSessionState(
        sessionId = SESSION_ID,
        status = status,
        lastActivityAt = lastActivityAt,
        processes = processes,
    )

    private fun runningProcess() = CacProcessInfo(processId = "p-1", command = "make build", startedAt = OLD_ACTIVITY)

    @Test
    fun `stops a bound session idle past the threshold with no process running`() =
        runTest {
            seedThreshold(30)
            bindingStore.upsert(binding())
            sessionPort.seedState(state(lastActivityAt = OLD_ACTIVITY))

            val stopped = useCase()

            assertEquals(1, stopped)
            assertTrue(lifecyclePort.calls.contains("stop:" + CHAT_ID))
        }

    @Test
    fun `keeps a recently active session`() =
        runTest {
            seedThreshold(30)
            bindingStore.upsert(binding())
            sessionPort.seedState(state(lastActivityAt = RECENT_ACTIVITY))

            val stopped = useCase()

            assertEquals(0, stopped)
            assertTrue(lifecyclePort.calls.none { it.startsWith("stop:") })
        }

    @Test
    fun `keeps an idle session while a process is running`() =
        runTest {
            seedThreshold(30)
            bindingStore.upsert(binding())
            sessionPort.seedState(state(lastActivityAt = OLD_ACTIVITY, processes = listOf(runningProcess())))

            val stopped = useCase()

            assertEquals(0, stopped)
            assertTrue(lifecyclePort.calls.none { it.startsWith("stop:") })
        }

    @Test
    fun `unreachable daemon is a no-op and never force-closes the binding`() =
        runTest {
            seedThreshold(30)
            bindingStore.upsert(binding())
            sessionPort.getStateFailure = CacRemoteException.Unreachable()

            val stopped = useCase()

            assertEquals(0, stopped)
            assertTrue(lifecyclePort.calls.none { it.startsWith("stop:") })
            assertEquals(CacSessionStatus.RUNNING, bindingStore.stored(CHAT_ID)?.status)
        }

    @Test
    fun `threshold of zero disables the check without touching the daemon`() =
        runTest {
            seedThreshold(0)
            bindingStore.upsert(binding())
            sessionPort.seedState(state(lastActivityAt = OLD_ACTIVITY))

            val stopped = useCase()

            assertEquals(0, stopped)
            assertTrue(sessionPort.calls.none { it.startsWith("getState:") })
        }

    @Test
    fun `terminal bindings are skipped`() =
        runTest {
            seedThreshold(30)
            bindingStore.upsert(binding(status = CacSessionStatus.STOPPED))
            sessionPort.seedState(state(lastActivityAt = OLD_ACTIVITY))

            val stopped = useCase()

            assertEquals(0, stopped)
            assertTrue(sessionPort.calls.none { it.startsWith("getState:") })
        }

    @Test
    fun `a session the daemon reports terminal is recorded stopped`() =
        runTest {
            seedThreshold(30)
            bindingStore.upsert(binding())
            sessionPort.seedState(state(lastActivityAt = RECENT_ACTIVITY, status = CacSessionStatus.DONE))

            val stopped = useCase()

            assertEquals(1, stopped)
            assertTrue(lifecyclePort.calls.contains("stop:" + CHAT_ID))
        }

    @Test
    fun `a session the daemon no longer knows is recorded stopped`() =
        runTest {
            seedThreshold(30)
            bindingStore.upsert(binding())
            sessionPort.getStateFailure = CacRemoteException.SessionGone(SESSION_ID)

            val stopped = useCase()

            assertEquals(1, stopped)
            assertTrue(lifecyclePort.calls.contains("stop:" + CHAT_ID))
        }

    @Test
    fun `unparseable activity keeps the session`() =
        runTest {
            seedThreshold(30)
            bindingStore.upsert(binding())
            sessionPort.seedState(state(lastActivityAt = "not-a-timestamp"))

            val stopped = useCase()

            assertEquals(0, stopped)
        }

    @Test
    fun `checkChat evaluates a single binding`() =
        runTest {
            seedThreshold(30)
            bindingStore.upsert(binding())
            sessionPort.seedState(state(lastActivityAt = RECENT_ACTIVITY))
            assertEquals(false, useCase.checkChat(CHAT_ID))

            sessionPort.seedState(state(lastActivityAt = OLD_ACTIVITY))
            assertEquals(true, useCase.checkChat(CHAT_ID))
            assertEquals(false, useCase.checkChat("unknown-chat"))
        }

    private companion object {
        const val CHAT_ID = "chat-1"
        const val SESSION_ID = "session-1"
        const val OLD_ACTIVITY = "2026-12-12T08:00:00Z"
        const val RECENT_ACTIVITY = "2026-12-12T11:55:00Z"
        val NOW_MS: Long = Instant.parse("2026-12-12T12:00:00Z").toEpochMilli()
    }
}
