package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.core.infrastructure.inference.wire.metadata
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.config.OpenRouterRoutingConfiguration
import com.browntowndev.enclave.domain.model.config.enforcePinningInvariant
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.error.ProvidedInferenceException
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/**
 * Maps one Rust-loop turn onto the `EnclaveTurnRequest` boundary DTO
 * (ENC-1504). System prompt and volatile context travel as their own
 * fields (the server places volatile text at the live user tail), so
 * they are never folded into [sessionMessages].
 */
// ENC-1434 (LongParameterList): mirrors the RustCompatibleInferenceService turn inputs plus gateway identity.
@Suppress("LongParameterList")
internal object GatewayRequestMapper {
    fun buildRequest(
        modelId: String,
        credentialId: String?,
        provider: ApiProvider?,
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        options: GenerationOptions,
        openRouterRouting: OpenRouterRoutingConfiguration?,
        resolvedImageParts: Map<String, EnclaveImagePartDto> = emptyMap(),
    ): EnclaveTurnRequestDto {
        val sendTools = allowToolCall && availableTools.isNotEmpty()
        return EnclaveTurnRequestDto(
            model = modelId,
            credentialId = credentialId?.takeIf { it.isNotBlank() },
            systemPrompt = systemPrompt.takeIf { it.isNotBlank() },
            volatileContext = volatileContext(provider = provider, contextSidecars = contextSidecars, options = options),
            messages = mappedMessages(sessionMessages, options, resolvedImageParts),
            tools =
                if (sendTools) {
                    availableTools.sortedBy { it.name }.map { it.toGatewayTool() }
                } else {
                    null
                },
            toolChoice = if (sendTools) EnclaveToolChoiceDto.Auto else null,
            temperature = if (options.temperatureDisabled) null else options.temperature?.toDouble(),
            topP = if (options.topPDisabled) null else options.topP?.toDouble(),
            topK = if (options.topKDisabled) null else options.topK,
            maxTokens = if (options.maxTokensDisabled) null else options.maxTokens,
            reasoningEffort = options.reasoningEffort?.wireValue,
            reasoningBudget = options.reasoningBudget.takeIf { it > 0 },
            includeReasoningContent = true.takeIf { options.includeReasoningContentOnRequest },
            openRouterRouting = openRouterRouting?.let { routingPreferences(it) },
            threadId = options.chatId?.value?.takeIf { it.isNotBlank() },
            stream = true,
        )
    }

    private fun mappedMessages(
        sessionMessages: List<AgentLoopMessage>,
        options: GenerationOptions,
        resolvedImageParts: Map<String, EnclaveImagePartDto>,
    ): List<EnclaveMessageDto> {
        fun resolvedParts(): List<EnclaveImagePartDto> =
            options.imageUris.map { uri ->
                imagePartForUri(uri) ?: resolvedImageParts[uri]
                    ?: throw ProvidedInferenceException.Upstream(0, "gateway_image_unresolved")
            }
        val lastUserIndex =
            sessionMessages.indexOfLast { message ->
                message.role == Role.USER && message.metadata().toolCallId == null
            }
        val emittedToolCallIds = mutableSetOf<String>()
        val result = mutableListOf<EnclaveMessageDto>()
        sessionMessages.forEachIndexed { index, message ->
            val parts = if (index == lastUserIndex) resolvedParts() else emptyList()
            message.toGatewayMessage(
                options = options,
                imageParts = parts,
                emittedToolCallIds = emittedToolCallIds,
            )?.let { result += it }
        }
        return result
    }

    /**
     * Volatile placement is server-side on the gateway wire. The Rust
     * loop already prepends [GenerationOptions.volatileTurnContext]
     * into the live user content for every provider except the
     * OpenAI-sidecar set, so only that set sends it as the boundary
     * field; [contextSidecars] always travel there instead of as a
     * leading system message.
     */
    private fun volatileContext(
        provider: ApiProvider?,
        contextSidecars: String?,
        options: GenerationOptions,
    ): String? {
        val sidecarDelivered = provider?.deliversPreRetrievalAsOpenAiSidecar == true
        val volatile = if (sidecarDelivered) options.volatileTurnContext else null
        return VolatileTurnContextWireSupport.combinedLatestUserPrepends(
            volatileTurnContext = volatile,
            contextSidecars = contextSidecars,
        )
    }

