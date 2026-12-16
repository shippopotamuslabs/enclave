package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.inference.appendonly.ResolvedSidecar
import com.browntowndev.enclave.domain.model.inference.appendonly.SidecarMarkerFactory
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.OpenAiCompatibleVolatilePlacement
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.ProviderAppendOnlyContext
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.toAppendOnlySyncMessages
import com.browntowndev.enclave.core.infrastructure.inference.appendonly.toToolsFingerprint
import com.browntowndev.enclave.core.infrastructure.inference.openai.PreRetrievalContextSidecar
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCacheSidecarDiagnostics
import com.browntowndev.enclave.core.infrastructure.inference.wire.AgentLoopRowKind
import com.browntowndev.enclave.core.infrastructure.inference.wire.classify
import com.browntowndev.enclave.core.infrastructure.inference.wire.lastNonToolResultUserIndex
import com.browntowndev.enclave.core.infrastructure.inference.wire.toMetadataJsonObject
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.chat.completions.ChatCompletionMessageParam
import com.openai.models.chat.completions.ChatCompletionStreamOptions
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam
import com.openai.models.chat.completions.ChatCompletionToolChoiceOption
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

internal data class PreparedOpenAiChatTurn(
    val messages: List<ChatCompletionMessageParam>,
    val responseWireSegments: List<ResponseWireSegment>,
    val chatParams: ChatCompletionCreateParams,
    val sidecarCaptureForDiagnostics: PromptCacheSidecarDiagnostics.SidecarWireCapture,
    val appendOnly: ProviderAppendOnlyContext,
    val requestModelId: String,
)

