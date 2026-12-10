package com.browntowndev.enclave.application.usecase.chat

import com.browntowndev.enclave.application.port.inference.OnDeviceInferenceCancellationPort
import com.browntowndev.enclave.application.usecase.inference.InferenceLockManager
import javax.inject.Inject

/**
 * Cancels in-flight on-device inference and releases its lock (ENC-523).
 * Driving services stop turns through this use case, never ports.
 */
class CancelChatInferenceUseCase
    @Inject
    constructor(
        private val onDeviceInferenceCancellation: OnDeviceInferenceCancellationPort,
        private val inferenceLockManager: InferenceLockManager,
    ) {
        operator fun invoke() {
            onDeviceInferenceCancellation.cancelActiveGeneration()
            inferenceLockManager.forceReleaseOnDeviceLock()
        }
    }
