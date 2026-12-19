package com.browntowndev.enclave.core.infrastructure.data.repository

import com.browntowndev.enclave.application.port.inference.AuthProvider
import com.browntowndev.enclave.domain.model.chat.ChatId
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

class ProviderAuthPromptCoordinatorTest {
    @Test
    fun `requestAuth exposes pending request and resolves connected or cancelled`() =
        runTest {
            val coordinator = ProviderAuthPromptCoordinator()

            val connectedJob = async { coordinator.requestAuth(ChatId("c1"), AuthProvider.GITHUB) }
            val pending = withTimeout(1_000) { coordinator.pendingRequest.first { it != null } }!!
            assertEquals(ChatId("c1"), pending.chatId)
            assertEquals(AuthProvider.GITHUB, pending.provider)

            coordinator.resolve("wrong-id", connected = true)
            assertFalse(connectedJob.isCompleted)

            coordinator.resolve(pending.requestId, connected = true)
            // Duplicate resolve is idempotent and must not affect subsequent requests.
            coordinator.resolve(pending.requestId, connected = false)
            assertTrue(connectedJob.await())
            assertNull(coordinator.pendingRequest.value)

            val cancelledJob = async { coordinator.requestAuth(ChatId("c1"), AuthProvider.GITHUB) }
            val pendingCancel = withTimeout(1_000) { coordinator.pendingRequest.first { it != null } }!!
            coordinator.resolve(pendingCancel.requestId, connected = false)
            assertFalse(cancelledJob.await())
            assertNull(coordinator.pendingRequest.value)
        }

    @Test
    fun `timeout resolves false and clears pending state`() =
        runTest {
            val coordinator = ProviderAuthPromptCoordinator(timeoutMillis = 50L)
            assertFalse(coordinator.requestAuth(ChatId("c1"), AuthProvider.GITHUB))
            assertNull(coordinator.pendingRequest.value)
        }

    @Test
    fun `cancellation clears pending request and unblocks mutex`() =
        runTest {
            val coordinator = ProviderAuthPromptCoordinator()
            val cancelledJob = async { coordinator.requestAuth(ChatId("c1"), AuthProvider.GITHUB) }
            withTimeout(1_000) { coordinator.pendingRequest.first { it != null } }
            cancelledJob.cancelAndJoin()
            assertNull(coordinator.pendingRequest.value)

            val nextJob = async { coordinator.requestAuth(ChatId("c2"), AuthProvider.GITHUB) }
            val pendingNext = withTimeout(1_000) { coordinator.pendingRequest.first { it != null } }!!
            coordinator.resolve(pendingNext.requestId, connected = true)
            assertTrue(nextJob.await())
        }
}
