package com.browntowndev.enclave.core.infrastructure.inference.conversation

import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.core.infrastructure.inference.liteRtImageUserMessage
import com.browntowndev.enclave.core.infrastructure.inference.wire.toMetadataJsonObject
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.ChatMessage as DomainChatMessage
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ToolCallStrategy
import com.browntowndev.enclave.domain.model.inference.ToolCatalogEntry
import com.browntowndev.enclave.domain.model.inference.ToolSearchIndexSnapshot
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Message as LiteRtMessage
import com.google.ai.edge.litertlm.SamplerConfig as LiteRtSamplerConfig
import com.google.ai.edge.litertlm.ToolCall
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** System prompt + history for conversation-config building (ENC-936 grouping). */
internal data class ConversationPromptInputs(
    val systemPrompt: String,
    val history: List<DomainChatMessage>,
)

/** Sampler config + NPU gate for conversation-config building (ENC-936 grouping). */
internal data class ConversationSamplerInputs(
    val samplerConfig: com.browntowndev.enclave.domain.model.inference.SamplerConfig,
    val activeBackendIsNpu: Boolean,
)

internal object ConversationHistoryHandler {
    private const val TAG = "ConversationManagerPort"

    /** metadataJson key carrying a history row's image URIs (ENC-1245 steer preface). */
    const val IMAGE_URIS_METADATA_KEY: String = "image_uris"

    fun imageUrisMetadataJson(imageUris: List<String>): String =
        if (imageUris.isEmpty()) {
            "null"
        } else {
            buildJsonObject {
                put(
                    IMAGE_URIS_METADATA_KEY,
                    buildJsonArray { imageUris.forEach { add(JsonPrimitive(it)) } },
                )
            }.toString()
        }

    /** metadataJson key carrying a slice's completed native tool turns (ENC-1242 steer preface). */
    const val NATIVE_TOOL_TURNS_METADATA_KEY: String = "native_tool_turns"

    fun nativeToolTurnsMetadataJson(turns: List<CompletedNativeToolTurn>): String =
        if (turns.isEmpty()) {
            "null"
        } else {
            buildJsonObject {
                put(
                    NATIVE_TOOL_TURNS_METADATA_KEY,
                    buildJsonArray {
                        turns.forEach { turn ->
                            add(
                                buildJsonObject {
                                    put("name", JsonPrimitive(turn.toolName))
                                    put("arguments", JsonPrimitive(turn.argumentsJson))
                                    put("result", JsonPrimitive(turn.resultJson))
                                },
                            )
                        }
                    },
                )
            }.toString()
        }

    fun nativeToolTurnsFromMetadataJson(metadataJson: String): List<CompletedNativeToolTurn> {
        val obj = metadataJson.toMetadataJsonObject() ?: return emptyList()
        val arr = obj[NATIVE_TOOL_TURNS_METADATA_KEY] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val name = entry.stringValue("name")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val arguments = entry.stringValue("arguments") ?: return@mapNotNull null
            val result = entry.stringValue("result") ?: return@mapNotNull null
            CompletedNativeToolTurn(toolName = name, argumentsJson = arguments, resultJson = result)
        }
    }

    fun imageUrisFromMetadataJson(metadataJson: String): List<String> {
        val obj = metadataJson.toMetadataJsonObject() ?: return emptyList()
        val arr = obj[IMAGE_URIS_METADATA_KEY] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { element ->
            // contentOrNull alone passes numbers/booleans through as text ("123"); isString drops them.
            runCatching { element.jsonPrimitive.takeIf { it.isString }?.contentOrNull }
                .getOrNull()
                ?.takeIf { it.isNotBlank() }
        }
    }

    fun applyHistoryUpdate(
        cache: ConversationSignatureCache,
        messages: List<ChatMessage>,
        loggingPort: LoggingPort,
        closeConversation: () -> Unit,
    ) {
        val isContinuation =
            messages == cache.history ||
                (
                    messages.size >= cache.history.size &&
                        messages.take(cache.history.size) == cache.history
                )
        val resetsNativeContextToEmpty = messages.isEmpty() && cache.history.isEmpty() && cache.conversation != null

        when {
            resetsNativeContextToEmpty -> {
                loggingPort.debug(
                    TAG,
                    "Empty rehydrated history requires native conversation reset. " +
                        "(oldSize=${cache.history.size}, newSize=${messages.size})",
                )
                closeConversation()
            }
            !isContinuation && cache.conversation != null -> {
                loggingPort.debug(
                    TAG,
                    "History discontinuity detected. Recreating conversation. (oldSize=${cache.history.size}, newSize=${messages.size})",
                )
                closeConversation()
            }
            isContinuation -> {
                loggingPort.debug(
                    TAG,
                    "History is a continuation. Reusing conversation. (oldSize=${cache.history.size}, newSize=${messages.size})",
                )
            }
        }

        cache.history = messages.toList()
    }

    suspend fun toInitialMessages(
        history: List<DomainChatMessage>,
        imageToPngBytes: suspend (String) -> ByteArray,
    ): List<LiteRtMessage> =
        history.flatMap { domainMsg ->
            when (domainMsg.role) {
                Role.USER -> listOf(userInitialMessage(domainMsg, imageToPngBytes))
                Role.ASSISTANT -> assistantInitialMessages(domainMsg)
                Role.SYSTEM -> listOf(LiteRtMessage.system(domainMsg.content))
            }
        }

    private fun assistantInitialMessages(domainMsg: DomainChatMessage): List<LiteRtMessage> {
        val turns = nativeToolTurnsFromMetadataJson(domainMsg.metadataJson)
        if (turns.isEmpty()) return listOf(LiteRtMessage.model(domainMsg.content))
        // ENC-1242: replay each completed turn as a native tool call + result pair,
        // in order, so the recreated conversation shows the play already happened.
        // Residual limit: a preface row stores one aggregate slice text, so the exact
        // prose/tool interleave is not reconstructable. Slice prose trails after the
        // last tool result, matching the dominant post-tool steer case; prose that
        // preceded a call live therefore also appears after the results here.
        val pairs =
            turns.flatMap { turn ->
                listOf(
                    LiteRtMessage.model(
                        Contents.of(""),
                        listOf(ToolCall(turn.toolName, toolArgumentsMap(turn.argumentsJson))),
                        emptyMap(),
                    ),
                    LiteRtMessage.tool(Contents.of(Content.ToolResponse(turn.toolName, turn.resultJson))),
                )
            }
        val trailing =
            if (domainMsg.content.isNotBlank()) {
                listOf(LiteRtMessage.model(domainMsg.content))
            } else {
                emptyList()
            }
        return pairs + trailing
    }

    private suspend fun userInitialMessage(
        domainMsg: DomainChatMessage,
        imageToPngBytes: suspend (String) -> ByteArray,
    ): LiteRtMessage {
        val imageUris = imageUrisFromMetadataJson(domainMsg.metadataJson)
        if (imageUris.isEmpty()) return LiteRtMessage.user(domainMsg.content)
        // One image per request, as on the live send; the shared builder owns ordering.
        return liteRtImageUserMessage(
            imageUri = imageUris.first(),
            text = domainMsg.content.takeIf { it.isNotBlank() },
            imageToPngBytes = imageToPngBytes,
        )
    }
}

