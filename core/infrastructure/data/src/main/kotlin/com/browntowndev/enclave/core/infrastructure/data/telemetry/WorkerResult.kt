package com.browntowndev.enclave.core.infrastructure.data.telemetry

import androidx.work.Data
import androidx.work.ListenableWorker

/**
 * App-owned classification of one worker invocation. Chosen where the
 * WorkManager result is created so telemetry never type-checks the
 * restricted `ListenableWorker.Result` subclasses (`Success`, `Retry`,
 * `Failure`), which lint rejects outside the `androidx.work` library group.
 */
internal enum class WorkerResultKind {
    SUCCESS,
    RETRY,
    FAILURE,
}

/**
 * WorkManager result paired with the [WorkerResultKind] that
 * [WorkerOperationTelemetry] maps to an operation outcome. The kind is
 * fixed by the factory, so it cannot drift from the result WorkManager
 * receives.
 */
internal class WorkerResult private constructor(
    val workResult: ListenableWorker.Result,
    val kind: WorkerResultKind,
) {
    companion object {
        fun success(outputData: Data = Data.EMPTY): WorkerResult =
            WorkerResult(ListenableWorker.Result.success(outputData), WorkerResultKind.SUCCESS)

        fun retry(): WorkerResult =
            WorkerResult(ListenableWorker.Result.retry(), WorkerResultKind.RETRY)

        fun failure(outputData: Data = Data.EMPTY): WorkerResult =
            WorkerResult(ListenableWorker.Result.failure(outputData), WorkerResultKind.FAILURE)
    }
}
