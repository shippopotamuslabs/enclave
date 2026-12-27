package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType

// ENC-943 (LongParameterList, 8 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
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
    private val conversationSetup =
        ConversationSetupPlanner(
            cache = cache,
            toolLoop = toolLoop,
            toolArgumentsCodecPort = toolArgumentsCodecPort,
            loggingPort = loggingPort,
            memoryDiagnostics = memoryDiagnostics,
            imageToPngBytes = imageToPngBytes,
        )
    private val conversationResources =
        ConversationResourceManager(
            setupPlanner = conversationSetup,
            cache = cache,
            factory = factory,
            cancellationGate = cancellationGate,
            loggingPort = loggingPort,
            memoryDiagnostics = memoryDiagnostics,
        )

    // ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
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
        conversationResources.ensureRequestActive(requestId, requestCancellationEpoch, "Request cancelled before initialization")

        val requestPlan =
            conversationSetup.resolveConversationRequestPlan(
                modelType = modelType,
                configId = configId,
                options = options,
                activeConfig = activeConfig,
            )

        val changeFlags =
            conversationSetup.detectConversationChanges(
                modelPath = modelPath,
                desiredSignature = requestPlan.desiredSignature,
            )

        conversationResources.handleResourceRecreation(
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

    // ENC-943 (LongParameterList, 11 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
    @Suppress("LongParameterList")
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
        conversationResources.ensureConversationExists(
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

        conversationResources.ensureRequestActive(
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

        conversationSetup.updateCacheAfterSuccess(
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

}
