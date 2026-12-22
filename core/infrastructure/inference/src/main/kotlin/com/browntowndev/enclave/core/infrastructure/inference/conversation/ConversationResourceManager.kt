package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

internal class ConversationResourceManager(
    private val setupPlanner: ConversationSetupPlanner,
    private val cache: ConversationSignatureCache,
    private val factory: LiteRtConversationFactory,
    private val cancellationGate: ConversationCancellationGate,
    private val loggingPort: LoggingPort,
    private val memoryDiagnostics: MemoryDiagnostics,
) {
    companion object {
        private const val TAG = "ConversationManagerPort"
    }

// ENC-943 (LongParameterList, 11 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal suspend fun handleResourceRecreation(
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

// ENC-943 (LongParameterList, 10 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal suspend fun ensureConversationExists(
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
        setupPlanner.buildSetupConversationConfig(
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

internal suspend fun ensureRequestActive(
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
}
