package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.SamplerConfig
import com.google.ai.edge.litertlm.ConversationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

internal class ConversationSessionCoordinator(
    private val cache: ConversationSignatureCache,
    private val factory: LiteRtConversationFactory,
    private val toolLoop: LiteRtToolCallLoop,
    private val cancellationGate: ConversationCancellationGate,
    private val loggingPort: LoggingPort,
    private val memoryDiagnostics: MemoryDiagnostics,
    private val imageToPngBytes: suspend (String) -> ByteArray,
    private val toolArgumentsCodecPort: ToolArgumentsCodecPort,
) {
    suspend fun getConversation(
        modelType: ModelType,
        options: GenerationOptions?,
        activeConfig: ActiveModelConfiguration,
        configId: LocalModelConfigurationId,
        modelPath: String,
        isMultimodal: Boolean,
        onLoadingStarted: suspend () -> Unit,
    ): OnDeviceConversationPort {
        val requestId = cancellationGate.currentRequestId()
        val requestCancellationEpoch = cancellationGate.cancellationEpoch.get()
        ensureRequestActive(requestId, requestCancellationEpoch, "Request cancelled before initialization")

        val requestPlan =
            resolveConversationRequestPlan(
                modelType = modelType,
                configId = configId,
                options = options,
                activeConfig = activeConfig,
            )

        val changeFlags =
            detectConversationChanges(
                modelPath = modelPath,
                desiredSignature = requestPlan.desiredSignature,
            )

        handleResourceRecreation(
            engineChanged = changeFlags.engineChanged,
            conversationChanged = changeFlags.conversationChanged,
            modelType = modelType,
            configId = configId,
            modelPath = modelPath,
            resolvedThinkingEnabled = requestPlan.resolvedThinkingEnabled,
            onLoadingStarted = onLoadingStarted,
            requestId = requestId,
            requestCancellationEpoch = requestCancellationEpoch,
            activeConfig = activeConfig,
            isMultimodal = isMultimodal,
        )

        val eng = cache.engine ?: throw IllegalStateException("Engine not initialized")
        val resolvedContextWindow = activeConfig.contextWindow ?: ConversationSignatureCache.DEFAULT_CONTEXT_WINDOW
        return finishConversationSetup(
            requestPlan = requestPlan,
            changeFlags = changeFlags,
            modelType = modelType,
            configId = configId,
            modelPath = modelPath,
            activeConfig = activeConfig,
            options = options,
            contextWindow = resolvedContextWindow,
            requestId = requestId,
            requestCancellationEpoch = requestCancellationEpoch,
            engine = eng,
        )
    }

    private class ConversationRequestPlan(
        val resolvedThinkingEnabled: Boolean,
        val resolvedSystemPrompt: String,
        val targetSamplerConfig: SamplerConfig,
        val desiredSignature: ConversationSignature,
    )

    private class ConversationChangeFlags(
        val engineChanged: Boolean,
        val conversationChanged: Boolean,
        val conversationRecreated: Boolean,
    )

    private fun resolveConversationRequestPlan(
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

    private fun detectConversationChanges(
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

    private suspend fun finishConversationSetup(
        requestPlan: ConversationRequestPlan,
        changeFlags: ConversationChangeFlags,
        modelType: ModelType,
        configId: LocalModelConfigurationId,
        modelPath: String,
        activeConfig: ActiveModelConfiguration,
        options: GenerationOptions?,
        contextWindow: Int,
        requestId: Int,
        requestCancellationEpoch: Int,
        engine: com.google.ai.edge.litertlm.Engine,
    ): OnDeviceConversationPort {
        ensureConversationExists(
            modelType = modelType,
            desiredSignature = requestPlan.desiredSignature,
            resolvedSystemPrompt = requestPlan.resolvedSystemPrompt,
            targetSamplerConfig = requestPlan.targetSamplerConfig,
            options = options,
            modelPath = modelPath,
            contextWindow = contextWindow,
            requestId = requestId,
            requestCancellationEpoch = requestCancellationEpoch,
            engine = engine,
        )

        ensureRequestActive(
            requestId,
            requestCancellationEpoch,
            "Cancelled immediately after conversation setup",
        )

        val liteRtConversation = cache.conversation ?: throw IllegalStateException("Conversation not initialized")
        val port =
            cache.wrapConversation(
                liteRtConversation = liteRtConversation,
                loggingPort = loggingPort,
                imageToPngBytes = imageToPngBytes,
            )

        updateCacheAfterSuccess(
            desiredSignature = requestPlan.desiredSignature,
            modelType = modelType,
            configId = configId,
            resolvedThinkingEnabled = requestPlan.resolvedThinkingEnabled,
            resolvedSystemPrompt = requestPlan.resolvedSystemPrompt,
            activeConfig = activeConfig,
            targetSamplerConfig = requestPlan.targetSamplerConfig,
            modelPath = modelPath,
            options = options,
            engineChanged = changeFlags.engineChanged,
            conversationRecreated = changeFlags.conversationRecreated,
        )

        return port
    }

    private suspend fun handleResourceRecreation(
        engineChanged: Boolean,
        conversationChanged: Boolean,
        modelType: ModelType,
        configId: LocalModelConfigurationId,
        modelPath: String,
        resolvedThinkingEnabled: Boolean,
        onLoadingStarted: suspend () -> Unit,
        requestId: Int,
        requestCancellationEpoch: Int,
        activeConfig: ActiveModelConfiguration,
        isMultimodal: Boolean,
    ) {
        when {
            engineChanged -> {
                ensureRequestActive(requestId, requestCancellationEpoch, "Cancelled before engine creation")
                onLoadingStarted()
                loggingPort.debug(
                    TAG,
                    "Recreating LiteRT engine for modelType=$modelType, modelPath=$modelPath " +
                        "memory=${memoryDiagnostics.snapshot()}",
                )
                factory.closeEngine()
                cache.clearTransientToolResults()
            }
            conversationChanged -> {
                loggingPort.debug(
                    TAG,
                    "Recreating LiteRT conversation for modelType=$modelType, configId=$configId, " +
                        "thinkingEnabled=$resolvedThinkingEnabled, hasTransientToolResults=${cache.hasTransientToolResults} " +
                        "memory=${memoryDiagnostics.snapshot()}",
                )
                factory.closeConversation()
                cache.clearTransientToolResults()
            }
            else -> {
                loggingPort.debug(
                    TAG,
                    "Reusing LiteRT conversation for modelType=$modelType, configId=$configId, " +
                        "thinkingEnabled=$resolvedThinkingEnabled memory=${memoryDiagnostics.snapshot()}",
                )
            }
        }

        factory.ensureEngineInitialized(
            modelPath = modelPath,
            contextWindow = activeConfig.contextWindow ?: ConversationSignatureCache.DEFAULT_CONTEXT_WINDOW,
            isMultimodal = isMultimodal,
        )

        if (
            !currentCoroutineContext().isActive ||
            !cancellationGate.isRequestActive(requestId) ||
            cancellationGate.cancellationEpoch.get() != requestCancellationEpoch
        ) {
            loggingPort.warning(
                TAG,
                "getConversation cancelled after engine initialization - closing engine before returning",
            )
            factory.closeEngine()
            throw CancellationException("Cancelled after engine initialization")
        }
    }

    private suspend fun ensureConversationExists(
        modelType: ModelType,
        desiredSignature: ConversationSignature,
        resolvedSystemPrompt: String,
        targetSamplerConfig: SamplerConfig,
        options: GenerationOptions?,
        modelPath: String,
        contextWindow: Int,
        requestId: Int,
        requestCancellationEpoch: Int,
        engine: com.google.ai.edge.litertlm.Engine,
    ) {
        if (cache.conversation != null && cache.conversation?.isAlive == true) return

        cache.conversation?.close()
        cache.conversation = null
        cache.conversationPort = null

        val conversationConfig =
            buildSetupConversationConfig(
                modelType = modelType,
                desiredSignature = desiredSignature,
                resolvedSystemPrompt = resolvedSystemPrompt,
                targetSamplerConfig = targetSamplerConfig,
                options = options,
                modelPath = modelPath,
                contextWindow = contextWindow,
                requestId = requestId,
            )

        ensureRequestActive(requestId, requestCancellationEpoch, "Cancelled during conversation setup")

        loggingPort.debug(
            TAG,
            "Creating LiteRT conversation for modelType=$modelType historySize=${cache.history.size} " +
                "hasSearchTool=${desiredSignature.hasSearchTool} memoryBeforeCreate=${memoryDiagnostics.snapshot()}",
        )
        cache.conversation = engine.createConversation(conversationConfig)
        loggingPort.debug(
            TAG,
            "LiteRT conversation created for modelType=$modelType memoryAfterCreate=${memoryDiagnostics.snapshot()}",
        )

        if (
            !currentCoroutineContext().isActive ||
            !cancellationGate.isRequestActive(requestId) ||
            cancellationGate.cancellationEpoch.get() != requestCancellationEpoch
        ) {
            loggingPort.warning(TAG, "getConversation cancelled after conversation creation - cleaning up")
            factory.closeConversation()
            throw CancellationException("Cancelled immediately after conversation setup")
        }
    }

    private fun buildSetupConversationConfig(
        modelType: ModelType,
        desiredSignature: ConversationSignature,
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
            signature = desiredSignature,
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
        )
    }

    private fun updateCacheAfterSuccess(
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

    private suspend fun ensureRequestActive(
        requestId: Int,
        requestCancellationEpoch: Int,
        reason: String,
    ) {
        if (
            !currentCoroutineContext().isActive ||
            !cancellationGate.isRequestActive(requestId) ||
            cancellationGate.cancellationEpoch.get() != requestCancellationEpoch
        ) {
            loggingPort.warning(
                TAG,
                "getConversation cancelled reason=$reason isActive=${currentCoroutineContext().isActive} " +
                    "requestId=$requestId currentRequestId=${cancellationGate.currentRequestId()} " +
                    "isCancelled=${cancellationGate.isCurrentGenerationCancelled} requestEpoch=$requestCancellationEpoch " +
                    "currentEpoch=${cancellationGate.cancellationEpoch.get()}",
            )
            throw CancellationException(reason)
        }
    }

    private fun resolveSamplerConfig(
        options: GenerationOptions?,
        activeConfig: ActiveModelConfiguration,
    ): SamplerConfig =
        SamplerConfig(
            temperature = options?.temperature?.toDouble() ?: activeConfig.temperature ?: DEFAULT_TEMPERATURE,
            topP = options?.topP?.toDouble() ?: activeConfig.topP ?: DEFAULT_TOP_P,
            topK = options?.topK ?: activeConfig.topK ?: DEFAULT_TOP_K,
        )

    companion object {
        private const val TAG = "ConversationManagerPort"
        private const val DEFAULT_TEMPERATURE = 0.7
        private const val DEFAULT_TOP_P = 0.95
        private const val DEFAULT_TOP_K = 40
    }
}
