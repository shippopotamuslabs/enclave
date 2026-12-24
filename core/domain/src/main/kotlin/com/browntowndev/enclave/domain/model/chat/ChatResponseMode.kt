package com.browntowndev.enclave.domain.model.chat

/**
 * Discriminated union for chat inference dispatch.
 *
 * Invalid states (e.g. DEFAULT + override) are unrepresentable — callers cannot
 * pass a slot mode and an override in the same argument list.
 *
 * ENC-654 collapsed the former Fast and Thinking variants into the single
 * [Default] variant, which resolves the DEFAULT slot. This type is never
 * persisted, so no legacy decoding is needed here.
 */
sealed interface ChatResponseMode {
    data object Default : ChatResponseMode

    data object Council : ChatResponseMode

    data class Other(val modelOverride: ChatModelOverride) : ChatResponseMode
}