    private fun AgentLoopMessage.toGatewayMessage(
        options: GenerationOptions,
        imageParts: List<EnclaveImagePartDto>,
        emittedToolCallIds: MutableSet<String>,
    ): EnclaveMessageDto? {
        val meta = metadata()
        val toolCallId = meta.toolCallId
        if (toolCallId != null) {
            // Orphan tool results (their assistant call was dropped or
            // never emitted) would be rejected upstream; drop the row.
            if (toolCallId !in emittedToolCallIds) return null
            return EnclaveMessageDto(
                role = "tool",
                content = content.ifBlank { "{}" },
                toolCallId = toolCallId,
            )
        }
        if (meta.isEngineInternal) {
            val formatted = EngineInternalMessageMapper.formatForProviderWire(content)
            return EnclaveMessageDto(role = "system", content = formatted).takeIf { formatted.isNotBlank() }
        }
        return when (role) {
            Role.ASSISTANT -> assistantMessage(options, emittedToolCallIds)
            Role.SYSTEM -> EnclaveMessageDto(role = "system", content = content).takeIf { content.isNotBlank() }
            else ->
                EnclaveMessageDto(
                    role = "user",
                    content = content.takeIf { it.isNotBlank() },
                    parts = imageParts.takeIf { it.isNotEmpty() },
                ).takeIf { dto -> !dto.content.isNullOrBlank() || !dto.parts.isNullOrEmpty() }
        }
    }

    private fun AgentLoopMessage.assistantMessage(
        options: GenerationOptions,
        emittedToolCallIds: MutableSet<String>,
    ): EnclaveMessageDto? {
        val meta = metadata()
        val keptCalls =
            meta.rawToolCalls
                .filter { !it.id.isNullOrBlank() }
                .map { call ->
                    EnclaveToolCallDto(
                        id = call.id.orEmpty(),
                        name = call.name,
                        arguments = call.argumentsJson,
                        thoughtSignature = call.thoughtSignature,
                    )
                }
        if (content.isBlank() && keptCalls.isEmpty()) return null
        keptCalls.forEach { emittedToolCallIds += it.id }
        return EnclaveMessageDto(
            role = "assistant",
            content = content.takeIf { it.isNotBlank() },
            toolCalls = keptCalls.takeIf { it.isNotEmpty() },
            reasoningContent =
                if (options.includeReasoningContentOnRequest) {
                    meta.providerReasoningContent
                } else {
                    null
                },
        )
    }

    private fun ToolDefinition.toGatewayTool(): EnclaveToolDefinitionDto {
        val parameters =
            runCatching { Json.parseToJsonElement(parametersJson) as? JsonObject }.getOrNull()
                ?: JsonObject(emptyMap())
        return EnclaveToolDefinitionDto(
            name = name,
            description = description.takeIf { it.isNotBlank() },
            parameters = parameters,
        )
    }

    /**
     * Classifies one attached-image URI onto a boundary image part.
     * HTTP(S) URIs ride as `url`; `data:image/...;base64,` URIs
     * decompose into `data` plus `mimeType`. Staged file URIs classify
     * to null here and must arrive pre-resolved via `resolvedImageParts`
     * (the service resolves bytes fail-closed); an unclassified URI
     * with no resolved part fails the turn instead of dropping silently.
     */
    internal fun imagePartForUri(uri: String): EnclaveImagePartDto? {
        val trimmed = uri.trim()
        if (trimmed.startsWith("data:image/")) {
            val headerEnd = trimmed.indexOf(";base64,")
            if (headerEnd > "data:".length) {
                val mimeType = trimmed.substring("data:".length, headerEnd).takeIf { it.isNotBlank() }
                val data = trimmed.substring(headerEnd + ";base64,".length).takeIf { it.isNotBlank() }
                if (mimeType != null && data != null) {
                    return EnclaveImagePartDto(data = data, mimeType = mimeType)
                }
            }
            return null
        }
        if (trimmed.startsWith("https://") || trimmed.startsWith("http://")) {
            return EnclaveImagePartDto(url = trimmed)
        }
        return null
    }

    /** Sanitized OpenRouter routing preferences for the boundary `openRouterRouting` field. */
    internal fun routingPreferences(configuration: OpenRouterRoutingConfiguration): EnclaveRoutingPreferencesDto {
        val slug = sanitizedSlug(configuration.preferredProvider)
        val effective = configuration.copy(preferredProvider = slug).enforcePinningInvariant()
        return if (slug != null) {
            EnclaveRoutingPreferencesDto(
                order = listOf(slug),
                only = listOf(slug),
                allowFallbacks = false,
                requireParameters = effective.requireParameters,
                dataCollection = effective.dataCollectionPolicy.wireValue,
                zdr = effective.zeroDataRetention,
            )
        } else {
            EnclaveRoutingPreferencesDto(
                allowFallbacks = effective.allowFallbacks,
                requireParameters = effective.requireParameters,
                dataCollection = effective.dataCollectionPolicy.wireValue,
                zdr = effective.zeroDataRetention,
                sort = effective.providerSort.wireValue,
            )
        }
    }

    // Client mirror of the server slug allowlist (`providerRouting.ts`):
    // each slash segment is alphanumerics joined by single separators, and
    // the full slug is at most 64 characters.
    private val slugSegmentPattern = Regex("[A-Za-z0-9]+([._-][A-Za-z0-9]+)*")
    private const val MAX_SLUG_LENGTH = 64

    /** Returns the trimmed slug when every segment is valid, else null. */
    internal fun sanitizedSlug(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed.length > MAX_SLUG_LENGTH) return null
        val segments = trimmed.split('/')
        if (segments.any { !slugSegmentPattern.matches(it) }) return null
        return trimmed
    }
}
