package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Content
import com.browntowndev.enclave.domain.model.chat.FileAttachment
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import java.util.UUID

internal fun hasSendInput(
    input: String,
    selectedImageUris: List<String>,
    fileAttachments: List<FileAttachment>,
): Boolean =
    input.isNotBlank() || selectedImageUris.isNotEmpty() || fileAttachments.isNotEmpty()

internal fun buildUserMessage(
    input: String,
    selectedImageUris: List<String>,
    fileAttachments: List<FileAttachment>,
    chatIdForMessage: ChatId?,
): Message =
    Message(
        id = MessageId(UUID.randomUUID().toString()),
        chatId = chatIdForMessage,
        content =
            Content(
                text = input,
                imageUris = selectedImageUris,
                fileAttachments = fileAttachments,
            ),
        role = Role.USER,
        messageState = MessageState.COMPLETE,
        createdAt = System.currentTimeMillis(),
    )
