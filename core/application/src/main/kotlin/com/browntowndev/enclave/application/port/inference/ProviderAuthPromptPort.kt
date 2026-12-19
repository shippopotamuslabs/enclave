package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Supported external providers for in-chat sign-in cards (ENC-1024). */
enum class AuthProvider {
    GITHUB,
}

data class ProviderAuthPromptRequest(
    val requestId: String,
    val chatId: ChatId?,
    val provider: AuthProvider,
    val reason: String? = null,
)

/**
 * Coordinates an in-chat sign-in card when an agent action needs an external provider
 * (starting with GitHub for CAC) and the tenant is not connected or access was revoked.
 */
interface ProviderAuthPromptPort {
    val pendingRequest: StateFlow<ProviderAuthPromptRequest?>

    suspend fun requestAuth(
        chatId: ChatId?,
        provider: AuthProvider,
        reason: String? = null,
    ): Boolean

    fun resolve(
        requestId: String,
        connected: Boolean,
    )
}

/** Fail-closed default used when no UI coordinator is wired. */
object DenyProviderAuthPromptPort : ProviderAuthPromptPort {
    override val pendingRequest: StateFlow<ProviderAuthPromptRequest?> = MutableStateFlow(null)

    override suspend fun requestAuth(
        chatId: ChatId?,
        provider: AuthProvider,
        reason: String?,
    ): Boolean = false

    override fun resolve(
        requestId: String,
        connected: Boolean,
    ) = Unit
}
