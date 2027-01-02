package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult
import com.browntowndev.enclave.domain.model.cac.CacCompletionInfo
import com.browntowndev.enclave.domain.model.cac.CacCreateSessionRequest
import com.browntowndev.enclave.domain.model.cac.CacCreatedSession
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacFailureInfo
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionCheckpoint
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacTodoItem

/**
 * In-memory [CacSessionPort] fake for downstream CAC tickets (ENC-380).
 * Sessions, files, and processes live in plain maps; unknown session ids
 * fail with [CacRemoteException.SessionGone] like the real daemon.
 */
// ENC-1436 (TooManyFunctions, LargeClass): Test fake mirrors CacSessionPort method-for-method; splitting scatters the substituted surface.
@Suppress("TooManyFunctions", "LargeClass")
class FakeCacSessionPort : CacSessionPort {
    private val sessions = linkedMapOf<String, CacSessionState>()
    private val files = linkedMapOf<String, String>()
    private var nextSessionNumber = 1
    private var nextProcessNumber = 1

    // Guards all mutable state above: the fake is shared across
    // coroutines in tests, and its critical sections never suspend,
    // so a plain monitor suffices (ENC-689).
    private val lock = Any()

    /** Ordered record of lifecycle-relevant calls, e.g. complete:<sessionId>. */
    val calls = mutableListOf<String>()

    /** Ordered record of coding tool calls, e.g. execute or readFile:<path>. */
    val toolCalls = mutableListOf<String>()

    /** Queued foreground outcomes returned by successive [execute] calls before the empty default. */
    val execOutcomes = ArrayDeque<CacExecOutcome.Completed>()

    /** Status reported by [createSession] for new sessions. */
    var createStatus: CacSessionStatus = CacSessionStatus.RUNNING

    /** Initial [getState] calls per created session that still report PROVISIONING. */
    var provisioningGetStateResponses: Int = 0

    /** Status a provisioning session settles into once its provisioning responses run out. */
    var settledStatus: CacSessionStatus = CacSessionStatus.RUNNING

    /** Outbox placement reported by [createSession] (ENC-1466); empty by default. */
    var createOutboxDir: String = ""

    var createOutboxGuidance: String = ""

    private val provisioningResponsesBySession = linkedMapOf<String, Int>()

    var createFailure: CacRemoteException? = null
    var getStateFailure: CacRemoteException? = null
    var throwUnexpectedOnGetState: Boolean = false
    var completeFailure: CacRemoteException? = null
    var failFailure: CacRemoteException? = null
    var stopFailure: CacRemoteException? = null
    var stopResult: CacCheckpointStopResult = CacCheckpointStopResult()
    var executeFailure: CacRemoteException? = null
    var readFileFailure: CacRemoteException? = null
    var writeFileFailure: Throwable? = null
    var editFileFailure: CacRemoteException? = null
    var listProcessesFailure: CacRemoteException? = null
    var readProcessLogFailure: CacRemoteException? = null
    var killProcessFailure: CacRemoteException? = null
    var setTodosFailure: CacRemoteException? = null
    var listEnvironmentsFailure: CacRemoteException? = null
    var listSessionCheckpointsFailure: CacRemoteException? = null

    /** Generic failure for checkpoint listing; thrown when no typed failure is set (ENC-1494). */
    var listSessionCheckpointsThrowable: Throwable? = null
    var lastListCheckpointsEnvironment: String? = null
    var lastListCheckpointsBranch: String? = null
    var lastCreateBranch: String? = null
    var lastCreateCheckpointId: String? = null
    var checkpoints: List<CacSessionCheckpoint> = emptyList()

    private val processLogs = mutableMapOf<String, String>()

    fun seedProcessLog(
        processId: String,
        log: String,
    ) {
        synchronized(lock) {
            processLogs[processId] = log
        }
    }

    fun seedFile(
        sessionId: String,
        path: String,
        content: String,
    ) {
        synchronized(lock) {
            files[fileKey(sessionId, path)] = content
        }
    }

    fun seedState(state: CacSessionState) {
        synchronized(lock) {
            sessions[state.sessionId] = state
        }
    }

    var environments: List<CacEnvironmentInfo> =
        listOf(CacEnvironmentInfo(name = "default", status = CacEnvironmentStatus.PUBLISHED, version = 1))

