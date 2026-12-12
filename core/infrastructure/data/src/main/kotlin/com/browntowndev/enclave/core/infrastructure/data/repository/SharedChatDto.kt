package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.domain.model.share.SharedChat
import com.browntowndev.enclave.domain.model.share.SharedFileAttachment
import com.browntowndev.enclave.domain.model.share.SharedMedia
import com.browntowndev.enclave.domain.model.share.SharedMessage
import kotlinx.serialization.Serializable

/**
 * Encrypted share-payload wire shape (ENC-687).
 *
 * Field-for-field mirror of the domain share models, including field order
 * and defaults, so payloads written with the default Json
 * (encodeDefaults = false) keep the pre-refactor JSON shape: optional
 * fields at their defaults are omitted on encode, and payloads created
 * before this move — which omit those keys — decode to the same defaults.
 */
@Serializable
data class SharedChatDto(
    val id: String,
    val messages: List<SharedMessageDto>,
    val media: List<SharedMediaDto> = emptyList(),
    val createdAt: Long,
    val expiresAt: Long,
    val shareUrl: String,
    val sourceChatId: String? = null,
)

@Serializable
data class SharedMessageDto(
    val role: String,
    val content: String,
    val timestamp: Long,
    val modelDisplayName: String = "",
    val attachedImageMediaIds: List<String> = emptyList(),
    val generatedMediaIds: List<String> = emptyList(),
    val fileAttachments: List<SharedFileAttachmentDto> = emptyList(),
)

@Serializable
data class SharedFileAttachmentDto(
    val name: String,
    val content: String,
)

@Serializable
data class SharedMediaDto(
    val id: String,
    val mediaType: String,
    val encryptedBytes: String? = null, // base64 for small files or as a choice
    val storagePath: String? = null,
    val originalMime: String,
)

fun SharedChat.toDto(): SharedChatDto =
    SharedChatDto(
        id = id,
        messages = messages.map { it.toDto() },
        media = media.map { it.toDto() },
        createdAt = createdAt,
        expiresAt = expiresAt,
        shareUrl = shareUrl,
        sourceChatId = sourceChatId,
    )

fun SharedChatDto.toDomain(): SharedChat =
    SharedChat(
        id = id,
        messages = messages.map { it.toDomain() },
        media = media.map { it.toDomain() },
        createdAt = createdAt,
        expiresAt = expiresAt,
        shareUrl = shareUrl,
        sourceChatId = sourceChatId,
    )

private fun SharedMessage.toDto(): SharedMessageDto =
    SharedMessageDto(
        role = role,
        content = content,
        timestamp = timestamp,
        modelDisplayName = modelDisplayName,
        attachedImageMediaIds = attachedImageMediaIds,
        generatedMediaIds = generatedMediaIds,
        fileAttachments = fileAttachments.map { it.toDto() },
    )

private fun SharedMessageDto.toDomain(): SharedMessage =
    SharedMessage(
        role = role,
        content = content,
        timestamp = timestamp,
        modelDisplayName = modelDisplayName,
        attachedImageMediaIds = attachedImageMediaIds,
        generatedMediaIds = generatedMediaIds,
        fileAttachments = fileAttachments.map { it.toDomain() },
    )

private fun SharedFileAttachment.toDto(): SharedFileAttachmentDto =
    SharedFileAttachmentDto(
        name = name,
        content = content,
    )

private fun SharedFileAttachmentDto.toDomain(): SharedFileAttachment =
    SharedFileAttachment(
        name = name,
        content = content,
    )

private fun SharedMedia.toDto(): SharedMediaDto =
    SharedMediaDto(
        id = id,
        mediaType = mediaType,
        encryptedBytes = encryptedBytes,
        storagePath = storagePath,
        originalMime = originalMime,
    )

private fun SharedMediaDto.toDomain(): SharedMedia =
    SharedMedia(
        id = id,
        mediaType = mediaType,
        encryptedBytes = encryptedBytes,
        storagePath = storagePath,
        originalMime = originalMime,
    )
