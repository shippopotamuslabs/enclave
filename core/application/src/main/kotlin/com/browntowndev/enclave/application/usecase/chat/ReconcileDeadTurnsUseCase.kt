package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.repository.ChatPort
import com.browntowndev.enclave.application.port.repository.SteerHandoffPort
import com.browntowndev.enclave.application.port.repository.TurnSteerPort
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.DegradedSteerHandoff
import com.browntowndev.enclave.domain.model.chat.SteerRow
import com.browntowndev.enclave.domain.model.chat.TurnOutcome
import com.browntowndev.enclave.domain.model.chat.persistedFailureKindCode
import com.browntowndev.enclave.domain.model.chat.persistedMessageState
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
 * Instance state and its lifetime (ENC-1255): [invokeMutex] serializes
 * invokes and lives as long as this use-case instance; it carries no
 * outcome data. [pendingOutcome] holds at most one undrained partial
 * outcome, published when the steer sweep ends by cancellation after
 * some rows already degraded (a successful invoke drains itself, see
 * [invoke]). It is cleared by [drainOutcome], and discarded when the
 * next invoke starts, so one invoke's handoffs can never surface in
 * another invoke's result. Callers read this invoke's outcome from the
 * returned [ReconcileResult], never from shared instance state.
 */
open class ReconcileDeadTurnsUseCase
    @Inject
    constructor(
        private val chatPort: ChatPort,
        private val turnSessionRegistry: TurnSessionRegistry,
        private val steerPort: TurnSteerPort = MemoryTurnSteerPort(),
        private val steerHandoff: SteerHandoffPort = NoopSteerHandoffWriter,
    ) {
        private val invokeMutex = Mutex()

        /** Guarded by [invokeMutex]; see the class KDoc for its lifetime. */
        private var pendingOutcome: ReconcileResult? = null

        /**
         * Drains the pending partial outcome exactly once (ENC-1255).
         *
         * A successful [invoke] returns its result and drains itself, so
         * this returns [ReconcileResult.EMPTY]. Only an invoke that threw
         * after the steer sweep published (cancellation mid-sweep) leaves
         * a partial outcome here: rows degraded before the throw, with
         * no failures recorded for the cancelled row. The first drain
         * returns it and clears it; every later drain returns
         * [ReconcileResult.EMPTY] until a new invoke publishes again.
         */
        suspend fun drainOutcome(): ReconcileResult =
            invokeMutex.withLock {
                val drained = pendingOutcome ?: ReconcileResult.EMPTY
                pendingOutcome = null
                drained
            }

        open suspend operator fun invoke(chatId: ChatId? = null): ReconcileResult =
            invokeMutex.withLock {
                // Cleared up front, under the lock: a failed invoke must
                // never leave a prior invoke's handoffs readable as this
                // invoke's result, an undrained partial outcome from a
                // cancelled invoke is discarded rather than merged, and
                // overlapping invokes never interleave.
                pendingOutcome = null
                val chats = chatId?.let { listOf(it) } ?: chatPort.getAllChats().first().map { it.id }
                val turns = chats.sumOf { reconcileChat(it) }
                val result = degradeOrphanSteers(chatId, reconciledTurns = turns)
                // Drained by this return: the result owns this invoke's
                // handoffs and failures from here on.
                pendingOutcome = null
                result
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
        // aborts the rows after it. Cancellation propagates unchanged. The
        // partial outcome is published in `finally`, so succeeded rows are
        // reported even when a later row fails or the sweep is cancelled
        // midway; a successful invoke drains that publication into its
        // return value, and only a thrown invoke leaves it for
        // [drainOutcome].
        private suspend fun degradeOrphanSteers(
            chatId: ChatId?,
            reconciledTurns: Int,
        ): ReconcileResult {
            val ready = mutableListOf<DegradedSteerHandoff>()
            val failures = mutableListOf<SteerHandoffFailure>()
            var published: ReconcileResult? = null
            try {
                val rows =
                    (steerPort.pending() + steerPort.degraded())
                        .filter { row -> chatId == null || row.chatId == chatId }
                for (row in rows) {
                    recordOrphanDegrade(row, ready, failures)
                }
            } finally {
                // Plain assignment, non-suspending; invoke holds invokeMutex
                // across the sweep, so this publishes one whole outcome.
                published =
                    ReconcileResult(
                        reconciledTurns = reconciledTurns,
                        degradedHandoffs = ready.toList(),
                        steerHandoffFailures = failures.toList(),
                    )
                pendingOutcome = published
            }
            return published
        }

        /** Degrades one row into [ready], or records its failure in [failures]; cancellation propagates. */
        private suspend fun recordOrphanDegrade(
            row: SteerRow,
            ready: MutableList<DegradedSteerHandoff>,
            failures: MutableList<SteerHandoffFailure>,
        ) {
            try {
                val handoff = degradeOrphanRow(row)
                if (handoff != null) ready += handoff
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                failures += SteerHandoffFailure(steerId = row.id, cause = error)
            }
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