    override suspend fun createSession(request: CacCreateSessionRequest): CacCreatedSession = synchronized(lock) {
        calls += "createSession"
        lastCreateBranch = request.branch
        lastCreateCheckpointId = request.checkpointId
        createFailure?.let { throw it }
        val resolvedEnvironment = request.environment?.takeIf { it.isNotBlank() } ?: "default"
        val resolvedProject = request.project?.takeIf { it.isNotBlank() } ?: "default"
        val sessionId = "fake-session-${nextSessionNumber++}"
        sessions[sessionId] =
            CacSessionState(
                sessionId = sessionId,
                status = createStatus,
                environment = resolvedEnvironment,
                project = resolvedProject,
                provider = "local",
            )
        val created =
            CacCreatedSession(
                sessionId = sessionId,
                environment = resolvedEnvironment,
                project = resolvedProject,
                provider = "local",
                workdir = "/workspace",
                status = createStatus,
                outboxDir = createOutboxDir,
                outboxGuidance = createOutboxGuidance,
            )
        provisioningResponsesBySession[sessionId] = provisioningGetStateResponses
        created
    }

    override suspend fun execute(
        sessionId: String,
        command: String,
        timeoutMs: Long?,
        background: Boolean,
    ): CacExecOutcome = synchronized(lock) {
        toolCalls += "execute"
        executeFailure?.let { throw it }
        val state = requireSession(sessionId)
        if (background) {
            val processId = "fake-process-${nextProcessNumber++}"
            sessions[sessionId] =
                state.copy(
                    processes =
                        state.processes +
                            CacProcessInfo(
                                processId = processId,
                                command = command,
                                startedAt = "2026-01-01T00:00:00Z",
                            ),
                )
            CacExecOutcome.Background(processId)
        } else {
            execOutcomes.removeFirstOrNull() ?: CacExecOutcome.Completed(stdout = "", stderr = "", exitCode = 0)
        }
    }

    override suspend fun readFile(
        sessionId: String,
        path: String,
    ): String = synchronized(lock) {
        toolCalls += "readFile:$path"
        readFileFailure?.let { throw it }
        requireSession(sessionId)
        files[fileKey(sessionId, path)] ?: throw CacRemoteException.DaemonError("No such file: $path")
    }

    override suspend fun writeFile(
        sessionId: String,
        path: String,
        content: String,
    ) {
        synchronized(lock) {
            toolCalls += "writeFile:$path"
            writeFileFailure?.let { throw it }
            requireSession(sessionId)
            files[fileKey(sessionId, path)] = content
        }
    }

    override suspend fun editFile(
        sessionId: String,
        path: String,
        oldText: String,
        newText: String,
    ) {
        synchronized(lock) {
            toolCalls += "editFile:$path"
            editFileFailure?.let { throw it }
            requireSession(sessionId)
            val key = fileKey(sessionId, path)
            val current = files[key] ?: throw CacRemoteException.DaemonError("No such file: $path")
            val index = current.indexOf(oldText)
            if (index < 0) throw CacRemoteException.DaemonError("Text not found in $path")
            files[key] = current.replaceRange(index, index + oldText.length, newText)
        }
    }

    override suspend fun listProcesses(sessionId: String): List<CacProcessInfo> = synchronized(lock) {
        toolCalls += "listProcesses"
        listProcessesFailure?.let { throw it }
        requireSession(sessionId).processes
    }

    override suspend fun readProcessLog(
        sessionId: String,
        processId: String,
        lines: Int?,
    ): String = synchronized(lock) {
        toolCalls += "readProcessLog:$processId:$lines"
        readProcessLogFailure?.let { throw it }
        val state = requireSession(sessionId)
        if (state.processes.none { it.processId == processId }) {
            throw CacRemoteException.DaemonError("No such process: $processId")
        }
        val log = processLogs[processId] ?: ""
        if (lines == null) {
            log
        } else {
            log.lines().takeLast(lines.coerceAtLeast(0)).joinToString("\n")
        }
    }

