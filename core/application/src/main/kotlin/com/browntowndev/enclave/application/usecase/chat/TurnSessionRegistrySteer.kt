package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

/** The steer-picked session for [chatId] from the published membership snapshot. */
internal fun TurnSessionRegistry.steerSessionFor(chatId: ChatId): TurnSession? =
    pickSteerSession(membership.value.values, chatId)

/** The unfenced session for [chatId] that still has an active phase. A settling session is not live. */
internal fun TurnSessionRegistry.liveSession(chatId: ChatId): TurnSession? =
    steerCandidates(membership.value.values, chatId).firstOrNull { session -> session.isSteerable(chatId) }

/** Pending verbatim for [chatId]: the lowest-id session holding a pending steer. Re-picks when any candidate changes. */
@OptIn(ExperimentalCoroutinesApi::class)
fun TurnSessionRegistry.observePendingText(chatId: ChatId): Flow<String?> =
    membership.flatMapLatest { snapshot ->
        val candidates =
            unfencedSessions(snapshot.values, chatId).sortedBy { session -> session.key.assistantMessageId.value }
        if (candidates.isEmpty()) {
            flowOf(null)
        } else {
            combine(candidates.map { session -> session.observePendingSteer() }) { texts ->
                texts.firstOrNull { text -> text != null }
            }
        }
    }

/** Degraded handoffs stashed when a settled session for [chatId] was removed, in settle order. */
fun TurnSessionRegistry.pendingDegradedHandoffs(chatId: ChatId): List<DegradedSteerHandoff> =
    settledDegradedHandoffs[chatId]?.toList().orEmpty()

/** Clears one stashed handoff after its follow-up turn starts. False when absent. */
fun TurnSessionRegistry.acknowledgeDegradedHandoff(
    chatId: ChatId,
    handoffId: SteerId,
): Boolean {
    val stashed = settledDegradedHandoffs[chatId] ?: return false
    val removed = stashed.removeAll { handoff -> handoff.id == handoffId }
    if (stashed.isEmpty()) {
        settledDegradedHandoffs.remove(chatId, stashed)
    }
    return removed
}

private fun pickSteerSession(
    sessions: Collection<TurnSession>,
    chatId: ChatId,
): TurnSession? = steerCandidates(sessions, chatId).firstOrNull()

private fun unfencedSessions(
    sessions: Collection<TurnSession>,
    chatId: ChatId,
): List<TurnSession> = sessions.filter { session -> session.key.chatId == chatId && !session.fenced }

private fun steerCandidates(
    sessions: Collection<TurnSession>,
    chatId: ChatId,
): List<TurnSession> =
    unfencedSessions(sessions, chatId)
        .sortedWith(
            compareBy<TurnSession> { session -> session.observePendingSteer().value == null }
                .thenBy { session -> session.key.assistantMessageId.value },
        )

private fun TurnSession.isSteerable(chatId: ChatId): Boolean {
    if (key.chatId != chatId || fenced) return false
    return phasesSnapshot().values.any { phase -> phase is TurnPhase.Active }
}
