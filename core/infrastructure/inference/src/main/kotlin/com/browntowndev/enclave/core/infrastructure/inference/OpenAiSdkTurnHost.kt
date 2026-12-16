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

/**
 * Provider hooks and client handles that stay on [BaseOpenAiSdkInferenceService]
 * so subclasses can still override sampling, tools, and streaming.
 */
internal interface OpenAiSdkTurnHost {
    val client: OpenAIClient
    val modelId: String
    val provider: String
    val modelType: ModelType
    val baseUrl: String?
    val loggingPort: LoggingPort
    val tag: String
    val maxImages: Int
    val useStrictToolSchemas: Boolean
    val decryptBytes: ((ByteArray) -> ByteArray?)?
    val telemetrySupport: InferenceTelemetrySupport?
    val telemetryEventPort: TelemetryEventPort?
    val wireMapper: OpenAiWireMessageMapper

    fun supportsExplicitCacheControl(requestModelId: String): Boolean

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

    fun enablePromptCacheDiagnostics(): Boolean

    fun logPromptCacheProviderExtras(context: PromptCacheDiagnosticsContext)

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

internal fun String.toOpenAiApiProviderOrNull(): ApiProvider? =
    ApiProvider.entries.firstOrNull { apiProvider -> apiProvider.name.equals(this, ignoreCase = true) }
