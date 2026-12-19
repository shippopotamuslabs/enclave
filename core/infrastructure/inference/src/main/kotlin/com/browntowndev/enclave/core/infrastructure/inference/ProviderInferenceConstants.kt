package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage
import com.openai.models.responses.ResponseInputImage
import com.openai.models.responses.ResponseInputItem

internal object ProviderInferenceConstants {
    const val XAI_CONVERSATION_ID_HEADER = "x-grok-conv-id"
    const val SYNTHETIC_API_ERROR_PREFIX = "Error: API Error"

    const val ANTHROPIC_THINKING_BUDGET_MEDIUM = 1536L
    const val ANTHROPIC_THINKING_BUDGET_XHIGH = 3072L
}

/**
 * True for synthetic assistant rows that record a failed API call. Providers
 * must not replay these rows as conversation history (ENC-792: single shared
 * copy for the OpenAI, xAI, and Google request mappers).
 */
internal fun isSyntheticAssistantError(message: ChatMessage): Boolean =
    message.role == Role.ASSISTANT &&
        message.content.startsWith(ProviderInferenceConstants.SYNTHETIC_API_ERROR_PREFIX)

/** Agent-loop variant of [isSyntheticAssistantError] for [AgentLoopMessage] rows. */
internal fun AgentLoopMessage.isSyntheticAssistantError(): Boolean =
    role == Role.ASSISTANT &&
        content.startsWith(ProviderInferenceConstants.SYNTHETIC_API_ERROR_PREFIX)

/**
 * Builds the Responses API user message for [prompt] plus any image payloads
 * resolved from [imageUris] (ENC-792: single shared copy for the OpenAI and
 * xAI request mappers).
 */
internal fun buildResponseUserMessage(
    prompt: String,
    imageUris: List<String>,
    decryptBytes: ((ByteArray) -> ByteArray?)? = null,
): ResponseInputItem.Message {
    val builder =
        ResponseInputItem.Message
            .builder()
            .role(ResponseInputItem.Message.Role.of("user"))
            .addInputTextContent(prompt)

    ImagePayloads.fromUris(imageUris, decryptBytes).forEach { payload ->
        ImagePayloads.validate(payload)
        builder.addContent(
            ResponseInputImage
                .builder()
                .detail(ResponseInputImage.Detail.AUTO)
                .imageUrl(payload.dataUrl)
                .build(),
        )
    }

    return builder.build()
}
