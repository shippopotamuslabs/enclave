package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageState
import javax.inject.Inject
import kotlinx.coroutines.flow.first

/**
 * Persists terminal state for dead turns (ENC-1194 slice E).
 *
 * A non-terminal assistant row with no live session in the registry is
 * dead: registry emptiness is the only decidable fact, with no
 * staleness heuristics. The row is persisted with the same terminal
 * mapping [TurnSession] uses for non-Finished outcomes
 * ([MessageState.COMPLETE]) and its content kept. A row whose session
 * is live is never touched.
 *
 * Runs at app start ([chatId] null reconciles every chat) and on chat
 * open ([chatId] set reconciles that chat).
 */
open class ReconcileDeadTurnsUseCase
    @Inject
    constructor(
        private val chatPort: ChatPort,
        private val turnSessionRegistry: TurnSessionRegistry,
    ) {
        open suspend operator fun invoke(chatId: ChatId? = null): Int {
            val chats = chatId?.let { listOf(it) } ?: chatPort.getAllChats().first().map { it.id }
            return chats.sumOf { reconcileChat(it) }
        }

        private suspend fun reconcileChat(chatId: ChatId): Int {
            val messages = chatPort.getMessagesForChat(chatId).first()
            var reconciled = 0
            messages
                .filter { message -> message.isNonTerminalAssistant }
                .forEach { message ->
                    // Recheck liveness immediately before the write: a
                    // session that registered since the read owns the row.
                    if (!turnSessionRegistry.hasLiveSessionForMessage(chatId, message.id)) {
                        chatPort.updateMessageState(message.id, MessageState.COMPLETE)
                        // A session can still register (or a council seat
                        // phase be created) between the recheck and the
                        // write. If one now owns the row, restore the
                        // captured pre-write state and do not count it.
                        if (turnSessionRegistry.hasLiveSessionForMessage(chatId, message.id)) {
                            chatPort.updateMessageState(message.id, message.messageState)
                        } else {
                            reconciled++
                        }
                    }
                }
            return reconciled
        }
    }
