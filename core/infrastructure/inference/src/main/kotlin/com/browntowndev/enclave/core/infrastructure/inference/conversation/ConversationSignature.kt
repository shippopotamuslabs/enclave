package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.domain.model.config.LocalModelConfigurationId
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.SamplerConfig
import com.browntowndev.enclave.domain.model.inference.ToolDefinition

internal data class ConversationSignature(
    val modelType: ModelType,
    val configId: LocalModelConfigurationId,
    val thinkingEnabled: Boolean,
    val systemPrompt: String,
    val temperature: Double,
    val topP: Double,
    val topK: Int,
    val hasSearchTool: Boolean,
    val hasExtractTool: Boolean,
    val hasImageTool: Boolean,
    val hasMemoryTools: Boolean,
    val hasGetMessageContextTool: Boolean,
    val hasArtifactTools: Boolean,
    /** Sorted active-tool names (options ∪ session cache); drives LiteRT tool-provider rebuild. */
    val activeToolNamesKey: String,
)

/** Model identity for conversation-signature building (ENC-936 grouping). */
internal data class ConversationModelRef(
    val modelType: ModelType,
    val configId: LocalModelConfigurationId,
)

/** Thinking + sampler inputs for conversation-signature building (ENC-936 grouping). */
internal data class ConversationSampling(
    val thinkingEnabled: Boolean,
    val samplerConfig: SamplerConfig,
)

internal fun buildConversationSignature(
    model: ConversationModelRef,
    sampling: ConversationSampling,
    systemPrompt: String,
    options: GenerationOptions?,
    cachedActiveToolNames: List<String> = emptyList(),
): ConversationSignature {
    val activeToolNames =
        buildSet {
            options?.activeTools?.forEach { tool -> add(tool.name) }
            cachedActiveToolNames.forEach { name -> add(name) }
        }
    val activeTools = activeToolNames.mapNotNull(ToolDefinition::fromName)
    return ConversationSignature(
        modelType = model.modelType,
        configId = model.configId,
        thinkingEnabled = sampling.thinkingEnabled,
        systemPrompt = systemPrompt,
        temperature = sampling.samplerConfig.temperature,
        topP = sampling.samplerConfig.topP,
        topK = sampling.samplerConfig.topK,
        hasSearchTool = ToolDefinition.WEB_SEARCH in activeTools,
        hasExtractTool = ToolDefinition.WEB_EXTRACT in activeTools,
        hasImageTool = ToolDefinition.ATTACHED_IMAGE_INSPECT in activeTools,
        hasMemoryTools =
            ToolDefinition.SEARCH_CHAT_HISTORY in activeTools ||
                ToolDefinition.SEARCH_CHAT in activeTools,
        hasGetMessageContextTool = ToolDefinition.GET_MESSAGE_CONTEXT in activeTools,
        hasArtifactTools = ToolDefinition.START_ARTIFACT in activeTools,
        activeToolNamesKey = activeToolNames.sorted().joinToString(","),
    )
}
