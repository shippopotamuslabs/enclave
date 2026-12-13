package com.browntowndev.enclave.application.usecase.settings

import com.browntowndev.enclave.domain.model.inference.ApiProvider

/**
 * How [ApiPresetDraft.toApiModelConfiguration] treats OpenRouter routing. The policy is
 * explicit at each call site so the Settings save path and verbatim UI round-trips cannot
 * drift apart accidentally.
 */
enum class ApiPresetRoutingPolicy {
    /**
     * Provider-gated routing with the OpenRouter pinning invariant applied: routing is kept
     * (with [enforcePinningInvariant]) only for [ApiProvider.OPENROUTER] and reset to the
     * domain default for every other provider. This is the Settings save path behavior.
     */
    GATE_AND_PIN,

    /**
     * The draft's routing is preserved exactly, with no provider gating or pinning. For
     * callers with no provider context (assignment-UI round-trips carry no provider).
     */
    VERBATIM,
}
