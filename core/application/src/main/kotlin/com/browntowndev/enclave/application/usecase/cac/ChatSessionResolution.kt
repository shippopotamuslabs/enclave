package com.browntowndev.enclave.application.usecase.cac

import com.browntowndev.enclave.application.port.cac.CacChatBindingStorePort

/** Chat-to-session lookup shared by chat-scoped CAC use cases. */
internal sealed interface ChatSessionResolution {
    data class Bound(
        val sessionId: String,
    ) : ChatSessionResolution

    data object InvalidInput : ChatSessionResolution

    data object NotFound : ChatSessionResolution
}

internal suspend fun CacChatBindingStorePort.resolveChatSession(chatId: String): ChatSessionResolution {
    val normalized = chatId.trim()
    if (normalized.isEmpty()) {
        return ChatSessionResolution.InvalidInput
    }
    val sessionId = get(normalized)?.sessionId ?: return ChatSessionResolution.NotFound
    return ChatSessionResolution.Bound(sessionId)
}
