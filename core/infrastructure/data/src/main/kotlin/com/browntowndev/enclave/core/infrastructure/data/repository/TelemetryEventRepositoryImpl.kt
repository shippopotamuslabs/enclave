package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.telemetry.OperationOutcomePass
import com.browntowndev.enclave.application.port.telemetry.TelemetryEventPort
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryImpl
import com.browntowndev.enclave.domain.model.telemetry.InferenceOutcome
import com.browntowndev.enclave.domain.model.telemetry.OperationOutcome
import com.browntowndev.enclave.domain.model.telemetry.ProviderMetric
import com.browntowndev.enclave.domain.model.telemetry.ToolOutcome
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Legacy [TelemetryEventPort] shim delegating all emissions to [TelemetryImpl]
 * (ENC-1286) so every telemetry record flows through one implementation with
 * zero duplication until callers migrate in later slices.
 */
@Singleton
class TelemetryEventRepositoryImpl
    @Inject
    constructor(
        private val telemetryImpl: TelemetryImpl,
    ) : TelemetryEventPort {
        override suspend fun emitInferenceOutcome(outcome: InferenceOutcome) {
            telemetryImpl.emit(outcome)
        }

        override suspend fun emitToolOutcome(outcome: ToolOutcome) {
            telemetryImpl.emit(outcome)
        }

        override suspend fun emitOperationOutcome(
            outcome: OperationOutcome,
            pass: OperationOutcomePass,
        ) {
            telemetryImpl.emit(outcome)
        }

        override suspend fun emitProviderMetric(metric: ProviderMetric) {
            telemetryImpl.emit(metric)
        }
    }
