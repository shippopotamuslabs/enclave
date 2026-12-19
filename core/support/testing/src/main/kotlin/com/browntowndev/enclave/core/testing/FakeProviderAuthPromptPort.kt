package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.inference.AuthProvider
import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptPort
import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptRequest
import com.browntowndev.enclave.domain.model.chat.ChatId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Test double for [ProviderAuthPromptPort] with seedable requests and recorded resolutions. */
class FakeProviderAuthPromptPort : ProviderAuthPromptPort {
    private val _pendingRequest = MutableStateFlow<ProviderAuthPromptRequest?>(null)
    override val pendingRequest: StateFlow<ProviderAuthPromptRequest?> = _pendingRequest.asStateFlow()

    var requestResult: Boolean = false
    var shouldFail: Boolean = false
    val resolvedOutcomes = mutableListOf<Pair<String, Boolean>>()

    fun seedPendingRequest(request: ProviderAuthPromptRequest?) {
        _pendingRequest.value = request
    }

    override suspend fun requestAuth(
        chatId: ChatId?,
        provider: AuthProvider,
    ): Boolean {
        if (shouldFail) throw IllegalStateException("Injected provider auth prompt failure")
        return requestResult
    }

    override fun resolve(
        requestId: String,
        connected: Boolean,
    ) {
        resolvedOutcomes.add(requestId to connected)
        if (_pendingRequest.value?.requestId == requestId) {
            _pendingRequest.value = null
        }
    }
}
