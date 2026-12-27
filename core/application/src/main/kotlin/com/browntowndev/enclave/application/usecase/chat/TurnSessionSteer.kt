package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.ConsumedSteer
import com.browntowndev.enclave.domain.model.chat.MessageSnapshot
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.SteerId
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.chat.SteerSubmitResult
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.withLock

internal suspend fun TurnSession.handoffAfter(payload: List<MessageSnapshot>): List<MessageSnapshot> {
    handoffPendingSteerOnTurnEnd()
    return payload
}

/** Turn end only. A failed write stays pending and does not block the assistant outcome. */
internal suspend fun TurnSession.handoffPendingSteerOnTurnEnd() {
    if (fenced) return
    try {
        val handoff = hooks.steering.degradeIfPending()
        // Fence recheck before commit (mirrors settleTerminalLocked): a fence
        // that landed during the degrade suspends drops the handoff. The
        // persisted plain message stays for manual send.
        if (handoff != null && fenced) {
            hooks.steering.dropHandoff(handoff.id)
        }
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        // Row stays pending. The assistant settle still commits. DEBT: typed partial, ENC-1223.
    }
}

/** One pending slot. A second submit is rejected and does not replace the first. */
suspend fun TurnSession.submitSteer(text: String): SteerSubmitResult =
    mutex.withLock {
        hooks.steering.submit(
            turnActive = !fenced && phasesByMessage.values.any { it is TurnPhase.Active },
            assistantMessageId = key.assistantMessageId,
            chatId = key.chatId,
            text = text,
        )
    }

/** Retracts [id] only while it is pending and this session is unfenced. Otherwise the phase is unchanged. */
suspend fun TurnSession.retractSteer(id: SteerId): SteerPhase? =
    mutex.withLock {
        if (fenced) null else hooks.steering.retract(id)
    }

/** Retracts the pending steer in one mutex hold. Verbatim only when this call retracts it. */
suspend fun TurnSession.retractPendingSteer(): String? =
    mutex.withLock {
        if (fenced) return null
        val pending = hooks.steering.pendingRow() ?: return null
        val phase = hooks.steering.retract(pending.id)
        pending.verbatim.takeIf { phase == SteerPhase.RETRACTED }
    }

suspend fun TurnSession.pendingSteer(): SteerRow? = mutex.withLock { hooks.steering.pendingRow() }

/** Verbatim while a steer is pending. Null after consume, retract, or degrade. */
fun TurnSession.observePendingSteer(): StateFlow<String?> = hooks.steering.pendingText

/** Consumes the pending steer once. The assistant prefix is not edited. */
suspend fun TurnSession.consumePendingAtBoundary(expectedId: SteerId? = null): ConsumedSteer? =
    mutex.withLock {
        if (fenced) return null
        if (expectedId != null && hooks.steering.pendingRow()?.id != expectedId) return null
        val prefix =
            projector
                .projectAll()
                .messages[key.assistantMessageId]
                ?.transcriptSegments
                .orEmpty()
        val ordinal = (prefix.maxOfOrNull { it.ordinal } ?: SteerRowText.UNPLACED_ORDINAL) + 1
        val consumed = hooks.steering.consumeAtBoundary(ordinal) ?: return null
        // ENC-1210: commit the consumed steer into the transcript in the same
        // mutex hold, at the next ordinal. The append is what makes a second
        // consume compute a higher ordinal (ENC-1254 duplicate-ordinal fix).
        projector.appendUserSteer(key.assistantMessageId, consumed.verbatim)
        consumed
    }

fun TurnSession.consumedSteers(): List<ConsumedSteer> = hooks.steering.consumedSteers()

fun TurnSession.degradedHandoffs(): List<DegradedSteerHandoff> = hooks.steering.degradedHandoffs()

