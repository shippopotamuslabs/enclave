package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacWorkingDiffPort
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiff
import com.browntowndev.enclave.domain.model.cac.CacWorkingDiffResult
import com.browntowndev.enclave.domain.model.cac.toConnectionDiagnostic
import kotlinx.coroutines.CancellationException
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
    ) {
        suspend operator fun invoke(chatId: String): CacWorkingDiffResult<CacWorkingDiff> {
            val normalized = chatId.trim()
            if (normalized.isEmpty()) {
                return CacWorkingDiffResult.InvalidInput
            }
            val binding = bindingStore.get(normalized) ?: return CacWorkingDiffResult.NotFound
            return fetchWorkingDiff(binding.sessionId)
        }
    }

private suspend fun <T> runWorkingDiff(block: suspend () -> CacWorkingDiffResult<T>): CacWorkingDiffResult<T> =
    try {
        block()
    } catch (error: CancellationException) {
        throw error
    } catch (error: CacRemoteException) {
        CacWorkingDiffResult.Failure(error.toConnectionDiagnostic())
    }
