package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.NoopCacSessionLifecyclePort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.domain.model.cac.LivingDocumentEditContext
import com.browntowndev.enclave.domain.model.chat.ChatId

/**
 * CAC collaborators for [CacCodingToolGate], grouped so
 * [RustLoopInferenceService] stays within the constructor-parameter budget.
 */
data class CacCodingGateWiring(
    val lifecycle: CacSessionLifecyclePort = NoopCacSessionLifecyclePort,
    val entitlementPort: EntitlementPort = AlwaysEntitledEntitlementPort,
    /**
     * Resolves the living-document edit context for a chat's attached
     * Library document (ENC-1093); null when the chat has no attachment.
     */
    val livingDocumentEditContext: suspend (ChatId) -> LivingDocumentEditContext? = { null },
)
