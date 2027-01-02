package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import com.browntowndev.enclave.domain.model.cac.cacSoftFailureFor
import com.browntowndev.enclave.domain.model.inference.KillProcessParams
import com.browntowndev.enclave.domain.model.inference.ListSessionCheckpointsParams
import com.browntowndev.enclave.domain.model.inference.ReadProcessLogParams
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.SetCodingTodosParams
import com.browntowndev.enclave.domain.util.capHeadTail

internal class CacCommandToolHandlers(
    private val cacSessionPort: CacSessionPort,
    private val lifecyclePort: CacSessionLifecyclePort,
) {
    internal suspend fun listEnvironmentsOutcome(settings: SettingsData): CacToolOutcome =
        try {
            val defaults = settings.cacConfig
            CacToolOutcome.EnvironmentList(
                environments = cacSessionPort.listEnvironments(),
                defaultEnvironment = defaults.defaultEnvironment,
                defaultProject = defaults.defaultProject,
            )
        } catch (error: CacRemoteException) {
            CacToolOutcome.SoftFailure(cacSoftFailureFor(error))
        }

    internal suspend fun listSessionCheckpointsOutcome(params: ListSessionCheckpointsParams): CacToolOutcome =
        try {
            CacToolOutcome.CheckpointList(
                checkpoints =
                    cacSessionPort.listSessionCheckpoints(
                        environment = params.environment?.takeIf { it.isNotBlank() },
                        branch = params.branch?.takeIf { it.isNotBlank() },
                    ),
            )
        } catch (error: CacRemoteException) {
            CacToolOutcome.SoftFailure(cacSoftFailureFor(error))
        }

    internal suspend fun runCommand(
        sessionId: String,
        params: RunCommandParams,
    ): CacToolOutcome {
        val outcome =
            if (params.command.isBlank()) {
                CacToolOutcome.SoftFailure(
                    CacToolSoftFailure(
                        CacToolErrorCode.INVALID_ARGUMENT,
                        "Tool argument 'command' is required and must not be blank",
                    ),
                )
            } else {
                runCommandValid(sessionId, params)
            }
        return outcome
    }

    internal suspend fun runCommandValid(
        sessionId: String,
        params: RunCommandParams,
    ): CacToolOutcome {
        val outcome = cacSessionPort.execute(sessionId, params.command, params.timeout_ms, params.background)
        val result =
            when (outcome) {
                is CacExecOutcome.Completed -> completedOutcome(outcome)
                is CacExecOutcome.Background -> CacToolOutcome.CommandBackground(processId = outcome.processId)
            }
        return result
    }

    internal fun completedOutcome(outcome: CacExecOutcome.Completed): CacToolOutcome.CommandCompleted {
        val stdout = capHeadTail(outcome.stdout, MAX_STREAM_CHARS)
        val stderr = capHeadTail(outcome.stderr, MAX_STREAM_CHARS)
        val omitted = stdout.omittedChars + stderr.omittedChars
        return CacToolOutcome.CommandCompleted(
            exitCode = outcome.exitCode,
            stdout = stdout.text,
            stderr = stderr.text,
            truncated = omitted > 0,
            omittedChars = omitted,
        )
    }

    internal suspend fun listProcesses(sessionId: String): CacToolOutcome =
        CacToolOutcome.ProcessList(processes = cacSessionPort.listProcesses(sessionId))

    internal suspend fun readProcessLog(
        sessionId: String,
        params: ReadProcessLogParams,
    ): CacToolOutcome {
        val outcome =
            if (params.process_id.isBlank()) {
                invalidArgumentOutcome("Tool argument 'process_id' is required and must not be blank")
            } else {
                val capped =
                    capHeadTail(
                        cacSessionPort.readProcessLog(sessionId, params.process_id, params.lines),
                        MAX_STREAM_CHARS,
                    )
                CacToolOutcome.ProcessLog(
                    processId = params.process_id,
                    log = capped.text,
                    truncated = capped.omittedChars > 0,
                    omittedChars = capped.omittedChars,
                )
            }
        return outcome
    }

    internal suspend fun killProcess(
        sessionId: String,
        params: KillProcessParams,
    ): CacToolOutcome {
        val outcome =
            if (params.process_id.isBlank()) {
                invalidArgumentOutcome("Tool argument 'process_id' is required and must not be blank")
            } else {
                cacSessionPort.killProcess(sessionId, params.process_id)
                CacToolOutcome.ProcessKilled(processId = params.process_id)
            }
        return outcome
    }

    internal suspend fun codingSessionStatus(binding: CacChatBinding): CacToolOutcome.SessionStatusView {
        val state = cacSessionPort.getState(binding.sessionId)
        val refreshed = lifecyclePort.refreshBindingFromDaemonState(binding.chatId, state)
        val viewBinding = refreshed ?: binding.refreshedFrom(state, binding.updatedAtEpochMs)
        return CacToolOutcome.SessionStatusView(
            status = state.status,
            environment = viewBinding.environment,
            project = viewBinding.project,
            workdir = viewBinding.workdir,
            todos = state.todos,
            createdAt = state.createdAt,
            lastActivityAt = state.lastActivityAt,
            error = state.failure?.error,
        )
    }

    internal suspend fun setTodos(
        sessionId: String,
        params: SetCodingTodosParams,
    ): CacToolOutcome {
        val outcome =
            if (params.todos.any { it.isBlank() }) {
                invalidArgumentOutcome("Tool argument 'todos' must not contain blank entries")
            } else {
                cacSessionPort.setTodos(
                    sessionId,
                    params.todos.map { CacTodoItem.normalized(text = it) },
                )
                CacToolOutcome.TodosUpdated(count = params.todos.size)
            }
        return outcome
    }
}
