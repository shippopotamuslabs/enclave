package com.browntowndev.enclave.domain.model.share

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId

data class SharedChat(
    val id: String,
    val messages: List<SharedMessage>,
    val media: List<SharedMedia> = emptyList(),
    val createdAt: Long,
    val expiresAt: Long,
    val shareUrl: String,
    val sourceChatId: String? = null,
)

data class SharedMessage(
    val role: String,
    val content: String,
    val timestamp: Long,
    val modelDisplayName: String = "",
    val attachedImageMediaIds: List<String> = emptyList(),
    val generatedMediaIds: List<String> = emptyList(),
    val fileAttachments: List<SharedFileAttachment> = emptyList(),
)

data class SharedFileAttachment(
    val name: String,
    val content: String,
)

data class SharedMedia(
    val id: String,
    val mediaType: String,
    /** Server-returned media bytes as base64; null until a snapshot fetch attaches them (ENC-1379). */
    val bytesB64: String? = null,
    val originalMime: String,
)

sealed interface ShareOption {
    data class SingleTurn(
        val chatId: ChatId,
        val assistantMessageId: MessageId,
    ) : ShareOption

    data class FullConversation(
        val chatId: ChatId,
    ) : ShareOption
}
