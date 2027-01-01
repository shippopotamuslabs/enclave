package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.usecase.chat.RetrievalHintActivation
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.ContextReferenceNotFoundException
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private const val TAG = "RustLoopInferenceService"

private const val NANOS_PER_MS = 1_000_000L

private const val CONTEXT_REFERENCE_NOT_FOUND_JSON =
    """{"error":"context_reference_not_found","hint":"This tool is not a search tool. """ +
        """Use search_chat_history for past conversations, web_search for web facts, """ +
        """or tool_discovery_tool for hidden tools."}"""

private val INTERNET_DEPENDENT_TOOL_NAMES =
    ToolDefinition.WEB_TOOL_NAME_SET +
        ToolDefinition.X_TOOL_NAME_SET +
        ToolDefinition.CODING_TOOL_NAME_SET

internal class RustLoopToolDispatch(
    core: RustLoopToolCore,
    services: RustLoopToolServices,
) {
    private val toolExecutor = core.toolExecutor
    private val provider = core.provider
    private val modelType = core.modelType
    private val toolActivationRegistry = core.toolActivationRegistry
    private val searchToolsHostCoordinator = services.searchToolsHostCoordinator
    private val deviceEnvironmentRepository = services.deviceEnvironmentRepository
    private val agentLoopPort = services.agentLoopPort
    private val cacCodingToolGate = services.cacCodingToolGate
internal suspend fun codingGateResult(
    call: AgentToolCall,
    options: GenerationOptions,
): AgentToolResult? =
    when (
        val decision =
            options.chatId?.let { cacCodingToolGate.intercept(call, it) } ?: CacCodingToolGate.Decision.PassThrough
    ) {
        CacCodingToolGate.Decision.PassThrough -> null
        is CacCodingToolGate.Decision.SoftFail ->
            AgentToolResult(
                callId = call.callId,
                resultJson = decision.resultJson,
                truncated = false,
                softFailure = true,
            )
        is CacCodingToolGate.Decision.Handled ->
            AgentToolResult(
                callId = call.callId,
                resultJson = decision.resultJson,
                truncated = false,
                softFailure = false,
                activatedToolNames = CacCodingToolGate.CODING_COMPANION_NAMES,
            )
    }

/**
 * Runs one tool call and stamps [AgentToolResult.durationMs] with the measured
 * wall-clock duration, on every path (routed, tool search, context reference,
 * offline synthetic, and CAC coding gate alike).
 */
internal suspend fun executeOneTool(
    call: AgentToolCall,
    options: GenerationOptions,
): AgentToolResult {
    val startedNanos = System.nanoTime()
    val result = executeOneToolInner(call, options)
    val durationMs = (System.nanoTime() - startedNanos) / NANOS_PER_MS
    return if (result.durationMs == null) result.copy(durationMs = durationMs) else result
}

internal suspend fun executeOneToolInner(
    call: AgentToolCall,
    options: GenerationOptions,
): AgentToolResult {
    if (call.name == ToolDefinition.SEARCH_TOOLS.name) {
        return handleToolSearchCall(call, options)
    }
    if (call.name == ToolDefinition.READ_CONTEXT_REFERENCE.name) {
        toolActivationRegistry.applySearchActivations(
            activatedNames = listOf(ToolDefinition.READ_CONTEXT_REFERENCE.name),
            chatId = options.chatId,
        )
        return handleReadContextReference(call)
    }
    if (call.name in INTERNET_DEPENDENT_TOOL_NAMES && !deviceEnvironmentRepository.isNetworkAvailable()) {
        // ENC-1472: name the rejected tool. This set also covers the coding
        // family, so a fixed "Web search and X tools" message misnamed every
        // rejected coding (and X) call.
        return AgentToolResult(
            callId = call.callId,
            resultJson =
                buildJsonObject {
                    put("error", "network_unavailable")
                    put("tool", call.name)
                    put(
                        "message",
                        "No internet access. ${call.name} requires internet access and is unavailable while offline.",
                    )
                }.toString(),
            truncated = false,
            softFailure = true,
        )
    }
    // ENC-1319: the gate runs inside the same containment as normal tool
    // execution. An escaping gate throw kills the producer channel and
    // the turn settles with the still-RUNNING call marked interrupted, so
    // any gate failure becomes a soft-fail result here. The gate maps
    // CacRemoteException onto its typed soft failures first; this catch
    // is the safety net for everything else on the intercept path.
    // Cancellation rethrows: user Stop must still cancel the turn.
    val gateResult =
        try {
            codingGateResult(call, options)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            DebugLog.e(TAG, "coding gate threw tool=${call.name} callId=${call.callId}", t)
            AgentToolResult(
                callId = call.callId,
                resultJson = errorJson(call, t),
                truncated = false,
                softFailure = true,
            )
        }
    gateResult?.let { return it }
    return try {
        runToolExecution(call = call, options = options)
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        DebugLog.e(TAG, "tool execution threw tool=${call.name} callId=${call.callId}", t)
        AgentToolResult(
            callId = call.callId,
            resultJson = errorJson(call, t),
            truncated = false,
            softFailure = true,
        )
    }
}

internal suspend fun runToolExecution(
    call: AgentToolCall,
    options: GenerationOptions,
): AgentToolResult {
    val request =
        ToolCallRequest(
            toolName = call.name,
            argumentsJson = call.argumentsJson,
            provider = provider,
            modelType = modelType,
            modelId = options.modelId ?: modelType.name,
            chatId = options.chatId,
            userMessageId = options.userMessageId,
            assistantMessageId = options.assistantMessageId,
        )
    DebugLog.i(
        TAG,
        "Executing tool call: name=${call.name} callId=${call.callId} argsChars=${call.argumentsJson.length}",
    )
    val result = toolExecutor.execute(request)
    DebugLog.i(
        TAG,
        "Tool call completed: name=${call.name} callId=${call.callId} resultChars=${result.resultJson.length}",
    )
    return AgentToolResult(
        callId = call.callId,
        resultJson = result.resultJson,
        truncated = false,
        softFailure = false,
    )
}

internal fun applyHintActivationsFromToolResults(
    results: List<AgentToolResult>,
    options: GenerationOptions,
) {
    val hinted =
        RetrievalHintActivation.toolsFromToolResults(results) +
            results.flatMap { it.activatedToolNames }
    toolActivationRegistry.applySearchActivations(
        activatedNames = hinted,
        chatId = options.chatId,
    )
}

internal suspend fun handleToolSearchCall(
    call: AgentToolCall,
    options: GenerationOptions,
): AgentToolResult {
    val searchCatalog =
        options.toolCatalog.ifEmpty {
            toolDefinitionLookupPool(options).map { it.catalogEntry() }
        }
    val resolution =
        searchToolsHostCoordinator.executeFromArguments(
            argumentsJson = call.argumentsJson,
            toolCatalog = searchCatalog,
            activationRegistry = toolActivationRegistry,
            providedIndex = options.toolSearchIndex,
            strategy = options.toolCallStrategy,
            chatId = options.chatId,
        )
    return AgentToolResult(
        callId = call.callId,
        resultJson = resolution.resultJson,
        truncated = false,
        softFailure = false,
        activatedToolNames = resolution.activatedToolNames,
    )
}

internal suspend fun handleReadContextReference(call: AgentToolCall): AgentToolResult {
    val referenceId =
        suspendRunCatching {
            Json
                .parseToJsonElement(call.argumentsJson)
                .jsonObject["reference_id"]
                ?.jsonPrimitive
                ?.content
        }.getOrNull()
            ?: return AgentToolResult(
                callId = call.callId,
                resultJson = CONTEXT_REFERENCE_NOT_FOUND_JSON,
                truncated = false,
                softFailure = true,
            )
    return try {
        val content = agentLoopPort.readContextReference(referenceId)
        AgentToolResult(
            callId = call.callId,
            resultJson = content,
            truncated = false,
            softFailure = false,
        )
    } catch (e: CancellationException) {
        throw e
    } catch (@Suppress("SwallowedException") e: ContextReferenceNotFoundException) {
        DebugLog.d(TAG, "read_context_reference missing id=$referenceId")
        return AgentToolResult(
            callId = call.callId,
            resultJson = CONTEXT_REFERENCE_NOT_FOUND_JSON,
            truncated = false,
            softFailure = true,
        )
    } catch (t: Throwable) {
        DebugLog.e(TAG, "read_context_reference failed id=$referenceId", t)
        AgentToolResult(
            callId = call.callId,
            resultJson = errorJson(call, t),
            truncated = false,
            softFailure = true,
        )
    }
}

internal fun errorJson(
    call: AgentToolCall,
    throwable: Throwable,
): String =
    buildJsonObject {
        put("error", "tool_execution_failed")
        put("tool", call.name)
        put("exception", throwable::class.java.simpleName)
        put("message", throwable.message ?: "Unknown error")
    }.toString()
}
