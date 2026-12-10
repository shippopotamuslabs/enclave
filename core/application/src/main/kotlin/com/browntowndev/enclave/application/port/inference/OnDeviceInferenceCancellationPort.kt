package com.browntowndev.enclave.application.port.inference

/**
 * Best-effort interrupt of in-flight on-device generation (Llama.cpp / LiteRT).
 * Implementations must be safe to call when no generation is active.
 */
interface OnDeviceInferenceCancellationPort {
    fun cancelActiveGeneration()
}
