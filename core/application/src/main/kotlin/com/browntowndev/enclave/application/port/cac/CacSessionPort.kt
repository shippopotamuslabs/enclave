package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult
import com.browntowndev.enclave.domain.model.cac.CacCreateSessionRequest
import com.browntowndev.enclave.domain.model.cac.CacCreatedSession
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacTodoItem

/**
 * Outbound port for remote coding sessions on the user's CAC daemon
 * (ENC-379/385), implemented in `:core:infrastructure:data` over the MCP
 * client. Methods mirror the daemon's `session.*` tools plus `env.list`
 * and `checkpoint.list`; environment authoring tools (`env.setup_*`,
 * `env.set_script`, ...) and
 * `session.post_message` / `session.set_waiting` are excluded by design.
 *
 * Implementations throw [CacRemoteException] subtypes for transport,
 * configuration, and daemon failures; no networking or JSON types appear
 * in this API. Every method may throw [CacRemoteException.NotConfigured],
 * [CacRemoteException.InvalidUrl], [CacRemoteException.Unreachable],
 * [CacRemoteException.Unauthorized], [CacRemoteException.NotMcpEndpoint],
 * or [CacRemoteException.TransportIo]; session-scoped methods may also
 * throw [CacRemoteException.SessionGone] and [CacRemoteException.DaemonError];
 * [createSession] may also throw [CacRemoteException.CheckpointExpired]
 * and [CacRemoteException.CheckpointRestoreFailed] when an explicit
 * checkpoint_id is supplied.
 */
// ENC-1432 (TooManyFunctions): port contract: the method set is the interface surface external implementers mirror
@Suppress("TooManyFunctions")
interface CacSessionPort {
    suspend fun createSession(request: CacCreateSessionRequest): CacCreatedSession

    suspend fun execute(
        sessionId: String,
        command: String,
        timeoutMs: Long? = null,
        background: Boolean = false,
    ): CacExecOutcome

    suspend fun readFile(
        sessionId: String,
        path: String,
    ): String

    suspend fun writeFile(
        sessionId: String,
        path: String,
        content: String,
    )

    suspend fun editFile(
        sessionId: String,
        path: String,
        oldText: String,
        newText: String,
    )

    suspend fun listProcesses(sessionId: String): List<CacProcessInfo>

    suspend fun readProcessLog(
        sessionId: String,
        processId: String,
        lines: Int? = null,
    ): String

    suspend fun killProcess(
        sessionId: String,
        processId: String,
    )

    suspend fun setTodos(
        sessionId: String,
        todos: List<CacTodoItem>,
    )

    suspend fun complete(
        sessionId: String,
        summary: String? = null,
    )

    suspend fun fail(
        sessionId: String,
        error: String? = null,
    )

    suspend fun getState(sessionId: String): CacSessionState

    suspend fun listSessions(): List<CacSessionState>

    /**
     * Ends a live session via daemon `checkpointStopSession` (CAC-117 / ENC-1492):
     * captures and verifies a checkpoint before stopping the sprite, returning
     * the checkpoint reference when one was captured. Throws [CacRemoteException.DaemonError]
     * if capture or verification fails (leaving the sprite alive).
     */
    suspend fun stop(sessionId: String): CacCheckpointStopResult

    suspend fun listEnvironments(): List<CacEnvironmentInfo>

    suspend fun listSessionCheckpoints(
        environment: String? = null,
        branch: String? = null,
    ): List<CacSessionCheckpoint>
}
