package com.browntowndev.enclave.core.infrastructure.data.cac

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.repository.SettingsPort
import com.browntowndev.enclave.core.infrastructure.data.local.CacChatBindingDao
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacReattachOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/** Outcome of one deferred-stop attempt by CacSessionStopWorker. */
internal enum class CacPendingStopOutcome {
    /** Binding cleared (stopped, already gone, or nothing pending). */
    Cleared,

    /** Daemon unreachable this attempt; retry with backoff. */
    Retry,

    /** Configured daemon no longer matches the binding; leave the tombstone in place without retrying. */
    Mismatch,
}

/**
 * CacSessionLifecyclePort implementation (ENC-388).
 *
 * A binding row is persisted the moment the daemon creates a session and
 * refreshed from every folded state the manager observes, so it survives
 * process death and reattach is a single session.get_state call. Stops that
 * cannot be delivered (daemon unreachable at chat-delete or terminal
 * marking) leave a tombstone row and enqueue CacSessionStopWorker to
 * finish the job. Bindings are pinned to the normalized daemon URL at
 * creation: a changed config is reported as a mismatch and never silently
 * reattached against another daemon.
 */
@Singleton
@Suppress("TooManyFunctions")
class CacSessionLifecycleManager
    @Inject
    constructor(
        private val cacSessionPort: CacSessionPort,
        private val bindingDao: CacChatBindingDao,
        private val settingsPort: SettingsPort,
        private val pendingStopScheduler: CacPendingStopScheduler,
        private val loggingPort: LoggingPort,
    ) : CacSessionLifecyclePort {
        private var pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS
        private var pollTimeoutMs: Long = DEFAULT_POLL_TIMEOUT_MS
        private var nowMillis: () -> Long = { System.currentTimeMillis() }

        /** Test seam: overrides the provisioning poll cadence and clock. */
        internal constructor(
            cacSessionPort: CacSessionPort,
            bindingDao: CacChatBindingDao,
            settingsPort: SettingsPort,
            pendingStopScheduler: CacPendingStopScheduler,
            loggingPort: LoggingPort,
            pollIntervalMs: Long,
            pollTimeoutMs: Long,
            nowMillis: () -> Long,
        ) : this(cacSessionPort, bindingDao, settingsPort, pendingStopScheduler, loggingPort) {
            this.pollIntervalMs = pollIntervalMs
            this.pollTimeoutMs = pollTimeoutMs
            this.nowMillis = nowMillis
        }

        override suspend fun createAndBind(
            chatId: String,
            environment: String?,
            project: String?,
        ): CacChatBinding {
            val daemonUrl = currentDaemonUrlOrThrow()
            val created = cacSessionPort.createSession(environment, project)
            val now = nowMillis()
            val binding =
                CacChatBinding(
                    chatId = chatId,
                    sessionId = created.sessionId,
                    daemonUrl = daemonUrl,
                    environment = created.environment,
                    project = created.project,
                    status = created.status,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                )
            bindingDao.upsert(binding.toEntity())
            return pollProvisioning(binding)
        }

        override suspend fun reattach(chatId: String): CacReattachOutcome {
            val entity = bindingDao.getByChatId(chatId) ?: return CacReattachOutcome.NoBinding
            val binding = entity.toDomain()
            if (currentDaemonUrlOrNull() != binding.daemonUrl) {
                return CacReattachOutcome.DaemonMismatch(binding)
            }
            if (entity.pendingStop) return CacReattachOutcome.Ended(binding, null)
            val state = fetchStateOrNull(binding) ?: return CacReattachOutcome.Ended(binding.stopped(nowMillis()), null)
            val refreshed = binding.refreshedFrom(state)
            bindingDao.upsert(refreshed.toEntity())
            return outcomeFor(refreshed, state)
        }

        override suspend fun completeAndStop(
            chatId: String,
            summary: String?,
        ) {
            terminate(chatId, CacSessionStatus.DONE) { sessionId -> cacSessionPort.complete(sessionId, summary) }
        }

        override suspend fun failAndStop(
            chatId: String,
            error: String?,
        ) {
            terminate(chatId, CacSessionStatus.FAILED) { sessionId -> cacSessionPort.fail(sessionId, error) }
        }

        override suspend fun stop(chatId: String) {
            val entity = bindingDao.getByChatId(chatId) ?: return
            val binding = entity.toDomain()
            if (currentDaemonUrlOrNull() != binding.daemonUrl) {
                tombstone(binding)
                return
            }
            stopAndRecord(binding)
        }

        override suspend fun onChatDeleted(chatId: String) {
            val entity = bindingDao.getByChatId(chatId) ?: return
            val binding = entity.toDomain()
            try {
                if (currentDaemonUrlOrNull() != binding.daemonUrl) {
                    tombstone(binding)
                    return
                }
                cacSessionPort.stop(binding.sessionId)
                bindingDao.deleteByChatId(chatId)
            } catch (error: CacRemoteException.SessionGone) {
                loggingPort.debug(
                    TAG,
                    "CAC session already gone at chat delete for chat $chatId (${error.javaClass.simpleName}); binding removed",
                )
                bindingDao.deleteByChatId(chatId)
            } catch (error: CacRemoteException) {
                loggingPort.warning(
                    TAG,
                    "Could not stop CAC session for deleted chat $chatId (${error.javaClass.simpleName}); tombstone queued",
                )
                tombstone(binding)
            }
        }

        override suspend fun stopAllBoundSessions() {
            val now = nowMillis()
            bindingDao.getAll().forEach { entity ->
                bindingDao.markPendingStop(entity.chatId, requestedAt = now, updatedAt = now)
                pendingStopScheduler.enqueue(entity.chatId)
            }
        }

        override fun observeBinding(chatId: String): Flow<CacChatBinding?> = bindingDao.observeByChatId(chatId).map { it?.toDomain() }

        /** Attempts one tombstoned stop; called by CacSessionStopWorker. */
        internal suspend fun processPendingStop(chatId: String): CacPendingStopOutcome {
            val entity = bindingDao.getByChatId(chatId) ?: return CacPendingStopOutcome.Cleared
            if (!entity.pendingStop) return CacPendingStopOutcome.Cleared
            val binding = entity.toDomain()
            if (currentDaemonUrlOrNull() != binding.daemonUrl) return CacPendingStopOutcome.Mismatch
            return try {
                cacSessionPort.stop(binding.sessionId)
                bindingDao.deleteByChatId(chatId)
                CacPendingStopOutcome.Cleared
            } catch (error: CacRemoteException.SessionGone) {
                loggingPort.debug(TAG, "CAC session already gone for chat $chatId (${error.javaClass.simpleName}); tombstone cleared")
                bindingDao.deleteByChatId(chatId)
                CacPendingStopOutcome.Cleared
            } catch (error: CacRemoteException) {
                loggingPort.warning(
                    TAG,
                    "Deferred CAC stop for chat $chatId failed (${error.javaClass.simpleName}); will retry",
                )
                CacPendingStopOutcome.Retry
            }
        }

        private suspend fun terminate(
            chatId: String,
            terminalStatus: CacSessionStatus,
            recordOutcome: suspend (String) -> Unit,
        ) {
            val entity = bindingDao.getByChatId(chatId) ?: return
            val binding = entity.toDomain()
            if (!recordTerminalOutcome(binding, terminalStatus, recordOutcome)) return
            stopAndRecord(binding.copy(status = terminalStatus, updatedAtEpochMs = nowMillis()))
        }

        /**
         * Records done/failed on the daemon and upserts the binding status.
         * Returns false when the session is already gone (binding marked
         * stopped, nothing left to tear down). Other failures tombstone the
         * binding for a later stop and rethrow.
         */
        private suspend fun recordTerminalOutcome(
            binding: CacChatBinding,
            terminalStatus: CacSessionStatus,
            recordOutcome: suspend (String) -> Unit,
        ): Boolean =
            try {
                recordOutcome(binding.sessionId)
                bindingDao.upsert(binding.copy(status = terminalStatus, updatedAtEpochMs = nowMillis()).toEntity())
                true
            } catch (error: CacRemoteException.SessionGone) {
                loggingPort.debug(
                    TAG,
                    "CAC session already gone while recording terminal outcome " +
                        "for chat ${binding.chatId} (${error.javaClass.simpleName})",
                )
                bindingDao.upsert(binding.stopped(nowMillis()).toEntity())
                false
            } catch (error: CacRemoteException) {
                tombstone(binding)
                throw error
            }

        /**
         * Stops the daemon session and records STOPPED. Unreachable-family
         * failures tombstone the binding instead of throwing: the terminal
         * outcome (if any) is already recorded, and the worker finishes the
         * stop later.
         */
        private suspend fun stopAndRecord(binding: CacChatBinding) {
            try {
                cacSessionPort.stop(binding.sessionId)
                bindingDao.upsert(binding.stopped(nowMillis()).toEntity())
            } catch (error: CacRemoteException.SessionGone) {
                loggingPort.debug(TAG, "CAC session already gone at stop for chat ${binding.chatId} (${error.javaClass.simpleName})")
                bindingDao.upsert(binding.stopped(nowMillis()).toEntity())
            } catch (error: CacRemoteException) {
                loggingPort.warning(
                    TAG,
                    "Could not stop CAC session for chat ${binding.chatId} (${error.javaClass.simpleName}); tombstone queued",
                )
                tombstone(binding)
            }
        }

        private suspend fun pollProvisioning(initial: CacChatBinding): CacChatBinding {
            var binding = initial
            var attempts = 0
            val maxPolls = maxPolls()
            while (attempts < maxPolls && binding.status == CacSessionStatus.PROVISIONING) {
                attempts++
                val state = fetchStateOrNull(binding) ?: return binding.stopped(nowMillis())
                binding = binding.refreshedFrom(state)
                bindingDao.upsert(binding.toEntity())
                if (binding.status == CacSessionStatus.PROVISIONING && attempts < maxPolls) {
                    delay(pollIntervalMs)
                }
            }
            return binding
        }

        private fun maxPolls(): Int {
            val polls = pollTimeoutMs / pollIntervalMs
            return if (polls >= 1L) polls.toInt() else 1
        }

        /** Fetches folded state; on SessionGone upserts STOPPED and returns null. Other failures propagate. */
        private suspend fun fetchStateOrNull(binding: CacChatBinding): CacSessionState? =
            try {
                cacSessionPort.getState(binding.sessionId)
            } catch (error: CacRemoteException.SessionGone) {
                loggingPort.debug(
                    TAG,
                    "CAC session ${binding.sessionId} is gone on the daemon " +
                        "(${error.javaClass.simpleName}); binding marked stopped",
                )
                bindingDao.upsert(binding.stopped(nowMillis()).toEntity())
                null
            }

        private suspend fun tombstone(binding: CacChatBinding) {
            val now = nowMillis()
            bindingDao.markPendingStop(binding.chatId, requestedAt = now, updatedAt = now)
            pendingStopScheduler.enqueue(binding.chatId)
        }

        private suspend fun currentDaemonUrlOrThrow(): String {
            val cacConfig = settingsPort.settingsFlow.first().cacConfig
            if (cacConfig.daemonUrl.isBlank()) throw CacRemoteException.NotConfigured
            return normalizeCacMcpUrl(cacConfig.daemonUrl)
        }

        private suspend fun currentDaemonUrlOrNull(): String? {
            val cacConfig = settingsPort.settingsFlow.first().cacConfig
            if (cacConfig.daemonUrl.isBlank()) return null
            return try {
                normalizeCacMcpUrl(cacConfig.daemonUrl)
            } catch (error: CacRemoteException.InvalidUrl) {
                loggingPort.debug(TAG, "Configured CAC daemon URL is invalid (${error.javaClass.simpleName}); treating as mismatch")
                null
            }
        }

        private fun outcomeFor(
            binding: CacChatBinding,
            state: CacSessionState,
        ): CacReattachOutcome =
            when {
                state.status == CacSessionStatus.PROVISIONING -> CacReattachOutcome.Provisioning(binding, state)
                state.status.isTerminal -> CacReattachOutcome.Ended(binding, state)
                else -> CacReattachOutcome.Active(binding, state)
            }

        private fun CacChatBinding.refreshedFrom(state: CacSessionState): CacChatBinding =
            copy(
                status = state.status,
                environment = state.environment?.takeIf { it.isNotBlank() } ?: environment,
                project = state.project?.takeIf { it.isNotBlank() } ?: project,
                updatedAtEpochMs = nowMillis(),
            )

        private fun CacChatBinding.stopped(atEpochMs: Long): CacChatBinding =
            copy(status = CacSessionStatus.STOPPED, updatedAtEpochMs = atEpochMs)

        private companion object {
            const val TAG = "CacSessionLifecycleManager"
            const val DEFAULT_POLL_INTERVAL_MS = 2_000L
            const val DEFAULT_POLL_TIMEOUT_MS = 180_000L
        }
    }
