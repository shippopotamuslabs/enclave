package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import javax.inject.Inject

/**
 * Startup scheduling of telemetry uploads (ENC-786): the app shell calls
 * this use case instead of holding the infrastructure scheduler directly.
 */
class ScheduleTelemetryUploadUseCase
    @Inject
    constructor(
        private val telemetryUploadSchedulerPort: TelemetryUploadSchedulerPort,
    ) {
        operator fun invoke() = telemetryUploadSchedulerPort.schedule()
    }
