package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.domain.model.chat.ChatId

/**
 * Shared ViewModel-scoped contract for chat delegates that need to adopt a
 * newly persisted chat ID or lazily persist one on demand. Implemented once by
 * [InferenceOrchestrator] so chat identity has a single owner.
 */
interface ActiveChatIdOwner {
    fun adoptChatId(chatId: ChatId)

    suspend fun ensurePersistedChatId(): ChatId
}
