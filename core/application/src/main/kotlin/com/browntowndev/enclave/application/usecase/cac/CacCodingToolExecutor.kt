package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacExecOutcome
import com.browntowndev.enclave.domain.model.cac.CacProvisioningToolPolicy
import com.browntowndev.enclave.domain.model.cac.CacSessionIndependentToolPolicy
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacTodoItem
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import com.browntowndev.enclave.domain.model.cac.cacSoftFailureFor
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.cac.cacWorkspacePathRejectionReason
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.CodingSessionStatusParams
import com.browntowndev.enclave.domain.model.inference.EditFileParams
import com.browntowndev.enclave.domain.model.inference.KillProcessParams
import com.browntowndev.enclave.domain.model.inference.ListProcessesParams
import com.browntowndev.enclave.domain.model.inference.ReadFileParams
import com.browntowndev.enclave.domain.model.inference.ReadProcessLogParams
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.SetCodingTodosParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.model.inference.WriteFileParams
import com.browntowndev.enclave.domain.util.capHeadTail
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Use case executing CAC coding tools (ENC-393/394/395): one specific unit of
 * orchestrated work — run a model-issued command/file/process/status tool
 * against the chat's bound daemon session. It consumes outbound ports only
 * ([CacSessionPort], [CacChatBindingStorePort], [SettingsPort],
 * [CacSessionLifecyclePort]) and domain types; it implements no port.
 * Binding write-back from daemon state is owned by the lifecycle port
 * (ENC-973); this executor never writes the binding store directly. The infrastructure adapter
 * (CompositeToolExecutor in :core:infrastructure:data) decodes wire
 * arguments through its codec, delegates here with typed parameters, and
 * encodes the typed [CacToolOutcome] into the agent-facing JSON result —
 * JSON serialization stays at the infrastructure boundary (ENC-394 review),
 * so this layer never formats wire output.
 *
 * The daemon session id never appears in outcomes. Daemon and transport
 * failures become typed soft failures ([CacToolSoftFailure]) the model can
 * react to, including a configuration cleared after the tools were disclosed.
 */
