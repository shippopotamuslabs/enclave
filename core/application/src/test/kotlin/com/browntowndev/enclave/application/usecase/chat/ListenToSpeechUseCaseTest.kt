package com.browntowndev.enclave.application.usecase.chat

import app.cash.turbine.test
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.application.port.inference.WhisperInferencePort
import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.domain.model.inference.ProvidedTranscriptionResult
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.application.port.inference.ProvidedTranscriptionPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ListenToSpeechUseCaseTest {
    @Test
    fun invoke_modelMissing_emitsErrorAndIdle() =
        runTest {
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(emptyList(), FakeClock()),
                    utilityModelFile = FakeUtilityModelFile(path = null),
                )

            useCase(stopSignal = MutableStateFlow(false)).test {
                assertEquals(SpeechState.ModelLoading, awaitItem())
                assertEquals(SpeechState.Error("Whisper model is not downloaded."), awaitItem())
                assertEquals(SpeechState.Idle, awaitItem())
                awaitComplete()
            }
        }

    @Test
    fun invoke_speechThenSilence_emitsFinalText() =
        runTest {
            val clock = FakeClock()
            val whisper =
                FakeWhisperInference(
                    transcripts = ArrayDeque(listOf("final words")),
                )
            val useCase =
                createUseCase(
                    audioCapture =
                        FakeAudioCapture(
                            chunks =
                                listOf(
                                    TimedChunk(timeMs = 0L, samples = speechChunk()),
                                    TimedChunk(timeMs = 1_000L, samples = speechChunk()),
                                    TimedChunk(timeMs = 11_001L, samples = silenceChunk()),
                                ),
                            clock = clock,
                        ),
                    whisper = whisper,
                    clock = clock,
                )

            useCase(initialText = "Existing", stopSignal = MutableStateFlow(false)).test {
                assertEquals(SpeechState.ModelLoading, awaitItem())
                assertIs<SpeechState.Listening>(awaitItem()) // Initial
                assertIs<SpeechState.Listening>(awaitItem()) // Chunk 1
                assertIs<SpeechState.Listening>(awaitItem()) // Chunk 2
                assertIs<SpeechState.Listening>(awaitItem()) // Chunk 3 (silence)
                assertEquals(SpeechState.Transcribing, awaitItem())
                assertEquals(SpeechState.FinalText("Existing final words"), awaitItem())
                assertEquals(SpeechState.Idle, awaitItem())
                awaitComplete()
            }
            assertEquals(listOf("/models/ggml-base.en.bin"), whisper.initializedPaths)
            assertEquals(1, whisper.transcribeCalls)
            assertEquals(1, whisper.closeCalls)
        }

    @Test
    fun invoke_stopSignalSet_emitsFinalText() =
        runTest {
            val clock = FakeClock()
            val whisper =
                FakeWhisperInference(
                    transcripts = ArrayDeque(listOf("final words")),
                )
            val stopSignal = MutableStateFlow(false)
            val useCase =
                createUseCase(
                    audioCapture =
                        FakeAudioCapture(
                            chunks =
                                listOf(
                                    TimedChunk(timeMs = 0L, samples = speechChunk()),
                                    TimedChunk(timeMs = 1_000L, samples = speechChunk()),
                                ),
                            clock = clock,
                        ),
                    whisper = whisper,
                    clock = clock,
                )

            useCase(initialText = "Existing", stopSignal = stopSignal).test {
                assertEquals(SpeechState.ModelLoading, awaitItem())
                assertIs<SpeechState.Listening>(awaitItem()) // Initial
                assertIs<SpeechState.Listening>(awaitItem()) // Chunk 1
                assertIs<SpeechState.Listening>(awaitItem()) // Chunk 2
                stopSignal.value = true
                assertEquals(SpeechState.Transcribing, awaitItem())
                assertEquals(SpeechState.FinalText("Existing final words"), awaitItem())
                assertEquals(SpeechState.Idle, awaitItem())
                awaitComplete()
            }
            assertEquals(1, whisper.transcribeCalls)
        }


    @Test
    fun invoke_cloudMode_success_transcribesWithoutLocalModel() =
        runTest {
            val clock = FakeClock()
            val whisper = FakeWhisperInference(transcripts = ArrayDeque(listOf("local words")))
            var uploadedBytes = 0
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(speechChunks(clock), clock),
                    whisper = whisper,
                    utilityModelFile = FakeUtilityModelFile(path = null),
                    clock = clock,
                    settings = cloudSettings(),
                    cloud = ProvidedTranscriptionPort { wav ->
                        uploadedBytes = wav.size
                        ProvidedTranscriptionResult.Success(text = "cloud words", language = "en")
                    },
                )

            useCase(stopSignal = MutableStateFlow(false)).test {
                assertEquals(SpeechState.ModelLoading, awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertEquals(SpeechState.Transcribing, awaitItem())
                assertEquals(
                    SpeechState.FinalText(text = "cloud words", rawText = "cloud words"),
                    awaitItem(),
                )
                assertEquals(SpeechState.Idle, awaitItem())
                awaitComplete()
            }
            assertTrue(uploadedBytes > 44)
            assertEquals(0, whisper.transcribeCalls)
        }

    @Test
    fun invoke_cloudFailure_fallsBackVisiblyToLocalOnSameBuffer() =
        runTest {
            val clock = FakeClock()
            val whisper = FakeWhisperInference(transcripts = ArrayDeque(listOf("local words")))
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(speechChunks(clock), clock),
                    whisper = whisper,
                    clock = clock,
                    settings = cloudSettings(),
                    cloud = ProvidedTranscriptionPort { ProvidedTranscriptionResult.SignedOut },
                )

            useCase(stopSignal = MutableStateFlow(false)).test {
                assertEquals(SpeechState.ModelLoading, awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertEquals(SpeechState.Transcribing, awaitItem())
                assertEquals(
                    SpeechState.FinalText(
                        text = "local words",
                        rawText = "local words",
                        usedLocalFallback = true,
                    ),
                    awaitItem(),
                )
                assertEquals(SpeechState.Idle, awaitItem())
                awaitComplete()
            }
            assertEquals(1, whisper.transcribeCalls)
        }

    @Test
    fun invoke_cloudFailureWithoutLocalModel_emitsCloudReflectingError() =
        runTest {
            val clock = FakeClock()
            val whisper = FakeWhisperInference(transcripts = ArrayDeque(listOf("local words")))
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(speechChunks(clock), clock),
                    whisper = whisper,
                    utilityModelFile = FakeUtilityModelFile(path = null),
                    clock = clock,
                    settings = cloudSettings(),
                    cloud = ProvidedTranscriptionPort { ProvidedTranscriptionResult.SignedOut },
                )

            useCase(stopSignal = MutableStateFlow(false)).test {
                assertEquals(SpeechState.ModelLoading, awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertEquals(SpeechState.Transcribing, awaitItem())
                assertEquals(
                    SpeechState.Error(
                        "Cloud transcription needs you to sign in. Local Whisper model is not downloaded.",
                    ),
                    awaitItem(),
                )
                assertEquals(SpeechState.Idle, awaitItem())
                awaitComplete()
            }
            assertEquals(0, whisper.transcribeCalls)
        }

    @Test
    fun invoke_polishedStyleOutsidePromptMode_staysRaw() =
        runTest {
            val clock = FakeClock()
            val whisper = FakeWhisperInference(transcripts = ArrayDeque(listOf("  hello   world  ")))
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(speechChunks(clock), clock),
                    whisper = whisper,
                    clock = clock,
                    settings = cloudSettings(style = DictationStyle.POLISHED),
                    cloud = ProvidedTranscriptionPort {
                        ProvidedTranscriptionResult.Success(text = "  hello   world  ")
                    },
                )

            useCase(stopSignal = MutableStateFlow(false), isPromptMode = false).test {
                assertEquals(SpeechState.ModelLoading, awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertEquals(SpeechState.Transcribing, awaitItem())
                // Raw preserved (trimmed only by the existing transcript trim).
                assertEquals(
                    SpeechState.FinalText(text = "hello   world", rawText = "hello   world"),
                    awaitItem(),
                )
                assertEquals(SpeechState.Idle, awaitItem())
                awaitComplete()
            }
        }

    @Test
    fun invoke_polishedStyleInPromptMode_cleansButPreservesRawForUndo() =
        runTest {
            val clock = FakeClock()
            val whisper = FakeWhisperInference(transcripts = ArrayDeque(listOf("unused")))
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(speechChunks(clock), clock),
                    whisper = whisper,
                    clock = clock,
                    settings = cloudSettings(style = DictationStyle.POLISHED),
                    cloud = ProvidedTranscriptionPort {
                        ProvidedTranscriptionResult.Success(text = "hello   world")
                    },
                )

            useCase(stopSignal = MutableStateFlow(false), isPromptMode = true).test {
                assertEquals(SpeechState.ModelLoading, awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertIs<SpeechState.Listening>(awaitItem())
                assertEquals(SpeechState.Transcribing, awaitItem())
                assertEquals(
                    SpeechState.FinalText(text = "Hello world", rawText = "hello   world"),
                    awaitItem(),
                )
                assertEquals(SpeechState.Idle, awaitItem())
                awaitComplete()
            }
        }

    private fun createUseCase(
        audioCapture: AudioCapturePort = FakeAudioCapture(emptyList(), FakeClock()),
        whisper: FakeWhisperInference = FakeWhisperInference(),
        utilityModelFile: UtilityModelFilePort = FakeUtilityModelFile(path = "/models/ggml-base.en.bin"),
        clock: Clock = FakeClock(),
        settings: FakeSettingsPort = FakeSettingsPort(),
        cloud: ProvidedTranscriptionPort = ProvidedTranscriptionPort {
            ProvidedTranscriptionResult.SignedOut
        },
    ): ListenToSpeechUseCase =
        ListenToSpeechUseCase(
            audioCapturePort = audioCapture,
            whisperInferencePort = whisper,
            utilityModelFilePort = utilityModelFile,
            clock = clock,
            settingsPort = settings,
            providedTranscriptionPort = cloud,
        )

    private fun cloudSettings(
        style: DictationStyle = DictationStyle.RAW,
    ) = FakeSettingsPort(
        SettingsData(transcriptionMode = TranscriptionMode.CLOUD, dictationStyle = style),
    )

    private fun speechChunks(clock: FakeClock) =
        listOf(
            TimedChunk(timeMs = 0L, samples = speechChunk()),
            TimedChunk(timeMs = 1_000L, samples = speechChunk()),
            TimedChunk(timeMs = 11_001L, samples = silenceChunk()),
        )

    private data class TimedChunk(
        val timeMs: Long,
        val samples: FloatArray,
    )

    private class FakeAudioCapture(
        private val chunks: List<TimedChunk>,
        private val clock: FakeClock,
    ) : AudioCapturePort {
        override fun audioChunks(): Flow<FloatArray> =
            flow {
                for (chunk in chunks) {
                    clock.now = chunk.timeMs
                    emit(chunk.samples)
                    yield()
                }
            }
    }

    private class FakeWhisperInference(
        private val transcripts: ArrayDeque<String> = ArrayDeque(),
        private val suspendFirstTranscription: CompletableDeferred<Unit>? = null,
    ) : WhisperInferencePort {
        val initializedPaths = mutableListOf<String>()
        var transcribeCalls = 0
        var closeCalls = 0

        override suspend fun initialize(modelPath: String) {
            initializedPaths += modelPath
        }

        override suspend fun transcribe(samples: FloatArray): String {
            transcribeCalls += 1
            if (transcribeCalls == 1 && suspendFirstTranscription != null) {
                suspendFirstTranscription.complete(Unit)
                kotlinx.coroutines.awaitCancellation()
            }
            return transcripts.removeFirstOrNull() ?: ""
        }

        override suspend fun close() {
            closeCalls += 1
        }
    }

    private class FakeUtilityModelFile(
        private val path: String?,
    ) : UtilityModelFilePort {
        override suspend fun resolveUtilityModelPath(utilityType: UtilityType): String? {
            assertEquals(UtilityType.WHISPER, utilityType)
            return path
        }

        override suspend fun resolveLocalModelPath(metadata: com.browntowndev.enclave.domain.model.config.LocalModelMetadata): String? =
            null
    }

    private class FakeClock : Clock {
        var now: Long = 0L

        override fun currentTimeMillis(): Long = now
    }

    private companion object {
        fun speechChunk(): FloatArray = FloatArray(320) { 0.05f }

        fun silenceChunk(): FloatArray = FloatArray(320) { 0.0f }
    }
}
