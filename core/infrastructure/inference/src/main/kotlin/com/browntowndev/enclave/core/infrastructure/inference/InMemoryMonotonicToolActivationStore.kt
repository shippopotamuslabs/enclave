package com.browntowndev.enclave.core.infrastructure.inference

import com.browntowndev.enclave.application.port.inference.InMemoryMonotonicToolActivationPort
import com.browntowndev.enclave.application.port.inference.MonotonicToolActivationPort
import javax.inject.Inject

/**
 * In-memory implementation of [MonotonicToolActivationPort].
 * Keyed by [com.browntowndev.enclave.domain.model.chat.ChatId]. No persistence; cleared when the
 * chat is deleted.
 *
 * Delegates to the shared [InMemoryMonotonicToolActivationPort] (ENC-942) so
 * production and the testing fake cannot drift.
 */
class InMemoryMonotonicToolActivationStore
    @Inject
    constructor() : MonotonicToolActivationPort by InMemoryMonotonicToolActivationPort()
