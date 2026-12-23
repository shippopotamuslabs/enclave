package com.browntowndev.enclave.core.infrastructure.inference.appendonly

import com.browntowndev.enclave.core.infrastructure.inference.LlamaInferenceServiceImpl
import com.browntowndev.enclave.core.infrastructure.inference.RustCompatibleInferenceService

/**
 * Compaction-boundary invalidation for the on-device llama engine
 * (ENC-1165: the direct cloud engines that also carried append-only
 * state are gone; cloud chat now runs stateless through the proxy).
 */
internal fun RustCompatibleInferenceService.clearAppendOnlyOnRustCompactionBoundary(revisionAfter: Long? = null) {
    if (this is LlamaInferenceServiceImpl) {
        this.clearAppendOnlyOnRustCompactionBoundary(revisionAfter)
    }
}