@Singleton
class CacCodingToolExecutor
    @Inject
    constructor(
        private val cacSessionPort: CacSessionPort,
        private val bindingStore: CacChatBindingStorePort,
        private val settingsPort: SettingsPort,
        private val lifecyclePort: CacSessionLifecyclePort,
        private val entitlementPort: EntitlementPort,
    ) {
        suspend fun execute(request: ToolCallRequest): CacToolOutcome {
            val (params, chatId) = decodedParamsAndChatId(request)
            val settings = settingsPort.settingsFlow.first()
            val cacAccess = entitlementPort.entitlementState.value.toCacAccess()
            val outcome =
                if (cacAccess != CacAccess.Live) {
                    CacToolOutcome.SoftFailure(CacToolSoftFailure(CacToolErrorCode.CAC_NOT_CONFIGURED))
                } else if (CacSessionIndependentToolPolicy.isSessionIndependent(request.toolName)) {
                    // Session-independent tools (ENC-972) bypass the binding
                    // gate entirely: no binding, provisioning, terminal, or
                    // pendingStop state can block the listing.
                    listEnvironmentsOutcome(settings)
                } else {
                    codingOutcome(params, chatId, request.toolName)
                }
            return outcome
        }

        private suspend fun listEnvironmentsOutcome(settings: SettingsData): CacToolOutcome =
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

        private fun decodedParamsAndChatId(request: ToolCallRequest): Pair<ToolParameters, ChatId> {
            val params =
                request.parameters
                    ?: throw IllegalStateException(
                        "${request.toolName} parameters must be decoded by the adapter before delegation",
                    )
            val chatId =
                request.chatId
                    ?: throw IllegalStateException("${request.toolName} requires a chat id")
            return params to chatId
        }

        private suspend fun codingOutcome(
            params: ToolParameters,
            chatId: ChatId,
            toolName: String,
        ): CacToolOutcome {
            val binding = bindingStore.get(chatId.value)
            val outcome =
                when {
                    binding == null || binding.pendingStop || binding.status.isTerminal ->
                        CacToolOutcome.SoftFailure(CacToolSoftFailure(CacToolErrorCode.NO_ACTIVE_CODING_SESSION))
                    // Tools allowed while provisioning are single-sourced in
                    // CacProvisioningToolPolicy (ENC-973): coding_session_status
                    // reads live daemon state and writes the refresh back via
                    // the lifecycle port, so a session past the initial poll
                    // window is usable again without reattach.
                    binding.status == CacSessionStatus.PROVISIONING &&
                        !CacProvisioningToolPolicy.isAllowedWhileProvisioning(toolName) ->
                        CacToolOutcome.SoftFailure(CacToolSoftFailure(CacToolErrorCode.CODING_SESSION_PROVISIONING))
                    else -> executeValid(params, binding)
                }
            return outcome
        }

        private suspend fun executeValid(
            params: ToolParameters,
            binding: CacChatBinding,
        ): CacToolOutcome {
            val sessionId = binding.sessionId
            val outcome =
                try {
                    when (params) {
                        is RunCommandParams -> runCommand(sessionId, params)
                        is ReadFileParams -> readFile(sessionId, params)
                        is WriteFileParams -> writeFile(sessionId, params)
                        is EditFileParams -> editFile(sessionId, params)
                        is ListProcessesParams -> listProcesses(sessionId)
                        is ReadProcessLogParams -> readProcessLog(sessionId, params)
                        is KillProcessParams -> killProcess(sessionId, params)
                        is CodingSessionStatusParams -> codingSessionStatus(binding)
                        is SetCodingTodosParams -> setTodos(sessionId, params)
                        else -> throw IllegalStateException("Unsupported coding tool parameters: ${params::class.simpleName}")
                    }
                } catch (error: CacRemoteException) {
                    CacToolOutcome.SoftFailure(cacSoftFailureFor(error))
                }
            return outcome
        }

        private suspend fun runCommand(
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

        private suspend fun runCommandValid(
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

        private fun completedOutcome(outcome: CacExecOutcome.Completed): CacToolOutcome.CommandCompleted {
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

        private suspend fun readFile(
            sessionId: String,
            params: ReadFileParams,
        ): CacToolOutcome {
            val invalid = invalidPathOutcome(params.path)
            val outcome =
                if (invalid != null) {
                    invalid
                } else {
                    readWindow(sessionId, params)
                }
            return outcome
        }

        private suspend fun readWindow(
            sessionId: String,
            params: ReadFileParams,
        ): CacToolOutcome.FileRead {
            val content = cacSessionPort.readFile(sessionId, params.path)
            val lines = if (content.isEmpty()) emptyList() else content.lines()
            val startLine = params.start_line.coerceAtLeast(1)
            val maxLines = (params.max_lines ?: DEFAULT_MAX_LINES).coerceIn(1, MAX_MAX_LINES)
            val from = minOf(startLine - 1, lines.size)
            val to = minOf(from + maxLines, lines.size)
            val capped = capHeadTail(lines.subList(from, to).joinToString("\n"), MAX_READ_CHARS)
            val truncated = capped.omittedChars > 0 || to < lines.size
            return CacToolOutcome.FileRead(
                path = params.path,
                content = capped.text,
                startLine = startLine,
                totalLines = lines.size,
                truncated = truncated,
            )
        }

        private suspend fun writeFile(
            sessionId: String,
            params: WriteFileParams,
        ): CacToolOutcome {
            val invalid = invalidPathOutcome(params.path)
            val outcome =
                if (invalid != null) {
                    invalid
                } else {
                    cacSessionPort.writeFile(sessionId, params.path, params.content)
                    CacToolOutcome.FileWritten(path = params.path)
                }
            return outcome
        }

        private suspend fun editFile(
            sessionId: String,
            params: EditFileParams,
        ): CacToolOutcome {
            val invalid = invalidPathOutcome(params.path)
            val outcome =
                if (invalid != null) {
                    invalid
                } else {
                    cacSessionPort.editFile(sessionId, params.path, params.old_text, params.new_text)
                    CacToolOutcome.FileWritten(path = params.path)
                }
            return outcome
        }

        private suspend fun listProcesses(sessionId: String): CacToolOutcome =
            CacToolOutcome.ProcessList(processes = cacSessionPort.listProcesses(sessionId))

        private suspend fun readProcessLog(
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

        private suspend fun killProcess(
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

        private suspend fun codingSessionStatus(binding: CacChatBinding): CacToolOutcome.SessionStatusView {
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

        private suspend fun setTodos(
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

        private fun invalidArgumentOutcome(message: String): CacToolOutcome.SoftFailure =
            CacToolOutcome.SoftFailure(CacToolSoftFailure(CacToolErrorCode.INVALID_ARGUMENT, message))

        private fun invalidPathOutcome(path: String): CacToolOutcome.SoftFailure? {
            val reason = cacWorkspacePathRejectionReason(path)
            val outcome =
                reason?.let {
                    CacToolOutcome.SoftFailure(
                        CacToolSoftFailure(
                            CacToolErrorCode.INVALID_PATH,
                            "Invalid path '$path': $it. Paths must be relative to the coding session workspace.",
                        ),
                    )
                }
            return outcome
        }

        private companion object {
            const val MAX_STREAM_CHARS = 6_000
            const val MAX_READ_CHARS = 12_000
            const val DEFAULT_MAX_LINES = 200
            const val MAX_MAX_LINES = 2_000
        }
    }
