package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.OffsetDateTime
import java.time.format.DateTimeParseException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Idle auto-stop for bound CAC sessions (ENC-389): a forgotten session must
 * not bill indefinitely, and the daemon has no idle reaper, so Enclave stops
 * any bound session whose daemon-reported last activity is older than the
 * configured threshold (CacConfig.idleStopThresholdMinutes; <= 0 disables)
 * with no process running. Driven by a WorkManager periodic check and by an
 * on-chat-open check (single chat). Stopping records through the lifecycle
 * port, so bindings keep their terminal/tombstone semantics.
 *
 * Safety: unknown state never stops a session. Unreachable-family failures,
 * unparseable or missing activity timestamps, and running processes all
 * keep the binding untouched for the next evaluation; a session the daemon
 * reports gone is recorded stopped through the lifecycle port.
 */
@Singleton
class StopIdleCacSessionsUseCase
    @Inject
    constructor(
        private val lifecyclePort: CacSessionLifecyclePort,
        private val sessionPort: CacSessionPort,
        private val bindingStore: CacChatBindingStorePort,
        private val settingsPort: SettingsPort,
        private val clock: Clock,
    ) {
        /** Evaluates every bound session; returns how many were stopped. */
        suspend operator fun invoke(): Int {
            val thresholdMinutes = idleThresholdMinutes()
            if (thresholdMinutes <= 0) return 0
            var stopped = 0
            for (binding in bindingStore.listAll()) {
                if (evaluate(binding, thresholdMinutes)) stopped++
            }
            return stopped
        }

        /** Evaluates one chat's binding (on-chat-open check); true when stopped. */
        suspend fun checkChat(chatId: String): Boolean {
            val thresholdMinutes = idleThresholdMinutes()
            if (thresholdMinutes <= 0) return false
            val binding = bindingStore.get(chatId) ?: return false
            return evaluate(binding, thresholdMinutes)
        }

        private suspend fun idleThresholdMinutes(): Int =
            settingsPort.settingsFlow
                .first()
                .cacConfig.idleStopThresholdMinutes

        private suspend fun evaluate(
            binding: CacChatBinding,
            thresholdMinutes: Int,
        ): Boolean {
            if (binding.pendingStop || binding.status.isTerminal) return false
            return when (val fetch = fetchState(binding)) {
                StateFetch.Gone -> stopBinding(binding.chatId)
                StateFetch.Unavailable -> false
                is StateFetch.Found ->
                    if (fetch.state.isIdlePastThreshold(thresholdMinutes)) stopBinding(binding.chatId) else false
            }
        }

        private suspend fun fetchState(binding: CacChatBinding): StateFetch =
            try {
                StateFetch.Found(sessionPort.getState(binding.sessionId))
            } catch (error: CancellationException) {
                throw error
            } catch (error: CacRemoteException) {
                when (error) {
                    is CacRemoteException.SessionGone -> StateFetch.Gone
                    else -> StateFetch.Unavailable
                }
            }

        private fun CacSessionState.isIdlePastThreshold(thresholdMinutes: Int): Boolean {
            // A daemon-terminal session is recorded stopped by the caller.
            if (status.isTerminal) return true
            if (hasRunningProcess) return false
            val lastActivityMs = parseIsoToEpochMs(lastActivityAt) ?: return false
            return clock.currentTimeMillis() - lastActivityMs > thresholdMinutes.toLong() * MILLIS_PER_MINUTE
        }

        private suspend fun stopBinding(chatId: String): Boolean =
            try {
                lifecyclePort.stop(chatId)
                true
            } catch (error: CancellationException) {
                throw error
            } catch (error: CacRemoteException) {
                when (error) {
                    is CacRemoteException.SessionGone -> true
                    else -> false
                }
            }

        private sealed interface StateFetch {
            data class Found(
                val state: CacSessionState,
            ) : StateFetch

            data object Gone : StateFetch

            data object Unavailable : StateFetch
        }

        private fun parseIsoToEpochMs(value: String?): Long? {
            if (value.isNullOrBlank()) return null
            return try {
                Instant.parse(value).toEpochMilli()
            } catch (error: DateTimeParseException) {
                try {
                    OffsetDateTime.parse(value).toInstant().toEpochMilli()
                } catch (fallbackError: DateTimeParseException) {
                    null
                }
            }
        }

        private companion object {
            const val MILLIS_PER_MINUTE = 60_000L
        }
    }
