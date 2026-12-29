package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.ExceptionalFailurePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadSchedulerPort
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import javax.inject.Inject

/**
 * Automatic error-tracking coordination (ENC-786): observes the consent
 * gate for the lifetime of [scope] and keeps exceptional-failure tracking
 * and the telemetry upload schedule in step with it. Moved from the :app
 * shell coordinator so the app shell depends on a use case, not ports.
 */
class ObserveAutomaticErrorTrackingUseCase
    @Inject
    constructor(
        private val gate: AutomaticErrorTrackingGatePort,
        private val exceptionalFailurePort: ExceptionalFailurePort,
        private val telemetryUploadScheduler: TelemetryUploadSchedulerPort,
    ) {
        fun start(scope: CoroutineScope) {
            gate.resolvedEnabledFlow
                .onEach { isEnabled ->
                    // ENC-281: the router owns every Crashlytics SDK call,
                    // including the collection toggle (guarded there).
                    // ENC-1292: collect resolvedEnabledFlow so the pre-load
                    // placeholder false never triggers deleteUnsentReports().
                    exceptionalFailurePort.setExceptionalTrackingEnabled(isEnabled)
                    if (isEnabled) {
                        telemetryUploadScheduler.schedule()
                    } else {
                        telemetryUploadScheduler.cancel()
                    }
                }.launchIn(scope)
        }
    }
