package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.cac.CacProvisioningToolPolicy
import com.browntowndev.enclave.domain.model.cac.CacSessionIndependentToolPolicy
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacToolErrorCode
import com.browntowndev.enclave.domain.model.cac.CacToolSoftFailure
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.model.cac.cacSoftFailureFor
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.buildJsonObject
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
    private val entitlementPort: EntitlementPort,
    private val livingDocumentEditContext: suspend (ChatId) -> LivingDocumentEditContext? = { null },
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

    /**
     * Edit-context resolution is best-effort (ENC-1093): a Library read
     * failure logs and falls back to a plain new-document session instead
     * of aborting the turn. Cancellation always propagates.
     */
    private suspend fun resolveEditContext(chatId: ChatId): LivingDocumentEditContext? =
        try {
            livingDocumentEditContext(chatId)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            DebugLog.w(
                TAG,
                "Living document context resolution failed for chat ${chatId.value}; starting a new-document session",
                e,
            )
            null
        }

    /** Chat ended: record completion (daemon-side) then stop, via the lifecycle service. */
    suspend fun onChatEnd(chatId: ChatId) {
        emitTerminal(chatId) { lifecycle.completeAndStop(chatId.value) }
    }

    /** Terminal generation error: record failure then stop, via the lifecycle service. */
    suspend fun onTerminalError(chatId: ChatId) {
        emitTerminal(chatId) { lifecycle.failAndStop(chatId.value) }
    }

    /**
     * ENC-1319: every post-entitlement failure on this path — binding
     * observation, the approval wait, and the post-approval
     * [CacSessionLifecyclePort.createAndBind] — becomes a model-visible
     * soft fail, exactly like deny. An escaping throw here kills the
     * agent-loop producer channel and the turn settles with the
     * still-RUNNING call marked interrupted. Cancellation (user Stop
     * during the approval wait) is not a [CacRemoteException] and
     * propagates unchanged.
     */
    private suspend fun interceptStart(
        call: AgentToolCall,
        chatId: ChatId,
    ): Decision =
        startMutex.withLock {
            if (entitlementPort.entitlementState.value.toCacAccess() != CacAccess.Live) {
                return@withLock softFail(CacToolSoftFailure(CacToolErrorCode.CAC_NOT_CONFIGURED))
            }
            // ENC-1471: malformed arguments soft-fail before any confirmation
            // prompt or session creation; they must not silently start a
            // session in the default environment/project.
            val (environment, project) =
                parseStartArgs(call.argumentsJson)
                    ?: return@withLock softFail(
                        CacToolSoftFailure(
                            CacToolErrorCode.INVALID_ARGUMENT,
                            "Invalid arguments for start_coding_session: expected a JSON object with " +
                                "optional string 'environment' and 'project'. Retry with valid arguments; " +
                                "no session was started.",
                        ),
                    )
            try {
                val binding = lifecycle.observeBinding(chatId.value).first()
                if (binding == null) {
                    val approved = confirmationPort.requestConfirmation(chatId, call.name)
                    if (!approved) {
                        DebugLog.d(TAG, "User declined coding session start for chat ${chatId.value}")
                        return@withLock softFail(CacToolSoftFailure(CacToolErrorCode.CODING_SESSION_CONFIRMATION_DECLINED))
                    }
                }
                // ENC-1093: a chat with an attached Library document starts its
                // session as an edit session for that document; the lifecycle
                // write injects the contract plus state/schema context.
                val created = lifecycle.createAndBind(chatId.value, environment, project, resolveEditContext(chatId))
                Decision.Handled(startResultJson(created))
            } catch (error: CacRemoteException) {
                DebugLog.w(TAG, "Coding session start failed for chat ${chatId.value}", error)
                softFail(cacSoftFailureFor(error))
            }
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
            DebugLog.w(
                TAG,
                "CAC terminal emission failed for chat ${chatId.value} (${error.javaClass.simpleName})",
            )
        }
    }

    companion object {
        private const val TAG = "CacCodingToolGate"

        val CODING_TOOL_NAMES: Set<String> = ToolDefinition.CODING_TOOL_NAME_SET

        /** Family tools unlocked by a successful start (ENC-392 companion activation). */
        val CODING_COMPANION_NAMES: List<String> =
            CODING_TOOL_NAMES.filter { it != ToolDefinition.START_CODING_SESSION.name }.toList()
    }
}
