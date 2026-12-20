package com.browntowndev.enclave.application.usecase.telemetry

import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.application.port.telemetry.AutomaticErrorTrackingGatePort
import com.browntowndev.enclave.application.port.telemetry.TelemetryUploadPort
import com.browntowndev.enclave.domain.model.entitlement.EntitlementState
import kotlinx.coroutines.CancellationException
import javax.inject.Inject

/**
 * Application entry point for telemetry upload runs (ENC-262).
 * Opted-out users and non-subscribers upload nothing (skipped succeeds
 * without touching storage or transport, matching the former worker
 * gate); otherwise delegates batching to [TelemetryUploadPort].
 */
class UploadTelemetryUseCase
    @Inject
    constructor(
        private val telemetryUploadPort: TelemetryUploadPort,
        private val entitlementPort: EntitlementPort,
        private val errorTrackingGate: AutomaticErrorTrackingGatePort,
    ) {
        sealed interface Outcome {
            data object Uploaded : Outcome

            data object Skipped : Outcome

            data class Failed(
                val cause: Throwable?,
            ) : Outcome
        }

        suspend operator fun invoke(): Outcome {
            if (!errorTrackingGate.isAutomaticErrorTrackingEnabled() ||
                entitlementPort.entitlementState.value is EntitlementState.NotEntitled
            ) {
                return Outcome.Skipped
            }
            return try {
                val result = telemetryUploadPort.uploadPending()
                if (result.isSuccess) Outcome.Uploaded else Outcome.Failed(result.exceptionOrNull())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Outcome.Failed(e)
            }
        }
    }
