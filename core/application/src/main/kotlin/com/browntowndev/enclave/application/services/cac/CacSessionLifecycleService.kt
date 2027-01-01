package com.browntowndev.enclave.application.services.cac

import com.browntowndev.enclave.application.port.cac.CacArtifactIngestSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacEffectiveEndpointPort
import com.browntowndev.enclave.application.port.cac.CacPendingStopSchedulerPort
import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.application.port.repository.MessagePort
import com.browntowndev.enclave.application.usecase.cac.IngestCacSessionArtifactsUseCase
import com.browntowndev.enclave.application.usecase.library.BuildLivingDocumentEditContextUseCase
import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.chat.MessageId
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacPendingStopOutcome
import com.browntowndev.enclave.domain.model.cac.CacReattachOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.cac.LivingDocumentContract
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.util.Clock
import com.browntowndev.enclave.domain.util.SystemClock
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * CacSessionLifecyclePort implementation (ENC-388).
 *
 * Pure orchestration over outbound ports: a binding is persisted the moment
 * the daemon creates a session and refreshed from every folded state the
 * service observes, so it survives process death and reattach is a single
 * session.get_state call. Stops that cannot be delivered (daemon
 * unreachable at chat-delete or terminal marking) leave a tombstone binding
 * and enqueue a deferred stop. Bindings are pinned to the effective
 * endpoint URL at creation — the ENC-1030 gateway URL, or a debug-build
 * daemon override, resolved through [CacEffectiveEndpointPort]. A
 * binding pinned to a previous endpoint (including a legacy stored
 * daemon URL) is cleared locally and never reattached against the new
 * host.
 *
 * [createAndBind] polls provisioning only for an initial synchronous
 * window. When that window expires the binding stays PROVISIONING — it is
 * not a dead end: continuation is owned by background progress polling
 * (CacSessionProgressUseCase, started by the chat coordinator for the
 * active chat) and by the coding_session_status tool's write-back
 * (CacCodingToolExecutor), both of which refresh the stored binding from
 * live daemon state through this service's guarded write-back
 * ([refreshBindingFromDaemonState]), the single write-back owner
 * (ENC-973).
 */
/** Artifact-pull collaborators for session termination (ENC-1091). */
data class CacSessionArtifactPull
    @Inject
    constructor(
        val scheduler: CacArtifactIngestSchedulerPort,
        val ingestArtifacts: IngestCacSessionArtifactsUseCase,
        val messagePort: MessagePort,
    )

