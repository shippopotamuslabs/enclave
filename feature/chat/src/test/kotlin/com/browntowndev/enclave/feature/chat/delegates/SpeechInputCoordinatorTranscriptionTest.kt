package com.browntowndev.enclave.feature.chat.delegates

import com.browntowndev.enclave.application.port.inference.StreamingSttPort
import com.browntowndev.enclave.application.port.inference.WhisperInferencePort
import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.application.usecase.chat.ListenToSpeechUseCase
import com.browntowndev.enclave.core.testing.FakeLoggingPort
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.feature.chat.FakeChatUseCases
import com.browntowndev.enclave.core.testing.FakeViewModelErrorHandler
import com.browntowndev.enclave.feature.chat.FakeListenToSpeechUseCase
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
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
            coordinator.observeResults { inserted += it }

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
            coordinator.observeResults {}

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

    @Test
    fun cloudFailureAfterPartial_localTranscribesBufferedAudioAndReplacesPartial() =
        runTest {
            val whisper = RecordingWhisper(transcript = "local words")
            val coordinator =
                realCoordinator(
                    whisper = whisper,
                    mode = TranscriptionMode.CLOUD,
                    streaming =
                        StreamingSttPort { audio ->
                            flow {
                                var chunks = 0
                                audio.collect {
                                    if (++chunks == 1) emit(StreamingSttEvent.Partial("loc"))
                                }
                                emit(StreamingSttEvent.Failed(StreamingSttFailure.NETWORK_ERROR))
                            }
                        },
                )
            val job = Job(coroutineContext[Job])
            val child = CoroutineScope(coroutineContext + job)
            val inserted = mutableListOf<String>()
            coordinator.observeResults { inserted += it }

            coordinator.startListening(child, "")
            advanceUntilIdle()

            assertEquals(listOf("local words"), inserted)
            assertTrue(coordinator.cloudFallbackUsed.value)
            assertEquals(1, whisper.transcribeCalls)
            assertTrue(
                whisper.lastSamples.contentEquals(
                    FloatArray(960) { index -> if (index < 640) 0.05f else 0f },
                ),
            )
            job.cancel()
        }

    @Test
    fun cloudSuccess_landsCloudTextWithoutFallbackNotice() =
        runTest {
            val whisper = RecordingWhisper(transcript = "local words")
            val coordinator =
                realCoordinator(
                    whisper = whisper,
                    mode = TranscriptionMode.CLOUD,
                    streaming =
                        StreamingSttPort { audio ->
                            flow {
                                audio.collect { }
                                emit(StreamingSttEvent.Final("cloud words"))
                            }
                        },
                )
            val job = Job(coroutineContext[Job])
            val child = CoroutineScope(coroutineContext + job)
            val inserted = mutableListOf<String>()
            coordinator.observeResults { inserted += it }

            coordinator.startListening(child, "")
            advanceUntilIdle()

            assertEquals(listOf("cloud words"), inserted)
            assertFalse(coordinator.cloudFallbackUsed.value)
            assertEquals(0, whisper.transcribeCalls)
            job.cancel()
        }

    @Test
    fun localMode_neverStreamsToCloudAndShowsNoFallbackNotice() =
        runTest {
            val whisper = RecordingWhisper(transcript = "local words")
            var streamCalls = 0
            val coordinator =
                realCoordinator(
                    whisper = whisper,
                    mode = TranscriptionMode.LOCAL,
                    streaming =
                        StreamingSttPort {
                            streamCalls++
                            flowOf(StreamingSttEvent.Failed(StreamingSttFailure.SIGNED_OUT))
                        },
                )
            val job = Job(coroutineContext[Job])
            val child = CoroutineScope(coroutineContext + job)
            val inserted = mutableListOf<String>()
            coordinator.observeResults { inserted += it }

            coordinator.startListening(child, "")
            advanceUntilIdle()

            assertEquals(listOf("local words"), inserted)
            assertFalse(coordinator.cloudFallbackUsed.value)
            assertEquals(0, streamCalls)
            assertEquals(1, whisper.transcribeCalls)
            job.cancel()
        }

    @Test
    fun editAfterDictation_clearsUndo() =
        runTest {
            val fake = FakeListenToSpeechUseCase()
            val coordinator = coordinator(fake)
            val job = Job(coroutineContext[Job])
            val child = CoroutineScope(coroutineContext + job)
            dictatePolished(child, coordinator, fake)

            assertTrue(coordinator.canUndoCleanup.value)
            // The dictation insertion itself still matches the inserted text.
            coordinator.onInputChanged("Hello world")
            assertTrue(coordinator.canUndoCleanup.value)

            coordinator.onInputChanged("Hello world!")
            assertFalse(coordinator.canUndoCleanup.value)
            assertNull(coordinator.undoCleanup())
            job.cancel()
        }

    @Test
    fun sendAfterDictation_clearsUndo() =
        runTest {
            val fake = FakeListenToSpeechUseCase()
            val coordinator = coordinator(fake)
            val job = Job(coroutineContext[Job])
            val child = CoroutineScope(coroutineContext + job)
            dictatePolished(child, coordinator, fake)

            assertTrue(coordinator.canUndoCleanup.value)
            // ChatViewModel's send onInputCleared callback clears speech undo state.
            coordinator.clearUndoState()
            assertFalse(coordinator.canUndoCleanup.value)
            assertNull(coordinator.undoCleanup())
            job.cancel()
        }

    @Test
    fun restartAfterDictation_clearsUndo() =
        runTest {
            val fake = FakeListenToSpeechUseCase()
            val coordinator = coordinator(fake)
            val job = Job(coroutineContext[Job])
            val child = CoroutineScope(coroutineContext + job)
            dictatePolished(child, coordinator, fake)

            assertTrue(coordinator.canUndoCleanup.value)
            coordinator.startListening(child, "Hello world")
            assertFalse(coordinator.canUndoCleanup.value)
            assertNull(coordinator.undoCleanup())
            job.cancel()
        }

    @Test
    fun stopAfterDictation_clearsUndo() =
        runTest {
            val fake = FakeListenToSpeechUseCase()
            val coordinator = coordinator(fake)
            val job = Job(coroutineContext[Job])
            val child = CoroutineScope(coroutineContext + job)
            dictatePolished(child, coordinator, fake)

            assertTrue(coordinator.canUndoCleanup.value)
            coordinator.stopListening()
            assertFalse(coordinator.canUndoCleanup.value)
            assertNull(coordinator.undoCleanup())
            job.cancel()
        }

    private suspend fun TestScope.dictatePolished(
        child: CoroutineScope,
        coordinator: SpeechInputCoordinator,
        fake: FakeListenToSpeechUseCase,
    ) {
        coordinator.observeResults {}
        coordinator.startListening(child, "")
        advanceUntilIdle()
        fake.events.emit(
            SpeechState.FinalText(text = "Hello world", rawText = "hello   world"),
        )
        advanceUntilIdle()
    }

    private fun realCoordinator(
        whisper: RecordingWhisper,
        mode: TranscriptionMode,
        streaming: StreamingSttPort,
    ): SpeechInputCoordinator {
        val clock = FailSoftClock()
        val real =
            ListenToSpeechUseCase(
                audioCapturePort = FailSoftAudioCapture(clock),
                whisperInferencePort = whisper,
                utilityModelFilePort = FailSoftUtilityModelFile(),
                clock = clock,
                settingsPort = FakeSettingsPort(SettingsData(transcriptionMode = mode)),
                streamingSttPort = streaming,
            )
        return coordinator(DelegatingListenToSpeechUseCase(real))
    }
}

