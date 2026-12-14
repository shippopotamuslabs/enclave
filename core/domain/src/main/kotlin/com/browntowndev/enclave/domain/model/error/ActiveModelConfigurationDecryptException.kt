package com.browntowndev.enclave.domain.model.error

import com.browntowndev.enclave.domain.model.inference.ModelType

/**
 * Thrown when a default model assignment exists but encrypted configuration fields cannot be
 * decrypted with the active vault key (wrong DEK, locked vault, or corrupted ciphertext).
 *
 * The message is an internal diagnostic only; user-facing copy for this failure
 * lives in presentation.
 */
class ActiveModelConfigurationDecryptException(
    val modelType: ModelType,
    message: String = DEFAULT_MESSAGE,
) : Exception(message) {
    companion object {
        const val DEFAULT_MESSAGE = "Failed to decrypt model configuration"
    }
}
