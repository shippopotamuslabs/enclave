package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.AgentLoopPort
import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.port.inference.ToolExecutorPort
import com.browntowndev.enclave.application.port.repository.DeviceEnvironmentPort
import com.browntowndev.enclave.application.usecase.chat.SearchToolsHostCoordinator
import com.browntowndev.enclave.application.usecase.chat.ToolSessionActivationRegistry
import com.browntowndev.enclave.domain.model.inference.AgentToolCall
import com.browntowndev.enclave.domain.model.inference.AgentToolResult
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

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
 * Tool execution for [RustLoopInferenceService]: the batch
 * runner, the CAC coding gate seam, single-tool dispatch, tool search and
 * context-reference handling, and tool-result side effects. Extracted
 * verbatim from RustLoopInferenceService (ENC-795); the session tool
 * activation registry stays owned by the service and is passed in.
 */
/** Tool execution ports shared by the Rust-loop tool executor and dispatch (ENC-1434 grouping). */
internal data class RustLoopToolCore(
    val toolExecutor: ToolExecutorPort,
    val provider: String,
    val modelType: ModelType,
    val toolActivationRegistry: ToolSessionActivationRegistry,
)

/** Tool services shared by the Rust-loop tool executor and dispatch (ENC-1434 grouping). */
internal data class RustLoopToolServices(
    val searchToolsHostCoordinator: SearchToolsHostCoordinator,
    val deviceEnvironmentRepository: DeviceEnvironmentPort,
    val agentLoopPort: AgentLoopPort,
    val cacCodingToolGate: CacCodingToolGate,
)

internal class RustLoopToolExecutor(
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

    private val toolDispatch =
        RustLoopToolDispatch(
            core = core,
            services = services,
        )
    private val toolSideEffects = RustLoopToolSideEffects(modelType = modelType)

    suspend fun executeTools(
        calls: List<AgentToolCall>,
        options: GenerationOptions,
    ): List<AgentToolResult> {
        val results =
            coroutineScope {
                calls
                    .map { call ->
                        async(Dispatchers.IO) { toolDispatch.executeOneTool(call, options) }
                    }.awaitAll()
            }
        toolDispatch.applyHintActivationsFromToolResults(results, options)
        return results
    }

    suspend fun emitToolSideEffects(
        toolName: String,
        resultJson: String,
        options: GenerationOptions,
        emit: suspend (InferenceEvent) -> Unit,
    ) {
        toolSideEffects.emitToolSideEffects(
            toolName = toolName,
            resultJson = resultJson,
            options = options,
            emit = emit,
        )
    }

}
