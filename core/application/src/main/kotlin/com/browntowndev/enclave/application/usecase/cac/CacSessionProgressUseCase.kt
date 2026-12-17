package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Outcome of one CAC session progress evaluation (ENC-390). The foreground
 * service renders Ongoing as its persistent notification and posts exactly
 * one completion notification on Completed/Failed; Ended stops polling
 * silently. Ongoing detail is a status label only: process output is never
 * rendered into the lock-screen-visible notification (ENC-390 review), so
 * outcomes carry no log content beyond the daemon-reported completion
 * summary/failure error.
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
 * interval. Unreachable evaluations degrade to Ongoing carrying the last
 * binding-known label - polling never tears down on transport failures.
 * Polling stops on terminal outcomes and when the binding closes
 * (missing, terminal, or tombstoned).
 *
 * Successful evaluations write the refreshed binding back (ENC-973), so
 * the banner and the tool gate observe daemon progress without a
 * reattach — including a binding still PROVISIONING after the lifecycle
 * service's initial poll window, which is failed honestly once it is
 * provisioning past [PROVISIONING_TIMEOUT_MS].
 */
@Singleton
class CacSessionProgressUseCase
    @Inject
    constructor(
        private val bindingStore: CacChatBindingStorePort,
        private val sessionPort: CacSessionPort,
        private val clock: Clock,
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
                        is CacRemoteException.SessionGone -> {
                            markStoppedIfStillActive(chatId)
                            CacProgressOutcome.Ended
                        }
                        else -> CacProgressOutcome.Ongoing(detailFor(binding, state = null))
                    }
                }
            val now = clock.currentTimeMillis()
            if (isProvisioningTimedOut(binding, state, now)) {
                writeBack(binding) { current ->
                    current.copy(status = CacSessionStatus.FAILED, updatedAtEpochMs = now)
                }
                return CacProgressOutcome.Failed(
                    error = state.failure?.error ?: provisioningTimeoutError(),
                )
            }
            writeBack(binding) { current -> current.refreshedFrom(state, now) }
            return outcomeFor(binding, state)
        }

        /**
         * SessionGone mirrors the lifecycle poll: a still-active binding is
         * recorded STOPPED so the banner and gate stop treating it as live.
         */
        private suspend fun markStoppedIfStillActive(chatId: String) {
            val now = clock.currentTimeMillis()
            writeBack(chatId) { current ->
                current.copy(status = CacSessionStatus.STOPPED, updatedAtEpochMs = now)
            }
        }

        /**
         * Re-reads the store and applies [transform] only when the binding
         * is still writable: present, not tombstoned, and not already
         * terminal — a progress evaluation never resurrects or overwrites
         * a closed binding (ENC-973). The transform receives the re-read
         * binding.
         */
        private suspend fun writeBack(
            binding: CacChatBinding,
            transform: (CacChatBinding) -> CacChatBinding,
        ) {
            writeBack(binding.chatId, transform)
        }

        private suspend fun writeBack(
            chatId: String,
            transform: (CacChatBinding) -> CacChatBinding,
        ) {
            val current = bindingStore.get(chatId) ?: return
            if (current.pendingStop || current.status.isTerminal) return
            bindingStore.upsert(transform(current))
        }

        private fun isProvisioningTimedOut(
            binding: CacChatBinding,
            state: CacSessionState,
            nowEpochMs: Long,
        ): Boolean =
            state.status == CacSessionStatus.PROVISIONING &&
                binding.createdAtEpochMs > 0 &&
                nowEpochMs - binding.createdAtEpochMs > PROVISIONING_TIMEOUT_MS

        private fun provisioningTimeoutError(): String =
            "Coding session did not finish provisioning within 30 minutes " +
                "(PROVISIONING_TIMEOUT_MS=$PROVISIONING_TIMEOUT_MS)"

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

        private fun detailFor(
            binding: CacChatBinding,
            state: CacSessionState?,
        ): String = statusLabel(state?.status ?: binding.status)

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

            /**
             * Honest bound for a binding still PROVISIONING after the
             * lifecycle service's initial poll window: 30 minutes, 10x the
             * old 180s dead-end. Environment setup legitimately takes
             * minutes, so the bound stays generous; past it the binding is
             * failed instead of provisioning forever (ENC-973).
             */
            const val PROVISIONING_TIMEOUT_MS = 1_800_000L
        }
    }
