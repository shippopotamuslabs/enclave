package com.browntowndev.enclave.domain.model.library

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId

data class LibraryProvenance(
    val sourceKind: LibrarySourceKind,
    val chatId: ChatId? = null,
    val messageId: MessageId? = null,
    val sessionId: String? = null,
)
