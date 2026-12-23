package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.usecase.chat.RetrievalHintActivation
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.artifact.ArtifactGenerationRequest
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.ContextReferenceNotFoundException
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolCallRequest
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.util.AppendBlocksToolResultParser
import com.browntowndev.enclave.domain.util.MediaResultParser
import com.browntowndev.enclave.domain.util.WebSearchResultParser
import com.browntowndev.enclave.domain.util.malformedReasonOrNull
import com.browntowndev.enclave.domain.util.parsedOrNull
import com.browntowndev.enclave.domain.util.suspendRunCatching
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private const val TAG = "RustLoopInferenceService"

private const val CONTEXT_REFERENCE_NOT_FOUND_JSON =
    """{"error":"context_reference_not_found","hint":"This tool is not a search tool. """ +
        """Use search_chat_history for past conversations, web_search for web facts, """ +
        """or tool_discovery_tool for hidden tools."}"""
private const val OUTBOUND_TOOL_BLOCKED_JSON =
    """{"error":"outbound_tool_blocked","reason":"User declined outbound network request after private vault access."}"""

// Composed from the named family groupings on ToolDefinition (ENC-985).
private val INTERNET_DEPENDENT_TOOL_NAMES =
    ToolDefinition.WEB_TOOL_NAME_SET +
        ToolDefinition.X_TOOL_NAME_SET +
        ToolDefinition.CODING_TOOL_NAME_SET

private val MEDIA_SIDE_EFFECT_TOOL_NAMES =
    setOf(
        ToolDefinition.GENERATE_IMAGE.name,
        ToolDefinition.GENERATE_VIDEO.name,
        ToolDefinition.GENERATE_MUSIC.name,
    )


/** Full eligible tool set for mapping Rust-emitted active names back to [ToolDefinition]. */
internal fun toolDefinitionLookupPool(options: GenerationOptions): List<ToolDefinition> {
    val byName = LinkedHashMap<String, ToolDefinition>()
    options.toolCatalog.forEach { entry ->
        ToolDefinition.fromName(entry.name)?.let { byName[it.name] = it }
    }
    options.activeTools.forEach { byName[it.name] = it }
    return byName.values.toList()
}

/**
 * Tool execution for [RustLoopInferenceService]: the taint-guarded batch
 * runner, the CAC coding gate seam, single-tool dispatch, tool search and
 * context-reference handling, and tool-result side effects. Extracted
 * verbatim from RustLoopInferenceService (ENC-795); the session tool
 * activation registry stays owned by the service and is passed in.
 */
