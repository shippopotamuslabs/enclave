package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.cac.CacSessionLifecyclePort
import com.browntowndev.enclave.application.port.cac.NoopCacSessionLifecyclePort
import com.browntowndev.enclave.application.port.repository.EntitlementPort

/**
 * CAC collaborators for [CacCodingToolGate], grouped so
 * [RustLoopInferenceService] stays within the constructor-parameter budget.
 */
data class CacCodingGateWiring(
    val lifecycle: CacSessionLifecyclePort = NoopCacSessionLifecyclePort,
    val entitlementPort: EntitlementPort = AlwaysEntitledEntitlementPort,
)
