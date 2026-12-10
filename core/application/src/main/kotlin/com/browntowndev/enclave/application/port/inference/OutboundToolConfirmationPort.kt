package com.browntowndev.enclave.application.port.inference

import com.browntowndev.enclave.domain.model.chat.ChatId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

data class OutboundToolConfirmationRequest(
    val requestId: String,
    val chatId: ChatId?,
    val toolName: String,
)

/**
 * Coordinates explicit user confirmation before executing an outbound network tool
 * after untrusted external content and private vault reads coexist in the same turn/session.
 */
interface OutboundToolConfirmationPort {
    val pendingRequest: StateFlow<OutboundToolConfirmationRequest?>

    suspend fun requestConfirmation(
        chatId: ChatId?,
        toolName: String,
    ): Boolean

    fun resolve(
        requestId: String,
        approved: Boolean,
    )
}

/** Fail-closed default used when no UI confirmation coordinator is wired. */
object DenyOutboundToolConfirmationPort : OutboundToolConfirmationPort {
    override val pendingRequest: StateFlow<OutboundToolConfirmationRequest?> = MutableStateFlow(null)

    override suspend fun requestConfirmation(
        chatId: ChatId?,
        toolName: String,
    ): Boolean = false

    override fun resolve(
        requestId: String,
        approved: Boolean,
    ) = Unit
}