internal class RustLoopToolExecutor(
    private val toolExecutor: ToolExecutorPort,
    private val loggingPort: LoggingPort,
    private val provider: String,
    private val modelType: ModelType,
    private val toolActivationRegistry: ToolSessionActivationRegistry,
    private val searchToolsHostCoordinator: SearchToolsHostCoordinator,
    private val deviceEnvironmentRepository: DeviceEnvironmentPort,
    private val agentLoopPort: AgentLoopPort,
    private val cacCodingToolGate: CacCodingToolGate,
    private val outboundToolConfirmationPort: OutboundToolConfirmationPort,
) {
    suspend fun executeToolsWithTaintGuard(
        calls: List<AgentToolCall>,
        options: GenerationOptions,
        taintTracker: AgentTurnTaintTracker,
    ): List<AgentToolResult> {
        val batchReadsVault = calls.any { it.name in AgentTurnTaintTracker.PRIVATE_VAULT_TOOLS }
        if (!taintTracker.hasPrivateVaultRead && !batchReadsVault) {
            return executeUnguardedToolBatch(
                calls = calls,
                options = options,
                taintTracker = taintTracker,
            )
        }

        val indexedCalls = calls.withIndex().toList()
        val (outboundCalls, nonOutboundCalls) =
            indexedCalls.partition { (_, call) -> taintTracker.isOutboundTool(call.name) }
        val resultsByIndex = arrayOfNulls<AgentToolResult>(calls.size)

        executeNonOutboundTools(
            nonOutboundCalls = nonOutboundCalls,
            resultsByIndex = resultsByIndex,
            options = options,
            taintTracker = taintTracker,
        )
        executeOutboundToolsSequentially(
            outboundCalls = outboundCalls,
            resultsByIndex = resultsByIndex,
            options = options,
            taintTracker = taintTracker,
        )

        val results = resultsByIndex.mapIndexed { index, result -> requireNotNull(result) { "Missing tool result at $index" } }
        applyHintActivationsFromToolResults(results, options)
        return results
    }

    private suspend fun executeUnguardedToolBatch(
        calls: List<AgentToolCall>,
        options: GenerationOptions,
        taintTracker: AgentTurnTaintTracker,
    ): List<AgentToolResult> {
        val results =
            coroutineScope {
                calls
                    .map { call ->
                        async(Dispatchers.IO) { executeOneTool(call, options) }
                    }.awaitAll()
            }
        calls.zip(results).forEach { (call, result) ->
            if (!result.softFailure) {
                taintTracker.recordToolCompleted(call.name)
            }
        }
        applyHintActivationsFromToolResults(results, options)
        return results
    }

    private suspend fun executeNonOutboundTools(
        nonOutboundCalls: List<IndexedValue<AgentToolCall>>,
        resultsByIndex: Array<AgentToolResult?>,
        options: GenerationOptions,
        taintTracker: AgentTurnTaintTracker,
    ) {
        coroutineScope {
            nonOutboundCalls
                .map { (index, call) ->
                    async(Dispatchers.IO) {
                        val result = executeOneTool(call, options)
                        if (!result.softFailure) {
                            taintTracker.recordToolCompleted(call.name)
                        }
                        index to result
                    }
                }.awaitAll()
                .forEach { (index, result) -> resultsByIndex[index] = result }
        }
    }

    private suspend fun executeOutboundToolsSequentially(
        outboundCalls: List<IndexedValue<AgentToolCall>>,
        resultsByIndex: Array<AgentToolResult?>,
        options: GenerationOptions,
        taintTracker: AgentTurnTaintTracker,
    ) {
        for ((index, call) in outboundCalls) {
            val result =
                executeOutboundTool(
                    call = call,
                    options = options,
                    taintTracker = taintTracker,
                )
            if (!result.softFailure) {
                taintTracker.recordToolCompleted(call.name)
            }
            resultsByIndex[index] = result
        }
    }

    private suspend fun executeOutboundTool(
        call: AgentToolCall,
        options: GenerationOptions,
        taintTracker: AgentTurnTaintTracker,
    ): AgentToolResult {
        if (!taintTracker.requiresOutboundConfirmation(call.name)) {
            return executeOneTool(call, options)
        }
        val approved = outboundToolConfirmationPort.requestConfirmation(options.chatId, call.name)
        if (approved) {
            return executeOneTool(call, options)
        }
        loggingPort.warning(TAG, "Blocked tainted outbound tool call tool=${call.name}")
        return blockedOutboundToolResult(call)
    }

    private fun blockedOutboundToolResult(call: AgentToolCall): AgentToolResult =
        AgentToolResult(
            callId = call.callId,
            resultJson = OUTBOUND_TOOL_BLOCKED_JSON,
            truncated = false,
            softFailure = true,
        )

    private suspend fun codingGateResult(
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

    private suspend fun executeOneTool(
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
            return AgentToolResult(
                callId = call.callId,
                resultJson =
                    "{\"error\":\"network_unavailable\"," +
                        "\"message\":\"No internet access. Web search and X tools are currently disabled.\"}",
                truncated = false,
                softFailure = true,
            )
        }
        codingGateResult(call, options)?.let { return it }
        return try {
            runToolExecution(call = call, options = options)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            loggingPort.error(TAG, "tool execution threw tool=${call.name} callId=${call.callId}", t)
            AgentToolResult(
                callId = call.callId,
                resultJson = errorJson(call, t),
                truncated = false,
                softFailure = true,
            )
        }
    }

    private suspend fun runToolExecution(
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
        loggingPort.info(
            TAG,
            "Executing tool call: name=${call.name} callId=${call.callId} argsChars=${call.argumentsJson.length}",
        )
        val result = toolExecutor.execute(request)
        loggingPort.info(
            TAG,
            "Tool call completed: name=${call.name} callId=${call.callId} resultChars=${result.resultJson.length}",
        )
        return AgentToolResult(
            callId = call.callId,
            resultJson = result.resultJson,
            truncated = false,
            softFailure = false,
            activatedToolNames = artifactCompanionActivations(call.name, result.resultJson),
        )
    }

    /**
     * Successful [ToolDefinition.START_ARTIFACT] must unlock the append/search trio so the next
     * provider turn registers [ToolDefinition.APPEND_BLOCKS] on the wire (Rust merges
     * [AgentToolResult.activatedToolNames] into its active set as well).
     */
    private fun artifactCompanionActivations(
        toolName: String,
        resultJson: String,
    ): List<String> {
        if (toolName != ToolDefinition.START_ARTIFACT.name) return emptyList()
        val status =
            runCatching {
                Json.parseToJsonElement(resultJson).jsonObject["status"]?.jsonPrimitive?.content
            }.getOrNull()
        if (status != "success") return emptyList()
        return listOf(
            ToolDefinition.APPEND_BLOCKS.name,
            ToolDefinition.SEARCH_CURRENT_ARTIFACT.name,
        )
    }

    private fun applyHintActivationsFromToolResults(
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

    private suspend fun handleToolSearchCall(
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

    private suspend fun handleReadContextReference(call: AgentToolCall): AgentToolResult {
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
            loggingPort.debug(TAG, "read_context_reference missing id=$referenceId")
            return AgentToolResult(
                callId = call.callId,
                resultJson = CONTEXT_REFERENCE_NOT_FOUND_JSON,
                truncated = false,
                softFailure = true,
            )
        } catch (t: Throwable) {
            loggingPort.error(TAG, "read_context_reference failed id=$referenceId", t)
            AgentToolResult(
                callId = call.callId,
                resultJson = errorJson(call, t),
                truncated = false,
                softFailure = true,
            )
        }
    }

    private fun errorJson(
        call: AgentToolCall,
        throwable: Throwable,
    ): String =
        buildJsonObject {
            put("error", "tool_execution_failed")
            put("tool", call.name)
            put("exception", throwable::class.java.simpleName)
            put("message", throwable.message ?: "Unknown error")
        }.toString()

    suspend fun emitToolSideEffects(
        toolName: String,
        argumentsJson: String,
        resultJson: String,
        options: GenerationOptions,
        emit: suspend (InferenceEvent) -> Unit,
    ) {
        emitWebSearchSideEffect(
            toolName = toolName,
            resultJson = resultJson,
            options = options,
            emit = emit,
        )
        emitAppendBlocksSideEffect(
            toolName = toolName,
            argumentsJson = argumentsJson,
            resultJson = resultJson,
            emit = emit,
        )
        emitMediaSideEffect(
            toolName = toolName,
            resultJson = resultJson,
            emit = emit,
        )
    }

    private suspend fun emitWebSearchSideEffect(
        toolName: String,
        resultJson: String,
        options: GenerationOptions,
        emit: suspend (InferenceEvent) -> Unit,
    ) {
        val isSearchTool =
            toolName == ToolDefinition.WEB_SEARCH.name || toolName == ToolDefinition.X_SEARCH.name
        if (!isSearchTool) return
        val assistantMessageId = options.assistantMessageId ?: return
        val webSearchOutcome = WebSearchResultParser.parse(assistantMessageId, resultJson)
        webSearchOutcome.parsedOrNull()?.let { sources ->
            if (sources.isNotEmpty()) {
                emit(InferenceEvent.WebSearchResults(sources, modelType))
            }
        }
        webSearchOutcome.malformedReasonOrNull()?.let { reason ->
            loggingPort.warning(TAG, "web search result malformed reason=$reason")
        }
    }

    private suspend fun emitAppendBlocksSideEffect(
        toolName: String,
        argumentsJson: String,
        resultJson: String,
        emit: suspend (InferenceEvent) -> Unit,
    ) {
        if (toolName != ToolDefinition.APPEND_BLOCKS.name) return
        val appendBlocksOutcome = AppendBlocksToolResultParser.parseCompleteArtifact(resultJson)
        appendBlocksOutcome.parsedOrNull()?.let { artifact ->
            val artifactId = extractAppendBlocksArtifactId(argumentsJson)
            if (artifactId != null) {
                emit(
                    InferenceEvent.Artifacts(
                        artifacts =
                            listOf(
                                ArtifactGenerationRequest(
                                    artifactId = artifactId,
                                    title = artifact.title,
                                    content = artifact.documentJson,
                                ),
                            ),
                        modelType = modelType,
                    ),
                )
            }
        }
        appendBlocksOutcome.malformedReasonOrNull()?.let { reason ->
            loggingPort.warning(TAG, "append_blocks result malformed reason=$reason")
        }
    }

    private fun extractAppendBlocksArtifactId(argumentsJson: String): String? =
        try {
            val args = Json.parseToJsonElement(argumentsJson).jsonObject
            args["artifactId"]?.jsonPrimitive?.content
                ?: args["artifact_id"]?.jsonPrimitive?.content
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

    private suspend fun emitMediaSideEffect(
        toolName: String,
        resultJson: String,
        emit: suspend (InferenceEvent) -> Unit,
    ) {
        if (toolName !in MEDIA_SIDE_EFFECT_TOOL_NAMES) return
        val mediaOutcome = MediaResultParser.parse(resultJson)
        mediaOutcome.parsedOrNull()?.let { mediaResult ->
            if (mediaResult.uris.isNotEmpty()) {
                emit(
                    InferenceEvent.Media(
                        mediaUris = mediaResult.uris,
                        mediaIds = mediaResult.ids,
                        mediaTypes = mediaResult.types,
                        prompts = mediaResult.prompts,
                        modelType = modelType,
                    ),
                )
            }
        }
        mediaOutcome.malformedReasonOrNull()?.let { reason ->
            loggingPort.warning(TAG, "media result malformed reason=$reason")
        }
    }
}
