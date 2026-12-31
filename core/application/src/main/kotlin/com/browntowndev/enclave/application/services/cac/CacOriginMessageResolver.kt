package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.Role

/**
 * The one CAC origin-message resolution (ENC-1357): an explicit
 * [originMessageId] always wins. Without one, the chat's assistant
 * messages decide: the turn-end puller takes the last assistant outright
 * ([preferTerminalAssistant] false, because its explicit origin normally
 * anchors the pull and resolution only backstops it), while ingest
 * prefers the last terminal assistant and falls back to the last
 * assistant ([preferTerminalAssistant] true).
 */
internal suspend fun resolveCacOriginMessageId(
    messagePort: MessagePort,
    chatId: String,
    originMessageId: MessageId? = null,
    preferTerminalAssistant: Boolean = false,
): MessageId? {
    originMessageId?.let { return it }
    val assistants =
        messagePort.getMessagesForChat(ChatId(chatId)).filter { it.role == Role.ASSISTANT }
    if (!preferTerminalAssistant) return assistants.lastOrNull()?.id
    return (assistants.lastOrNull { it.messageState.isTerminal } ?: assistants.lastOrNull())?.id
}
