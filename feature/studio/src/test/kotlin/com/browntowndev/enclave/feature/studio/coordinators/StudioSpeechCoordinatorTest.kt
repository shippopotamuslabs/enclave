package com.browntowndev.enclave.feature.studio.coordinators

import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.usecase.chat.ListenToSpeechUseCase
import com.browntowndev.enclave.core.testing.FakeAudioCapture
import com.browntowndev.enclave.core.testing.FakeUtilityModelFile
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.core.testing.FakeWhisperInference
import com.browntowndev.enclave.core.testing.TestClock
import com.browntowndev.enclave.domain.model.telemetry.FailureClassification
import com.browntowndev.enclave.domain.model.telemetry.OperationErrorType
import com.browntowndev.enclave.feature.studio.FakeChatUseCases
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import com.browntowndev.enclave.application.port.inference.StreamingSttPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure

@OptIn(ExperimentalCoroutinesApi::class)
class StudioSpeechCoordinatorTest {
    private class ThrowingListenToSpeechUseCase :
        ListenToSpeechUseCase(
            FakeAudioCapture(),
            FakeWhisperInference(),
            FakeUtilityModelFile(),
            TestClock(),
            FakeSettingsPort(),
            StreamingSttPort { kotlinx.coroutines.flow.flowOf(StreamingSttEvent.Failed(StreamingSttFailure.SIGNED_OUT)) },
        ) {
            override operator fun invoke(
                initialText: String,
                stopSignal: StateFlow<Boolean>,
                isPromptMode: Boolean,
            ): Flow<SpeechState> =
                flow {
                    throw IllegalStateException("mic boom")
                }
        }

    @Test
    fun `upstream failure surfaces deliberate speech error and records handler error`() =
        runTest {
            val errorHandler = FakeViewModelErrorHandler()
            val coordinator =
                StudioSpeechCoordinator(
                    FakeChatUseCases(ThrowingListenToSpeechUseCase()),
                    errorHandler,
                )

            coordinator.onMicClick(this, currentPrompt = "")
            advanceUntilIdle()

            assertEquals(SpeechState.Error("Speech transcription failed."), coordinator.speechState.value)
            assertEquals(listOf("studio.speech.transcription"), errorHandler.handledOperationNames)
            assertEquals(listOf(FailureClassification.EXPECTED), errorHandler.handledClassifications)
            assertEquals(listOf("studio_speech_transcription_failed"), errorHandler.handledMessages)
            assertEquals(listOf("Speech transcription failed."), errorHandler.handledUserMessages)
            assertEquals(listOf(OperationErrorType.HTTP_5XX), errorHandler.handledRequests.map { it.errorType })
        }

    private class CancellingListenToSpeechUseCase :
        ListenToSpeechUseCase(
            FakeAudioCapture(),
            FakeWhisperInference(),
            FakeUtilityModelFile(),
            TestClock(),
            FakeSettingsPort(),
            StreamingSttPort { kotlinx.coroutines.flow.flowOf(StreamingSttEvent.Failed(StreamingSttFailure.SIGNED_OUT)) },
        ) {
            override operator fun invoke(
                initialText: String,
                stopSignal: StateFlow<Boolean>,
                isPromptMode: Boolean,
            ): Flow<SpeechState> =
                flow {
                    throw CancellationException("cancelled")
                }
        }

    @Test
    fun `cancellation emits no handler record and leaves speech idle`() =
        runTest {
            val errorHandler = FakeViewModelErrorHandler()
            val coordinator =
                StudioSpeechCoordinator(
                    FakeChatUseCases(CancellingListenToSpeechUseCase()),
                    errorHandler,
                )

            coordinator.onMicClick(this, currentPrompt = "")
            advanceUntilIdle()

            assertTrue(errorHandler.handledRequests.isEmpty())
            assertEquals(SpeechState.Idle, coordinator.speechState.value)
        }
}
