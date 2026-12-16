package com.browntowndev.enclave.core.infrastructure.data.sync

import androidx.work.Data
import androidx.work.WorkInfo
import androidx.work.workDataOf
import com.browntowndev.enclave.domain.model.sync.SyncIndexingPhase
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.UUID

class EmbeddingProgressManagerTest {
    private fun workInfo(
        state: WorkInfo.State,
        progress: Data = Data.EMPTY,
        output: Data = Data.EMPTY,
    ): WorkInfo =
        WorkInfo(
            id = UUID.randomUUID(),
            state = state,
            tags = emptySet(),
            outputData = output,
            progress = progress,
            runAttemptCount = 0,
            generation = 0,
        )

    @Test
    fun `idle when no work is actively running or failed including enqueued or blocked`() {
        assertEquals(SyncIndexingStatus.Idle, computeSyncIndexingStatus(emptyList(), emptyList()))
        assertEquals(
            SyncIndexingStatus.Idle,
            computeSyncIndexingStatus(
                listOf(workInfo(WorkInfo.State.ENQUEUED)),
                listOf(workInfo(WorkInfo.State.BLOCKED)),
            ),
        )
        assertEquals(
            SyncIndexingStatus.Idle,
            computeSyncIndexingStatus(
                listOf(workInfo(WorkInfo.State.SUCCEEDED)),
                listOf(workInfo(WorkInfo.State.CANCELLED)),
            ),
        )
    }

    @Test
    fun `running initial sync surfaces live label and clamped progress fraction`() {
        val status =
            computeSyncIndexingStatus(
                initialInfos =
                    listOf(
                        workInfo(
                            state = WorkInfo.State.RUNNING,
                            progress =
                                workDataOf(
                                    InitialSyncWorker.KEY_PROGRESS_STATUS to "Syncing updates (4/10)...",
                                    InitialSyncWorker.KEY_PROGRESS_FRACTION to 0.4f,
                                    InitialSyncWorker.KEY_APPLIED_COUNT to 4L,
                                    InitialSyncWorker.KEY_TOTAL_ESTIMATE to 10L,
                                ),
                        ),
                    ),
                regenInfos = emptyList(),
            )

        assertEquals(
            SyncIndexingStatus.Running(
                phase = SyncIndexingPhase.CLOUD_SYNC,
                appliedCount = 4,
                totalCount = 10,
                progressFraction = 0.4f,
            ),
            status,
        )
    }

    @Test
    fun `running embedding regeneration surfaces item count and indeterminate fallback`() {
        val determinate =
            computeSyncIndexingStatus(
                initialInfos = emptyList(),
                regenInfos =
                    listOf(
                        workInfo(
                            state = WorkInfo.State.RUNNING,
                            progress =
                                workDataOf(
                                    EmbeddingRegenerationWorker.KEY_CURRENT to 5,
                                    EmbeddingRegenerationWorker.KEY_TOTAL to 20,
                                    EmbeddingRegenerationWorker.KEY_FRACTION to 0.25f,
                                ),
                        ),
                    ),
            )
        assertEquals(
            SyncIndexingStatus.Running(
                phase = SyncIndexingPhase.EMBEDDING_INDEXING,
                appliedCount = 5,
                totalCount = 20,
                progressFraction = 0.25f,
            ),
            determinate,
        )

        val indeterminate =
            computeSyncIndexingStatus(
                initialInfos = listOf(workInfo(WorkInfo.State.SUCCEEDED)),
                regenInfos = listOf(workInfo(state = WorkInfo.State.RUNNING)),
            )
        assertEquals(
            SyncIndexingStatus.Running(
                phase = SyncIndexingPhase.EMBEDDING_INDEXING,
                appliedCount = 0,
                totalCount = null,
                progressFraction = null,
            ),
            indeterminate,
        )
    }

    @Test
    fun `failed worker surfaces failure message unless the other worker is running`() {
        val initialFailed =
            computeSyncIndexingStatus(
                initialInfos =
                    listOf(
                        workInfo(
                            state = WorkInfo.State.FAILED,
                            output = workDataOf(InitialSyncWorker.KEY_PROGRESS_STATUS to "Network timeout"),
                        ),
                    ),
                regenInfos = emptyList(),
            )
        assertEquals(
            SyncIndexingStatus.Failed(phase = SyncIndexingPhase.CLOUD_SYNC, reason = "Network timeout"),
            initialFailed,
        )

        val regenFailed =
            computeSyncIndexingStatus(
                initialInfos = emptyList(),
                regenInfos =
                    listOf(
                        workInfo(
                            state = WorkInfo.State.FAILED,
                            output = workDataOf(EmbeddingRegenerationWorker.KEY_ERROR to "Indexing error"),
                        ),
                    ),
            )
        assertEquals(
            SyncIndexingStatus.Failed(phase = SyncIndexingPhase.EMBEDDING_INDEXING, reason = "Indexing error"),
            regenFailed,
        )

        val runningOverridesFailed =
            computeSyncIndexingStatus(
                initialInfos =
                    listOf(
                        workInfo(
                            state = WorkInfo.State.FAILED,
                            output = workDataOf(InitialSyncWorker.KEY_PROGRESS_STATUS to "Old error"),
                        ),
                    ),
                regenInfos =
                    listOf(
                        workInfo(
                            state = WorkInfo.State.RUNNING,
                            progress =
                                workDataOf(
                                    EmbeddingRegenerationWorker.KEY_CURRENT to 1,
                                    EmbeddingRegenerationWorker.KEY_TOTAL to 2,
                                    EmbeddingRegenerationWorker.KEY_FRACTION to 0.5f,
                                ),
                        ),
                    ),
            )
        assertEquals(
            SyncIndexingStatus.Running(
                phase = SyncIndexingPhase.EMBEDDING_INDEXING,
                appliedCount = 1,
                totalCount = 2,
                progressFraction = 0.5f,
            ),
            runningOverridesFailed,
        )
    }
}