private fun JsonObject.stringValue(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

private fun toolArgumentsMap(argumentsJson: String): Map<String, Any> {
    val obj = argumentsJson.toMetadataJsonObject() ?: return emptyMap()
    return obj.mapNotNull { (key, element) ->
        jsonElementToValue(element)?.let { key to it }
    }.toMap()
}

private fun jsonElementToValue(element: JsonElement): Any? =
    when (element) {
        is JsonPrimitive ->
            if (element.isString) {
                element.contentOrNull
            } else {
                element.booleanOrNull ?: element.intOrNull ?: element.longOrNull ?: element.doubleOrNull
            }
        is JsonArray -> element.map { jsonElementToValue(it) }
        is JsonObject ->
            element.mapNotNull { (key, value) ->
                jsonElementToValue(value)?.let { key to it }
            }.toMap()
    }

internal suspend fun buildConversationConfig(
    prompt: ConversationPromptInputs,
    sampler: ConversationSamplerInputs,
    toolContext: LiteRtToolContext,
    activeToolNames: List<String>,
    imageToPngBytes: suspend (String) -> ByteArray,
): ConversationConfig =
    ConversationConfig(
        systemInstruction = Contents.of(prompt.systemPrompt),
        initialMessages = ConversationHistoryHandler.toInitialMessages(prompt.history, imageToPngBytes),
        samplerConfig =
            if (sampler.activeBackendIsNpu) {
                null
            } else {
                LiteRtSamplerConfig(
                    temperature = sampler.samplerConfig.temperature,
                    topP = sampler.samplerConfig.topP,
                    topK = sampler.samplerConfig.topK,
                )
            },
        automaticToolCalling = true,
        tools = LiteRtNativeToolsets.buildToolProviders(activeToolNames, toolContext),
    )

internal data class LiteRtTurnSnapshot(
    val requestId: Int,
    val systemPrompt: String,
    val contextWindow: Int,
    val history: List<DomainChatMessage>,
    val modelPath: String?,
    val latestAssistantMessageId: MessageId?,
    val toolCatalog: List<ToolCatalogEntry>,
    val toolSearchIndex: ToolSearchIndexSnapshot?,
    val toolCallStrategy: ToolCallStrategy,
    val transientToolResultTokens: Int,
)

// ENC-943 (LongParameterList, 7 params): Cohesive input contract for this single operation.; grouping rejected: the contract surface cannot shrink without changing the port/DAO API.
@Suppress("LongParameterList")
internal class LiteRtToolContext(
    val modelType: com.browntowndev.enclave.domain.model.inference.ModelType,
    val modelId: String? = null,
    val chatId: com.browntowndev.enclave.domain.model.chat.ChatId?,
    val userMessageId: com.browntowndev.enclave.domain.model.chat.MessageId?,
    val toolLoop: LiteRtToolCallLoop,
    val turn: LiteRtTurnSnapshot,
    val toolArgumentsCodecPort: com.browntowndev.enclave.application.port.inference.ToolArgumentsCodecPort,
) {
    val turnTransientToolResultTokens =
        java.util.concurrent.atomic.AtomicInteger(turn.transientToolResultTokens)
}
