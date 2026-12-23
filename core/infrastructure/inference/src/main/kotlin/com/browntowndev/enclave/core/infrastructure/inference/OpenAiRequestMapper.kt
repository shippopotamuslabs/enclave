package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.ApiProviderModelPolicy
import com.browntowndev.enclave.domain.model.inference.GenerationOptions
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import com.openai.core.JsonValue
import com.openai.models.FunctionDefinition
import com.openai.models.FunctionParameters
import com.openai.models.chat.completions.ChatCompletionFunctionTool
import com.openai.models.responses.FunctionTool
import com.openai.models.responses.ResponseCreateParams
import com.browntowndev.enclave.core.infrastructure.inference.JsonSchemaWireSupport.toWireMap
import com.openai.models.responses.ResponseInputItem
import kotlinx.serialization.json.JsonObject

object OpenAiRequestMapper {

    internal fun mapSessionToResponseParams(
        modelId: String,
        wire: ResponseWireSegmentSupport.ResolvedResponseWire,
        options: GenerationOptions,
        availableTools: List<ToolDefinition>,
    ): ResponseCreateParams =
        buildResponseParams(
            modelId = modelId,
            input = wire.input,
            instructions = wire.instructions,
            options = options,
            availableTools = availableTools,
            store = null,
            additionalHeaders = emptyMap(),
            additionalBodyProperties = emptyMap(),
        )

    fun mapToResponseParams(
        modelId: String,
        prompt: String,
        history: List<ChatMessage>,
        options: GenerationOptions,
        decryptBytes: ((ByteArray) -> ByteArray?)? = null,
    ): ResponseCreateParams {
        val provider = options.apiProvider
        val optModelId = options.modelId
        val parameterSupport =
            if (provider != null && optModelId != null) {
                ApiProviderModelPolicy.parameterSupport(provider, optModelId)
            } else {
                null
            }

        val messages = mutableListOf<ResponseInputItem>()
        val systemMessages = mutableListOf<String>()

        history.filterNot { it.isSyntheticAssistantError() }.forEach { msg ->
            if (msg.role == Role.SYSTEM) {
                systemMessages += ImagePayloads.stripBase64DataUris(msg.content)
                return@forEach
            }

            val sanitizedContent = ImagePayloads.stripBase64DataUris(msg.content)
            messages.add(ResponsesInputMessageSupport.textInputItem(msg.role, sanitizedContent))
        }

        messages.add(
            ResponseInputItem.ofMessage(
                ResponsesInputMessageSupport.userMessageWithImages(prompt, options.imageUris, decryptBytes),
            ),
        )

        return buildResponseParams(
            modelId = modelId,
            input = messages,
            instructions =
                systemMessages
                    .joinToString(separator = "\n\n")
                    .takeIf { it.isNotBlank() },
            options = options,
            availableTools = if (options.toolingEnabled) options.activeTools else emptyList(),
            store = null,
            additionalHeaders = emptyMap(),
            additionalBodyProperties = emptyMap(),
            parameterSupport = parameterSupport,
        )
    }

    private fun buildResponseParams(
        modelId: String,
        input: List<ResponseInputItem>,
        instructions: String?,
        options: GenerationOptions,
        availableTools: List<ToolDefinition>,
        store: Boolean?,
        additionalHeaders: Map<String, String>,
        additionalBodyProperties: Map<String, Any>,
        parameterSupport: com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport? =
            resolveResponseParameterSupport(options),
    ): ResponseCreateParams {
        val builder =
            ResponseCreateParams
                .builder()
                .model(modelId)
                .inputOfResponse(input)

        applyResponseInstructionsAndExtras(
            builder = builder,
            instructions = instructions,
            store = store,
            additionalHeaders = additionalHeaders,
            additionalBodyProperties = additionalBodyProperties,
        )
        options.reasoningEffort?.let { builder.reasoning(ReasoningMapper.toSdkReasoning(it)) }
        applyResponseTemperature(
            builder = builder,
            options = options,
            parameterSupport = parameterSupport,
        )
        applyResponseTopP(
            builder = builder,
            options = options,
            parameterSupport = parameterSupport,
        )
        applyResponseMaxTokens(
            builder = builder,
            options = options,
            parameterSupport = parameterSupport,
        )
        applyResponseTools(builder = builder, availableTools = availableTools)
        applyResponsePromptCacheKey(builder = builder, options = options)
        return builder.build()
    }

    private fun resolveResponseParameterSupport(
        options: GenerationOptions,
    ): com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport? {
        val provider = options.apiProvider
        val optModelId = options.modelId
        if (provider != null && optModelId != null) {
            return ApiProviderModelPolicy.parameterSupport(provider, optModelId)
        }
        return null
    }

