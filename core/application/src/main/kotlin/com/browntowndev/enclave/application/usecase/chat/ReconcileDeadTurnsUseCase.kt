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
 */
open class ReconcileDeadTurnsUseCase
    @Inject
    constructor(
        private val chatPort: ChatPort,
        private val turnSessionRegistry: TurnSessionRegistry,
        private val steerPort: TurnSteerPort = MemoryTurnSteerPort(),
        private val steerHandoff: SteerHandoffPort = NoopSteerHandoffWriter,
    ) {
        /** Immutable outcome of the latest invoke; published as one snapshot so readers never see a torn pair. */
        private data class ReconcileOutcome(
            val degradedHandoffs: List<DegradedSteerHandoff>,
            val steerHandoffFailures: List<SteerHandoffFailure>,
        )

        private var outcome: ReconcileOutcome =
            ReconcileOutcome(degradedHandoffs = emptyList(), steerHandoffFailures = emptyList())

        private val invokeMutex = Mutex()

        /** Steers degraded by the latest [invoke]. Each one is ready to send. */
        val degradedHandoffs: List<DegradedSteerHandoff>
            get() = outcome.degradedHandoffs

        /** Failed orphan degrades from the latest [invoke], in row order. Each failed row stays resumable. */
        val steerHandoffFailures: List<SteerHandoffFailure>
            get() = outcome.steerHandoffFailures

        open suspend operator fun invoke(chatId: ChatId? = null): Int =
            invokeMutex.withLock {
                // Cleared up front, under the lock: a failed invoke must
                // never leave a prior invoke's handoffs readable as this
                // invoke's result, and overlapping invokes never interleave.
                outcome =
                    ReconcileOutcome(
                        degradedHandoffs = emptyList(),
                        steerHandoffFailures = emptyList(),
                    )
                val chats = chatId?.let { listOf(it) } ?: chatPort.getAllChats().first().map { it.id }
                val turns = chats.sumOf { reconcileChat(it) }
                val steers = degradeOrphanSteers(chatId)
                turns + steers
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
        // records its cause in [steerHandoffFailures], and never aborts the
        // rows after it. Cancellation propagates unchanged. The outcome
        // snapshot is replaced in `finally`, so succeeded rows are reported
        // in this invoke even when a later row fails or the sweep is
        // cancelled midway.
        private suspend fun degradeOrphanSteers(chatId: ChatId?): Int {
            val ready = mutableListOf<DegradedSteerHandoff>()
            val failures = mutableListOf<SteerHandoffFailure>()
            try {
                val rows =
                    (steerPort.pending() + steerPort.degraded())
                        .filter { row -> chatId == null || row.chatId == chatId }
                for (row in rows) {
                    recordOrphanDegrade(row, ready, failures)
                }
            } finally {
                // Plain assignment, non-suspending; invoke holds invokeMutex
                // across the sweep, so this publishes one whole snapshot.
                outcome =
                    ReconcileOutcome(
                        degradedHandoffs = ready.toList(),
                        steerHandoffFailures = failures.toList(),
                    )
            }
            return ready.size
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
