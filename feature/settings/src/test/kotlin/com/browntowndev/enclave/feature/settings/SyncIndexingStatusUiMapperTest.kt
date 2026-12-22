package com.browntowndev.enclave.feature.settings

import com.browntowndev.enclave.domain.model.sync.SyncIndexingPhase
import com.browntowndev.enclave.domain.model.sync.SyncIndexingStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class SyncIndexingStatusUiMapperTest {
    @Test
    fun `cloud sync failure maps to generic copy without the raw reason`() {
        val ui =
            SyncIndexingStatus
                .Failed(
                    phase = SyncIndexingPhase.CLOUD_SYNC,
                    reason = "SQLiteConstraintException: FOREIGN KEY constraint failed",
                ).toUi()

        assertEquals(SyncIndexingStatusUi.Failed("Cloud sync failed"), ui)
    }

    @Test
    fun `embedding indexing failure maps to generic copy without the raw reason`() {
        val ui =
            SyncIndexingStatus
                .Failed(
                    phase = SyncIndexingPhase.EMBEDDING_INDEXING,
                    reason = "SQLiteConstraintException: FOREIGN KEY constraint failed",
                ).toUi()

        assertEquals(SyncIndexingStatusUi.Failed("Data indexing failed"), ui)
    }

    @Test
    fun `failure without a reason still maps by phase`() {
        val ui =
            SyncIndexingStatus.Failed(phase = SyncIndexingPhase.CLOUD_SYNC, reason = null).toUi()

        assertEquals(SyncIndexingStatusUi.Failed("Cloud sync failed"), ui)
    }
}
