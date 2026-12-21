package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.ConversationManagerPort
import com.browntowndev.enclave.application.port.inference.OnDeviceInferenceCancellationPort
import com.browntowndev.enclave.core.infrastructure.inference.llama.LlamaChatSessionManager
import com.browntowndev.enclave.application.qualifier.ApplicationScope
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Singleton
class OnDeviceInferenceCancellationImpl
    @Inject
    constructor(
        @param:ApplicationScope private val applicationScope: CoroutineScope,
        private val conversationManager: ConversationManagerPort,
        private val llamaChatSessionManagerProvider: Provider<LlamaChatSessionManager>,
    ) : OnDeviceInferenceCancellationPort {
        override fun cancelActiveGeneration() {
            conversationManager.cancelProcess()
            conversationManager.cancelCurrentGeneration()
            applicationScope.launch(Dispatchers.Default) {
                try {
                    llamaChatSessionManagerProvider.get().stopCurrentGeneration()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Best-effort stop; engine may already be idle or shut down.
                }
            }
        }
    }
