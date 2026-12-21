package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.feature.chat.FakeChatUseCases
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.feature.chat.FakeListenToSpeechUseCase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * ENC-1157 coordinator seams: raw-preserving undo after a prompt-mode
 * cleanup, and the visible cloud->local fallback flag.
 */
class SpeechInputCoordinatorTranscriptionTest {
    private fun coordinator(fake: FakeListenToSpeechUseCase): SpeechInputCoordinator =
        SpeechInputCoordinator(
            chatUseCases = FakeChatUseCases(listenToSpeechUseCase = fake),
            errorHandler = FakeViewModelErrorHandler(),
            loggingPort = FakeLoggingPort(),
        )

    @Test
    fun undoCleanup_restoresRawAfterPolishedFinalText() =
        runTest {
            val fake = FakeListenToSpeechUseCase()
            val coordinator = coordinator(fake)
            val job = Job(coroutineContext[Job])
            val child = CoroutineScope(coroutineContext + job)
            val inserted = mutableListOf<String>()
            coordinator.observeResults(child) { inserted += it }

            coordinator.startListening(child, "")
            advanceUntilIdle() // let the fake's event flow gain a subscriber
            fake.events.emit(
                SpeechState.FinalText(text = "Hello world", rawText = "hello   world"),
            )
            advanceUntilIdle()

            assertEquals(listOf("Hello world"), inserted)
            assertTrue(coordinator.canUndoCleanup.value)
            assertEquals("hello   world", coordinator.undoCleanup())
            // Undo is consumed: affordance clears and a second undo is a no-op.
            assertFalse(coordinator.canUndoCleanup.value)
            assertNull(coordinator.undoCleanup())
            assertFalse(coordinator.cloudFallbackUsed.value)
            job.cancel()
        }

    @Test
    fun cloudFallbackFlag_setWhenLocalFallbackUsed() =
        runTest {
            val fake = FakeListenToSpeechUseCase()
            val coordinator = coordinator(fake)
            val job = Job(coroutineContext[Job])
            val child = CoroutineScope(coroutineContext + job)
            coordinator.observeResults(child) {}

            coordinator.startListening(child, "")
            advanceUntilIdle() // let the fake's event flow gain a subscriber
            fake.events.emit(
                SpeechState.FinalText(
                    text = "local words",
                    rawText = "local words",
                    usedLocalFallback = true,
                ),
            )
            advanceUntilIdle()

            assertTrue(coordinator.cloudFallbackUsed.value)
            // Raw == applied: nothing to undo, and no undo affordance.
            assertFalse(coordinator.canUndoCleanup.value)
            assertNull(coordinator.undoCleanup())
            job.cancel()
        }
}
