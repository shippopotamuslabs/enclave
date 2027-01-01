package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.core.support.debuglog.DebugLog
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive

/** Inputs for recreating engine/conversation resources (ENC-1434 grouping). */
internal data class ResourceRecreationInput(
    val modelPath: String,
    val resolvedThinkingEnabled: Boolean,
    val onLoadingStarted: suspend () -> Unit,
    val requestContext: ConversationRequestContext,
    val activeConfig: ActiveModelConfiguration,
    val isMultimodal: Boolean,
)

internal class ConversationResourceManager(
    private val setupPlanner: ConversationSetupPlanner,
    private val cache: ConversationSignatureCache,
    private val factory: LiteRtConversationFactory,
    private val cancellationGate: ConversationCancellationGate,
    private val memoryDiagnostics: MemoryDiagnostics,
) {
    companion object {
        private const val TAG = "ConversationManagerPort"
    }

internal suspend fun handleResourceRecreation(
    flags: ConversationChangeFlags,
    modelRef: ConversationModelRef,
    input: ResourceRecreationInput,
) {
    val engineChanged = flags.engineChanged
    val conversationChanged = flags.conversationChanged
    val modelType = modelRef.modelType
    val configId = modelRef.configId
    val modelPath = input.modelPath
    val resolvedThinkingEnabled = input.resolvedThinkingEnabled
    val requestId = input.requestContext.requestId
    val requestCancellationEpoch = input.requestContext.requestCancellationEpoch
    when {
        engineChanged -> {
            ensureRequestActive(requestId, requestCancellationEpoch, "Cancelled before engine creation")
            input.onLoadingStarted()
            DebugLog.d(
                TAG,
                "Recreating LiteRT engine for modelType=$modelType, modelPath=$modelPath " +
                    "memory=${memoryDiagnostics.snapshot()}",
            )
            factory.closeEngine()
            cache.clearTransientToolResults()
        }
        conversationChanged -> {
            DebugLog.d(
                TAG,
                "Recreating LiteRT conversation for modelType=$modelType, configId=$configId, " +
                    "thinkingEnabled=$resolvedThinkingEnabled, hasTransientToolResults=${cache.hasTransientToolResults} " +
                    "memory=${memoryDiagnostics.snapshot()}",
            )
            factory.closeConversation()
            cache.clearTransientToolResults()
        }
        else -> {
            DebugLog.d(
                TAG,
                "Reusing LiteRT conversation for modelType=$modelType, configId=$configId, " +
                    "thinkingEnabled=$resolvedThinkingEnabled memory=${memoryDiagnostics.snapshot()}",
            )
        }
    }

    factory.ensureEngineInitialized(
        modelPath = modelPath,
        contextWindow = input.activeConfig.contextWindow ?: ConversationSignatureCache.DEFAULT_CONTEXT_WINDOW,
        isMultimodal = input.isMultimodal,
    )

    if (
        !currentCoroutineContext().isActive ||
        !cancellationGate.isRequestActive(requestId) ||
        cancellationGate.cancellationEpoch.get() != requestCancellationEpoch
    ) {
        DebugLog.w(
            TAG,
            "getConversation cancelled after engine initialization - closing engine before returning",
        )
        factory.closeEngine()
        throw CancellationException("Cancelled after engine initialization")
    }
}

internal suspend fun ensureConversationExists(
    requestPlan: ConversationRequestPlan,
    setupTarget: ConversationSetupTarget,
    options: GenerationOptions?,
    requestContext: ConversationRequestContext,
    engine: com.google.ai.edge.litertlm.Engine,
) {
    val modelType = setupTarget.modelType
    val desiredSignature = requestPlan.desiredSignature
    val modelPath = setupTarget.modelPath
    val contextWindow = setupTarget.contextWindow
    val requestId = requestContext.requestId
    val requestCancellationEpoch = requestContext.requestCancellationEpoch
    if (cache.conversation != null && cache.conversation?.isAlive == true) return

    cache.conversation?.close()
    cache.conversation = null
    cache.conversationPort = null

    val conversationConfig =
        setupPlanner.buildSetupConversationConfig(
            requestPlan = requestPlan,
            setupTarget = setupTarget,
            options = options,
            requestContext = requestContext,
        )

    ensureRequestActive(requestId, requestCancellationEpoch, "Cancelled during conversation setup")

    DebugLog.d(
        TAG,
        "Creating LiteRT conversation for modelType=$modelType historySize=${cache.history.size} " +
            "hasSearchTool=${desiredSignature.hasSearchTool} memoryBeforeCreate=${memoryDiagnostics.snapshot()}",
    )
    cache.conversation = engine.createConversation(conversationConfig)
    DebugLog.d(
        TAG,
        "LiteRT conversation created for modelType=$modelType memoryAfterCreate=${memoryDiagnostics.snapshot()}",
    )

    if (
        !currentCoroutineContext().isActive ||
        !cancellationGate.isRequestActive(requestId) ||
        cancellationGate.cancellationEpoch.get() != requestCancellationEpoch
    ) {
        DebugLog.w(TAG, "getConversation cancelled after conversation creation - cleaning up")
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
        DebugLog.w(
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
