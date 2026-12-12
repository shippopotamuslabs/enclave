package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacCompletionInfo
import com.browntowndev.enclave.domain.model.cac.CacCreatedSession
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentInfo
import com.browntowndev.enclave.domain.model.cac.CacEnvironmentStatus
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacFailureInfo
import com.browntowndev.enclave.domain.model.cac.CacProcessInfo
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacTodoItem

/**
 * In-memory [CacSessionPort] fake for downstream CAC tickets (ENC-380).
 * Sessions, files, and processes live in plain maps; unknown session ids
 * fail with [CacRemoteException.SessionGone] like the real daemon.
 */
class FakeCacSessionPort : CacSessionPort {
    private val sessions = linkedMapOf<String, CacSessionState>()
    private val files = linkedMapOf<String, String>()
    private var nextSessionNumber = 1
    private var nextProcessNumber = 1

    // Guards all mutable state above: the fake is shared across
    // coroutines in tests, and its critical sections never suspend,
    // so a plain monitor suffices (ENC-689).
    private val lock = Any()

    var environments: List<CacEnvironmentInfo> =
        listOf(CacEnvironmentInfo(name = "default", status = CacEnvironmentStatus.PUBLISHED, version = 1))

    override suspend fun createSession(
        environment: String?,
        project: String?,
    ): CacCreatedSession = synchronized(lock) {
        val resolvedEnvironment = environment?.takeIf { it.isNotBlank() } ?: "default"
        val resolvedProject = project?.takeIf { it.isNotBlank() } ?: "default"
        val sessionId = "fake-session-${nextSessionNumber++}"
        sessions[sessionId] =
            CacSessionState(
                sessionId = sessionId,
                status = CacSessionStatus.RUNNING,
                environment = resolvedEnvironment,
                project = resolvedProject,
                provider = "local",
            )
        CacCreatedSession(
            sessionId = sessionId,
            environment = resolvedEnvironment,
            project = resolvedProject,
            provider = "local",
            workdir = "/workspace",
            status = CacSessionStatus.RUNNING,
        )
    }

    override suspend fun execute(
        sessionId: String,
        command: String,
        timeoutMs: Long?,
        background: Boolean,
    ): CacExecOutcome = synchronized(lock) {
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
            CacExecOutcome.Completed(stdout = "", stderr = "", exitCode = 0)
        }
    }

    override suspend fun readFile(
        sessionId: String,
        path: String,
    ): String = synchronized(lock) {
        requireSession(sessionId)
        files[fileKey(sessionId, path)] ?: throw CacRemoteException.DaemonError("No such file: $path")
    }

    override suspend fun writeFile(
        sessionId: String,
        path: String,
        content: String,
    ) {
        synchronized(lock) {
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
            requireSession(sessionId)
            val key = fileKey(sessionId, path)
            val current = files[key] ?: throw CacRemoteException.DaemonError("No such file: $path")
            val index = current.indexOf(oldText)
            if (index < 0) throw CacRemoteException.DaemonError("Text not found in $path")
            files[key] = current.replaceRange(index, index + oldText.length, newText)
        }
    }

    override suspend fun listProcesses(sessionId: String): List<CacProcessInfo> =
        synchronized(lock) { requireSession(sessionId).processes }

    override suspend fun readProcessLog(
        sessionId: String,
        processId: String,
        lines: Int?,
    ): String = synchronized(lock) {
        requireSession(sessionId)
        ""
    }

    override suspend fun killProcess(
        sessionId: String,
        processId: String,
    ) {
        synchronized(lock) {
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
            sessions[sessionId] = requireSession(sessionId).copy(todos = todos)
        }
    }

    override suspend fun complete(
        sessionId: String,
        summary: String?,
    ) {
        synchronized(lock) {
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
            sessions[sessionId] =
                requireSession(sessionId)
                    .copy(
                        status = CacSessionStatus.FAILED,
                        failure = CacFailureInfo(error = error),
                    ).withRunningProcessesExited(exitCode = -1)
        }
    }

    override suspend fun getState(sessionId: String): CacSessionState =
        synchronized(lock) { requireSession(sessionId) }

    override suspend fun listSessions(): List<CacSessionState> =
        synchronized(lock) { sessions.values.toList() }

    override suspend fun stop(sessionId: String) {
        synchronized(lock) {
            sessions[sessionId] =
                requireSession(sessionId)
                    .copy(status = CacSessionStatus.STOPPED)
                    .withRunningProcessesExited(exitCode = -1)
        }
    }

    override suspend fun listEnvironments(): List<CacEnvironmentInfo> = environments

    // Terminal transitions exit every still-running process so
    // hasRunningProcess goes false, matching the real daemon (ENC-688).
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

    private fun requireSession(sessionId: String): CacSessionState =
        sessions[sessionId] ?: throw CacRemoteException.SessionGone(sessionId)

    private fun fileKey(
        sessionId: String,
        path: String,
    ): String = "$sessionId:$path"
}
