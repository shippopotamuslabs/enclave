package com.browntowndev.enclave.application.usecase.chat

import app.cash.turbine.test
import com.browntowndev.enclave.domain.model.config.UtilityType
import com.browntowndev.enclave.domain.model.download.DownloadedModelPath
import com.browntowndev.enclave.application.port.inference.WhisperInferencePort
import com.browntowndev.enclave.application.port.media.AudioCapturePort
import com.browntowndev.enclave.application.port.media.SpeechState
import com.browntowndev.enclave.application.port.repository.UtilityModelFilePort
import com.browntowndev.enclave.domain.model.inference.StreamingSttEvent
import com.browntowndev.enclave.domain.model.inference.StreamingSttFailure
import com.browntowndev.enclave.domain.model.settings.DictationStyle
import com.browntowndev.enclave.domain.model.settings.TranscriptionMode
import com.browntowndev.enclave.application.port.inference.StreamingSttPort
import com.browntowndev.enclave.application.port.repository.SettingsData
import com.browntowndev.enclave.core.testing.FakeSettingsPort
import com.browntowndev.enclave.domain.util.Clock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.toList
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
            assertEquals(listOf(DownloadedModelPath("/models/ggml-base.en.bin")), whisper.initializedPaths)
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
    fun invoke_streamingSuccess_emitsPartialsThenFinalWithoutLocalModel() =
        runTest {
            val clock = FakeClock()
            val whisper = FakeWhisperInference(transcripts = ArrayDeque(listOf("local words")))
            var relaySamples = 0
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(speechChunks(clock), clock),
                    whisper = whisper,
                    utilityModelFile = FakeUtilityModelFile(path = null),
                    clock = clock,
                    settings = cloudSettings(),
                    streaming =
                        StreamingSttPort { audio ->
                            flow {
                                var chunks = 0
                                audio.collect { samples ->
                                    relaySamples += samples.size
                                    if (++chunks == 1) emit(StreamingSttEvent.Partial("cloud"))
                                }
                                emit(StreamingSttEvent.Ready)
                                emit(StreamingSttEvent.Partial("cloud words"))
                                emit(StreamingSttEvent.Final("cloud words"))
                            }
                        },
                )

            val items =
                useCase(stopSignal = MutableStateFlow(false))
                    .takeWhile { it !is SpeechState.Idle }
                    .toList()

            assertEquals(SpeechState.ModelLoading, items.first())
            assertTrue(items.any { it == SpeechState.Partial("cloud") })
            assertTrue(items.any { it == SpeechState.Partial("cloud words") })
            assertTrue(
                items.indexOfFirst { it is SpeechState.Partial } <
                    items.indexOfFirst { it is SpeechState.Transcribing },
            )
            assertEquals(
                SpeechState.FinalText(text = "cloud words", rawText = "cloud words"),
                items.filterIsInstance<SpeechState.FinalText>().single(),
            )
            assertEquals(960, relaySamples)
            assertEquals(0, whisper.transcribeCalls)
        }

    @Test
    fun invoke_streamingAuthError_fallsBackVisiblyToLocalOnSameBuffer() =
        runTest {
            val clock = FakeClock()
            val whisper = FakeWhisperInference(transcripts = ArrayDeque(listOf("local words")))
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(speechChunks(clock), clock),
                    whisper = whisper,
                    clock = clock,
                    settings = cloudSettings(),
                    streaming =
                        StreamingSttPort { audio ->
                            flow {
                                audio.collect { }
                                emit(StreamingSttEvent.Failed(StreamingSttFailure.UNAUTHENTICATED))
                            }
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
            // Fallback runs local Whisper over the identical buffered samples.
            assertTrue(
                whisper.lastSamples.contentEquals(FloatArray(960) { index -> if (index < 640) 0.05f else 0f }),
            )
        }

    @Test
    fun invoke_streamingSocketFailureAfterPartial_fallsBackToLocal() =
        runTest {
            val clock = FakeClock()
            val whisper = FakeWhisperInference(transcripts = ArrayDeque(listOf("local words")))
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(speechChunks(clock), clock),
                    whisper = whisper,
                    clock = clock,
                    settings = cloudSettings(),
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

            val items =
                useCase(stopSignal = MutableStateFlow(false))
                    .takeWhile { it !is SpeechState.Idle }
                    .toList()

            assertTrue(items.any { it == SpeechState.Partial("loc") })
            assertEquals(
                SpeechState.FinalText(
                    text = "local words",
                    rawText = "local words",
                    usedLocalFallback = true,
                ),
                items.filterIsInstance<SpeechState.FinalText>().single(),
            )
            assertEquals(1, whisper.transcribeCalls)
        }

    @Test
    fun invoke_firstPartialSuppressesFurtherListeningStates() =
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
                    streaming =
                        StreamingSttPort { audio ->
                            flow {
                                var chunks = 0
                                audio.collect {
                                    if (++chunks == 1) emit(StreamingSttEvent.Partial("cloud"))
                                }
                                emit(StreamingSttEvent.Final("cloud words"))
                            }
                        },
                )

            val items =
                useCase(stopSignal = MutableStateFlow(false))
                    .takeWhile { it !is SpeechState.Idle }
                    .toList()

            val firstPartialIndex = items.indexOfFirst { it is SpeechState.Partial }
            assertTrue(firstPartialIndex >= 0)
            assertTrue(items.drop(firstPartialIndex).none { it is SpeechState.Listening })
            assertEquals(
                SpeechState.FinalText(text = "cloud words", rawText = "cloud words"),
                items.filterIsInstance<SpeechState.FinalText>().single(),
            )
        }

    @Test
    fun invoke_hungRelay_timesOutToLocalFallback() =
        runTest {
            val clock = FakeClock()
            val whisper = FakeWhisperInference(transcripts = ArrayDeque(listOf("local words")))
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(speechChunks(clock), clock),
                    whisper = whisper,
                    clock = clock,
                    settings = cloudSettings(),
                    streaming =
                        StreamingSttPort { audio ->
                            flow {
                                audio.collect { }
                                awaitCancellation()
                            }
                        },
                )

            val items =
                useCase(stopSignal = MutableStateFlow(false))
                    .takeWhile { it !is SpeechState.Idle }
                    .toList()

            assertEquals(
                SpeechState.FinalText(
                    text = "local words",
                    rawText = "local words",
                    usedLocalFallback = true,
                ),
                items.filterIsInstance<SpeechState.FinalText>().single(),
            )
            assertEquals(1, whisper.transcribeCalls)
        }

    @Test
    fun invoke_blankLocalFallbackAfterCloudFailure_surfacesCloudError() =
        runTest {
            val clock = FakeClock()
            val whisper = FakeWhisperInference(transcripts = ArrayDeque(listOf("   ")))
            val useCase =
                createUseCase(
                    audioCapture = FakeAudioCapture(speechChunks(clock), clock),
                    whisper = whisper,
                    clock = clock,
                    settings = cloudSettings(),
                    streaming =
                        StreamingSttPort { audio ->
                            flow {
                                audio.collect { }
                                emit(StreamingSttEvent.Failed(StreamingSttFailure.UNAUTHENTICATED))
                            }
                        },
                )

            val items =
                useCase(stopSignal = MutableStateFlow(false))
                    .takeWhile { it !is SpeechState.Idle }
                    .toList()

            assertEquals(
                SpeechState.Error("Cloud transcription session expired. Sign in again."),
                items.filterIsInstance<SpeechState.Error>().single(),
            )
            assertTrue(items.filterIsInstance<SpeechState.FinalText>().isEmpty())
        }

    @Test
    fun invoke_streamingFailureWithoutLocalModel_emitsCloudReflectingError() =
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
                    streaming =
                        StreamingSttPort { flowOf(StreamingSttEvent.Failed(StreamingSttFailure.SIGNED_OUT)) },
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
                    streaming =
                        StreamingSttPort { audio ->
                            flow {
                                audio.collect { }
                                emit(StreamingSttEvent.Final("  hello   world  "))
                            }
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
                    streaming =
                        StreamingSttPort { audio ->
                            flow {
                                audio.collect { }
                                emit(StreamingSttEvent.Final("hello   world"))
                            }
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
        utilityModelFile: UtilityModelFilePort = FakeUtilityModelFile(path = DownloadedModelPath("/models/ggml-base.en.bin")),
        clock: Clock = FakeClock(),
        settings: FakeSettingsPort = FakeSettingsPort(),
        streaming: StreamingSttPort = StreamingSttPort {
            flowOf(StreamingSttEvent.Failed(StreamingSttFailure.SIGNED_OUT))
        },
    ): ListenToSpeechUseCase =
        ListenToSpeechUseCase(
            audioCapturePort = audioCapture,
            whisperInferencePort = whisper,
            utilityModelFilePort = utilityModelFile,
            clock = clock,
            settingsPort = settings,
            streamingSttPort = streaming,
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
        val initializedPaths = mutableListOf<DownloadedModelPath>()
        var transcribeCalls = 0
        var closeCalls = 0
        var lastSamples: FloatArray? = null

        override suspend fun initialize(modelPath: DownloadedModelPath) {
            initializedPaths += modelPath
        }

        override suspend fun transcribe(samples: FloatArray): String {
            transcribeCalls += 1
            lastSamples = samples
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
        private val path: DownloadedModelPath?,
    ) : UtilityModelFilePort {
        override suspend fun resolveUtilityModelPath(utilityType: UtilityType): DownloadedModelPath? {
            assertEquals(UtilityType.WHISPER, utilityType)
            return path
        }

        override suspend fun resolveLocalModelPath(metadata: com.browntowndev.enclave.domain.model.config.LocalModelMetadata): DownloadedModelPath? =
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