private class DelegatingListenToSpeechUseCase(
    private val delegate: ListenToSpeechUseCase,
) : FakeListenToSpeechUseCase() {
    override fun invoke(
        initialText: String,
        stopSignal: StateFlow<Boolean>,
        isPromptMode: Boolean,
    ): Flow<SpeechState> = delegate(initialText, stopSignal, isPromptMode)
}

private class FailSoftClock : Clock {
    var now: Long = 0L

    override fun currentTimeMillis(): Long = now
}

private class FailSoftAudioCapture(
    private val clock: FailSoftClock,
) : AudioCapturePort {
    override fun audioChunks(): Flow<FloatArray> =
        flow {
            for ((timeMs, samples) in chunks()) {
                clock.now = timeMs
                emit(samples)
                yield()
            }
        }

    private fun chunks(): List<Pair<Long, FloatArray>> =
        listOf(
            0L to FloatArray(320) { 0.05f },
            1_000L to FloatArray(320) { 0.05f },
            11_001L to FloatArray(320),
        )
}

private class RecordingWhisper(
    private val transcript: String,
) : WhisperInferencePort {
    var transcribeCalls = 0
    var lastSamples: FloatArray? = null

    override suspend fun initialize(modelPath: DownloadedModelPath) = Unit

    override suspend fun transcribe(samples: FloatArray): String {
        transcribeCalls += 1
        lastSamples = samples
        return transcript
    }

    override suspend fun close() = Unit
}

private class FailSoftUtilityModelFile : UtilityModelFilePort {
    override suspend fun resolveUtilityModelPath(utilityType: UtilityType): DownloadedModelPath? =
        DownloadedModelPath("/models/ggml-base.en.bin")

    override suspend fun resolveLocalModelPath(
        metadata: com.browntowndev.enclave.domain.model.config.LocalModelMetadata,
    ): DownloadedModelPath? = null
}
