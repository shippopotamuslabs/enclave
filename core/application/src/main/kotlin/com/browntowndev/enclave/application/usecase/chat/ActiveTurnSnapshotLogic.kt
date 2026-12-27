@file:Suppress("MatchingDeclarationName")

package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.Message
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey

/**
 * The observe key derives from the DB alone (ENC-1194 slice D): the chat's
 * latest non-terminal assistant row. Durable terminal row states are
 * COMPLETE, FAILED, and CANCELLED (slice G). A terminal latest row
 * yields null, so the snapshot is dropped and the DB row renders.
 */
fun incompleteAssistantTurnKey(
    chatId: ChatId?,
    messages: List<Message>,
): ActiveChatTurnKey? =
    chatId?.let { id ->
        messages
            .lastOrNull { message -> message.isNonTerminalAssistant }
            ?.let { message -> ActiveChatTurnKey(id, message.id) }
    }

/** Non-terminal assistant row: COMPLETE, FAILED, and CANCELLED are terminal. */
internal val Message.isNonTerminalAssistant: Boolean
    get() = role == Role.ASSISTANT && !messageState.isTerminal