    override suspend fun killProcess(
        sessionId: String,
        processId: String,
    ) {
        synchronized(lock) {
            toolCalls += "killProcess:$processId"
            killProcessFailure?.let { throw it }
            val state = requireSession(sessionId)
            sessions[sessionId] =
                state.copy(
                    processes =
                        state.processes.map { process ->
                            if (process.processId == processId) {
                                process.copy(exitedAt = "2026-01-01T00:00:00Z", exitCode = -1)
                            } else {
                                process
                            }
                        },
                )
        }
    }

    override suspend fun setTodos(
        sessionId: String,
        todos: List<CacTodoItem>,
    ) {
        synchronized(lock) {
            toolCalls += "setTodos"
            setTodosFailure?.let { throw it }
            sessions[sessionId] = requireSession(sessionId).copy(todos = todos)
        }
    }

    override suspend fun complete(
        sessionId: String,
        summary: String?,
    ) {
        synchronized(lock) {
            calls += "complete:$sessionId"
            completeFailure?.let { throw it }
            sessions[sessionId] =
                requireSession(sessionId)
                    .copy(
                        status = CacSessionStatus.DONE,
                        completion = CacCompletionInfo(summary = summary),
                    ).withRunningProcessesExited(exitCode = 0)
        }
    }

    override suspend fun fail(
        sessionId: String,
        error: String?,
    ) {
        synchronized(lock) {
            calls += "fail:$sessionId"
            failFailure?.let { throw it }
            sessions[sessionId] =
                requireSession(sessionId)
                    .copy(
                        status = CacSessionStatus.FAILED,
                        failure = CacFailureInfo(error = error),
                    ).withRunningProcessesExited(exitCode = -1)
        }
    }

    override suspend fun getState(sessionId: String): CacSessionState = synchronized(lock) {
        calls += "getState:$sessionId"
        if (throwUnexpectedOnGetState) throw IllegalStateException("unexpected getState failure")
        getStateFailure?.let { throw it }
        val state = requireSession(sessionId)
        val remaining = provisioningResponsesBySession[sessionId] ?: 0
        if (remaining > 0) {
            provisioningResponsesBySession[sessionId] = remaining - 1
            if (remaining == 1) {
                sessions[sessionId] = state.copy(status = settledStatus)
            }
            state.copy(status = CacSessionStatus.PROVISIONING)
        } else {
            state
        }
    }

    override suspend fun listSessions(): List<CacSessionState> =
        synchronized(lock) { sessions.values.toList() }

    override suspend fun stop(sessionId: String): CacCheckpointStopResult =
        synchronized(lock) {
            calls += "stop:$sessionId"
            stopFailure?.let { throw it }
            sessions[sessionId] =
                requireSession(sessionId)
                    .copy(status = CacSessionStatus.STOPPED)
                    .withRunningProcessesExited(exitCode = -1)
            stopResult
        }

    override suspend fun listEnvironments(): List<CacEnvironmentInfo> = synchronized(lock) {
        toolCalls += "listEnvironments"
        listEnvironmentsFailure?.let { throw it }
        environments
    }

    override suspend fun listSessionCheckpoints(
        environment: String?,
        branch: String?,
    ): List<CacSessionCheckpoint> = synchronized(lock) {
        toolCalls += "listSessionCheckpoints"
        lastListCheckpointsEnvironment = environment
        lastListCheckpointsBranch = branch
        listSessionCheckpointsFailure?.let { throw it }
        listSessionCheckpointsThrowable?.let { throw it }
        checkpoints.filter { ckpt ->
            (environment.isNullOrBlank() || ckpt.environment == environment) &&
                (branch.isNullOrBlank() || ckpt.branch == branch)
        }
    }

    // Terminal transitions exit every still-running process so
    // hasRunningProcess goes false, matching the real daemon (ENC-688).
    // copy() keeps any recorded completion/failure, so a stop after a
    // terminal outcome preserves it.
    private fun CacSessionState.withRunningProcessesExited(exitCode: Int): CacSessionState =
        copy(
            processes =
                processes.map { process ->
                    if (process.isRunning) {
                        process.copy(exitedAt = "2026-01-01T00:00:00Z", exitCode = exitCode)
                    } else {
                        process
                    }
                },
        )

    private fun requireSession(sessionId: String): CacSessionState = sessions[sessionId] ?: throw CacRemoteException.SessionGone(sessionId)

    private fun fileKey(
        sessionId: String,
        path: String,
    ): String = "$sessionId:$path"
}