/** Builds one OpenAI chat-completions request from the agent-loop transcript. */
internal class OpenAiChatRequestAssembler(
    private val host: OpenAiSdkTurnHost,
    private val appendOnlySession: OpenAiAppendOnlySession,
) {
    private val modelId get() = host.modelId
    private val provider get() = host.provider
    private val loggingPort get() = host.loggingPort
    private val tag get() = host.tag
    private val maxImages get() = host.maxImages
    private val useStrictToolSchemas get() = host.useStrictToolSchemas
    private val decryptBytes get() = host.decryptBytes
    private val wireMapper get() = host.wireMapper

    fun prepare(
        sessionMessages: List<AgentLoopMessage>,
        systemPrompt: String,
        contextSidecars: String?,
        availableTools: List<ToolDefinition>,
        allowToolCall: Boolean,
        options: GenerationOptions,
    ): PreparedOpenAiChatTurn {
        val lastUserIndex = sessionMessages.lastNonToolResultUserIndex()
        val imageUris = options.imageUris.take(maxImages)
        val requestModelId = options.modelId ?: modelId
        val useExplicitCacheControl = host.supportsExplicitCacheControl(requestModelId)
        val cacheControlIndex =
            if (useExplicitCacheControl) {
                sessionMessages.dropLast(1).indexOfLast { it.role == Role.USER }.takeIf { it >= 0 }
            } else {
                null
            }
        val mappedSession =
            sessionMessages.toMappedSessionBody(
                imageUris = imageUris,
                imageTargetIndex = lastUserIndex,
                cacheControlIndex = cacheControlIndex,
                useExplicitCacheControl = useExplicitCacheControl,
                requestModelId = requestModelId,
                options = options,
            )
        val mappedResponseSession =
            AgentLoopOpenAiResponseMapper.mapSession(
                sessionMessages = sessionMessages,
                imageUris = imageUris,
                imageTargetIndex = lastUserIndex,
                loggingPort = loggingPort,
                tag = tag,
                modelId = requestModelId,
                decryptBytes = decryptBytes,
            )
        val mappedBody = mappedSession.params

        val appendOnly = appendOnlySession.ensureAppendOnlyContext(options.chatId)
        appendOnly.ensureStablePrefix(
            systemPrompt = systemPrompt,
            toolsFingerprint = availableTools.toToolsFingerprint(),
        )
        appendOnly.syncMessages(
            sessionMessages.toAppendOnlySyncMessages(),
            transcriptRevision = options.transcriptRevision,
        )
        val wireSidecar = appendOnly.resolveContextSidecarsForWire(contextSidecars)

        val systemPromptPrepended =
            systemPrompt.isNotBlank() &&
                mappedBody.none { it.isStableSessionSystemMessage() }
        val stableSystemMessage =
            if (systemPromptPrepended) {
                ChatCompletionMessageParam.ofSystem(
                    buildSystemPromptMessage(
                        content = systemPrompt,
                        useCacheControl = useExplicitCacheControl,
                    ),
                )
            } else {
                null
            }
        val tailInsertIndex =
            resolveTailMappedInsertIndex(
                sessionMessages = sessionMessages,
                sessionIndexToMappedIndex = mappedSession.sessionIndexToMappedIndex,
            )
        val responseTailInsertIndex =
            resolveTailMappedInsertIndex(
                sessionMessages = sessionMessages,
                sessionIndexToMappedIndex = mappedResponseSession.sessionIndexToMappedIndex,
            )
        val preRetrievalInsertIndex =
            resolvePreRetrievalMappedInsertIndex(
                sessionMessages = sessionMessages,
                sessionIndexToMappedIndex = mappedSession.sessionIndexToMappedIndex,
            )
        val responsePreRetrievalInsertIndex =
            resolvePreRetrievalMappedInsertIndex(
                sessionMessages = sessionMessages,
                sessionIndexToMappedIndex = mappedResponseSession.sessionIndexToMappedIndex,
            )
        val preRetrievalSidecarText =
            options.volatileTurnContext
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?.let(PreRetrievalContextSidecar::format)
        val preRetrievalSidecarMarker =
            preRetrievalSidecarText?.let { SidecarMarkerFactory.newMarker(it) }
        if (
            preRetrievalSidecarMarker != null &&
            preRetrievalInsertIndex != null &&
            !appendOnly.hasFrozenPreRetrievalSidecar()
        ) {
            appendOnly.endTurnFreezeSidecar(
                sidecarText = preRetrievalSidecarText,
                markerId = preRetrievalSidecarMarker.markerId,
                mappedInsertIndex = preRetrievalInsertIndex,
            )
        }
        val livePreRetrievalSidecar: ResolvedSidecar? =
            if (
                appendOnly.hasFrozenPreRetrievalSidecar() ||
                preRetrievalSidecarMarker == null ||
                preRetrievalSidecarText == null
            ) {
                null
            } else {
                ResolvedSidecar(
                    text = preRetrievalSidecarText,
                    markerId = preRetrievalSidecarMarker.markerId,
                )
            }
        val livePreRetrievalSidecarText = livePreRetrievalSidecar?.text
        val messages =
            buildList {
                stableSystemMessage?.let(::add)
                addAll(
                    OpenAiCompatibleVolatilePlacement.embedSidecarsIntoUserMessages(
                        mappedBody = mappedBody,
                        frozenSidecars = appendOnly.frozenSidecarsForWireReplay(),
                        preRetrievalSidecar = livePreRetrievalSidecar,
                        preRetrievalInsertIndex = preRetrievalInsertIndex,
                        liveSidecar = wireSidecar,
                        tailInsertIndex = tailInsertIndex,
                    ),
                )
            }
        val responseWireSegments =
            OpenAiCompatibleResponseSidecarPlacement.buildSegmentsWithSidecars(
                mappedSegments = mappedResponseSession.segments,
                frozenSidecars =
                    OpenAiCompatibleResponseSidecarPlacement.remapFrozenSidecarsForResponses(
                        frozenSidecars = appendOnly.frozenSidecarsForWireReplay(),
                        chatSessionIndexToMappedIndex = mappedSession.sessionIndexToMappedIndex,
                        responseSessionIndexToMappedIndex = mappedResponseSession.sessionIndexToMappedIndex,
                    ),
                preRetrievalSidecar = livePreRetrievalSidecar,
                preRetrievalInsertIndex = responsePreRetrievalInsertIndex,
                currentSidecar = wireSidecar,
                tailInsertIndex = responseTailInsertIndex,
                prependedSystemPrompt = systemPrompt.takeIf { systemPromptPrepended },
            )
        val sidecarWireCapture =
            captureSidecarWireState(
                appendOnly = appendOnly,
                wireSidecar = wireSidecar,
                livePreRetrievalSidecarText = livePreRetrievalSidecarText,
                tailInsertIndex = tailInsertIndex,
                mappedBodySize = mappedBody.size,
            )
        val sidecarCaptureForDiagnostics =
            finalizeSidecarFreeze(
                appendOnly = appendOnly,
                wireSidecar = wireSidecar,
                tailInsertIndex = tailInsertIndex,
                sidecarWireCapture = sidecarWireCapture,
            )

        val parameterSupport = parameterSupport(options = options, requestModelId = requestModelId)

        val builder =
            ChatCompletionCreateParams
                .builder()
                .model(requestModelId)
                .messages(messages)

        val toolsAvailable = availableTools.isNotEmpty() && host.supportsClientToolsForModel(requestModelId)
        if (toolsAvailable) {
            availableTools.forEach { builder.addTool(it.toChatCompletionTool(strict = useStrictToolSchemas)) }
            builder.parallelToolCalls(false)
            if (host.shouldIncludeToolChoice(requestModelId, toolsAvailable, options)) {
                val toolChoice =
                    if (allowToolCall) {
                        ChatCompletionToolChoiceOption.ofAuto(ChatCompletionToolChoiceOption.Auto.AUTO)
                    } else {
                        ChatCompletionToolChoiceOption.ofAuto(ChatCompletionToolChoiceOption.Auto.NONE)
                    }
                builder.toolChoice(toolChoice)
            }
        }

        if (parameterSupport?.supportsReasoningEffort != false) {
            options.reasoningEffort?.let { builder.reasoningEffort(ReasoningMapper.toSdkEffort(it)) }
        }
        if (!options.temperatureDisabled && parameterSupport?.supportsTemperature != false) {
            options.temperature?.let { builder.temperature(host.toApiTemperature(it)) }
        }
        if (!options.topPDisabled && parameterSupport?.supportsTopP != false) {
            options.topP?.let { builder.topP(host.toApiTopP(it)) }
        }
        if (!options.maxTokensDisabled && parameterSupport?.supportsMaxTokens != false) {
            options.safeMaxCompletionTokens()?.let { tokenLimit ->
                host.applyMaxOutputTokens(
                    builder = builder,
                    tokenLimit = tokenLimit,
                    requestModelId = requestModelId,
                )
            }
        }
        host.applyProviderChatExtras(
            builder = builder,
            requestModelId = requestModelId,
            options = options,
        )
        host.applyPromptCacheRouting(builder = builder, options = options)

        builder.streamOptions(
            ChatCompletionStreamOptions.builder().includeUsage(true).build(),
        )
        return PreparedOpenAiChatTurn(
            messages = messages,
            responseWireSegments = responseWireSegments,
            chatParams = builder.build(),
            sidecarCaptureForDiagnostics = sidecarCaptureForDiagnostics,
            appendOnly = appendOnly,
            requestModelId = requestModelId,
        )
    }

    private fun parameterSupport(
        options: GenerationOptions,
        requestModelId: String,
    ): ApiModelParameterSupport? {
        val requestProvider = options.apiProvider ?: provider.toOpenAiApiProviderOrNull()
        return requestProvider?.let {
            ApiProviderModelPolicy.parameterSupport(
                provider = it,
                modelId = requestModelId,
                reasoningBudget = options.reasoningBudget,
            )
        }
    }

    private fun buildSystemPromptMessage(
        content: String,
        useCacheControl: Boolean,
    ): ChatCompletionSystemMessageParam =
        if (useCacheControl) {
            ChatCompletionSystemMessageParam
                .builder()
                .contentOfArrayOfContentParts(
                    listOf(OpenRouterPromptCacheSupport.cachedSystemTextPart(content)),
                ).build()
        } else {
            ChatCompletionSystemMessageParam.builder().content(content).build()
        }

    private data class MappedSessionBody(
        val params: List<ChatCompletionMessageParam>,
        val sessionIndexToMappedIndex: IntArray,
    )

    private fun List<AgentLoopMessage>.toMappedSessionBody(
        imageUris: List<String>,
        imageTargetIndex: Int,
        cacheControlIndex: Int?,
        useExplicitCacheControl: Boolean,
        requestModelId: String,
        options: GenerationOptions,
    ): MappedSessionBody {
        val sessionIndexToMappedIndex = IntArray(size) { -1 }
        val pendingToolCallIds = mutableSetOf<String>()
        val params = mutableListOf<ChatCompletionMessageParam>()
        forEachIndexed { index, message ->
            val attachImages = index == imageTargetIndex && imageUris.isNotEmpty()
            val useCacheControl = (index == cacheControlIndex && !attachImages) ||
                (useExplicitCacheControl && message.role == Role.SYSTEM && !message.isVolatileOrEngineSystemMessage())
            val imageUrisForRow = if (attachImages) imageUris else emptyList()
            val kind = message.classify(attachImages = attachImages, pendingToolCallIds = pendingToolCallIds)
            var keptAssistantToolCallIds: List<String> = emptyList()
            val mappedParam: ChatCompletionMessageParam? =
                when (kind) {
                    is AgentLoopRowKind.SystemPrompt ->
                        wireMapper.systemPrompt(kind.content, useCacheControl)
                    is AgentLoopRowKind.UserText ->
                        wireMapper.userText(kind.content, imageUrisForRow, useCacheControl)
                    is AgentLoopRowKind.EngineInternal ->
                        kind.wireText.takeIf { it.isNotBlank() }?.let(wireMapper::engineInternal)
                    is AgentLoopRowKind.CompactSummary ->
                        wireMapper.compactSummary(kind.content, useCacheControl)
                    is AgentLoopRowKind.ToolResult ->
                        wireMapper.toolResult(kind.toolCallId, kind.content, kind.isOrphan, useCacheControl)
                    is AgentLoopRowKind.AssistantText ->
                        wireMapper.assistantText(
                            content = kind.content,
                            toolCalls = kind.toolCalls,
                            reasoningContent = kind.reasoningContent,
                            useCacheControl = useCacheControl,
                            requestModelId = requestModelId,
                            options = options,
                            messageId = message.id,
                        )?.also { keptAssistantToolCallIds = it.toolCallIds }?.param
                    null -> null
                }
            if (mappedParam != null) {
                sessionIndexToMappedIndex[index] = params.size
                pendingToolCallIds.addAll(keptAssistantToolCallIds)
                params.add(mappedParam)
            }
        }
        return MappedSessionBody(
            params = params,
            sessionIndexToMappedIndex = sessionIndexToMappedIndex,
        )
    }

/**
 * Live tail anchor: last session message that maps to provider history, excluding engine-internal
 * payloads (tool budget, nudges) that would shift the sidecar away from the tool-result tail.
 */
    private fun resolvePreRetrievalMappedInsertIndex(
        sessionMessages: List<AgentLoopMessage>,
        sessionIndexToMappedIndex: IntArray,
    ): Int? {
        val userSessionIndex =
            sessionMessages.indexOfLast { message ->
                message.role == Role.USER && !message.metadataJson.isToolCallMetadata()
            }
        if (userSessionIndex < 0) return null
        return sessionIndexToMappedIndex.getOrNull(userSessionIndex)?.takeIf { it >= 0 }
    }

    private fun resolveTailMappedInsertIndex(
        sessionMessages: List<AgentLoopMessage>,
        sessionIndexToMappedIndex: IntArray,
    ): Int {
        if (sessionMessages.isEmpty()) return 0
        val anchorSessionIndex =
            sessionMessages.indices.lastOrNull { index ->
                !EngineInternalMessageMapper.isEngineInternalMessage(sessionMessages[index].metadataJson)
            } ?: 0
        val mappedIndex = sessionIndexToMappedIndex.getOrNull(anchorSessionIndex) ?: -1
        if (mappedIndex >= 0) {
            val isToolResult = sessionMessages.getOrNull(anchorSessionIndex)?.metadataJson?.isToolCallMetadata() == true
            return OpenAiCompatibleVolatilePlacement.tailMappedInsertIndex(
                mappedBodySize = mappedIndex + 1,
                isToolResult = isToolResult,
            )
        }
        val lastMappedIndex = sessionIndexToMappedIndex.lastOrNull { it >= 0 } ?: -1
        val lastMappedSessionIndex = sessionIndexToMappedIndex.indexOfLast { it == lastMappedIndex }
        val isToolResult = if (lastMappedSessionIndex >= 0) {
            sessionMessages.getOrNull(lastMappedSessionIndex)?.metadataJson?.isToolCallMetadata() == true
        } else {
            false
        }
        return OpenAiCompatibleVolatilePlacement.tailMappedInsertIndex(
            mappedBodySize = (lastMappedIndex + 1).coerceAtLeast(0),
            isToolResult = isToolResult,
        )
    }


/**
 * True for real transcript system rows, not volatile sidecars or engine-internal system rows
 * (budget, compaction summary) that must not suppress the stable system prompt prepend.
 */
    private fun ChatCompletionMessageParam.isStableSessionSystemMessage(): Boolean = isSystem() && !isVolatileOrEngineSystemMessage()

    private fun ChatCompletionMessageParam.isVolatileOrEngineSystemMessage(): Boolean {
        if (!isSystem()) return false
        val text = asSystem().contentOrThrow().asText()
        // formatForProviderWire collapses _agent payloads to ""; a real stable session
        // system message is never blank. Treat blank as volatile so it cannot suppress
        // the stable system-prompt prepend (which would drop the system message off the
        // wire and break prefix-based prompt caching on tool-result sub-turns).
        return text.isBlank() ||
            PreRetrievalContextSidecar.isSidecarText(text) ||
            text.startsWith("State ledger JSON:") ||
            text.startsWith("Tool context index JSON:") ||
            text.startsWith("File context index JSON:") ||
            EngineInternalMessageMapper.isEngineInternalWireText(text) ||
            text.startsWith("[Conversation summary]")
    }

    private fun AgentLoopMessage.isVolatileOrEngineSystemMessage(): Boolean {
        if (role != Role.SYSTEM) return false
        // formatForProviderWire collapses _agent payloads to ""; a real stable session
        // system message is never blank. Treat blank as volatile so it cannot suppress
        // the stable system-prompt prepend.
        return content.isBlank() ||
            PreRetrievalContextSidecar.isSidecarText(content) ||
            content.startsWith("State ledger JSON:") ||
            content.startsWith("Tool context index JSON:") ||
            content.startsWith("File context index JSON:") ||
            EngineInternalMessageMapper.isEngineInternalWireText(content) ||
            content.startsWith("[Conversation summary]")
    }

    private fun String.isToolCallMetadata(): Boolean =
        toMetadataJsonObject()?.get("call_id")?.jsonPrimitive?.contentOrNull != null

    private fun captureSidecarWireState(
        appendOnly: ProviderAppendOnlyContext,
        wireSidecar: ResolvedSidecar?,
        livePreRetrievalSidecarText: String?,
        tailInsertIndex: Int,
        mappedBodySize: Int,
    ): PromptCacheSidecarDiagnostics.SidecarWireCapture {
        val frozenOnWire =
            appendOnly.frozenSidecarsForWireReplay().map { snapshot ->
                PromptCacheSidecarDiagnostics.slotFrom(
                    mappedInsertIndex = snapshot.mappedInsertIndex,
                    text = snapshot.text,
                )
            }
        return PromptCacheSidecarDiagnostics.SidecarWireCapture(
            frozenOnWire = frozenOnWire,
            liveSidecarText = wireSidecar?.text,
            preRetrievalSidecarText = livePreRetrievalSidecarText,
            tailInsertIndex = tailInsertIndex,
            mappedBodySize = mappedBodySize,
            frozenAfterFreezeCount = appendOnly.frozenSidecarsForWireReplay().size,
        )
    }

    private fun finalizeSidecarFreeze(
        appendOnly: ProviderAppendOnlyContext,
        wireSidecar: ResolvedSidecar?,
        tailInsertIndex: Int,
        sidecarWireCapture: PromptCacheSidecarDiagnostics.SidecarWireCapture,
    ): PromptCacheSidecarDiagnostics.SidecarWireCapture {
        if (wireSidecar != null) {
            appendOnly.endTurnFreezeSidecar(
                sidecarText = wireSidecar.text,
                markerId = wireSidecar.markerId,
                mappedInsertIndex = tailInsertIndex,
            )
        }
        return sidecarWireCapture.copy(
            frozenAfterFreezeCount = appendOnly.frozenSidecarsForWireReplay().size,
        )
    }

    private fun GenerationOptions.safeMaxCompletionTokens(): Int? {
        val configuredMaxTokens = maxTokens ?: return null
        val configuredContextWindow = contextWindow
        if (configuredContextWindow != null && configuredMaxTokens >= configuredContextWindow) {
            return null
        }
        return configuredMaxTokens
    }
}
