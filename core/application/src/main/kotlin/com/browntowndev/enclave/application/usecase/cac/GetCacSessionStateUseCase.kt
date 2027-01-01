package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort
import com.browntowndev.enclave.application.port.cac.CacSessionPort
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.cac.CacSessionState
import javax.inject.Inject
import kotlinx.coroutines.CancellationException

/**
 * Resolves the chat's CAC binding, then reads that session's folded state
 * (todos included) for the session dock (ENC-1425). Returns null on blank
 * input, an unbound chat, or any fetch failure: the dock degrades silently
 * and keeps its last good counts, so no error surface exists here.
 */
class GetCacSessionStateUseCase
    @Inject
    constructor(
        private val bindingStore: CacChatBindingStorePort,
        private val sessionPort: CacSessionPort,
    ) {
        suspend operator fun invoke(chatId: String): CacSessionState? {
            val sessionId =
                when (val resolution = bindingStore.resolveChatSession(chatId)) {
                    is ChatSessionResolution.Bound -> resolution.sessionId
                    else -> return null
                }
            return try {
                sessionPort.getState(sessionId)
            } catch (error: CancellationException) {
                throw error
            } catch (_: CacRemoteException) {
                null
            } catch (_: Exception) {
                null
            }
        }
    }
