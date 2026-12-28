package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/** The steer-picked session for [chatId] from the published membership snapshot. */
internal fun TurnSessionRegistry.steerSessionFor(chatId: ChatId): TurnSession? =
    pickSteerSession(membership.value.values, chatId)

/** The unfenced session for [chatId] that still has an active phase. A settling session is not live. */
internal fun TurnSessionRegistry.liveSession(chatId: ChatId): TurnSession? =
    steerCandidates(membership.value.values, chatId).firstOrNull { session -> session.isSteerable(chatId) }

/** Pending verbatim for [chatId]. Emits again when the registered session changes. */
@OptIn(ExperimentalCoroutinesApi::class)
fun TurnSessionRegistry.observePendingText(chatId: ChatId): Flow<String?> =
    membership.flatMapLatest { snapshot ->
        pickSteerSession(snapshot.values, chatId)?.observePendingSteer() ?: flowOf(null)
    }

private fun pickSteerSession(
    sessions: Collection<TurnSession>,
    chatId: ChatId,
): TurnSession? = steerCandidates(sessions, chatId).firstOrNull()

private fun steerCandidates(
    sessions: Collection<TurnSession>,
    chatId: ChatId,
): List<TurnSession> =
    sessions
        .filter { session -> session.key.chatId == chatId && !session.fenced }
        .sortedWith(
            compareBy<TurnSession> { session -> session.observePendingSteer().value == null }
                .thenBy { session -> session.key.assistantMessageId.value },
        )

private fun TurnSession.isSteerable(chatId: ChatId): Boolean {
    if (key.chatId != chatId || fenced) return false
    return phasesSnapshot().values.any { phase -> phase is TurnPhase.Active }
}
