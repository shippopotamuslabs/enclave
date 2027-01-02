package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.application.telemetry.NoopTelemetry
import com.browntowndev.enclave.application.telemetry.Telemetry
import com.browntowndev.enclave.application.telemetry.decisionTrace
import com.browntowndev.enclave.application.telemetry.emitDecisionTraceSafely
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacProvisioningToolPolicy
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionIndependentToolPolicy
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolOutcome
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import com.browntowndev.enclave.domain.model.cac.cacSoftFailureFor
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.CodingSessionStatusParams
import com.browntowndev.enclave.domain.model.inference.EditFileParams
import com.browntowndev.enclave.domain.model.inference.KillProcessParams
import com.browntowndev.enclave.domain.model.inference.ListProcessesParams
import com.browntowndev.enclave.domain.model.inference.ListSessionCheckpointsParams
import com.browntowndev.enclave.domain.model.inference.ReadFileParams
import com.browntowndev.enclave.domain.model.inference.ReadProcessLogParams
import com.browntowndev.enclave.domain.model.inference.RunCommandParams
import com.browntowndev.enclave.domain.model.inference.SetCodingTodosParams
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.inference.ToolParameters
import com.browntowndev.enclave.domain.model.inference.WriteFileParams
import com.browntowndev.enclave.domain.model.telemetry.DecisionSurface
import com.browntowndev.enclave.domain.model.telemetry.DecisionTracePoint
import com.browntowndev.enclave.domain.model.telemetry.toTraceKind
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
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
// ENC-1432 (LongParameterList): Hilt DI constructor: each parameter is a distinct injected port/use-case
@Suppress("LongParameterList")
@Singleton
class CacCodingToolExecutor
    @Inject
    constructor(
        private val cacSessionPort: CacSessionPort,
        private val bindingStore: CacChatBindingStorePort,
        private val settingsPort: SettingsPort,
        private val lifecyclePort: CacSessionLifecyclePort,
        private val entitlementPort: EntitlementPort,
        private val clock: Clock = SystemClock(),
        private val telemetry: Telemetry = NoopTelemetry,
    ) {
        private val commandHandlers =
            CacCommandToolHandlers(cacSessionPort = cacSessionPort, lifecyclePort = lifecyclePort)
        private val fileHandlers = CacFileToolHandlers(cacSessionPort = cacSessionPort)

        suspend fun execute(request: ToolCallRequest): CacToolOutcome {
            val (params, chatId) = decodedParamsAndChatId(request)
            val settings = settingsPort.settingsFlow.first()
            val entitlementState = entitlementPort.entitlementState.value
            val cacAccess = entitlementState.toCacAccess()
            telemetry.emitDecisionTraceSafely(
                decisionTrace(
                    clock = clock,
                    point = DecisionTracePoint.SURFACE_OBSERVED,
                    surface = DecisionSurface.CODING_TOOL_GATE,
                    entitlementStateKind = entitlementState.toTraceKind(),
                    cacAccess = cacAccess,
                ),
            )
            val outcome =
                if (cacAccess != CacAccess.Live) {
                    CacToolOutcome.SoftFailure(CacToolSoftFailure(CacToolErrorCode.CAC_NOT_CONFIGURED))
                } else if (CacSessionIndependentToolPolicy.isSessionIndependent(request.toolName)) {
                    // Session-independent tools (ENC-972, ENC-1493) bypass the
                    // binding gate entirely: no binding, provisioning,
                    // terminal, or pendingStop state can block the listing.
                    when (request.toolName) {
                        ToolDefinition.LIST_SESSION_CHECKPOINTS.name -> {
                            val checkpointParams =
                                params as? ListSessionCheckpointsParams
                                    ?: throw IllegalStateException(
                                        "Unsupported session-independent tool parameters for " +
                                            "${request.toolName}: ${params::class.simpleName}",
                                    )
                            commandHandlers.listSessionCheckpointsOutcome(checkpointParams)
                        }
                        ToolDefinition.LIST_CODING_ENVIRONMENTS.name ->
                            commandHandlers.listEnvironmentsOutcome(settings)
                        else ->
                            throw IllegalStateException("Unsupported session-independent tool: ${request.toolName}")
                    }
                } else {
                    codingOutcome(params, chatId, request.toolName)
                }
            return outcome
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
                        is RunCommandParams -> commandHandlers.runCommand(sessionId, params)
                        is ReadFileParams -> fileHandlers.readFile(sessionId, params)
                        is WriteFileParams -> fileHandlers.writeFile(sessionId, params)
                        is EditFileParams -> fileHandlers.editFile(sessionId, params)
                        is ListProcessesParams -> commandHandlers.listProcesses(sessionId)
                        is ReadProcessLogParams -> commandHandlers.readProcessLog(sessionId, params)
                        is KillProcessParams -> commandHandlers.killProcess(sessionId, params)
                        is CodingSessionStatusParams -> commandHandlers.codingSessionStatus(binding)
                        is SetCodingTodosParams -> commandHandlers.setTodos(sessionId, params)
                        else -> throw IllegalStateException("Unsupported coding tool parameters: ${params::class.simpleName}")
                    }
                } catch (error: CacRemoteException) {
                    CacToolOutcome.SoftFailure(cacSoftFailureFor(error))
                }
            return outcome
        }

    }
