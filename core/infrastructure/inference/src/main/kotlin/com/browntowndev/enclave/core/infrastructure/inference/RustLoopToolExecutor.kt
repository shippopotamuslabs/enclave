package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.OutboundToolConfirmationPort
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.application.usecase.inference.AgentTurnTaintTracker
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition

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
// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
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
    private val toolDispatch =
        RustLoopToolDispatch(
            toolExecutor = toolExecutor,
            loggingPort = loggingPort,
            provider = provider,
            modelType = modelType,
            toolActivationRegistry = toolActivationRegistry,
            searchToolsHostCoordinator = searchToolsHostCoordinator,
            deviceEnvironmentRepository = deviceEnvironmentRepository,
            agentLoopPort = agentLoopPort,
            cacCodingToolGate = cacCodingToolGate,
        )
    private val toolBatchExecutor =
        RustLoopToolBatchExecutor(
            dispatch = toolDispatch,
            loggingPort = loggingPort,
            outboundToolConfirmationPort = outboundToolConfirmationPort,
        )
    private val toolSideEffects = RustLoopToolSideEffects(modelType = modelType, loggingPort = loggingPort)

    suspend fun executeToolsWithTaintGuard(
        calls: List<AgentToolCall>,
        options: GenerationOptions,
        taintTracker: AgentTurnTaintTracker,
    ): List<AgentToolResult> {
        val batchReadsVault = calls.any { it.name in AgentTurnTaintTracker.PRIVATE_VAULT_TOOLS }
        if (!taintTracker.hasPrivateVaultRead && !batchReadsVault) {
            return toolBatchExecutor.executeUnguardedToolBatch(
                calls = calls,
                options = options,
                taintTracker = taintTracker,
            )
        }

        val indexedCalls = calls.withIndex().toList()
        val (outboundCalls, nonOutboundCalls) =
            indexedCalls.partition { (_, call) -> taintTracker.isOutboundTool(call.name) }
        val resultsByIndex = arrayOfNulls<AgentToolResult>(calls.size)

        toolBatchExecutor.executeNonOutboundTools(
            nonOutboundCalls = nonOutboundCalls,
            resultsByIndex = resultsByIndex,
            options = options,
            taintTracker = taintTracker,
        )
        toolBatchExecutor.executeOutboundToolsSequentially(
            outboundCalls = outboundCalls,
            resultsByIndex = resultsByIndex,
            options = options,
            taintTracker = taintTracker,
        )

        val results = resultsByIndex.mapIndexed { index, result -> requireNotNull(result) { "Missing tool result at $index" } }
        toolDispatch.applyHintActivationsFromToolResults(results, options)
        return results
    }

    suspend fun emitToolSideEffects(
        toolName: String,
        argumentsJson: String,
        resultJson: String,
        options: GenerationOptions,
        emit: suspend (InferenceEvent) -> Unit,
    ) {
        toolSideEffects.emitToolSideEffects(
            toolName = toolName,
            argumentsJson = argumentsJson,
            resultJson = resultJson,
            options = options,
            emit = emit,
        )
    }

}
