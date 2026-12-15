package com.browntowndev.enclave.app.telemetry

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGate
import com.browntowndev.enclave.application.port.telemetry.ExceptionalFailurePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import com.browntowndev.enclave.domain.qualifier.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AutomaticErrorTrackingCoordinator
    @Inject
    constructor(
        gate: AutomaticErrorTrackingGate,
        exceptionalFailurePort: ExceptionalFailurePort,
        telemetryUploadScheduler: TelemetryUploadSchedulerPort,
        @ApplicationScope applicationScope: CoroutineScope,
    ) {
        init {
            gate.isEnabledFlow
                .onEach { isEnabled ->
                    // ENC-281: the router owns every Crashlytics SDK call,
                    // including the collection toggle (guarded there).
                    exceptionalFailurePort.setExceptionalTrackingEnabled(isEnabled)
                    if (isEnabled) {
                        telemetryUploadScheduler.schedule()
                    } else {
                        telemetryUploadScheduler.cancel()
                    }
                }.launchIn(applicationScope)
        }
    }
