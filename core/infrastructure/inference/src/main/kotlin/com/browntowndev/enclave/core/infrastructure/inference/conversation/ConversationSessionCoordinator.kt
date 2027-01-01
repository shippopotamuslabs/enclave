package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.application.port.inference.OnDeviceConversationPort
import com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType

/** Inputs for resolving one conversation (ENC-1434 grouping). */
internal data class ConversationRequestInputs(
    val modelRef: ConversationModelRef,
    val options: GenerationOptions?,
    val activeConfig: ActiveModelConfiguration,
    val modelPath: String,
    val isMultimodal: Boolean,
    val contextWindow: Int,
)

// ENC-1434 (LongParameterList): mirrors ConversationManagerImpl's injected conversation ports at its sole provision site.
@Suppress("LongParameterList")
internal class ConversationSessionCoordinator(
    private val cache: ConversationSignatureCache,
    private val factory: LiteRtConversationFactory,
    private val toolLoop: LiteRtToolCallLoop,
    private val cancellationGate: ConversationCancellationGate,
    private val memoryDiagnostics: MemoryDiagnostics,
    private val imageToPngBytes: suspend (String) -> ByteArray,
    private val toolArgumentsCodecPort: ToolArgumentsCodecPort,
) {
    private val conversationSetup =
        ConversationSetupPlanner(
            cache = cache,
            toolLoop = toolLoop,
            toolArgumentsCodecPort = toolArgumentsCodecPort,
            memoryDiagnostics = memoryDiagnostics,
            imageToPngBytes = imageToPngBytes,
        )
    private val conversationResources =
        ConversationResourceManager(
            setupPlanner = conversationSetup,
            cache = cache,
            factory = factory,
            cancellationGate = cancellationGate,
            memoryDiagnostics = memoryDiagnostics,
        )

    suspend fun getConversation(
        inputs: ConversationRequestInputs,
        onLoadingStarted: suspend () -> Unit,
    ): OnDeviceConversationPort {
        val modelType = inputs.modelRef.modelType
        val configId = inputs.modelRef.configId
        val options = inputs.options
        val activeConfig = inputs.activeConfig
        val modelPath = inputs.modelPath
        val isMultimodal = inputs.isMultimodal
        val requestId = cancellationGate.currentRequestId()
        val requestCancellationEpoch = cancellationGate.cancellationEpoch.get()
        val requestContext = ConversationRequestContext(requestId, requestCancellationEpoch)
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
            flags = changeFlags,
            modelRef = inputs.modelRef,
            input =
                ResourceRecreationInput(
                    modelPath = modelPath,
                    resolvedThinkingEnabled = requestPlan.resolvedThinkingEnabled,
                    onLoadingStarted = onLoadingStarted,
                    requestContext = requestContext,
                    activeConfig = activeConfig,
                    isMultimodal = isMultimodal,
                ),
        )

        val eng = cache.engine ?: throw IllegalStateException("Engine not initialized")
        return finishConversationSetup(
            requestPlan = requestPlan,
            changeFlags = changeFlags,
            inputs = inputs,
            requestContext = requestContext,
            engine = eng,
        )
    }

    private suspend fun finishConversationSetup(
        requestPlan: ConversationRequestPlan,
        changeFlags: ConversationChangeFlags,
        inputs: ConversationRequestInputs,
        requestContext: ConversationRequestContext,
        engine: com.google.ai.edge.litertlm.Engine,
    ): OnDeviceConversationPort {
        val modelType = inputs.modelRef.modelType
        val configId = inputs.modelRef.configId
        conversationResources.ensureConversationExists(
            requestPlan = requestPlan,
            setupTarget =
                ConversationSetupTarget(
                    modelType = modelType,
                    modelPath = inputs.modelPath,
                    contextWindow = inputs.contextWindow,
                ),
            options = inputs.options,
            requestContext = requestContext,
            engine = engine,
        )

        conversationResources.ensureRequestActive(
            requestContext.requestId,
            requestContext.requestCancellationEpoch,
            "Cancelled immediately after conversation setup",
        )

        val liteRtConversation = cache.conversation ?: throw IllegalStateException("Conversation not initialized")
        val port =
            cache.wrapConversation(
                liteRtConversation = liteRtConversation,
                imageToPngBytes = imageToPngBytes,
            )

        conversationSetup.updateCacheAfterSuccess(
            requestPlan = requestPlan,
            modelRef = inputs.modelRef,
            cacheInput =
                ConversationCacheInput(
                    modelPath = inputs.modelPath,
                    activeConfig = inputs.activeConfig,
                    options = inputs.options,
                ),
            flags = changeFlags,
        )

        return port
    }

}
