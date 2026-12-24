package com.browntowndev.enclave.domain.model.chat

/**
 * Domain enum representing chat modes.
 * Used by GenerateChatResponseUseCase to determine inference behavior.
 *
 * ENC-654 collapsed the former FAST and THINKING entries into the single
 * [DEFAULT] entry. Persisted legacy names ("FAST", "THINKING") still decode
 * to [DEFAULT] in the DataStore repository; see UiSelectionRepositoryImpl.
 */
enum class Mode {
    /** Default mode - uses the DEFAULT slot model for everyday chat */
    DEFAULT,

    /** Council mode - uses multi-model pipeline */
    COUNCIL,

    /** UI selection marker only — NOT passed to generateChatResponse. */
    OTHER,
}
