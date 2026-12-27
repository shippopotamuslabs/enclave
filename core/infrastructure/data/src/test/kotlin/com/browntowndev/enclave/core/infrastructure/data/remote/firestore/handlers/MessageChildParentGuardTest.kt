@file:Suppress("ForbiddenMockKInTests")

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeLibraryItemDao
import com.browntowndev.enclave.core.infrastructure.data.FakeMessageVisionAnalysisDao
import com.browntowndev.enclave.core.infrastructure.data.FakeWebSearchSourceDao
import com.browntowndev.enclave.core.infrastructure.data.local.*
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.domain.model.chat.*
import com.browntowndev.enclave.domain.model.inference.*
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class MessageChildParentGuardTest {
    @Test
    fun `vision analysis skips when parent message is missing`() =
        runTest {
            val dao = FakeMessageVisionAnalysisDao()
            val handler = VisionAnalysisSyncHandler(testSyncContext(daos = testFirestoreSyncDaos(messageVisionAnalysisDao = dao)))
            val entity =
                MessageVisionAnalysisEntity(
                    id = "va-1",
                    userMessageId = MessageId("message-1"),
                    imageUri = "",
                    promptText = "p",
                    analysisText = "a",
                    modelType = ModelType.VISION,
                    createdAt = 0L,
                    updatedAt = 1L,
                )
            val outcome = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)
            assertTrue(outcome is UpsertLocalOutcome.Skipped && dao.analysesById.isEmpty(), "was $outcome")
        }

    @Test
    fun `web search source skips when parent message is missing`() =
        runTest {
            val dao = FakeWebSearchSourceDao()
            val handler = WebSearchSourceSyncHandler(testSyncContext(daos = testFirestoreSyncDaos(webSearchSourceDao = dao)))
            val entity =
                WebSearchSourceEntity(id = "ws-1", messageId = MessageId("message-1"), title = "t", url = "u", content = "c", score = 0.0)
            val outcome = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)
            assertTrue(outcome is UpsertLocalOutcome.Skipped && dao.sourcesById.isEmpty(), "was $outcome")
        }

    @Test
    fun `document skips when parent message is missing`() =
        runTest {
            val dao = FakeLibraryItemDao()
            val handler = DocumentSyncHandler(testSyncContext(daos = testFirestoreSyncDaos(libraryItemDao = dao)))
            val entity =
                LibraryItemEntity(
                    id = "doc-1",
                    title = "t",
                    mimeType = "application/json",
                    segment = "DOCUMENTS",
                    sourceKind = "DOCGEN",
                    messageId = MessageId("message-1"),
                    documentJson = "{}",
                )
            val outcome = handler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)
            assertTrue(outcome is UpsertLocalOutcome.Skipped && dao.getItemById("doc-1") == null, "was $outcome")
        }
}
