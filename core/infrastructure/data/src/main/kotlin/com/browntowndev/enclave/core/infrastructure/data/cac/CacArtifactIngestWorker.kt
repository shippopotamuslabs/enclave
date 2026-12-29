package com.browntowndev.enclave.core.infrastructure.data.cac

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.WorkerParameters
import com.browntowndev.enclave.application.usecase.cac.IngestCacSessionArtifactsUseCase
import com.browntowndev.enclave.application.usecase.telemetry.EmitOperationOutcomeUseCase
import com.browntowndev.enclave.core.infrastructure.data.telemetry.TelemetryCoroutineWorker
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureContext
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerFailureRecorder
import com.browntowndev.enclave.core.infrastructure.data.telemetry.WorkerRunResult
import com.browntowndev.enclave.core.infrastructure.data.telemetry.genericOperationErrorType
import com.browntowndev.enclave.core.logging.LoggingPort
import com.browntowndev.enclave.domain.model.cac.CacRemoteException
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.domain.util.Clock
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

/**
 * Recovery backstop for CAC artifact transfer (ENC-1091): pulls one
 * session's unacked artifacts through ingest. Success when the daemon
 * list drains; retry while failures remain (locked vault, unreachable
 * daemon) so an interrupted transfer resumes on the next run. A gone
 * session fails without retry.
 */
@HiltWorker
class CacArtifactIngestWorker
    @AssistedInject
    constructor(
        @Assisted context: Context,
        @Assisted params: WorkerParameters,
        private val ingestArtifacts: IngestCacSessionArtifactsUseCase,
        private val loggingPort: LoggingPort,
        private val emitOperationOutcomeUseCase: EmitOperationOutcomeUseCase,
        private val clock: Clock,
    ) : TelemetryCoroutineWorker(context, params, emitOperationOutcomeUseCase, loggingPort, clock) {
        override val telemetryOperationName: String = OPERATION_NAME

        override val telemetryTag: String = TAG

        override val telemetryRetryFallbackMessage: String = "cac_artifact_ingest_retry"

        override val telemetryFailureFallbackMessage: String = "cac_artifact_ingest_failed"

        override suspend fun runWork(recorder: WorkerFailureRecorder): WorkerRunResult {
            val sessionId = inputData.getString(KEY_SESSION_ID)
            if (sessionId == null) {
                recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "missing_session_id")
                return WorkerRunResult.failure()
            }
            val chatId = inputData.getString(KEY_CHAT_ID)
            val originMessageId =
                inputData.getString(KEY_MESSAGE_ID)?.let { com.browntowndev.enclave.domain.model.chat.MessageId(it) }
            val result =
                try {
                    ingestArtifacts(sessionId, chatId, originMessageId)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: CacRemoteException.SessionGone) {
                    recorder.recordFailure(OperationErrorType.VALIDATION_FAILED, "session_gone")
                    return WorkerRunResult.failure()
                } catch (e: Exception) {
                    recorder.recordFailure(WorkerFailureContext.forAttempt(e.genericOperationErrorType(), runAttemptCount, e))
                    return WorkerRunResult.retry()
                }
            loggingPort.debug(
                TAG,
                "CAC artifact ingest for session $sessionId finished: " +
                    "ingested=${result.ingestedItemIds.size} failed=${result.failedArtifactIds.size} " +
                    "gateFailed=${result.gateFailed.size}",
            )
            // Deterministic refusals drain as worker success (a retry cannot
            // pass); transient ones also land in failedArtifactIds and retry.
            result.gateFailed.forEach { refusal ->
                val reasons = refusal.reasons.joinToString { it.reason.name }
                loggingPort.error(
                    TAG,
                    "CAC publish gate refused ${refusal.filename} (artifact ${refusal.artifactId}) " +
                        "for item ${refusal.existingItemId}: $reasons",
                )
            }
            return if (result.isFullyDrained) {
                WorkerRunResult.success()
            } else {
                recorder.recordFailure(OperationErrorType.NETWORK_OFFLINE, "artifact_ingest_retry")
                WorkerRunResult.retry()
            }
        }

        companion object {
            const val TAG: String = "CacArtifactIngestWorker"
            const val OPERATION_NAME: String = "cac.artifact.ingest"
            const val KEY_SESSION_ID: String = "cac_session_id"
            const val KEY_CHAT_ID: String = "cac_chat_id"
            const val KEY_MESSAGE_ID: String = "cac_message_id"
        }
    }
