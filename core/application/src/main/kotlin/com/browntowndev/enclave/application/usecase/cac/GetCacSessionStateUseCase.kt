package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import com.browntowndev.enclave.domain.model.cac.CacSessionStateResult
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import javax.inject.Inject

/** Session folded-state fetch (ENC-1425). Blank session id is [CacSessionStateResult.InvalidInput]. */
class FetchCacSessionStateUseCase
    @Inject
    constructor(
        private val port: CacSessionPort,
    ) {
        suspend operator fun invoke(sessionId: String): CacSessionStateResult<CacSessionState> {
            val normalized = sessionId.trim()
            if (normalized.isEmpty()) {
                return CacSessionStateResult.InvalidInput
            }
            return runSessionState { port.getState(normalized) }
        }
    }

/**
 * Resolves the chat's CAC binding, then reads that session's folded state
 * (todos included) for the session dock (ENC-1425). The daemon session id
 * stays out of presentation models; callers keep last-good counts on
 * [CacSessionStateResult.Failure] and see no state on [CacSessionStateResult.InvalidInput]
 * or [CacSessionStateResult.NotFound].
 */
class GetCacSessionStateUseCase
    @Inject
    constructor(
        private val bindingStore: CacChatBindingStorePort,
        private val fetchSessionState: FetchCacSessionStateUseCase,
    ) {
        suspend operator fun invoke(chatId: String): CacSessionStateResult<CacSessionState> =
            when (val resolution = bindingStore.resolveChatSession(chatId)) {
                is ChatSessionResolution.Bound -> fetchSessionState(resolution.sessionId)
                ChatSessionResolution.InvalidInput -> CacSessionStateResult.InvalidInput
                ChatSessionResolution.NotFound -> CacSessionStateResult.NotFound
            }
    }

private suspend fun runSessionState(block: suspend () -> CacSessionState): CacSessionStateResult<CacSessionState> =
    runCac({ CacSessionStateResult.Success(block()) }) { error ->
        when (error) {
            is CacRemoteException.SessionGone -> CacSessionStateResult.NotFound
            is CacRemoteException.DaemonError ->
                CacSessionStateResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
            else -> CacSessionStateResult.Failure(error.toConnectionDiagnostic())
        }
    }
