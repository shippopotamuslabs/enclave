package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.SamplerConfig
import com.google.ai.edge.litertlm.ConversationConfig

internal class ConversationRequestPlan(
    val resolvedThinkingEnabled: Boolean,
    val resolvedSystemPrompt: String,
    val targetSamplerConfig: SamplerConfig,
    val desiredSignature: ConversationSignature,
)

internal class ConversationChangeFlags(
    val engineChanged: Boolean,
    val conversationChanged: Boolean,
    val conversationRecreated: Boolean,
)

internal class ConversationSetupPlanner(
    private val cache: ConversationSignatureCache,
    private val toolLoop: LiteRtToolCallLoop,
    private val toolArgumentsCodecPort: ToolArgumentsCodecPort,
    private val loggingPort: LoggingPort,
    private val memoryDiagnostics: MemoryDiagnostics,
    private val imageToPngBytes: suspend (String) -> ByteArray,
) {
    companion object {
        private const val TAG = "ConversationManagerPort"
        private const val DEFAULT_TEMPERATURE = 0.7
        private const val DEFAULT_TOP_P = 0.95
        private const val DEFAULT_TOP_K = 40
    }

internal fun resolveConversationRequestPlan(
    modelType: ModelType,
    configId: LocalModelConfigurationId,
    options: GenerationOptions?,
    activeConfig: ActiveModelConfiguration,
): ConversationRequestPlan {
    val resolvedThinkingEnabled = activeConfig.thinkingEnabled
    val resolvedSystemPrompt = options?.systemPrompt ?: activeConfig.systemPrompt ?: SystemPromptTemplates.DEFAULT
    val targetSamplerConfig = resolveSamplerConfig(options, activeConfig)
    val desiredSignature =
        buildConversationSignature(
            model = ConversationModelRef(modelType = modelType, configId = configId),
            sampling =
                ConversationSampling(
                    thinkingEnabled = resolvedThinkingEnabled,
                    samplerConfig = targetSamplerConfig,
                ),
            systemPrompt = resolvedSystemPrompt,
            options = options,
            cachedActiveToolNames = cache.activeToolNames,
        )
    return ConversationRequestPlan(
        resolvedThinkingEnabled = resolvedThinkingEnabled,
        resolvedSystemPrompt = resolvedSystemPrompt,
        targetSamplerConfig = targetSamplerConfig,
        desiredSignature = desiredSignature,
    )
}

internal fun detectConversationChanges(
    modelPath: String,
    desiredSignature: ConversationSignature,
): ConversationChangeFlags {
    val engineChanged = cache.currentModelPath != modelPath || cache.engine == null
    val conversationChanged =
        cache.currentSignature != desiredSignature ||
            cache.conversation == null ||
            cache.conversation?.isAlive != true ||
            cache.hasTransientToolResults
    val conversationRecreated = engineChanged || conversationChanged
    return ConversationChangeFlags(
        engineChanged = engineChanged,
        conversationChanged = conversationChanged,
        conversationRecreated = conversationRecreated,
    )
}

// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal suspend fun buildSetupConversationConfig(
    modelType: ModelType,
    resolvedSystemPrompt: String,
    targetSamplerConfig: SamplerConfig,
    options: GenerationOptions?,
    modelPath: String,
    contextWindow: Int,
    requestId: Int,
): ConversationConfig {
    val turnSnapshot =
        LiteRtTurnSnapshot(
            requestId = requestId,
            systemPrompt = resolvedSystemPrompt,
            contextWindow = contextWindow,
            history = cache.history,
            modelPath = modelPath,
            latestAssistantMessageId = options?.assistantMessageId,
            toolCatalog = options?.toolCatalog.orEmpty(),
            toolSearchIndex = options?.toolSearchIndex,
            toolCallStrategy = options?.toolCallStrategy ?: cache.toolCallStrategy,
            transientToolResultTokens = cache.transientToolResultTokens.get(),
        )
    val toolContext =
        LiteRtToolContext(
            modelType = modelType,
            modelId = options?.modelId ?: modelType.name,
            chatId = options?.chatId,
            userMessageId = options?.userMessageId,
            toolLoop = toolLoop,
            turn = turnSnapshot,
            toolArgumentsCodecPort = toolArgumentsCodecPort,
        )
    // Seed the LiteRT-local active-tool set from GenerationOptions on a fresh build, and
    // preserve any tool_discovery_tool activations accumulated against the prior conversation
    // when rebuilding within the same engine session (e.g., signature change after
    // discovery widens the callable set).
    val preloadNames = options?.activeTools?.map { it.name }.orEmpty()
    cache.toolActivationRegistry.seedTurnPreservingDiscovered(preloadNames)
    val seededActive = cache.toolActivationRegistry.orderedActiveNames()
    return buildConversationConfig(
        prompt =
            ConversationPromptInputs(
                systemPrompt = resolvedSystemPrompt,
                history = cache.history,
            ),
        sampler =
            ConversationSamplerInputs(
                samplerConfig = targetSamplerConfig,
                activeBackendIsNpu = cache.activeBackendIsNpu,
            ),
        toolContext = toolContext,
        activeToolNames = seededActive,
        imageToPngBytes = imageToPngBytes,
    )
}

// ENC-943 (LongParameterList, 11 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal fun updateCacheAfterSuccess(
    desiredSignature: ConversationSignature,
    modelType: ModelType,
    configId: LocalModelConfigurationId,
    resolvedThinkingEnabled: Boolean,
    resolvedSystemPrompt: String,
    activeConfig: ActiveModelConfiguration,
    targetSamplerConfig: SamplerConfig,
    modelPath: String,
    options: GenerationOptions?,
    engineChanged: Boolean,
    conversationRecreated: Boolean,
) {
    cache.currentSignature = desiredSignature
    cache.currentModelType = modelType
    cache.currentConfigId = configId
    cache.currentThinkingEnabled = resolvedThinkingEnabled
    cache.currentSystemPrompt = resolvedSystemPrompt
    cache.currentContextWindow = activeConfig.contextWindow ?: ConversationSignatureCache.DEFAULT_CONTEXT_WINDOW
    cache.currentSamplerConfig = targetSamplerConfig
    cache.currentModelPath = modelPath
    cache.latestAssistantMessageId = options?.assistantMessageId
    cache.toolCatalog = options?.toolCatalog.orEmpty()
    cache.toolSearchIndex = options?.toolSearchIndex
    cache.toolCallStrategy = options?.toolCallStrategy ?: cache.toolCallStrategy

    loggingPort.debug(
        TAG,
        "getConversation decision: modelType=$modelType, configId=$configId, thinkingEnabled=$resolvedThinkingEnabled, " +
            "systemPrompt=${resolvedSystemPrompt.take(ConversationSignatureCache.LOG_TRUNCATE_LENGTH)}, " +
            "samplerConfig=$targetSamplerConfig, engineRecreated=$engineChanged, " +
            "conversationRecreated=$conversationRecreated, memory=${memoryDiagnostics.snapshot()}",
    )
}

internal fun resolveSamplerConfig(
    options: GenerationOptions?,
    activeConfig: ActiveModelConfiguration,
): SamplerConfig =
    SamplerConfig(
        temperature = options?.temperature?.toDouble() ?: activeConfig.temperature ?: DEFAULT_TEMPERATURE,
        topP = options?.topP?.toDouble() ?: activeConfig.topP ?: DEFAULT_TOP_P,
        topK = options?.topK ?: activeConfig.topK ?: DEFAULT_TOP_K,
    )
}
