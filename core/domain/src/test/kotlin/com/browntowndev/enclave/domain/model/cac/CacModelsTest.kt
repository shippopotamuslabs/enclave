package com.browntowndev.enclave.domain.model.cac

import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CacModelsTest {
    @Test
    fun `status fromWire maps every daemon status`() {
        assertEquals(CacSessionStatus.PROVISIONING, CacSessionStatus.fromWire("provisioning"))
        assertEquals(CacSessionStatus.RUNNING, CacSessionStatus.fromWire("running"))
        assertEquals(CacSessionStatus.IDLE, CacSessionStatus.fromWire("idle"))
        assertEquals(CacSessionStatus.WAITING, CacSessionStatus.fromWire("waiting"))
        assertEquals(CacSessionStatus.DONE, CacSessionStatus.fromWire("done"))
        assertEquals(CacSessionStatus.FAILED, CacSessionStatus.fromWire("failed"))
        assertEquals(CacSessionStatus.STOPPED, CacSessionStatus.fromWire("stopped"))
    }

    @Test
    fun `status fromWire falls back to UNKNOWN for unrecognized values`() {
        assertEquals(CacSessionStatus.UNKNOWN, CacSessionStatus.fromWire("paused-by-future-daemon"))
        assertEquals(CacSessionStatus.UNKNOWN, CacSessionStatus.fromWire(null))
        assertEquals(CacSessionStatus.UNKNOWN, CacSessionStatus.fromWire("  "))
        assertEquals(CacSessionStatus.RUNNING, CacSessionStatus.fromWire(" Running "))
    }

    @Test
    fun `provisioning policy allows only coding_session_status by canonical name`() {
        assertTrue(CacProvisioningToolPolicy.isAllowedWhileProvisioning(ToolDefinition.CODING_SESSION_STATUS.name))
        assertFalse(CacProvisioningToolPolicy.isAllowedWhileProvisioning(ToolDefinition.RUN_COMMAND.name))
        assertFalse(CacProvisioningToolPolicy.isAllowedWhileProvisioning(ToolDefinition.START_CODING_SESSION.name))
        assertFalse(CacProvisioningToolPolicy.isAllowedWhileProvisioning("coding_session_status "))
        assertFalse(CacProvisioningToolPolicy.isAllowedWhileProvisioning(""))
    }

    @Test
    fun `session-independent policy allows list_coding_environments and list_session_checkpoints by canonical name`() {
        assertTrue(CacSessionIndependentToolPolicy.isSessionIndependent(ToolDefinition.LIST_CODING_ENVIRONMENTS.name))
        assertTrue(CacSessionIndependentToolPolicy.isSessionIndependent(ToolDefinition.LIST_SESSION_CHECKPOINTS.name))
        assertFalse(CacSessionIndependentToolPolicy.isSessionIndependent(ToolDefinition.RUN_COMMAND.name))
        assertFalse(CacSessionIndependentToolPolicy.isSessionIndependent(ToolDefinition.START_CODING_SESSION.name))
        assertFalse(CacSessionIndependentToolPolicy.isSessionIndependent("list_coding_environments "))
        assertFalse(CacSessionIndependentToolPolicy.isSessionIndependent(""))
    }

    @Test
    fun `terminal statuses are done failed and stopped only`() {
        assertTrue(CacSessionStatus.DONE.isTerminal)
        assertTrue(CacSessionStatus.FAILED.isTerminal)
        assertTrue(CacSessionStatus.STOPPED.isTerminal)
        assertFalse(CacSessionStatus.RUNNING.isTerminal)
        assertFalse(CacSessionStatus.WAITING.isTerminal)
        assertFalse(CacSessionStatus.UNKNOWN.isTerminal)
    }

    @Test
    fun `todo normalization defaults blank or missing status to pending`() {
        assertEquals(CacTodoItem("Write tests", "pending"), CacTodoItem.normalized("Write tests"))
        assertEquals(CacTodoItem("Write tests", "pending"), CacTodoItem.normalized("Write tests", "  "))
        assertEquals(CacTodoItem("Ship it", "in_progress"), CacTodoItem.normalized("Ship it", "in_progress"))
        assertTrue(CacTodoItem("Ship it", "done").isDone)
        assertFalse(CacTodoItem("Ship it").isDone)
        assertTrue(CacTodoItem("Ship it", "in_progress").isInProgress)
        assertFalse(CacTodoItem("Ship it", "done").isInProgress)
    }

    @Test
    fun `process isRunning follows exitedAt presence`() {
        val running = CacProcessInfo(processId = "p1", command = "make", startedAt = "2026-01-01T00:00:00Z")
        val exited = running.copy(exitedAt = "2026-01-01T00:05:00Z", exitCode = 0)

        assertTrue(running.isRunning)
        assertFalse(exited.isRunning)
    }

    @Test
    fun `folded state projection carries todos processes and waiting detail`() {
        val state =
            CacSessionState(
                sessionId = "session-1",
                status = CacSessionStatus.fromWire("waiting"),
                environment = "stratum",
                project = "cac-live-test",
                lastActivityAt = "2026-01-01T00:03:00Z",
                todos = listOf(CacTodoItem.normalized("Build", "in_progress"), CacTodoItem.normalized("Test")),
                processes =
                    listOf(
                        CacProcessInfo(processId = "p1", command = "make", startedAt = "2026-01-01T00:00:00Z"),
                    ),
                waiting = CacWaitingInfo(question = "Ship to prod?", since = "2026-01-01T00:02:00Z"),
            )

        assertEquals(CacSessionStatus.WAITING, state.status)
        assertTrue(state.hasRunningProcess)
        assertEquals("pending", state.todos[1].status)
        assertEquals("Ship to prod?", state.waiting?.question)
        assertFalse(
            CacSessionState(sessionId = "session-2", status = CacSessionStatus.DONE).hasRunningProcess,
        )
    }

    @Test
    fun `binding fromState captures placement status and timestamps`() {
        val state =
            CacSessionState(
                sessionId = "session-9",
                status = CacSessionStatus.RUNNING,
                environment = "stratum",
                project = "cac-live-test",
            )

        val binding = CacChatBinding.fromState(state, chatId = "chat-1", daemonUrl = "https://daemon.example.com", nowEpochMs = 42L)

        assertEquals("chat-1", binding.chatId)
        assertEquals("session-9", binding.sessionId)
        assertEquals("https://daemon.example.com", binding.daemonUrl)
        assertEquals("stratum", binding.environment)
        assertEquals("cac-live-test", binding.project)
        assertEquals(CacSessionStatus.RUNNING, binding.status)
        assertEquals(42L, binding.createdAtEpochMs)
        assertEquals(42L, binding.updatedAtEpochMs)
    }

    @Test
    fun `environment status fromWire maps daemon values with UNKNOWN fallback`() {
        assertEquals(CacEnvironmentStatus.PUBLISHED, CacEnvironmentStatus.fromWire("published"))
        assertEquals(CacEnvironmentStatus.PENDING_APPROVAL, CacEnvironmentStatus.fromWire("pending_approval"))
        assertEquals(CacEnvironmentStatus.UNKNOWN, CacEnvironmentStatus.fromWire("archived"))
        assertEquals(CacEnvironmentStatus.UNKNOWN, CacEnvironmentStatus.fromWire(null))
    }

    @Test
    fun `exec outcome carries completed output or background process id`() {
        val completed: CacExecOutcome = CacExecOutcome.Completed(stdout = "out", stderr = "", exitCode = 3)
        val background: CacExecOutcome = CacExecOutcome.Background(processId = "p-7")

        assertEquals(3, (completed as CacExecOutcome.Completed).exitCode)
        assertEquals("p-7", (background as CacExecOutcome.Background).processId)
    }

    @Test
    fun `remote exceptions carry their payloads`() {
        val gone = CacRemoteException.SessionGone("session-42")
        assertEquals("session-42", gone.sessionId)
        assertTrue(gone.message.orEmpty().contains("session-42"))

        val daemonError = CacRemoteException.DaemonError("environment is not published")
        assertEquals("environment is not published", daemonError.errorMessage)
        assertEquals("environment is not published", daemonError.message)

        assertTrue(CacRemoteException.NotConfigured.message.orEmpty().isNotBlank())
        assertTrue(CacRemoteException.Unauthorized is CacRemoteException)
    }
}
