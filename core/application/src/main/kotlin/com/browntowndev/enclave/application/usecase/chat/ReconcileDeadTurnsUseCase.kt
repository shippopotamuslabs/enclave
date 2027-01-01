package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.SteerHandoffPort
import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.SteerPhase
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.persistedFailureCorrelationId
import com.browntowndev.enclave.domain.model.chat.persistedFailureKindCode
import com.browntowndev.enclave.domain.model.chat.persistedMessageState
import java.util.concurrent.atomic.AtomicReference
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Typed outcome of one [ReconcileDeadTurnsUseCase.invoke] (ENC-1255).
 *
 * The counts stay separated on purpose: [reconciledTurns] counts dead
 * assistant rows persisted terminal, [degradedHandoffs] lists the steers
 * degraded by this invoke (each ready to send), and
 * [steerHandoffFailures] lists the rows whose degrade failed, in row
 * order; each failed row stays resumable. [totalReconciled] is the old
 * lumped Int for callers that only need "did anything happen".
 *
 * Lifetime: the returned instance owns its lists for this invoke. The
 * use case keeps no copy after a successful invoke returns, so a later
 * invoke can never leak these handoffs into its own result.
 */
data class ReconcileResult(
    val reconciledTurns: Int,
    val degradedHandoffs: List<DegradedSteerHandoff>,
    val steerHandoffFailures: List<SteerHandoffFailure>,
) {
    /** Steers degraded by this invoke; equals [degradedHandoffs] size. */
    val degradedSteerCount: Int
        get() = degradedHandoffs.size

    /** Rows whose degrade failed in this invoke; equals [steerHandoffFailures] size. */
    val steerHandoffFailureCount: Int
        get() = steerHandoffFailures.size

    /** Turns plus degraded steers; failures are excluded, they reconciled nothing. */
    val totalReconciled: Int
        get() = reconciledTurns + degradedHandoffs.size

    companion object {
        /** The empty outcome [ReconcileDeadTurnsUseCase.drainOutcome] returns when nothing is pending. */
        val EMPTY: ReconcileResult =
            ReconcileResult(
                reconciledTurns = 0,
                degradedHandoffs = emptyList(),
                steerHandoffFailures = emptyList(),
            )
    }
}

/**
 * Persists terminal state for dead turns (ENC-1194 slice E, durable
 * outcomes slice G).
 *
 * A non-terminal assistant row with no live session in the registry is
 * dead: registry emptiness is the only decidable fact, with no
 * staleness heuristics. A dead turn is an interrupted turn, so it
 * persists through the slice-G terminal mapping for
 * [TurnOutcome.Interrupted]: FAILED with the interrupted failure-kind
 * code, never COMPLETE — a dead turn must not read back as success.
 * Its content is kept. A row whose session is live is never touched,
 * and durable terminal rows (COMPLETE/FAILED/CANCELLED) are untouched.
 *
 * Runs at app start ([chatId] null reconciles every chat) and on chat
 * open ([chatId] set reconciles that chat).
 *
 * Delivery (ENC-1265): a successful invoke also stashes its deliverable
 * handoffs in the [TurnSessionRegistry] stash the live settle path uses,
 * so the chat-open reader can start the follow-up turn through the same
 * freshness-checked preparation ([SteerComposerUseCase.prepareDegradedFollowUp]).
 * Stashed are the handoffs degraded by this invoke plus recovered
 * candidates: stored DEGRADED rows in scope with no live owner whose
 * plain message already exists (a crash after the save, or after an
 * app-start stash was lost with the process). Recovered candidates are
 * never counted in the returned [ReconcileResult] degraded count, but a
 * failed recovery records a [SteerHandoffFailure] beside the sweep
 * failures. Freshness decides Ready versus Stale, so an already-sent row
 * never resends. A throw escaping the sweep stashes nothing; the next
 * invoke recovers those rows from their persisted plain messages.
 *
 * Instance state and its lifetime (ENC-1255): [invokeMutex] serializes
 * invokes and lives as long as this use-case instance; it carries no
 * outcome data. [pendingOutcome] holds at most one undrained partial
 * outcome. A successful [invoke] returns its [ReconcileResult] directly
 * and publishes nothing. A partial is published only when a throw
 * escapes the steer sweep (cancellation included): the rows degraded
 * and failures recorded before the throw, plus the turns reconciled so
 * far. A throw before the sweep ([ChatPort.getAllChats] or the turn
 * pass) publishes nothing, even if some turns were already reconciled.
 * The outer handlers drain the partial once on their failure paths
 * ([drainOutcome]); an undrained partial is discarded when the next
 * invoke starts, so one invoke's handoffs can never surface in another
 * invoke's result. Callers read a successful invoke's outcome from its
 * returned [ReconcileResult], never from shared instance state.
 */
