package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/** Checkpoint-stop lifecycle tests split from [CacSessionLifecycleServiceTest] (ENC-1492). */
@DisplayName("CacSessionLifecycleService checkpoint stop")
class CacSessionLifecycleCheckpointStopTest : CacSessionLifecycleTestSupport() {
    @Test
    fun `stop returns checkpoint metadata and records STOPPED on success`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopResult =
                com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult(
                    checkpointId = "chk-99",
                    expiresAt = "2027-02-01T00:00:00Z",
                )

            val result = newService().stop("chat-1")

            assertEquals("chk-99", result.checkpointId)
            assertEquals("2027-02-01T00:00:00Z", result.expiresAt)
            assertEquals(CacSessionStatus.STOPPED, store.stored("chat-1")!!.status)
        }

    @Test
    fun `stop leaves binding RUNNING and rethrows on DaemonError or Unreachable`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopFailure = CacRemoteException.DaemonError("checkpoint_capture_failed")

            var daemonThrown: CacRemoteException? = null
            try {
                newService().stop("chat-1")
            } catch (error: CacRemoteException) {
                daemonThrown = error
            }

            assertTrue(daemonThrown is CacRemoteException.DaemonError)
            assertEquals(CacSessionStatus.RUNNING, store.stored("chat-1")!!.status)
            assertEquals(false, store.stored("chat-1")!!.pendingStop)
            assertTrue(scheduler.enqueued.isEmpty())

            sessionPort.stopFailure = CacRemoteException.Unreachable()
            var unreachableThrown: CacRemoteException? = null
            try {
                newService().stop("chat-1")
            } catch (error: CacRemoteException) {
                unreachableThrown = error
            }

            assertTrue(unreachableThrown is CacRemoteException.Unreachable)
            assertEquals(CacSessionStatus.RUNNING, store.stored("chat-1")!!.status)
            assertEquals(false, store.stored("chat-1")!!.pendingStop)
            assertTrue(scheduler.enqueued.isEmpty())
        }

    @Test
    fun `completeAndStop returns checkpoint metadata and tombstones then rethrows DaemonError`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopResult =
                com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult(
                    checkpointId = "chk-complete",
                    expiresAt = "2027-02-01T00:00:00Z",
                )

            val result = newService().completeAndStop("chat-1", summary = "done")
            assertEquals("chk-complete", result.checkpointId)

            seedBinding(chatId = "chat-2", sessionId = "session-2")
            seedDaemonState(sessionId = "session-2")
            sessionPort.stopFailure = CacRemoteException.DaemonError("checkpoint_verification_failed")
            var thrown: CacRemoteException? = null
            try {
                newService().completeAndStop("chat-2", summary = "done")
            } catch (error: CacRemoteException) {
                thrown = error
            }

            // ENC-1492: the DaemonError still propagates, but the binding is
            // tombstoned first so CacSessionStopWorker retries the stop (and
            // its processPendingStop pulls artifacts + deletes the binding).
            assertTrue(thrown is CacRemoteException.DaemonError)
            val stored = store.stored("chat-2")!!
            assertEquals(CacSessionStatus.DONE, stored.status)
            assertTrue(stored.pendingStop)
            assertEquals(listOf("chat-2"), scheduler.enqueued)
        }

    @Test
    fun `failAndStop tombstones then rethrows DaemonError and keeps FAILED`() =
        runTest {
            seedBinding()
            seedDaemonState()
            sessionPort.stopFailure = CacRemoteException.DaemonError("checkpoint_capture_failed")

            var thrown: CacRemoteException? = null
            try {
                newService().failAndStop("chat-1", error = "boom")
            } catch (error: CacRemoteException) {
                thrown = error
            }

            assertTrue(thrown is CacRemoteException.DaemonError)
            val stored = store.stored("chat-1")!!
            assertEquals(CacSessionStatus.FAILED, stored.status)
            assertTrue(stored.pendingStop)
            assertEquals(listOf("chat-1"), scheduler.enqueued)
            assertFalse(artifactScheduler.enqueued.contains(Triple("session-1", "chat-1", null)))
        }
}
