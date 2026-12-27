package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.ActiveChatTurnKey
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withTimeoutOrNull

/** The steer-picked session for [chatId] from the published membership snapshot. */
internal fun TurnSessionRegistry.steerSessionFor(chatId: ChatId): TurnSession? =
    steerCandidates(membership.value.values, chatId).firstOrNull()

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

/** Bounded wait for the stash window: degrade plus stash land before membership removal. */
internal const val DEGRADED_STASH_WAIT_TIMEOUT_MS: Long = 5_000L

/**
 * Waits until [key] leaves the membership snapshot (the settling session was
 * stashed and removed), bounded by [DEGRADED_STASH_WAIT_TIMEOUT_MS]. Returns
 * immediately when already removed; on timeout returns anyway so a missed
 * stash only delays the follow-up to the next settle.
 */
suspend fun TurnSessionRegistry.awaitRemoved(key: ActiveChatTurnKey) {
    withTimeoutOrNull(DEGRADED_STASH_WAIT_TIMEOUT_MS) {
        membership.first { snapshot -> !snapshot.containsKey(key) }
    }
}

/** Atomically dedup-adds settled [handoffs] for [chatId], in settle order. */
internal fun TurnSessionRegistry.stashDegradedHandoffs(
    chatId: ChatId,
    handoffs: List<DegradedSteerHandoff>,
) {
    if (handoffs.isEmpty()) return
    synchronized(settledDegradedHandoffsLock) {
        val stashed = settledDegradedHandoffs.computeIfAbsent(chatId) { CopyOnWriteArrayList() }
        handoffs.forEach { handoff ->
            if (stashed.none { stashedHandoff -> stashedHandoff.id == handoff.id }) {
                stashed.add(handoff)
            }
        }
    }
}

/** Degraded handoffs stashed when a settled session for [chatId] was removed, in settle order. */
fun TurnSessionRegistry.pendingDegradedHandoffs(chatId: ChatId): List<DegradedSteerHandoff> =
    synchronized(settledDegradedHandoffsLock) { settledDegradedHandoffs[chatId]?.toList().orEmpty() }

/** Clears one stashed handoff after its follow-up turn starts. False when absent. */
fun TurnSessionRegistry.acknowledgeDegradedHandoff(
    chatId: ChatId,
    handoffId: SteerId,
): Boolean =
    synchronized(settledDegradedHandoffsLock) {
        val stashed = settledDegradedHandoffs[chatId] ?: return@synchronized false
        val removed = stashed.removeAll { handoff -> handoff.id == handoffId }
        if (stashed.isEmpty()) {
            settledDegradedHandoffs.remove(chatId, stashed)
        }
        removed
    }

private fun unfencedSessions(
    sessions: Collection<TurnSession>,
    chatId: ChatId,
): List<TurnSession> = sessions.filter { session -> session.key.chatId == chatId && !session.steerView.isFenced }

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
    if (key.chatId != chatId || steerView.isFenced) return false
    return phasesSnapshot().values.any { phase -> phase is TurnPhase.Active }
}
