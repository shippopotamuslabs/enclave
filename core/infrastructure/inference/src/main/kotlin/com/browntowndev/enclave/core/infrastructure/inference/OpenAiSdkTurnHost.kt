package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InferenceEvent
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.InferenceTelemetrySupport
import com.browntowndev.enclave.core.infrastructure.inference.telemetry.PromptCacheDiagnosticsContext
import com.browntowndev.enclave.core.infrastructure.inference.openai.StreamedOpenAiResponse
import com.browntowndev.enclave.core.infrastructure.inference.wire.OpenAiWireMessageMapper
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.inference.AgentRawToolCall
import com.browntowndev.enclave.domain.model.inference.ApiProvider
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ModelType
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.browntowndev.enclave.domain.model.telemetry.TurnTelemetry
import com.openai.client.OpenAIClient
import com.openai.models.chat.completions.ChatCompletionCreateParams
import com.openai.models.chat.completions.ChatCompletionMessageParam
import com.openai.models.responses.ResponseCreateParams

/** Logging identity shared by every extracted OpenAI-SDK turn collaborator. */
internal interface OpenAiTurnLogging {
    val loggingPort: LoggingPort
    val tag: String
}

/** Prompt-cache diagnostics hooks, used by [OpenAiPromptCacheLog] only. */
internal interface OpenAiPromptCacheHost : OpenAiTurnLogging {
    fun enablePromptCacheDiagnostics(): Boolean

    fun logPromptCacheProviderExtras(context: PromptCacheDiagnosticsContext)
}

/** Client handles and identity the streaming collaborator reads; nothing else. */
internal interface OpenAiTurnStreamingHost : OpenAiTurnLogging {
    val client: OpenAIClient
    val modelId: String
    val provider: String
    val modelType: ModelType
    val baseUrl: String?
}

/** Wire-session mapping hooks, used by [OpenAiWireSessionMapper] only. */
internal interface OpenAiWireMappingHost : OpenAiTurnLogging {
    val modelId: String
    val maxImages: Int
    val decryptBytes: ((ByteArray) -> ByteArray?)?
    val wireMapper: OpenAiWireMessageMapper

    fun supportsExplicitCacheControl(requestModelId: String): Boolean
}

/** Request-params hooks: sampling, tools, and provider chat extras, used by [OpenAiChatRequestAssembler] only. */
internal interface OpenAiChatParamsHost {
    val provider: String
    val useStrictToolSchemas: Boolean

    fun supportsClientToolsForModel(requestModelId: String): Boolean

    fun shouldIncludeToolChoice(
        requestModelId: String,
        toolsAvailable: Boolean,
        options: GenerationOptions,
    ): Boolean

    fun toApiTemperature(value: Float): Double

    fun toApiTopP(value: Float): Double

    fun applyMaxOutputTokens(
        builder: ChatCompletionCreateParams.Builder,
        tokenLimit: Int,
        requestModelId: String,
    )

    fun applyProviderChatExtras(
        builder: ChatCompletionCreateParams.Builder,
        requestModelId: String,
        options: GenerationOptions,
    )

    fun applyPromptCacheRouting(
        builder: ChatCompletionCreateParams.Builder,
        options: GenerationOptions,
    )
}

/** Turn-execution hooks: streaming entry points, Responses fallback, and telemetry. */
internal interface OpenAiSingleTurnHost : OpenAiTurnLogging {
    val modelId: String
    val provider: String
    val baseUrl: String?
    val telemetrySupport: InferenceTelemetrySupport?
    val telemetryEventPort: TelemetryEventPort?

    fun buildResponseParams(
        responseWireSegments: List<ResponseWireSegment>,
        requestModelId: String,
        availableTools: List<ToolDefinition>,
        options: GenerationOptions,
    ): ResponseCreateParams?

    fun shouldAllowChatCompletionsFallback(requestModelId: String): Boolean

    fun logTurnTelemetry(
        row: TurnTelemetry,
        messages: List<ChatCompletionMessageParam>,
        allowToolCall: Boolean,
        toolCalls: List<AgentRawToolCall>,
        appendOnlyClears: Int,
    )

    suspend fun streamChatCompletions(
        params: ChatCompletionCreateParams,
        chatId: ChatId? = null,
        userMessageId: MessageId? = null,
        assistantMessageId: MessageId? = null,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): StreamedOpenAiResponse

    suspend fun streamResponses(
        params: ResponseCreateParams,
        chatId: ChatId? = null,
        userMessageId: MessageId? = null,
        assistantMessageId: MessageId? = null,
        emitEvent: suspend (InferenceEvent) -> Unit,
    ): StreamedOpenAiResponse
}

/**
 * Full host surface implemented once by [BaseOpenAiSdkInferenceService]'s forwarding
 * object. Extracted collaborators depend only on the narrow contract they use
 * ([OpenAiTurnLogging], [OpenAiPromptCacheHost], [OpenAiTurnStreamingHost],
 * [OpenAiWireMappingHost], [OpenAiChatParamsHost], or [OpenAiSingleTurnHost]), never
 * on this composite.
 */
internal interface OpenAiSdkTurnHost :
    OpenAiPromptCacheHost,
    OpenAiTurnStreamingHost,
    OpenAiWireMappingHost,
    OpenAiChatParamsHost,
    OpenAiSingleTurnHost

internal fun String.toOpenAiApiProviderOrNull(): ApiProvider? =
    ApiProvider.entries.firstOrNull { apiProvider -> apiProvider.name.equals(this, ignoreCase = true) }

/** The request's explicit provider, or the service's own provider name resolved to an [ApiProvider]. */
internal fun GenerationOptions.resolveApiProvider(fallbackProvider: String): ApiProvider? =
    apiProvider ?: fallbackProvider.toOpenAiApiProviderOrNull()