open class ReconcileDeadTurnsUseCase
    @Inject
    constructor(
        private val chatPort: ChatPort,
        private val turnSessionRegistry: TurnSessionRegistry,
        private val steerPort: TurnSteerPort,
        private val steerHandoff: SteerHandoffPort,
    ) {
        private val invokeMutex = Mutex()

        /** Atomic so [drainOutcome] needs no lock and no suspension; see the class KDoc for its lifetime. */
        private val pendingOutcome = AtomicReference<ReconcileResult?>(null)

        /**
         * Drains the pending partial outcome exactly once (ENC-1255).
         *
         * Non-suspending by design: it runs from a cancelled coroutine
         * catching the [CancellationException] that ended the sweep,
         * where any suspension would rethrow cancellation instead of
         * draining. A successful [invoke] publishes nothing and returns
         * its result directly, so this returns [ReconcileResult.EMPTY].
         * Only a throw escaping the steer sweep publishes here: the rows
         * degraded before the throw, with no failure recorded for the
         * row that threw. The first drain returns the partial and clears
         * it atomically; every later drain returns
         * [ReconcileResult.EMPTY] until a new invoke publishes again.
         */
        fun drainOutcome(): ReconcileResult = pendingOutcome.getAndSet(null) ?: ReconcileResult.EMPTY

        open suspend operator fun invoke(chatId: ChatId? = null): ReconcileResult =
            invokeMutex.withLock {
                // Discarded up front, under the lock: an undrained partial
                // outcome from a thrown invoke is dropped rather than
                // merged into this invoke, and overlapping invokes never
                // interleave. A successful sweep publishes nothing; its
                // result is returned directly below.
                pendingOutcome.getAndSet(null)
                val chats = chatId?.let { listOf(it) } ?: chatPort.getAllChats().first().map { it.id }
                val turns = chats.sumOf { reconcileChat(it) }
                degradeOrphanSteers(chatId, reconciledTurns = turns)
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
                        chatPort.updateMessageState(
                            messageId = message.id,
                            messageState = TurnOutcome.Interrupted.persistedMessageState(),
                            failureKind = TurnOutcome.Interrupted.persistedFailureKindCode(),
                            failureCorrelationId = TurnOutcome.Interrupted.persistedFailureCorrelationId(),
                        )
                        // A session can still register (or a council seat
                        // phase be created) between the recheck and the
                        // write. If one now owns the row, restore the
                        // captured pre-write state and do not count it.
                        if (turnSessionRegistry.hasLiveSessionForMessage(chatId, message.id)) {
                            chatPort.updateMessageState(
                                messageId = message.id,
                                messageState = message.messageState,
                                failureKind = message.failureKind,
                                failureCorrelationId = message.failureCorrelationId,
                            )
                        } else {
                            reconciled++
                        }
                    }
                }
            return reconciled
        }

        // Pending rows degrade for the first time here. Degraded rows are
        // claims whose plain save never landed (a crash between claim and
        // save, or a failed save); presenting them resumes the save, and the
        // degrade path hands off nothing when the plain message already
        // exists (ENC-1223). The live-session guard applies to both.
        //
        // ENC-1253: rows degrade one at a time, mirroring the turn-end path
        // (TurnSessionSteer). One row's failure leaves that row resumable,
        // records its cause in the result's steerHandoffFailures, and never
        // aborts the rows after it. Cancellation propagates unchanged.
        //
        // Publication (ENC-1255 F2): the result is built once, after the
        // loop, and returned directly on success — nothing is published.
        // Only a throw escaping the sweep (cancellation included) hits the
        // catch: the rows degraded and failures recorded before the throw
        // are published as one partial outcome for [drainOutcome], then
        // the original throw propagates unchanged.
        private suspend fun degradeOrphanSteers(
            chatId: ChatId?,
            reconciledTurns: Int,
        ): ReconcileResult {
            val ready = mutableListOf<Pair<SteerRow, DegradedSteerHandoff>>()
            val failures = mutableListOf<SteerHandoffFailure>()
            fun publishPartial() {
                pendingOutcome.set(
                    ReconcileResult(
                        reconciledTurns = reconciledTurns,
                        degradedHandoffs = ready.map { pair -> pair.second },
                        steerHandoffFailures = failures.toList(),
                    ),
                )
            }
            val sweepRows =
                try {
                    val rows =
                        (steerPort.pending() + steerPort.degraded())
                            .filter { row -> chatId == null || row.chatId == chatId }
                    for (row in rows) {
                        recordOrphanDegrade(row, ready, failures)
                    }
                    rows
                } catch (error: CancellationException) {
                    publishPartial()
                    throw error
                } catch (error: Throwable) {
                    publishPartial()
                    throw error
                }
            // ENC-1265: stash fresh plus recovered candidates in one pass,
            // grouped by chat, for the chat-open reader. Recovered successes
            // never feed the counts; recovery failures record beside the
            // sweep failures. Cancellation during recovery propagates.
            val recovered = mutableListOf<Pair<SteerRow, DegradedSteerHandoff>>()
            val excludedIds =
                ready.map { pair -> pair.first.id }.toSet() +
                    failures.mapNotNull { failure -> failure.steerId }.toSet()
            sweepRows
                .filter { row -> row.phase == SteerPhase.DEGRADED_TO_NEXT_TURN && row.id !in excludedIds }
                .forEach { row -> recordRecovery(row, recovered, failures) }
            stashHandoffs(ready + recovered)
            return ReconcileResult(
                reconciledTurns = reconciledTurns,
                degradedHandoffs = ready.map { pair -> pair.second },
                steerHandoffFailures = failures.toList(),
            )
        }

        /** Degrades one row into [ready], or records its failure in [failures]; cancellation propagates. */
        private suspend fun recordOrphanDegrade(
            row: SteerRow,
            ready: MutableList<Pair<SteerRow, DegradedSteerHandoff>>,
            failures: MutableList<SteerHandoffFailure>,
        ) {
            try {
                val handoff = degradeOrphanRow(row)
                if (handoff != null) ready += row to handoff
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failures += SteerHandoffFailure(steerId = row.id, cause = error)
            }
        }

        /** Stashes [pairs] in the registry, grouped by row chat (ENC-1265). */
        private fun stashHandoffs(pairs: List<Pair<SteerRow, DegradedSteerHandoff>>) {
            pairs.groupBy({ pair -> pair.first.chatId }, { pair -> pair.second })
                .forEach { (rowChatId, handoffs) ->
                    turnSessionRegistry.stashDegradedHandoffs(rowChatId, handoffs)
                }
        }

        /**
         * Recovers one already-saved DEGRADED row into [recovered], or records
         * its failure in [failures] (ENC-1265). Cancellation propagates.
         */
        private suspend fun recordRecovery(
            row: SteerRow,
            recovered: MutableList<Pair<SteerRow, DegradedSteerHandoff>>,
            failures: MutableList<SteerHandoffFailure>,
        ) {
            try {
                recoveredHandoffOrNull(row)?.let { recovered += row to it }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failures += SteerHandoffFailure(steerId = row.id, cause = error)
            }
        }

        /** The recovered handoff for [row], or null when a live session owns it or no plain message exists. */
        private suspend fun recoveredHandoffOrNull(row: SteerRow): DegradedSteerHandoff? =
            if (turnSessionRegistry.hasLiveSessionForMessage(row.chatId, row.assistantMessageId)) {
                null
            } else if (!steerHandoff.plainMessageExists(row.id)) {
                null
            } else {
                row.toDegradedHandoff()
            }

        /** Degrades [row] unless a live session owns it; a live row yields no handoff. */
        private suspend fun degradeOrphanRow(row: SteerRow): DegradedSteerHandoff? {
            if (turnSessionRegistry.hasLiveSessionForMessage(row.chatId, row.assistantMessageId)) return null
            return degradeStoredSteer(
                steerPort = steerPort,
                handoff = steerHandoff,
                row = row,
            )
        }
    }
