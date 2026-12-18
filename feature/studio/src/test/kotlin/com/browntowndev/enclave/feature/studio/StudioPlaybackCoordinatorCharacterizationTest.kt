package com.browntowndev.enclave.feature.studio

import com.browntowndev.enclave.application.port.media.TtsPlaybackStatus
import com.browntowndev.enclave.application.usecase.media.StudioTtsPlaybackUseCase
import com.browntowndev.enclave.core.testing.FakeTtsPlaybackController
import com.browntowndev.enclave.feature.studio.coordinators.StudioPlaybackCoordinator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test

/**
 * ENC-895 characterization pins for [StudioPlaybackCoordinator]'s manual
 * status collect, written before converting it to a derived pipeline.
 * Pins: only Playing raises the flag, terminal statuses clear it,
 * non-terminal non-Playing statuses leave it unchanged, the
 * provider-assigned gate runs before any playback, and stop clears
 * the flag synchronously.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Tag("characterization")
class StudioPlaybackCoordinatorCharacterizationTest {
    private val controller = FakeTtsPlaybackController()
    private val statusFlow = MutableStateFlow<TtsPlaybackStatus>(TtsPlaybackStatus.Initializing)
    private val coordinator = StudioPlaybackCoordinator(StudioTtsPlaybackUseCase(controller))

    @Test
    fun `playing raises the flag and a terminal status clears it`() =
        runTest {
            controller.playbackFlow = statusFlow
            assertFalse(coordinator.isPlayingTts.value)

            coordinator.onPlayTts("hello", CoroutineScope(UnconfinedTestDispatcher(testScheduler))) { true }
            advanceUntilIdle()
            // Initializing is neither Playing nor terminal: flag stays down.
            assertFalse(coordinator.isPlayingTts.value)
            assertEquals(listOf("hello"), controller.playCalls)

            statusFlow.value = TtsPlaybackStatus.Playing
            advanceUntilIdle()
            assertTrue(coordinator.isPlayingTts.value)

            // Paused is non-terminal and not Playing: flag is left unchanged.
            statusFlow.value = TtsPlaybackStatus.Paused
            advanceUntilIdle()
            assertTrue(coordinator.isPlayingTts.value)

            statusFlow.value = TtsPlaybackStatus.Completed
            advanceUntilIdle()
            assertFalse(coordinator.isPlayingTts.value)
        }

    @Test
    fun `error status clears the flag`() =
        runTest {
            controller.playbackFlow = statusFlow
            coordinator.onPlayTts("hello", CoroutineScope(UnconfinedTestDispatcher(testScheduler))) { true }
            advanceUntilIdle()

            statusFlow.value = TtsPlaybackStatus.Playing
            advanceUntilIdle()
            assertTrue(coordinator.isPlayingTts.value)

            statusFlow.value = TtsPlaybackStatus.Error("boom")
            advanceUntilIdle()
            assertFalse(coordinator.isPlayingTts.value)
        }

    @Test
    fun `playback never starts when no tts provider is assigned`() =
        runTest {
            controller.playbackFlow = statusFlow
            coordinator.onPlayTts("hello", CoroutineScope(UnconfinedTestDispatcher(testScheduler))) { false }
            advanceUntilIdle()

            assertTrue(controller.playCalls.isEmpty())
            assertFalse(coordinator.isPlayingTts.value)
        }

    @Test
    fun `stop clears the flag and stops the controller`() =
        runTest {
            controller.playbackFlow = statusFlow
            coordinator.onPlayTts("hello", CoroutineScope(UnconfinedTestDispatcher(testScheduler))) { true }
            advanceUntilIdle()
            statusFlow.value = TtsPlaybackStatus.Playing
            advanceUntilIdle()
            assertTrue(coordinator.isPlayingTts.value)

            val stopsBefore = controller.stopCount
            coordinator.onStopTts()
            assertFalse(coordinator.isPlayingTts.value)
            assertEquals(stopsBefore + 1, controller.stopCount)
        }
}
