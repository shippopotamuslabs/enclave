package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.domain.model.chat.ChatMessage
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.model.inference.AgentLoopMessage

/**
 * True for synthetic assistant rows that record a failed API call. Providers
 * must not replay these rows as conversation history (ENC-792: single shared
 * copy for the OpenAI, xAI, and Google request mappers).
 */
internal fun ChatMessage.isSyntheticAssistantError(): Boolean =
    role == Role.ASSISTANT &&
        content.startsWith(ProviderInferenceConstants.SYNTHETIC_API_ERROR_PREFIX)

/** Agent-loop variant of [isSyntheticAssistantError] for [AgentLoopMessage] rows. */
internal fun AgentLoopMessage.isSyntheticAssistantError(): Boolean =
    role == Role.ASSISTANT &&
        content.startsWith(ProviderInferenceConstants.SYNTHETIC_API_ERROR_PREFIX)
