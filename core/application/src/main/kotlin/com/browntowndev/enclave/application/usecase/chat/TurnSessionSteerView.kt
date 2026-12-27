package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.chat.SteerRowText
import com.browntowndev.enclave.domain.model.chat.TurnPhase
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.sync.Mutex

/**
 * Narrow steer-facing view over [TurnSession] state (ENC-1223). The steer API
 * lives in extensions outside the class, so it reaches session state only
 * through this view instead of internal members on the session itself. The
 * session builds the view from its own state; no constructor parameter grows.
 * Failed turn-end degrades are recorded here as typed diagnostics.
 */
internal class TurnSessionSteerView(
    val mutex: Mutex,
    val steering: TurnSteering,
    private val phasesByMessage: ConcurrentHashMap<MessageId, TurnPhase>,
    private val projector: TurnMessageProjector,
    private val fencedProvider: () -> Boolean,
) {
    private val handoffFailures = mutableListOf<SteerHandoffFailure>()
    private val handoffFailuresLock = Any()

    val isFenced: Boolean
        get() = fencedProvider()

    fun hasActivePhase(): Boolean = phasesByMessage.values.any { phase -> phase is TurnPhase.Active }

    /** Next transcript ordinal for a consumed steer on [assistantMessageId]. Caller holds the session mutex. */
    fun nextSteerOrdinal(assistantMessageId: MessageId): Int {
        val prefix =
            projector
                .projectAll()
                .messages[assistantMessageId]
                ?.transcriptSegments
                .orEmpty()
        return (prefix.maxOfOrNull { segment -> segment.ordinal } ?: SteerRowText.UNPLACED_ORDINAL) + 1
    }

    /** Commits one consumed steer into the transcript. Caller holds the session mutex. */
    fun appendUserSteer(
        assistantMessageId: MessageId,
        verbatim: String,
    ) = projector.appendUserSteer(assistantMessageId, verbatim)

    /** Records one failed turn-end degrade. The settle already committed; the row stays pending for a retry. */
    fun recordHandoffFailure(failure: SteerHandoffFailure) {
        synchronized(handoffFailuresLock) { handoffFailures += failure }
    }

    fun handoffFailures(): List<SteerHandoffFailure> =
        synchronized(handoffFailuresLock) { handoffFailures.toList() }
}

/** Every failed turn-end degrade, in order. The settle committed each time; the row stayed pending for a retry. */
fun TurnSession.steerHandoffFailures(): List<SteerHandoffFailure> = steerView.handoffFailures()
