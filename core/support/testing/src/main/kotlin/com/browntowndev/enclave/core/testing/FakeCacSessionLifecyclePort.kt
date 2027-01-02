package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult
import com.browntowndev.enclave.domain.model.cac.CacCreateSessionRequest
import com.browntowndev.enclave.domain.model.cac.CacPendingStopOutcome
import com.browntowndev.enclave.domain.model.cac.CacReattachOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow

/**
 * In-memory [CacSessionLifecyclePort] fake for downstream CAC tickets.
 * Bindings live in the backing [FakeCacChatBindingStorePort] (pass a shared
 * instance so store assertions observe lifecycle writes); [reattach]
 * returns [reattachOutcome] when seeded, otherwise an active outcome built
 * from the stored binding. [nowEpochMs] stamps create/refresh/record writes.
 */
// ENC-1436 (TooManyFunctions): Test fake mirrors CacSessionLifecyclePort method-for-method; splitting scatters the substituted surface.
@Suppress("TooManyFunctions")
class FakeCacSessionLifecyclePort(
    val bindingStore: FakeCacChatBindingStorePort = FakeCacChatBindingStorePort(),
) : CacSessionLifecyclePort {
    var nowEpochMs: Long = 1L

    val calls = mutableListOf<String>()

    var reattachOutcome: CacReattachOutcome? = null

    var onChatDeletedFailure: CacRemoteException? = null

    /** Complete-stage failure (ENC-1492): thrown before any terminal status is recorded. */
    var completeAndStopFailure: CacRemoteException? = null

    /** Stop-stage failure (ENC-1492): thrown after the terminal status is recorded, mirroring the real service. */
    var completeAndStopStopFailure: CacRemoteException? = null

    var stopFailure: CacRemoteException? = null

    var stopResult: CacCheckpointStopResult = CacCheckpointStopResult()

    var stopGate: CompletableDeferred<Unit>? = null

    var createAndBindFailure: CacRemoteException? = null

    /** Generic failure thrown before any binding persists (ENC-1494 restore tests). */
    var createAndBindGenericFailure: Throwable? = null

    /** Failure thrown after the binding persists, mirroring a post-create poll failure (ENC-1494). */
    var createAndBindLateFailure: Throwable? = null

    var lastCreateRequest: CacCreateSessionRequest? = null
        private set

    /** Outbox placement copied onto bindings from [createAndBind] (ENC-1466); empty by default. */
    var createOutboxDir: String = ""

    var createOutboxGuidance: String = ""

    var lastLivingDocumentContext: com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext? = null
        private set

    var lastBranch: String? = null
        private set

    var lastCheckpointId: String? = null
        private set

    var pendingStopOutcome: CacPendingStopOutcome = CacPendingStopOutcome.Cleared

    var nextSessionNumber = 1

    fun seed(binding: CacChatBinding) {
        bindingStore.seed(binding)
    }

    fun binding(chatId: String): CacChatBinding? = bindingStore.stored(chatId)

    override suspend fun createAndBind(
        chatId: String,
        request: CacCreateSessionRequest,
        livingDocumentContext: com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext?,
    ): CacChatBinding {
        calls += "createAndBind:$chatId"
        lastLivingDocumentContext = livingDocumentContext
        lastBranch = request.branch
        lastCheckpointId = request.checkpointId
        lastCreateRequest = request
        createAndBindFailure?.let { throw it }
        createAndBindGenericFailure?.let { throw it }
        val binding =
            CacChatBinding(
                chatId = chatId,
                sessionId = "fake-session-" + nextSessionNumber++,
                daemonUrl = "https://daemon.example.com/mcp",
                environment = request.environment?.takeIf { it.isNotBlank() } ?: "default",
                project = request.project?.takeIf { it.isNotBlank() } ?: "default",
                status = CacSessionStatus.RUNNING,
                createdAtEpochMs = nowEpochMs,
                updatedAtEpochMs = nowEpochMs,
                workdir = "/workspace",
                outboxDir = createOutboxDir,
                outboxGuidance = createOutboxGuidance,
            )
        seed(binding)
        createAndBindLateFailure?.let { throw it }
        return binding
    }

    override suspend fun reattach(chatId: String): CacReattachOutcome {
        calls += "reattach:$chatId"
        reattachOutcome?.let { return it }
        val binding = binding(chatId) ?: return CacReattachOutcome.NoBinding
        return CacReattachOutcome.Active(
            binding = binding,
            state =
                CacSessionState(
                    sessionId = binding.sessionId,
                    status = binding.status,
                    environment = binding.environment,
                    project = binding.project,
                ),
        )
    }

    override suspend fun completeAndStop(
        chatId: String,
        summary: String?,
    ): CacCheckpointStopResult {
        calls += "completeAndStop:$chatId"
        completeAndStopFailure?.let { throw it }
        updateStatus(chatId, CacSessionStatus.DONE)
        completeAndStopStopFailure?.let { throw it }
        return stopResult
    }

    override suspend fun failAndStop(
        chatId: String,
        error: String?,
    ): CacCheckpointStopResult {
        calls += "failAndStop:$chatId"
        updateStatus(chatId, CacSessionStatus.FAILED)
        return stopResult
    }

    override suspend fun stop(chatId: String): CacCheckpointStopResult {
        calls += "stop:$chatId"
        stopGate?.await()
        stopFailure?.let { throw it }
        updateStatus(chatId, CacSessionStatus.STOPPED)
        return stopResult
    }

    override suspend fun onChatDeleted(chatId: String) {
        calls += "onChatDeleted:$chatId"
        onChatDeletedFailure?.let { throw it }
        bindingStore.delete(chatId)
    }

    override suspend fun stopAllBoundSessions() {
        calls += "stopAllBoundSessions"
        bindingStore.listAll().forEach { bindingStore.delete(it.chatId) }
    }

    override suspend fun processPendingStop(chatId: String): CacPendingStopOutcome {
        calls += "processPendingStop:$chatId"
        return pendingStopOutcome
    }

    override fun observeBinding(chatId: String): Flow<CacChatBinding?> = bindingStore.observe(chatId)

    override suspend fun refreshBindingFromDaemonState(
        chatId: String,
        state: CacSessionState,
    ): CacChatBinding? {
        calls += "refreshBindingFromDaemonState:$chatId"
        val current = bindingStore.stored(chatId) ?: return null
        if (current.pendingStop || current.status.isTerminal) return null
        val updated = current.refreshedFrom(state, nowEpochMs)
        bindingStore.upsert(updated)
        return updated
    }

    override suspend fun recordBindingStatusIfWritable(
        chatId: String,
        status: CacSessionStatus,
    ): CacChatBinding? {
        calls += "recordBindingStatusIfWritable:$chatId"
        val current = bindingStore.stored(chatId) ?: return null
        if (current.pendingStop || current.status.isTerminal) return null
        val updated = current.copy(status = status, updatedAtEpochMs = nowEpochMs)
        bindingStore.upsert(updated)
        return updated
    }

    /** Every turn-end pull call as (chatId, originMessageId), in order. */
    val pullAfterTurnCalls = mutableListOf<Pair<String, com.browntowndev.enclave.domain.model.chat.MessageId>>()

    override suspend fun pullArtifactsAfterTurn(
        chatId: String,
        originMessageId: com.browntowndev.enclave.domain.model.chat.MessageId,
    ) {
        calls += "pullArtifactsAfterTurn:$chatId:${originMessageId.value}"
        pullAfterTurnCalls += chatId to originMessageId
    }

    private fun updateStatus(
        chatId: String,
        status: CacSessionStatus,
    ) {
        val existing = binding(chatId) ?: return
        seed(existing.copy(status = status))
    }
}
