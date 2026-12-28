package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.application.port.inference.AgentPolicyPort
import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.DenyOutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.core.infrastructure.inference.LocalToolResultDecision
import com.browntowndev.enclave.core.infrastructure.inference.LocalToolResultPolicy
import com.browntowndev.enclave.core.infrastructure.inference.PromptTokenContext
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.util.JTokkitTokenCounter
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class LiteRtToolCallLoop(
    private val cache: ConversationSignatureCache,
    private val toolExecutor: ToolExecutorPort,
    val loggingPort: LoggingPort,
    private val agentPolicyPort: AgentPolicyPort,
    private val cancellationGate: ConversationCancellationGate,
    private val searchToolsHostCoordinator: SearchToolsHostCoordinator,
    private val nativeToolTurnRecorder: NativeToolTurnRecorder,
    private val outboundToolConfirmationPort: OutboundToolConfirmationPort = DenyOutboundToolConfirmationPort,
) {
    private val consecutiveSoftFailures = AtomicInteger(0)
    private val taintTracker = AgentTurnTaintTracker()

    fun resetForNewTurn() {
        consecutiveSoftFailures.set(0)
        taintTracker.reset()
        nativeToolTurnRecorder.reset()
    }

    suspend fun executeToolSafely(
        request: ToolCallRequest,
        turnContext: LiteRtToolContext,
    ): String {
        if (!cancellationGate.isRequestActive(turnContext.turn.requestId)) {
            loggingPort.warning(TAG, "Tool execution aborted: generation was cancelled")
            cache.markConversationDirtyForDanglingToolCall()
            throw CancellationException("Generation was cancelled")
        }

        if (request.toolName == ToolDefinition.SEARCH_TOOLS.name) {
            return handleToolSearch(
                argumentsJson = request.argumentsJson,
                chatId = request.chatId,
                turnContext = turnContext,
            )
        }

        val effectiveRequest =
            if (request.provider == "LITERT") {
                repairLiteRtToolRequest(request, turnContext.turn.toolCatalog)
            } else {
                request
            }

        val result =
            try {
                executeToolRequest(
                    effectiveRequest = effectiveRequest,
                    turnContext = turnContext,
                )
            } catch (e: CancellationException) {
                cache.markConversationDirtyForDanglingToolCall()
                throw e
            } catch (t: Throwable) {
                val rootCause = ConversationErrorMapper.rootCause(t)
                loggingPort.error(
                    TAG,
                    "Native tool call failed tool=${effectiveRequest.toolName} " +
                        "cause=${rootCause::class.java.simpleName}: ${rootCause.message}",
                    rootCause,
                )
                updateSoftFailureStreak(softFailure = true)
                ConversationErrorMapper.executionFailed(effectiveRequest.toolName, rootCause)
            }
        recordCompletedTurn(effectiveRequest.toolName, effectiveRequest.argumentsJson, result)
        return result
    }

    private suspend fun executeToolRequest(
        effectiveRequest: ToolCallRequest,
        turnContext: LiteRtToolContext,
    ): String {
        loggingPort.debug(
            TAG,
            "executeToolSafely entered tool=${effectiveRequest.toolName} provider=${effectiveRequest.provider} " +
                "modelType=${effectiveRequest.modelType}",
        )

        val rejection = toolDispatchRejection(effectiveRequest)
        if (rejection != null) return rejection

        val rawResultJson = toolExecutor.execute(effectiveRequest).resultJson
        taintTracker.recordToolCompleted(effectiveRequest.toolName)
        val turn = turnContext.turn
        val modelId = turn.modelPath?.substringAfterLast('/')
        val decision =
            LocalToolResultPolicy.evaluate(
                rawResultJson = rawResultJson,
                contextWindowTokens = turn.contextWindow,
                promptContext =
                    PromptTokenContext(
                        systemPrompt = turn.systemPrompt,
                        history = turn.history,
                        modelId = modelId,
                    ),
                transientToolResultTokens = turnContext.turnTransientToolResultTokens.get(),
                resultJsonLooksSoftFailure = agentPolicyPort::resultJsonLooksSoftFailure,
            )
        return processExecutedToolResult(
            effectiveRequest = effectiveRequest,
            turnContext = turnContext,
            turn = turn,
            modelId = modelId,
            decision = decision,
        )
    }

    private suspend fun toolDispatchRejection(effectiveRequest: ToolCallRequest): String? {
        if (
            !agentPolicyPort.shouldAllowTool(
                consecutiveSoftFailures.get().toUInt(),
                ConversationSignatureCache.MAX_SOFT_FAILURE_STREAK,
            )
        ) {
            loggingPort.warning(
                TAG,
                "soft-failure streak reached limit; refusing tool dispatch tool=${effectiveRequest.toolName}",
            )
            return LocalToolResultPolicy.buildContextWindowExceededToolError(effectiveRequest.toolName)
        }

        if (taintTracker.requiresOutboundConfirmation(effectiveRequest.toolName)) {
            val approved = outboundToolConfirmationPort.requestConfirmation(effectiveRequest.chatId, effectiveRequest.toolName)
            if (!approved) {
                loggingPort.warning(TAG, "Blocked tainted LiteRT outbound tool call tool=${effectiveRequest.toolName}")
                return OUTBOUND_TOOL_BLOCKED_JSON
            }
        }
        return null
    }

    private fun processExecutedToolResult(
        effectiveRequest: ToolCallRequest,
        turnContext: LiteRtToolContext,
        turn: LiteRtTurnSnapshot,
        modelId: String?,
        decision: LocalToolResultDecision,
    ): String {
        updateSoftFailureStreak(decision.hasErrorPayload)

        loggingPort.debug(
            TAG,
            "Native tool call completed tool=${effectiveRequest.toolName} finalPayload=${decision.finalResult.take(
                ConversationSignatureCache.TOOL_RESULT_TRUNCATE_LENGTH,
            )}",
        )

        if (decision.shouldTrackTransientToolResult) {
            cache.hasTransientToolResults = true
            turnContext.turnTransientToolResultTokens.addAndGet(
                JTokkitTokenCounter.countTokens(decision.finalResult, modelId) + TRANSIENT_TOOL_BUFFER_TOKENS,
            )
        }

        if (decision.contextFull) {
            loggingPort.warning(
                TAG,
                "Context nearly full after tool result. Truncating via Rust bridge and scheduling context recreation. " +
                    "tool=${effectiveRequest.toolName} usedTokens=${decision.totalTokens} window=${turn.contextWindow}",
            )
            cache.hasTransientToolResults = true
            return agentPolicyPort.truncateResult(
                decision.finalResult,
                ConversationSignatureCache.CONTEXT_FULL_RESULT_BUDGET_BYTES,
            )
        }

        if (decision.hasErrorPayload) {
            loggingPort.error(
                TAG,
                "Native tool call returned error payload tool=${effectiveRequest.toolName} " +
                    "provider=${effectiveRequest.provider} modelType=${effectiveRequest.modelType} " +
                    "payload=${decision.finalResult.take(ConversationSignatureCache.TOOL_RESULT_TRUNCATE_LENGTH)}",
            )
        }
        return decision.finalResult
    }

    /**
     * Intercepts `tool_discovery_tool` locally without invoking [ToolExecutorPort].
     * Updates [ConversationSignatureCache.toolActivationRegistry] (single activation source).
     */
    suspend fun handleToolSearch(
        argumentsJson: String,
        chatId: ChatId? = null,
        turnContext: LiteRtToolContext,
    ): String {
        val result =
            try {
                val turn = turnContext.turn
                val input =
                    SearchToolsHostCoordinator.inputFrom(
                        argumentsJson = argumentsJson,
                        toolCatalog = turn.toolCatalog,
                        activationRegistry = cache.toolActivationRegistry,
                        providedIndex = turn.toolSearchIndex,
                        strategy = turn.toolCallStrategy,
                        chatId = chatId,
                    )
                searchToolsHostCoordinator.execute(input).resultJson
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                val rootCause = ConversationErrorMapper.rootCause(t)
                loggingPort.error(
                    TAG,
                    "tool_discovery_tool host failed cause=${rootCause::class.java.simpleName}: ${rootCause.message}",
                    rootCause,
                )
                ConversationErrorMapper.executionFailed(ToolDefinition.SEARCH_TOOLS.name, rootCause)
            }
        recordCompletedTurn(ToolDefinition.SEARCH_TOOLS.name, argumentsJson, result)
        return result
    }

    /**
     * ENC-1242: record a turn whose result reached the native runtime, under the
     * native @Tool name the live conversation used. Single recording site for every
     * loop exit and for dispatch failures that never entered [executeToolSafely].
     */
    internal fun recordCompletedTurn(toolName: String, argumentsJson: String, resultJson: String) {
        nativeToolTurnRecorder.record(
            CompletedNativeToolTurn(
                toolName = LiteRtNativeToolsets.nativeToolName(toolName),
                argumentsJson = argumentsJson,
                resultJson = resultJson,
            ),
        )
    }

    private fun repairLiteRtToolRequest(
        request: ToolCallRequest,
        toolCatalog: List<com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry>,
    ): ToolCallRequest =
        try {
            val repaired =
                agentPolicyPort.repairTool(
                    name = request.toolName,
                    argsJson = request.argumentsJson,
                    toolNames = toolCatalog.map { it.name },
                )
            request.copy(toolName = repaired.resolvedName, argumentsJson = repaired.argumentsJson)
        } catch (t: Throwable) {
            val rootCause = ConversationErrorMapper.rootCause(t)
            loggingPort.warning(
                TAG,
                "LiteRT tool repair unavailable; using raw tool call tool=${request.toolName} " +
                    "cause=${rootCause::class.java.simpleName}: ${rootCause.message}",
            )
            request
        }

    private fun updateSoftFailureStreak(softFailure: Boolean) {
        if (softFailure) {
            consecutiveSoftFailures.incrementAndGet()
        } else {
            consecutiveSoftFailures.set(0)
        }
    }

    companion object {
        private const val TAG = "ConversationManagerPort"
        private const val TRANSIENT_TOOL_BUFFER_TOKENS = 30
        private const val OUTBOUND_TOOL_BLOCKED_JSON =
            """{"error":"outbound_tool_blocked","reason":"User declined outbound network request after private vault access."}"""
    }
}

internal class ConversationCancellationGate {
    private val currentRequestId = java.util.concurrent.atomic.AtomicInteger(0)

    @Volatile
    var isCurrentGenerationCancelled: Boolean = false

    val cancellationEpoch =
        java.util.concurrent.atomic
            .AtomicInteger(0)

    fun beginRequest(): Int {
        val requestId = currentRequestId.incrementAndGet()
        isCurrentGenerationCancelled = false
        return requestId
    }

    fun currentRequestId(): Int = currentRequestId.get()

    fun prepareForGetConversation() {
        isCurrentGenerationCancelled = false
    }

    fun cancelCurrentGeneration() {
        isCurrentGenerationCancelled = true
    }

    fun cancelCurrentGenerationIfOwner(requestId: Int) {
        if (currentRequestId.get() == requestId) {
            isCurrentGenerationCancelled = true
        }
    }

    fun cancelProcess() {
        isCurrentGenerationCancelled = true
        cancellationEpoch.incrementAndGet()
    }

    fun isRequestActive(requestId: Int): Boolean =
        currentRequestId.get() == requestId && !isCurrentGenerationCancelled
}
