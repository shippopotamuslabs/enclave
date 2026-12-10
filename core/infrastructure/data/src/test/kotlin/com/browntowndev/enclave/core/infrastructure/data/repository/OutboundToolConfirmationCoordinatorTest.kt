package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.domain.model.chat.ChatId
import com.browntowndev.enclave.domain.model.inference.ToolDefinition
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class OutboundToolConfirmationCoordinatorTest {
    @Test
    fun `requestConfirmation exposes pending request and resolves approve or deny`() =
        runTest {
            val coordinator = OutboundToolConfirmationCoordinator()

            val approvedDeferred =
                async {
                    coordinator.requestConfirmation(ChatId("c1"), ToolDefinition.WEB_EXTRACT.name)
                }
            val pendingApprove = withTimeout(1_000) { coordinator.pendingRequest.first { it != null } }!!
            assertEquals(ChatId("c1"), pendingApprove.chatId)
            assertEquals(ToolDefinition.WEB_EXTRACT.name, pendingApprove.toolName)

            coordinator.resolve("wrong-id", approved = true)
            assertFalse(approvedDeferred.isCompleted)

            coordinator.resolve(pendingApprove.requestId, approved = true)
            assertTrue(approvedDeferred.await())
            assertNull(coordinator.pendingRequest.value)

            val deniedDeferred =
                async {
                    coordinator.requestConfirmation(ChatId("c1"), ToolDefinition.GENERATE_IMAGE.name)
                }
            val pendingDeny = withTimeout(1_000) { coordinator.pendingRequest.first { it != null } }!!
            coordinator.resolve(pendingDeny.requestId, approved = false)
            assertFalse(deniedDeferred.await())
            assertNull(coordinator.pendingRequest.value)
        }

    @Test
    fun `cancellation clears pending confirmation and unblocks mutex`() =
        runTest {
            val coordinator = OutboundToolConfirmationCoordinator()
            val cancelledJob =
                async {
                    coordinator.requestConfirmation(ChatId("c1"), ToolDefinition.WEB_SEARCH.name)
                }
            withTimeout(1_000) { coordinator.pendingRequest.first { it != null } }
            cancelledJob.cancelAndJoin()
            assertNull(coordinator.pendingRequest.value)

            val nextJob =
                async {
                    coordinator.requestConfirmation(ChatId("c2"), ToolDefinition.WEB_EXTRACT.name)
                }
            val pendingNext = withTimeout(1_000) { coordinator.pendingRequest.first { it != null } }!!
            coordinator.resolve(pendingNext.requestId, approved = true)
            assertTrue(nextJob.await())
        }
}
