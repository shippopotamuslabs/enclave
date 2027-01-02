package com.browntowndev.enclave.application.port.cac

import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.model.cac.CacChatBinding
import com.browntowndev.enclave.domain.model.cac.CacCheckpointStopResult
import com.browntowndev.enclave.domain.model.cac.CacCreateSessionRequest
import com.browntowndev.enclave.domain.model.cac.CacPendingStopOutcome
import com.browntowndev.enclave.domain.model.cac.CacReattachOutcome
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStatus
import com.browntowndev.enclave.domain.model.chat.MessageId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/**
 * Host-managed lifecycle for CAC sessions bound to Enclave chats (ENC-379/388).
 *
 * Owns the mapping between a chat and its daemon session: create-and-persist
 * (including the provisioning poll), reattach on chat open, the
 * complete-then-stop terminal flow, and stop-on-chat-delete with a tombstone
 * plus WorkManager retry when the daemon is unreachable at delete time.
 *
 * A binding is pinned to the effective endpoint URL it was created against.
 * When that endpoint changes, reattach clears the stale binding locally
 * instead of talking to a different host. Methods throw CacRemoteException subtypes for
 * transport/configuration failures except onChatDeleted and
 * stopAllBoundSessions, which are best-effort cleanup hooks that never
 * throw (a deleted chat must not come back as an error because the daemon
 * is down; the pending stop is retried by a worker).
 */
// ENC-1432 (TooManyFunctions): port contract: the method set is the interface surface external implementers mirror
@Suppress("TooManyFunctions")
interface CacSessionLifecyclePort {
    suspend fun createAndBind(
        chatId: String,
        request: CacCreateSessionRequest,
        livingDocumentContext: LivingDocumentEditContext? = null,
    ): CacChatBinding

    suspend fun reattach(chatId: String): CacReattachOutcome

    suspend fun completeAndStop(
        chatId: String,
        summary: String? = null,
    ): CacCheckpointStopResult

    suspend fun failAndStop(
        chatId: String,
        error: String? = null,
    ): CacCheckpointStopResult

    suspend fun stop(chatId: String): CacCheckpointStopResult

    suspend fun onChatDeleted(chatId: String)

    suspend fun stopAllBoundSessions()

    /** Attempts one tombstoned stop; driven by the stop worker in infrastructure. */
    suspend fun processPendingStop(chatId: String): CacPendingStopOutcome

    fun observeBinding(chatId: String): Flow<CacChatBinding?>

    /**
     * Guarded binding write-back (ENC-973): refreshes the stored binding
     * from folded daemon [state] and returns the updated binding, or null
     * when the binding is missing, tombstoned (`pendingStop`), or already
     * terminal. Never resurrects or overwrites a closed binding. The
     * lifecycle owns binding-write policy; the binding store is storage
     * only, so callers route every write-back through here.
     */
    suspend fun refreshBindingFromDaemonState(
        chatId: String,
        state: CacSessionState,
    ): CacChatBinding?

    /** Guarded status write-back; same null/guard semantics as [refreshBindingFromDaemonState]. */
    suspend fun recordBindingStatusIfWritable(
        chatId: String,
        status: CacSessionStatus,
    ): CacChatBinding?

    /**
     * Pulls CAC artifacts after a completed chat turn (ENC-1357) while the
     * bound session stays alive: enqueues the WorkManager backstop, then
     * runs the inline ingest anchored to [originMessageId] (the producing
     * assistant message). No-op when the chat has no binding, the binding
     * is tombstoned (`pendingStop`), or the session is already terminal.
     * Pull failures never throw into the turn; the backstop retries.
     */
    suspend fun pullArtifactsAfterTurn(
        chatId: String,
        originMessageId: MessageId,
    ) {}
}

/** No-op lifecycle for contexts without a binding store (tests, previews). */
// ENC-1432 (TooManyFunctions): noop double: the method set mirrors CacSessionLifecyclePort, which it stands in for
@Suppress("TooManyFunctions")
object NoopCacSessionLifecyclePort : CacSessionLifecyclePort {
    override suspend fun createAndBind(
        chatId: String,
        request: CacCreateSessionRequest,
        livingDocumentContext: LivingDocumentEditContext?,
    ): CacChatBinding = throw CacRemoteException.NotConfigured

    override suspend fun reattach(chatId: String): CacReattachOutcome = CacReattachOutcome.NoBinding

    override suspend fun completeAndStop(
        chatId: String,
        summary: String?,
    ): CacCheckpointStopResult = CacCheckpointStopResult()

    override suspend fun failAndStop(
        chatId: String,
        error: String?,
    ): CacCheckpointStopResult = CacCheckpointStopResult()

    override suspend fun stop(chatId: String): CacCheckpointStopResult = CacCheckpointStopResult()

    override suspend fun onChatDeleted(chatId: String) = Unit

    override suspend fun stopAllBoundSessions() = Unit

    override suspend fun processPendingStop(chatId: String): CacPendingStopOutcome = CacPendingStopOutcome.Cleared

    override fun observeBinding(chatId: String): Flow<CacChatBinding?> = flowOf(null)

    override suspend fun refreshBindingFromDaemonState(
        chatId: String,
        state: CacSessionState,
    ): CacChatBinding? = null

    override suspend fun recordBindingStatusIfWritable(
        chatId: String,
        status: CacSessionStatus,
    ): CacChatBinding? = null

    override suspend fun pullArtifactsAfterTurn(
        chatId: String,
        originMessageId: MessageId,
    ) = Unit
}