    private fun applyResponseInstructionsAndExtras(
        builder: ResponseCreateParams.Builder,
        instructions: String?,
        store: Boolean?,
        additionalHeaders: Map<String, String>,
        additionalBodyProperties: Map<String, Any>,
    ) {
        instructions?.let(builder::instructions)
        store?.let(builder::store)
        additionalHeaders.forEach { (key, value) -> builder.putAdditionalHeader(key, value) }
        additionalBodyProperties.forEach { (key, value) ->
            builder.putAdditionalBodyProperty(key, JsonValue.from(value))
        }
    }

    private fun applyResponseTemperature(
        builder: ResponseCreateParams.Builder,
        options: GenerationOptions,
        parameterSupport: com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport?,
    ) {
        if (!options.temperatureDisabled && parameterSupport?.supportsTemperature != false) {
            options.temperature?.let { builder.temperature(it.toDouble()) }
        }
    }

    private fun applyResponseTopP(
        builder: ResponseCreateParams.Builder,
        options: GenerationOptions,
        parameterSupport: com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport?,
    ) {
        if (!options.topPDisabled && parameterSupport?.supportsTopP != false) {
            options.topP?.let { builder.topP(it.toDouble()) }
        }
    }

    private fun applyResponseMaxTokens(
        builder: ResponseCreateParams.Builder,
        options: GenerationOptions,
        parameterSupport: com.browntowndev.enclave.domain.model.inference.ApiModelParameterSupport?,
    ) {
        if (!options.maxTokensDisabled && parameterSupport?.supportsMaxTokens != false) {
            options.maxTokens?.let { builder.maxOutputTokens(it.toLong()) }
        }
    }

    private fun applyResponseTools(
        builder: ResponseCreateParams.Builder,
        availableTools: List<ToolDefinition>,
    ) {
        if (availableTools.isEmpty()) return
        availableTools.forEach { builder.addTool(it.toResponsesTool()) }
    }

    private fun applyResponsePromptCacheKey(
        builder: ResponseCreateParams.Builder,
        options: GenerationOptions,
    ) {
        options.chatId
            ?.value
            ?.takeIf { it.isNotBlank() }
            ?.let(builder::promptCacheKey)
    }


    private fun ToolDefinition.toResponsesTool(): FunctionTool {
        val paramsBuilder =
            FunctionTool.Parameters
                .builder()
                .putAdditionalProperty("type", JsonValue.from("object"))
                .putAdditionalProperty("properties", JsonValue.from(schema.properties.toWireMap()))
                .putAdditionalProperty("required", JsonValue.from(schema.required))
                .putAdditionalProperty("additionalProperties", JsonValue.from(false))
        schema.fullSchemaOverride?.get("definitions")?.let { defs ->
            if (defs is kotlinx.serialization.json.JsonObject) {
                paramsBuilder.putAdditionalProperty("definitions", JsonValue.from(defs.toWireMap()))
            }
        }
        schema.fullSchemaOverride?.get("\$defs")?.let { defs ->
            if (defs is kotlinx.serialization.json.JsonObject) {
                paramsBuilder.putAdditionalProperty("\$defs", JsonValue.from(defs.toWireMap()))
            }
        }
        return FunctionTool
            .builder()
            .name(name)
            .description(description)
            .parameters(paramsBuilder.build())
            .strict(true)
            .build()
    }

}

internal fun ToolDefinition.toChatCompletionTool(strict: Boolean = false): ChatCompletionFunctionTool {
    val paramsBuilder =
        FunctionParameters
            .builder()
            .putAdditionalProperty("type", JsonValue.from("object"))
            .putAdditionalProperty("properties", JsonValue.from(schema.properties.toWireMap()))
            .putAdditionalProperty("required", JsonValue.from(schema.required))
            .putAdditionalProperty("additionalProperties", JsonValue.from(false))
    schema.fullSchemaOverride?.get("definitions")?.let { defs ->
        if (defs is kotlinx.serialization.json.JsonObject) {
            paramsBuilder.putAdditionalProperty("definitions", JsonValue.from(defs.toWireMap()))
        }
    }
    schema.fullSchemaOverride?.get("\$defs")?.let { defs ->
        if (defs is kotlinx.serialization.json.JsonObject) {
            paramsBuilder.putAdditionalProperty("\$defs", JsonValue.from(defs.toWireMap()))
        }
    }
    return ChatCompletionFunctionTool
        .builder()
        .function(
            FunctionDefinition
                .builder()
                .name(name)
                .description(description)
                .parameters(paramsBuilder.build())
                .strict(strict)
                .build(),
        ).build()
}