@Singleton
// ENC-1432 (TooManyFunctions): cohesive lifecycle surface: bind/poll/teardown callers reach through this one service
@Suppress("TooManyFunctions")
class CacSessionLifecycleService
    @Inject
    constructor(
        private val cacSessionPort: CacSessionPort,
        private val bindingStore: CacChatBindingStorePort,
        private val effectiveEndpointPort: CacEffectiveEndpointPort,
        private val pendingStopScheduler: CacPendingStopSchedulerPort,
        private val artifactPull: CacSessionArtifactPull,
        private val buildLivingDocumentEditContext: BuildLivingDocumentEditContextUseCase,
        private val clock: Clock,
    ) : CacSessionLifecyclePort {
        private val contractWriter = LivingContractWriter(cacSessionPort)

        /**
         * Edit contexts captured at [createAndBind] (ENC-1469), keyed by chat,
         * so contract heal points after async provisioning carry the replaces
         * section instead of writing a plain contract. Process-local: after
         * process death the heal re-resolves the context for the chat (see
         * [contractContextFor]).
         */
        private val pendingEditContexts = ConcurrentHashMap<String, LivingDocumentEditContext>()
        private val artifactPuller = CacSessionArtifactPuller(artifactPull)
        private var pollIntervalMs: Long = DEFAULT_POLL_INTERVAL_MS
        private var pollTimeoutMs: Long = DEFAULT_POLL_TIMEOUT_MS
        private var nowMillis: () -> Long = { clock.currentTimeMillis() }

        /** Test seam: overrides the provisioning poll cadence and clock. */
        // ENC-1432 (LongParameterList): test-seam constructor mirrors the Hilt constructor ports by name
        @Suppress("LongParameterList")
        internal constructor(
            cacSessionPort: CacSessionPort,
            bindingStore: CacChatBindingStorePort,
            effectiveEndpointPort: CacEffectiveEndpointPort,
            pendingStopScheduler: CacPendingStopSchedulerPort,
            artifactPull: CacSessionArtifactPull,
            buildLivingDocumentEditContext: BuildLivingDocumentEditContextUseCase,
            pollIntervalMs: Long,
            pollTimeoutMs: Long,
            nowMillis: () -> Long,
        ) : this(
            cacSessionPort,
            bindingStore,
            effectiveEndpointPort,
            pendingStopScheduler,
            artifactPull,
            buildLivingDocumentEditContext,
            SystemClock(),
        ) {
            this.pollIntervalMs = pollIntervalMs
            this.pollTimeoutMs = pollTimeoutMs
            this.nowMillis = nowMillis
        }

        override suspend fun createAndBind(
            chatId: String,
            environment: String?,
            project: String?,
            livingDocumentContext: LivingDocumentEditContext?,
        ): CacChatBinding {
            val daemonUrl = currentEndpointUrlOrThrow()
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
                    workdir = created.workdir,
                )
            bindingStore.upsert(binding)
            // ENC-1469: remember the edit context so a heal after the poll
            // window expires (still PROVISIONING here) writes the replaces
            // section; a fresh bind without one must not inherit a stale one.
            if (livingDocumentContext != null) {
                pendingEditContexts[chatId] = livingDocumentContext
            } else {
                pendingEditContexts.remove(chatId)
            }
            val ready = pollProvisioning(binding)
            if (ready.status == CacSessionStatus.RUNNING && !ready.pendingStop) {
                contractWriter.write(ready.sessionId, livingDocumentContext)
            }
            return ready
        }


        override suspend fun reattach(chatId: String): CacReattachOutcome {
            val binding = bindingStore.get(chatId) ?: return CacReattachOutcome.NoBinding
            if (currentEndpointUrlOrNull() != binding.daemonUrl) {
                bindingStore.delete(chatId)
                return CacReattachOutcome.NoBinding
            }
            if (binding.pendingStop) return CacReattachOutcome.Ended(binding, null)
            val state = fetchState(binding).getOrNull()
            if (state == null) {
                val stopped = binding.stopped(nowMillis())
                bindingStore.upsert(stopped)
                return CacReattachOutcome.Ended(stopped, null)
            }
            val refreshed = binding.refreshedFrom(state, nowMillis())
            bindingStore.upsert(refreshed)
            if (refreshed.status.isTerminal) {
                pullSessionArtifacts(refreshed, chatId)
            } else if (refreshed.status == CacSessionStatus.RUNNING && !refreshed.pendingStop) {
                // Heal a contract write missed at bind time (ENC-1094), with
                // the edit context (ENC-1469) instead of a plain contract.
                contractWriter.write(refreshed.sessionId, contractContextFor(chatId))
            }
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
            val binding = bindingStore.get(chatId) ?: return
            if (currentEndpointUrlOrNull() != binding.daemonUrl) {
                bindingStore.delete(chatId)
                return
            }
            stopAndRecord(binding)
        }

        override suspend fun onChatDeleted(chatId: String) {
            pendingEditContexts.remove(chatId)
            val binding = bindingStore.get(chatId) ?: return
            try {
                if (currentEndpointUrlOrNull() != binding.daemonUrl) {
                    bindingStore.delete(chatId)
                    return
                }
                cacSessionPort.stop(binding.sessionId)
                bindingStore.delete(chatId)
            } catch (error: CacRemoteException) {
                when (error) {
                    is CacRemoteException.SessionGone -> bindingStore.delete(chatId)
                    else -> tombstone(binding)
                }
            }
        }

        override suspend fun stopAllBoundSessions() {
            val now = nowMillis()
            bindingStore.listAll().forEach { binding ->
                bindingStore.markPendingStop(binding.chatId, requestedAtEpochMs = now)
                pendingStopScheduler.enqueue(binding.chatId)
            }
        }

        override fun observeBinding(chatId: String): Flow<CacChatBinding?> = bindingStore.observe(chatId)

        override suspend fun refreshBindingFromDaemonState(
            chatId: String,
            state: CacSessionState,
        ): CacChatBinding? {
            val before = bindingStore.get(chatId)
            val updated = updateBindingIfWritable(chatId) { current -> current.refreshedFrom(state, nowMillis()) }
            if (before?.status != CacSessionStatus.RUNNING &&
                updated?.status == CacSessionStatus.RUNNING &&
                !updated.pendingStop
            ) {
                // Provisioning just completed: deliver the contract now
                // (ENC-1094), with the edit context (ENC-1469).
                contractWriter.write(updated.sessionId, contractContextFor(chatId))
            }
            return updated
        }

        override suspend fun recordBindingStatusIfWritable(
            chatId: String,
            status: CacSessionStatus,
        ): CacChatBinding? =
            updateBindingIfWritable(chatId) { current -> current.copy(status = status, updatedAtEpochMs = nowMillis()) }

        /**
         * Edit context for a contract heal (ENC-1469): the context captured
         * at bind time when this process created the session, otherwise
         * re-resolved for the chat from its attached Library document.
         * Best-effort like the gate's resolution: a failure falls back to
         * the plain contract rather than failing the refresh/reattach.
         * Cancellation always propagates.
         */
        private suspend fun contractContextFor(chatId: String): LivingDocumentEditContext? {
            pendingEditContexts[chatId]?.let { return it }
            return try {
                buildLivingDocumentEditContext(ChatId(chatId))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best-effort heal; see the doc above.
                null
            }
        }

        // Turn-end pull (ENC-1357): termination pull core with explicit origin; never stops the session.
        override suspend fun pullArtifactsAfterTurn(
            chatId: String,
            originMessageId: MessageId,
        ) {
            val binding = bindingStore.get(chatId) ?: return
            if (binding.pendingStop || binding.status.isTerminal) return
            if (currentEndpointUrlOrNull() != binding.daemonUrl) return
            pullSessionArtifacts(binding, chatId, originMessageId)
        }

        /**
         * The single guarded binding write-back (ENC-973): re-reads the
         * store and applies [transform] only when the binding is present,
         * not tombstoned (`pendingStop`), and not already terminal — a
         * write-back never resurrects or overwrites a closed binding.
         * Returns the updated binding, or null when the guard rejects.
         */
        private suspend fun updateBindingIfWritable(
            chatId: String,
            transform: (CacChatBinding) -> CacChatBinding,
        ): CacChatBinding? {
            val current = bindingStore.get(chatId) ?: return null
            if (current.pendingStop || current.status.isTerminal) return null
            val updated = transform(current)
            bindingStore.upsert(updated)
            return updated
        }

        /** Attempts one tombstoned stop; driven by the stop worker in infrastructure. */
        override suspend fun processPendingStop(chatId: String): CacPendingStopOutcome {
            val binding = bindingStore.get(chatId) ?: return CacPendingStopOutcome.Cleared
            if (!binding.pendingStop) return CacPendingStopOutcome.Cleared
            if (currentEndpointUrlOrNull() != binding.daemonUrl) {
                bindingStore.delete(chatId)
                return CacPendingStopOutcome.Cleared
            }
            return try {
                cacSessionPort.stop(binding.sessionId)
                pullSessionArtifacts(binding, chatId)
                bindingStore.delete(chatId)
                CacPendingStopOutcome.Cleared
            } catch (error: CacRemoteException) {
                when (error) {
                    is CacRemoteException.SessionGone -> {
                        bindingStore.delete(chatId)
                        CacPendingStopOutcome.Cleared
                    }
                    else -> CacPendingStopOutcome.Retry
                }
            }
        }

        private suspend fun terminate(
            chatId: String,
            terminalStatus: CacSessionStatus,
            recordOutcome: suspend (String) -> Unit,
        ) {
            val binding = bindingStore.get(chatId) ?: return
            pendingEditContexts.remove(chatId)
            if (!recordTerminalOutcome(binding, terminalStatus, recordOutcome)) return
            stopAndRecord(binding.copy(status = terminalStatus, updatedAtEpochMs = nowMillis()))
            pullSessionArtifacts(binding, chatId)
        }

        private suspend fun pullSessionArtifacts(
            binding: CacChatBinding,
            chatId: String,
            originMessageId: MessageId? = null,
        ) = artifactPuller.pullSessionArtifacts(binding, chatId, originMessageId)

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
                bindingStore.upsert(binding.copy(status = terminalStatus, updatedAtEpochMs = nowMillis()))
                true
            } catch (error: CacRemoteException) {
                when (error) {
                    is CacRemoteException.SessionGone -> {
                        bindingStore.upsert(binding.stopped(nowMillis()))
                        false
                    }
                    else -> {
                        tombstone(binding)
                        throw error
                    }
                }
            }

        /**
         * Stops the daemon session and records STOPPED. Unreachable-family
         * failures tombstone the binding instead of throwing: the terminal
         * outcome (if any) is already recorded, and the deferred stop
         * finishes the job later.
         */
        private suspend fun stopAndRecord(binding: CacChatBinding) {
            try {
                cacSessionPort.stop(binding.sessionId)
                bindingStore.upsert(binding.stopped(nowMillis()))
            } catch (error: CacRemoteException) {
                when (error) {
                    is CacRemoteException.SessionGone -> bindingStore.upsert(binding.stopped(nowMillis()))
                    else -> tombstone(binding)
                }
            }
        }

        /**
         * Initial synchronous provisioning window only. On expiry the
         * binding remains PROVISIONING and continuation passes to
         * background progress polling and the status tool (see class KDoc);
         * cadence and timeout here are unchanged (ENC-973).
         */
        private suspend fun pollProvisioning(initial: CacChatBinding): CacChatBinding {
            var binding = initial
            var attempts = 0
            val maxPolls = maxPolls()
            while (attempts < maxPolls && binding.status == CacSessionStatus.PROVISIONING) {
                // A stop that lands while provisioning wins over the poll
                // (ENC-384 review): re-read the store each iteration and
                // never resurrect a binding that became terminal or
                // tombstoned meanwhile.
                val current = bindingStore.get(binding.chatId)
                if (current == null || current.pendingStop || current.status.isTerminal) return current ?: binding
                attempts++
                val state = fetchState(binding).getOrNull()
                if (state == null) {
                    val stopped = binding.stopped(nowMillis())
                    bindingStore.upsert(stopped)
                    return stopped
                }
                val refreshed =
                    updateBindingIfWritable(binding.chatId) { current ->
                        current.refreshedFrom(state, nowMillis())
                    }
                if (refreshed == null) return bindingStore.get(binding.chatId) ?: binding
                binding = refreshed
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

        /** Fetches folded state; SessionGone is returned as failure. Other failures propagate. */
        private suspend fun fetchState(binding: CacChatBinding): Result<CacSessionState> =
            try {
                Result.success(cacSessionPort.getState(binding.sessionId))
            } catch (error: CacRemoteException.SessionGone) {
                Result.failure(error)
            }

        private suspend fun tombstone(binding: CacChatBinding) {
            val now = nowMillis()
            bindingStore.markPendingStop(binding.chatId, requestedAtEpochMs = now)
            pendingStopScheduler.enqueue(binding.chatId)
        }

        /**
         * The effective endpoint URL bindings are pinned to and compared
         * against: the ENC-1030 gateway URL, or a debug-build daemon
         * override (ENC-1032). Resolution lives behind
         * [CacEffectiveEndpointPort] so the lifecycle and the session
         * port's transport can never disagree about the current endpoint.
         */
        private suspend fun currentEndpointUrlOrThrow(): String = effectiveEndpointPort.effectiveEndpointUrl()

        private suspend fun currentEndpointUrlOrNull(): String? = effectiveEndpointPort.effectiveEndpointUrlOrNull()

        private fun outcomeFor(
            binding: CacChatBinding,
            state: CacSessionState,
        ): CacReattachOutcome =
            when {
                state.status == CacSessionStatus.PROVISIONING -> CacReattachOutcome.Provisioning(binding, state)
                state.status.isTerminal -> CacReattachOutcome.Ended(binding, state)
                else -> CacReattachOutcome.Active(binding, state)
            }

        private fun CacChatBinding.stopped(atEpochMs: Long): CacChatBinding =
            copy(status = CacSessionStatus.STOPPED, updatedAtEpochMs = atEpochMs)

        private companion object {
            const val DEFAULT_POLL_INTERVAL_MS = 2_000L
            const val DEFAULT_POLL_TIMEOUT_MS = 180_000L
        }
    }
