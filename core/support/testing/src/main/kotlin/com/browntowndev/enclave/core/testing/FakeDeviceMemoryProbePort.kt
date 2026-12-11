package com.browntowndev.enclave.core.testing

import com.browntowndev.enclave.application.port.device.DeviceMemoryProbePort
import com.browntowndev.enclave.domain.model.device.DeviceMemorySnapshot

/** Configurable [DeviceMemoryProbePort] fake (ENC-266); inherits the port headroom default. */
class FakeDeviceMemoryProbePort(
    var snapshot: DeviceMemorySnapshot = DeviceMemoryProbePort.Permissive.probe(),
) : DeviceMemoryProbePort {
    var probeCallCount: Int = 0
        private set

    override fun probe(): DeviceMemorySnapshot {
        probeCallCount++
        return snapshot
    }
}
