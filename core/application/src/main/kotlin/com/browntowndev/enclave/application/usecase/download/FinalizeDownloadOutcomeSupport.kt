package com.browntowndev.enclave.application.usecase.download

import com.browntowndev.enclave.domain.model.download.ModelConfig
import com.browntowndev.enclave.application.usecase.download.FinalizeDownloadUseCase.Outcome

internal fun shouldRetry(runAttemptCount: Int): Boolean = runAttemptCount < ModelConfig.MAX_RETRY_ATTEMPTS

internal fun remoteConfigFailureOutcome(
    cause: Throwable?,
    runAttemptCount: Int,
): Outcome {
    val error = cause?.message ?: "Failed to fetch remote config"
    return if (shouldRetry(runAttemptCount)) {
        Outcome.Retry(message = error, cause = cause)
    } else {
        Outcome.Failure(
            message = "Failed to fetch remote config after ${runAttemptCount + 1} attempts: $error",
            cause = cause,
        )
    }
}
