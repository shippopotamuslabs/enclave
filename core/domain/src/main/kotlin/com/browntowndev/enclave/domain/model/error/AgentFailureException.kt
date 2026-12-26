package com.browntowndev.enclave.domain.model.error

import com.browntowndev.enclave.domain.model.chat.ChatInferenceFailureKind

/**
 * Typed failure raised by the agent loop boundary so downstream classification
 * keys on [kind] instead of parsing exception message strings.
 */
class AgentFailureException(
    val kind: ChatInferenceFailureKind,
    message: String,
    val correlationId: String? = null,
    cause: Throwable? = null,
) : Exception(message, cause)
