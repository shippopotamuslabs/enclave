package com.browntowndev.enclave.domain.model.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId

data class ToolCallRequest(
    val toolName: String,
    val argumentsJson: String,
    val provider: String,
    val modelType: ModelType,
    val modelId: String? = null,
    val chatId: ChatId? = null,
    val userMessageId: MessageId? = null,
    val assistantMessageId: MessageId? = null,
    /**
     * Plain domain parameters already decoded by the caller that produced
     * [argumentsJson] (or by routing infrastructure), when available. Domain
     * never decodes argument JSON itself: a null value means the receiving
     * infrastructure executor must decode [argumentsJson] through its
     * wire codec before using the parameters.
     */
    val parameters: ToolParameters? = null,
)
