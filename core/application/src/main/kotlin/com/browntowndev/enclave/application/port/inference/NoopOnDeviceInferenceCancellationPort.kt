package com.browntowndev.enclave.application.port.inference

object NoopOnDeviceInferenceCancellationPort : OnDeviceInferenceCancellationPort {
    override fun cancelActiveGeneration() = Unit
}
