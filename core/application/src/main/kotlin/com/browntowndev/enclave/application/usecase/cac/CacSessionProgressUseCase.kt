package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Outcome of one CAC session progress evaluation (ENC-390). The foreground
 * service renders Ongoing as its persistent notification and posts exactly
 * one completion notification on Completed/Failed; Ended stops polling
 * silently. Outcomes carry display-ready detail strings only (last log
 * line or status label) - never session ids or log/secrets payloads
 * beyond the daemon-reported completion summary/failure error.
 */
sealed interface CacProgressOutcome {
    data class Ongoing(
        val detail: String,
    ) : CacProgressOutcome

    data class Completed(
        val summary: String? = null,
    ) : CacProgressOutcome

    data class Failed(
        val error: String? = null,
    ) : CacProgressOutcome

    data object Ended : CacProgressOutcome
}

/**
 * Polls daemon state for a bound CAC session (ENC-390): the policy half of
 * background progress reporting. There is no push channel in v1, so while
 * a binding is active the caller (foreground service) evaluates on an
 * interval; log tails of the first running process feed the ongoing
 * detail. Unreachable evaluations degrade to Ongoing carrying the last
 * binding-known label - polling never tears down on transport failures.
 * Polling stops on terminal outcomes and when the binding closes
 * (missing, terminal, or tombstoned).
 */
@Singleton
class CacSessionProgressUseCase
    @Inject
    constructor(
        private val bindingStore: CacChatBindingStorePort,
        private val sessionPort: CacSessionPort,
    ) {
        suspend fun checkOnce(chatId: String): CacProgressOutcome {
            val binding = bindingStore.get(chatId) ?: return CacProgressOutcome.Ended
            if (binding.pendingStop || binding.status.isTerminal) return CacProgressOutcome.Ended
            val state =
                try {
                    sessionPort.getState(binding.sessionId)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: CacRemoteException) {
                    return when (error) {
                        is CacRemoteException.SessionGone -> CacProgressOutcome.Ended
                        else -> CacProgressOutcome.Ongoing(detailFor(binding, state = null))
                    }
                }
            return outcomeFor(binding, state)
        }

        /**
         * Evaluates on [intervalMs] until a terminal outcome or Ended,
         * invoking [onOutcome] per evaluation (including the terminal one,
         * exactly once). Cancellation propagates to the caller.
         */
        suspend fun poll(
            chatId: String,
            intervalMs: Long = DEFAULT_POLL_INTERVAL_MS,
            onOutcome: (CacProgressOutcome) -> Unit,
        ) {
            while (true) {
                val outcome = checkOnce(chatId)
                onOutcome(outcome)
                if (outcome !is CacProgressOutcome.Ongoing) return
                delay(intervalMs)
            }
        }

        private suspend fun outcomeFor(
            binding: CacChatBinding,
            state: CacSessionState,
        ): CacProgressOutcome =
            when (state.status) {
                CacSessionStatus.DONE -> CacProgressOutcome.Completed(summary = state.completion?.summary)
                CacSessionStatus.FAILED -> CacProgressOutcome.Failed(error = state.failure?.error)
                CacSessionStatus.STOPPED -> CacProgressOutcome.Ended
                else -> CacProgressOutcome.Ongoing(detailFor(binding, state))
            }

        private suspend fun detailFor(
            binding: CacChatBinding,
            state: CacSessionState?,
        ): String {
            val runningProcess = state?.processes?.firstOrNull { it.isRunning }
            val logTail = runningProcess?.let { process -> lastLogLine(binding.sessionId, process.processId) }
            return logTail ?: statusLabel(state?.status ?: binding.status)
        }

        private suspend fun lastLogLine(
            sessionId: String,
            processId: String,
        ): String? =
            try {
                sessionPort
                    .readProcessLog(sessionId, processId, lines = LOG_TAIL_LINES)
                    .lines()
                    .lastOrNull { it.isNotBlank() }
                    ?.trim()
                    ?.take(MAX_DETAIL_LENGTH)
            } catch (error: CancellationException) {
                throw error
            } catch (error: CacRemoteException) {
                // Log tail is best-effort detail (ENC-390): any daemon failure
                // falls back to the status label in detailFor.
                when (error) {
                    is CacRemoteException.SessionGone -> null
                    else -> null
                }
            }

        private fun statusLabel(status: CacSessionStatus): String =
            when (status) {
                CacSessionStatus.PROVISIONING -> "Starting session"
                CacSessionStatus.WAITING -> "Waiting for you"
                CacSessionStatus.DONE -> "Session complete"
                CacSessionStatus.FAILED -> "Session failed"
                CacSessionStatus.STOPPED -> "Session stopped"
                CacSessionStatus.RUNNING,
                CacSessionStatus.IDLE,
                CacSessionStatus.UNKNOWN,
                -> "Session running"
            }

        private companion object {
            const val DEFAULT_POLL_INTERVAL_MS = 15_000L
            const val LOG_TAIL_LINES = 5
            const val MAX_DETAIL_LENGTH = 120
        }
    }
