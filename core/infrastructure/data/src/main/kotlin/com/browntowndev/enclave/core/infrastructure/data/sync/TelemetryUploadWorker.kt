package com.browntowndev.enclave.core.infrastructure.data.sync

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ListenableWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.telemetry.UploadTelemetryUseCase
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.util.telemetry.TelemetryPiiScrubber
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Thin driving adapter (ENC-262): calls [UploadTelemetryUseCase] once
 * and maps its outcome. Entitlement/consent gating and batch upload
 * sequencing live in the use case / upload port adapter.
 */
@HiltWorker
class TelemetryUploadWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val uploadTelemetryUseCase: UploadTelemetryUseCase,
        private val loggingPort: LoggingPort,
    ) : CoroutineWorker(context, params) {
        companion object {
            private const val TAG = "TelemetryUploadWorker"
        }

        override suspend fun doWork(): ListenableWorker.Result =
            when (val outcome = uploadTelemetryUseCase()) {
                UploadTelemetryUseCase.Outcome.Uploaded,
                UploadTelemetryUseCase.Outcome.Skipped,
                -> ListenableWorker.Result.success()
                is UploadTelemetryUseCase.Outcome.Failed -> {
                    loggingPort.warning(
                        TAG,
                        "Telemetry upload worker failed: ${TelemetryPiiScrubber.scrub(outcome.cause?.message).orEmpty()}",
                    )
                    ListenableWorker.Result.retry()
                }
            }
    }
