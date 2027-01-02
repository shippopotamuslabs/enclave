package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.domain.model.cac.CacCreateSessionRequest
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FakeCacSessionPortTest {
    @Test
    fun complete_recordsCompletionAndExitsRunningProcesses() =
        runTest {
            val fake = FakeCacSessionPort()
            val session = fake.createSession(CacCreateSessionRequest())
            fake.execute(session.sessionId, "sleep 60", null, background = true)
            assertTrue(fake.getState(session.sessionId).hasRunningProcess)

            fake.complete(session.sessionId, "all done")

            val state = fake.getState(session.sessionId)
            assertEquals(CacSessionStatus.DONE, state.status)
            assertEquals("all done", state.completion?.summary)
            assertFalse(state.hasRunningProcess)
            assertTrue(state.processes.all { it.exitCode == 0 })
        }

    @Test
    fun fail_recordsFailureAndExitsRunningProcesses() =
        runTest {
            val fake = FakeCacSessionPort()
            val session = fake.createSession(CacCreateSessionRequest())
            fake.execute(session.sessionId, "sleep 60", null, background = true)

            fake.fail(session.sessionId, "boom")

            val state = fake.getState(session.sessionId)
            assertEquals(CacSessionStatus.FAILED, state.status)
            assertEquals("boom", state.failure?.error)
            assertFalse(state.hasRunningProcess)
        }

    @Test
    fun stop_exitsProcessesAndPreservesCompletion() =
        runTest {
            val fake = FakeCacSessionPort()
            val session = fake.createSession(CacCreateSessionRequest())
            fake.complete(session.sessionId, "done first")
            fake.execute(session.sessionId, "sleep 60", null, background = true)

            fake.stop(session.sessionId)

            val state = fake.getState(session.sessionId)
            assertEquals(CacSessionStatus.STOPPED, state.status)
            assertEquals("done first", state.completion?.summary)
            assertFalse(state.hasRunningProcess)
        }

    @Test
    fun concurrentCreates_getUniqueSessionIds() =
        runTest {
            val fake = FakeCacSessionPort()
            val created =
                (1..32).map { async { fake.createSession(CacCreateSessionRequest()) } }.awaitAll()
            assertEquals(32, created.map { it.sessionId }.toSet().size)
            assertEquals(32, fake.listSessions().size)
        }
}
