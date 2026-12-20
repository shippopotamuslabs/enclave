package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.cac.CacProvisioningToolPolicy
import com.browntowndev.enclave.domain.model.cac.CacSessionIndependentToolPolicy
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import com.browntowndev.enclave.domain.model.cac.cacSoftFailureFor
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Host-side gate for CAC coding tools at the RustLoop interception seam (ENC-392).
 *
 * The first start_coding_session per chat is the spend-committing act: it
 * requires explicit user confirmation (reusing the outbound-tool confirmation
 * flow) before the lifecycle service creates the daemon session. Later starts
 * pass freely. Every other family tool requires an active binding: missing,
 * terminal, or tombstoned bindings soft-fail with no_active_coding_session,
 * provisioning bindings soft-fail retryably — except tools allowed while
 * provisioning per [CacProvisioningToolPolicy] (coding_session_status),
 * which pass through so the model (and the executor's lifecycle write-back)
 * can observe and refresh the live session state (ENC-973).
 * Session-independent tools per [CacSessionIndependentToolPolicy]
 * (list_coding_environments, ENC-972) always pass through.
 * stop_coding_session is handled
 * here too (ENC-395): it requires an active binding but no confirmation --
 * teardown is not the spend-committing act -- records completion via the
 * lifecycle service, and returns a handled result. Successful starts are
 * handled here (the gate owns creation) and the
 * caller companion-activates the rest of the family.
 */
internal class CacCodingToolGate(
    private val lifecycle: CacSessionLifecyclePort,
    private val confirmationPort: OutboundToolConfirmationPort,
    private val loggingPort: LoggingPort,
    private val entitlementPort: EntitlementPort,
) {
    sealed interface Decision {
        data object PassThrough : Decision

        data class SoftFail(
            val resultJson: String,
        ) : Decision

        data class Handled(
            val resultJson: String,
        ) : Decision
    }

    private val startMutex = Mutex()

    suspend fun intercept(
        call: AgentToolCall,
        chatId: ChatId,
    ): Decision {
        if (call.name !in CODING_TOOL_NAMES) return Decision.PassThrough
        // Session-independent tools (ENC-972) pass before any binding lookup
        // and never trigger confirmation.
        if (CacSessionIndependentToolPolicy.isSessionIndependent(call.name)) return Decision.PassThrough
        if (call.name == ToolDefinition.START_CODING_SESSION.name) return interceptStart(call, chatId)
        if (call.name == ToolDefinition.STOP_CODING_SESSION.name) return interceptStop(chatId)
        val binding = lifecycle.observeBinding(chatId.value).first()
        return interceptGatedTool(binding, call.name)
    }

    /** Chat ended: record completion (daemon-side) then stop, via the lifecycle service. */
    suspend fun onChatEnd(chatId: ChatId) {
        emitTerminal(chatId) { lifecycle.completeAndStop(chatId.value) }
    }

    /** Terminal generation error: record failure then stop, via the lifecycle service. */
    suspend fun onTerminalError(chatId: ChatId) {
        emitTerminal(chatId) { lifecycle.failAndStop(chatId.value) }
    }

    private suspend fun interceptStart(
        call: AgentToolCall,
        chatId: ChatId,
    ): Decision =
        startMutex.withLock {
            if (entitlementPort.entitlementState.value.toCacAccess() != CacAccess.Live) {
                return@withLock softFail(CacToolSoftFailure(CacToolErrorCode.CAC_NOT_CONFIGURED))
            }
            val binding = lifecycle.observeBinding(chatId.value).first()
            if (binding == null) {
                val approved = confirmationPort.requestConfirmation(chatId, call.name)
                if (!approved) {
                    loggingPort.debug(TAG, "User declined coding session start for chat ${chatId.value}")
                    return@withLock softFail(CacToolSoftFailure(CacToolErrorCode.CODING_SESSION_CONFIRMATION_DECLINED))
                }
            }
            val (environment, project) = parseStartArgs(call.argumentsJson)
            val created = lifecycle.createAndBind(chatId.value, environment, project)
            Decision.Handled(startResultJson(created))
        }

    private fun interceptGatedTool(
        binding: CacChatBinding?,
        toolName: String,
    ): Decision =
        when {
            binding == null || binding.pendingStop || binding.status.isTerminal ->
                softFail(CacToolSoftFailure(CacToolErrorCode.NO_ACTIVE_CODING_SESSION))
            binding.status == CacSessionStatus.PROVISIONING &&
                !CacProvisioningToolPolicy.isAllowedWhileProvisioning(toolName) ->
                softFail(CacToolSoftFailure(CacToolErrorCode.CODING_SESSION_PROVISIONING))
            else -> Decision.PassThrough
        }

    private suspend fun interceptStop(chatId: ChatId): Decision {
        val binding = lifecycle.observeBinding(chatId.value).first()
        val decision =
            when {
                binding == null || binding.pendingStop || binding.status.isTerminal ->
                    softFail(CacToolSoftFailure(CacToolErrorCode.NO_ACTIVE_CODING_SESSION))
                else -> stopActive(chatId)
            }
        return decision
    }

    private suspend fun stopActive(chatId: ChatId): Decision =
        try {
            lifecycle.completeAndStop(chatId.value)
            Decision.Handled(
                buildJsonObject {
                    put("ok", true)
                    put("stopped", true)
                }.toString(),
            )
        } catch (error: CacRemoteException) {
            softFail(cacSoftFailureFor(error))
        }

    private suspend fun emitTerminal(
        chatId: ChatId,
        action: suspend () -> Unit,
    ) {
        try {
            action()
        } catch (error: CacRemoteException) {
            loggingPort.warning(
                TAG,
                "CAC terminal emission failed for chat ${chatId.value} (${error.javaClass.simpleName})",
            )
        }
    }

    private fun parseStartArgs(argumentsJson: String): Pair<String?, String?> {
        val parsed =
            runCatching {
                val obj = Json.parseToJsonElement(argumentsJson).jsonObject
                obj.textField("environment") to obj.textField("project")
            }.getOrElse { null to null }
        return parsed
    }

    private fun JsonObject.textField(name: String): String? = this[name]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun startResultJson(binding: CacChatBinding): String {
        val json =
            buildJsonObject {
                put("status", binding.status.name.lowercase())
                put("environment", binding.environment)
                put("project", binding.project)
                put("workdir", binding.workdir)
            }
        return json.toString()
    }

    private fun softFail(failure: CacToolSoftFailure): Decision.SoftFail {
        val resultJson =
            buildJsonObject {
                put("error", failure.code.code)
                put("message", failure.message)
            }.toString()
        return Decision.SoftFail(resultJson)
    }

    companion object {
        private const val TAG = "CacCodingToolGate"

        val CODING_TOOL_NAMES: Set<String> = ToolDefinition.CODING_TOOL_NAME_SET

        /** Family tools unlocked by a successful start (ENC-392 companion activation). */
        val CODING_COMPANION_NAMES: List<String> =
            CODING_TOOL_NAMES.filter { it != ToolDefinition.START_CODING_SESSION.name }.toList()
    }
}
