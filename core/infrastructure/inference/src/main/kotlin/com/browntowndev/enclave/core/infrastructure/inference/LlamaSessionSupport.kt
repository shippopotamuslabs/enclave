package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase
import com.browntowndev.enclave.application.usecase.chat.ProcessThinkingTokensUseCase.SegmentKind
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.config.ActiveModelConfiguration
import com.browntowndev.enclave.domain.model.config.LocalModelAsset
import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.config.LocalModelId
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.LlamaSamplingConfig
import com.browntowndev.enclave.domain.model.inference.ModelFileFormat
import com.browntowndev.enclave.domain.model.inference.ModelType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ProducerScope
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage

/** Current-turn inputs for KV-continuation checks (ENC-936 grouping). */
internal data class KvContinuationInputs(
    val revision: Long?,
    val systemPrompt: String,
    val sessionMessages: List<AgentLoopMessage>,
)

/** Stored-session snapshot for KV-continuation checks (ENC-936 grouping). */
internal data class StoredKvContinuation(
    val revision: Long?,
    val systemPrompt: String?,
    val transcriptSize: Int,
)

/** Sampler fallbacks for session-signature building (ENC-936 grouping). */
internal data class SessionSamplerDefaults(
    val defaultTemperature: Float,
    val defaultTopP: Float,
)

internal data class SessionSignature(
    val modelId: LocalModelId,
    val configId: LocalModelConfigurationId,
    val reasoningBudget: Int,
    val temperature: Float,
    val topK: Int,
    val topP: Float,
    val maxTokens: Int,
    val contextWindow: Int,
)

internal data class LlamaTurnHistoryPlan(
    val domainHistory: List<DomainChatMessage>,
    val prevMessageCount: Int,
)

internal fun requireMmprojCompanionIfNeeded(
    options: GenerationOptions,
    asset: LocalModelAsset,
    mmprojPath: String?,
) {
    val requiresMmproj =
        options.imageUris.isNotEmpty() &&
            asset.metadata.isMultimodal &&
            asset.metadata.modelFileFormat == ModelFileFormat.GGUF
    if (requiresMmproj && mmprojPath.isNullOrBlank()) {
        throw IllegalStateException("Vision-capable GGUF model requires an mmproj companion file.")
    }
}

internal fun buildSamplingConfig(
    activeConfig: ActiveModelConfiguration,
    signature: SessionSignature,
): LlamaSamplingConfig =
    LlamaSamplingConfig(
        temperature = signature.temperature,
        topP = signature.topP,
        topK = signature.topK,
        minP = activeConfig.minP?.toFloat() ?: 0.0f,
        maxTokens = signature.maxTokens,
        contextWindow = signature.contextWindow,
        batchSize = 512,
        gpuLayers = 0,
        thinkingEnabled = signature.reasoningBudget > 0,
        repeatPenalty = activeConfig.repetitionPenalty?.toFloat() ?: 1.1f,
    )

internal fun findPrefixMismatchIndex(
    sessionMessages: List<AgentLoopMessage>,
    storedTranscript: List<AgentLoopMessage>,
): Int =
    sessionMessages
        .zip(storedTranscript)
        .indexOfFirst { (new, old) -> new.role != old.role || new.content != old.content }

internal fun isKvContinuationValid(
    inputs: KvContinuationInputs,
    stored: StoredKvContinuation,
    prefixMismatchIndex: Int,
    continuationValid: Boolean,
): Boolean {
    val revisionMatches = inputs.revision == stored.revision
    val systemPromptMatches = inputs.systemPrompt == stored.systemPrompt
    val grewTranscript = inputs.sessionMessages.size > stored.transcriptSize
    return continuationValid &&
        revisionMatches &&
        systemPromptMatches &&
        grewTranscript &&
        prefixMismatchIndex < 0
}

internal fun describePrefixMismatch(
    sessionMessages: List<AgentLoopMessage>,
    storedTranscript: List<AgentLoopMessage>,
    prefixMismatchIndex: Int,
    previewLength: Int,
): String {
    if (prefixMismatchIndex < 0) return ""
    val new = sessionMessages[prefixMismatchIndex]
    val old = storedTranscript[prefixMismatchIndex]
    return " mismatchAt=$prefixMismatchIndex newRole=${new.role} oldRole=${old.role}" +
        " newContent='${new.content.take(previewLength)}'" +
        " oldContent='${old.content.take(previewLength)}'"
}

internal fun resolveTurnHistoryPlan(
    continuation: Boolean,
    newMessagesAsSent: List<DomainChatMessage>,
    priorTranscriptAsSent: List<DomainChatMessage>,
): LlamaTurnHistoryPlan {
    if (!continuation) {
        return LlamaTurnHistoryPlan(
            domainHistory = newMessagesAsSent,
            prevMessageCount = 0,
        )
    }
    return LlamaTurnHistoryPlan(
        domainHistory = priorTranscriptAsSent + newMessagesAsSent,
        prevMessageCount = priorTranscriptAsSent.size + 1,
    )
}

internal fun truncateLlamaImageUris(
    options: GenerationOptions,
    loggingPort: LoggingPort,
    tag: String,
): List<String> {
    val imageUris = options.imageUris
    if (imageUris.size <= 1) return imageUris
    loggingPort.warning(tag, "Llama supports only 1 image per request. Ignoring extra images.")
    return listOf(imageUris.first())
}

internal suspend fun emitLlamaPromptSegment(
    scope: ProducerScope<InferenceEvent>,
    segment: ProcessThinkingTokensUseCase.EmittedSegment,
    targetModelType: ModelType,
) {
    when (segment.kind) {
        SegmentKind.THINKING -> {
            scope.send(InferenceEvent.Thinking(segment.text, targetModelType))
        }
        SegmentKind.VISIBLE -> {
            scope.send(InferenceEvent.PartialResponse(segment.text, targetModelType))
        }
    }
}

internal fun buildSessionSignature(
    asset: LocalModelAsset,
    configId: LocalModelConfigurationId,
    activeConfig: ActiveModelConfiguration,
    options: GenerationOptions,
    defaults: SessionSamplerDefaults,
): SessionSignature {
    val targetTemperature = options.temperature ?: activeConfig.temperature?.toFloat() ?: defaults.defaultTemperature
    val targetTopK = options.topK ?: activeConfig.topK ?: 40
    val targetTopP = options.topP ?: activeConfig.topP?.toFloat() ?: defaults.defaultTopP
    val targetMaxTokens = options.maxTokens ?: activeConfig.maxTokens ?: 4096
    val targetContextWindow = activeConfig.contextWindow ?: 4096
    return SessionSignature(
        modelId = asset.metadata.id,
        configId = configId,
        reasoningBudget = options.reasoningBudget,
        temperature = targetTemperature,
        topK = targetTopK,
        topP = targetTopP,
        maxTokens = targetMaxTokens,
        contextWindow = targetContextWindow,
    )
}

internal suspend fun stopLlamaGenerationQuietly(
    sessionManager: LlamaChatSessionManager,
    loggingPort: LoggingPort,
    tag: String,
) {
    // Stop the native llama.cpp engine if still generating
    try {
        sessionManager.stopCurrentGeneration()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Best-effort stop; engine may already be idle or shut down
        loggingPort.warning(tag, "Failed to stop current generation", e)
    }
}
