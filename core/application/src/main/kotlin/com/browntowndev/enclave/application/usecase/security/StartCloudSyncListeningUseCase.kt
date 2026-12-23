package com.browntowndev.enclave.application.usecase.security

import com.browntowndev.enclave.domain.model.sync.CloudSyncReplayProgress
import com.browntowndev.enclave.application.port.repository.CloudSyncPort
import com.browntowndev.enclave.application.port.repository.EntitlementPort
import com.browntowndev.enclave.domain.util.suspendRunCatching
import javax.inject.Inject

/**
 * Uploads local data when requested, replays the remote sync-event feed until drained,
 * then starts the live Firestore listener. Centralizes the post-unlock sync contract
 * shared by main and settings entry points.
 *
 * Reads [EntitlementPort.entitlementState] before touching [CloudSyncPort]: non-subscribers
 * return [StartCloudSyncResult.SubscriptionRequired] so callers stop cleanly instead of
 * retrying against server-side denials; unknown entitlement fails (without starting the
 * listener) so callers keep the existing retryable-error behavior.
 */
open class StartCloudSyncListeningUseCase
    @Inject
    constructor(
        private val cloudSyncPort: CloudSyncPort,
        private val entitlementPort: EntitlementPort,
    ) {
        @Suppress("ReturnCount")
        open suspend operator fun invoke(
            uploadLocalFirst: Boolean = true,
            onProgress: (suspend (CloudSyncReplayProgress) -> Unit)? = null,
        ): StartCloudSyncResult {
            entitlementPort.entitlementState.value.cloudSyncGateFailureOrNull()?.let { return it }

            uploadLocalFirstOrFailure(uploadLocalFirst)?.let { return it }

            val totalEstimate: Long? =
                suspendRunCatching {
                    cloudSyncPort.getRemainingEventsCount().getOrNull()?.takeIf { it > 0L }
                }.getOrNull()

            // Report initial progress state
            onProgress?.invoke(initialProgress(totalEstimate))

            replayUntilDrained(
                totalEstimate = totalEstimate,
                onProgress = onProgress,
            )?.let { return it }

            bootstrapOrFailure()?.let { return it }

            cloudSyncPort.startListening()
            return StartCloudSyncResult.Started
        }

        /** Uploads local data when [uploadLocalFirst] is set; returns the failure result, if any. */
        private suspend fun uploadLocalFirstOrFailure(uploadLocalFirst: Boolean): StartCloudSyncResult.Failed? {
            if (!uploadLocalFirst) {
                return null
            }
            val uploadResult = cloudSyncPort.syncAllLocalDataToCloud()
            if (uploadResult.isFailure) {
                return StartCloudSyncResult.Failed(
                    uploadResult.exceptionOrNull() ?: IllegalStateException("upload failed"),
                )
            }
            return null
        }

        /** Initial replay progress, with an estimate only when the remaining-events count is known. */
        private fun initialProgress(totalEstimate: Long?): CloudSyncReplayProgress =
            if (totalEstimate != null) {
                CloudSyncReplayProgress(
                    appliedCount = 0L,
                    totalEstimate = totalEstimate,
                    progressFraction = 0f,
                    status = "Syncing updates (0/$totalEstimate)...",
                )
            } else {
                CloudSyncReplayProgress(
                    appliedCount = 0L,
                    totalEstimate = null,
                    progressFraction = null,
                    status = "Checking for updates...",
                )
            }

        /**
         * Replays the remote feed page by page until drained, reporting cumulative progress;
         * returns the failure result, or null when the feed is drained.
         */
        private suspend fun replayUntilDrained(
            totalEstimate: Long?,
            onProgress: (suspend (CloudSyncReplayProgress) -> Unit)?,
        ): StartCloudSyncResult.Failed? {
            var safety = 0
            var cumulativeApplied = 0L
            while (true) {
                val replayResult = cloudSyncPort.syncRemoteChangesFromCloud()
                if (replayResult.isFailure) {
                    return StartCloudSyncResult.Failed(
                        replayResult.exceptionOrNull() ?: IllegalStateException("replay failed"),
                    )
                }
                val replay = replayResult.getOrThrow()
                cumulativeApplied += replay.eventsApplied

                onProgress?.invoke(
                    replayProgress(
                        cumulativeApplied = cumulativeApplied,
                        totalEstimate = totalEstimate,
                    ),
                )

                if (!replay.hasMore) break
                safety += 1
                if (safety > MAX_REPLAY_PAGES) {
                    return StartCloudSyncResult.Failed(IllegalStateException("replay exceeded max pages"))
                }
            }
            return null
        }

        /** Cumulative replay progress for one applied page, clamped to the known estimate. */
        private fun replayProgress(
            cumulativeApplied: Long,
            totalEstimate: Long?,
        ): CloudSyncReplayProgress {
            val currentEstimate =
                if (totalEstimate != null) {
                    maxOf(totalEstimate, cumulativeApplied)
                } else {
                    null
                }

            val fraction =
                if (currentEstimate != null && currentEstimate > 0) {
                    val f = cumulativeApplied.toFloat() / currentEstimate
                    if (f > 1.0f) 1.0f else f
                } else {
                    null
                }

            val status =
                if (currentEstimate != null) {
                    "Syncing updates ($cumulativeApplied/$currentEstimate)..."
                } else {
                    "Syncing updates..."
                }

            return CloudSyncReplayProgress(
                appliedCount = cumulativeApplied,
                totalEstimate = currentEstimate,
                progressFraction = fraction,
                status = status,
            )
        }

        /** Bootstraps feature settings; returns the failure result, if any. */
        private suspend fun bootstrapOrFailure(): StartCloudSyncResult.Failed? {
            val bootstrapResult = cloudSyncPort.bootstrapFeatureSettings()
            if (bootstrapResult.isFailure) {
                return StartCloudSyncResult.Failed(
                    bootstrapResult.exceptionOrNull()
                        ?: IllegalStateException("feature settings bootstrap failed"),
                )
            }
            return null
        }

        private companion object {
            const val MAX_REPLAY_PAGES = 10_000
        }
    }
