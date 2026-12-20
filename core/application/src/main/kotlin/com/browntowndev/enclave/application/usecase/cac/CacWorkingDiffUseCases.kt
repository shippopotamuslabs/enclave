package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.domain.model.cac.CacAccess
import com.browntowndev.enclave.domain.model.cac.CacConnectionDiagnostic
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.cac.toCacAccess
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import javax.inject.Inject

/** Session working-diff fetch (ENC-1070). Blank session id is [CacWorkingDiffResult.InvalidInput]. */
class FetchCacWorkingDiffUseCase
    @Inject
    constructor(
        private val port: CacWorkingDiffPort,
    ) {
        suspend operator fun invoke(sessionId: String): CacWorkingDiffResult<CacWorkingDiff> {
            val normalized = sessionId.trim()
            if (normalized.isEmpty()) {
                return CacWorkingDiffResult.InvalidInput
            }
            return runWorkingDiff { port.fetchWorkingDiff(normalized) }
        }
    }

/**
 * Resolves the chat's CAC binding, then fetches that session's working diff.
 * The daemon session id stays out of presentation models.
 */
class FetchChatWorkingDiffUseCase
    @Inject
    constructor(
        private val bindingStore: CacChatBindingStorePort,
        private val fetchWorkingDiff: FetchCacWorkingDiffUseCase,
        private val entitlementPort: EntitlementPort,
    ) {
        suspend operator fun invoke(chatId: String): CacWorkingDiffResult<CacWorkingDiff> {
            if (entitlementPort.entitlementState.value.toCacAccess() != CacAccess.Live) {
                return CacWorkingDiffResult.Failure(CacConnectionDiagnostic.NOT_CONFIGURED)
            }
            return when (val lookup = bindingStore.resolveChatSession(chatId)) {
                is ChatSessionResolution.Bound -> fetchWorkingDiff(lookup.sessionId)
                ChatSessionResolution.InvalidInput -> CacWorkingDiffResult.InvalidInput
                ChatSessionResolution.NotFound -> CacWorkingDiffResult.NotFound
            }
        }
    }

private suspend fun <T> runWorkingDiff(block: suspend () -> CacWorkingDiffResult<T>): CacWorkingDiffResult<T> =
    try {
        runCac(block) { error ->
            when (error) {
                is CacRemoteException.SessionGone -> CacWorkingDiffResult.NotFound
                is CacRemoteException.DaemonError ->
                    CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
                else -> CacWorkingDiffResult.Failure(error.toConnectionDiagnostic())
            }
        }
    } catch (_: IllegalArgumentException) {
        CacWorkingDiffResult.Failure(CacConnectionDiagnostic.TRANSPORT_IO)
    }
