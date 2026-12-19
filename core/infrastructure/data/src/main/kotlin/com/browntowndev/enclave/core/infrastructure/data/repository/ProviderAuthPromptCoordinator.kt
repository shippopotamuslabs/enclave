package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.AuthProvider
import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptPort
import com.browntowndev.enclave.application.port.inference.ProviderAuthPromptRequest
import com.browntowndev.enclave.domain.model.chat.ChatId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow

/**
 * Suspends a provider-gated agent action until the user completes sign-in, cancels,
 * dismisses, or hits the timeout. In-memory only so app restart never leaves stuck state.
 */
@Singleton
class ProviderAuthPromptCoordinator(
    timeoutMillis: Long,
) : ProviderAuthPromptPort {
    @Inject
    constructor() : this(DEFAULT_AUTH_TIMEOUT_MS)

    private val delegate =
        SuspendedPromptCoordinator<ProviderAuthPromptRequest>(
            requestIdOf = ProviderAuthPromptRequest::requestId,
            timeoutMillis = timeoutMillis,
        )

    override val pendingRequest: StateFlow<ProviderAuthPromptRequest?> = delegate.pendingRequest

    override suspend fun requestAuth(
        chatId: ChatId?,
        provider: AuthProvider,
    ): Boolean =
        delegate.request { requestId ->
            ProviderAuthPromptRequest(
                requestId = requestId,
                chatId = chatId,
                provider = provider,
            )
        }

    override fun resolve(
        requestId: String,
        connected: Boolean,
    ) = delegate.resolve(requestId, connected)

    private companion object {
        const val DEFAULT_AUTH_TIMEOUT_MS = 300_000L
    }
}
