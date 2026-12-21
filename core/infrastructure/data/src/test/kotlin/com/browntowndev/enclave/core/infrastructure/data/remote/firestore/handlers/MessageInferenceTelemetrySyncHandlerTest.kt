@file:Suppress("ForbiddenMockKInTests")

// MockK retained only for the Firebase Firestore SDK surface (DocumentSnapshot), which has no JVM fake.

package com.browntowndev.enclave.core.infrastructure.data.remote.firestore.handlers

import com.browntowndev.enclave.core.infrastructure.data.FakeMessageDaos
import com.browntowndev.enclave.core.infrastructure.data.local.MessageDao
import com.browntowndev.enclave.core.infrastructure.data.local.MessageEntity
import com.browntowndev.enclave.core.infrastructure.data.local.MessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.mapper.telemetry.toEntity
import com.browntowndev.enclave.core.infrastructure.data.remote.UpsertLocalOutcome
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FakeMessageInferenceTelemetryDao
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.FirestoreSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.firestore.testSyncContext
import com.browntowndev.enclave.core.infrastructure.data.remote.testFirestoreSyncDaos
import com.browntowndev.enclave.domain.model.chat.MessageState
import com.browntowndev.enclave.domain.model.chat.Role
import com.browntowndev.enclave.domain.telemetry.TelemetryTestFixtures
import com.google.firebase.firestore.DocumentSnapshot
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.junit.jupiter.RobolectricExtension

@ExtendWith(RobolectricExtension::class)
@Tag("slow")
class MessageInferenceTelemetrySyncHandlerTest {
    private val telemetryDao = FakeMessageInferenceTelemetryDao()
    private val messageDaos = FakeMessageDaos()
    private lateinit var handler: MessageInferenceTelemetrySyncHandler

    companion object {
        private const val UPDATED_AT = 5_000L
    }

    @BeforeEach
    fun setup() {
        messageDaos.store.putMessage(parentMessage())
        handler = MessageInferenceTelemetrySyncHandler(createContext(telemetryDao, messageDaos.dao))
    }

    @Test
    fun `upsertLocal skips telemetry whose parent message is missing`() =
        runTest {
            val orphanHandler =
                MessageInferenceTelemetrySyncHandler(createContext(telemetryDao, FakeMessageDaos().dao))
            val entity =
                TelemetryTestFixtures.telOpenAi1.toEntity().copy(updatedAt = UPDATED_AT, pendingSync = 0)

            val outcome =
                orphanHandler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)

            assertTrue(
                telemetryDao.entities.isEmpty() && telemetryDao.upsertCalls.isEmpty(),
                "orphaned telemetry must not be written, was ${telemetryDao.entities}",
            )
            val reason =
                (outcome as? UpsertLocalOutcome.Skipped)?.reason
                    ?: error("expected a typed Skipped outcome, was $outcome")
            assertTrue(
                reason.contains(entity.id) && reason.contains(entity.messageId),
                "expected the skip reason to name the telemetry and its message, was $reason",
            )
        }

    @Test
    fun `upsertLocal skips child before parent then applies on re-apply after parent lands`() =
        runTest {
            val orderingMessageDaos = FakeMessageDaos()
            val orderingHandler =
                MessageInferenceTelemetrySyncHandler(createContext(telemetryDao, orderingMessageDaos.dao))
            val entity =
                TelemetryTestFixtures.telOpenAi1.toEntity().copy(updatedAt = UPDATED_AT, pendingSync = 0)

            val first =
                orderingHandler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)
            assertTrue(first is UpsertLocalOutcome.Skipped, "child before parent must skip, was $first")
            assertTrue(telemetryDao.entities.isEmpty(), "nothing may be inserted before the parent lands")

            orderingMessageDaos.store.putMessage(parentMessage())
            val second =
                orderingHandler.upsertLocal(entity, mockk<DocumentSnapshot>(relaxed = true), overwrite = false)

            assertEquals(UpsertLocalOutcome.Applied, second)
            assertEquals(entity, telemetryDao.entities[entity.id])
        }

    @Test
    fun `upsertLocal writes telemetry when parent message is soft-deleted`() =
        runTest {
            val deletedParentDaos = FakeMessageDaos()
            deletedParentDaos.store.putMessage(parentMessage(deleted = true))
            val deletedParentHandler =
                MessageInferenceTelemetrySyncHandler(createContext(telemetryDao, deletedParentDaos.dao))
            val entity =
                TelemetryTestFixtures.telOpenAi1.toEntity().copy(updatedAt = UPDATED_AT, pendingSync = 0)

            val outcome =
                deletedParentHandler.upsertLocal(
                    entity,
                    mockk<DocumentSnapshot>(relaxed = true),
                    overwrite = false,
                )

            assertEquals(UpsertLocalOutcome.Applied, outcome)
            assertEquals(entity, telemetryDao.entities[entity.id])
        }

    private fun parentMessage(deleted: Boolean = false) =
        MessageEntity(
            id = TelemetryTestFixtures.mOpenAi1,
            chatId = TelemetryTestFixtures.chat1,
            content = "",
            role = Role.ASSISTANT,
            messageState = MessageState.COMPLETE,
            deleted = deleted,
        )

    @Test
    fun `upsertLocal coalesces null token fields on equal updated_at`() =
        runTest {
            val existing =
                TelemetryTestFixtures.telOpenAi1
                    .toEntity()
                    .copy(
                        updatedAt = UPDATED_AT,
                        pendingSync = 1,
                    )
            val remote =
                existing.copy(
                    inputTokens = null,
                    outputTokens = null,
                    reasoningTokens = null,
                    cacheReadInputTokens = null,
                    firstOutputTokenAtMs = null,
                    completedAtMs = null,
                    costUsdDecimal = null,
                    pendingSync = 0,
                )
            telemetryDao.entities[existing.id] = existing

            handler.upsertLocal(
                entity = remote,
                doc = mockk<DocumentSnapshot>(relaxed = true),
                overwrite = false,
            )

            // Coalesced merge matches the local row (except pendingSync), so the handler must not
            // upsert a remote doc that would have clobbered token columns with nulls.
            assertTrue(telemetryDao.upsertCalls.isEmpty())
        }

    @Test
    fun `upsertLocal coalesces null token fields and upserts when remote adds completedAt`() =
        runTest {
            val existing =
                TelemetryTestFixtures.telOpenAi1
                    .toEntity()
                    .copy(
                        updatedAt = UPDATED_AT,
                        pendingSync = 1,
                        completedAtMs = null,
                    )
            val remote =
                existing.copy(
                    inputTokens = null,
                    outputTokens = null,
                    reasoningTokens = null,
                    cacheReadInputTokens = null,
                    completedAtMs = 9_999L,
                    pendingSync = 0,
                )
            telemetryDao.entities[existing.id] = existing

            handler.upsertLocal(
                entity = remote,
                doc = mockk<DocumentSnapshot>(relaxed = true),
                overwrite = false,
            )

            assertEquals(1, telemetryDao.upsertCalls.size)
            val merged = telemetryDao.upsertCalls.single()
            assertEquals(1_000, merged.inputTokens)
            assertEquals(200, merged.outputTokens)
            assertEquals(9_999L, merged.completedAtMs)
            assertEquals(0, merged.pendingSync)
        }

    private fun createContext(
        telemetryDao: MessageInferenceTelemetryDao,
        messageDao: MessageDao,
    ): FirestoreSyncContext =
        testSyncContext(
            daos = testFirestoreSyncDaos(messageDao = messageDao, messageInferenceTelemetryDao = telemetryDao),
        )
}
